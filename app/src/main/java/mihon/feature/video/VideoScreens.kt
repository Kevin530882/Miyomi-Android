package mihon.feature.video

import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.offline.Download
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.animesource.model.FetchType
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import okhttp3.HttpUrl.Companion.toHttpUrl
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.DISABLED_ALPHA
import tachiyomi.presentation.core.components.material.SECONDARY_ALPHA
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
        var downloadEpisode by remember { mutableStateOf<VideoEpisode?>(null) }
        var deleteEpisode by remember { mutableStateOf<VideoEpisode?>(null) }
        val downloads by graph.videoDownloads.states.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { graph.videoDownloads.observe() }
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
        var removeFromLibrary by remember { mutableStateOf(false) }
        var showCover by remember { mutableStateOf(false) }
        Scaffold(topBar = {
            eu.kanade.presentation.components.AppBar(title = null, navigateUp = { navigator.pop() })
        }) { padding ->
            LazyColumn(contentPadding = padding) {
                title?.let { current ->
                    item {
                        VideoInfoHeader(current, resumeVideoEpisode(episodes), library = {
                            if (current.favorite) removeFromLibrary = true else categories = true
                        }, editCategories = {
                            categories = true
                        }, cover = {
                            showCover = true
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
                        headlineContent = {
                            Text(
                                episode.name,
                                color = LocalContentColor.current.copy(
                                    alpha = if (episode.watched) DISABLED_ALPHA else 1f,
                                ),
                            )
                        },
                        supportingContent = {
                            Text(
                                if (episode.watched) {
                                    "Watched"
                                } else if (episode.position >
                                    0
                                ) {
                                    "Resume ${episode.position / 60000} min | " +
                                        "Viewed ${episode.watchedMillis / 60000} min"
                                } else {
                                    "Not watched"
                                },
                                color = LocalContentColor.current.copy(
                                    alpha = if (episode.watched) DISABLED_ALPHA else SECONDARY_ALPHA,
                                ),
                            )
                        },
                        trailingContent = {
                            val download = downloads[episode.id]
                            eu.kanade.presentation.manga.components.ChapterDownloadIndicator(
                                enabled = download?.state != Download.STATE_REMOVING,
                                downloadStateProvider = { videoChapterDownloadState(download) },
                                downloadProgressProvider = { download?.percent ?: 0 },
                                onClick = { action ->
                                    when (action) {
                                        eu.kanade.presentation.manga.components.ChapterDownloadAction.START,
                                        eu.kanade.presentation.manga.components.ChapterDownloadAction.START_NOW,
                                        -> {
                                            if (download == null) {
                                                downloadEpisode = episode
                                            } else if (download.state == Download.STATE_FAILED) {
                                                scope.launch { graph.videoDownloads.retry(episode.id) }
                                            } else {
                                                graph.videoDownloads.pause(episode.id, false)
                                            }
                                        }
                                        eu.kanade.presentation.manga.components.ChapterDownloadAction.CANCEL,
                                        eu.kanade.presentation.manga.components.ChapterDownloadAction.DELETE,
                                        -> {
                                            deleteEpisode = episode
                                        }
                                    }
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
                VideoCategoryDialog(current, { categories = false }, showRemoveAction = false) { updated ->
                    scope.launch {
                        title = graph.videoStore.save(updated)
                        categories = false
                    }
                }
            }
        }
        if (tracking) VideoTrackingDialog(titleId) { tracking = false }
        if (removeFromLibrary) {
            AlertDialog(
                onDismissRequest = { removeFromLibrary = false },
                title = { Text("Remove from library?") },
                text = { Text(title?.title.orEmpty()) },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch {
                            title?.let {
                                title =
                                    graph.videoStore.save(it.copy(favorite = false, categories = emptyList()))
                            }
                            removeFromLibrary = false
                        }
                    }) { Text("Remove") }
                },
                dismissButton = { TextButton(onClick = { removeFromLibrary = false }) { Text("Cancel") } },
            )
        }
        if (showCover) {
            title?.let { current ->
                VideoCoverDialog(current, { showCover = false }) { title = it }
            }
        }
        downloadEpisode?.let { episode -> title?.let { VideoDownloadDialog(it, episode) { downloadEpisode = null } } }
        deleteEpisode?.let { episode ->
            AlertDialog(
                onDismissRequest = { deleteEpisode = null },
                title = { Text("Delete download?") },
                text = { Text(episode.name) },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch { graph.videoDownloads.delete(episode.id) }
                        deleteEpisode = null
                    }) { Text("Delete") }
                },
                dismissButton = { TextButton(onClick = { deleteEpisode = null }) { Text("Cancel") } },
            )
        }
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
                if (services.isEmpty()) Text("Log in to a tracker under More â†’ Settings â†’ Tracking first.")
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
    VideoKind.DEFAULT -> "Default"
    VideoKind.ANIME -> "Anime"
    VideoKind.MOVIE -> "Movie/Series"
    VideoKind.ADULT -> "18+"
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
                                    categories = listOf("Default"),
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
