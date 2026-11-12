package mihon.feature.video

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.SearchToolbar
import eu.kanade.presentation.library.components.LazyLibraryGrid
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.launchUiAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import tachiyomi.presentation.core.components.material.Scaffold

internal data class VideoMigrationSourceSearchScreen(
    val sourceId: Long,
    val initialQuery: String,
    val migrateTitleId: Long,
    val remainingTitleIds: List<Long>,
    val selectedSourceIds: List<Long>?,
) : Screen() {
    @Composable override fun Content() {
        val context = LocalContext.current
        val graph = context.appGraph
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        var query by rememberSaveable { mutableStateOf<String?>(initialQuery) }
        var titles by remember { mutableStateOf(emptyList<VideoTitle>()) }
        var nextPage by remember { mutableStateOf(1) }
        var hasMore by remember { mutableStateOf(true) }
        var loading by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var request by remember { mutableStateOf<Job?>(null) }
        DisposableEffect(Unit) { onDispose { request?.cancel() } }
        var candidate by remember { mutableStateOf<VideoTitle?>(null) }
        val pager = remember(query) {
            VideoCatalogPager(pageSize = 30) { page ->
                val source = graph.videoExtensions.source(sourceId)
                source.getSearchAnime(page, query.orEmpty(), source.getFilterList())
            }
        }
        val grid = rememberLazyGridState()
        fun load() {
            if (loading || !hasMore) return
            loading = true
            error = null
            request = scope.launchUiAction(context) {
                try {
                    val result = withContext(Dispatchers.IO) { pager.page(nextPage) }
                    titles = (titles + result.animes.map { VideoTitle.from(sourceId, it) }).distinctBy { it.url }
                    hasMore = result.hasNextPage
                    nextPage++
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = e.message ?: "Search failed"
                } finally {
                    loading = false
                }
            }
        }
        LaunchedEffect(pager) {
            request?.cancelAndJoin()
            loading = false
            titles = emptyList()
            nextPage = 1
            hasMore = true
            load()
        }
        val atEnd by remember { derivedStateOf { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.key == "more" } }
        LaunchedEffect(atEnd, nextPage) { if (atEnd && error == null) load() }
        Scaffold(topBar = {
            SearchToolbar(query, { query = it }, navigateUp = navigator::pop)
        }) { padding ->
            LazyLibraryGrid(
                Modifier.fillMaxSize().padding(padding),
                columns = 3,
                state = grid,
                contentPadding = PaddingValues(0.dp),
            ) {
                items(titles, key = { it.url }) { title -> VideoGridItem(title) { candidate = title } }
                if (hasMore) {
                    item(key = "more", span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.padding(16.dp)) {
                            if (error != null) {
                                TextButton(onClick = ::load) { Text("Retry: $error") }
                            } else {
                                CircularProgressIndicator()
                            }
                        }
                    }
                }
            }
        }
        VideoMigrationDialogs(migrateTitleId, candidate, { candidate = it }, remainingTitleIds, selectedSourceIds)
    }
}
