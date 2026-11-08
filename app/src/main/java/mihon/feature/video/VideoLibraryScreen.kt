package mihon.feature.video

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.AppBarTitle
import eu.kanade.presentation.components.SearchToolbar
import eu.kanade.presentation.library.components.CoverTextOverlay
import eu.kanade.presentation.library.components.LazyLibraryGrid
import eu.kanade.presentation.manga.components.LibraryBottomActionMenu
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.OpenInNew
import mihon.icons.materialsymbols.rounded.FlipToBack
import mihon.icons.materialsymbols.rounded.Refresh
import mihon.icons.materialsymbols.rounded.SelectAll
import tachiyomi.presentation.core.components.material.Scaffold
import kotlin.coroutines.cancellation.CancellationException

@Composable
internal fun VideoLibraryContent() {
    val context = LocalContext.current
    val graph = context.appGraph
    val navigator = LocalNavigator.currentOrThrow
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val library by graph.videoStore.library.collectAsStateWithLifecycle(emptyList())
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var openStream by remember { mutableStateOf(false) }
    var selectedIds by rememberSaveable { mutableStateOf(emptyList<Long>()) }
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
        scope.launch {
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
    val pager = rememberPagerState { videoCategories.size }
    LaunchedEffect(Unit) {
        graph.videoExtensions.loadInstalled()
        VideoLibraryUpdateWorker.schedule(context)
    }
    Scaffold(topBar = {
        if (selectedIds.isNotEmpty()) {
            AppBar(
                title = "Video library",
                actionModeCounter = selectedIds.size,
                onCancelActionMode = { selectedIds = emptyList() },
                actionModeActions = {
                    val visibleIds = library.filter {
                        videoCategories[pager.currentPage] in it.libraryCategories() &&
                            it.title.contains(query.orEmpty(), true)
                    }.map { it.id }
                    AppBarActions(
                        listOf(
                            AppBar.Action("Select all", MaterialSymbols.Rounded.SelectAll, onClick = {
                                selectedIds = (selectedIds + visibleIds).distinct()
                            }),
                            AppBar.Action("Invert selection", MaterialSymbols.Rounded.FlipToBack, onClick = {
                                selectedIds =
                                    (selectedIds - visibleIds.toSet()) + visibleIds.filterNot { it in selectedIds }
                            }),
                        ),
                    )
                },
            )
        } else {
            SearchToolbar(searchEnabled = true, searchQuery = query, onChangeSearchQuery = {
                query = it
            }, titleContent = { AppBarTitle("Video library") }, navigateUp = { navigator.pop() }, actions = {
                IconButton(enabled = !busy, onClick = {
                    scope.launch {
                        busy = true
                        try {
                            error = graph.videoLibrary.updateAll().takeIf { it.isNotEmpty() }?.joinToString("\n")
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
                }) { Icon(MaterialSymbols.Rounded.Refresh, "Refresh library") }
                IconButton(onClick = {
                    openStream = true
                }) { Icon(MaterialSymbols.AutoMirroredRounded.OpenInNew, "Open stream") }
            })
        }
    }, bottomBar = {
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
            onDownloadClicked = null,
            onDeleteClicked = { if (!busy) removeSelected = true },
            onMigrateClicked = null,
            markAsReadLabel = "Mark as watched",
            markAsUnreadLabel = "Mark as unwatched",
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryScrollableTabRow(selectedTabIndex = pager.currentPage, edgePadding = 8.dp) {
                videoCategories.forEachIndexed { index, category ->
                    Tab(selected = pager.currentPage == index, onClick = {
                        scope.launch { pager.animateScrollToPage(index) }
                    }, text = { Text(category) })
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            HorizontalPager(pager, Modifier.weight(1f), verticalAlignment = Alignment.Top) { page ->
                val titles = library.filter {
                    videoCategories[page] in it.libraryCategories() &&
                        it.title.contains(query.orEmpty(), true)
                }
                if (titles.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(24.dp)) {
                        Text(if (query.isNullOrBlank()) "No videos in this category" else "No matching videos")
                    }
                } else {
                    LazyLibraryGrid(
                        modifier = Modifier.fillMaxSize(),
                        columns = 3,
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        items(titles, key = { it.id }) { title ->
                            Box(
                                Modifier.clip(MaterialTheme.shapes.small)
                                    .background(
                                        if (title.id in
                                            selectedIds
                                        ) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.background
                                        },
                                    )
                                    .combinedClickable(
                                        onLongClick = {
                                            toggle(title.id)
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        },
                                        onClick = {
                                            if (selectedIds.isNotEmpty()) {
                                                toggle(title.id)
                                            } else {
                                                navigator.push(VideoDetailsScreen(title.id))
                                            }
                                        },
                                    ).semantics { this.selected = title.id in selectedIds }.padding(4.dp),
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(0.67f).clip(RoundedCornerShape(4.dp)),
                                ) {
                                    VideoArtwork(title, modifier = Modifier.fillMaxSize())
                                    CoverTextOverlay(title = title.title)
                                    if (title.id in
                                        selectedIds
                                    ) {
                                        Checkbox(true, null, Modifier.align(Alignment.TopStart))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (openStream) {
        OpenVideoStreamDialog({ openStream = false }) { titleId ->
            openStream = false
            navigator.push(VideoDetailsScreen(titleId))
        }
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
