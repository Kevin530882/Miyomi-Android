package mihon.feature.video

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.browse.components.BaseBrowseItem
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabContent
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.util.system.LocaleHelper
import eu.kanade.tachiyomi.util.system.openInBrowser
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Download
import mihon.icons.materialsymbols.rounded.FilterList
import mihon.icons.materialsymbols.rounded.Keep
import mihon.icons.materialsymbols.rounded.Public
import mihon.icons.materialsymbols.rounded.Settings
import mihon.icons.materialsymbols.rounded.TravelExplore
import mihon.icons.materialsymbols.roundedfilled.Keep
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.TabText
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.coroutines.cancellation.CancellationException

@Composable
fun videoBrowseTab(): TabContent {
    val context = LocalContext.current
    val manager = context.appGraph.videoExtensions
    val navigator = LocalNavigator.currentOrThrow
    val pager = androidx.compose.foundation.pager.rememberPagerState { 3 }
    val available by manager.available.collectAsStateWithLifecycle()
    val installed by manager.installed.collectAsStateWithLifecycle()
    val updates = installed.count { extension ->
        available.any { it.pkgName == extension.pkg && it.versionCode > extension.versionCode }
    }.takeIf { it > 0 }
    var refreshError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(manager) {
        try {
            manager.refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            refreshError = e.message
        }
    }
    return TabContent(
        titleRes = MR.strings.label_videos,
        badgeNumber = updates,
        searchEnabled = false,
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
            androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.weight(1f)) { page ->
                if (page ==
                    0
                ) {
                    VideoSourcesContent(padding)
                } else if (page == 1) {
                    VideoExtensionsContent(padding, refreshError) { refreshError = null }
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
    val navigator = LocalNavigator.currentOrThrow
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        try {
            manager.loadInstalled()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message
        }
    }
    val sources = installed.filter { it.error == null }.flatMap { it.sources }.distinctBy { it.id }
        .filter { it.id !in hidden }
        .sortedWith(compareBy({ it.id !in pinned }, { it.lang }, { it.name.lowercase() }))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
        item { VideoErrorToast(error) }
        if (sources.isEmpty()) {
            item { Text(stringResource(R.string.video_sources_empty), Modifier.padding(16.dp)) }
        }
        sources.groupBy { if (it.id in pinned) "pinned" else it.lang }.forEach { (language, group) ->
            item(key = "header:$language") {
                Text(
                    if (language == "pinned") {
                        stringResource(MR.strings.pinned_sources)
                    } else {
                        LocaleHelper.getSourceDisplayName(language, context)
                    },
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            items(group, key = { it.id }) { source ->
                BaseBrowseItem(
                    onClickItem = { navigator.push(VideoSourceScreen(source.id)) },
                    onLongClickItem = { manager.togglePin(source.id) },
                    icon = {
                        VideoExtensionLogo(
                            installed.firstOrNull { extension ->
                                extension.sources.any {
                                    it.id ==
                                        source.id
                                }
                            }?.icon,
                        )
                    },
                    content = {
                        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                            Text(
                                source.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                LocaleHelper.getSourceDisplayName(source.lang, context),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    },
                    action = {
                        if (source.supportsLatest) {
                            TextButton(onClick = {
                                navigator.push(VideoSourceScreen(source.id, startWithLatest = true))
                            }) {
                                Text(stringResource(MR.strings.latest))
                            }
                        }
                        IconButton(onClick = { manager.togglePin(source.id) }) {
                            Icon(
                                if (source.id in pinned) {
                                    MaterialSymbols.RoundedFilled.Keep
                                } else {
                                    MaterialSymbols.Rounded.Keep
                                },
                                stringResource(R.string.video_pin_source),
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun VideoExtensionsContent(
    padding: PaddingValues,
    refreshError: String?,
    clearRefreshError: () -> Unit,
) {
    val context = LocalContext.current
    val manager = context.appGraph.videoExtensions
    val scope = rememberCoroutineScope()
    val repositories by manager.repositories.collectAsStateWithLifecycle()
    val available by manager.available.collectAsStateWithLifecycle()
    val installed by manager.installed.collectAsStateWithLifecycle()
    val errors by manager.errors.collectAsStateWithLifecycle()
    val hidden by manager.hiddenSources.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun runAction(action: suspend () -> Unit) {
        scope.launchUiAction(context) {
            busy = true
            error = null
            clearRefreshError()
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Video extension operation failed"
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(Unit) { runAction { manager.refresh() } }
    VideoErrorToast(error ?: refreshError ?: errors.firstOrNull())
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            query,
            { query = it },
            Modifier.fillMaxWidth().padding(12.dp),
            label = { Text("Search extensions") },
            singleLine = true,
        )
        PullToRefreshBox(
            isRefreshing = busy,
            onRefresh = { if (!busy) runAction { manager.refresh() } },
            modifier = Modifier.weight(1f),
        ) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                item {
                    if (repositories.isEmpty()) {
                        Text(stringResource(R.string.video_repositories_hint), Modifier.padding(16.dp))
                    }
                }
                item {
                    Text(
                        stringResource(MR.strings.ext_installed),
                        Modifier.padding(16.dp),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                items(
                    installed.filter {
                        it.name.contains(query, true)
                    },
                    key = { "installed:${it.pkg}" },
                ) { extension ->
                    VideoInstalledExtensionRow(extension, available, busy) { update ->
                        runAction { manager.install(update) }
                    }
                }

                item {
                    Text(
                        stringResource(R.string.video_available_extensions),
                        Modifier.padding(16.dp),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                available.filter { candidate -> installed.none { it.pkg == candidate.pkgName } }
                    .filter {
                        (it.name.contains(query, true) || it.lang.contains(query, true)) &&
                            (it.sources.isEmpty() || it.sources.any { source -> source.id !in hidden })
                    }
                    .sortedWith(compareBy({ it.lang }, { it.name.lowercase() }))
                    .groupBy { it.lang }.forEach { (lang, extensions) ->
                        item(key = "language:$lang") {
                            Text(
                                LocaleHelper.getSourceDisplayName(lang, LocalContext.current),
                                Modifier.padding(16.dp),
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                        items(extensions, key = { "${it.store.indexUrl}:${it.pkgName}" }) { extension ->
                            VideoAvailableExtensionRow(extension, busy) { runAction { manager.install(extension) } }
                        }
                    }
            }
        }
    }
}

@Composable
private fun VideoExtensionLogo(model: Any?) {
    val fallback = painterResource(R.mipmap.ic_default_source)
    coil3.compose.AsyncImage(model, null, Modifier.size(40.dp), placeholder = fallback, error = fallback)
}

@Composable
private fun VideoInstalledExtensionRow(
    extension: InstalledVideoExtension,
    available: List<eu.kanade.tachiyomi.extension.model.Extension.Available>,
    busy: Boolean,
    install: (eu.kanade.tachiyomi.extension.model.Extension.Available) -> Unit,
) {
    val context = LocalContext.current
    val navigator = LocalNavigator.currentOrThrow
    val update = available.firstOrNull { it.pkgName == extension.pkg && it.versionCode > extension.versionCode }
    BaseBrowseItem(
        onClickItem = { navigator.push(VideoExtensionDetailsScreen(extension.pkg)) },
        icon = { VideoExtensionLogo(extension.icon) },
        content = {
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(
                    extension.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                available.firstOrNull { it.pkgName == extension.pkg }?.store?.name?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    if (extension.error == null) "Version ${extension.versionCode}" else "Extension unavailable",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        action = {
            Row {
                if (update != null) {
                    TextButton(enabled = !busy, onClick = { install(update) }) {
                        Text(stringResource(MR.strings.ext_update))
                    }
                }
                IconButton(onClick = { navigator.push(VideoExtensionDetailsScreen(extension.pkg)) }) {
                    Icon(MaterialSymbols.Rounded.Settings, "Extension settings")
                }
                val website = extension.sources.filterIsInstance<AnimeHttpSource>().firstOrNull()?.baseUrl
                if (!website.isNullOrBlank()) {
                    IconButton(onClick = { context.openInBrowser(website) }) {
                        Icon(MaterialSymbols.Rounded.Public, "Source website")
                    }
                }
            }
        },
    )
}

@Composable
private fun VideoAvailableExtensionRow(
    extension: eu.kanade.tachiyomi.extension.model.Extension.Available,
    busy: Boolean,
    install: () -> Unit,
) {
    val context = LocalContext.current
    BaseBrowseItem(
        onClickItem = { if (!busy) install() },
        icon = { VideoExtensionLogo(extension.iconUrl) },
        content = {
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(
                    extension.name.substringAfter("Aniyomi: "),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(extension.store.name, style = MaterialTheme.typography.bodySmall)
                Text("${extension.versionName} - ${extension.lang}", style = MaterialTheme.typography.bodySmall)
            }
        },
        action = {
            Row {
                extension.sources.firstOrNull { it.baseUrl.isNotBlank() }?.baseUrl?.let { website ->
                    IconButton(onClick = { context.openInBrowser(website) }) {
                        Icon(MaterialSymbols.Rounded.Public, "Source website")
                    }
                }
                IconButton(enabled = !busy, onClick = install) {
                    Icon(MaterialSymbols.Rounded.Download, stringResource(MR.strings.ext_install))
                }
            }
        },
    )
}
