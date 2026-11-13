package mihon.feature.video

import android.content.Context
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.relativeDateText
import eu.kanade.presentation.manga.components.ChapterDownloadAction
import eu.kanade.presentation.updates.UpdatesAppBar
import eu.kanade.presentation.updates.UpdatesUiItem
import eu.kanade.presentation.updates.updatesLastUpdatedItem
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.history.HistoryTab
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.updates.UpdatesTab
import eu.kanade.tachiyomi.ui.updates.UpdatesViewModel
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import mihon.app.di.appGraph
import mihon.feature.upcoming.UpcomingScreen
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.updates.model.UpdatesWithRelations
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.ListGroupHeader
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.TabText
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Instant
import androidx.compose.material3.Tab as MaterialTab

data object UnifiedUpdatesTab : Tab {
    override val options: TabOptions
        @Composable get(): TabOptions {
            val selected = LocalTabNavigator.current.current.key == key
            val image = AnimatedImageVector.animatedVectorResource(R.drawable.animated_updates)
            return TabOptions(
                2u,
                stringResource(MR.strings.label_recent_updates),
                rememberAnimatedVectorPainter(image, selected),
            )
        }

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val graph = context.appGraph
        val navigator = LocalNavigator.currentOrThrow
        val comicViewModel = metroViewModel<UpdatesViewModel>()
        val comicState by comicViewModel.state.collectAsStateWithLifecycle()
        val filterPreferences = remember { context.getSharedPreferences("video_updates_filters", Context.MODE_PRIVATE) }
        var videoState by remember {
            mutableStateOf(
                VideoUpdatesUiState(
                    filters = runCatching {
                        graph.json.decodeFromString<VideoUpdatesFilters>(filterPreferences.getString("filters", "{}")!!)
                    }.getOrDefault(VideoUpdatesFilters()),
                ),
            )
        }
        LaunchedEffect(videoState.filters) {
            filterPreferences.edit().putString("filters", graph.json.encodeToString(videoState.filters)).apply()
        }
        val downloadStates by graph.videoDownloads.states.collectAsStateWithLifecycle()
        val updates by graph.videoStore.updates.collectAsStateWithLifecycle(emptyList())
        var videoSelected by rememberSaveable { mutableStateOf(emptyList<Long>()) }
        val videoVisible = updates.filter { videoState.filters.matches(it, downloadStates) }
        val videoUpdating by graph.videoLibrary.isUpdating.collectAsStateWithLifecycle()
        val state = rememberPagerState { 2 }
        val badgeCounts by graph.updatesIndicators.counts.collectAsStateWithLifecycle()
        LifecycleResumeEffect(state.settledPage) {
            val tab = state.settledPage
            graph.updatesIndicators.enter(tab)
            onPauseOrDispose { graph.updatesIndicators.leave(tab) }
        }
        val scope = rememberCoroutineScope()
        fun refreshVideos() {
            scope.launch {
                VideoLibraryUpdateWorker.startNow(context, VideoLibraryUpdateScope.All)
            }
        }
        LaunchedEffect(state.currentPage, videoSelected.isNotEmpty()) {
            if (state.currentPage == 0) HomeScreen.showBottomNav(videoSelected.isEmpty())
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().consumeWindowInsets(WindowInsets.statusBars)) {
            val videoTab = state.currentPage == 0
            UpdatesAppBar(
                onCalendarClicked = if (videoTab) {
                    null
                } else {
                    (
                        {
                            navigator.push(UpcomingScreen())
                        }
                        )
                },
                onUpdateLibrary = {
                    if (videoTab) refreshVideos() else scope.launch { comicViewModel.updateLibrary() }
                },
                onFilterClicked = {
                    if (videoTab) videoState = videoState.copy(showFilter = true) else comicViewModel.showFilterDialog()
                },
                hasFilters = if (videoTab) videoState.filters.active else comicState.hasActiveFilters,
                actionModeCounter = if (videoTab) videoSelected.size else comicState.selected.size,
                onSelectAll = {
                    if (videoTab) {
                        videoSelected = videoVisible.map {
                            it.episode.id
                        }
                    } else {
                        comicViewModel.toggleAllSelection(true)
                    }
                },
                onInvertSelection = {
                    if (videoTab) {
                        videoSelected =
                            videoVisible.filterNot { it.episode.id in videoSelected }.map { it.episode.id }
                    } else {
                        comicViewModel.invertSelection()
                    }
                },
                onCancelActionMode = {
                    if (videoTab) videoSelected = emptyList() else comicViewModel.toggleAllSelection(false)
                },
                scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(),
                refreshEnabled = true,
            )
            PrimaryTabRow(selectedTabIndex = state.currentPage) {
                listOf(R.string.video_updates_title, R.string.comic_updates_title).forEachIndexed { index, title ->
                    MaterialTab(
                        selected = state.currentPage == index,
                        onClick = { scope.launch { state.animateScrollToPage(index) } },
                        text = {
                            val count = if (index == 0) badgeCounts.first else badgeCounts.second
                            TabText(
                                stringResource(title),
                                count.takeIf { it > 0 && state.settledPage != index },
                                badgeText = if (count > 99) "99+" else null,
                            )
                        },
                    )
                }
            }
            HorizontalPager(state, Modifier.weight(1f), beyondViewportPageCount = 1) { page ->
                if (page == 0) {
                    VideoUpdatesContent(videoState, videoState.busy || videoUpdating, {
                        videoState = videoState.copy(showFilter = it.showFilter, filters = it.filters)
                    }, ::refreshVideos, videoSelected, { videoSelected = it }, active = state.currentPage == 0)
                } else {
                    UpdatesTab.Content(active = state.currentPage == 1, showHeader = false, viewModel = comicViewModel)
                }
            }
        }
    }
}

private data class VideoUpdatesUiState(
    val busy: Boolean = false,
    val error: String? = null,
    val showFilter: Boolean = false,
    val filters: VideoUpdatesFilters = VideoUpdatesFilters(),
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun VideoUpdatesContent(
    state: VideoUpdatesUiState,
    refreshing: Boolean,
    onFilterChange: (VideoUpdatesUiState) -> Unit,
    onRefresh: () -> Unit,
    selected: List<Long>,
    onSelected: (List<Long>) -> Unit,
    active: Boolean,
) {
    val context = LocalContext.current
    val graph = context.appGraph
    val navigator = LocalNavigator.currentOrThrow
    val updates by graph.videoStore.updates.collectAsStateWithLifecycle(emptyList())
    val installed by graph.videoExtensions.installed.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        (context as? MainActivity)?.ready = true
        graph.videoExtensions.loadInstalled()
    }
    val lastUpdated by graph.videoStore.lastLibraryUpdate.collectAsStateWithLifecycle()
    val downloads by graph.videoDownloads.states.collectAsStateWithLifecycle()
    val actions = rememberVideoEpisodeActions()
    LaunchedEffect(Unit) { graph.videoDownloads.observe() }
    androidx.activity.compose.BackHandler(active && selected.isNotEmpty()) { onSelected(emptyList()) }
    Scaffold(bottomBar = {
        VideoEpisodeSelectionBar(
            updates.filter { it.episode.id in selected },
            actions,
            Modifier.fillMaxWidth(),
            onAction = { onSelected(emptyList()) },
        )
    }) { padding ->
        PullRefresh(
            refreshing = refreshing,
            enabled = selected.isEmpty(),
            onRefresh = onRefresh,
            indicatorPadding = padding,
        ) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                updatesLastUpdatedItem(lastUpdated)
                item { VideoErrorToast(state.error) }
                val visibleUpdates = updates.filter { state.filters.matches(it, downloads) }
                if (visibleUpdates.isEmpty()) {
                    item {
                        Text(stringResource(R.string.video_no_updates), Modifier.padding(16.dp))
                    }
                }
                visibleUpdates.sortedByDescending { it.episode.fetched }.groupBy {
                    Instant.fromEpochMilliseconds(
                        it.episode.fetched,
                    ).toLocalDateTime(TimeZone.currentSystemDefault()).date
                }.forEach { (date, dayUpdates) ->
                    item(key = "date:$date") { ListGroupHeader(text = relativeDateText(date)) }
                    items(dayUpdates, key = { it.episode.id }) { update ->
                        val episode = update.episode
                        fun toggle() = onSelected(
                            if (episode.id in
                                selected
                            ) {
                                selected - episode.id
                            } else {
                                selected + episode.id
                            },
                        )
                        val download = downloads[episode.id]
                        UpdatesUiItem(
                            update = UpdatesWithRelations(
                                update.title.id, update.title.title, episode.id, episode.name, episode.scanlator,
                                episode.url, episode.watched, episode.bookmark, 0, update.title.sourceId,
                                Instant.fromEpochMilliseconds(episode.fetched),
                                MangaCover(
                                    update.title.id,
                                    update.title.sourceId,
                                    update.title.favorite,
                                    update.title.cover,
                                    null,
                                ),
                            ),
                            selected = episode.id in selected,
                            readProgress = episode.takeIf { !it.watched && it.position > 0 && it.duration > 0 }?.let {
                                stringResource(
                                    R.string.video_progress,
                                    (it.position * 100 / it.duration).toInt().coerceIn(0, 100),
                                )
                            },
                            onClick = {
                                if (selected.isNotEmpty()) {
                                    toggle()
                                } else {
                                    navigator.push(VideoDetailsScreen(update.title.id, episode.id))
                                }
                            },
                            onLongClick = ::toggle,
                            onClickCover = {
                                navigator.push(VideoDetailsScreen(update.title.id, episode.id))
                            }.takeIf { selected.isEmpty() },
                            onDownloadChapter = { action: ChapterDownloadAction ->
                                actions.download(listOf(update), action)
                            }.takeIf { selected.isEmpty() },
                            downloadStateProvider = { videoChapterDownloadState(download) },
                            downloadProgressProvider = { download?.percent ?: 0 },
                            cover = {
                                VideoArtwork(
                                    update.title,
                                    modifier = Modifier.padding(
                                        vertical = 6.dp,
                                    ).size(44.dp).clip(MaterialTheme.shapes.extraSmall)
                                        .then(
                                            if (selected.isEmpty()) {
                                                Modifier.clickable {
                                                    navigator.push(VideoDetailsScreen(update.title.id, episode.id))
                                                }
                                            } else {
                                                Modifier
                                            },
                                        ),
                                )
                            },
                            unreadLabel = stringResource(R.string.video_unwatched),
                        )
                    }
                }
            }
        }
    }
    VideoEpisodeActionDialogs(actions)
    if (state.showFilter) {
        VideoUpdatesFilterDialog(state.filters, {
            onFilterChange(state.copy(filters = it))
        }, { onFilterChange(state.copy(showFilter = false)) })
    }
}

data object ComicHistoryScreen : Screen() {
    @Composable override fun Content() = HistoryTab.Content()
}
