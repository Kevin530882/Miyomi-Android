package mihon.feature.video

import android.content.Context
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.offline.Download
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.AppBarTitle
import eu.kanade.presentation.components.BackToTopButton
import eu.kanade.presentation.components.SearchToolbar
import eu.kanade.presentation.library.components.CoverTextOverlay
import eu.kanade.presentation.library.components.DownloadsBadge
import eu.kanade.presentation.library.components.LanguageBadge
import eu.kanade.presentation.library.components.LazyLibraryGrid
import eu.kanade.presentation.library.components.LibrarySelectionToolbar
import eu.kanade.presentation.library.components.MangaComfortableGridItem
import eu.kanade.presentation.library.components.MangaCompactGridItem
import eu.kanade.presentation.library.components.MangaListItem
import eu.kanade.presentation.library.components.UnreadBadge
import eu.kanade.presentation.manga.components.LibraryBottomActionMenu
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.FilterList
import mihon.icons.materialsymbols.rounded.FlipToBack
import mihon.icons.materialsymbols.rounded.Refresh
import mihon.icons.materialsymbols.rounded.SelectAll
import mihon.icons.materialsymbols.roundedfilled.PlayArrow
import soup.compose.material.motion.animation.materialFadeThroughIn
import soup.compose.material.motion.animation.materialFadeThroughOut
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.coroutines.cancellation.CancellationException

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun VideoLibraryContent(onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val graph = context.appGraph
    val navigator = LocalNavigator.currentOrThrow
    val scope = rememberCoroutineScope()
    val episodeActions = rememberVideoEpisodeActions()
    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }
    val noEntriesMessage = stringResource(MR.strings.information_no_entries_found)
    val updateFinishedMessage = androidx.compose.ui.res.stringResource(R.string.video_update_finished)
    val updateErrorsMessage = androidx.compose.ui.res.stringResource(R.string.video_update_errors)
    val haptic = LocalHapticFeedback.current
    val viewModel = metroViewModel<VideoLibraryViewModel>()
    val library by viewModel.library.collectAsStateWithLifecycle()
    val installed by graph.videoExtensions.installed.collectAsStateWithLifecycle()
    val sources = remember(installed) { installed.flatMap { it.sources }.associateBy { it.id } }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val videoCategories by viewModel.categories.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showFilter by remember { mutableStateOf(false) }
    VideosTab.ReselectEffect { showFilter = true }
    val preferences = remember { context.getSharedPreferences("video_library_display", Context.MODE_PRIVATE) }
    var settings by remember {
        mutableStateOf(
            runCatching {
                graph.json.decodeFromString<VideoLibrarySettings>(preferences.getString("settings", "{}")!!)
            }.getOrDefault(VideoLibrarySettings()).copy(source = null),
        )
    }
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val downloads by graph.videoDownloads.states.collectAsStateWithLifecycle()
    val visibleEntries = remember(entries, downloads, settings, query) {
        entries.filter { entry ->
            val eps = entry.episodes
            entry.title.title.contains(query.orEmpty(), true) &&
                matchesVideoFilter(
                    settings.downloaded,
                    eps.any {
                        downloads[it.id]?.state == Download.STATE_COMPLETED
                    },
                ) &&
                matchesVideoFilter(settings.unwatched, eps.any { !it.watched }) &&
                matchesVideoFilter(settings.started, eps.any { it.watched || it.position > 0 }) &&
                matchesVideoFilter(settings.completed, entry.title.status == SAnime.COMPLETED) &&
                matchesVideoFilter(settings.tracked, entry.tracking.isNotEmpty())
        }.let { list ->
            sortedVideoLibrary(list, settings)
        }
    }
    LaunchedEffect(settings) { preferences.edit().putString("settings", graph.json.encodeToString(settings)).apply() }
    var selectedIds by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    LaunchedEffect(selectedIds.isNotEmpty()) { HomeScreen.showBottomNav(selectedIds.isEmpty()) }

    var editCategories by remember { mutableStateOf(false) }
    var removeSelected by remember { mutableStateOf(false) }
    var deleteDownloads by remember { mutableStateOf(false) }
    val selected = library.filter { it.id in selectedIds }
    fun toggle(id: Long) {
        if (busy) return
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }
    BackHandler(selectedIds.isNotEmpty()) { selectedIds = emptyList() }
    fun runSelectionAction(action: suspend (Set<Long>) -> Unit) {
        if (busy) return
        val ids = selectedIds.toSet()
        busy = true
        editCategories = false
        removeSelected = false
        scope.launchUiAction(context) {
            try {
                action(ids)
                selectedIds = emptyList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }
    if (videoCategories.isEmpty()) {
        tachiyomi.presentation.core.screens.LoadingScreen()
        return
    }
    val pager =
        rememberPagerState(
            initialPage = videoCategories.indexOf(preferences.getString("last_category", "Default")).coerceAtLeast(0),
        ) {
            videoCategories.size
        }
    LaunchedEffect(pager.settledPage, videoCategories) {
        videoCategories.getOrNull(pager.settledPage)?.let { preferences.edit().putString("last_category", it).apply() }
    }
    fun updateLibrary(requestScope: VideoLibraryUpdateScope = VideoLibraryUpdateScope.All) {
        scope.launchUiAction(context) { VideoLibraryUpdateWorker.startNow(context, requestScope) }
    }
    LaunchedEffect(Unit) {
        graph.videoDownloads.observe()
        graph.videoExtensions.loadInstalled()
        VideoLibraryUpdateWorker.schedule(context)
    }
    Scaffold(topBar = {
        AnimatedContent(targetState = selectedIds.isNotEmpty(), transitionSpec = {
            materialFadeThroughIn(initialScale = 1f) togetherWith materialFadeThroughOut()
        }, label = "videoLibraryToolbar") { selectionMode ->
            if (selectionMode) {
                val visibleIds = visibleEntries.map { it.title }.filter {
                    videoCategories.getOrElse(pager.currentPage) { "Default" } in it.libraryCategories()
                }.map { it.id }
                LibrarySelectionToolbar(
                    selectedCount = selectedIds.size,
                    onClickUnselectAll = { selectedIds = emptyList() },
                    onClickSelectAll = { selectedIds = (selectedIds + visibleIds).distinct() },
                    onClickInvertSelection = {
                        selectedIds =
                            (selectedIds - visibleIds.toSet()) + visibleIds.filterNot { it in selectedIds }
                    },
                )
            } else {
                SearchToolbar(searchEnabled = true, searchQuery = query, onChangeSearchQuery = {
                    query = it
                }, titleContent = {
                    AppBarTitle(androidx.compose.ui.res.stringResource(R.string.video_library_screen_title))
                }, navigateUp = {
                    if (onBack !=
                        null
                    ) {
                        onBack()
                    } else {
                        navigator.pop()
                    }
                }, actions = {
                    IconButton(onClick = {
                        showFilter = true
                    }) { Icon(MaterialSymbols.Rounded.FilterList, stringResource(MR.strings.action_filter)) }
                    AppBarActions(
                        listOf(
                            AppBar.OverflowAction(
                                title = stringResource(MR.strings.action_update_library),
                                onClick = { updateLibrary() },
                            ),
                            AppBar.OverflowAction(
                                title = androidx.compose.ui.res.stringResource(R.string.video_update_category),
                                onClick = {
                                    videoCategories.getOrNull(pager.currentPage)?.let {
                                        updateLibrary(VideoLibraryUpdateScope.Category(it))
                                    }
                                },
                            ),
                            AppBar.OverflowAction(
                                title = androidx.compose.ui.res.stringResource(R.string.video_open_random),
                                onClick = {
                                    visibleEntries.filter {
                                        videoCategories.getOrNull(pager.currentPage) in
                                            it.title.libraryCategories()
                                    }
                                        .randomOrNull()?.let { navigator.push(VideoDetailsScreen(it.title.id)) }
                                        ?: scope.launchUiAction(context) {
                                            snackbarHostState.showSnackbar(noEntriesMessage)
                                        }
                                },
                            ),
                        ),
                    )
                })
            }
        }
    }, snackbarHost = { androidx.compose.material3.SnackbarHost(snackbarHostState) }, bottomBar = {
        LibraryBottomActionMenu(
            visible = selectedIds.isNotEmpty(),
            onChangeCategoryClicked = { if (!busy) editCategories = true },
            onMarkAsReadClicked = {
                runSelectionAction { ids ->
                    graph.videoStore.markWatched(ids, true)
                    ids.forEach { graph.videoTracking.recordCompletion(it) }
                }
            },
            onMarkAsUnreadClicked = { runSelectionAction { graph.videoStore.markWatched(it, false) } },
            onDownloadClicked = {
                scope.launchUiAction(context) {
                    episodeActions.download(
                        selected.flatMap { title ->
                            graph.videoStore.episodes(title.id).filterNot { it.watched }.map { VideoUpdate(title, it) }
                        },
                    )
                }
            },
            onDeleteClicked = { if (!busy) removeSelected = true },
            onMigrateClicked = if (selected.size == 1) {
                { selected.single().let { navigator.push(VideoGlobalSearchScreen(it.title, it.id)) } }
            } else {
                null
            },
            markAsReadLabel = androidx.compose.ui.res.stringResource(R.string.video_mark_watched),
            markAsUnreadLabel = androidx.compose.ui.res.stringResource(R.string.video_mark_unwatched),
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (settings.showTabs) {
                PrimaryScrollableTabRow(
                    selectedTabIndex = pager.currentPage.coerceAtMost(videoCategories.lastIndex),
                    edgePadding = 8.dp,
                ) {
                    videoCategories.forEachIndexed { index, category ->
                        Tab(
                            selectedContentColor = MaterialTheme.colorScheme.primary,
                            unselectedContentColor = MaterialTheme.colorScheme.onSurface,
                            selected = pager.currentPage == index,
                            onClick = {
                                scope.launchUiAction(context) { pager.animateScrollToPage(index) }
                            },
                            text = {
                                Text(
                                    if (settings.showCount) {
                                        "$category (${visibleEntries.count {
                                            category in it.title.libraryCategories()
                                        }})"
                                    } else {
                                        category
                                    },
                                )
                            },
                        )
                    }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            VideoErrorToast(error)
            HorizontalPager(pager, Modifier.weight(1f), verticalAlignment = Alignment.Top) { page ->
                val category = videoCategories.getOrNull(page) ?: return@HorizontalPager
                var refreshing by remember(category) { mutableStateOf(false) }
                PullRefresh(
                    refreshing = refreshing,
                    enabled = selectedIds.isEmpty(),
                    onRefresh = {
                        scope.launchUiAction(context) {
                            if (!VideoLibraryUpdateWorker.startNow(
                                    context,
                                    VideoLibraryUpdateScope.Category(category),
                                )
                            ) {
                                return@launchUiAction
                            }
                            refreshing = true
                            try {
                                delay(1_000)
                            } finally {
                                refreshing = false
                            }
                        }
                    },
                ) {
                    val titles = visibleEntries.map { it.title }.filter {
                        category in
                            it.libraryCategories()
                    }
                    if (titles.isEmpty()) {
                        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
                            Text(
                                androidx.compose.ui.res.stringResource(
                                    if (query.isNullOrBlank()) {
                                        R.string.video_empty_category
                                    } else {
                                        R.string.video_empty_match
                                    },
                                ),
                            )
                        }
                    } else {
                        @Composable
                        fun LibraryItem(title: VideoTitle) {
                            val eps = visibleEntries.firstOrNull { it.title.id == title.id }?.episodes.orEmpty()
                            val click = {
                                if (selectedIds.isNotEmpty()) {
                                    toggle(
                                        title.id,
                                    )
                                } else {
                                    navigator.push(VideoDetailsScreen(title.id)).let {
                                        Unit
                                    }
                                }
                            }
                            val longClick = {
                                toggle(title.id)
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            val resume = resumeVideoEpisode(eps)
                            val onContinue: (() -> Unit)? = if (settings.showContinue && resume != null &&
                                selectedIds.isEmpty()
                            ) {
                                (
                                    {
                                        scope.launchUiAction(context) {
                                            val stored = context.appGraph.videoLibrary.ensureEpisodes(title)
                                            val next = resumeVideoEpisode(stored)
                                            next?.let {
                                                context.startActivity(VideoPlayerActivity.intent(context, it.id))
                                            }
                                        }
                                    }
                                    )
                            } else {
                                null
                            }
                            val cover = MangaCover(title.id, title.sourceId, title.favorite, title.cover, null)
                            val artwork: @Composable () -> Unit = {
                                VideoArtwork(
                                    title,
                                    modifier = (
                                        if (settings.display ==
                                            3
                                        ) {
                                            Modifier.fillMaxHeight().aspectRatio(1f)
                                        } else {
                                            Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                                        }
                                        ).clip(MaterialTheme.shapes.extraSmall),
                                )
                            }
                            val badges: @Composable RowScope.() -> Unit = {
                                if (settings.downloadBadge) {
                                    DownloadsBadge(
                                        eps.count {
                                            downloads[it.id]?.state ==
                                                Download.STATE_COMPLETED
                                        },
                                    )
                                }
                                if (settings.unwatchedBadge) UnreadBadge(eps.count { !it.watched }.toLong())
                            }
                            val languageBadge: @Composable RowScope.() -> Unit = {
                                if (settings.languageBadge) {
                                    LanguageBadge(false, sources[title.sourceId]?.lang.orEmpty())
                                }
                            }
                            when (settings.display) {
                                3 -> MangaListItem(
                                    cover,
                                    title.title,
                                    click,
                                    longClick,
                                    {
                                        badges()
                                        languageBadge()
                                    },
                                    isSelected =
                                    title.id in selectedIds,
                                    onClickContinueReading = onContinue,
                                    coverContent = artwork,
                                )
                                1 -> MangaComfortableGridItem(
                                    cover,
                                    title.title,
                                    click,
                                    longClick,
                                    isSelected =
                                    title.id in selectedIds,
                                    onClickContinueReading = onContinue,
                                    coverBadgeStart = badges,
                                    coverBadgeEnd = languageBadge,
                                    coverContent = artwork,
                                )
                                else -> MangaCompactGridItem(
                                    cover,
                                    click,
                                    longClick,
                                    isSelected = title.id in selectedIds,
                                    title = title.title.takeIf {
                                        settings.display ==
                                            0
                                    },
                                    onClickContinueReading = onContinue,
                                    coverBadgeStart = badges,
                                    coverBadgeEnd = languageBadge,
                                    coverContent = artwork,
                                )
                            }
                        }
                        val scroll = viewModel.scrollState(category)
                        val listState = scroll.list
                        val gridState = scroll.grid
                        Box(Modifier.fillMaxSize()) {
                            if (settings.display == 3) {
                                LazyColumn(state = listState) {
                                    items(titles.size, key = { titles[it].id }) { index -> LibraryItem(titles[index]) }
                                }
                                BackToTopButton(listState, Modifier.align(Alignment.BottomEnd).padding(16.dp))
                            } else {
                                LazyLibraryGrid(
                                    modifier = Modifier.fillMaxSize(),
                                    state = gridState,
                                    columns = if (landscape) settings.landscapeColumns else settings.columns,
                                    contentPadding = PaddingValues(0.dp),
                                ) {
                                    items(titles, key = { it.id }) { title -> LibraryItem(title) }
                                }
                                BackToTopButton(gridState, Modifier.align(Alignment.BottomEnd).padding(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    VideoEpisodeActionDialogs(episodeActions)
    if (showFilter) {
        VideoLibrarySettingsDialog(
            settings,
            { settings = it },
            { showFilter = false },
        )
    }
    if (editCategories && selected.isNotEmpty()) {
        VideoCategoryDialog(selected.first(), { editCategories = false }, showRemoveAction = false) { updated ->
            runSelectionAction { ids ->
                ids.forEach { id ->
                    graph.videoStore.title(id)?.let { graph.videoStore.save(it.copy(categories = updated.categories)) }
                }
            }
        }
    }
    if (removeSelected) {
        AlertDialog(
            onDismissRequest = { removeSelected = false },
            title = { Text("Remove ${selectedIds.size} videos from library?") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(deleteDownloads, { deleteDownloads = it })
                    Text("Also delete downloaded episodes")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val removeDownloads = deleteDownloads
                    runSelectionAction { ids ->
                        ids.forEach { id ->
                            if (removeDownloads) {
                                graph.videoStore.episodes(id).forEach {
                                    graph.videoDownloads.delete(it.id)
                                }
                            }
                            graph.videoStore.title(id)?.let {
                                graph.videoStore.save(it.copy(favorite = false, categories = emptyList()))
                            }
                        }
                        deleteDownloads = false
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removeSelected = false }) { Text("Cancel") } },
        )
    }
}
