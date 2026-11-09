package mihon.feature.video

import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceFragmentCompat
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.animesource.preferenceKey
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import kotlin.coroutines.cancellation.CancellationException

data class VideoSourceSettingsScreen(val sourceId: Long) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val graph = LocalContext.current.appGraph
        DisposableEffect(sourceId) {
            onDispose { graph.videoHome.sourceSettingsChanged(sourceId) }
        }
        Column(Modifier.fillMaxSize()) {
            AppBar(title = "Video source settings", navigateUp = { navigator.pop() })
            // Source preferences retain Aniyomi's source_<id> keys for APK compatibility.
            AndroidView(modifier = Modifier.weight(1f), factory = { context ->
                val activity = context as androidx.fragment.app.FragmentActivity
                androidx.fragment.app.FragmentContainerView(context).apply {
                    id = R.id.video_source_preferences
                    if (activity.supportFragmentManager.findFragmentById(id) == null) {
                        activity.supportFragmentManager.beginTransaction().replace(
                            id,
                            VideoPreferencesFragment().apply {
                                arguments = Bundle().apply { putLong("source", sourceId) }
                            },
                        ).commit()
                    }
                }
            }, onRelease = { view ->
                val activity = view.context as androidx.fragment.app.FragmentActivity
                activity.supportFragmentManager.findFragmentById(view.id)?.let {
                    activity.supportFragmentManager.beginTransaction().remove(it).commitAllowingStateLoss()
                }
            })
        }
    }
}

class VideoPreferencesFragment : PreferenceFragmentCompat() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceScreen = preferenceManager.createPreferenceScreen(requireContext())
        lifecycleScope.launch {
            try {
                val manager = requireContext().appGraph.videoExtensions
                if (manager.installed.value.isEmpty()) manager.loadInstalled()
                val source = manager.source(requireArguments().getLong("source")) as ConfigurableAnimeSource
                preferenceManager.sharedPreferencesName = source.preferenceKey()
                preferenceScreen = preferenceManager.createPreferenceScreen(requireContext())
                source.setupPreferenceScreen(preferenceScreen)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                requireContext().toast("Unable to open source settings. Update the extension and try again.")
                preferenceScreen.addPreference(
                    androidx.preference.Preference(requireContext()).apply {
                        title = "Video source unavailable"
                        summary = "Update or reinstall this source extension and try again."
                        isSelectable = false
                    },
                )
            }
        }
    }
}
