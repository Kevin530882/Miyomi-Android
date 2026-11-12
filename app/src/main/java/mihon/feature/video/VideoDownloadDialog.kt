package mihon.feature.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.animesource.model.Video
import mihon.app.di.appGraph
import kotlin.coroutines.cancellation.CancellationException

@UnstableApi
@Composable
internal fun VideoDownloadDialog(
    title: VideoTitle,
    episode: VideoEpisode,
    dismiss: () -> Unit,
    onQueued: ((Int?) -> Unit)? = null,
) {
    val context = LocalContext.current
    val graph = context.appGraph
    val scope = rememberCoroutineScope()
    var streams by remember { mutableStateOf<List<Video>>(emptyList()) }
    var plan by remember { mutableStateOf<VideoDownloadPlan?>(null) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    DisposableEffect(plan) {
        val current = plan
        onDispose { current?.release() }
    }
    LaunchedEffect(episode.id, retry) {
        busy = true
        error = null
        try {
            if (title.sourceId != DIRECT_VIDEO_SOURCE &&
                graph.videoExtensions.installed.value.isEmpty()
            ) {
                graph.videoExtensions.loadInstalled()
            }
            streams = graph.videoStreams.list(title, episode)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Streams unavailable"
        } finally {
            busy = false
        }
    }
    fun download(height: Int?) {
        try {
            graph.videoDownloads.enqueue(episode, plan ?: return, height)
            onQueued?.invoke(height)
            dismiss()
        } catch (e: Exception) {
            error = e.message ?: "Unable to queue download"
        }
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Download quality") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(episode.name, style = MaterialTheme.typography.bodyMedium)
            Text("Saved on this device until you delete it.", style = MaterialTheme.typography.bodySmall)
            if (busy) CircularProgressIndicator()
            error?.let {
                VideoErrorToast(it)
                TextButton(onClick = {
                    plan = null
                    retry++
                }) { Text("Retry") }
            }
            if (!busy) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val prepared = plan
                    if (prepared == null) {
                        items(streams.size) { i ->
                            TextButton(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = {
                                scope.launchUiAction(context) {
                                    busy = true
                                    error = null
                                    try {
                                        plan = graph.videoDownloads.prepare(title, streams[i])
                                    } catch (
                                        e: CancellationException,
                                    ) {
                                        throw e
                                    } catch (
                                        e: Exception,
                                    ) {
                                        error = e.message ?: "Manifest unavailable"
                                    } finally {
                                        busy = false
                                    }
                                }
                            }) { Text(streams[i].videoTitle.ifBlank { "Stream ${i + 1}" }, Modifier.padding(8.dp)) }
                        }
                    } else if (prepared.heights.isEmpty()) {
                        item {
                            TextButton(onClick = {
                                download(null)
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text("Download ${prepared.video.videoTitle.ifBlank { "source quality" }}")
                            }
                        }
                    } else {
                        items(prepared.heights.size) { i ->
                            TextButton(onClick = {
                                download(prepared.heights[i])
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text("Download ${prepared.heights[i]}p")
                            }
                        }
                    }
                }
            }
        }
    }, confirmButton = {
        if (plan != null && !busy) TextButton(onClick = { plan = null }) { Text("Change stream") }
    }, dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } })
}
