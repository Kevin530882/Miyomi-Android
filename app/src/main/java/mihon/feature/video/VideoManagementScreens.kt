package mihon.feature.video

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarTitle
import eu.kanade.presentation.components.SearchToolbar
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import tachiyomi.presentation.core.components.material.Scaffold
import kotlin.coroutines.cancellation.CancellationException

@Composable
internal fun VideoErrorToast(message: String?) {
    val context = LocalContext.current
    LaunchedEffect(message) { if (!message.isNullOrBlank()) context.toast(message.lineSequence().first().take(180)) }
}

data object VideoBrowseFilterScreen : Screen() {
    @Composable override fun Content() {
        val context = LocalContext.current
        val manager = context.appGraph.videoExtensions
        val installed by manager.installed.collectAsStateWithLifecycle()
        val available by manager.available.collectAsStateWithLifecycle()
        val hidden by manager.hiddenSources.collectAsStateWithLifecycle()
        val navigator = LocalNavigator.currentOrThrow
        val sources = (
            installed.flatMap { it.sources }.map { Triple(it.id, it.name, it.lang) } +
                available.flatMap { it.sources }.map { Triple(it.id, it.name, it.lang) }
            ).distinctBy { it.first }
        Scaffold(topBar = { AppBar(title = "Video source filters", navigateUp = navigator::pop) }) { padding ->
            LazyColumn(contentPadding = padding) {
                sources.groupBy { it.third }.toSortedMap().forEach { (language, group) ->
                    item(key = "language:$language") {
                        ListItem(headlineContent = { Text(language.uppercase()) }, trailingContent = {
                            val enabled = group.any { it.first !in hidden }
                            Checkbox(enabled, { checked ->
                                group.filter { (it.first !in hidden) != checked }.forEach {
                                    manager.toggleSource(it.first)
                                }
                            })
                        })
                    }
                    items(group, key = { it.first }) { source ->
                        ListItem(headlineContent = { Text(source.second) }, trailingContent = {
                            Checkbox(source.first !in hidden, { manager.toggleSource(source.first) })
                        }, modifier = Modifier.clickable { manager.toggleSource(source.first) })
                    }
                }
            }
        }
    }
}

data class VideoExtensionDetailsScreen(val pkg: String) : Screen() {
    @Composable override fun Content() {
        val context = LocalContext.current
        val manager = context.appGraph.videoExtensions
        val installed by manager.installed.collectAsStateWithLifecycle()
        val extension = installed.firstOrNull { it.pkg == pkg }
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        val uninstaller = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
        ) {
            scope.launchUiAction(context) {
                manager.loadInstalled()
                if (manager.installed.value.none { it.pkg == pkg }) navigator.pop()
            }
        }
        var uninstall by remember { mutableStateOf(false) }
        VideoErrorToast(extension?.error)
        Scaffold(topBar = {
            AppBar(title = extension?.name ?: "Extension settings", navigateUp = navigator::pop)
        }) { padding ->
            LazyColumn(contentPadding = padding) {
                extension?.let { ext ->
                    item { Text("Version ${ext.versionCode} · ${ext.pkg}", Modifier.padding(16.dp)) }
                    items(ext.sources.filterIsInstance<ConfigurableAnimeSource>(), key = { it.id }) { source ->
                        ListItem(
                            headlineContent = { Text(source.name) },
                            supportingContent = { Text("Source settings") },
                            modifier = Modifier.clickable { navigator.push(VideoSourceSettingsScreen(source.id)) },
                        )
                    }
                    item { TextButton(onClick = { uninstall = true }) { Text("Uninstall") } }
                }
            }
        }
        if (uninstall) {
            AlertDialog(
                onDismissRequest = { uninstall = false },
                title = { Text("Uninstall extension?") },
                text = { Text("Saved videos and watch progress will remain in your library.") },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launchUiAction(context) {
                            try {
                                if (extension?.private == true) {
                                    manager.uninstall(pkg)
                                    navigator.pop()
                                } else {
                                    uninstaller.launch(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_DELETE,
                                            android.net.Uri.parse("package:$pkg"),
                                        ),
                                    )
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                context.toast(e.message)
                            }
                            uninstall = false
                        }
                    }) { Text("Uninstall") }
                },
                dismissButton = { TextButton(onClick = { uninstall = false }) { Text("Cancel") } },
            )
        }
    }
}

@Composable
internal fun VideoMigrationContent(padding: PaddingValues) {
    val graph = LocalContext.current.appGraph
    val library by graph.videoStore.library.collectAsStateWithLifecycle(emptyList())
    val navigator = LocalNavigator.currentOrThrow
    val installed by graph.videoExtensions.installed.collectAsStateWithLifecycle()
    val names = installed.flatMap { it.sources }.associate { it.id to it.name }
    LazyColumn(contentPadding = padding) {
        item { Text("Choose a saved video to migrate to another source.", Modifier.padding(16.dp)) }
        library.groupBy { it.sourceId }.forEach { (source, titles) ->
            item(key = "source:$source") {
                Text(names[source] ?: "Unavailable source", Modifier.padding(16.dp))
            }
            items(titles, key = { it.id }) { title ->
                VideoTitleRow(title) { navigator.push(VideoGlobalSearchScreen(title.title, title.id)) }
            }
        }
    }
}

data class VideoGlobalSearchScreen(
    val initialQuery: String = "",
    val migrateTitleId: Long? = null,
) : Screen() {
    @Composable override fun Content() {
        val context = LocalContext.current
        val graph = context.appGraph
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        var query by rememberSaveable { mutableStateOf<String?>(initialQuery) }
        var results by remember { mutableStateOf(emptyMap<Long, List<VideoTitle>>()) }
        var sourceNames by remember { mutableStateOf(emptyMap<Long, String>()) }
        var loading by remember { mutableStateOf(false) }
        var candidate by remember { mutableStateOf<VideoTitle?>(null) }
        var seasonChoices by remember { mutableStateOf(emptyList<VideoTitle>()) }
        var migrating by remember { mutableStateOf(false) }
        var copy by rememberSaveable { mutableStateOf(false) }
        var progress by rememberSaveable { mutableStateOf(true) }
        var categories by rememberSaveable { mutableStateOf(true) }
        var tracking by rememberSaveable { mutableStateOf(true) }
        LaunchedEffect(query) {
            results = emptyMap()
            sourceNames = emptyMap()
            loading = false
            if (query.isNullOrBlank()) return@LaunchedEffect
            delay(400)
            loading = true
            try {
                graph.videoExtensions.loadInstalled()
                val original = migrateTitleId?.let { graph.videoStore.title(it) }
                val sources = graph.videoExtensions.installed.value.filter { it.error == null }.flatMap { it.sources }
                    .distinctBy { it.id }.filter {
                        it.id != original?.sourceId && it.id !in graph.videoExtensions.hiddenSources.value
                    }
                sourceNames = sources.associate { it.id to it.name }
                val semaphore = Semaphore(4)
                sources.forEach { source ->
                    launch {
                        semaphore.withPermit {
                            try {
                                val titles = kotlinx.coroutines.withTimeoutOrNull(30_000) {
                                    searchVideoSource(source, query.orEmpty().trim())
                                } ?: error("Search timed out. Try the source directly.")
                                results = results + (source.id to titles)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                if (e is VirtualMachineError || e is ThreadDeath) throw e
                                context.toast("${source.name}: ${e.message.orEmpty().take(100)}")
                                results = results + (source.id to emptyList())
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                context.toast(e.message)
            } finally {
                loading = false
            }
        }
        Scaffold(topBar = {
            SearchToolbar(
                searchQuery = query,
                onChangeSearchQuery = { query = it },
                titleContent = {
                    AppBarTitle(if (migrateTitleId == null) "Global video search" else "Migrate video")
                },
                navigateUp = navigator::pop,
            )
        }) { padding ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                if (loading || (results.size < sourceNames.size && !query.isNullOrBlank())) {
                    item { CircularProgressIndicator(Modifier.padding(16.dp)) }
                }
                sourceNames.forEach { (source, name) ->
                    item(key = "source:$source") {
                        Text("$name: ${results[source]?.size ?: "Searching"}", Modifier.padding(16.dp))
                    }
                    items(results[source].orEmpty(), key = { "$source:${it.url}" }) { title ->
                        VideoTitleRow(title) {
                            if (migrateTitleId != null) {
                                candidate = title
                            } else {
                                scope.launchUiAction(context) {
                                    try {
                                        val saved = graph.videoStore.find(title.sourceId, title.url)
                                            ?: graph.videoStore.save(title)
                                        navigator.push(VideoDetailsScreen(saved.id))
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        context.toast(e.message)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        candidate?.let { target ->
            AlertDialog(
                onDismissRequest = { if (!migrating) candidate = null },
                title = { Text("Migrate to ${target.title}?") },
                text = {
                    Column {
                        Text(
                            "Episode progress is matched by episode number or name. " +
                                "The original history and files are preserved.",
                        )
                        Row {
                            Checkbox(progress, { progress = it })
                            Text("Watch progress")
                        }
                        Row {
                            Checkbox(categories, { categories = it })
                            Text("Categories")
                        }
                        Row {
                            Checkbox(tracking, { tracking = it })
                            Text("Tracking")
                        }
                        Row {
                            Checkbox(copy, { copy = it })
                            Text("Keep original in library (copy)")
                        }
                        if (migrating) CircularProgressIndicator()
                    }
                },
                confirmButton = {
                    TextButton(enabled = !migrating, onClick = {
                        migrating = true
                        scope.launchUiAction(context) {
                            try {
                                val saved = graph.videoStore.find(target.sourceId, target.url)
                                    ?: graph.videoStore.save(target)
                                val seasons = graph.videoLibrary.refresh(saved)
                                if (seasons.isNotEmpty() && graph.videoStore.episodes(migrateTitleId!!).isNotEmpty()) {
                                    candidate = null
                                    seasonChoices = orderedVideoSeasons(seasons)
                                    return@launchUiAction
                                }
                                graph.videoStore.migrate(
                                    migrateTitleId!!,
                                    saved.id,
                                    copy,
                                    progress,
                                    categories,
                                    tracking,
                                )
                                candidate = null
                                navigator.replace(VideoDetailsScreen(saved.id))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                context.toast(e.message)
                            } finally {
                                migrating = false
                            }
                        }
                    }) { Text("Migrate") }
                },
                dismissButton = {
                    TextButton(enabled = !migrating, onClick = { candidate = null }) { Text("Cancel") }
                },
            )
        }
        if (seasonChoices.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = { seasonChoices = emptyList() },
                title = { Text("Choose the matching target season") },
                text = {
                    LazyColumn {
                        items(seasonChoices, key = { it.id }) { season ->
                            VideoTitleRow(season) {
                                candidate = season
                                seasonChoices = emptyList()
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { seasonChoices = emptyList() }) { Text("Cancel") }
                },
            )
        }
    }
}

private suspend fun searchVideoSource(
    source: eu.kanade.tachiyomi.animesource.AnimeSource,
    query: String,
) = withContext(Dispatchers.IO) {
    source.getSearchAnime(1, query, source.getFilterList()).animes.map { VideoTitle.from(source.id, it) }
}
