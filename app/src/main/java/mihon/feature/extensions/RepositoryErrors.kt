package mihon.feature.extensions

import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import eu.kanade.tachiyomi.R
import mihon.data.extension.service.RepositoryException
import mihon.data.extension.service.RepositoryProblem
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource as mrStringResource

fun Context.repositoryError(error: Throwable): String = getString(
    when ((error as? RepositoryException)?.problem) {
        RepositoryProblem.NETWORK -> R.string.repo_error_network
        RepositoryProblem.NOT_FOUND -> R.string.repo_error_404
        RepositoryProblem.NOT_JSON -> R.string.repo_error_json
        RepositoryProblem.EMPTY -> R.string.repo_error_empty
        RepositoryProblem.DUPLICATE -> R.string.repo_error_duplicate
        else -> R.string.repo_error_format
    },
)

@Composable
fun RepositoryContentDialog(video: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.repo_wrong_type_title)) },
        text = { Text(stringResource(if (video) R.string.repo_wrong_type_video else R.string.repo_wrong_type_comic)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.repo_add_correct)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(mrStringResource(MR.strings.action_cancel)) } },
    )
}
