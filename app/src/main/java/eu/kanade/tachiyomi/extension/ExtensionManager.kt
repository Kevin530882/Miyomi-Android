package eu.kanade.tachiyomi.extension

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.extension.interactor.TrustExtension
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.api.ExtensionUpdateNotifier
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.extension.util.ExtensionInstallReceiver
import eu.kanade.tachiyomi.extension.util.ExtensionInstaller
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.core.metro.AppCoroutineScope
import mihon.domain.extension.interactor.UpdateExtensionStores
import mihon.domain.extension.model.ContentWarning
import mihon.domain.extension.model.ExtensionStore
import mihon.domain.extension.repository.ExtensionStoreRepository
import mihon.feature.extensions.confirmExtensionOrigin
import mihon.feature.extensions.extensionOrigin
import mihon.feature.javascript.JsComicSource
import mihon.feature.javascript.JsPackage
import mihon.feature.javascript.JsPackages
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.source.model.StubSource
import tachiyomi.i18n.MR
import java.util.Locale

/**
 * Manages native APK extensions and shared JavaScript extensions in the common Browse catalog.
 * Native APKs require a trusted signing key; JavaScript packages are integrity-checked and require
 * explicit user confirmation before installation.
 */
@Inject
@SingleIn(AppScope::class)
class ExtensionManager(
    @AppCoroutineScope private val scope: CoroutineScope,
    private val context: Context,
    private val preferences: SourcePreferences,
    private val trustExtension: TrustExtension,
    private val extensionStoreRepository: ExtensionStoreRepository,
    private val updateExtensionStores: UpdateExtensionStores,
    private val installer: ExtensionInstaller,
    private val extensionUpdateNotifier: ExtensionUpdateNotifier,
    private val jsPackages: JsPackages,
) {

    private val initialized = CompletableDeferred<Unit>()

    // A full load replaces both maps, so install events wait for it and apply on top instead of being overwritten
    private val loadMutex = Mutex()

    @Volatile
    private var stores = emptyList<ExtensionStore>()

    private val loadedExtensionMapFlow = MutableStateFlow(emptyMap<String, Extension.Loaded>())
    private val nativeAvailableExtensionListFlow = MutableStateFlow(emptyList<Extension.Available>())
    private val availableExtensionListFlow = MutableStateFlow(emptyList<Extension.Available>())

    val loadedExtensionsFlow = combine(
        loadedExtensionMapFlow.mapExtensionsWhenInitialized(),
        jsPackages.packages,
        availableExtensionListFlow,
    ) { loaded, scripts, available ->
        loaded + jsPackages.installedGroups("comic", scripts).map { group -> group.toLoadedExtension(available) }
    }

    val updatesCount = loadedExtensionsFlow.map { extensions -> extensions.count { it.hasUpdate && !it.isObsolete } }
        .stateIn(scope, SharingStarted.Eagerly, 0)

    // Keep each repository visible even if it shares a package and signing key with another repository.
    val availableExtensionsFlow = availableExtensionListFlow
        .map { extensions ->
            extensions
                .groupBy { it.pkgName to it.store.indexUrl }
                .values
                .map { listings ->
                    listings.maxWith(compareBy<Extension.Available> { it.versionCode }.thenBy { it.libVersion })
                }
        }
        .stateIn(scope, SharingStarted.Lazily, emptyList())

    private val notLoadedExtensionMapFlow = MutableStateFlow(emptyMap<String, Extension.NotLoaded>())
    val notLoadedExtensionsFlow = notLoadedExtensionMapFlow.mapExtensionsWhenInitialized()

    private var subLanguagesEnabledOnFirstRun = preferences.enabledLanguages.isSet()

    init {
        updateAvailableExtensions()
        scope.launch(Dispatchers.IO) {
            jsPackages.repositories.collectLatest { updateAvailableExtensions() }
        }
        scope.launch(Dispatchers.IO) {
            jsPackages.packages.collectLatest { updatePendingUpdatesCount() }
        }

        scope.launch(Dispatchers.IO) {
            loadExtensions()
            ExtensionInstallReceiver(InstallationListener(), scope).register(context)

            // Everything the load decision rests on can change while running, so decide again
            merge(
                trustExtension.changes(),
                preferences.enabledContentWarnings.changes().distinctUntilChanged().drop(1).map {},
                preferences.applyContentWarningsToInstalled.changes().distinctUntilChanged().drop(1).map {},
            )
                .collectLatest { loadExtensions() }
        }

        // Extensions are only reloaded when the set of signing keys changes, which misses a store being
        // removed while another with the same key stays, or a store being renamed
        scope.launch(Dispatchers.IO) {
            initialized.await()
            extensionStoreRepository.getAllAsFlow().collect(::assignStores)
        }
        scope.launch(Dispatchers.IO) {
            initialized.await()
            checkForUpdates()
        }
    }

    suspend fun getLoadedExtensions(): List<Extension.Loaded> {
        initialized.await()
        return loadedExtensionsFlow.first()
    }

    suspend fun getNotLoadedExtensions(): List<Extension.NotLoaded> {
        initialized.await()
        return notLoadedExtensionMapFlow.value.values.toList()
    }

    suspend fun getExtensionPackage(sourceId: Long): String? {
        return getLoadedExtensions().find { extension ->
            extension.sources.any { it.id == sourceId }
        }
            ?.pkgName
    }

    fun getExtensionPackageAsFlow(sourceId: Long): Flow<String?> {
        return loadedExtensionsFlow.map { extensions ->
            extensions.find { extension ->
                extension.sources.any { it.id == sourceId }
            }
                ?.pkgName
        }
    }

    private var availableExtensionsSourcesData: Map<Long, StubSource> = emptyMap()

    private fun setupAvailableExtensionsSourcesDataMap(extensions: List<Extension.Available>) {
        if (extensions.isEmpty()) return
        availableExtensionsSourcesData = extensions
            .flatMap { ext -> ext.sources.map { it.toStubSource() } }
            .associateBy { it.id }
    }

    fun getSourceData(id: Long) = availableExtensionsSourcesData[id]

    private fun List<JsPackage>.toLoadedExtension(available: List<Extension.Available>): Extension.Loaded {
        val members = this
        val first = first()
        return first.run {
            val store = repositoryUrl?.let(jsPackages::extensionStore)
            val installed = Extension.Loaded(
                name = name,
                pkgName = jsPackages.packageName(this),
                versionName = versionCode.toString(),
                versionCode = members.sumOf { it.versionCode },
                libVersion = 1.6,
                lang = if (jsPackages.packageName(this) != pkg) "all" else language,
                contentWarning = jsPackages.groupContentWarning(members),
                isShared = false,
                signatures = emptyList(),
                pkgFactory = null,
                sources = members.map { JsComicSource(it, jsPackages) },
                store = store,
                isJavaScript = true,
                sourceRepositoryUrl = repositoryUrl,
            )
            installed.copy(
                isObsolete = available.isNotEmpty() && installed.findListing(available) == null,
                hasUpdate = installed.findUpdate(available) != null,
            )
        }
    }

    /**
     * Loads and registers the installed extensions. Safe to call again: every extension is judged
     * again, so one can move between loaded and not loaded in either direction, while extensions
     * that still pass keep the instances they already had.
     */
    suspend fun reloadInstalled() = loadExtensions()

    private suspend fun loadExtensions() = loadMutex.withLock {
        try {
            val extensions = ExtensionLoader.loadExtensions(context, loadedExtensionMapFlow.value)
            extensions.forEach { context.confirmExtensionOrigin(it) }

            loadedExtensionMapFlow.value = extensions
                .filterIsInstance<Extension.Loaded>()
                .associateBy { it.pkgName }

            notLoadedExtensionMapFlow.value = extensions
                .filterIsInstance<Extension.NotLoaded>()
                .associateBy { it.pkgName }

            // Newly loaded extensions have no status derived from the store index yet
            refreshStatuses()
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR, e) { "Failed to load extensions" }
        } finally {
            // Release anything waiting on the extensions whether or not the load worked
            initialized.complete(Unit)
        }
    }

    /**
     * Finds the available extensions in the stores and updates [availableExtensionListFlow].
     */
    suspend fun findAvailableExtensions() {
        val extensions: List<Extension.Available> = try {
            jsPackages.refreshRepositories().forEach { failure ->
                logcat(LogPriority.WARN) { failure }
            }
            updateExtensionStores()
            fetchExtensions()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            logcat(LogPriority.ERROR, e)
            withContext(Dispatchers.Main) { context.toast(e.message ?: "Unable to refresh extension repositories") }
            return
        }

        setAvailableExtensions(extensions)
    }

    /**
     * Refreshes the stores and their listings like [findAvailableExtensions], then notifies about the
     * installed extensions that have an update. Stays silent when the stores can't be reached.
     */
    suspend fun checkForUpdates() {
        val extensions = try {
            jsPackages.refreshRepositories().forEach { failure ->
                logcat(LogPriority.WARN) { failure }
            }
            updateExtensionStores()
            fetchExtensions()
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            return
        }

        initialized.await()
        setAvailableExtensions(extensions)

        val scriptExtensions = jsPackages.installedGroups("comic")
            .map { it.toLoadedExtension(availableExtensionListFlow.value) }
        val names = (loadedExtensionMapFlow.value.values + scriptExtensions + notLoadedExtensionMapFlow.value.values)
            .filter { it.hasUpdate }
            .map { it.name }
        if (names.isNotEmpty()) {
            extensionUpdateNotifier.promptUpdates(names)
        }
    }

    private suspend fun fetchExtensions(): List<Extension.Available> {
        return extensionStoreRepository.fetchExtensions()
    }

    private fun setAvailableExtensions(extensions: List<Extension.Available>) {
        nativeAvailableExtensionListFlow.value = extensions
        updateAvailableExtensions()
    }

    private fun updateAvailableExtensions() {
        val extensions = nativeAvailableExtensionListFlow.value + jsPackages.availableExtensions("comic")
        enableAdditionalSubLanguages(extensions)
        availableExtensionListFlow.value = extensions
        refreshStatuses()
        setupAvailableExtensionsSourcesDataMap(extensions)
    }

    /**
     * Enables the additional sub-languages in the app first run. This addresses
     * the issue where users still need to enable some specific languages even when
     * the device language is inside that major group. As an example, if a user
     * has a zh device language, the app will also enable zh-Hans and zh-Hant.
     *
     * If the user have already changed the enabledLanguages preference value once,
     * the new languages will not be added to respect the user enabled choices.
     */
    private fun enableAdditionalSubLanguages(extensions: List<Extension.Available>) {
        if (subLanguagesEnabledOnFirstRun || extensions.isEmpty()) {
            return
        }

        // Use the source lang as some aren't present on the extension level.
        val availableLanguages = extensions
            .flatMap(Extension.Available::sources)
            .distinctBy(Extension.Available.Source::lang)
            .map(Extension.Available.Source::lang)

        val deviceLanguage = Locale.getDefault().language
        val defaultLanguages = preferences.enabledLanguages.defaultValue()
        val languagesToEnable = availableLanguages.filter {
            it != deviceLanguage && it.startsWith(deviceLanguage)
        }

        preferences.enabledLanguages.set(defaultLanguages + languagesToEnable)
        subLanguagesEnabledOnFirstRun = true
    }

    /**
     * Returns a flow of the installation process for the given extension. It will complete
     * once the extension is installed or throws an error. The process will be canceled if
     * unsubscribed before its completion.
     *
     * @param extension The extension to be installed.
     */
    fun installExtension(extension: Extension.Available): Flow<InstallStep> {
        if (extension.isJavaScript) {
            return flow {
                emit(InstallStep.Pending)
                try {
                    emit(InstallStep.Downloading)
                    jsPackages.installRepositoryPackage(extension.store.indexUrl, extension.installPkgName, "comic")
                    emit(InstallStep.Installed)
                } catch (error: kotlinx.coroutines.CancellationException) {
                    throw error
                } catch (error: Exception) {
                    emit(InstallStep.Error(error.message ?: "JavaScript extension installation failed"))
                }
            }
        }
        return installer.downloadAndInstall(extension)
    }

    /**
     * Returns a flow of the installation process for the given extension. It will complete
     * once the extension is updated or throws an error. The process will be canceled if
     * unsubscribed before its completion.
     *
     * @param extension The extension to be updated.
     */
    fun updateExtension(extension: Extension.Installed): Flow<InstallStep> {
        if (extension.isJavaScript) {
            return flow {
                emit(InstallStep.Pending)
                val update = extension.findUpdate(availableExtensionListFlow.value)
                if (update == null) {
                    emit(InstallStep.Idle)
                } else {
                    emitAll(installExtension(update))
                }
            }
        }
        return flow {
            emit(InstallStep.Pending)
            try {
                // Listings may point at release assets removed since the last update check.
                // Refresh both the repository metadata and listing before resolving the APK URL.
                updateExtensionStores()
                val available = fetchExtensions()
                setAvailableExtensions(available)
                val update = extension.findUpdate(available)
                if (update == null) {
                    emit(InstallStep.Idle)
                } else {
                    emitAll(installer.downloadAndInstall(update, !extension.isShared))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                emit(InstallStep.Error(e.message ?: "Unable to refresh extension repository"))
            }
        }
    }

    fun cancelInstallUpdateExtension(extension: Extension) {
        installer.cancelInstall(extension.pkgName)
    }

    /**
     * Sets to "installing" status of an extension installation.
     *
     * @param downloadId The id of the download.
     */
    fun setInstalling(downloadId: Long) {
        installer.updateInstallStep(downloadId, InstallStep.Installing)
    }

    fun updateInstallStep(downloadId: Long, step: InstallStep) {
        installer.updateInstallStep(downloadId, step)
    }

    /**
     * Uninstalls the extension that matches the given package name.
     *
     * @param extension The extension to uninstall.
     */
    fun uninstallExtension(extension: Extension.Installed) {
        if (extension.isJavaScript) {
            jsPackages.removeByPackage(extension.pkgName)
        } else {
            installer.uninstallApk(extension.pkgName)
        }
    }

    /**
     * Adds the given extension to the list of trusted extensions. It also loads in background the
     * now trusted extensions.
     *
     * @param extension the extension to trust
     */
    fun trust(extension: Extension.NotLoaded) {
        val reason = extension.reason as? Extension.NotLoaded.Reason.Untrusted ?: return
        notLoadedExtensionMapFlow.value[extension.pkgName] ?: return

        // Loading it again is left to the reload triggered by the trust change
        trustExtension.trust(extension.pkgName, extension.versionCode, reason.signatureHash)
    }

    /**
     * Registers the given extension in this and the source managers.
     *
     * @param extension The extension to be registered.
     */
    private fun registerExtension(extension: Extension.Loaded) {
        loadedExtensionMapFlow.update { it + extension }
    }

    /**
     * Unregisters the extension in this and the source managers given its package name. Note this
     * method is called for every uninstalled application in the system.
     *
     * @param pkgName The package name of the uninstalled application.
     */
    private fun unregisterExtension(pkgName: String) {
        loadedExtensionMapFlow.update { it - pkgName }
        notLoadedExtensionMapFlow.update { it - pkgName }
    }

    /**
     * Listener which receives events of the extensions being installed, updated or removed.
     */
    private inner class InstallationListener : ExtensionInstallReceiver.Listener {

        override suspend fun onExtensionLoaded(extension: Extension.Loaded) = loadMutex.withLock {
            context.confirmExtensionOrigin(extension)
            registerExtension(extension)
            notLoadedExtensionMapFlow.update { it - extension.pkgName }
            refreshStatuses()
        }

        override suspend fun onExtensionNotLoaded(extension: Extension.NotLoaded) = loadMutex.withLock {
            context.confirmExtensionOrigin(extension)
            loadedExtensionMapFlow.update { it - extension.pkgName }
            notLoadedExtensionMapFlow.update { it + extension }
            refreshStatuses()
        }

        override suspend fun onPackageUninstalled(pkgName: String) = loadMutex.withLock {
            ExtensionLoader.uninstallPrivateExtension(context, pkgName)
            unregisterExtension(pkgName)
            updatePendingUpdatesCount()
        }
    }

    /**
     * Derives what the store listings say about every installed extension, loaded or not. Without any
     * listing there's nothing to derive from, so they're left as they are rather than marked obsolete.
     */
    private fun refreshStatuses() {
        val available = availableExtensionListFlow.value
        loadedExtensionMapFlow.update { current ->
            current.mapValues { (_, extension) ->
                val assigned = extension.copy(
                    isObsolete = available.isNotEmpty() && extension.findListing(available) == null,
                    store = if (stores.isEmpty()) extension.store else extension.pickStore(),
                )
                assigned.copy(hasUpdate = assigned.findUpdate(available) != null)
            }
        }
        notLoadedExtensionMapFlow.update { current ->
            current.mapValues { (_, extension) ->
                extension.copy(
                    hasUpdate = false,
                    store = if (stores.isEmpty()) extension.store else extension.pickStore(),
                )
            }
        }
        updatePendingUpdatesCount()
    }

    /**
     * Several stores can share a signing key, so one that lists the extension names where it comes from better
     * than whichever of them was added first.
     */
    private fun Extension.Installed.pickStore(): ExtensionStore? {
        val signingStores = stores.filter { it.signingKey in signatures }
        signingStores.firstOrNull { it.indexUrl == context.extensionOrigin(pkgName) }?.let { return it }
        val listedBy = availableExtensionListFlow.value
            .filter { it.pkgName == pkgName }
            .mapTo(HashSet()) { it.store.indexUrl }
        return signingStores.firstOrNull { it.indexUrl in listedBy } ?: signingStores.firstOrNull()
    }

    private fun assignStores(stores: List<ExtensionStore>) {
        this.stores = stores
        loadedExtensionMapFlow.update { extensions ->
            extensions.mapValues { (_, extension) -> extension.copy(store = extension.pickStore()) }
        }
        notLoadedExtensionMapFlow.update { extensions ->
            extensions.mapValues { (_, extension) -> extension.copy(store = extension.pickStore()) }
        }
    }

    private fun updatePendingUpdatesCount() {
        val scriptUpdateCount = jsPackages.installedGroups("comic")
            .count {
                it.toLoadedExtension(availableExtensionListFlow.value).let { loaded ->
                    loaded.hasUpdate &&
                        !loaded.isObsolete
                }
            }
        val pendingUpdateCount =
            loadedExtensionMapFlow.value.values.count { it.hasUpdate && !it.isObsolete } + scriptUpdateCount
        preferences.extensionUpdatesCount.set(pendingUpdateCount)
        if (pendingUpdateCount == 0) {
            extensionUpdateNotifier.dismiss()
        }
    }

    private operator fun <T : Extension> Map<String, T>.plus(extension: T) = plus(extension.pkgName to extension)

    /**
     * Extensions are loaded in the background, so this flow only starts emitting once that finished.
     */
    private fun <T : Extension> StateFlow<Map<String, T>>.mapExtensionsWhenInitialized(): Flow<List<T>> {
        return onStart { initialized.await() }.map { it.values.toList() }
    }
}
