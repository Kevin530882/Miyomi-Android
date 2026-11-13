package mihon.feature.video

import androidx.compose.foundation.lazy.grid.LazyGridState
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
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class VideoSourceMode { SEARCH, POPULAR, LATEST }

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class VideoSourceViewModel(private val extensions: VideoExtensionManager) : ViewModel() {
    var query by mutableStateOf("")
    var sourceName by mutableStateOf("")
        private set
    var supportsLatest by mutableStateOf(false)
        private set
    var configurable by mutableStateOf(false)
        private set
    internal var activeMode by mutableStateOf<VideoSourceMode?>(null)
        private set
    var titles by mutableStateOf(emptyList<VideoTitle>())
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var hasMore by mutableStateOf(false)
        private set
    var limited by mutableStateOf(false)
        private set
    val grid = LazyGridState()
    private var screen: VideoSourceScreen? = null
    private var mode = VideoSourceMode.POPULAR
    private var requestedQuery = ""
    private var page = 1
    private var pager: VideoCatalogPager? = null
    private var request: Job? = null
    private var initialization: Job? = null

    fun initialize(screen: VideoSourceScreen) {
        if (this.screen == screen) return
        this.screen = screen
        query = screen.initialQuery
        request?.cancel()
        initialization?.cancel()
        initialization = viewModelScope.launch {
            try {
                if (extensions.installed.value.isEmpty()) extensions.loadInstalled()
                val source = extensions.source(screen.sourceId)
                sourceName = source.name
                supportsLatest = source.supportsLatest
                configurable = source is ConfigurableAnimeSource
                if (screen.initialQuery.isNotBlank()) {
                    start(VideoSourceMode.SEARCH)
                } else if (!screen.startWithSearch) {
                    start(if (screen.startWithLatest) VideoSourceMode.LATEST else VideoSourceMode.POPULAR)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
            }
        }
    }

    internal fun start(mode: VideoSourceMode) {
        val screen = screen ?: return
        request?.cancel()
        this.mode = mode
        requestedQuery = if (mode == VideoSourceMode.SEARCH) query.trim() else ""
        if (mode != VideoSourceMode.SEARCH) query = ""
        activeMode = null
        titles = emptyList()
        page = 1
        busy = false
        error = null
        limited = false
        hasMore = mode != VideoSourceMode.SEARCH || requestedQuery.isNotBlank()
        val search = requestedQuery
        pager = VideoCatalogPager(pageSize = 30) { sourcePage ->
            val source = extensions.source(screen.sourceId)
            withContext(Dispatchers.IO) {
                when (mode) {
                    VideoSourceMode.SEARCH -> source.getSearchAnime(sourcePage, search, source.getFilterList())
                    VideoSourceMode.LATEST -> source.getLatestUpdates(sourcePage)
                    VideoSourceMode.POPULAR -> source.getPopularAnime(sourcePage)
                }
            }
        }
        grid.requestScrollToItem(0)
        request = viewModelScope.launch { fetchPage() }
    }

    fun loadMore() {
        if (busy || !hasMore || error != null) return
        request = viewModelScope.launch { fetchPage() }
    }

    fun retry() {
        error = null
        loadMore()
    }

    private suspend fun fetchPage() {
        val screen = screen ?: return
        val pager = pager ?: return
        if (!hasMore) return
        busy = true
        try {
            val result = pager.page(page)
            if (pager !== this.pager) return
            val incoming = result.animes.map { VideoTitle.from(screen.sourceId, it) }.filter {
                screen.genre == null || it.genre.orEmpty().split(',').any { tag ->
                    tag.trim().equals(screen.genre, true)
                }
            }
            titles = (titles + incoming).distinctBy { it.url }.take(MAX_RESULTS)
            limited = titles.size >= MAX_RESULTS && result.hasNextPage
            hasMore = result.hasNextPage && !limited
            activeMode = mode
            page++
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message
        } finally {
            if (pager === this.pager) busy = false
        }
    }

    private companion object {
        const val MAX_RESULTS = 600
    }
}
