package eu.kanade.tachiyomi.ui.download

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.animateFloatingActionButton
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.offline.Download
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.DropdownMenu
import eu.kanade.presentation.components.NestedMenuItem
import eu.kanade.presentation.download.DownloadQueueList
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.launchUiAction
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.Sort
import mihon.icons.materialsymbols.roundedfilled.Pause
import mihon.icons.materialsymbols.roundedfilled.PlayArrow
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.Pill
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object DownloadQueueScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = metroViewModel<DownloadQueueViewModel>()
        val context = LocalContext.current
        val graph = context.appGraph
        val scope = rememberCoroutineScope()
        val videoStates by graph.videoDownloads.states.collectAsStateWithLifecycle()
        val videoQueue = videoStates.filterValues { it.state != Download.STATE_COMPLETED }
        LaunchedEffect(Unit) { graph.videoDownloads.observe() }
        val downloadList by viewModel.state.collectAsStateWithLifecycle()
        val downloadCount by remember {
            derivedStateOf {
                downloadList.sumOf { it.downloads.size } +
                    videoStates.count { it.value.state != Download.STATE_COMPLETED }
            }
        }

        val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
        var fabExpanded by remember { mutableStateOf(true) }
        val nestedScrollConnection = remember {
            // All this lines just for fab state :/
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    fabExpanded = available.y >= 0
                    return scrollBehavior.nestedScrollConnection.onPreScroll(available, source)
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    return scrollBehavior.nestedScrollConnection.onPostScroll(consumed, available, source)
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    return scrollBehavior.nestedScrollConnection.onPreFling(available)
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    return scrollBehavior.nestedScrollConnection.onPostFling(consumed, available)
                }
            }
        }

        Scaffold(
            topBar = {
                AppBar(
                    titleContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(MR.strings.label_download_queue),
                                maxLines = 1,
                                modifier = Modifier.weight(1f, false),
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (downloadCount > 0) {
                                val pillAlpha = if (isSystemInDarkTheme()) 0.12f else 0.08f
                                Pill(
                                    text = "$downloadCount",
                                    modifier = Modifier.padding(start = 4.dp),
                                    color = MaterialTheme.colorScheme.onBackground
                                        .copy(alpha = pillAlpha),
                                    fontSize = 14.sp,
                                )
                            }
                        }
                    },
                    navigateUp = navigator::pop,
                    actions = {
                        if (downloadList.isNotEmpty() || videoQueue.isNotEmpty()) {
                            var sortExpanded by remember { mutableStateOf(false) }
                            val onDismissRequest = { sortExpanded = false }
                            DropdownMenu(
                                expanded = sortExpanded,
                                onDismissRequest = onDismissRequest,
                            ) {
                                NestedMenuItem(
                                    text = { Text(text = stringResource(MR.strings.action_order_by_upload_date)) },
                                    children = { closeMenu ->
                                        DropdownMenuItem(
                                            text = { Text(text = stringResource(MR.strings.action_newest)) },
                                            onClick = {
                                                viewModel.reorderQueue(
                                                    { it.chapter.dateUpload },
                                                    true,
                                                )
                                                scope.launchUiAction(context) {
                                                    val episodes = videoQueue.keys.mapNotNull {
                                                        graph.videoStore.episode(it)
                                                    }
                                                    graph.videoDownloads.reorderQueue(
                                                        episodes.sortedBy {
                                                            it.uploaded
                                                        }.asReversed().map { it.id },
                                                    )
                                                }
                                                closeMenu()
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(text = stringResource(MR.strings.action_oldest)) },
                                            onClick = {
                                                viewModel.reorderQueue(
                                                    { it.chapter.dateUpload },
                                                    false,
                                                )
                                                scope.launchUiAction(context) {
                                                    val episodes = videoQueue.keys.mapNotNull {
                                                        graph.videoStore.episode(it)
                                                    }
                                                    graph.videoDownloads.reorderQueue(
                                                        episodes.sortedBy {
                                                            it.uploaded
                                                        }.map { it.id },
                                                    )
                                                }
                                                closeMenu()
                                            },
                                        )
                                    },
                                )
                                NestedMenuItem(
                                    text = {
                                        Text(
                                            if (videoQueue.isEmpty()) {
                                                stringResource(MR.strings.action_order_by_chapter_number)
                                            } else {
                                                androidx.compose.ui.res.stringResource(
                                                    if (downloadList.isEmpty()) {
                                                        eu.kanade.tachiyomi.R.string.video_queue_order_episode
                                                    } else {
                                                        eu.kanade.tachiyomi.R.string.video_queue_order_both
                                                    },
                                                )
                                            },
                                        )
                                    },
                                    children = { closeMenu ->
                                        DropdownMenuItem(
                                            text = { Text(text = stringResource(MR.strings.action_asc)) },
                                            onClick = {
                                                viewModel.reorderQueue(
                                                    { it.chapter.chapterNumber },
                                                    false,
                                                )
                                                scope.launchUiAction(context) {
                                                    val episodes = videoQueue.keys.mapNotNull {
                                                        graph.videoStore.episode(it)
                                                    }
                                                    graph.videoDownloads.reorderQueue(
                                                        episodes.sortedBy {
                                                            it.number
                                                        }.map { it.id },
                                                    )
                                                }
                                                closeMenu()
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(text = stringResource(MR.strings.action_desc)) },
                                            onClick = {
                                                viewModel.reorderQueue(
                                                    { it.chapter.chapterNumber },
                                                    true,
                                                )
                                                scope.launchUiAction(context) {
                                                    val episodes = videoQueue.keys.mapNotNull {
                                                        graph.videoStore.episode(it)
                                                    }
                                                    graph.videoDownloads.reorderQueue(
                                                        episodes.sortedBy {
                                                            it.number
                                                        }.asReversed().map { it.id },
                                                    )
                                                }
                                                closeMenu()
                                            },
                                        )
                                    },
                                )
                            }

                            AppBarActions(
                                listOf(
                                    AppBar.Action(
                                        title = stringResource(MR.strings.action_sort),
                                        icon = MaterialSymbols.AutoMirroredRounded.Sort,
                                        onClick = { sortExpanded = true },
                                    ),
                                    AppBar.OverflowAction(
                                        title = stringResource(MR.strings.action_cancel_all),
                                        onClick = {
                                            viewModel.clearQueue()
                                            scope.launchUiAction(context) {
                                                videoQueue.keys.forEach { graph.videoDownloads.delete(it) }
                                            }
                                        },
                                    ),
                                ),
                            )
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
            floatingActionButton = {
                val comicsRunning by viewModel.isDownloaderRunning.collectAsStateWithLifecycle()
                val isRunning = comicsRunning || videoQueue.values.any { it.state == Download.STATE_DOWNLOADING }
                SmallExtendedFloatingActionButton(
                    text = {
                        val id = if (isRunning) {
                            MR.strings.action_pause
                        } else {
                            MR.strings.action_resume
                        }
                        Text(text = stringResource(id))
                    },
                    icon = {
                        val icon = if (isRunning) {
                            MaterialSymbols.RoundedFilled.Pause
                        } else {
                            MaterialSymbols.RoundedFilled.PlayArrow
                        }
                        Icon(imageVector = icon, contentDescription = null)
                    },
                    onClick = {
                        if (isRunning) {
                            viewModel.pauseDownloads()
                            graph.videoDownloads.pauseAll(true)
                        } else {
                            viewModel.startDownloads()
                            graph.videoDownloads.pauseAll(false)
                        }
                    },
                    expanded = fabExpanded,
                    modifier = Modifier.animateFloatingActionButton(
                        visible = downloadList.isNotEmpty() || videoQueue.isNotEmpty(),
                        alignment = Alignment.BottomEnd,
                    ),
                )
            },
        ) { contentPadding ->
            if (downloadList.isEmpty() && videoQueue.isEmpty()) {
                EmptyScreen(
                    stringRes = MR.strings.information_no_downloads,
                    modifier = Modifier.padding(contentPadding),
                )
                return@Scaffold
            }

            val queueListState = rememberLazyListState()
            val videoItems = mihon.feature.video.videoDownloadQueueItems(queueListState)
            DownloadQueueList(
                sections = downloadList,
                lazyListState = queueListState,
                contentPadding = contentPadding,
                onReorder = viewModel::reorder,
                onMove = viewModel::move,
                onMoveSeries = viewModel::moveSeries,
                onCancel = { viewModel.cancel(listOf(it)) },
                onCancelSeries = viewModel::cancelSeries,
                modifier = Modifier.nestedScroll(nestedScrollConnection),
                videoContent = videoItems,
            )
        }
    }
}
