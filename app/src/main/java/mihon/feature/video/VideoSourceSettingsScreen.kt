package mihon.feature.video

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.animesource.preferenceKey
import eu.kanade.tachiyomi.ui.browse.extension.details.ExtensionPreferenceContent
import eu.kanade.tachiyomi.ui.browse.extension.details.ExtensionPreferenceScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import tachiyomi.presentation.core.screens.LoadingScreen
import kotlin.coroutines.cancellation.CancellationException

data class VideoSourceSettingsScreen(val sourceId: Long) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        Column(Modifier.fillMaxSize()) {
            AppBar(title = "Video source settings", navigateUp = { navigator.pop() })
            VideoSourcePreferences(sourceId, Modifier.weight(1f))
        }
    }
}

@Composable
internal fun VideoSourcePreferences(sourceId: Long, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val graph = context.appGraph
    var savedDialogKey by rememberSaveable(sourceId) { mutableStateOf<String?>(null) }
    var error by remember(sourceId) { mutableStateOf<String?>(null) }
    val screen by produceState<ExtensionPreferenceScreen?>(null, sourceId) {
        try {
            if (graph.videoExtensions.installed.value.isEmpty()) graph.videoExtensions.loadInstalled()
            val source = graph.videoExtensions.source(sourceId) as ConfigurableAnimeSource
            val preferences = withContext(Dispatchers.IO) {
                context.getSharedPreferences(source.preferenceKey(), Context.MODE_PRIVATE).apply { all }
            }
            value = ExtensionPreferenceScreen(context, source.toString(), preferences, savedDialogKey) {
                source.setupPreferenceScreen(it)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e is VirtualMachineError || e is ThreadDeath) throw e
            error = "Unable to open source settings. Update the extension and try again."
        }
    }
    DisposableEffect(sourceId) {
        onDispose { graph.videoHome.sourceSettingsChanged(sourceId) }
    }
    val preferenceScreen = screen
    if (preferenceScreen == null) {
        if (error == null) LoadingScreen(modifier) else Text(error.orEmpty(), modifier)
        return
    }
    DisposableEffect(preferenceScreen) {
        onDispose { preferenceScreen.dispose() }
    }
    SideEffect { savedDialogKey = preferenceScreen.dialogPreference?.key }
    ExtensionPreferenceContent(preferenceScreen, modifier)
}
