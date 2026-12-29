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
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.util.system.copyToClipboard
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.tachiyomi.util.system.toast
import mihon.app.di.appGraph
import mihon.data.extension.service.RepositoryContentMismatch
import mihon.feature.extensions.RepositoryContentDialog
import mihon.feature.extensions.repositoryError
import kotlin.coroutines.cancellation.CancellationException

data object VideoRepositoriesScreen : Screen() {
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val repositoryAddedMessage = stringResource(R.string.repo_added)
        val manager = context.appGraph.videoExtensions
        val js = mihon.feature.javascript.rememberJsRepositoryUi("video")
        val repositories by manager.repositories.collectAsStateWithLifecycle()
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        var adding by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var pending by remember { mutableStateOf<VideoRepository?>(null) }
        var deleting by remember { mutableStateOf<VideoRepository?>(null) }
        var wrongContent by remember { mutableStateOf<String?>(null) }
        fun runAction(action: suspend () -> Unit) {
            scope.launchUiAction(context) {
                busy = true
                error = null
                try {
                    action()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e is RepositoryContentMismatch) wrongContent = e.url else error = context.repositoryError(e)
                } finally {
                    busy = false
                }
            }
        }
        val browseFile = mihon.feature.extensions.rememberExtensionFilePicker(video = true) { adding = false }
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
            additionalContent = js.content,
            hasAdditionalContent = js.hasContent,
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
                        if (!context.appGraph.jsPackages.trySaveRepository(url, "video")) {
                            pending = manager.inspectRepository(url)
                        }
                        adding = false
                    }
                },
                storeIndexUrls = (repositories.map { it.indexUrl } + js.repositories.map { it.indexUrl }).toSet(),
                onBrowse = browseFile,
                processing = busy,
                errorMessage = error,
            )
        }
        pending?.let { repo ->
            AlertDialog(
                onDismissRequest = { if (!busy) pending = null },
                title = { Text(stringResource(R.string.repo_trust_title)) },
                text = {
                    Text(
                        stringResource(R.string.repo_trust_message, repo.name, repo.website, repo.signingKey),
                    )
                },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        runAction {
                            manager.addRepository(repo)
                            pending = null
                            manager.refresh()
                            context.toast(repositoryAddedMessage)
                        }
                    }) { Text(stringResource(R.string.repo_trust_add)) }
                },
                dismissButton = {
                    TextButton(enabled = !busy, onClick = {
                        pending = null
                    }) { Text(stringResource(android.R.string.cancel)) }
                },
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
        wrongContent?.let { url ->
            RepositoryContentDialog(video = false, onConfirm = {
                wrongContent = null
                runAction {
                    if (!context.appGraph.jsPackages.trySaveRepository(url, "comic")) {
                        context.appGraph.extensionStoreRepository.insert(url).getOrThrow()
                        context.appGraph.extensionManager.findAvailableExtensions()
                    }
                    adding = false
                }
            }, onDismiss = { wrongContent = null })
        }
        VideoErrorToast(error)
    }
}
