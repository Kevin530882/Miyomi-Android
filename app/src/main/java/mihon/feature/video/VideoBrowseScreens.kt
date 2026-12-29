package mihon.feature.video

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.browse.ExtensionScreen
import eu.kanade.presentation.browse.SourceOptionsDialog
import eu.kanade.presentation.browse.SourceUiModel
import eu.kanade.presentation.browse.SourcesScreen
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabContent
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.ui.browse.extension.ExtensionUiModel
import eu.kanade.tachiyomi.ui.browse.extension.ExtensionsViewModel
import eu.kanade.tachiyomi.ui.browse.source.SourcesViewModel
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceViewModel.Listing
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import eu.kanade.tachiyomi.util.system.LocaleHelper
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.FilterList
import mihon.icons.materialsymbols.rounded.TravelExplore
import tachiyomi.domain.source.model.Pins
import tachiyomi.domain.source.model.Source
import tachiyomi.domain.source.model.StubSource
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.TabText
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun videoBrowseTab(searchQuery: String?): TabContent {
    val context = LocalContext.current
    val manager = context.appGraph.videoExtensions
    val navigator = LocalNavigator.currentOrThrow
    LaunchedEffect(Unit) { manager.refresh() }
    val pager = androidx.compose.foundation.pager.rememberPagerState { 3 }
    val eligibleUpdates by manager.updates.collectAsStateWithLifecycle()
    val updates = eligibleUpdates.size.takeIf { it > 0 }
    var refreshError by remember { mutableStateOf<String?>(null) }
    return TabContent(
        titleRes = MR.strings.label_videos,
        badgeNumber = updates,
        searchEnabled = pager.currentPage == 1,
        actions = buildList {
            if (pager.currentPage == 0) {
                add(
                    AppBar.Action(
                        title = stringResource(MR.strings.action_global_search),
                        icon = MaterialSymbols.Rounded.TravelExplore,
                        onClick = { navigator.push(VideoGlobalSearchScreen()) },
                    ),
                )
            }
            add(
                AppBar.Action(
                    title = stringResource(MR.strings.action_filter),
                    icon = MaterialSymbols.Rounded.FilterList,
                    onClick = { navigator.push(VideoBrowseFilterScreen) },
                ),
            )
        },
    ) { padding, _ ->
        val scope = rememberCoroutineScope()
        Column(Modifier.fillMaxSize()) {
            PrimaryTabRow(selectedTabIndex = pager.currentPage) {
                listOf(MR.strings.label_sources, MR.strings.label_extensions, MR.strings.label_migration)
                    .forEachIndexed { index, title ->
                        Tab(selected = pager.currentPage == index, onClick = {
                            scope.launchUiAction(context) { pager.animateScrollToPage(index) }
                        }, text = {
                            TabText(text = stringResource(title), badgeCount = if (index == 1) updates else null)
                        })
                    }
            }
            HorizontalPager(pager, Modifier.weight(1f), verticalAlignment = Alignment.Top) { page ->
                if (page ==
                    0
                ) {
                    VideoSourcesContent(padding)
                } else if (page == 1) {
                    VideoExtensionsContent(padding, searchQuery.orEmpty(), refreshError) {
                        refreshError =
                            null
                    }
                } else {
                    VideoMigrationContent(padding)
                }
            }
        }
    }
}

@Composable
private fun VideoSourcesContent(padding: PaddingValues) {
    val context = LocalContext.current
    val manager = context.appGraph.videoExtensions
    val installed by manager.installed.collectAsStateWithLifecycle()
    val pinned by manager.pinnedSources.collectAsStateWithLifecycle()
    val hidden by manager.hiddenSources.collectAsStateWithLifecycle()
    val lastUsed by manager.lastUsedSource.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.currentOrThrow
    var selectedSource by remember { mutableStateOf<Source?>(null) }
    LaunchedEffect(Unit) { manager.loadInstalled() }
    val sources = installed.filter { it.error == null }.flatMap { it.sources }.distinctBy { it.id }
        .filter { it.id !in hidden }.sortedWith(compareBy({ it.lang }, { it.name.lowercase() }))
        .map {
            Source(
                it.id,
                it.lang,
                it.name,
                it.supportsLatest,
                false,
                pin = if (it.id in pinned) Pins.pinned else Pins.unpinned,
            )
        }
    val grouped = sources.groupBy {
        if (it.id in
            pinned
        ) {
            "pinned"
        } else {
            it.lang
        }
    }.toSortedMap(compareBy<String> { it != "pinned" }.thenBy { it.isEmpty() }.thenBy { it })
    val items = buildList<SourceUiModel> {
        sources.firstOrNull { it.id == lastUsed }?.let {
            add(SourceUiModel.Header("last_used"))
            add(SourceUiModel.Item(it.copy(isUsedLast = true)))
        }
        grouped.forEach { (language, group) ->
            add(SourceUiModel.Header(language))
            addAll(group.map { SourceUiModel.Item(it) })
        }
    }
    SourcesScreen(
        state = SourcesViewModel.State(isLoading = false, items = items),
        contentPadding = padding,
        onClickItem = { source, listing ->
            manager.recordSourceUsed(source.id)
            navigator.push(VideoSourceScreen(source.id, startWithLatest = listing == Listing.Latest))
        },
        onClickPin = { manager.togglePin(it.id) },
        onLongClickItem = { selectedSource = it },
        sourceIcon = { source ->
            VideoExtensionLogo(
                installed.firstOrNull { extension ->
                    extension.sources.any {
                        it.id ==
                            source.id
                    }
                }?.icon,
            )
        },
    )
    selectedSource?.let { source ->
        SourceOptionsDialog(
            source,
            onClickPin = {
                manager.togglePin(source.id)
                selectedSource = null
            },
            onClickDisable = {
                manager.toggleSource(source.id)
                selectedSource = null
            },
            onDismiss = { selectedSource = null },
        )
    }
}

@Composable
private fun VideoExtensionsContent(
    padding: PaddingValues,
    query: String,
    refreshError: String?,
    clearRefreshError: () -> Unit,
) {
    val context = LocalContext.current
    val manager = context.appGraph.videoExtensions
    val navigator = LocalNavigator.currentOrThrow
    val scope = rememberCoroutineScope()
    val available by manager.available.collectAsStateWithLifecycle()
    val catalog by manager.catalogState.collectAsStateWithLifecycle()
    val installed by manager.installed.collectAsStateWithLifecycle()
    val errors by manager.errors.collectAsStateWithLifecycle()
    val updates by manager.updates.collectAsStateWithLifecycle()
    var installing by remember { mutableStateOf<String?>(null) }
    var installJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var pendingJsInstall by remember { mutableStateOf<List<Extension.Available>?>(null) }
    var uninstall by remember { mutableStateOf<Extension.Installed?>(null) }
    fun performInstallAll(extensions: List<Extension.Available>) {
        if (installJob?.isActive == true) return
        installJob = scope.launchUiAction(context) {
            try {
                extensions.forEach { extension ->
                    installing = extension.pkgName
                    manager.install(extension)
                }
            } finally {
                installing = null
            }
        }
    }
    fun installAll(extensions: List<Extension.Available>) {
        if (installJob?.isActive == true) return
        if (extensions.any { it.isJavaScript }) {
            pendingJsInstall = extensions
        } else {
            performInstallAll(extensions)
        }
    }
    fun install(extension: Extension.Available) = installAll(listOf(extension))
    fun requestUninstall(extension: Extension.Installed) {
        if (extension.isShared) {
            context.startActivity(
                android.content.Intent(
                    android.content.Intent.ACTION_DELETE,
                    android.net.Uri.parse("package:${extension.pkgName}"),
                ),
            )
        } else {
            uninstall = extension
        }
    }
    val predicate = remember(query, installed) {
        eu.kanade.domain.extension.interactor.extensionSearchQueryPredicate(query) { source ->
            (installed.flatMap { it.sources }.firstOrNull { it.id == source.id } as? AnimeHttpSource)?.baseUrl
        }
    }
    fun item(extension: Extension) = ExtensionUiModel.Item(
        extension,
        if (extension.pkgName == installing) InstallStep.Installing else InstallStep.Idle,
    )
    val adapted = installed.map { extension ->
        val update = manager.listing(extension, available)
        if (extension.error == null) {
            Extension.Loaded(
                name = extension.name, pkgName = extension.pkg, versionName = extension.versionName,
                versionCode = extension.versionCode, libVersion = extension.libVersion,
                lang = extension.sources.map {
                    it.lang
                }.distinct().singleOrNull().orEmpty(),
                contentWarning = extension.contentWarning,
                isShared = !extension.private, signatures = extension.signatures, pkgFactory = null,
                sources = extension.sources.map { StubSource(it.id, it.lang, it.name) },
                hasUpdate = updates.any { it.pkgName == extension.pkg }, store = update?.store,
                isJavaScript = extension.isJavaScript,
                sourceRepositoryUrl = extension.sourceRepositoryUrl,
            )
        } else {
            Extension.NotLoaded(
                name = extension.name,
                pkgName = extension.pkg,
                versionName = extension.versionName,
                versionCode = extension.versionCode,
                libVersion = extension.libVersion,
                isShared = !extension.private,
                contentWarning = extension.contentWarning,
                signatures = extension.signatures, store = update?.store,
                hasUpdate = false,
                reason = Extension.NotLoaded.Reason.Failed(extension.error, ""),
            )
        }
    }
    val groups = buildMap<ExtensionUiModel.Header, List<ExtensionUiModel.Item>> {
        val updates = adapted.filter { it.hasUpdate }.filter(predicate)
        if (updates.isNotEmpty()) {
            put(
                ExtensionUiModel.Header.Resource(MR.strings.ext_updates_pending),
                updates.map(::item),
            )
        }
        val failed = adapted.filterIsInstance<Extension.NotLoaded>().filterNot { it.hasUpdate }.filter(predicate)
        if (failed.isNotEmpty()) put(ExtensionUiModel.Header.Resource(MR.strings.ext_not_loaded), failed.map(::item))
        val loaded = adapted.filterIsInstance<Extension.Loaded>().filterNot { it.hasUpdate }.filter(predicate)
        if (loaded.isNotEmpty()) put(ExtensionUiModel.Header.Resource(MR.strings.ext_installed), loaded.map(::item))
        available.filter { candidate -> installed.none { it.pkg == candidate.pkgName } }.filter(predicate)
            .groupBy { it.lang }.toSortedMap(LocaleHelper.comparator).forEach { (language, group) ->
                put(
                    ExtensionUiModel.Header.Text(LocaleHelper.getSourceDisplayName(language, context)),
                    group.map(::item),
                )
            }
    }
    VideoErrorToast(refreshError ?: errors.firstOrNull())
    ExtensionScreen(
        state = ExtensionsViewModel.State(
            isLoading = false,
            isRefreshing = catalog.loading,
            items = groups,
            updates = adapted.count {
                it.hasUpdate
            },
            installer = context.appGraph.basePreferences.extensionInstaller.get(),
            searchQuery = query,
        ),
        contentPadding = padding, searchQuery = query,
        onLongClickItem = { extension ->
            when (extension) {
                is Extension.Available -> install(extension)
                is Extension.Installed -> requestUninstall(extension)
            }
        },
        onClickItemCancel = { installJob?.cancel() },
        onOpenWebView = { extension ->
            extension.sources.firstOrNull()?.baseUrl?.let {
                navigator.push(WebViewScreen(url = it, initialTitle = extension.name))
            }
        },
        onInstallExtension = ::install,
        onUninstallExtension = ::requestUninstall,
        onUpdateExtension = { extension -> updates.firstOrNull { it.pkgName == extension.pkgName }?.let(::install) },
        onTrustExtension = { navigator.push(VideoExtensionDetailsScreen(it.pkgName)) },
        onOpenExtension = { navigator.push(VideoExtensionDetailsScreen(it.pkgName)) },
        onClickUpdateAll = {
            installAll(updates)
        },
        onRefresh = {
            clearRefreshError()
            scope.launchUiAction(context) { manager.refresh() }
        },
        onOpenStores = { navigator.push(VideoRepositoriesScreen) },
        onOpenNotLoaded = { navigator.push(VideoExtensionDetailsScreen(it.pkgName)) },
        iconProvider = { extension, modifier ->
            val model =
                installed.firstOrNull { it.pkg == extension.pkgName }?.icon
                    ?: (extension as? Extension.Available)?.iconUrl
            val fallback = painterResource(R.mipmap.ic_default_source)
            AsyncImage(model, null, modifier, placeholder = fallback, error = fallback)
        },
    )
    pendingJsInstall?.let { extensions ->
        AlertDialog(
            onDismissRequest = { pendingJsInstall = null },
            title = { Text("Trust JavaScript extension?") },
            text = {
                Text(
                    "These scripts can make web requests and store source preferences. " +
                        "Install only code you trust.\n\n" +
                        extensions.joinToString("\n") { it.name } +
                        "\n\nRepository: ${extensions.first().store.indexUrl}",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingJsInstall = null
                    performInstallAll(extensions)
                }) { Text("Trust and install") }
            },
            dismissButton = {
                TextButton(onClick = { pendingJsInstall = null }) { Text("Cancel") }
            },
        )
    }
    uninstall?.let { extension ->
        eu.kanade.tachiyomi.ui.browse.extension.ExtensionUninstallConfirmation(
            extensionName = extension.name,
            onClickConfirm = { scope.launchUiAction(context) { manager.uninstall(extension.pkgName) } },
            onDismissRequest = { uninstall = null },
        )
    }
}

@Composable
private fun VideoExtensionLogo(model: Any?) {
    val fallback = painterResource(R.mipmap.ic_default_source)
    AsyncImage(model, null, Modifier.size(48.dp), placeholder = fallback, error = fallback)
}
