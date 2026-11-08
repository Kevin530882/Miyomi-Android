package mihon.feature.video

import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.history.HistoryTab
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.updates.UpdatesTab
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.FilterList
import mihon.icons.materialsymbols.rounded.Refresh
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.DISABLED_ALPHA
import tachiyomi.presentation.core.components.material.SECONDARY_ALPHA
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.coroutines.cancellation.CancellationException
import androidx.compose.material3.Tab as MaterialTab

data object UnifiedUpdatesTab : Tab {
    override val options: TabOptions
        @Composable get(): TabOptions {
            val selected = LocalTabNavigator.current.current.key == key
            val image = AnimatedImageVector.animatedVectorResource(R.drawable.animated_updates)
            return TabOptions(
                2u,
                stringResource(MR.strings.label_recent_updates),
                rememberAnimatedVectorPainter(image, selected),
            )
        }

    @Composable
    override fun Content() {
        val state = rememberPagerState { 2 }
        val scope = rememberCoroutineScope()
        LaunchedEffect(state.currentPage) {
            if (state.currentPage == 0) HomeScreen.showBottomNav(true)
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().consumeWindowInsets(WindowInsets.statusBars)) {
            PrimaryTabRow(selectedTabIndex = state.currentPage) {
                listOf(R.string.video_updates_title, R.string.comic_updates_title).forEachIndexed { index, title ->
                    MaterialTab(
                        selected = state.currentPage == index,
                        onClick = { scope.launch { state.animateScrollToPage(index) } },
                        text = { Text(stringResource(title)) },
                    )
                }
            }
            HorizontalPager(state, Modifier.weight(1f), beyondViewportPageCount = 1) { page ->
                if (page == 0) VideoUpdatesContent() else UpdatesTab.Content(active = state.currentPage == 1)
            }
        }
    }
}

@Composable
private fun VideoUpdatesContent() {
    val context = LocalContext.current
    val graph = context.appGraph
    val navigator = LocalNavigator.currentOrThrow
    val scope = rememberCoroutineScope()
    val updates by graph.videoStore.updates.collectAsStateWithLifecycle(emptyList())
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showFilter by remember { mutableStateOf(false) }
    var selectedSources by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val installed by graph.videoExtensions.installed.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        (context as? MainActivity)?.ready = true
        graph.videoExtensions.loadInstalled()
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.video_updates_title)) }, actions = {
            IconButton(onClick = { showFilter = true }) { Icon(MaterialSymbols.Rounded.FilterList, "Filter sources") }
            IconButton(enabled = !busy, onClick = {
                scope.launch {
                    busy = true
                    error = null
                    try {
                        error = graph.videoLibrary.updateAll().takeIf { it.isNotEmpty() }?.joinToString("\n")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e.message
                    } finally {
                        busy = false
                    }
                }
            }) { Icon(MaterialSymbols.Rounded.Refresh, "Refresh video updates") }
        })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            if (busy) item { CircularProgressIndicator(Modifier.padding(16.dp)) }
            error?.let { item { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) } }
            val visibleUpdates = updates.filter { selectedSources.isEmpty() || it.title.sourceId in selectedSources }
            if (visibleUpdates.isEmpty()) {
                item {
                    Text(stringResource(R.string.video_no_updates), Modifier.padding(16.dp))
                }
            }
            items(visibleUpdates.sortedByDescending { it.episode.fetched }, key = { it.episode.id }) { update ->
                ListItem(
                    headlineContent = {
                        Text(
                            update.title.title,
                            maxLines = 2,
                            color = LocalContentColor.current.copy(
                                alpha = if (update.episode.watched) DISABLED_ALPHA else 1f,
                            ),
                        )
                    },
                    supportingContent = {
                        Text(
                            update.episode.name,
                            color = LocalContentColor.current.copy(
                                alpha = if (update.episode.watched) DISABLED_ALPHA else SECONDARY_ALPHA,
                            ),
                        )
                    },
                    modifier = Modifier.clickable {
                        context.startActivity(VideoPlayerActivity.intent(context, update.episode.id))
                    },
                    trailingContent = {
                        TextButton(onClick = {
                            navigator.push(VideoDetailsScreen(update.title.id))
                        }) { Text("Details") }
                    },
                )
            }
        }
    }
    if (showFilter) {
        val names = installed.flatMap { it.sources }.associate { it.id to it.name }
        val sources = (names.keys + updates.map { it.title.sourceId }).sortedBy { names[it].orEmpty() }
        AlertDialog(onDismissRequest = { showFilter = false }, title = { Text("Filter sources") }, text = {
            LazyColumn {
                item { TextButton(onClick = { selectedSources = emptySet() }) { Text("All sources") } }
                items(sources, key = { it }) { source ->
                    ListItem(
                        headlineContent = {
                            Text(names[source] ?: source.toString())
                        },
                        leadingContent = { Checkbox(source in selectedSources, null) },
                        modifier = Modifier.clickable {
                            selectedSources =
                                if (source in selectedSources) selectedSources - source else selectedSources + source
                        },
                    )
                }
            }
        }, confirmButton = { TextButton(onClick = { showFilter = false }) { Text("Close") } })
    }
}

data object ComicHistoryScreen : Screen() {
    @Composable override fun Content() = HistoryTab.Content()
}
