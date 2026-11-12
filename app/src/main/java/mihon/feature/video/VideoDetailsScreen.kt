package mihon.feature.video

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.animateFloatingActionButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.AppBarTitle
import eu.kanade.presentation.components.SearchToolbar
import eu.kanade.presentation.components.relativeDateText
import eu.kanade.presentation.library.components.LibrarySelectionToolbar
import eu.kanade.presentation.manga.components.ChapterDownloadAction
import eu.kanade.presentation.manga.components.ExpandableMangaDescription
import eu.kanade.presentation.manga.components.MangaActionRow
import eu.kanade.presentation.manga.components.MangaChapterListItem
import eu.kanade.presentation.manga.components.MangaInfoBox
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import eu.kanade.tachiyomi.util.system.copyToClipboard
import kotlinx.coroutines.CancellationException
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Download
import mihon.icons.materialsymbols.rounded.FilterList
import mihon.icons.materialsymbols.roundedfilled.PlayArrow
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.source.model.StubSource
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.shouldExpandFAB
import kotlin.time.Instant

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
data class VideoDetailsScreen(val titleId: Long) : Screen() {
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
        val graph = context.appGraph
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        val title by graph.videoStore.titleFlow(titleId).collectAsStateWithLifecycle(null)
        val tracks by graph.videoStore.tracksFlow(titleId).collectAsStateWithLifecycle(emptyList())
        val episodes by graph.videoStore.episodesFlow(titleId).collectAsStateWithLifecycle(emptyList())
        val installed by graph.videoExtensions.installed.collectAsStateWithLifecycle()
        val downloads by graph.videoDownloads.states.collectAsStateWithLifecycle()
        var seasons by remember { mutableStateOf(emptyList<VideoTitle>()) }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var membership by rememberSaveable { mutableStateOf(false) }
        var categories by rememberSaveable { mutableStateOf(false) }
        var tracking by rememberSaveable { mutableStateOf(false) }
        var cover by rememberSaveable { mutableStateOf(false) }
        var filter by rememberSaveable { mutableStateOf(false) }
        var downloadMenu by remember { mutableStateOf(false) }
        var query by rememberSaveable { mutableStateOf<String?>(null) }
        var selected by rememberSaveable { mutableStateOf(emptyList<Long>()) }
        val preferences = remember { context.getSharedPreferences("video_episode_display", Context.MODE_PRIVATE) }
        var settings by remember(titleId) {
            mutableStateOf(
                runCatching {
                    graph.json.decodeFromString<VideoEpisodeSettings>(preferences.getString("title:$titleId", "{}")!!)
                }.getOrDefault(VideoEpisodeSettings()),
            )
        }
        LaunchedEffect(settings) {
            preferences.edit().putString("title:$titleId", graph.json.encodeToString(settings)).apply()
        }
        val listState = rememberLazyListState()
        val actions = rememberVideoEpisodeActions()
        fun refresh() {
            if (busy) return
            busy = true
            scope.launchUiAction(context) {
                try {
                    error = null
                    graph.videoExtensions.loadInstalled()
                    graph.videoStore.title(titleId)?.let { seasons = graph.videoLibrary.refresh(it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = e.message
                } finally {
                    busy = false
                }
            }
        }
        LaunchedEffect(titleId) {
            graph.videoDownloads.observe()
            graph.videoExtensions.loadInstalled()
            val current = graph.videoStore.title(titleId)
            if (current?.initialized != true || episodes.isEmpty() || current.fetchType == FetchType.Seasons) refresh()
        }
        val ordered = remember(episodes) { orderedVideoEpisodes(episodes) }
        val visible =
            remember(ordered, settings, query, downloads) {
                settings.apply(ordered, downloads).filter { it.name.contains(query.orEmpty(), true) }
            }
        val chosen = title?.let { current ->
            episodes.filter { it.id in selected }.map { VideoUpdate(current, it) }
        }.orEmpty()
        BackHandler(selected.isNotEmpty()) { selected = emptyList() }
        fun toggle(id: Long) {
            selected = if (id in selected) selected - id else selected + id
        }
        fun play(episode: VideoEpisode) {
            context.startActivity(VideoPlayerActivity.intent(context, episode.id))
        }
        Scaffold(
            topBar = {
                if (selected.isNotEmpty()) {
                    LibrarySelectionToolbar(selected.size, { selected = emptyList() }, {
                        selected =
                            visible.map { it.id }
                    }, { selected = visible.filterNot { it.id in selected }.map { it.id } })
                } else {
                    SearchToolbar(
                        titleContent = { AppBarTitle("") },
                        searchEnabled = true,
                        searchQuery = query,
                        onChangeSearchQuery = { query = it },
                        navigateUp = { navigator.pop() },
                        actions = {
                            Box {
                                IconButton(onClick = {
                                    downloadMenu = true
                                }) { Icon(MaterialSymbols.Rounded.Download, stringResource(MR.strings.manga_download)) }
                                VideoDownloadMenu(downloadMenu, { downloadMenu = false }) { count ->
                                    title?.let { current ->
                                        actions.download(
                                            videoEpisodesToDownload(
                                                ordered.filter {
                                                    downloads[it.id] ==
                                                        null
                                                },
                                                count,
                                            ).map { VideoUpdate(current, it) },
                                        )
                                    }
                                }
                            }
                            IconButton(onClick = {
                                filter = true
                            }) { Icon(MaterialSymbols.Rounded.FilterList, stringResource(MR.strings.action_filter)) }
                            title?.let { current ->
                                AppBarActions(
                                    listOf(
                                        AppBar.OverflowAction(
                                            stringResource(MR.strings.action_webview_refresh),
                                            onClick = ::refresh,
                                        ),
                                        AppBar.OverflowAction(
                                            stringResource(
                                                MR.strings.action_edit_categories,
                                            ),
                                            onClick = {
                                                if (current.favorite) categories = true else membership = true
                                            },
                                        ),
                                        AppBar.OverflowAction(stringResource(MR.strings.label_migration), onClick = {
                                            navigator.push(VideoMigrationSourcesScreen(listOf(titleId)))
                                        }),
                                        AppBar.OverflowAction(stringResource(MR.strings.action_share), onClick = {
                                            val source = installed.flatMap { it.sources }.firstOrNull {
                                                it.id ==
                                                    current.sourceId
                                            } as? AnimeHttpSource
                                            val url = source?.getAnimeUrl(current.toSource()) ?: current.url
                                            context.startActivity(
                                                Intent.createChooser(
                                                    Intent(
                                                        Intent.ACTION_SEND,
                                                    ).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url),
                                                    null,
                                                ),
                                            )
                                        }),
                                        AppBar.OverflowAction(stringResource(MR.strings.action_edit_notes), onClick = {
                                            navigator.push(VideoNotesScreen(titleId))
                                        }),
                                    ),
                                )
                            }
                        },
                    )
                }
            },
            bottomBar = {
                VideoEpisodeSelectionBar(
                    chosen,
                    actions,
                    Modifier.fillMaxWidth(),
                    previous = {
                        val first = ordered.indexOfFirst { it.id in selected }
                        title?.let { current ->
                            actions.watched(ordered.take(first.coerceAtLeast(0)).map { VideoUpdate(current, it) }, true)
                        }
                        Unit
                    }.takeIf { selected.size == 1 && ordered.indexOfFirst { it.id in selected } > 0 },
                )
            },
            floatingActionButton = {
                val next = resumeVideoEpisode(episodes)?.takeUnless { it.watched }
                SmallExtendedFloatingActionButton(
                    text = {
                        Text(
                            stringResource(
                                if (episodes.any {
                                        it.watched || it.position > 0
                                    }
                                ) {
                                    MR.strings.action_resume
                                } else {
                                    MR.strings.action_start
                                },
                            ),
                        )
                    },
                    icon = { Icon(MaterialSymbols.RoundedFilled.PlayArrow, null) },
                    onClick = { next?.let(::play) },
                    expanded = listState.shouldExpandFAB(),
                    modifier = Modifier.animateFloatingActionButton(
                        visible = next != null && selected.isEmpty(),
                        alignment = Alignment.BottomEnd,
                    ),
                )
            },
        ) { padding ->
            PullRefresh(
                refreshing = busy,
                enabled = selected.isEmpty() && !busy,
                onRefresh = ::refresh,
                indicatorPadding = padding,
            ) {
                Box(Modifier.fillMaxSize()) {
                    title?.let { current ->
                        VideoArtwork(current, modifier = Modifier.matchParentSize().blur(4.dp).alpha(0.2f))
                        Box(
                            Modifier.matchParentSize().background(
                                Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.background)),
                            ),
                        )
                    }
                    LazyColumn(state = listState, contentPadding = padding, modifier = Modifier.fillMaxSize()) {
                        title?.let { current ->
                            item(key = "header") {
                                val source = installed.flatMap { it.sources }.firstOrNull { it.id == current.sourceId }
                                val sourceName = source?.name ?: current.sourceId.toString()
                                val search: (
                                    String,
                                ) -> Unit = { navigator.push(VideoSourceScreen(current.sourceId, initialQuery = it)) }
                                MangaInfoBox(
                                    isTabletUi = false,
                                    appBarPadding = 0.dp,
                                    manga = current.asManga(),
                                    source = StubSource(current.sourceId, source?.lang.orEmpty(), sourceName),
                                    isStubSource = source == null,
                                    onCoverClick = { cover = true },
                                    doSearch = { text, _ -> search(text) },
                                    artwork = { modifier ->
                                        VideoArtwork(
                                            current,
                                            modifier = modifier.clip(MaterialTheme.shapes.extraSmall).then(
                                                Modifier.clickable {
                                                    cover =
                                                        true
                                                },
                                            ),
                                        )
                                    },
                                )
                                MangaActionRow(
                                    favorite = current.favorite, trackingCount = tracks.size, nextUpdate = null,
                                    isUserIntervalMode = false, onAddToLibraryClicked = { membership = true },
                                    onWebViewClicked = (source as? AnimeHttpSource)?.let { http ->
                                        {
                                            navigator.push(
                                                WebViewScreen(
                                                    url = http.getAnimeUrl(current.toSource()),
                                                    initialTitle = current.title,
                                                ),
                                            )
                                        }
                                    },
                                    onWebViewLongClicked = null, onTrackingClicked = { tracking = true },
                                    onEditIntervalClicked = null, onEditCategory = {
                                        if (current.favorite) categories = true else membership = true
                                    }, showSmartUpdate = false,
                                )
                                val description =
                                    remember(current.description) { parseVideoDescription(current.description) }
                                val rating =
                                    description.details.firstOrNull {
                                        it.first.equals("Rating", true) ||
                                            it.first.equals("Score", true)
                                    }?.second
                                        ?: Regex(
                                            "[★⭐]+\\s*([0-9.]+)",
                                        ).find(current.description.orEmpty())?.groupValues?.get(1)
                                if (rating !=
                                    null
                                ) {
                                    Text(
                                        stringResource(R.string.video_rating, rating),
                                        Modifier.padding(horizontal = 16.dp).padding(top = 16.dp),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                val classification = when (current.classificationKind()) {
                                    VideoKind.ANIME -> stringResource(R.string.video_class_anime)
                                    VideoKind.MOVIE -> stringResource(R.string.video_class_movie)
                                    VideoKind.ADULT -> stringResource(R.string.video_class_adult)
                                    VideoKind.DEFAULT -> null
                                }
                                ExpandableMangaDescription(
                                    defaultExpandState = false,
                                    description = description.prose,
                                    tagsProvider = {
                                        (
                                            current.genre.orEmpty().split(',').map {
                                                it.trim()
                                            }.filter { it.isNotEmpty() } +
                                                listOfNotNull(classification)
                                            ).distinct()
                                    },
                                    notes = current.notes,
                                    onTagSearch = search,
                                    onCopyTagToClipboard = { context.copyToClipboard(it, it) },
                                    onEditNotes = { navigator.push(VideoNotesScreen(titleId)) },
                                    expandedContent = {
                                        if (description.details.isNotEmpty()) {
                                            Text(
                                                stringResource(R.string.video_details_section),
                                                Modifier.padding(top = 12.dp),
                                                style = MaterialTheme.typography.titleSmall,
                                            )
                                            description.details.forEach { (label, value) ->
                                                Text(
                                                    buildAnnotatedString {
                                                        if (label !=
                                                            null
                                                        ) {
                                                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                                                append("$label: ")
                                                            }
                                                        }
                                                        append(value)
                                                    },
                                                    style = MaterialTheme.typography.bodyMedium,
                                                )
                                            }
                                        }
                                    },
                                )
                                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                VideoErrorToast(error)
                                Text(
                                    if (current.fetchType ==
                                        FetchType.Seasons
                                    ) {
                                        stringResource(R.string.video_seasons)
                                    } else {
                                        pluralStringResource(
                                            R.plurals.video_episode_count,
                                            episodes.size,
                                            episodes.size,
                                        )
                                    },
                                    Modifier.padding(16.dp),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                            items(orderedVideoSeasons(seasons), key = {
                                "season:${it.id}"
                            }) { season -> VideoTitleRow(season) { navigator.push(VideoDetailsScreen(season.id)) } }
                            items(visible, key = { it.id }) { episode ->
                                val download = downloads[episode.id]
                                MangaChapterListItem(
                                    title = if (settings.displayNumber) {
                                        stringResource(
                                            R.string.video_episode_number,
                                            episode.number.toString().removeSuffix(".0"),
                                        )
                                    } else {
                                        episode.name
                                    },
                                    date = episode.uploaded.takeIf {
                                        it > 0
                                    }?.let { relativeDateText(Instant.fromEpochMilliseconds(it)) },
                                    readProgress = episode.takeIf {
                                        !it.watched && it.position > 0 && it.duration > 0
                                    }?.let {
                                        stringResource(
                                            R.string.video_progress,
                                            (
                                                it.position *
                                                    100 /
                                                    it.duration
                                                ).toInt().coerceIn(0, 100),
                                        )
                                    },
                                    scanlator = episode.scanlator, read = episode.watched, bookmark = episode.bookmark,
                                    selected = episode.id in selected, downloadIndicatorEnabled = selected.isEmpty(),
                                    downloadStateProvider = {
                                        videoChapterDownloadState(download)
                                    }, downloadProgressProvider = {
                                        download?.percent
                                            ?: 0
                                    },
                                    chapterSwipeStartAction = graph.libraryPreferences.swipeToStartAction.get(),
                                    chapterSwipeEndAction = graph.libraryPreferences.swipeToEndAction.get(),
                                    onLongClick = {
                                        toggle(episode.id)
                                        haptic.performHapticFeedback(
                                            androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress,
                                        )
                                    }, onClick = { if (selected.isNotEmpty()) toggle(episode.id) else play(episode) },
                                    onDownloadClick = { action: ChapterDownloadAction ->
                                        actions.download(listOf(VideoUpdate(current, episode)), action)
                                    }.takeIf { selected.isEmpty() },
                                    onChapterSwipe = { swipe ->
                                        if (selected.isEmpty()) {
                                            when (swipe) {
                                                LibraryPreferences.ChapterSwipeAction.ToggleRead -> actions.watched(
                                                    listOf(VideoUpdate(current, episode)),
                                                    !episode.watched,
                                                )
                                                LibraryPreferences.ChapterSwipeAction.ToggleBookmark -> {
                                                    actions.bookmark(
                                                        listOf(VideoUpdate(current, episode)),
                                                        !episode.bookmark,
                                                    )
                                                }
                                                LibraryPreferences.ChapterSwipeAction.Download -> actions.download(
                                                    listOf(VideoUpdate(current, episode)),
                                                    if (download ==
                                                        null
                                                    ) {
                                                        ChapterDownloadAction.START
                                                    } else {
                                                        ChapterDownloadAction.DELETE
                                                    },
                                                )
                                                LibraryPreferences.ChapterSwipeAction.Disabled -> Unit
                                            }
                                        }
                                    }, unreadLabel = stringResource(R.string.video_unwatched),
                                )
                            }
                        }
                    }
                }
            }
        }
        title?.let { current ->
            if (membership) {
                VideoLibraryMembershipDialog(current, { membership = false }) { updated ->
                    scope.launchUiAction(context) {
                        graph.videoStore.save(updated)
                        membership =
                            false
                    }
                }
            }
            if (categories) {
                VideoCategoryDialog(current, { categories = false }, showRemoveAction = false) { updated ->
                    scope.launchUiAction(context) {
                        graph.videoStore.save(updated)
                        categories =
                            false
                    }
                }
            }
            if (cover) VideoCoverDialog(current, { cover = false }) { }
        }
        if (filter) VideoEpisodeSettingsDialog(settings, { settings = it }, { filter = false })
        if (tracking) VideoTrackingDialog(titleId) { tracking = false }
        VideoEpisodeActionDialogs(actions)
    }
}

internal data class VideoNotesScreen(val titleId: Long) : Screen() {
    @Composable override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val title by context.appGraph.videoStore.titleFlow(titleId).collectAsStateWithLifecycle(null)
        title?.let { current ->
            eu.kanade.presentation.manga.MangaNotesScreen(
                state = eu.kanade.tachiyomi.ui.manga.notes.MangaNotesScreen.State(current.asManga(), current.notes),
                navigateUp = { navigator.pop() },
                onUpdate = { notes -> context.appGraph.videoStore.saveNotes(titleId, notes) },
            )
        }
    }
}
