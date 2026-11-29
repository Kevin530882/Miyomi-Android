package eu.kanade.presentation.browse

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import eu.kanade.presentation.browse.components.GlobalSearchCardRow
import eu.kanade.presentation.browse.components.GlobalSearchErrorResultItem
import eu.kanade.presentation.browse.components.GlobalSearchLoadingResultItem
import eu.kanade.presentation.browse.components.GlobalSearchResultItem
import eu.kanade.presentation.browse.components.GlobalSearchToolbar
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchItemResult
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchViewModel
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SourceFilter
import eu.kanade.tachiyomi.util.system.LocaleHelper
import tachiyomi.domain.manga.model.Manga
import tachiyomi.presentation.core.components.material.Scaffold

@Composable
fun GlobalSearchScreen(
    state: SearchViewModel.State,
    navigateUp: () -> Unit,
    onChangeSearchQuery: (String?) -> Unit,
    onSearch: (String) -> Unit,
    onChangeSearchFilter: (SourceFilter) -> Unit,
    onToggleResults: () -> Unit,
    getManga: @Composable (Manga) -> State<Manga>,
    onClickSource: (Source) -> Unit,
    onClickItem: (Manga) -> Unit,
    onLongClickItem: (Manga) -> Unit,
) {
    Scaffold(
        topBar = { scrollBehavior ->
            GlobalSearchToolbar(
                searchQuery = state.searchQuery,
                progress = state.progress,
                total = state.total,
                navigateUp = navigateUp,
                onChangeSearchQuery = onChangeSearchQuery,
                onSearch = onSearch,
                hideSourceFilter = false,
                sourceFilter = state.sourceFilter,
                onChangeSearchFilter = onChangeSearchFilter,
                onlyShowHasResults = state.onlyShowHasResults,
                onToggleResults = onToggleResults,
                scrollBehavior = scrollBehavior,
            )
        },
    ) { paddingValues ->
        GlobalSearchContent(
            items = state.filteredItems,
            contentPadding = paddingValues,
            getManga = getManga,
            onClickSource = onClickSource,
            onClickItem = onClickItem,
            onLongClickItem = onLongClickItem,
        )
    }
}

@Composable
internal fun GlobalSearchContent(
    items: Map<Source, SearchItemResult>,
    contentPadding: PaddingValues,
    getManga: @Composable (Manga) -> State<Manga>,
    onClickSource: (Source) -> Unit,
    onClickItem: (Manga) -> Unit,
    onLongClickItem: (Manga) -> Unit,
    fromSourceId: Long? = null,
) {
    SharedGlobalSearchResults(
        items = items.toList(),
        contentPadding = contentPadding,
        sourceKey = { it.first.id },
        sourceTitle = { (source, _) ->
            fromSourceId?.let { "? ${source.name}".takeIf { source.id == fromSourceId } }
                ?: source.name
        },
        sourceSubtitle = { LocaleHelper.getLocalizedDisplayName(it.first.lang) },
        onClickSource = { onClickSource(it.first) },
    ) { (_, result) ->
        when (result) {
            SearchItemResult.Loading -> GlobalSearchLoadingResultItem()
            is SearchItemResult.Success -> GlobalSearchCardRow(
                titles = result.result,
                getManga = getManga,
                onClick = onClickItem,
                onLongClick = onLongClickItem,
            )
            is SearchItemResult.Error -> GlobalSearchErrorResultItem(message = result.throwable.message)
        }
    }
}

/** Comics and Videos share source-section sizing, spacing, keys and navigation affordances. */
@Composable
fun <T> SharedGlobalSearchResults(
    items: List<T>,
    contentPadding: PaddingValues,
    sourceKey: (T) -> Long,
    sourceTitle: (T) -> String,
    sourceSubtitle: (T) -> String,
    onClickSource: (T) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    content: @Composable (T) -> Unit,
) {
    LazyColumn(contentPadding = contentPadding, state = listState) {
        items.forEach { source ->
            item(key = sourceKey(source)) {
                GlobalSearchResultItem(
                    title = sourceTitle(source),
                    subtitle = sourceSubtitle(source),
                    onClick = { onClickSource(source) },
                    modifier = Modifier.animateItem(),
                ) { content(source) }
            }
        }
    }
}
