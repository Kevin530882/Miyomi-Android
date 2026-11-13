package mihon.feature.video

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.BackToTopButton
import eu.kanade.presentation.library.components.LazyLibraryGrid
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Check
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.Search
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
        val session = metroViewModel<VideoSourceViewModel>()
        val grid = session.grid
        val focus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) { session.initialize(this@VideoSourceScreen) }
        VideoErrorToast(session.error)
        val atEnd by remember(grid) {
            derivedStateOf { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.key == "more" }
        }
        // Returning to cached results does not request another page until the user scrolls.
        LaunchedEffect(grid, session) {
            snapshotFlow { grid.isScrollInProgress && atEnd }.distinctUntilChanged().collect { reached ->
                if (reached) session.loadMore()
            }
        }
        fun search() {
            keyboard?.hide()
            session.start(VideoSourceMode.SEARCH)
        }
        Scaffold(topBar = {
            AppBar(title = categoryLabel ?: session.sourceName, navigateUp = { navigator.pop() }, actions = {
                if (session.configurable) {
                    IconButton(onClick = { navigator.push(VideoSourceSettingsScreen(sourceId)) }) {
                        Icon(MaterialSymbols.Rounded.Settings, stringResource(R.string.video_source_settings))
                    }
                }
            })
        }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                LazyLibraryGrid(
                    modifier = Modifier.fillMaxSize(),
                    state = grid,
                    columns = 3,
                    contentPadding = PaddingValues(0.dp),
                ) {
                    item(key = "search-controls", span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextField(
                                session.query,
                                { session.query = it },
                                Modifier.fillMaxWidth().heightIn(min = 56.dp).focusRequester(focus),
                                shape = CircleShape,
                                placeholder = {
                                    Text(stringResource(R.string.video_source_search_hint, session.sourceName))
                                },
                                leadingIcon = { Icon(MaterialSymbols.Rounded.Search, null) },
                                singleLine = true,
                                colors = TextFieldDefaults.colors(
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                    disabledIndicatorColor = Color.Transparent,
                                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ),
                                trailingIcon = {
                                    if (session.query.isNotEmpty()) {
                                        IconButton(onClick = {
                                            session.query = ""
                                            focus.requestFocus()
                                            keyboard?.show()
                                        }) {
                                            Icon(
                                                MaterialSymbols.Rounded.Close,
                                                stringResource(R.string.video_source_clear_search),
                                            )
                                        }
                                    }
                                },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { search() }),
                            )
                            LaunchedEffect(Unit) {
                                if (startWithSearch && session.activeMode == null) focus.requestFocus()
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                VideoSourceMode.entries.forEach { mode ->
                                    val active = session.activeMode == mode
                                    OutlinedButton(
                                        onClick = {
                                            keyboard?.hide()
                                            session.start(mode)
                                        },
                                        enabled = mode != VideoSourceMode.LATEST || session.supportsLatest,
                                        modifier = Modifier.weight(1f),
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                                        border = BorderStroke(
                                            1.dp,
                                            if (active) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outline
                                            },
                                        ),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = if (active) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                Color.Transparent
                                            },
                                            contentColor = if (active) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                        ),
                                    ) {
                                        if (active) Icon(MaterialSymbols.Rounded.Check, null, Modifier.size(18.dp))
                                        Text(
                                            stringResource(
                                                when (mode) {
                                                    VideoSourceMode.SEARCH -> R.string.video_source_search
                                                    VideoSourceMode.POPULAR -> R.string.video_home_popular
                                                    VideoSourceMode.LATEST -> R.string.video_source_latest
                                                },
                                            ),
                                            maxLines = 1,
                                            style = MaterialTheme.typography.labelLarge,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    items(session.titles, key = { it.url }) { title ->
                        VideoGridItem(title) {
                            scope.launchUiAction(context) {
                                val saved = graph.videoStore.find(sourceId, title.url) ?: graph.videoStore.save(title)
                                navigator.push(VideoDetailsScreen(saved.id))
                            }
                        }
                    }
                    item(key = "more", span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            if (session.busy) CircularProgressIndicator()
                            if (session.error != null) {
                                TextButton(onClick = session::retry) { Text(stringResource(R.string.video_home_retry)) }
                            }
                            if (!session.busy && session.activeMode != null && session.titles.isEmpty()) {
                                Text(stringResource(R.string.video_empty_match))
                            }
                            if (session.limited) Text(stringResource(R.string.video_source_refine_search))
                        }
                    }
                }
                BackToTopButton(grid, Modifier.align(Alignment.BottomEnd).padding(16.dp))
            }
        }
    }
}
