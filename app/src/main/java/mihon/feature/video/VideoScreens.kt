package mihon.feature.video

import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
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
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.Tab
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.R
import mihon.app.di.appGraph
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.coroutines.cancellation.CancellationException

data object VideosTab : Tab {
    private val reselect = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    override suspend fun onReselect(navigator: cafe.adriel.voyager.navigator.Navigator) {
        reselect.trySend(Unit)
    }

    @Composable internal fun ReselectEffect(onReselect: () -> Unit) {
        val action by androidx.compose.runtime.rememberUpdatedState(onReselect)
        LaunchedEffect(Unit) { for (event in reselect) action() }
    }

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
    override fun Content() {
        var library by rememberSaveable { mutableStateOf(false) }
        androidx.activity.compose.BackHandler(library) { library = false }
        val saved = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        saved.SaveableStateProvider(if (library) "library" else "home") {
            if (library) {
                VideoLibraryContent { library = false }
            } else {
                ReselectEffect { }
                VideosHomeScreen { library = true }
            }
        }
    }
}

data object VideoLibraryScreen : Screen() {
    @Composable override fun Content() = VideoLibraryContent()
}

@Composable
internal fun VideoTrackingDialog(titleId: Long, dismiss: () -> Unit) {
    val context = LocalContext.current
    val graph = context.appGraph
    val services = graph.videoTracking.services()
    val scope = rememberCoroutineScope()
    var service by remember { mutableStateOf(services.firstOrNull()?.id) }
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<VideoTrackSearch>>(emptyList()) }
    var links by remember { mutableStateOf<List<VideoTracking>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun runAction(action: suspend () -> Unit) {
        scope.launchUiAction(context) {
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
                VideoErrorToast(error)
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
        supportingContent = { Text(title.libraryCategories().joinToString(" / ")) },
        leadingContent = { VideoArtwork(title, modifier = Modifier.size(56.dp, 80.dp)) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}
