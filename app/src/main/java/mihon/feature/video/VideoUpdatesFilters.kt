package mihon.feature.video

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.offline.Download
import eu.kanade.presentation.components.TabbedDialog
import eu.kanade.presentation.components.TabbedDialogPaddings
import eu.kanade.tachiyomi.R
import kotlinx.serialization.Serializable
import mihon.app.di.appGraph
import tachiyomi.core.common.preference.TriState
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.CheckboxItem
import tachiyomi.presentation.core.components.TriStateItem
import tachiyomi.presentation.core.i18n.stringResource

@Serializable
internal data class VideoUpdatesFilters(
    val downloaded: Int = 0,
    val unwatched: Int = 0,
    val started: Int = 0,
    val bookmarked: Int = 0,
    val categories: Set<String> = emptySet(),
    val sources: Set<Long> = emptySet(),
) {
    val active get() = downloaded != 0 || unwatched != 0 || started != 0 || bookmarked != 0 ||
        categories.isNotEmpty() || sources.isNotEmpty()

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun matches(update: VideoUpdate, downloads: Map<Long, VideoDownloadState>): Boolean =
        matchesVideoFilter(downloaded, downloads[update.episode.id]?.state == Download.STATE_COMPLETED) &&
            matchesVideoFilter(unwatched, !update.episode.watched) &&
            matchesVideoFilter(started, update.episode.position > 0 || update.episode.watched) &&
            matchesVideoFilter(bookmarked, update.episode.bookmark) &&
            (categories.isEmpty() || update.title.libraryCategories().any { it in categories }) &&
            (sources.isEmpty() || update.title.sourceId in sources)
}

@Composable
internal fun VideoUpdatesFilterDialog(
    filters: VideoUpdatesFilters,
    change: (VideoUpdatesFilters) -> Unit,
    dismiss: () -> Unit,
) {
    val graph = LocalContext.current.appGraph
    val categories by graph.videoStore.categories.collectAsStateWithLifecycle(emptyList())
    val installed by graph.videoExtensions.installed.collectAsStateWithLifecycle()
    TabbedDialog(
        dismiss,
        listOf(
            stringResource(MR.strings.action_filter),
            stringResource(MR.strings.categories),
            stringResource(MR.strings.label_sources),
        ),
    ) { page ->
        Column(Modifier.padding(vertical = TabbedDialogPaddings.Vertical).verticalScroll(rememberScrollState())) {
            when (page) {
                0 -> {
                    TriStateItem(stringResource(MR.strings.label_downloaded), TriState.entries[filters.downloaded]) {
                        change(filters.copy(downloaded = it.ordinal))
                    }
                    TriStateItem(stringResource(R.string.video_unwatched), TriState.entries[filters.unwatched]) {
                        change(filters.copy(unwatched = it.ordinal))
                    }
                    TriStateItem(stringResource(MR.strings.label_started), TriState.entries[filters.started]) {
                        change(filters.copy(started = it.ordinal))
                    }
                    TriStateItem(
                        stringResource(MR.strings.action_filter_bookmarked),
                        TriState.entries[filters.bookmarked],
                    ) {
                        change(filters.copy(bookmarked = it.ordinal))
                    }
                }
                1 -> categories.forEach { category ->
                    CheckboxItem(category, category in filters.categories) {
                        change(
                            filters.copy(
                                categories = if (category in
                                    filters.categories
                                ) {
                                    filters.categories - category
                                } else {
                                    filters.categories + category
                                },
                            ),
                        )
                    }
                }
                2 -> installed.flatMap { it.sources }.distinctBy { it.id }.forEach { source ->
                    CheckboxItem(source.name, source.id in filters.sources) {
                        change(
                            filters.copy(
                                sources = if (source.id in
                                    filters.sources
                                ) {
                                    filters.sources - source.id
                                } else {
                                    filters.sources + source.id
                                },
                            ),
                        )
                    }
                }
            }
        }
    }
}
