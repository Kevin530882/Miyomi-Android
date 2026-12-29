package mihon.feature.javascript

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.util.system.copyToClipboard
import eu.kanade.tachiyomi.util.system.openInBrowser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import mihon.app.di.appGraph

/** JavaScript repositories are managed here; their extensions use the normal Browse listing. */
internal class JsRepositoryUi(
    val repositories: List<SavedJsRepository>,
    val hasContent: Boolean,
    val content: LazyListScope.() -> Unit,
    val refresh: () -> Unit,
)

@Composable
internal fun rememberJsRepositoryUi(kind: String): JsRepositoryUi {
    val context = LocalContext.current
    val manager = context.appGraph.jsPackages
    val allRepositories by manager.repositories.collectAsState()
    val repositories = allRepositories.filter { repo -> repo.entries.any { it.kind == kind } }
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf<SavedJsRepository?>(null) }
    var message by remember { mutableStateOf(manager.repositoryLoadError.orEmpty()) }
    var busy by remember { mutableStateOf(false) }

    fun operation(action: suspend () -> Unit) {
        scope.launch {
            busy = true
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                message = error.message.orEmpty()
            } finally {
                busy = false
            }
        }
    }

    deleting?.let { repository ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Remove repository?") },
            text = { Text("${repository.indexUrl}\n\nInstalled extensions and library data will be retained.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    operation { manager.removeRepository(repository.indexUrl) }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }

    return JsRepositoryUi(
        repositories = repositories,
        hasContent = repositories.isNotEmpty() || message.isNotEmpty(),
        refresh = {
            if (!busy) {
                operation {
                    val failures = manager.refreshRepositories()
                    message = failures.joinToString("\n").ifBlank { "Repositories refreshed." }
                }
            }
        },
        content = {
            if (message.isNotEmpty()) item(key = "js-status") { Text(message, Modifier.padding(16.dp)) }
            repositories.forEach { repo ->
                val store = manager.extensionStore(repo.indexUrl)
                item(key = "js-repository:${repo.indexUrl}") {
                    eu.kanade.presentation.more.settings.screen.browse.components.ExtensionStoresListItem(
                        store = store,
                        onOpenWebsite = { context.openInBrowser(store.contact.website) },
                        onOpenDiscord = {},
                        onCopy = { context.copyToClipboard(repo.indexUrl, repo.indexUrl) },
                        onDelete = { if (!busy) deleting = repo },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
    )
}
