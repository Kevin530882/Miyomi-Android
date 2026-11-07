package mihon.feature.video

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBarTitle
import eu.kanade.presentation.components.SearchToolbar
import eu.kanade.presentation.library.components.CoverTextOverlay
import eu.kanade.presentation.library.components.LazyLibraryGrid
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.OpenInNew
import mihon.icons.materialsymbols.rounded.Refresh
import mihon.icons.materialsymbols.rounded.Search
import tachiyomi.presentation.core.components.material.Scaffold
import kotlin.coroutines.cancellation.CancellationException

@Composable
internal fun VideoLibraryContent() {
    val context = LocalContext.current
    val graph = context.appGraph
    val navigator = LocalNavigator.currentOrThrow
    val scope = rememberCoroutineScope()
    val library by graph.videoStore.library.collectAsStateWithLifecycle(emptyList())
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var openStream by remember { mutableStateOf(false) }
    val pager = rememberPagerState { videoCategories.size }
    LaunchedEffect(Unit) {
        graph.videoExtensions.loadInstalled()
        VideoLibraryUpdateWorker.schedule(context)
    }
    Scaffold(topBar = {
        SearchToolbar(searchEnabled = false, searchQuery = query, onChangeSearchQuery = {
            query = it
        }, titleContent = { AppBarTitle("Video library") }, navigateUp = { navigator.pop() }, actions = {
            IconButton(enabled = !busy, onClick = {
                scope.launch {
                    busy = true
                    try {
                        error = graph.videoLibrary.updateAll().takeIf { it.isNotEmpty() }?.joinToString("\n")
                    } catch (
                        e: CancellationException,
                    ) {
                        throw e
                    } catch (e: Exception) {
                        error = e.message
                    } finally {
                        busy = false
                    }
                }
            }) { Icon(MaterialSymbols.Rounded.Refresh, "Refresh library") }
            IconButton(onClick = { query = "" }) { Icon(MaterialSymbols.Rounded.Search, "Search video library") }
            IconButton(onClick = {
                openStream = true
            }) { Icon(MaterialSymbols.AutoMirroredRounded.OpenInNew, "Open stream") }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryScrollableTabRow(selectedTabIndex = pager.currentPage, edgePadding = 8.dp) {
                videoCategories.forEachIndexed { index, category ->
                    Tab(selected = pager.currentPage == index, onClick = {
                        scope.launch { pager.animateScrollToPage(index) }
                    }, text = { Text(category) })
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            HorizontalPager(pager, Modifier.weight(1f), verticalAlignment = Alignment.Top) { page ->
                val titles = library.filter {
                    videoCategories[page] in it.libraryCategories() &&
                        it.title.contains(query.orEmpty(), true)
                }
                if (titles.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(24.dp)) {
                        Text(if (query.isNullOrBlank()) "No videos in this category" else "No matching videos")
                    }
                } else {
                    LazyLibraryGrid(
                        modifier = Modifier.fillMaxSize(),
                        columns = 3,
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        items(titles, key = { it.id }) { title ->
                            Box(
                                Modifier.clip(MaterialTheme.shapes.small).clickable {
                                    navigator.push(VideoDetailsScreen(title.id))
                                }.padding(4.dp),
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(0.67f).clip(RoundedCornerShape(4.dp)),
                                ) {
                                    VideoArtwork(title, modifier = Modifier.fillMaxSize())
                                    CoverTextOverlay(title = title.title)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (openStream) {
        OpenVideoStreamDialog({ openStream = false }) { titleId ->
            openStream = false
            navigator.push(VideoDetailsScreen(titleId))
        }
    }
}
