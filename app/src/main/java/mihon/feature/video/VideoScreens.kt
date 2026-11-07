package mihon.feature.video

import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.TabOptions
import coil3.compose.AsyncImage
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.ui.main.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Settings
import okhttp3.HttpUrl.Companion.toHttpUrl
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.coroutines.cancellation.CancellationException

data object VideosTab : Tab {
    override val options: TabOptions
        @Composable get() = TabOptions(
            0u,
            stringResource(MR.strings.label_videos),
            androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter(
                androidx.compose.animation.graphics.vector.AnimatedImageVector.animatedVectorResource(
                    R.drawable.animated_video,
                ),
                cafe.adriel.voyager.navigator.tab.LocalTabNavigator.current.current.key == key,
            ),
        )

    @Composable
    override fun Content() = VideosHomeScreen()
}

data object VideoLibraryScreen : Screen() {
    @Composable override fun Content() = VideoLibraryContent()
}

data class VideoSourceScreen(
    val sourceId: Long,
    val startWithLatest: Boolean = false,
    val startWithSearch: Boolean = false,
) : Screen() {
    @Composable
    override fun Content() {
        val graph = LocalContext.current.appGraph
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        var query by rememberSaveable { mutableStateOf("") }
        var page by rememberSaveable { mutableStateOf(1) }
        var requestedQuery by rememberSaveable { mutableStateOf("") }
        var latest by rememberSaveable { mutableStateOf(startWithLatest) }
        var result by remember { mutableStateOf<VideoCatalogPage?>(null) }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var sourceName by remember { mutableStateOf("Videos") }
        var supportsLatest by remember { mutableStateOf(false) }
        var configurable by remember { mutableStateOf(false) }
        var requestVersion by remember { mutableIntStateOf(0) }
        var searching by rememberSaveable { mutableStateOf(startWithSearch) }
        val focusRequester = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        val listState = rememberLazyListState()
        val catalog = remember(sourceId, requestedQuery, latest, searching, requestVersion) {
            VideoCatalogPager { sourcePage ->
                val source = graph.videoExtensions.source(sourceId)
                withContext(Dispatchers.IO) {
                    when {
                        requestedQuery.isNotBlank() -> source.getSearchAnime(
                            sourcePage,
                            requestedQuery,
                            source.getFilterList(),
                        )
                        latest && source.supportsLatest -> source.getLatestUpdates(sourcePage)
                        else -> source.getPopularAnime(sourcePage)
                    }
                }
            }
        }
        fun search() {
            keyboard?.hide()
            page = 1
            requestedQuery = query.trim()
            searching = true
            requestVersion++
        }
        LaunchedEffect(page, catalog) {
            busy = true
            error = null
            result = null
            try {
                if (graph.videoExtensions.installed.value.isEmpty()) graph.videoExtensions.loadInstalled()
                val source = graph.videoExtensions.source(sourceId)
                sourceName = source.name
                supportsLatest = source.supportsLatest
                configurable = source is ConfigurableAnimeSource
                if (searching && requestedQuery.isBlank()) {
                    result = null
                    return@LaunchedEffect
                }
                result = catalog.page(page)
                listState.scrollToItem(0)
            } catch (
                e: CancellationException,
            ) {
                throw e
            } catch (e: Exception) {
                error = e.message
            } finally {
                busy = false
            }
        }
        Scaffold(topBar = {
            AppBar(title = sourceName, navigateUp = { navigator.pop() }, actions = {
                if (configurable) {
                    IconButton(onClick = {
                        navigator.push(VideoSourceSettingsScreen(sourceId))
                    }) { Icon(MaterialSymbols.Rounded.Settings, "Source settings") }
                }
            })
        }) { padding ->
            LazyColumn(modifier = Modifier.fillMaxSize(), state = listState, contentPadding = padding) {
                item {
                    OutlinedTextField(
                        query,
                        {
                            query = it
                        },
                        Modifier.fillMaxWidth().padding(16.dp).focusRequester(focusRequester),
                        label = { Text("Search $sourceName") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() }),
                    )
                    LaunchedEffect(Unit) { if (startWithSearch) focusRequester.requestFocus() }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(enabled = !busy, onClick = {
                            search()
                        }) { Text("Search") }
                        FilledTonalButton(enabled = !busy, onClick = {
                            page = 1
                            searching = false
                            query = ""
                            requestedQuery = ""
                            latest =
                                false
                        }) { Text("Popular") }
                        if (supportsLatest) {
                            FilledTonalButton(enabled = !busy, onClick = {
                                page = 1
                                searching = false
                                query = ""
                                requestedQuery =
                                    ""
                                latest = true
                            }) { Text("Latest") }
                        }
                    }
                    if (busy) CircularProgressIndicator(Modifier.padding(16.dp))
                    error?.let {
                        Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { requestVersion++ }) { Text("Retry") }
                        if (configurable) {
                            TextButton(onClick = {
                                navigator.push(VideoSourceSettingsScreen(sourceId))
                            }) { Text("Source settings") }
                        }
                    }
                }
                items(result?.animes.orEmpty(), key = { it.url }) { anime ->
                    val title = VideoTitle.from(sourceId, anime)
                    VideoTitleRow(title) {
                        scope.launch {
                            // Revisiting a source result must preserve saved type and library membership.
                            val existing = graph.videoStore.find(sourceId, title.url)
                            val saved = existing ?: graph.videoStore.save(title)
                            navigator.push(VideoDetailsScreen(saved.id))
                        }
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(enabled = !busy && page > 1, onClick = { page-- }) { Text("Previous") }
                        result?.let {
                            Text("$page of ${it.totalPages}${if (it.totalIsExact) "" else "+"}")
                        }
                        TextButton(enabled = !busy && result?.hasNextPage == true, onClick = {
                            page++
                        }) { Text("Next") }
                    }
                }
            }
        }
    }
}

data class VideoDetailsScreen(val titleId: Long) : Screen() {
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val graph = context.appGraph
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        var title by remember { mutableStateOf<VideoTitle?>(null) }
        val episodes by graph.videoStore.episodesFlow(titleId).collectAsStateWithLifecycle(emptyList())
        var seasons by remember { mutableStateOf<List<VideoTitle>>(emptyList()) }
        var error by remember { mutableStateOf<String?>(null) }
        var busy by remember { mutableStateOf(false) }
        var tracking by remember { mutableStateOf(false) }
        fun refresh() {
            scope.launch {
                busy = true
                error = null
                try {
                    val current = graph.videoStore.title(titleId) ?: error("Title is missing")
                    title = current
                    if (graph.videoExtensions.installed.value.isEmpty()) graph.videoExtensions.loadInstalled()
                    seasons = graph.videoLibrary.refresh(current)
                    title = graph.videoStore.title(titleId)
                } catch (
                    e: CancellationException,
                ) {
                    throw e
                } catch (e: Exception) {
                    error = e.message
                } finally {
                    busy = false
                }
            }
        }
        LaunchedEffect(titleId) { refresh() }
        var categories by remember { mutableStateOf(false) }
        Scaffold(topBar = {
            eu.kanade.presentation.components.AppBar(title = null, navigateUp = { navigator.pop() })
        }) { padding ->
            LazyColumn(contentPadding = padding) {
                title?.let { current ->
                    item {
                        VideoInfoHeader(current, resumeVideoEpisode(episodes), library = {
                            categories = true
                        }, tracking = {
                            tracking =
                                true
                        }, play = {
                            resumeVideoEpisode(episodes)?.let {
                                context.startActivity(VideoPlayerActivity.intent(context, it.id))
                            }
                        })
                        if (busy) CircularProgressIndicator(Modifier.padding(16.dp))
                        error?.let {
                            Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = { refresh() }) { Text("Retry") }
                        }
                        Text(
                            if (current.fetchType ==
                                FetchType.Seasons
                            ) {
                                "Seasons"
                            } else {
                                "Episodes"
                            },
                            Modifier.padding(16.dp),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
                items(orderedVideoSeasons(seasons), key = {
                    it.id
                }) { season -> VideoTitleRow(season) { navigator.push(VideoDetailsScreen(season.id)) } }
                items(orderedVideoEpisodes(episodes), key = { it.id }) { episode ->
                    ListItem(
                        headlineContent = { Text(episode.name) },
                        supportingContent = {
                            Text(
                                if (episode.watched) {
                                    "Watched"
                                } else if (episode.position >
                                    0
                                ) {
                                    "Resume ${episode.position / 60000} min | Viewed ${episode.watchedMillis / 60000} min"
                                } else {
                                    "Not watched"
                                },
                            )
                        },
                        modifier = Modifier.clickable {
                            context.startActivity(VideoPlayerActivity.intent(context, episode.id))
                        },
                    )
                }
            }
        }
        if (categories) {
            title?.let { current ->
                VideoCategoryDialog(current, { categories = false }) { updated ->
                    scope.launch {
                        title = graph.videoStore.save(updated)
                        categories = false
                    }
                }
            }
        }
        if (tracking) VideoTrackingDialog(titleId) { tracking = false }
    }
}

@Composable
private fun VideoTrackingDialog(titleId: Long, dismiss: () -> Unit) {
    val graph = LocalContext.current.appGraph
    val services = graph.videoTracking.services()
    val scope = rememberCoroutineScope()
    var service by remember { mutableStateOf(services.firstOrNull()?.id) }
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<VideoTrackSearch>>(emptyList()) }
    var links by remember { mutableStateOf<List<VideoTracking>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun runAction(action: suspend () -> Unit) {
        scope.launch {
            busy = true
            error = null
            try {
                action()
                links = graph.videoStore.tracks(titleId)
            } catch (
                e: CancellationException,
            ) {
                throw e
            } catch (e: Exception) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(Unit) { links = graph.videoStore.tracks(titleId) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Video tracking") }, text = {
        LazyColumn {
            item {
                Text("Link an anime entry to sync episode progress. Resume time stays on this device.")
                if (services.isEmpty()) Text("Log in to a tracker under More → Settings → Tracking first.")
                links.forEach { link ->
                    val name = services.firstOrNull { it.id == link.trackerId }?.name ?: link.trackerId.toString()
                    val pending = if (link.dirty) " | sync pending" else ""
                    Text("$name: ${link.progress} episodes | ${link.status}$pending")
                }
                TextButton(enabled = !busy, onClick = {
                    runAction {
                        val errors = graph.videoTracking.sync(titleId)
                        error = errors.takeIf { it.isNotEmpty() }?.joinToString("\n")
                    }
                }) { Text("Sync pending progress") }
                services.forEach { tracker ->
                    FilterChip(service == tracker.id, {
                        service = tracker.id
                        results = emptyList()
                    }, { Text(tracker.name) })
                }
                OutlinedTextField(query, {
                    query = it
                }, label = { Text("Search anime / anime movie") }, singleLine = true)
                TextButton(enabled = !busy && service != null && query.isNotBlank(), onClick = {
                    runAction {
                        results =
                            graph.videoTracking.search(service!!, query)
                    }
                }) { Text("Search") }
                if (busy) CircularProgressIndicator()
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            items(results, key = { it.id }) { result ->
                TextButton(enabled = !busy, onClick = {
                    runAction {
                        graph.videoTracking.bind(titleId, service!!, result.id)
                        results =
                            emptyList()
                    }
                }) { Text("Link ${result.title}") }
            }
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text("Close") } })
}

@Composable
internal fun VideoTitleRow(title: VideoTitle, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title.title) },
        supportingContent = { Text(title.kind.label()) },
        leadingContent = { VideoArtwork(title, modifier = Modifier.size(56.dp, 80.dp)) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

private fun VideoKind.label() = when (this) {
    VideoKind.ANIME -> "Anime"
    VideoKind.MOVIE -> "Movies"
    VideoKind.TV -> "TV"
}

@Composable
internal fun OpenVideoStreamDialog(onDismiss: () -> Unit, onOpen: (Long) -> Unit) {
    val graph = LocalContext.current.appGraph
    val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Open video stream") }, text = {
        Column {
            OutlinedTextField(name, { name = it }, label = { Text("Title") }, singleLine = true)
            OutlinedTextField(url, { url = it }, label = { Text("MP4, M3U8, or HTML5 video URL") }, singleLine = true)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        TextButton(enabled = !busy && url.isNotBlank() && name.isNotBlank(), onClick = {
            scope.launch {
                busy = true
                try {
                    val link = url.trim().toHttpUrl().toString()
                    graph.videoStreams.extract(link)
                    val existing = graph.videoStore.find(DIRECT_VIDEO_SOURCE, link)
                    val title =
                        existing
                            ?: graph.videoStore.save(
                                VideoTitle(
                                    sourceId = DIRECT_VIDEO_SOURCE,
                                    url = link,
                                    title = name.trim(),
                                    favorite = true,
                                    kind = VideoKind.MOVIE,
                                ),
                            )
                    graph.videoStore.syncEpisodes(
                        title.id,
                        listOf(VideoEpisode(titleId = title.id, url = link, name = name.trim(), number = 1f)),
                    )
                    onOpen(title.id)
                } catch (
                    e: CancellationException,
                ) {
                    throw e
                } catch (e: Exception) {
                    error = e.message
                } finally {
                    busy = false
                }
            }
        }) { Text("Open") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
