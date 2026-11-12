package mihon.feature.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.library.components.LazyLibraryGrid
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.Settings
import tachiyomi.presentation.core.components.material.Scaffold
import kotlin.coroutines.cancellation.CancellationException

data class VideoSourceScreen(
    val sourceId: Long,
    val startWithLatest: Boolean = false,
    val startWithSearch: Boolean = false,
    val categoryLabel: String? = null,
    val genre: String? = null,
    val initialQuery: String = "",
) : Screen() {
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val graph = context.appGraph
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        var query by rememberSaveable { mutableStateOf(initialQuery) }
        var requestedQuery by rememberSaveable { mutableStateOf(initialQuery) }
        var latest by rememberSaveable { mutableStateOf(startWithLatest) }
        var searching by rememberSaveable { mutableStateOf(startWithSearch) }
        var version by remember { mutableIntStateOf(0) }
        var sourceName by remember { mutableStateOf("Videos") }
        var supportsLatest by remember { mutableStateOf(false) }
        var configurable by remember { mutableStateOf(false) }
        val grid = rememberLazyGridState()
        val focus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        val catalog = remember(sourceId, requestedQuery, latest, searching, version) {
            VideoCatalogPager(pageSize = 30) { sourcePage ->
                val source = graph.videoExtensions.source(sourceId)
                withContext(Dispatchers.IO) {
                    when {
                        requestedQuery.isNotBlank() -> source.getSearchAnime(
                            sourcePage,
                            requestedQuery,
                            source.getFilterList(),
                        )
                        latest && source.supportsLatest -> source.getLatestUpdates(sourcePage)
                        else -> source.getPopularAnime(sourcePage)
                    }
                }
            }
        }
        var page by remember(catalog) { mutableIntStateOf(1) }
        var titles by remember(catalog) { mutableStateOf<List<VideoTitle>>(emptyList()) }
        var hasMore by remember(catalog) { mutableStateOf(!(searching && requestedQuery.isBlank())) }
        var busy by remember(catalog) { mutableStateOf(true) }
        var error by remember(catalog) { mutableStateOf<String?>(null) }
        VideoErrorToast(error)
        var retry by remember(catalog) { mutableIntStateOf(0) }
        fun search() {
            keyboard?.hide()
            requestedQuery = query.trim()
            searching = true
            version++
        }
        LaunchedEffect(catalog) { grid.scrollToItem(0) }
        LaunchedEffect(catalog, page, retry) {
            busy = true
            error = null
            try {
                if (graph.videoExtensions.installed.value.isEmpty()) graph.videoExtensions.loadInstalled()
                val source = graph.videoExtensions.source(sourceId)
                sourceName = source.name
                supportsLatest = source.supportsLatest
                configurable = source is ConfigurableAnimeSource
                if (searching && requestedQuery.isBlank()) return@LaunchedEffect
                val result = catalog.page(page)
                val incoming = result.animes.map { VideoTitle.from(sourceId, it) }.filter {
                    genre == null || it.genre.orEmpty().split(',').any { tag -> tag.trim().equals(genre, true) }
                }
                titles = (if (page == 1) incoming else titles + incoming).distinctBy { it.url }
                hasMore = result.hasNextPage
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Catalog unavailable"
            } finally {
                busy = false
            }
        }
        val nearEnd by remember {
            derivedStateOf {
                val info = grid.layoutInfo
                (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 9
            }
        }
        LaunchedEffect(nearEnd, busy, hasMore, error) {
            if (nearEnd && !busy && hasMore && error == null) page++
        }
        Scaffold(topBar = {
            AppBar(title = categoryLabel ?: sourceName, navigateUp = { navigator.pop() }, actions = {
                if (configurable) {
                    IconButton(onClick = { navigator.push(VideoSourceSettingsScreen(sourceId)) }) {
                        Icon(MaterialSymbols.Rounded.Settings, "Source settings")
                    }
                }
            })
        }) { padding ->
            LazyLibraryGrid(
                modifier = Modifier.fillMaxSize().padding(padding),
                state = grid,
                columns = 3,
                contentPadding = PaddingValues(0.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            query,
                            { query = it },
                            Modifier.fillMaxWidth().focusRequester(focus),
                            label = { Text("Search $sourceName") },
                            singleLine = true,
                            trailingIcon = {
                                if (query.isNotEmpty()) {
                                    IconButton(onClick = {
                                        query = ""
                                        requestedQuery = ""
                                        searching = true
                                        version++
                                    }) { Icon(MaterialSymbols.Rounded.Close, "Clear search") }
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { search() }),
                        )
                        LaunchedEffect(Unit) { if (startWithSearch) focus.requestFocus() }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { search() }) { Text("Search") }
                            FilledTonalButton(onClick = {
                                searching = false
                                latest = false
                                query = ""
                                requestedQuery = ""
                            }) { Text("Popular") }
                            if (supportsLatest) {
                                FilledTonalButton(onClick = {
                                    searching = false
                                    latest = true
                                    query = ""
                                    requestedQuery = ""
                                }) { Text("Latest") }
                            }
                        }
                    }
                }
                items(titles, key = { it.url }) { title ->
                    VideoGridItem(title) {
                        scope.launchUiAction(context) {
                            val saved = graph.videoStore.find(sourceId, title.url) ?: graph.videoStore.save(title)
                            navigator.push(VideoDetailsScreen(saved.id))
                        }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        if (busy) CircularProgressIndicator()
                        error?.let {
                            TextButton(onClick = { retry++ }) { Text("Retry") }
                        }
                        if (!busy && !hasMore && titles.isEmpty()) Text("No matching videos")
                    }
                }
            }
        }
    }
}
