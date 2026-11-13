package mihon.feature.video

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import mihon.core.metro.AppCoroutineScope
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import kotlin.coroutines.cancellation.CancellationException

data class VideoHomeSource(
    val id: Long,
    val name: String,
    val language: String,
    val extension: String,
    val version: Long,
) {
    val key: String get() = "$extension:$version:$id"
}

enum class VideoHomeRailKind { POPULAR, LATEST, GENRE }

data class VideoHomeRail(
    val key: String,
    val kind: VideoHomeRailKind,
    val titles: List<VideoTitle>,
    val genre: String? = null,
)

data class VideoHomeFeed(
    val rails: List<VideoHomeRail> = emptyList(),
    val seeAll: List<VideoTitle> = emptyList(),
    val loading: Boolean = false,
    val errors: List<String> = emptyList(),
    val fetchedAt: Long? = null,
    val browsePage: Int = 1,
    val browseHasNext: Boolean = false,
    val browseLoading: Boolean = false,
    val browseError: String? = null,
) {
    val featured: VideoTitle? get() = rails.firstOrNull { it.titles.isNotEmpty() }?.titles?.first()
    val heroTitles: List<VideoTitle> get() = rails.firstOrNull {
        it.kind == VideoHomeRailKind.POPULAR
    }?.titles.orEmpty().take(5)

    fun isFresh(now: Long): Boolean = fetchedAt?.let { now - it in 0 until CACHE_DURATION_MS } ?: false

    companion object {
        internal const val CACHE_DURATION_MS = 15 * 60 * 1000L
    }
}

data class VideoHomeState(
    val sources: List<VideoHomeSource> = emptyList(),
    val selected: VideoHomeSource? = null,
    val feed: VideoHomeFeed = VideoHomeFeed(),
    val initializing: Boolean = true,
    val sourceError: String? = null,
)

/** Session cache outlives the composable. Each source owns its requests and cached rails. */
@Inject
@SingleIn(AppScope::class)
class VideoHomeRepository(
    private val extensions: VideoExtensionManager,
    preferences: PreferenceStore,
    @AppCoroutineScope private val scope: CoroutineScope,
) {
    private val selectedSource = preferences.getLong(Preference.appStateKey("video_home_source"), 0)
    private val lock = Any()
    private val cache = LinkedHashMap<String, VideoHomeFeed>(8, 0.75f, true)
    private val requests = mutableMapOf<String, Job>()
    private val browsePagers = mutableMapOf<String, VideoCatalogPager>()
    private val browseRequests = mutableMapOf<String, Job>()
    private val _details = MutableStateFlow<Map<String, VideoTitle?>>(emptyMap())
    val details = _details.asStateFlow()
    private val _state = MutableStateFlow(VideoHomeState())
    val state = _state.asStateFlow()
    private var observing = false
    internal var nowMillis: () -> Long = { System.nanoTime() / 1_000_000 }

    fun activate() {
        synchronized(lock) {
            if (!observing) {
                observing = true
                scope.launch {
                    extensions.installed.collect { installed -> reconcile(installed) }
                }
            }
        }
        // Scan installed APKs, without requesting repository indexes or discarding cached catalogs.
        scope.launch {
            try {
                extensions.loadInstalled()
                reconcile(extensions.installed.value)
                synchronized(lock) { _state.value = _state.value.copy(initializing = false, sourceError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                synchronized(lock) {
                    _state.value =
                        _state.value.copy(initializing = false, sourceError = e.message ?: "Sources unavailable")
                }
            }
        }
    }

    private fun reconcile(installed: List<InstalledVideoExtension>) {
        synchronized(lock) {
            val sources = installed.filter { it.error == null }.flatMap { extension ->
                extension.sources.map { source ->
                    VideoHomeSource(source.id, source.name, source.lang, extension.pkg, extension.versionCode)
                }
            }.distinctBy { it.id }.sortedWith(compareBy({ it.name.lowercase() }, { it.language }))
            val validKeys = sources.map { it.key }.toSet()
            cache.keys.retainAll(validKeys)
            browsePagers.keys.retainAll(validKeys)
            browseRequests.keys.toList().filterNot { it in validKeys }.forEach { browseRequests.remove(it)?.cancel() }
            requests.keys.toList().filterNot { it in validKeys }.forEach { requests.remove(it)?.cancel() }
            val selected = sources.firstOrNull { it.id == selectedSource.get() } ?: sources.firstOrNull()
            if (selected != null) selectedSource.set(selected.id)
            _state.value = _state.value.copy(sources = sources, selected = selected)
            publish()
            selected?.let {
                // Re-entering Home must retain every loaded page, even after the freshness interval.
                if (cache[it.key]?.fetchedAt == null) load(it, force = false)
            }
        }
    }

    fun select(sourceId: Long) {
        synchronized(lock) {
            val source = _state.value.sources.firstOrNull { it.id == sourceId } ?: return
            selectedSource.set(source.id)
            _state.value = _state.value.copy(selected = source)
            publish()
            load(source, force = false)
        }
    }

    fun refresh() {
        synchronized(lock) {
            val selected = _state.value.selected
            if (selected == null) activate() else load(selected, force = true)
        }
    }

    internal suspend fun loadDetails(title: VideoTitle) {
        val key = "${title.sourceId}:${title.url}"
        if (_details.value.containsKey(key)) return
        val result = try {
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                kotlinx.coroutines.withTimeout(30_000) {
                    val source = extensions.source(title.sourceId)
                    val details = if (title.fetchType == eu.kanade.tachiyomi.animesource.model.FetchType.Seasons) {
                        source.getAnimeSeasonUpdate(title.toSource(), emptyList(), true, false).anime
                    } else {
                        source.getAnimeEpisodeUpdate(title.toSource(), emptyList(), true, false).anime
                    }
                    title.withDetails(details)
                }
            }
        } catch (e: TimeoutCancellationException) {
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e is VirtualMachineError || e is ThreadDeath) throw e
            null
        }
        synchronized(lock) {
            _details.value =
                (_details.value + (key to result)).entries.toList().takeLast(40).associate { it.toPair() }
        }
    }

    fun loadMore() {
        synchronized(lock) {
            val choice = _state.value.selected ?: return
            val previous = cache[choice.key] ?: return
            val pager = browsePagers[choice.key] ?: return
            if (previous.loading || previous.browseLoading || !previous.browseHasNext ||
                choice.key in browseRequests
            ) {
                return
            }
            cache[choice.key] = previous.copy(browseLoading = true, browseError = null)
            publish()
            val job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    val page = pager.page(previous.browsePage + 1)
                    synchronized(lock) {
                        if (browsePagers[choice.key] === pager) {
                            cache[choice.key] =
                                previous.copy(
                                    seeAll = (
                                        previous.seeAll +
                                            page.animes.map {
                                                VideoTitle.from(choice.id, it)
                                            }
                                        ).distinctBy { it.url },
                                    browsePage =
                                    previous.browsePage + 1,
                                    browseHasNext = page.hasNextPage,
                                    browseError = null,
                                )
                            browseRequests.remove(choice.key)
                            publish()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    synchronized(lock) {
                        if (browsePagers[choice.key] === pager) {
                            cache[choice.key] = previous.copy(browseError = e.message ?: "Unable to load more videos")
                            browseRequests.remove(choice.key)
                            publish()
                        }
                    }
                }
            }
            browseRequests[choice.key] = job
            job.invokeOnCompletion {
                synchronized(lock) {
                    if (browseRequests[choice.key] ===
                        job
                    ) {
                        browseRequests.remove(choice.key)
                    }
                }
            }
            job.start()
        }
    }

    fun invalidate(sourceId: Long) {
        synchronized(lock) {
            val choice = _state.value.sources.firstOrNull { it.id == sourceId } ?: return
            requests.remove(choice.key)?.cancel()
            cache.remove(choice.key)
            _details.value = _details.value.filterKeys { !it.startsWith("$sourceId:") }
            publish()
            if (_state.value.selected?.id == sourceId) load(choice, force = true)
        }
    }

    fun sourceSettingsChanged(sourceId: Long) {
        scope.launch {
            try {
                extensions.reloadSource(sourceId)
                invalidate(sourceId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                synchronized(lock) { _state.value = _state.value.copy(sourceError = e.message) }
            }
        }
    }

    private fun load(choice: VideoHomeSource, force: Boolean) {
        if (requests.containsKey(choice.key)) return
        val previous = cache[choice.key] ?: VideoHomeFeed()
        if (!force && previous.isFresh(nowMillis())) return
        browseRequests.remove(choice.key)?.cancel()
        cache[choice.key] = previous.copy(loading = true, errors = emptyList())
        publish()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val source = extensions.source(choice.id)
                val pager = VideoCatalogPager(pageSize = 15) { source.getPopularAnime(it) }
                synchronized(lock) { browsePagers[choice.key] = pager }
                val fetched = fetch(source, pager)
                synchronized(lock) {
                    if (_state.value.sources.any { it.key == choice.key }) {
                        val rails = if (fetched.rails.isEmpty() &&
                            fetched.errors.isNotEmpty()
                        ) {
                            previous.rails
                        } else {
                            fetched.rails
                        }
                        cache[choice.key] = fetched.copy(
                            rails = rails,
                            seeAll = if (fetched.seeAll.isEmpty() &&
                                fetched.errors.isNotEmpty()
                            ) {
                                previous.seeAll
                            } else {
                                fetched.seeAll
                            },
                            fetchedAt = nowMillis(),
                        )
                        evict()
                        publish()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                synchronized(lock) {
                    if (_state.value.sources.any { it.key == choice.key }) {
                        cache[choice.key] =
                            previous.copy(errors = listOf(e.message ?: "Catalog unavailable"), fetchedAt = nowMillis())
                        publish()
                    }
                }
            }
        }
        requests[choice.key] = job
        job.invokeOnCompletion {
            synchronized(lock) {
                if (requests[choice.key] === job) requests.remove(choice.key)
            }
        }
        job.start()
    }

    private suspend fun fetch(source: AnimeSource, pager: VideoCatalogPager): VideoHomeFeed = coroutineScope {
        val popular = async {
            listing {
                val page = pager.page(1)
                AnimesPage(page.animes, page.hasNextPage)
            }
        }
        val latest = if (source.supportsLatest) async { listing { source.getLatestUpdates(1) } } else null
        val popularResult = popular.await()
        val latestResult = latest?.await()
        val rails = buildList {
            popularResult.getOrNull()?.let {
                add(VideoHomeRail("popular", VideoHomeRailKind.POPULAR, titles(source.id, it)))
            }
            latestResult?.getOrNull()?.let {
                add(VideoHomeRail("latest", VideoHomeRailKind.LATEST, titles(source.id, it)))
            }
        }.filter { it.titles.isNotEmpty() }
        val genres = rails.flatMap { it.titles }.distinctBy { it.url }.flatMap { title ->
            title.genre.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { it to title }
        }.groupBy({ it.first }, { it.second }).filterValues { it.size >= 3 }.entries.take(4).map { (genre, titles) ->
            VideoHomeRail("genre:$genre", VideoHomeRailKind.GENRE, titles, genre)
        }
        VideoHomeFeed(
            rails = rails + genres,
            seeAll = popularResult.getOrNull()?.let { titles(source.id, it).take(15) }.orEmpty(),
            browseHasNext = popularResult.getOrNull()?.hasNextPage ?: false,
            errors = listOfNotNull(
                popularResult.exceptionOrNull()?.let { "Popular: ${it.message}" },
                latestResult?.exceptionOrNull()?.let { "Recently added: ${it.message}" },
            ),
        )
    }

    private suspend fun listing(fetch: suspend () -> AnimesPage): Result<AnimesPage> = try {
        Result.success(kotlinx.coroutines.withTimeout(30_000) { fetch() })
    } catch (e: TimeoutCancellationException) {
        Result.failure(e)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        if (e is VirtualMachineError || e is ThreadDeath) throw e
        Result.failure(e)
    }

    private fun titles(sourceId: Long, page: AnimesPage) = page.animes.map { VideoTitle.from(sourceId, it) }
        .filter { it.url.isNotBlank() && it.title.isNotBlank() }.distinctBy { it.url }

    private fun publish() {
        _state.value = _state.value.copy(feed = _state.value.selected?.let { cache[it.key] } ?: VideoHomeFeed())
    }

    private fun evict() {
        while (cache.size > 8) {
            val key = cache.keys.firstOrNull { it != _state.value.selected?.key && it !in requests } ?: break
            cache.remove(key)
            browsePagers.remove(key)
        }
    }
}
