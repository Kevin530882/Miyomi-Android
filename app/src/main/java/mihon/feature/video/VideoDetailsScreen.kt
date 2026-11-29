package mihon.feature.video

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import eu.kanade.presentation.components.DetailsFloatingActions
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
data class VideoDetailsScreen(val titleId: Long, val episodeId: Long? = null) : Screen() {
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
        val graph = context.appGraph
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        val viewModel = dev.zacsweers.metrox.viewmodel.metroViewModel<VideoDetailsViewModel>()
        val title = viewModel.data?.title
        val entryId = title?.id ?: titleId
        val tracks = viewModel.data?.tracks.orEmpty()
        val episodes = viewModel.data?.episodes.orEmpty()
        val seasons = viewModel.data?.seasons.orEmpty()
        val installed by graph.videoExtensions.installed.collectAsStateWithLifecycle()
        val downloads by graph.videoDownloads.states.collectAsStateWithLifecycle()
        val busy = viewModel.busy
        val error = viewModel.error
        var membership by rememberSaveable { mutableStateOf(false) }
        var categories by rememberSaveable { mutableStateOf(false) }
        var tracking by rememberSaveable { mutableStateOf(false) }
        var cover by rememberSaveable { mutableStateOf(false) }
        var filter by rememberSaveable { mutableStateOf(false) }
        var downloadMenu by remember { mutableStateOf(false) }
        var query by rememberSaveable { mutableStateOf<String?>(null) }
        var selected by rememberSaveable { mutableStateOf(emptyList<Long>()) }
        var pendingFlags by remember(titleId) { mutableStateOf<Long?>(null) }
        val settings = VideoEpisodeSettings(pendingFlags ?: title?.episodeFlags ?: 0L)
        LaunchedEffect(title?.episodeFlags) {
            if (pendingFlags == title?.episodeFlags) pendingFlags = null
        }
        val listState = viewModel.listState
        val actions = rememberVideoEpisodeActions()
        fun refresh() = viewModel.refresh()
        LaunchedEffect(titleId) {
            graph.videoDownloads.observe()
            graph.videoExtensions.loadInstalled()
            viewModel.initialize(titleId, episodeId)
        }
        val ordered = remember(episodes) { orderedVideoEpisodes(episodes) }
        val visible =
            remember(ordered, settings, query, downloads) {
                settings.apply(ordered, downloads).filter { it.name.contains(query.orEmpty(), true) }
            }
        val expandedVisible = visible.filter { episode -> seasons.isEmpty() || episode.titleId in viewModel.expanded }
        val chosen = title?.let { current ->
            episodes.filter { it.id in selected }.map { VideoUpdate(current, it) }
        }.orEmpty()
        BackHandler(selected.isNotEmpty()) { selected = emptyList() }
        fun toggle(id: Long) {
            selected = if (id in selected) selected - id else selected + id
        }
        fun play(episode: VideoEpisode) {
            viewModel.expandFor(episode)
            context.startActivity(VideoPlayerActivity.intent(context, episode.id))
        }
        val episodeRow: @Composable (VideoTitle, VideoEpisode) -> Unit = { current, episode ->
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
        val scrolled by remember {
            derivedStateOf {
                listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
            }
        }
        val barAlpha by animateFloatAsState(if (scrolled) 1f else 0f, label = "Video top bar background")
        Scaffold(
            topBar = {
                if (selected.isNotEmpty()) {
                    LibrarySelectionToolbar(selected.size, { selected = emptyList() }, {
                        selected =
                            expandedVisible.map { it.id }
                    }, { selected = expandedVisible.filterNot { it.id in selected }.map { it.id } })
                } else {
                    AppBar(
                        titleContent = { AppBarTitle("") },
                        backgroundColor = MaterialTheme.colorScheme.surfaceColorAtElevation(
                            3.dp,
                        ).copy(alpha = barAlpha),
                        navigateUp = { navigator.pop() },
                        actions = {
                            Box {
                                IconButton(onClick = {
                                    downloadMenu = true
                                }) { Icon(MaterialSymbols.Rounded.Download, stringResource(MR.strings.manga_download)) }
                                VideoDownloadMenu(downloadMenu, { downloadMenu = false }) { count ->
                                    title?.let { current ->
                                        scope.launchUiAction(context) {
                                            val stored = graph.videoLibrary.ensureEpisodes(current)
                                            actions.download(
                                                videoEpisodesToDownload(
                                                    stored.filter {
                                                        downloads[it.id] == null
                                                    },
                                                    count,
                                                )
                                                    .map { VideoUpdate(current, it) },
                                            )
                                        }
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
                                            navigator.push(VideoMigrationSourcesScreen(listOf(entryId)))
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
                                            navigator.push(VideoNotesScreen(entryId))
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
                    onAction = { selected = emptyList() },
                    previous = {
                        val previous = previousVideoEpisodes(episodes, selected.single())
                        title?.let { current ->
                            actions.watched(previous.map { VideoUpdate(current, it) }, true)
                        }
                        Unit
                    }.takeIf { selected.size == 1 },
                )
            },
            floatingActionButton = {
                val next = resumeVideoEpisode(episodes)?.takeUnless { it.watched }
                DetailsFloatingActions(listState) {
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
                        onClick = {
                            if (!busy) {
                                title?.let { current ->
                                    scope.launchUiAction(context) {
                                        resumeVideoEpisode(graph.videoLibrary.ensureEpisodes(current))?.let(::play)
                                    }
                                }
                            }
                        },
                        expanded = listState.shouldExpandFAB(),
                        modifier = Modifier.animateFloatingActionButton(
                            visible = (next != null || seasons.any { !it.contentInitialized }) && selected.isEmpty(),
                            alignment = Alignment.BottomEnd,
                        ),
                    )
                }
            },
        ) { padding ->
            PullRefresh(
                refreshing = viewModel.refreshing,
                enabled = selected.isEmpty() && !busy,
                onRefresh = ::refresh,
                indicatorPadding = PaddingValues(top = padding.calculateTopPadding()),
            ) {
                Box(Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(bottom = padding.calculateBottomPadding()),
                        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                    ) {
                        title?.let { current ->
                            item(key = "header") {
                                val source = installed.flatMap { it.sources }.firstOrNull { it.id == current.sourceId }
                                val sourceName = source?.name ?: current.sourceId.toString()
                                val search: (
                                    String,
                                ) -> Unit = { navigator.push(VideoGlobalSearchScreen(initialQuery = it)) }
                                MangaInfoBox(
                                    isTabletUi = false,
                                    appBarPadding = padding.calculateTopPadding(),
                                    manga = current.asManga(),
                                    source = StubSource(current.sourceId, source?.lang.orEmpty(), sourceName),
                                    isStubSource = source == null,
                                    onCoverClick = { cover = true },
                                    doSearch = { text, global ->
                                        if (global) {
                                            search(text)
                                        } else {
                                            navigator.push(VideoSourceScreen(current.sourceId, initialQuery = text))
                                        }
                                    },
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
                            }
                            item(key = "actions-and-description") {
                                val source = installed.flatMap { it.sources }.firstOrNull { it.id == current.sourceId }
                                val search: (String) -> Unit = {
                                    navigator.push(VideoSourceScreen(current.sourceId, initialQuery = it))
                                }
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
                                    onEditNotes = { navigator.push(VideoNotesScreen(entryId)) },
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
                            if (current.fetchType == FetchType.Seasons) {
                                if (seasons.isEmpty() && busy) {
                                    items(3, key = { "season-skeleton:$it" }) { VideoSeasonSkeleton() }
                                }
                                val seasonDisplay = orderedVideoSeasons(seasons).let {
                                    if (settings.descending) it.asReversed() else it
                                }
                                seasonDisplay.forEach { season ->
                                    val seasonEpisodes = episodes.filter { it.titleId == season.id }
                                    item(key = "season:${season.id}") {
                                        VideoSeasonRow(
                                            season,
                                            seasonEpisodes,
                                            season.id in viewModel.expanded,
                                            onClick = { viewModel.toggle(season) },
                                            modifier = Modifier.animateItem(),
                                            displayName = if (videoSeasonNeedsNumber(current, season, seasons)) {
                                                stringResource(
                                                    R.string.video_season_number,
                                                    orderedVideoSeasons(seasons).indexOfFirst {
                                                        it.id == season.id
                                                    } + 1,
                                                )
                                            } else {
                                                season.title
                                            },
                                        )
                                    }
                                    if (season.id in viewModel.expanded) {
                                        if (season.id in viewModel.loadingSeasons ||
                                            (!season.contentInitialized && busy)
                                        ) {
                                            item(key = "season-loading:${season.id}") {
                                                LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
                                            }
                                        }
                                        val seasonError = viewModel.seasonErrors[season.id]
                                        if (seasonError != null ||
                                            (
                                                !season.contentInitialized && !busy &&
                                                    season.id !in viewModel.loadingSeasons
                                                )
                                        ) {
                                            item(key = "season-error:${season.id}") {
                                                androidx.compose.foundation.layout.Column(Modifier.padding(16.dp)) {
                                                    seasonError?.let {
                                                        Text(it, color = MaterialTheme.colorScheme.error)
                                                    }
                                                    androidx.compose.material3.TextButton(onClick = {
                                                        viewModel.loadSeason(season)
                                                    }) {
                                                        Text(stringResource(MR.strings.action_retry))
                                                    }
                                                }
                                            }
                                        }
                                        items(visible.filter { it.titleId == season.id }, key = { it.id }) { episode ->
                                            Box(Modifier.animateItem()) { episodeRow(current, episode) }
                                        }
                                    }
                                }
                            } else {
                                items(visible, key = { it.id }) { episode -> episodeRow(current, episode) }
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
        if (filter) {
            VideoEpisodeSettingsDialog(settings, {
                pendingFlags = it.flags
                graph.videoStore.saveEpisodeFlags(entryId, it.flags)
            }, { filter = false })
        }
        if (tracking) VideoTrackingDialog(entryId) { tracking = false }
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
