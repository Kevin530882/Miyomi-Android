package mihon.feature.video

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import eu.kanade.presentation.components.DropdownMenu
import eu.kanade.presentation.components.TabbedDialog
import eu.kanade.presentation.components.TabbedDialogPaddings
import eu.kanade.tachiyomi.R
import kotlinx.serialization.Serializable
import tachiyomi.core.common.preference.TriState
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.RadioItem
import tachiyomi.presentation.core.components.SortItem
import tachiyomi.presentation.core.components.TriStateItem
import tachiyomi.presentation.core.i18n.stringResource

@Serializable
internal data class VideoEpisodeSettings(
    val unwatched: Int = 0,
    val downloaded: Int = 0,
    val bookmarked: Int = 0,
    val sort: Int = 0,
    val descending: Boolean = false,
    val displayNumber: Boolean = false,
) {
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun apply(
        ordered: List<VideoEpisode>,
        downloads: Map<Long, VideoDownloadState>,
    ): List<VideoEpisode> = ordered.filter {
        matchesVideoFilter(unwatched, !it.watched) && matchesVideoFilter(bookmarked, it.bookmark) &&
            matchesVideoFilter(
                downloaded,
                downloads[it.id]?.state == androidx.media3.exoplayer.offline.Download.STATE_COMPLETED,
            )
    }.let { filtered ->
        when (sort) {
            1 -> filtered.sortedBy { it.number }
            2 -> filtered.sortedBy { it.uploaded }
            3 -> filtered.sortedBy { it.fetched }
            else -> filtered
        }.let { if (descending) it.reversed() else it }
    }
}

@Composable
internal fun VideoEpisodeSettingsDialog(
    settings: VideoEpisodeSettings,
    change: (VideoEpisodeSettings) -> Unit,
    dismiss: () -> Unit,
) {
    TabbedDialog(
        dismiss,
        listOf(
            stringResource(MR.strings.action_filter),
            stringResource(MR.strings.action_sort),
            stringResource(MR.strings.action_display),
        ),
    ) { page ->
        Column(Modifier.padding(vertical = TabbedDialogPaddings.Vertical).verticalScroll(rememberScrollState())) {
            when (page) {
                0 -> {
                    TriStateItem(stringResource(MR.strings.label_downloaded), TriState.entries[settings.downloaded]) {
                        change(settings.copy(downloaded = it.ordinal))
                    }
                    TriStateItem(stringResource(R.string.video_unwatched), TriState.entries[settings.unwatched]) {
                        change(settings.copy(unwatched = it.ordinal))
                    }
                    TriStateItem(
                        stringResource(MR.strings.action_filter_bookmarked),
                        TriState.entries[settings.bookmarked],
                    ) {
                        change(settings.copy(bookmarked = it.ordinal))
                    }
                }
                1 -> listOf(
                    R.string.video_source_order,
                    R.string.video_episode_order,
                    R.string.video_upload_date,
                    R.string.video_episode_fetch,
                ).forEachIndexed {
                        index,
                        label,
                    ->
                    SortItem(stringResource(label), settings.descending.takeIf { settings.sort == index }) {
                        change(
                            settings.copy(
                                sort = index,
                                descending = if (settings.sort ==
                                    index
                                ) {
                                    !settings.descending
                                } else {
                                    false
                                },
                            ),
                        )
                    }
                }
                2 -> {
                    RadioItem(stringResource(R.string.video_display_name), !settings.displayNumber) {
                        change(settings.copy(displayNumber = false))
                    }
                    RadioItem(stringResource(R.string.video_episode_order), settings.displayNumber) {
                        change(settings.copy(displayNumber = true))
                    }
                }
            }
        }
    }
}

// Negative values select the two non-count modes; positive counts use the existing episode order.
internal fun videoEpisodesToDownload(episodes: List<VideoEpisode>, count: Int): List<VideoEpisode> = when (count) {
    -2 -> episodes.filter { it.bookmark }
    -1 -> episodes.filterNot { it.watched }
    else -> episodes.filterNot { it.watched }.take(count)
}

@Composable
internal fun VideoDownloadMenu(expanded: Boolean, dismiss: () -> Unit, download: (Int) -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = dismiss) {
        listOf(1, 5, 10, 25, -1, -2).forEach { count ->
            DropdownMenuItem(text = {
                Text(
                    when (count) {
                        1 -> stringResource(R.string.video_next_episode)
                        -1 -> stringResource(R.string.video_download_unwatched)
                        -2 -> stringResource(R.string.video_download_bookmarked)
                        else -> stringResource(R.string.video_next_episodes, count)
                    },
                )
            }, onClick = {
                download(count)
                dismiss()
            })
        }
    }
}
