package mihon.feature.video

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.offline.Download
import eu.kanade.presentation.download.DownloadQueueItemMenu
import eu.kanade.presentation.download.DownloadQueueRow
import eu.kanade.presentation.util.launchUiAction
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.DragHandle
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.ListGroupHeader
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun videoDownloadQueueItems(listState: LazyListState): LazyListScope.() -> Unit {
    val context = LocalContext.current
    val graph = context.appGraph
    val scope = rememberCoroutineScope()
    val states by graph.videoDownloads.states.collectAsStateWithLifecycle()
    val order by graph.videoDownloads.queueOrder.collectAsStateWithLifecycle()
    val installed by graph.videoExtensions.installed.collectAsStateWithLifecycle()
    val queued = states.filterValues { it.state != Download.STATE_COMPLETED }
    var requests by remember { mutableStateOf(emptyList<VideoUpdate>()) }
    var draggingSource by remember { mutableStateOf<Long?>(null) }
    var draggingGroup by remember { mutableStateOf(false) }
    LaunchedEffect(queued.keys, order) {
        requests =
            queued.keys.sortedWith(
                compareBy<Long> {
                    order.indexOf(it).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE
                },
            ).mapNotNull { id ->
                graph.videoStore.episode(id)?.let { episode ->
                    graph.videoStore.title(episode.titleId)?.let { VideoUpdate(it, episode) }
                }
            }
    }
    val groups = requests.groupBy { it.title.sourceId }
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val fromKey = from.key as? String ?: return@rememberReorderableLazyListState
        val toKey = to.key as? String ?: return@rememberReorderableLazyListState
        if (fromKey.startsWith("video-item:") && toKey.startsWith("video-item:")) {
            val fromId = fromKey.substringAfter(':').toLong()
            val toId = toKey.substringAfter(':').toLong()
            val first = requests.indexOfFirst { it.episode.id == fromId }
            val last = requests.indexOfFirst { it.episode.id == toId }
            if (first >= 0 && last >= 0 && requests[first].title.sourceId == requests[last].title.sourceId) {
                requests = requests.toMutableList().apply { add(last, removeAt(first)) }
            }
        } else if (fromKey.startsWith("video-source:") && toKey.startsWith("video-source:")) {
            val sources = groups.keys.toMutableList()
            val first = sources.indexOf(fromKey.substringAfter(':').toLong())
            val last = sources.indexOf(toKey.substringAfter(':').toLong())
            if (first >= 0 && last >= 0) {
                sources.add(last, sources.removeAt(first))
                requests = sources.flatMap { groups[it].orEmpty() }
            }
        }
    }
    fun persist() {
        draggingSource = null
        draggingGroup = false
        graph.videoDownloads.reorderQueue(requests.map { it.episode.id })
    }
    fun move(request: VideoUpdate, top: Boolean, series: Boolean) {
        val selected = requests.filter {
            if (series) {
                it.title.id == request.title.id
            } else {
                it.episode.id ==
                    request.episode.id
            }
        }
        val rest = requests - selected.toSet()
        requests = if (top) selected + rest else rest + selected
        persist()
    }
    return {
        if (requests.isNotEmpty()) {
            item(key = "video-queue-header") {
                Text(stringResource(MR.strings.label_videos), Modifier.padding(16.dp))
            }
        }
        groups.forEach { (sourceId, group) ->
            val source = installed.flatMap { it.sources }.firstOrNull { it.id == sourceId }
            item(key = "video-source:$sourceId") {
                ReorderableItem(reorder, "video-source:$sourceId", enabled = draggingSource == null) { dragging ->
                    Surface(
                        color = if (dragging) {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        } else {
                            MaterialTheme.colorScheme.background
                        },
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(
                                top = MaterialTheme.padding.small,
                                end = MaterialTheme.padding.small,
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ListGroupHeader(
                                text = "${source?.name ?: sourceId} (${group.size})",
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                MaterialSymbols.Rounded.DragHandle,
                                null,
                                Modifier.draggableHandle(onDragStarted = {
                                    draggingGroup =
                                        true
                                }, onDragStopped = ::persist).padding(MaterialTheme.padding.small),
                            )
                        }
                    }
                }
            }
            if (!draggingGroup) {
                items(group, key = { "video-item:${it.episode.id}" }) { request ->
                    val id = request.episode.id
                    val state = states[id]
                    ReorderableItem(
                        reorder,
                        "video-item:$id",
                        enabled =
                        draggingSource == null || draggingSource == sourceId,
                    ) { dragging ->
                        DownloadQueueRow(
                            title = request.title.title,
                            subtitle = request.episode.name,
                            progressLabel = "${state?.percent ?: 0}%",
                            progress =
                            (state?.percent ?: 0) / 100f,
                            isDragging = dragging,
                            handle = {
                                Icon(
                                    MaterialSymbols.Rounded.DragHandle,
                                    null,
                                    Modifier.draggableHandle(onDragStarted = {
                                        draggingSource =
                                            sourceId
                                    }, onDragStopped = ::persist).padding(MaterialTheme.padding.small),
                                )
                            },
                            menu = {
                                DownloadQueueItemMenu(
                                    canMoveToTop = requests.firstOrNull() != request,
                                    canMoveToBottom =
                                    requests.lastOrNull() != request,
                                    onMove = { move(request, it, false) },
                                    onMoveSeries = { move(request, it, true) },
                                    onCancel = { scope.launchUiAction(context) { graph.videoDownloads.delete(id) } },
                                    onCancelSeries = {
                                        scope.launchUiAction(context) {
                                            requests.filter {
                                                it.title.id ==
                                                    request.title.id
                                            }.forEach { graph.videoDownloads.delete(it.episode.id) }
                                        }
                                    },
                                    extraActions = { closeMenu ->
                                        DropdownMenuItem(text = {
                                            Text(
                                                stringResource(
                                                    if (state?.state ==
                                                        Download.STATE_FAILED
                                                    ) {
                                                        MR.strings.action_retry
                                                    } else if (state?.state ==
                                                        Download.STATE_STOPPED
                                                    ) {
                                                        MR.strings.action_resume
                                                    } else {
                                                        MR.strings.action_pause
                                                    },
                                                ),
                                            )
                                        }, onClick = {
                                            if (state?.state ==
                                                Download.STATE_FAILED
                                            ) {
                                                scope.launchUiAction(context) { graph.videoDownloads.retry(id) }
                                            } else {
                                                graph.videoDownloads.pause(id, state?.state != Download.STATE_STOPPED)
                                            }
                                        })
                                    },
                                )
                            },
                        )
                    }
                }
            }
        }
        item(key = "comic-queue-header") { Text(stringResource(MR.strings.label_comics), Modifier.padding(16.dp)) }
    }
}
