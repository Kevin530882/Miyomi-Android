package mihon.feature.video

import androidx.compose.foundation.lazy.LazyListState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class VideoHomeViewModel(store: VideoStore) : ViewModel() {
    // Keep the last values while details covers Home. An empty initial Flow value changes the row structure.
    val library = store.library.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val history = store.history.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val scroll = LinkedHashMap<String, LazyListState>(8, 0.75f, true)

    fun scrollState(source: String): LazyListState = scroll.getOrPut(source) { LazyListState() }.also {
        while (scroll.size > 8) scroll.remove(scroll.keys.first())
    }
}
