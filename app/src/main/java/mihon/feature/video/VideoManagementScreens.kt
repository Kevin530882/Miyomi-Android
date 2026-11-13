package mihon.feature.video

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.browse.ContentWarningDialog
import eu.kanade.presentation.browse.DetailsHeader
import eu.kanade.presentation.browse.components.GlobalSearchCardRow
import eu.kanade.presentation.browse.components.GlobalSearchErrorResultItem
import eu.kanade.presentation.browse.components.GlobalSearchLoadingResultItem
import eu.kanade.presentation.browse.components.GlobalSearchResultItem
import eu.kanade.presentation.browse.components.GlobalSearchToolbar
import eu.kanade.presentation.browse.components.label
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.AppBarTitle
import eu.kanade.presentation.components.MigrationDataDialog
import eu.kanade.presentation.components.SearchToolbar
import eu.kanade.presentation.library.components.MangaComfortableGridItem
import eu.kanade.presentation.more.settings.widget.TextPreferenceWidget
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SourceFilter
import eu.kanade.tachiyomi.util.system.LocaleHelper
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import mihon.domain.extension.model.ContentWarning
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Settings
import okhttp3.HttpUrl.Companion.toHttpUrl
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.LabeledCheckbox
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.util.collectAsState
import kotlin.coroutines.cancellation.CancellationException

@Composable
internal fun VideoErrorToast(message: String?) {
    val context = LocalContext.current
    LaunchedEffect(message) { if (!message.isNullOrBlank()) context.toast(message.lineSequence().first().take(180)) }
}

data object VideoBrowseFilterScreen : Screen() {
    @Composable override fun Content() {
        val context = LocalContext.current
        val manager = context.appGraph.videoExtensions
        val installed by manager.installed.collectAsStateWithLifecycle()
        val available by manager.available.collectAsStateWithLifecycle()
        val hidden by manager.hiddenSources.collectAsStateWithLifecycle()
        val navigator = LocalNavigator.currentOrThrow
        val sources = (
            installed.flatMap { it.sources }.map { Triple(it.id, it.name, it.lang) } +
                available.flatMap { it.sources }.map { Triple(it.id, it.name, it.lang) }
            ).distinctBy { it.first }
        Scaffold(topBar = { AppBar(title = "Video source filters", navigateUp = navigator::pop) }) { padding ->
            LazyColumn(contentPadding = padding) {
                sources.groupBy { it.third }.toSortedMap().forEach { (language, group) ->
                    item(key = "language:$language") {
                        ListItem(headlineContent = { Text(language.uppercase()) }, trailingContent = {
                            val enabled = group.any { it.first !in hidden }
                            Checkbox(enabled, { checked ->
                                group.filter { (it.first !in hidden) != checked }.forEach {
                                    manager.toggleSource(it.first)
                                }
                            })
                        })
                    }
                    items(group, key = { it.first }) { source ->
                        ListItem(headlineContent = { Text(source.second) }, trailingContent = {
                            Checkbox(source.first !in hidden, { manager.toggleSource(source.first) })
                        }, modifier = Modifier.clickable { manager.toggleSource(source.first) })
                    }
                }
            }
        }
    }
}

data class VideoExtensionDetailsScreen(val pkg: String) : Screen() {
    @Composable override fun Content() {
        val context = LocalContext.current
        val manager = context.appGraph.videoExtensions
        val installed by manager.installed.collectAsStateWithLifecycle()
        val extension = installed.firstOrNull { it.pkg == pkg }
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        val uninstaller = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
        ) {
            scope.launchUiAction(context) {
                manager.loadInstalled()
                if (manager.installed.value.none { it.pkg == pkg }) navigator.pop()
            }
        }
        var uninstall by remember { mutableStateOf(false) }
        VideoErrorToast(extension?.error)
        val available by manager.available.collectAsStateWithLifecycle()
        val hidden by manager.hiddenSources.collectAsStateWithLifecycle()
        val incognito by context.appGraph.sourcePreferences.incognitoExtensions.collectAsState()
        var showWarning by remember { mutableStateOf(false) }
        var expandedSource by remember { mutableStateOf<Long?>(null) }
        Scaffold(topBar = {
            AppBar(
                title = tachiyomi.presentation.core.i18n.stringResource(MR.strings.label_extension_info),
                navigateUp = navigator::pop,
                actions = {
                    AppBarActions(
                        listOf(
                            AppBar.OverflowAction("Clear cookies", {
                                extension?.sources?.filterIsInstance<AnimeHttpSource>()?.map {
                                    it.baseUrl
                                }?.distinct()?.forEach { url ->
                                    scope.launchUiAction(context) {
                                        context.appGraph.networkHelper.cookieJar.remove(url.toHttpUrl())
                                    }
                                }
                            }),
                            AppBar.OverflowAction("Enable all", {
                                extension?.sources?.filter { it.id in hidden }?.forEach { manager.toggleSource(it.id) }
                            }),
                            AppBar.OverflowAction("Disable all", {
                                extension?.sources?.filter { it.id !in hidden }?.forEach { manager.toggleSource(it.id) }
                            }),
                        ),
                    )
                },
            )
        }) { padding ->
            LazyColumn(contentPadding = padding) {
                extension?.let { ext ->
                    val listing = manager.listing(ext, available)
                    val store =
                        listing?.store
                            ?: manager.repositories.value.firstOrNull { it.signingKey in ext.signatures }?.toStore()
                    item {
                        DetailsHeader(
                            extension = Extension.Loaded(
                                name = ext.name, pkgName = pkg,
                                versionName =
                                ext.versionName.ifEmpty { ext.versionCode.toString() },
                                versionCode = ext.versionCode, libVersion = ext.libVersion,
                                lang = ext.sources.map { it.lang }.distinct().singleOrNull() ?: "all",
                                contentWarning = ext.contentWarning,
                                isShared = !ext.private,
                                signatures = ext.signatures,
                                pkgFactory = null,
                                sources = emptyList(),
                                store = store,
                            ),
                            extIncognitoMode = pkg in incognito,
                            onClickStore = store?.contact?.website?.let { website ->
                                { context.openInBrowser(website) }
                            },
                            onClickContentWarning = { showWarning = true },
                            onClickUninstall = { uninstall = true },
                            onClickAppInfo = if (ext.private) {
                                null
                            } else {
                                (
                                    {
                                        context.startActivity(
                                            Intent(
                                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.parse("package:$pkg"),
                                            ),
                                        )
                                    }
                                    )
                            },
                            onExtIncognitoChange = { enabled ->
                                context.appGraph.sourcePreferences.incognitoExtensions.set(
                                    if (enabled) {
                                        incognito + pkg
                                    } else {
                                        incognito -
                                            pkg
                                    },
                                )
                            },
                            icon = { AsyncImage(ext.icon, null, Modifier.size(112.dp)) },
                        )
                    }
                    ext.error?.let { message ->
                        item {
                            Column(Modifier.padding(16.dp)) {
                                Text(message, color = androidx.compose.material3.MaterialTheme.colorScheme.error)
                                TextButton(onClick = {
                                    scope.launchUiAction(context) { manager.reloadExtension(pkg) }
                                }) {
                                    Text(tachiyomi.presentation.core.i18n.stringResource(MR.strings.action_retry))
                                }
                                if (listing != null && listing.versionCode >= ext.versionCode) {
                                    TextButton(onClick = {
                                        scope.launchUiAction(context) { manager.install(listing) }
                                    }) {
                                        Text(
                                            androidx.compose.ui.res.stringResource(
                                                eu.kanade.tachiyomi.R.string.extension_reinstall,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    items(ext.sources, key = { it.id }) { source ->
                        TextPreferenceWidget(
                            title = if (ext.sources.size > 1 && ext.sources.map { it.name }.distinct().size > 1) {
                                source.toString()
                            } else {
                                LocaleHelper.getSourceDisplayName(source.lang, context)
                            },
                            onPreferenceClick = { manager.toggleSource(source.id) },
                            widget = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (source is ConfigurableAnimeSource) {
                                        IconButton(onClick = {
                                            expandedSource =
                                                if (expandedSource == source.id) null else source.id
                                        }) {
                                            Icon(MaterialSymbols.Rounded.Settings, "Source settings")
                                        }
                                    }
                                    Switch(source.id !in hidden, { manager.toggleSource(source.id) })
                                }
                            },
                        )
                        if (expandedSource == source.id && source is ConfigurableAnimeSource) {
                            VideoSourcePreferences(source.id, Modifier.fillMaxWidth().height(320.dp))
                        }
                    }
                }
            }
        }
        if (showWarning) {
            extension?.contentWarning?.label?.let { label ->
                ContentWarningDialog(label.title, label.description) { showWarning = false }
            }
        }
        if (uninstall) {
            AlertDialog(
                onDismissRequest = { uninstall = false },
                title = { Text("Uninstall extension?") },
                text = { Text("Saved videos and watch progress will remain in your library.") },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launchUiAction(context) {
                            try {
                                if (extension?.private == true) {
                                    manager.uninstall(pkg)
                                    navigator.pop()
                                } else {
                                    uninstaller.launch(
                                        Intent(
                                            Intent.ACTION_DELETE,
                                            Uri.parse("package:$pkg"),
                                        ),
                                    )
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                context.toast(e.message)
                            }
                            uninstall = false
                        }
                    }) { Text("Uninstall") }
                },
                dismissButton = { TextButton(onClick = { uninstall = false }) { Text("Cancel") } },
            )
        }
    }
}

data class VideoGlobalSearchScreen(
    val initialQuery: String = "",
    val migrateTitleId: Long? = null,
    val remainingTitleIds: List<Long> = emptyList(),
    val selectedSourceIds: List<Long>? = null,
) : Screen() {
    @Composable override fun Content() {
        val context = LocalContext.current
        val graph = context.appGraph
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        val installed by graph.videoExtensions.installed.collectAsStateWithLifecycle()
        var query by rememberSaveable { mutableStateOf<String?>(initialQuery) }
        var results by remember { mutableStateOf(emptyMap<Long, List<VideoTitle>>()) }
        var sourceNames by remember { mutableStateOf(emptyMap<Long, String>()) }
        var loading by remember { mutableStateOf(false) }
        var onlyResults by rememberSaveable { mutableStateOf(false) }
        var searchErrors by remember { mutableStateOf(emptyMap<Long, String>()) }
        var candidate by remember { mutableStateOf<VideoTitle?>(null) }
        LaunchedEffect(query) {
            results = emptyMap()
            searchErrors = emptyMap()
            sourceNames = emptyMap()
            loading = false
            if (query.isNullOrBlank()) return@LaunchedEffect
            delay(400)
            loading = true
            try {
                graph.videoExtensions.loadInstalled()
                val original = migrateTitleId?.let { graph.videoStore.title(it) }
                val sources = graph.videoExtensions.installed.value.filter { it.error == null }.flatMap { it.sources }
                    .distinctBy { it.id }.filter {
                        it.id != original?.sourceId &&
                            (
                                selectedSourceIds?.contains(
                                    it.id,
                                ) ?: (it.id !in graph.videoExtensions.hiddenSources.value)
                                )
                    }.sortedBy { selectedSourceIds?.indexOf(it.id) ?: 0 }
                sourceNames = sources.associate { it.id to it.name }
                val semaphore = Semaphore(4)
                sources.forEach { source ->
                    launch {
                        semaphore.withPermit {
                            try {
                                val titles = kotlinx.coroutines.withTimeoutOrNull(30_000) {
                                    searchVideoSource(source, query.orEmpty().trim())
                                } ?: error("Search timed out. Try the source directly.")
                                results = results + (source.id to titles)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                if (e is VirtualMachineError || e is ThreadDeath) throw e
                                searchErrors = searchErrors + (source.id to (e.message ?: "Search failed"))
                                context.toast("${source.name}: ${e.message.orEmpty().take(100)}")
                                results = results + (source.id to emptyList())
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                context.toast(e.message)
            } finally {
                loading = false
            }
        }
        fun choose(title: VideoTitle) {
            if (migrateTitleId != null) {
                candidate = title
            } else {
                scope.launchUiAction(context) {
                    val saved = graph.videoStore.find(title.sourceId, title.url) ?: graph.videoStore.save(title)
                    navigator.push(VideoDetailsScreen(saved.id))
                }
            }
        }
        Scaffold(topBar = { scrollBehavior ->
            if (migrateTitleId != null) {
                GlobalSearchToolbar(
                    searchQuery = query, progress = results.size, total = sourceNames.size,
                    navigateUp = navigator::pop, onChangeSearchQuery = { query = it }, onSearch = { query = it },
                    hideSourceFilter = true,
                    sourceFilter = SourceFilter.All,
                    onChangeSearchFilter = {}, onlyShowHasResults = onlyResults,
                    onToggleResults = { onlyResults = !onlyResults }, scrollBehavior = scrollBehavior,
                )
            } else {
                SearchToolbar(
                    searchQuery = query,
                    onChangeSearchQuery = { query = it },
                    titleContent = { AppBarTitle("Global video search") },
                    navigateUp = navigator::pop,
                )
            }
        }) { padding ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                sourceNames.filter { (id, _) ->
                    !onlyResults || !results[id].isNullOrEmpty()
                }.forEach { (source, name) ->
                    item(key = "source:$source") {
                        if (migrateTitleId != null) {
                            val lang = installed.flatMap { it.sources }.firstOrNull {
                                it.id ==
                                    source
                            }?.lang.orEmpty()
                            GlobalSearchResultItem(name, LocaleHelper.getLocalizedDisplayName(lang), {
                                navigator.push(
                                    VideoMigrationSourceSearchScreen(
                                        source,
                                        query.orEmpty(),
                                        migrateTitleId,
                                        remainingTitleIds,
                                        selectedSourceIds,
                                    ),
                                )
                            }) {
                                when {
                                    source in searchErrors -> GlobalSearchErrorResultItem(searchErrors[source])
                                    source !in results -> GlobalSearchLoadingResultItem()
                                    else -> GlobalSearchCardRow(items = results[source].orEmpty()) { title ->
                                        Box(Modifier.width(96.dp)) {
                                            MangaComfortableGridItem(
                                                coverData = MangaCover(
                                                    title.id,
                                                    title.sourceId,
                                                    title.favorite,
                                                    title.cover,
                                                    null,
                                                ),
                                                title = title.title,
                                                titleMaxLines = 3,
                                                onClick = {
                                                    choose(title)
                                                },
                                                onLongClick = { choose(title) },
                                                coverContent = {
                                                    VideoArtwork(
                                                        title,
                                                        modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f),
                                                    )
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            Text("$name: ${results[source]?.size ?: "Searching"}", Modifier.padding(16.dp))
                        }
                    }
                    if (migrateTitleId ==
                        null
                    ) {
                        items(results[source].orEmpty(), key = { "$source:${it.url}" }) { title ->
                            VideoTitleRow(title) { choose(title) }
                        }
                    }
                }
                if (sourceNames.isEmpty() && loading) item { CircularProgressIndicator(Modifier.padding(16.dp)) }
            }
        }
        if (migrateTitleId !=
            null
        ) {
            VideoMigrationDialogs(migrateTitleId, candidate, {
                candidate = it
            }, remainingTitleIds, selectedSourceIds)
        }
    }
}

@Composable
internal fun VideoMigrationDialogs(
    migrateTitleId: Long,
    candidate: VideoTitle?,
    onCandidate: (VideoTitle?) -> Unit,
    remainingTitleIds: List<Long>,
    selectedSourceIds: List<Long>?,
) {
    val context = LocalContext.current
    val graph = context.appGraph
    val navigator = LocalNavigator.currentOrThrow
    val scope = rememberCoroutineScope()
    var seasonChoices by remember { mutableStateOf(emptyList<VideoTitle>()) }
    var migrating by remember { mutableStateOf(false) }
    var progress by rememberSaveable { mutableStateOf(true) }
    var categories by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(candidate?.sourceId, candidate?.url) {
        progress = true
        categories = true
    }
    candidate?.let { target ->
        fun migrate(copy: Boolean) {
            if (migrating) return
            migrating = true
            scope.launchUiAction(context) {
                try {
                    val saved = graph.videoStore.find(target.sourceId, target.url)
                        ?: graph.videoStore.save(target)
                    val seasons = graph.videoLibrary.refresh(saved)
                    if (seasons.isNotEmpty() && graph.videoStore.episodes(migrateTitleId).isNotEmpty()) {
                        onCandidate(null)
                        seasonChoices = orderedVideoSeasons(seasons)
                        return@launchUiAction
                    }
                    graph.videoStore.migrate(
                        migrateTitleId,
                        saved.id,
                        copy,
                        progress,
                        categories,
                        true,
                    )
                    onCandidate(null)
                    val next = remainingTitleIds.firstOrNull()?.let { graph.videoStore.title(it) }
                    if (next !=
                        null
                    ) {
                        navigator.replace(
                            VideoGlobalSearchScreen(
                                next.title,
                                next.id,
                                remainingTitleIds.drop(1),
                                selectedSourceIds,
                            ),
                        )
                    } else {
                        navigator.replace(VideoDetailsScreen(saved.id))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    context.toast(e.message)
                } finally {
                    migrating = false
                }
            }
        }
        MigrationDataDialog(
            onDismissRequest = { onCandidate(null) },
            onShowEntry = {
                scope.launchUiAction(context) {
                    val saved = graph.videoStore.find(target.sourceId, target.url) ?: graph.videoStore.save(target)
                    navigator.push(VideoDetailsScreen(saved.id))
                }
            },
            onCopy = { migrate(true) },
            onMigrate = { migrate(false) },
            enabled = !migrating,
        ) {
            LabeledCheckbox(
                label = androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.video_episodes),
                checked = progress,
                enabled = !migrating,
                onCheckedChange = { progress = it },
            )
            LabeledCheckbox(
                label = tachiyomi.presentation.core.i18n.stringResource(MR.strings.categories),
                checked = categories,
                enabled = !migrating,
                onCheckedChange = { categories = it },
            )
            if (migrating) CircularProgressIndicator()
        }
    }

    if (seasonChoices.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { seasonChoices = emptyList() },
            title = { Text("Choose the matching target season") },
            text = {
                LazyColumn {
                    items(seasonChoices, key = { it.id }) { season ->
                        VideoTitleRow(season) {
                            onCandidate(season)
                            seasonChoices = emptyList()
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { seasonChoices = emptyList() }) { Text("Cancel") }
            },
        )
    }
}

private suspend fun searchVideoSource(
    source: AnimeSource,
    query: String,
) = withContext(Dispatchers.IO) {
    source.getSearchAnime(1, query, source.getFilterList()).animes.map { VideoTitle.from(source.id, it) }
}
