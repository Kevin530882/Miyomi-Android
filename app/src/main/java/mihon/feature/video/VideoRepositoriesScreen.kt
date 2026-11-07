package mihon.feature.video

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.more.settings.screen.browse.ExtensionStoreScreenState
import eu.kanade.presentation.more.settings.screen.browse.components.ExtensionStoreCreateDialog
import eu.kanade.presentation.more.settings.screen.browse.components.ExtensionStoreDeleteDialog
import eu.kanade.presentation.more.settings.screen.browse.components.ExtensionStoresScreen
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.util.system.copyToClipboard
import eu.kanade.tachiyomi.util.system.openInBrowser
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import kotlin.coroutines.cancellation.CancellationException

data object VideoRepositoriesScreen : Screen() {
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val manager = context.appGraph.videoExtensions
        val repositories by manager.repositories.collectAsStateWithLifecycle()
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        var adding by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var pending by remember { mutableStateOf<VideoRepository?>(null) }
        var deleting by remember { mutableStateOf<VideoRepository?>(null) }
        fun runAction(action: suspend () -> Unit) {
            scope.launch {
                busy = true
                error = null
                try {
                    action()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = e.message ?: "Video repository operation failed"
                } finally {
                    busy = false
                }
            }
        }
        // Share the comic repository list, add dialog, delete dialog, and clipboard actions.
        ExtensionStoresScreen(
            title = stringResource(R.string.video_repositories_title),
            state = ExtensionStoreScreenState.Success(repositories.map { it.toStore() }),
            onClickCreate = {
                error = null
                adding = true
            },
            onCopy = { context.copyToClipboard(it.indexUrl, it.indexUrl) },
            onOpenWebsite = { context.openInBrowser(it.contact.website) },
            onOpenDiscord = {},
            onClickDelete = { store -> deleting = repositories.firstOrNull { it.indexUrl == store.indexUrl } },
            onClickRefresh = { if (!busy) runAction { manager.refresh() } },
            navigateUp = { navigator.pop() },
        )
        if (adding) {
            ExtensionStoreCreateDialog(
                onDismissRequest = {
                    if (!busy) {
                        adding = false
                        error = null
                    }
                },
                onCreate = { url ->
                    runAction {
                        pending = manager.inspectRepository(url)
                        adding = false
                    }
                },
                storeIndexUrls = repositories.map { it.indexUrl }.toSet(),
                processing = busy,
                errorMessage = error,
            )
        }
        pending?.let { repo ->
            AlertDialog(
                onDismissRequest = { if (!busy) pending = null },
                title = { Text("Trust video repository?") },
                text = {
                    Text(
                        "${repo.name}\n${repo.website}\n\nSigning key (SHA-256):\n${repo.signingKey}\n\n" +
                            "Extensions run code on this device. Check this key with the repository publisher.",
                    )
                },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        runAction {
                            manager.addRepository(repo)
                            pending = null
                            manager.refresh()
                        }
                    }) { Text("Trust and add") }
                },
                dismissButton = { TextButton(enabled = !busy, onClick = { pending = null }) { Text("Cancel") } },
            )
        }
        deleting?.let { repo ->
            ExtensionStoreDeleteDialog(
                onDismissRequest = { deleting = null },
                onDelete = { runAction { manager.removeRepository(repo) } },
                storeName = repo.name,
                storeIndexUrl = repo.indexUrl,
            )
        }
        if (error != null && !adding && pending == null) {
            AlertDialog(
                onDismissRequest = { error = null },
                title = { Text(stringResource(R.string.video_repositories_title)) },
                text = { Text(error.orEmpty()) },
                confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } },
            )
        }
    }
}
