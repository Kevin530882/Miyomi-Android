package eu.kanade.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/** The Comics migration presentation, shared without sharing media-specific data operations. */
@Composable
internal fun MigrationDataDialog(
    onDismissRequest: () -> Unit,
    onShowEntry: () -> Unit,
    onCopy: () -> Unit,
    onMigrate: () -> Unit,
    enabled: Boolean = true,
    options: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (enabled) onDismissRequest() },
        title = { Text(stringResource(MR.strings.migration_dialog_what_to_include)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { options() } },
        confirmButton = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall)) {
                TextButton(enabled = enabled, onClick = {
                    onDismissRequest()
                    onShowEntry()
                }) { Text(stringResource(MR.strings.action_show_manga)) }
                Spacer(Modifier.weight(1f))
                TextButton(enabled = enabled, onClick = onCopy) { Text(stringResource(MR.strings.copy)) }
                TextButton(enabled = enabled, onClick = onMigrate) { Text(stringResource(MR.strings.migrate)) }
            }
        },
    )
}
