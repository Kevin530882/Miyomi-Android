package mihon.feature.video

import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.offline.Download
import eu.kanade.presentation.manga.components.ChapterDownloadAction
import eu.kanade.presentation.manga.components.MangaBottomActionMenu
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.R
import kotlinx.coroutines.CoroutineScope
import mihon.app.di.appGraph
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class VideoEpisodeActions(private val context: Context, private val scope: CoroutineScope) {
    private val graph get() = context.appGraph
    var downloadRequests by mutableStateOf(emptyList<VideoUpdate>())
    var deleteRequests by mutableStateOf(emptyList<VideoUpdate>())

    fun bookmark(items: List<VideoUpdate>, value: Boolean) {
        scope.launchUiAction(context) { graph.videoStore.bookmarkEpisodes(items.map { it.episode.id }.toSet(), value) }
    }

    fun watched(items: List<VideoUpdate>, value: Boolean) {
        scope.launchUiAction(context) {
            graph.videoStore.markEpisodesWatched(items.map { it.episode.id }.toSet(), value)
            items.map { it.title.id }.distinct().forEach { graph.videoTracking.recordCompletion(it) }
        }
    }

    fun download(items: List<VideoUpdate>, action: ChapterDownloadAction = ChapterDownloadAction.START) {
        if (action == ChapterDownloadAction.DELETE || action == ChapterDownloadAction.CANCEL) {
            deleteRequests = items
            return
        }
        val pending = items.filter { graph.videoDownloads.states.value[it.episode.id] == null }
        items.filterNot { it in pending }.forEach {
            val state = graph.videoDownloads.states.value[it.episode.id]
            if (state?.state == Download.STATE_FAILED) {
                scope.launchUiAction(context) { graph.videoDownloads.retry(it.episode.id) }
            } else if (state?.state != Download.STATE_COMPLETED) {
                graph.videoDownloads.pause(it.episode.id, false)
            }
        }
        downloadRequests = pending
    }
}

@Composable
internal fun rememberVideoEpisodeActions(): VideoEpisodeActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(context, scope) { VideoEpisodeActions(context, scope) }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun VideoEpisodeActionDialogs(actions: VideoEpisodeActions) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    actions.downloadRequests.firstOrNull()?.let { request ->
        androidx.compose.runtime.key(request.episode.id) {
            VideoDownloadDialog(request.title, request.episode, dismiss = {
                actions.downloadRequests = emptyList()
            }, onQueued = { height ->
                context.appGraph.videoDownloads.enqueueBatch(actions.downloadRequests.drop(1), height)
            })
        }
    }
    if (actions.deleteRequests.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { actions.deleteRequests = emptyList() },
            title = { Text(stringResource(MR.strings.action_delete)) },
            text = { Text(actions.deleteRequests.joinToString("\n") { it.episode.name }) },
            confirmButton = {
                TextButton(onClick = {
                    val requests = actions.deleteRequests
                    actions.deleteRequests = emptyList()
                    scope.launchUiAction(context) {
                        requests.forEach { context.appGraph.videoDownloads.delete(it.episode.id) }
                    }
                }) { Text(stringResource(MR.strings.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    actions.deleteRequests = emptyList()
                }) { Text(stringResource(MR.strings.action_cancel)) }
            },
        )
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun VideoEpisodeSelectionBar(
    selected: List<VideoUpdate>,
    actions: VideoEpisodeActions,
    modifier: Modifier = Modifier,
    onAction: () -> Unit,
    previous: (() -> Unit)? = null,
) {
    val states by LocalContext.current.appGraph.videoDownloads.states.collectAsStateWithLifecycle()
    fun perform(action: () -> Unit) {
        try {
            action()
        } finally {
            onAction()
        }
    }
    MangaBottomActionMenu(
        visible = selected.isNotEmpty(),
        modifier = modifier,
        onBookmarkClicked = {
            perform { actions.bookmark(selected, true) }
        }.takeIf { selected.any { !it.episode.bookmark } },
        onRemoveBookmarkClicked = { perform { actions.bookmark(selected, false) } }.takeIf {
            selected.isNotEmpty() &&
                selected.all { it.episode.bookmark }
        },
        onMarkAsReadClicked = {
            perform { actions.watched(selected, true) }
        }.takeIf { selected.any { !it.episode.watched } },
        onMarkAsUnreadClicked = { perform { actions.watched(selected, false) } }.takeIf {
            selected.any {
                it.episode.watched ||
                    it.episode.position > 0
            }
        },
        onMarkPreviousAsReadClicked = previous?.let { action -> { perform(action) } },
        onDownloadClicked = { perform { actions.download(selected) } }.takeIf {
            selected.any {
                states[it.episode.id]?.state !=
                    Download.STATE_COMPLETED
            }
        },
        onDeleteClicked = { perform { actions.deleteRequests = selected } }.takeIf {
            selected.any {
                states[it.episode.id]?.state ==
                    Download.STATE_COMPLETED
            }
        },
        markAsReadLabel = stringResource(R.string.video_mark_watched),
        markAsUnreadLabel = stringResource(R.string.video_mark_unwatched),
        markPreviousLabel = stringResource(R.string.video_mark_previous),
    )
}
