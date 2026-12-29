package mihon.feature.video

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.graphics.drawable.toBitmap
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.AnimeSourceFactory
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import logcat.LogPriority
import mihon.core.metro.AppCoroutineScope
import mihon.data.dalvik.DelegateLastClassLoaderCompat
import mihon.data.extension.service.RepositoryException
import mihon.data.extension.service.RepositoryProblem
import mihon.data.extension.service.VideoExtensionStoreService
import mihon.data.extension.service.extensionResourceUrl
import mihon.data.extension.service.repositoryBase
import mihon.domain.extension.model.ContentWarning
import mihon.domain.extension.model.ExtensionStore
import mihon.feature.extensions.CompiledExtensionPackage
import mihon.feature.extensions.ExtensionDiagnostics
import mihon.feature.extensions.compiledPackageMetadata
import mihon.feature.extensions.isCompiledExtensionImport
import mihon.feature.extensions.repositoryError
import mihon.feature.extensions.unwrapExtensionApk
import mihon.feature.extensions.validateCompiledReplacement
import mihon.feature.extensions.verifyRepositoryFile
import mihon.feature.extensions.writeCompiledExtension
import tachiyomi.core.common.util.system.logcat
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

@Serializable
data class VideoRepository(
    val indexUrl: String,
    val name: String,
    val signingKey: String,
    val website: String,
    val legacy: Boolean,
    val listUrl: String?,
) {
    fun toStore() = ExtensionStore(
        indexUrl,
        name,
        name,
        signingKey,
        ExtensionStore.Contact(website, null),
        legacy,
        listUrl,
    )

    companion object {
        fun from(store: ExtensionStore) = VideoRepository(
            store.indexUrl,
            store.name,
            store.signingKey.lowercase(),
            store.contact.website,
            store.isLegacy,
            store.extensionListUrl,
        )
    }
}

data class InstalledVideoExtension(
    val pkg: String,
    val name: String,
    val versionCode: Long,
    val sources: List<AnimeSource>,
    val error: String? = null,
    val private: Boolean = false,
    val libVersion: Double = 14.0,
    val icon: Bitmap? = null,
    val versionName: String = "",
    val contentWarning: ContentWarning = ContentWarning.SAFE,
    val signatures: List<String> = emptyList(),
    val isJavaScript: Boolean = false,
    val sourceRepositoryUrl: String? = null,
)

data class VideoExtensionCatalogState(val loading: Boolean = false, val loaded: Boolean = false)

/** Video repositories and trust are intentionally independent of the comic manager. */
@Inject
@SingleIn(AppScope::class)
class VideoExtensionManager(
    private val context: Context,
    private val service: VideoExtensionStoreService,
    private val network: NetworkHelper,
    private val json: Json,
    private val sourcePreferences: SourcePreferences,
    @AppCoroutineScope private val scope: CoroutineScope,
    private val jsPackages: mihon.feature.javascript.JsPackages,
) {
    private val prefs = context.getSharedPreferences("video_extension_repositories", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val directory = File(context.filesDir, "video_extensions").apply { mkdirs() }
    private data class LoadedApk(
        val path: String,
        val modified: Long,
        val size: Long,
        val extension: InstalledVideoExtension,
        val metadata: CompiledExtensionPackage? = null,
    )
    private val loadedApks = mutableMapOf<String, LoadedApk>()
    private val _repositories =
        MutableStateFlow(json.decodeFromString<List<VideoRepository>>(prefs.getString("repositories", "[]")!!))
    val repositories = _repositories.asStateFlow()
    private val _available = MutableStateFlow<List<Extension.Available>>(emptyList())
    val available = _available.asStateFlow()
    private val _catalogState = MutableStateFlow(VideoExtensionCatalogState())
    val catalogState = _catalogState.asStateFlow()
    private val _installed = MutableStateFlow<List<InstalledVideoExtension>>(emptyList())
    val installed = _installed.asStateFlow()
    val updates = combine(installed, available) { installed, available ->
        installed.filter { it.error == null }.mapNotNull { extension ->
            listing(extension, available)?.takeIf { it.versionCode > extension.versionCode }
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())
    private val _errors = MutableStateFlow<List<String>>(emptyList())
    val errors = _errors.asStateFlow()
    private val _pinnedSources = MutableStateFlow(
        prefs.getStringSet("pinned_sources", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet(),
    )
    val pinnedSources = _pinnedSources.asStateFlow()

    private val _hiddenSources =
        MutableStateFlow(
            prefs.getStringSet("hidden_sources", emptySet()).orEmpty().mapNotNull {
                it.toLongOrNull()
            }.toSet(),
        )
    val hiddenSources = _hiddenSources.asStateFlow()

    init {
        scope.launch {
            jsPackages.repositories.collectLatest { repositories ->
                val jsListings = mihon.feature.javascript.JsRepository
                    .availableExtensions(repositories, "video")
                    .filter { it.contentWarning in sourcePreferences.enabledContentWarnings.get() }
                _available.value = _available.value.filterNot { it.isJavaScript } + jsListings
            }
        }
    }

    internal val lastUsedSource = MutableStateFlow(prefs.getLong("last_used_source", -1L))
    internal fun recordSourceUsed(id: Long) {
        prefs.edit().putLong("last_used_source", id).apply()
        lastUsedSource.value = id
    }

    fun toggleSource(sourceId: Long) {
        val current = _hiddenSources.value
        val next = if (sourceId in current) current - sourceId else current + sourceId
        prefs.edit().putStringSet("hidden_sources", next.map { it.toString() }.toSet()).apply()
        _hiddenSources.value = next
    }

    fun togglePin(sourceId: Long) {
        val current = _pinnedSources.value
        val next = if (sourceId in current) current - sourceId else current + sourceId
        prefs.edit().putStringSet("pinned_sources", next.map { it.toString() }.toSet()).apply()
        _pinnedSources.value = next
    }

    suspend fun inspectRepository(url: String): VideoRepository {
        val store = service.fetch(url.trim()).getOrThrow()
        if (service.getExtensions(store).getOrThrow().isEmpty()) throw RepositoryException(RepositoryProblem.EMPTY)
        require(store.signingKey.matches(Regex("[a-fA-F0-9]{64}"))) { "Repository has no valid SHA-256 signing key" }
        if (repositories.value.any { repositoryBase(it.indexUrl) == repositoryBase(store.indexUrl) }) {
            throw RepositoryException(RepositoryProblem.DUPLICATE)
        }
        return VideoRepository.from(store)
    }

    suspend fun addRepository(repository: VideoRepository) = lock.withLock {
        saveRepositories(repositories.value.filterNot { it.indexUrl == repository.indexUrl } + repository)
        _catalogState.value = _catalogState.value.copy(loaded = false)
    }

    suspend fun removeRepository(repository: VideoRepository) {
        lock.withLock {
            saveRepositories(repositories.value - repository)
            _available.value = available.value.filterNot { it.store.indexUrl == repository.indexUrl }
        }
        loadInstalled()
    }

    private fun saveRepositories(repos: List<VideoRepository>) {
        prefs.edit().putString("repositories", json.encodeToString(repos)).apply()
        _repositories.value = repos
    }

    suspend fun ensureAvailableLoaded() = lock.withLock {
        if (!_catalogState.value.loaded) refreshAvailableLocked()
    }

    suspend fun refresh() {
        // Installed sources must be available even while an index request is slow or fails.
        loadInstalled()
        lock.withLock { refreshAvailableLocked() }
    }

    private suspend fun refreshAvailableLocked() {
        _catalogState.value = _catalogState.value.copy(loading = true)
        _errors.value = emptyList()
        try {
            val failures = jsPackages.refreshRepositories().toMutableList()
            val refreshed = repositories.value.map { repo ->
                service.fetch(repo.indexUrl).fold(
                    onSuccess = { store ->
                        if (!store.signingKey.equals(repo.signingKey, ignoreCase = true)) {
                            failures += "${repo.name}: repository signing key changed"
                            repo
                        } else {
                            VideoRepository.from(store)
                        }
                    },
                    onFailure = {
                        failures += "${repo.name}: ${context.repositoryError(it)}"
                        repo
                    },
                )
            }.distinctBy { it.indexUrl to it.signingKey }
            if (refreshed != repositories.value) saveRepositories(refreshed)
            val nativeListings = refreshed.flatMap { repo ->
                service.getExtensions(repo.toStore()).fold(
                    onSuccess = { extensions -> extensions },
                    onFailure = {
                        failures += "${repo.name}: ${context.repositoryError(it)}"
                        emptyList()
                    },
                )
            }.filter { it.contentWarning in sourcePreferences.enabledContentWarnings.get() }
            val listings = (nativeListings + jsPackages.availableExtensions("video"))
                .filter { it.contentWarning in sourcePreferences.enabledContentWarnings.get() }
            if (listings.isNotEmpty() || failures.isEmpty()) _available.value = listings
            _installed.value = withContext(Dispatchers.IO) { loadExtensions() }
            _errors.value = failures
            _catalogState.value = _catalogState.value.copy(
                loaded = _catalogState.value.loaded || failures.isEmpty() || listings.isNotEmpty(),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _errors.value = listOf(e.message ?: "Unable to load available extensions")
        } finally {
            _catalogState.value = _catalogState.value.copy(loading = false)
        }
    }

    fun source(id: Long): AnimeSource = installed.value.flatMap { it.sources }.firstOrNull { it.id == id }
        ?: error("Video source is unavailable. Install its extension and refresh Browse.")

    fun sourceApiVersion(id: Long): Double = installed.value.firstOrNull { extension ->
        extension.sources.any { it.id == id }
    }?.libVersion ?: error("Video source is unavailable")

    suspend fun loadInstalled() = lock.withLock {
        _installed.value = withContext(Dispatchers.IO) { loadExtensions() }
    }

    suspend fun reloadExtension(pkg: String) = lock.withLock {
        _installed.value = withContext(Dispatchers.IO) { loadExtensions(forcePackage = pkg) }
    }

    suspend fun reloadSource(sourceId: Long) = lock.withLock {
        val pkg = installed.value.firstOrNull { extension -> extension.sources.any { it.id == sourceId } }?.pkg
        _installed.value = withContext(Dispatchers.IO) { loadExtensions(forcePackage = pkg) }
    }

    suspend fun install(extension: Extension.Available, localFile: File? = null) = lock.withLock {
        withContext(Dispatchers.IO) {
            if (extension.isJavaScript) {
                jsPackages.installRepositoryPackage(extension.store.indexUrl, extension.installPkgName, "video")
                _installed.value = loadExtensions(forcePackage = extension.pkgName)
                return@withContext
            }
            require(
                repositories.value.any {
                    it.signingKey == extension.store.signingKey.lowercase()
                },
            ) { "Repository is no longer trusted" }
            require(extension.isCompatible) {
                context.getString(
                    R.string.extension_incompatible_library,
                    extension.libVersion.toString(),
                    "14, 16, 17",
                )
            }
            val staged = File(directory, "download.part")
            try {
                ExtensionDiagnostics.debug {
                    "Start: name=${extension.name} pkg=${extension.pkgName} version=${extension.versionCode} " +
                        "format=${ExtensionDiagnostics.url(extension.store.indexUrl).substringAfterLast('/')} " +
                        "kind=videos " +
                        "url=${ExtensionDiagnostics.url(extension.apkUrl)} path=private"
                }
                // A failed/oversized transfer never replaces the working extension.
                staged.delete()
                if (localFile != null) {
                    require(localFile.length() in 1..MAX_APK_SIZE) { "Invalid extension file size" }
                    localFile.copyTo(staged, overwrite = true)
                } else {
                    network.client.newCall(GET(extensionResourceUrl(extension.apkUrl))).awaitSuccess().use { response ->
                        ExtensionDiagnostics.debug { "Content type: ${response.header("Content-Type")}" }
                        require(response.body.contentLength() <= MAX_APK_SIZE) { "Extension APK is too large" }
                        response.body.byteStream().use { input ->
                            staged.outputStream().use { output ->
                                val buffer = ByteArray(8192)
                                var total = 0L
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    require(total <= MAX_APK_SIZE) { "Extension APK is too large" }
                                    output.write(buffer, 0, count)
                                }
                            }
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                ExtensionDiagnostics.downloaded(staged, directory)
                verifyRepositoryFile(staged, extension, context)
                val compiledImport = isCompiledExtensionImport(localFile)
                if (compiledImport) unwrapExtensionApk(staged, localFile!!.name)
                val info = archive(staged)
                ExtensionDiagnostics.debug { "Verify: expected=${extension.pkgName} actual=${info?.packageName}" }
                if (info == null && compiledImport) {
                    installCompiled(staged, extension)
                    prefs.edit().putString("origin:${extension.pkgName}", extension.store.indexUrl).apply()
                    _installed.value = loadExtensions(forcePackage = extension.pkgName)
                    return@withContext
                }
                val pkg = info ?: error("Downloaded file is not a valid extension APK")
                require(isVideo(pkg) && pkg.packageName == extension.pkgName) {
                    "APK is not the requested video extension"
                }
                require(PackageInfoCompat.getLongVersionCode(pkg) == extension.versionCode) {
                    "APK version differs from repository index"
                }
                require(extension.store.signingKey.lowercase() in signatures(pkg)) {
                    "APK signature does not match repository"
                }
                val previousApk = File(directory, "${pkg.packageName}.ext").takeIf { it.isFile }?.let(::archive)
                if (previousApk != null) {
                    require(
                        PackageInfoCompat.getLongVersionCode(pkg) >= PackageInfoCompat.getLongVersionCode(previousApk),
                    ) {
                        "Extension downgrades are not allowed"
                    }
                    require(signatures(pkg).containsAll(signatures(previousApk))) { "Extension signing key changed" }
                }
                val current = installed.value.firstOrNull { it.pkg == pkg.packageName }
                validateCompiledReplacement(
                    directory,
                    json,
                    pkg.packageName,
                    PackageInfoCompat.getLongVersionCode(pkg),
                    signatures(pkg),
                )
                require(current == null || extension.versionCode >= current.versionCode) {
                    "Extension downgrades are not allowed"
                }
                require(libVersion(pkg) in SUPPORTED_LIBS) { "Unsupported Aniyomi extension API" }
                check(staged.setReadOnly()) { "Cannot make extension read-only" }
                val target = File(directory, "${pkg.packageName}.ext")
                check(staged.renameTo(target)) { "Cannot replace extension APK" }
                prefs.edit().putString("origin:${pkg.packageName}", extension.store.indexUrl).apply()
            } finally {
                staged.delete()
            }
            _installed.value = loadExtensions(forcePackage = extension.pkgName)
        }
    }

    suspend fun uninstall(pkg: String) = lock.withLock {
        withContext(Dispatchers.IO) {
            require(installed.value.any { it.pkg == pkg && it.private })
            jsPackages.packages.value.firstOrNull { it.pkg == pkg && it.kind == "video" }?.let {
                jsPackages.remove(it)
                _installed.value = loadExtensions()
                return@withContext
            }
            val metadata = File(directory, "$pkg.package.json")
            val compiled = metadata.takeIf {
                it.isFile
            }?.let { json.decodeFromString<CompiledExtensionPackage>(it.readText()) }
            if (compiled != null) {
                check(metadata.delete()) { "Cannot remove extension metadata" }
                if (compiled.fileName.matches(
                        Regex("[A-Za-z0-9_.-]+\\.(jar|dex|zip)"),
                    )
                ) {
                    File(directory, compiled.fileName).delete()
                }
                File(directory, "$pkg.ext").delete()
                loadedApks.remove(pkg)
            } else {
                check(File(directory, "$pkg.ext").delete()) { "Cannot remove extension" }
            }
            _installed.value = loadExtensions()
            prefs.edit().remove("origin:$pkg").apply()
        }
    }

    /** Restore locally without fetching a repository or granting any new publisher trust. */
    suspend fun restoreApk(apk: File, expectedPackage: String) = lock.withLock {
        withContext(Dispatchers.IO) {
            val pkg = archive(apk) ?: error("Invalid video extension APK")
            require(isVideo(pkg) && pkg.packageName == expectedPackage) { "Not the expected video extension" }
            require(libVersion(pkg) in SUPPORTED_LIBS) { "Unsupported Aniyomi extension API" }
            require(signatures(pkg).isNotEmpty()) { "Video extension is not signed" }
            val target = File(directory, "${pkg.packageName}.ext")
            val previous = target.takeIf { it.isFile }?.let(::archive)
            if (previous != null) {
                require(PackageInfoCompat.getLongVersionCode(pkg) >= PackageInfoCompat.getLongVersionCode(previous)) {
                    "Extension downgrades are not allowed"
                }
                require(signatures(pkg).containsAll(signatures(previous))) { "Extension signing key changed" }
            }
            val staged = File(directory, "restore.part")
            try {
                apk.copyTo(staged, overwrite = true)
                check(staged.setReadOnly()) { "Cannot make extension read-only" }
                check(staged.renameTo(target)) { "Cannot restore video extension" }
            } finally {
                staged.delete()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun archive(
        file: File,
    ): PackageInfo? = context.packageManager.getPackageArchiveInfo(file.absolutePath, FLAGS)?.also {
        it.applicationInfo?.apply {
            sourceDir = file.absolutePath
            publicSourceDir = file.absolutePath
        }
    }

    @Suppress("DEPRECATION")
    private fun loadExtensions(forcePackage: String? = null): List<InstalledVideoExtension> {
        val shared = context.packageManager.getInstalledPackages(FLAGS).filter(::isVideo).map { it to false }
        val private = directory.listFiles().orEmpty().filter { it.extension == "ext" }.mapNotNull { file ->
            archive(file)?.let {
                it to
                    true
            }
        }
        val packages = (shared + private).groupBy { it.first.packageName }
        loadedApks.keys.retainAll(
            packages.keys +
                directory.listFiles().orEmpty().filter {
                    it.name.endsWith(".package.json")
                }.map { it.name.removeSuffix(".package.json") },
        )
        val apks = packages.values.map { versions ->
            val (pkg, isPrivate) = versions.maxBy { PackageInfoCompat.getLongVersionCode(it.first) }
            var name = pkg.packageName
            try {
                requireVideoLoad(isVideo(pkg)) { context.getString(R.string.extension_load_feature) }
                requireVideoLoad(
                    repositories.value.any {
                        it.signingKey in signatures(pkg)
                    },
                ) { context.getString(R.string.extension_load_trust) }
                requireVideoLoad(libVersion(pkg) in SUPPORTED_LIBS) {
                    context.getString(
                        R.string.extension_incompatible_library,
                        libVersion(pkg)?.toString() ?: "?",
                        "14, 16, 17",
                    )
                }
                val app = requireNotNull(pkg.applicationInfo)
                val metadata =
                    app.metaData ?: throw VideoExtensionLoadFailure(context.getString(R.string.extension_load_metadata))
                requireVideoLoad(app.minSdkVersion <= Build.VERSION.SDK_INT) {
                    context.getString(R.string.extension_load_sdk, app.minSdkVersion)
                }
                val warning = when {
                    metadata.getInt("aniyomix.contentWarning") == 2 ||
                        metadata.getInt(
                            "tachiyomi.animeextension.nsfw",
                        ) == 1 -> ContentWarning.NSFW
                    metadata.getInt(
                        "aniyomix.contentWarning",
                    ) == 1 -> ContentWarning.MIXED
                    else -> ContentWarning.SAFE
                }
                if (sourcePreferences.applyContentWarningsToInstalled.get()) {
                    requireVideoLoad(warning in sourcePreferences.enabledContentWarnings.get()) {
                        context.getString(R.string.extension_load_filtered)
                    }
                }
                name =
                    metadata.getString("aniyomix.name")
                        ?: context.packageManager.getApplicationLabel(app).toString().substringAfter("Aniyomi: ")
                // Match Mihon's loader: keep source instances and their class loader while the APK is unchanged.
                // Recreating them on every screen visit discards source sessions and lazy extractor state.
                val apk = File(app.sourceDir)
                val existing = loadedApks[pkg.packageName]
                if (pkg.packageName != forcePackage && existing != null && existing.path == app.sourceDir &&
                    existing.modified == apk.lastModified() && existing.size == apk.length() &&
                    existing.extension.versionCode == PackageInfoCompat.getLongVersionCode(pkg) &&
                    existing.extension.private == isPrivate
                ) {
                    return@map existing.extension
                }
                val loader = DelegateLastClassLoaderCompat(app.sourceDir, null, context.classLoader)
                val classes = metadata.getString("tachiyomi.animeextension.class")
                    ?: throw VideoExtensionLoadFailure(context.getString(R.string.extension_load_metadata))
                val sources = classes.split(';').flatMap { raw ->
                    val type = raw.trim().let { if (it.startsWith('.')) pkg.packageName + it else it }
                    when (val obj = Class.forName(type, false, loader).getDeclaredConstructor().newInstance()) {
                        is AnimeSource -> listOf(obj)
                        is AnimeSourceFactory -> obj.createSources()
                        else -> error("Unknown video source class: $type")
                    }
                }
                val extension = InstalledVideoExtension(
                    pkg.packageName,
                    name,
                    PackageInfoCompat.getLongVersionCode(pkg),
                    sources,
                    private = isPrivate,
                    libVersion = requireNotNull(libVersion(pkg)),
                    versionName = pkg.versionName.orEmpty(),
                    contentWarning = warning,
                    signatures = signatures(pkg),
                    icon = runCatching {
                        context.packageManager.getResourcesForApplication(
                            app,
                        ).getDrawable(app.icon, context.theme).toBitmap(120, 120)
                    }.getOrNull(),
                )
                loadedApks[pkg.packageName] = LoadedApk(app.sourceDir, apk.lastModified(), apk.length(), extension)
                extension
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                loadedApks.remove(pkg.packageName)
                val failure = ExtensionDiagnostics.loadFailure(pkg.packageName, e)
                InstalledVideoExtension(
                    pkg.packageName,
                    name,
                    PackageInfoCompat.getLongVersionCode(pkg),
                    emptyList(),
                    failure,
                    isPrivate,
                    libVersion = libVersion(pkg) ?: 0.0,
                    versionName = pkg.versionName.orEmpty(),
                    signatures = signatures(pkg),
                )
            }
        }
        val scripts = jsPackages.packages.value.filter { it.kind == "video" }.map { pkg ->
            InstalledVideoExtension(
                pkg.pkg,
                pkg.name,
                pkg.versionCode,
                listOf(mihon.feature.javascript.JsVideoSource(pkg, jsPackages)),
                private = true,
                libVersion = 14.0,
                versionName = pkg.versionCode.toString(),
                contentWarning = when (pkg.contentWarning.uppercase()) {
                    "MIXED" -> ContentWarning.MIXED
                    "NSFW" -> ContentWarning.NSFW
                    else -> if (pkg.nsfw == 0) ContentWarning.SAFE else ContentWarning.NSFW
                },
                isJavaScript = true,
                sourceRepositoryUrl = pkg.repositoryUrl,
            )
        }
        return (apks + loadCompiled(forcePackage) + scripts).groupBy {
            it.pkg
        }.values.map { versions -> versions.maxBy { it.versionCode } }
    }

    private fun installCompiled(staged: File, extension: Extension.Available) {
        require(extension.libVersion in SUPPORTED_LIBS) { "Unsupported Aniyomi extension API" }
        val metadata = compiledPackageMetadata(extension)
        require(installed.value.none { it.pkg == metadata.pkg && it.versionCode > metadata.versionCode }) {
            "Extension downgrades are not allowed"
        }
        val previousApk = File(directory, "${metadata.pkg}.ext").takeIf { it.isFile }?.let(::archive)
        require(previousApk == null || metadata.signingKey in signatures(previousApk)) {
            "Extension signing key changed"
        }
        writeCompiledExtension(directory, json, staged, metadata)
    }

    private fun loadCompiled(forcePackage: String?): List<InstalledVideoExtension> = directory.listFiles().orEmpty()
        .filter { it.name.endsWith(".package.json") }.mapNotNull { record ->
            var metadata: CompiledExtensionPackage? = null
            try {
                val info = json.decodeFromString<CompiledExtensionPackage>(record.readText()).also { metadata = it }
                require(record.name == "${info.pkg}.package.json") { "Extension metadata identity mismatch" }
                require(
                    repositories.value.any {
                        it.signingKey == info.signingKey
                    },
                ) { "Add and trust the extension's video repository first" }
                require(info.libVersion in SUPPORTED_LIBS) { "Unsupported Aniyomi extension API" }
                if (sourcePreferences.applyContentWarningsToInstalled.get()) {
                    require(
                        ContentWarning.entries[info.contentWarning] in
                            sourcePreferences.enabledContentWarnings.get(),
                    ) { "Filtered by content settings" }
                }
                val payload = File(directory, info.fileName)
                info.verify(payload)
                val existing = loadedApks[info.pkg]
                if (info.pkg != forcePackage && existing?.path == payload.absolutePath &&
                    existing.modified == payload.lastModified() &&
                    existing.size == payload.length() && existing.metadata == info
                ) {
                    return@mapNotNull existing.extension
                }
                val loader = DelegateLastClassLoaderCompat(payload.absolutePath, null, context.classLoader)
                val sources = info.entryClasses.flatMap { type ->
                    when (val source = Class.forName(type, false, loader).getDeclaredConstructor().newInstance()) {
                        is AnimeSource -> listOf(source)
                        is AnimeSourceFactory -> source.createSources()
                        else -> error("Unknown video source entry class")
                    }
                }
                InstalledVideoExtension(
                    info.pkg,
                    info.name,
                    info.versionCode,
                    sources,
                    private = true,
                    libVersion = info.libVersion,
                    versionName = info.versionName,
                    contentWarning = ContentWarning.entries[info.contentWarning],
                    signatures = listOf(info.signingKey),
                ).also {
                    loadedApks[info.pkg] = LoadedApk(
                        payload.absolutePath,
                        payload.lastModified(),
                        payload.length(),
                        it,
                        info,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val failure = ExtensionDiagnostics.loadFailure(metadata?.pkg ?: "<compiled>", e)
                metadata?.let {
                    InstalledVideoExtension(
                        it.pkg,
                        it.name,
                        it.versionCode,
                        emptyList(),
                        failure,
                        true,
                        it.libVersion,
                        versionName = it.versionName,
                        signatures = listOf(it.signingKey),
                    )
                }
            }
        }

    private fun isVideo(pkg: PackageInfo) = pkg.reqFeatures.orEmpty().any { it.name == "tachiyomi.animeextension" }

    fun listing(
        extension: InstalledVideoExtension,
        listings: List<Extension.Available> = available.value,
    ): Extension.Available? =
        listings.filter {
            it.pkgName == extension.pkg && it.isCompatible &&
                if (extension.isJavaScript) {
                    it.isJavaScript && it.store.indexUrl == extension.sourceRepositoryUrl
                } else {
                    !it.isJavaScript && it.store.signingKey in extension.signatures
                }
        }
            .maxWithOrNull(
                compareBy<Extension.Available> {
                    it.store.indexUrl ==
                        prefs.getString("origin:${extension.pkg}", null)
                }
                    .thenBy { it.versionCode },
            )
    private fun signatures(pkg: PackageInfo) = ExtensionLoader.getSignatures(pkg).orEmpty().map { it.lowercase() }

    @Suppress("DEPRECATION")
    private fun libVersion(pkg: PackageInfo): Double? =
        (pkg.applicationInfo?.metaData?.get("aniyomix.extensionLib") as? Number)?.toDouble()?.takeIf { it > 0 }
            ?: pkg.versionName?.substringBeforeLast('.')?.toDoubleOrNull()

    companion object {
        private val SUPPORTED_LIBS = setOf(14.0, 16.0, 17.0)
        private const val MAX_APK_SIZE = 100L * 1024 * 1024

        @Suppress("DEPRECATION")
        private val FLAGS = PackageManager.GET_CONFIGURATIONS or PackageManager.GET_META_DATA or
            PackageManager.GET_SIGNATURES or
            (if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0)
    }
}

private class VideoExtensionLoadFailure(message: String) : IllegalArgumentException(message)

private inline fun requireVideoLoad(condition: Boolean, message: () -> String) {
    if (!condition) throw VideoExtensionLoadFailure(message())
}
