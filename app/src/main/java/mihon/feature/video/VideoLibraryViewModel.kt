package mihon.feature.video

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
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
class VideoLibraryViewModel(store: VideoStore) : ViewModel() {
    val library = store.library.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    internal val entries = store.libraryEntries.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val categories = store.categories.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val scroll = mutableMapOf<String, CategoryScroll>()

    internal fun scrollState(category: String): CategoryScroll {
        scroll.keys.retainAll(categories.value.toSet())
        return scroll.getOrPut(category) { CategoryScroll() }
    }

    internal class CategoryScroll(val list: LazyListState = LazyListState(), val grid: LazyGridState = LazyGridState())
}
