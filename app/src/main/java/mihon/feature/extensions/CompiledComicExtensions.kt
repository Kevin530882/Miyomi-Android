package mihon.feature.extensions

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.app.di.appGraph
import mihon.data.dalvik.DelegateLastClassLoaderCompat
import mihon.domain.extension.model.ContentWarning
import mihon.domain.extension.model.ExtensionStore
import tachiyomi.core.common.util.system.logcat
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/** Comic packages use the same signed executable format with the comic source API. */
internal object CompiledComicExtensions {
    private val loadedMetadata = java.util.concurrent.ConcurrentHashMap<String, CompiledExtensionPackage>()
    private val supported = setOf(1.4, 1.6)
    private fun directory(context: Context) = File(context.filesDir, "exts")

    suspend fun install(context: Context, file: File, listing: Extension.Available) = withContext(Dispatchers.IO) {
        require(listing.libVersion in supported) { "Unsupported comic extension API" }
        require(
            context.appGraph.extensionStoreRepository.getAll().any {
                it.indexUrl == listing.store.indexUrl && it.signingKey == listing.store.signingKey
            },
        ) { "Repository is no longer trusted" }
        val metadata = compiledPackageMetadata(listing)
        val existing = ExtensionLoader.getExtensionPackageInfoFromPkgName(context, metadata.pkg)
        require(existing == null || metadata.versionCode >= PackageInfoCompat.getLongVersionCode(existing)) {
            "Extension downgrades are not allowed"
        }
        require(existing == null || metadata.signingKey in ExtensionLoader.getSignatures(existing).orEmpty()) {
            "Extension signing key changed"
        }
        writeCompiledExtension(directory(context), context.appGraph.json, file, metadata)
    }

    fun uninstall(context: Context, pkg: String) {
        val record = File(directory(context), "$pkg.package.json")
        if (!record.isFile) return
        val metadata = context.appGraph.json.decodeFromString<CompiledExtensionPackage>(record.readText())
        check(record.delete()) { "Cannot remove extension metadata" }
        if (metadata.fileName.matches(
                Regex("[A-Za-z0-9_.-]+\\.(jar|dex|zip)"),
            )
        ) {
            File(directory(context), metadata.fileName).delete()
        }
    }

    suspend fun load(
        context: Context,
        stores: List<ExtensionStore>,
        alreadyLoaded: Map<String, Extension.Loaded>,
    ): List<Extension.Installed> = withContext(Dispatchers.IO) {
        directory(context).listFiles().orEmpty().filter { it.name.endsWith(".package.json") }.mapNotNull { record ->
            var metadata: CompiledExtensionPackage? = null
            try {
                val info = context.appGraph.json.decodeFromString<CompiledExtensionPackage>(record.readText()).also {
                    metadata =
                        it
                }
                require(record.name == "${info.pkg}.package.json") { "Extension metadata identity mismatch" }
                val store =
                    stores.firstOrNull { it.signingKey.equals(info.signingKey, true) }
                        ?: error("Add and trust the extension repository first")
                require(info.libVersion in supported) { "Unsupported comic extension API" }
                val warning = ContentWarning.entries[info.contentWarning]
                val preferences = context.appGraph.sourcePreferences
                require(
                    !preferences.applyContentWarningsToInstalled.get() ||
                        warning in preferences.enabledContentWarnings.get(),
                ) { "Filtered by content settings" }
                val file = File(directory(context), info.fileName)
                info.verify(file)
                val existing = alreadyLoaded[info.pkg]
                if (existing != null && existing.versionCode == info.versionCode &&
                    existing.libVersion == info.libVersion &&
                    existing.signatures == listOf(info.signingKey) && loadedMetadata[info.pkg] == info
                ) {
                    return@mapNotNull existing
                }
                val loader = DelegateLastClassLoaderCompat(file.absolutePath, null, context.classLoader)
                val sources = info.entryClasses.flatMap { type ->
                    when (val source = Class.forName(type, false, loader).getDeclaredConstructor().newInstance()) {
                        is Source -> listOf(source)
                        is SourceFactory -> source.createSources()
                        else -> error("Unknown comic source entry class")
                    }
                }
                loadedMetadata[info.pkg] = info
                Extension.Loaded(
                    name = info.name, pkgName = info.pkg, versionName = info.versionName,
                    versionCode = info.versionCode, libVersion = info.libVersion,
                    lang =
                    sources.filterIsInstance<eu.kanade.tachiyomi.source.CatalogueSource>().map {
                        it.lang
                    }.distinct().singleOrNull()
                        ?: "all",
                    contentWarning = warning, isShared = false,
                    signatures = listOf(
                        info.signingKey,
                    ),
                    pkgFactory = null, sources = sources, store = store,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR, e) { "Compiled comic extension load failed" }
                metadata?.let { info ->
                    Extension.NotLoaded(
                        name = info.name, pkgName = info.pkg, versionName = info.versionName,
                        versionCode = info.versionCode, isShared = false,
                        contentWarning =
                        ContentWarning.entries.getOrNull(info.contentWarning) ?: ContentWarning.SAFE,
                        signatures = listOf(info.signingKey), libVersion = info.libVersion,
                        reason = Extension.NotLoaded.Reason.Failed(
                            "Extension could not be loaded. Check its repository and update the package.",
                            e.stackTraceToString(),
                        ),
                    )
                }
            }
        }
    }
}
