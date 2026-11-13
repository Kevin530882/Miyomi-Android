package mihon.feature.video

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal data class VideoDetailsData(
    val title: VideoTitle,
    val episodes: List<VideoEpisode>,
    val seasons: List<VideoTitle>,
    val tracks: List<VideoTracking>,
)

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class VideoDetailsViewModel(
    private val store: VideoStore,
    private val library: VideoLibrary,
    private val extensions: VideoExtensionManager,
) : ViewModel() {
    internal var data by mutableStateOf<VideoDetailsData?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var expanded by mutableStateOf(emptySet<Long>())
        private set
    var loadingSeasons by mutableStateOf(emptySet<Long>())
        private set
    var seasonErrors by mutableStateOf(emptyMap<Long, String>())
        private set
    val listState = LazyListState()
    private var screenId: Long? = null
    private var focusedEpisode: Long? = null
    private var initialChecked = false

    fun initialize(titleId: Long, episodeId: Long?) {
        if (screenId != null) return
        screenId = titleId
        focusedEpisode = episodeId
        viewModelScope.launch {
            store.detailsFlow(titleId).collect { snapshot ->
                data = snapshot
                snapshot ?: return@collect
                focusedEpisode?.let { id ->
                    snapshot.episodes.firstOrNull { it.id == id }?.let { episode ->
                        if (snapshot.seasons.any { it.id == episode.titleId }) expanded = expanded + episode.titleId
                        focusedEpisode = null
                    }
                }
                if (!initialChecked) {
                    initialChecked = true
                    if (!snapshot.title.contentInitialized) refresh(userInitiated = false)
                }
            }
        }
    }

    fun refresh(userInitiated: Boolean = true) {
        val title = data?.title ?: return
        if (busy) return
        busy = true
        refreshing = userInitiated
        error = null
        viewModelScope.launch {
            try {
                extensions.loadInstalled()
                library.refresh(title)
                seasonErrors = emptyMap()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
                if (e is VideoSeasonRefreshException) seasonErrors = e.failures
            } finally {
                busy = false
                refreshing = false
            }
        }
    }

    fun toggle(season: VideoTitle) {
        expanded = if (season.id in expanded) expanded - season.id else expanded + season.id
        if (season.id in expanded && !season.contentInitialized && !busy) loadSeason(season)
    }

    fun expandFor(episode: VideoEpisode) {
        if (data?.seasons?.any { it.id == episode.titleId } == true) expanded = expanded + episode.titleId
    }

    fun loadSeason(season: VideoTitle) {
        if (season.id in loadingSeasons) return
        loadingSeasons = loadingSeasons + season.id
        seasonErrors = seasonErrors - season.id
        viewModelScope.launch {
            try {
                extensions.loadInstalled()
                library.refresh(season)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                seasonErrors = seasonErrors + (season.id to (e.message ?: e.javaClass.simpleName))
            } finally {
                loadingSeasons = loadingSeasons - season.id
            }
        }
    }
}
