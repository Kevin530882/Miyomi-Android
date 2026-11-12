package mihon.feature.video

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.domain.source.interactor.SetMigrateSorting
import eu.kanade.presentation.browse.MigrateSourceScreen
import eu.kanade.presentation.browse.components.BaseSourceItem
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.manga.components.BaseMangaListItem
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.browse.migration.sources.MigrateSourceViewModel
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowForward
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.model.Source
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.selectedBackground
import tachiyomi.presentation.core.util.shouldExpandFAB

@Composable
internal fun VideoMigrationContent(padding: PaddingValues) {
    val graph = LocalContext.current.appGraph
    val library by graph.videoStore.library.collectAsStateWithLifecycle(emptyList())
    val installed by graph.videoExtensions.installed.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.currentOrThrow
    var byCount by rememberSaveable { mutableStateOf(false) }
    var descending by rememberSaveable { mutableStateOf(false) }
    val sources = installed.flatMap { it.sources }.associateBy { it.id }
    val items = library.groupBy { it.sourceId }.map { (id, titles) ->
        val source = sources[id]
        Source(
            id,
            source?.lang.orEmpty(),
            source?.name ?: id.toString(),
            source?.supportsLatest ?: false,
            source == null,
        ) to
            titles.size.toLong()
    }.sortedWith(
        if (byCount) {
            compareBy {
                it.second
            }
        } else {
            compareBy { it.first.name.lowercase() }
        },
    ).let { if (descending) it.reversed() else it }
    MigrateSourceScreen(
        state = MigrateSourceViewModel.State(
            isLoading = false,
            items = items,
            sortingMode = if (byCount) SetMigrateSorting.Mode.TOTAL else SetMigrateSorting.Mode.ALPHABETICAL,
            sortingDirection = if (descending) {
                SetMigrateSorting.Direction.DESCENDING
            } else {
                SetMigrateSorting.Direction.ASCENDING
            },
        ),
        contentPadding = padding,
        onClickItem = { navigator.push(VideoMigrationTitlesScreen(it.id, it.name)) },
        onToggleSortingDirection = { descending = !descending },
        onToggleSortingMode = { byCount = !byCount },
        sourceIcon = { source ->
            if (source.isStub) {
                eu.kanade.presentation.browse.components.SourceIcon(source, Modifier.size(48.dp))
            } else {
                VideoMigrationSourceIcon(source.id)
            }
        },
    )
}

@Composable
private fun VideoMigrationSourceIcon(sourceId: Long) {
    val installed by LocalContext.current.appGraph.videoExtensions.installed.collectAsStateWithLifecycle()
    val icon = installed.firstOrNull { it.sources.any { source -> source.id == sourceId } }?.icon
    AsyncImage(
        icon,
        null,
        Modifier.size(48.dp),
        error = androidx.compose.ui.res.painterResource(R.mipmap.ic_default_source),
    )
}

private data class VideoMigrationTitlesScreen(val sourceId: Long, val name: String) : Screen() {
    @Composable override fun Content() {
        val context = LocalContext.current
        val library by context.appGraph.videoStore.library.collectAsStateWithLifecycle(emptyList())
        val navigator = LocalNavigator.currentOrThrow
        var selection by rememberSaveable { mutableStateOf(emptyList<Long>()) }
        val scroll = rememberLazyListState()
        BackHandler(selection.isNotEmpty()) { selection = emptyList() }
        Scaffold(
            topBar = {
                AppBar(title = name, navigateUp = {
                    if (selection.isNotEmpty()) selection = emptyList() else navigator.pop()
                }, scrollBehavior = it)
            },
            floatingActionButton = {
                if (selection.isNotEmpty()) {
                    SmallExtendedFloatingActionButton(
                        text = { Text(stringResource(MR.strings.migrationConfigScreen_continueButtonText)) },
                        icon = { Icon(MaterialSymbols.AutoMirroredRounded.ArrowForward, null) },
                        expanded = scroll.shouldExpandFAB(),
                        onClick = {
                            navigator.push(VideoMigrationSourcesScreen(selection))
                            selection = emptyList()
                        },
                    )
                }
            },
        ) { padding ->
            FastScrollLazyColumn(state = scroll, contentPadding = padding) {
                items(
                    library.filter {
                        it.sourceId == sourceId
                    }.sortedBy { it.title.lowercase() },
                    key = { it.id },
                ) { title ->
                    BaseMangaListItem(
                        manga = Manga.create().copy(id = title.id, title = title.title),
                        modifier = Modifier.selectedBackground(title.id in selection),
                        onClickItem = {
                            selection =
                                if (title.id in selection) selection - title.id else selection + title.id
                        },
                        cover = {
                            VideoArtwork(
                                title,
                                modifier = Modifier.padding(vertical = 8.dp).fillMaxHeight().clickable {
                                    navigator.push(VideoDetailsScreen(title.id))
                                }.size(40.dp),
                            )
                        },
                    )
                }
            }
        }
    }
}

internal data class VideoMigrationSourcesScreen(val titles: List<Long>) : Screen() {
    @Composable override fun Content() {
        val context = LocalContext.current
        val graph = context.appGraph
        val installed by graph.videoExtensions.installed.collectAsStateWithLifecycle()
        val hidden by graph.videoExtensions.hiddenSources.collectAsStateWithLifecycle()
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        val sources = installed.filter { it.error == null }.flatMap { it.sources }.distinctBy { it.id }
        var selected by rememberSaveable { mutableStateOf(sources.filterNot { it.id in hidden }.map { it.id }) }
        val scroll = rememberLazyListState()
        Scaffold(topBar = {
            AppBar(title = null, navigateUp = navigator::pop, actions = {
                AppBarActions(
                    listOf(
                        AppBar.OverflowAction(stringResource(MR.strings.action_select_all), {
                            selected = sources.map { it.id }
                        }),
                        AppBar.OverflowAction(stringResource(MR.strings.migrationConfigScreen_selectNoneLabel), {
                            selected =
                                emptyList()
                        }),
                    ),
                )
            })
        }, floatingActionButton = {
            if (selected.isNotEmpty()) {
                SmallExtendedFloatingActionButton(
                    text = { Text(stringResource(MR.strings.migrationConfigScreen_continueButtonText)) },
                    icon = {
                        Icon(MaterialSymbols.AutoMirroredRounded.ArrowForward, null)
                    },
                    expanded = scroll.shouldExpandFAB(),
                    onClick = {
                        scope.launchUiAction(context) {
                            graph.videoStore.title(titles.first())?.let {
                                navigator.replace(VideoGlobalSearchScreen(it.title, it.id, titles.drop(1), selected))
                            }
                        }
                    },
                )
            }
        }) { padding ->
            FastScrollLazyColumn(state = scroll, contentPadding = padding) {
                items(sources.sortedBy { it.id !in selected }, key = { it.id }) { source ->
                    ElevatedCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        BaseSourceItem(
                            Source(source.id, source.lang, source.name, source.supportsLatest, false),
                            modifier = Modifier.selectedBackground(source.id in selected),
                            onClickItem = {
                                selected =
                                    if (source.id in selected) selected - source.id else selected + source.id
                            },
                            icon = { VideoMigrationSourceIcon(source.id) },
                        )
                    }
                }
            }
        }
    }
}
