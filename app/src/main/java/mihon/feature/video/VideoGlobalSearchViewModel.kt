package mihon.feature.video

import android.content.Context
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
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SourceFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class VideoGlobalSearchViewModel(
    context: Context,
    private val extensions: VideoExtensionManager,
    private val store: VideoStore,
    private val preferences: SourcePreferences,
) : ViewModel() {
    private val prefs = context.getSharedPreferences("video_global_search", Context.MODE_PRIVATE)
    var query by mutableStateOf<String?>("")
    var filter by mutableStateOf(
        if (prefs.getBoolean("pinned_only", false)) SourceFilter.PinnedOnly else SourceFilter.All,
    )
        private set
    var onlyResults by mutableStateOf(prefs.getBoolean("has_results", false))
        private set
    var sources by mutableStateOf<List<AnimeSource>>(emptyList())
        private set
    var results by mutableStateOf<Map<Long, List<VideoTitle>>>(emptyMap())
        private set
    var errors by mutableStateOf<Map<Long, String>>(emptyMap())
        private set
    val sortedSources get() = sources.sortedWith(
        compareBy(
            { results[it.id].isNullOrEmpty() },
            { it.id !in extensions.pinnedSources.value },
            { "${it.name.lowercase()} (${it.lang})" },
        ),
    )
    val listState = LazyListState()
    val rowStates = mutableMapOf<Long, LazyListState>()
    private var screen: VideoGlobalSearchScreen? = null
    private var request: Job? = null
    private var submittedQuery = ""

    fun initialize(screen: VideoGlobalSearchScreen) {
        if (this.screen == screen) {
            if (request?.isActive != true && (request?.isCancelled == true || results.size < sources.size)) {
                search(resume = true)
            }
            return
        }
        this.screen = screen
        query = screen.initialQuery
        search()
    }

    fun selectFilter(value: SourceFilter) {
        filter = value
        prefs.edit().putBoolean("pinned_only", value == SourceFilter.PinnedOnly).apply()
        search()
    }

    fun toggleResults() {
        onlyResults = !onlyResults
        prefs.edit().putBoolean("has_results", onlyResults).apply()
    }

    fun cancel() {
        request?.cancel()
    }

    fun search(resume: Boolean = false) {
        request?.cancel()
        val screen = screen ?: return
        val term = if (resume) submittedQuery else query.orEmpty().trim()
        submittedQuery = term
        if (!resume) {
            results = emptyMap()
            errors = emptyMap()
            sources = emptyList()
            rowStates.clear()
        }
        if (term.isEmpty()) return
        request = viewModelScope.launch {
            extensions.loadInstalled()
            val originalSource = screen.migrateTitleId?.let { store.title(it)?.sourceId }
            val languages = preferences.enabledLanguages.get()
            sources = extensions.installed.value.filter { it.error == null }.flatMap { it.sources }
                .distinctBy { it.id }.filter {
                    it.id != originalSource &&
                        (
                            screen.selectedSourceIds?.contains(it.id)
                                ?: (it.id !in extensions.hiddenSources.value && it.lang in languages)
                            ) &&
                        (
                            screen.migrateTitleId != null || filter == SourceFilter.All ||
                                it.id in extensions.pinnedSources.value
                            )
                }.sortedWith(
                    compareBy({
                        it.id !in extensions.pinnedSources.value
                    }, { "${it.name.lowercase()} (${it.lang})" }),
                )
            val semaphore = Semaphore(5)
            coroutineScope {
                sources.filter { it.id !in results }.forEach { source ->
                    launch {
                        semaphore.withPermit {
                            try {
                                val titles = withTimeout(30_000) { searchVideoSource(source, term) }
                                results = results + (source.id to titles)
                            } catch (e: CancellationException) {
                                if (e is kotlinx.coroutines.TimeoutCancellationException) {
                                    errors = errors + (source.id to (e.message ?: e.javaClass.simpleName))
                                    results = results + (source.id to emptyList())
                                } else {
                                    throw e
                                }
                            } catch (e: Throwable) {
                                if (e is VirtualMachineError || e is ThreadDeath) throw e
                                errors = errors + (source.id to (e.message ?: e.javaClass.simpleName))
                                results = results + (source.id to emptyList())
                            }
                        }
                    }
                }
            }
        }
    }
}
