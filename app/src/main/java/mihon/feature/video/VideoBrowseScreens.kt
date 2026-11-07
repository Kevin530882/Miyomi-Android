package mihon.feature.video

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import eu.kanade.presentation.components.TabContent
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.util.system.LocaleHelper
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Keep
import mihon.icons.materialsymbols.rounded.Settings
import mihon.icons.materialsymbols.roundedfilled.Keep
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.TabText
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.coroutines.cancellation.CancellationException

@Composable
fun videoBrowseTab(
    query: String?,
): TabContent {
    val manager = LocalContext.current.appGraph.videoExtensions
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
        searchEnabled = true,
    ) { padding, _ ->
        val pager = androidx.compose.foundation.pager.rememberPagerState { 2 }
        val scope = rememberCoroutineScope()
        Column(Modifier.fillMaxSize()) {
            PrimaryTabRow(selectedTabIndex = pager.currentPage) {
                listOf(MR.strings.label_sources, MR.strings.label_extensions).forEachIndexed { index, title ->
                    Tab(selected = pager.currentPage == index, onClick = {
                        scope.launch { pager.animateScrollToPage(index) }
                    }, text = {
                        TabText(text = stringResource(title), badgeCount = if (index == 1) updates else null)
                    })
                }
            }
            androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.weight(1f)) { page ->
                if (page ==
                    0
                ) {
                    VideoSourcesContent(padding, query.orEmpty())
                } else {
                    VideoExtensionsContent(padding, query.orEmpty(), refreshError) { refreshError = null }
                }
            }
        }
    }
}

@Composable
private fun VideoSourcesContent(padding: PaddingValues, query: String) {
    val context = LocalContext.current
    val manager = context.appGraph.videoExtensions
    val installed by manager.installed.collectAsStateWithLifecycle()
    val pinned by manager.pinnedSources.collectAsStateWithLifecycle()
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
        .filter { it.name.contains(query, true) || it.lang.contains(query, true) }
        .sortedWith(compareBy({ it.id !in pinned }, { it.lang }, { it.name.lowercase() }))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
        error?.let { item { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) } }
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
                        if (source is ConfigurableAnimeSource) {
                            IconButton(onClick = { navigator.push(VideoSourceSettingsScreen(source.id)) }) {
                                Icon(MaterialSymbols.Rounded.Settings, stringResource(R.string.video_source_settings))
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
    query: String,
    refreshError: String?,
    clearRefreshError: () -> Unit,
) {
    val manager = LocalContext.current.appGraph.videoExtensions
    val navigator = LocalNavigator.currentOrThrow
    val scope = rememberCoroutineScope()
    val repositories by manager.repositories.collectAsStateWithLifecycle()
    val available by manager.available.collectAsStateWithLifecycle()
    val installed by manager.installed.collectAsStateWithLifecycle()
    val errors by manager.errors.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun runAction(action: suspend () -> Unit) {
        scope.launch {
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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
        item {
            TextButton(enabled = !busy, onClick = { runAction { manager.refresh() } }) {
                Text(stringResource(MR.strings.action_webview_refresh))
            }
            if (busy) CircularProgressIndicator(Modifier.padding(16.dp))
            refreshError?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            errors.forEach { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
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
        items(installed.filter { it.name.contains(query, true) }, key = { "installed:${it.pkg}" }) { extension ->
            val update = available.firstOrNull { it.pkgName == extension.pkg && it.versionCode > extension.versionCode }
            ListItem(
                headlineContent = { Text(extension.name) },
                leadingContent = { VideoExtensionLogo(extension.icon) },
                supportingContent = { Text(extension.error ?: "${extension.sources.size} sources") },
                trailingContent = {
                    Row {
                        if (update != null) {
                            TextButton(enabled = !busy, onClick = {
                                runAction { manager.install(update) }
                            }) { Text(stringResource(MR.strings.ext_update)) }
                        }
                        if (extension.private) {
                            TextButton(enabled = !busy, onClick = {
                                runAction { manager.uninstall(extension.pkg) }
                            }) { Text(stringResource(MR.strings.ext_uninstall)) }
                        }
                    }
                },
            )
        }
        item {
            Text(
                stringResource(R.string.video_available_extensions),
                Modifier.padding(16.dp),
                style = MaterialTheme.typography.titleSmall,
            )
        }
        available.filter { candidate -> installed.none { it.pkg == candidate.pkgName } }
            .filter { it.name.contains(query, true) || it.lang.contains(query, true) }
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
                    ListItem(
                        headlineContent = { Text(extension.name.substringAfter("Aniyomi: ")) },
                        leadingContent = { VideoExtensionLogo(extension.iconUrl) },
                        supportingContent = { Text("${extension.versionName} · ${extension.store.name}") },
                        trailingContent = {
                            TextButton(enabled = !busy, onClick = { runAction { manager.install(extension) } }) {
                                Text(stringResource(MR.strings.ext_install))
                            }
                        },
                    )
                }
            }
    }
}

@Composable
private fun VideoExtensionLogo(model: Any?) {
    val fallback = painterResource(R.mipmap.ic_default_source)
    coil3.compose.AsyncImage(model, null, Modifier.size(40.dp), placeholder = fallback, error = fallback)
}
