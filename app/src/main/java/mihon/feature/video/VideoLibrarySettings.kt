package mihon.feature.video

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.TabbedDialog
import eu.kanade.presentation.components.TabbedDialogPaddings
import kotlinx.serialization.Serializable
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Refresh
import tachiyomi.core.common.preference.TriState
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.BaseSortItem
import tachiyomi.presentation.core.components.CheckboxItem
import tachiyomi.presentation.core.components.HeadingItem
import tachiyomi.presentation.core.components.SettingsChipRow
import tachiyomi.presentation.core.components.SliderItem
import tachiyomi.presentation.core.components.SortItem
import tachiyomi.presentation.core.components.TriStateItem
import tachiyomi.presentation.core.i18n.stringResource

@Serializable
internal data class VideoLibrarySettings(
    val downloaded: Int = 0,
    val unwatched: Int = 0,
    val started: Int = 0,
    val completed: Int = 0,
    val tracked: Int = 0,
    val sort: Int = 0,
    val descending: Boolean = false,
    val display: Int = 0,
    val columns: Int = 0,
    val landscapeColumns: Int = 0,
    val downloadBadge: Boolean = false,
    val unwatchedBadge: Boolean = true,
    val languageBadge: Boolean = false,
    val showTabs: Boolean = true,
    val showCount: Boolean = false,
    val showContinue: Boolean = false,
    val source: Long? = null,
    val randomSeed: Int = 0,
)

@Composable
internal fun VideoLibrarySettingsDialog(
    settings: VideoLibrarySettings,
    change: (VideoLibrarySettings) -> Unit,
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
                    TriStateItem(
                        androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.video_unwatched),
                        TriState.entries[settings.unwatched],
                    ) {
                        change(settings.copy(unwatched = it.ordinal))
                    }
                    TriStateItem(stringResource(MR.strings.label_started), TriState.entries[settings.started]) {
                        change(settings.copy(started = it.ordinal))
                    }
                    TriStateItem(stringResource(MR.strings.completed), TriState.entries[settings.completed]) {
                        change(settings.copy(completed = it.ordinal))
                    }
                    TriStateItem(stringResource(MR.strings.action_filter_tracked), TriState.entries[settings.tracked]) {
                        change(settings.copy(tracked = it.ordinal))
                    }
                }
                1 -> listOf(
                    androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.video_sort_alpha),
                    androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.video_sort_total),
                    androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.video_sort_watched),
                    androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.video_sort_updated),
                    androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.video_sort_unwatched),
                    androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.video_sort_latest),
                    androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.video_episode_fetch),
                    androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.video_sort_added),
                    androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.video_sort_random),
                ).forEachIndexed {
                        index,
                        label,
                    ->
                    if (index == 8) {
                        BaseSortItem(
                            label = label,
                            icon = MaterialSymbols.Rounded.Refresh.takeIf { settings.sort == index },
                            onClick = {
                                change(
                                    settings.copy(
                                        sort = index,
                                        descending = false,
                                        randomSeed = kotlin.random.Random.nextInt(),
                                    ),
                                )
                            },
                        )
                        return@forEachIndexed
                    }
                    SortItem(label, settings.descending.takeIf { settings.sort == index }) {
                        change(
                            settings.copy(
                                sort = index,
                                descending = if (settings.sort ==
                                    index
                                ) {
                                    !settings.descending
                                } else {
                                    settings.descending
                                },
                            ),
                        )
                    }
                }
                2 -> {
                    SettingsChipRow(MR.strings.action_display_mode) {
                        listOf(
                            MR.strings.action_display_grid,
                            MR.strings.action_display_comfortable_grid,
                            MR.strings.action_display_cover_only_grid,
                            MR.strings.action_display_list,
                        ).forEachIndexed {
                                index,
                                label,
                            ->
                            FilterChip(settings.display == index, {
                                change(settings.copy(display = index))
                            }, { Text(stringResource(label)) })
                        }
                    }
                    if (settings.display !=
                        3
                    ) {
                        val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                        val columns = if (landscape) settings.landscapeColumns else settings.columns
                        SliderItem(
                            columns,
                            0..10,
                            stringResource(MR.strings.pref_library_columns),
                            {
                                change(
                                    if (landscape) {
                                        settings.copy(
                                            landscapeColumns = it,
                                        )
                                    } else {
                                        settings.copy(columns = it)
                                    },
                                )
                            },
                            valueString = if (columns ==
                                0
                            ) {
                                stringResource(MR.strings.label_auto)
                            } else {
                                columns.toString()
                            },
                            pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                    }
                    HeadingItem(MR.strings.overlay_header)
                    CheckboxItem(stringResource(MR.strings.action_display_download_badge), settings.downloadBadge) {
                        change(settings.copy(downloadBadge = !settings.downloadBadge))
                    }
                    CheckboxItem(
                        androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.video_unwatched_badges),
                        settings.unwatchedBadge,
                    ) {
                        change(settings.copy(unwatchedBadge = !settings.unwatchedBadge))
                    }
                    CheckboxItem(stringResource(MR.strings.action_display_language_badge), settings.languageBadge) {
                        change(settings.copy(languageBadge = !settings.languageBadge))
                    }
                    CheckboxItem(
                        androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.video_continue_button),
                        settings.showContinue,
                    ) {
                        change(settings.copy(showContinue = !settings.showContinue))
                    }
                    HeadingItem(MR.strings.tabs_header)
                    CheckboxItem(stringResource(MR.strings.action_display_show_tabs), settings.showTabs) {
                        change(settings.copy(showTabs = !settings.showTabs))
                    }
                    CheckboxItem(stringResource(MR.strings.action_display_show_number_of_items), settings.showCount) {
                        change(settings.copy(showCount = !settings.showCount))
                    }
                }
            }
        }
    }
}

internal fun matchesVideoFilter(mode: Int, value: Boolean): Boolean = when (TriState.entries[mode]) {
    TriState.DISABLED -> true
    TriState.ENABLED_IS -> value
    TriState.ENABLED_NOT -> !value
}
