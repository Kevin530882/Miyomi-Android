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
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.service.getChapterSort
import tachiyomi.domain.manga.model.Manga
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.RadioItem
import tachiyomi.presentation.core.components.SortItem
import tachiyomi.presentation.core.components.TriStateItem
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.time.Instant

internal const val VIDEO_LEGACY_SORT_FETCHED = 0x00000400L
private const val VIDEO_SORT_MASK = Manga.CHAPTER_SORTING_MASK or VIDEO_LEGACY_SORT_FETCHED

/** Use the same per-title bit flags and comparator as Comics. Display order never defines watching order. */
@Serializable
internal data class VideoEpisodeSettings(val flags: Long = 0L) {
    val sort get() = flags and VIDEO_SORT_MASK
    val descending get() = flags and Manga.CHAPTER_SORT_DIR_MASK == Manga.CHAPTER_SORT_DESC
    val displayNumber get() = flags and Manga.CHAPTER_DISPLAY_MASK == Manga.CHAPTER_DISPLAY_NUMBER
    val unwatched get() = filter(Manga.CHAPTER_UNREAD_MASK, Manga.CHAPTER_SHOW_UNREAD, Manga.CHAPTER_SHOW_READ)
    val downloaded get() = filter(
        Manga.CHAPTER_DOWNLOADED_MASK,
        Manga.CHAPTER_SHOW_DOWNLOADED,
        Manga.CHAPTER_SHOW_NOT_DOWNLOADED,
    )
    val bookmarked get() = filter(
        Manga.CHAPTER_BOOKMARKED_MASK,
        Manga.CHAPTER_SHOW_BOOKMARKED,
        Manga.CHAPTER_SHOW_NOT_BOOKMARKED,
    )

    private fun filter(mask: Long, enabled: Long, excluded: Long): Int = when (flags and mask) {
        enabled -> 1
        excluded -> 2
        else -> 0
    }

    fun withFlag(value: Long, mask: Long) = copy(flags = flags and mask.inv() or (value and mask))

    fun withSort(mode: Long): VideoEpisodeSettings {
        val direction = if (sort == mode && descending) {
            Manga.CHAPTER_SORT_ASC
        } else if (sort == mode) {
            Manga.CHAPTER_SORT_DESC
        } else {
            // Same as SetMangaChapterFlags: changing the mode starts ascending; tapping again reverses it.
            Manga.CHAPTER_SORT_ASC
        }
        return withFlag(mode, VIDEO_SORT_MASK).withFlag(direction, Manga.CHAPTER_SORT_DIR_MASK)
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun apply(
        episodes: List<VideoEpisode>,
        downloads: Map<Long, VideoDownloadState>,
    ): List<VideoEpisode> {
        val ordered = orderedVideoEpisodes(episodes)
        val filtered = ordered.filter {
            matchesVideoFilter(unwatched, !it.watched) && matchesVideoFilter(bookmarked, it.bookmark) &&
                matchesVideoFilter(
                    downloaded,
                    downloads[it.id]?.state == androidx.media3.exoplayer.offline.Download.STATE_COMPLETED,
                )
        }
        if (sort == VIDEO_LEGACY_SORT_FETCHED) {
            return filtered.sortedBy { it.fetched }.let { if (descending) it.reversed() else it }
        }
        val manga = Manga.create().copy(chapterFlags = flags)
        val comparator = getChapterSort(manga)
        val positions = ordered.mapIndexed { index, episode ->
            (episode.titleId to episode.url) to (ordered.lastIndex - index).toLong()
        }.toMap()
        val chapters = filtered.associate { episode ->
            (episode.titleId to episode.url) to Chapter.create().copy(
                id = episode.id,
                name = episode.name,
                chapterNumber = episode.number.toDouble(),
                sourceOrder =
                episode.sourceOrder.takeIf { it >= 0 } ?: positions.getValue(episode.titleId to episode.url),
                dateUpload = episode.uploaded.takeIf { it > 0 }?.let(Instant::fromEpochMilliseconds),
            )
        }
        return filtered.sortedWith { left, right ->
            val season = left.seasonOrder.compareTo(right.seasonOrder) * if (descending) -1 else 1
            if (season !=
                0
            ) {
                season
            } else {
                comparator(
                    chapters.getValue(left.titleId to left.url),
                    chapters.getValue(right.titleId to right.url),
                )
            }
        }
    }
}

/** Old JSON omitted default values and did not distinguish automatic saves from explicit sorts. */
@Serializable
internal data class LegacyVideoEpisodeSettings(
    val unwatched: Int = 0,
    val downloaded: Int = 0,
    val bookmarked: Int = 0,
    val sort: Int = 0,
    val descending: Boolean = false,
    val displayNumber: Boolean = false,
) {
    fun migrate(): VideoEpisodeSettings {
        var flags = when (sort) {
            1 -> Manga.CHAPTER_SORTING_NUMBER
            2 -> Manga.CHAPTER_SORTING_UPLOAD_DATE
            3 -> VIDEO_LEGACY_SORT_FETCHED
            else -> Manga.CHAPTER_SORTING_SOURCE
        }
        // The user requested resetting old source/ascending choices to the latest-first default.
        if (!descending && sort != 0) flags = flags or Manga.CHAPTER_SORT_ASC
        if (displayNumber) flags = flags or Manga.CHAPTER_DISPLAY_NUMBER
        fun filter(value: Int, enabled: Long, excluded: Long) = when (value) {
            1 -> enabled
            2 -> excluded
            else -> 0L
        }
        flags = flags or filter(unwatched, Manga.CHAPTER_SHOW_UNREAD, Manga.CHAPTER_SHOW_READ)
        flags = flags or filter(downloaded, Manga.CHAPTER_SHOW_DOWNLOADED, Manga.CHAPTER_SHOW_NOT_DOWNLOADED)
        flags = flags or filter(bookmarked, Manga.CHAPTER_SHOW_BOOKMARKED, Manga.CHAPTER_SHOW_NOT_BOOKMARKED)
        return VideoEpisodeSettings(flags)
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
                        change(
                            settings.withFlag(
                                when (it) {
                                    TriState.ENABLED_IS -> Manga.CHAPTER_SHOW_DOWNLOADED
                                    TriState.ENABLED_NOT -> Manga.CHAPTER_SHOW_NOT_DOWNLOADED
                                    else -> Manga.SHOW_ALL
                                },
                                Manga.CHAPTER_DOWNLOADED_MASK,
                            ),
                        )
                    }
                    TriStateItem(stringResource(R.string.video_unwatched), TriState.entries[settings.unwatched]) {
                        change(
                            settings.withFlag(
                                when (it) {
                                    TriState.ENABLED_IS -> Manga.CHAPTER_SHOW_UNREAD
                                    TriState.ENABLED_NOT -> Manga.CHAPTER_SHOW_READ
                                    else -> Manga.SHOW_ALL
                                },
                                Manga.CHAPTER_UNREAD_MASK,
                            ),
                        )
                    }
                    TriStateItem(
                        stringResource(MR.strings.action_filter_bookmarked),
                        TriState.entries[settings.bookmarked],
                    ) {
                        change(
                            settings.withFlag(
                                when (it) {
                                    TriState.ENABLED_IS -> Manga.CHAPTER_SHOW_BOOKMARKED
                                    TriState.ENABLED_NOT -> Manga.CHAPTER_SHOW_NOT_BOOKMARKED
                                    else -> Manga.SHOW_ALL
                                },
                                Manga.CHAPTER_BOOKMARKED_MASK,
                            ),
                        )
                    }
                }
                1 -> buildList {
                    add(stringResource(R.string.video_order_source) to Manga.CHAPTER_SORTING_SOURCE)
                    add(stringResource(R.string.video_order_number) to Manga.CHAPTER_SORTING_NUMBER)
                    add(stringResource(R.string.video_order_date) to Manga.CHAPTER_SORTING_UPLOAD_DATE)
                    add(stringResource(MR.strings.action_sort_alpha) to Manga.CHAPTER_SORTING_ALPHABET)
                    // Preserve an existing fetch-date choice without making it the new alphabetic mode.
                    if (settings.sort == VIDEO_LEGACY_SORT_FETCHED) {
                        add(stringResource(R.string.video_episode_fetch) to VIDEO_LEGACY_SORT_FETCHED)
                    }
                }.forEach { (label, mode) ->
                    SortItem(label, settings.descending.takeIf { settings.sort == mode }) {
                        change(settings.withSort(mode))
                    }
                }
                2 -> {
                    RadioItem(stringResource(R.string.video_display_name), !settings.displayNumber) {
                        change(settings.withFlag(Manga.CHAPTER_DISPLAY_NAME, Manga.CHAPTER_DISPLAY_MASK))
                    }
                    RadioItem(stringResource(R.string.video_episode_order), settings.displayNumber) {
                        change(settings.withFlag(Manga.CHAPTER_DISPLAY_NUMBER, Manga.CHAPTER_DISPLAY_MASK))
                    }
                }
            }
        }
    }
}

// Negative values select the two non-count modes. Always download in watching order.
internal fun videoEpisodesToDownload(episodes: List<VideoEpisode>, count: Int): List<VideoEpisode> =
    orderedVideoEpisodes(episodes).let { ordered ->
        when (count) {
            -2 -> ordered.filter { it.bookmark }
            -1 -> ordered.filterNot { it.watched }
            else -> ordered.filterNot { it.watched }.take(count)
        }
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
