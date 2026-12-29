package mihon.feature.video

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import mihon.app.di.appGraph

/** The duplicate is the migration origin; the open details entry is already the chosen target. */
internal data class VideoMigrationTargetScreen(val originId: Long, val targetId: Long) : Screen() {
    @Composable
    override fun Content() {
        val store = LocalContext.current.appGraph.videoStore
        val navigator = LocalNavigator.currentOrThrow
        var target by remember { mutableStateOf<VideoTitle?>(null) }
        LaunchedEffect(targetId) {
            target = store.title(targetId)
            if (target == null) navigator.pop()
        }
        VideoMigrationDialogs(originId, target, { candidate ->
            target = candidate
        }, emptyList(), null, onDismiss = { navigator.pop() })
    }
}
