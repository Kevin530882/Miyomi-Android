package mihon.feature.javascript

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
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
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import tachiyomi.presentation.core.components.material.Scaffold

private data class PendingJsInstall(val data: String, val repositoryUrl: String? = null)

object JsExtensionsScreen : Screen() {
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val graph = context.appGraph
        val manager = graph.jsPackages
        val packages by manager.packages.collectAsState()
        val repositories by manager.repositories.collectAsState()
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        var pending by remember { mutableStateOf<PendingJsInstall?>(null) }
        var message by remember { mutableStateOf(manager.repositoryLoadError.orEmpty()) }
        var busy by remember { mutableStateOf(false) }
        var repositoryUrl by remember { mutableStateOf("") }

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

        fun uninstall(pkg: JsPackage) = operation {
            withContext(Dispatchers.IO) { manager.remove(pkg) }
            graph.videoExtensions.loadInstalled()
            message = "Extension uninstalled. Library data and saved repository entries are retained."
        }

        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) operation {
                val data = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use {
                        it.readBytesBounded(3 * 1024 * 1024).toString(Charsets.UTF_8)
                    } ?: error("Cannot read package")
                }
                pending = PendingJsInstall(data)
            }
        }

        Scaffold(topBar = { AppBar(title = "JavaScript repositories", navigateUp = navigator::pop) }) { padding ->
            LazyColumn(
                Modifier.padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text("Saved repositories and their last loaded catalogues remain available after leaving this screen or restarting the app.")
                    OutlinedTextField(
                        value = repositoryUrl,
                        onValueChange = { repositoryUrl = it },
                        label = { Text("HTTPS JavaScript index URL") },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row {
                        Button(enabled = !busy && repositoryUrl.isNotBlank(), onClick = {
                            operation {
                                manager.saveRepository(repositoryUrl.trim())
                                repositoryUrl = ""
                                message = "Repository saved. Select an extension to install."
                            }
                        }) { Text("Add repository") }
                        TextButton(enabled = !busy, onClick = {
                            picker.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                        }) { Text("Import local package") }
                    }
                    if (message.isNotEmpty()) Text(message)
                }

                repositories.forEach { repo ->
                    item(key = repo.indexUrl) {
                        Text(repo.indexUrl)
                        Text("${repo.entries.size} available extensions")
                        Row {
                            TextButton(enabled = !busy, onClick = {
                                operation {
                                    manager.saveRepository(repo.indexUrl)
                                    message = "Repository refreshed."
                                }
                            }) { Text("Refresh") }
                            TextButton(enabled = !busy, onClick = {
                                operation {
                                    manager.removeRepository(repo.indexUrl)
                                    message = "Repository removed. Installed extensions are retained."
                                }
                            }) { Text("Remove repository") }
                        }
                    }
                    repo.entries.forEach { entry ->
                        item(key = "${repo.indexUrl}:${entry.pkg}") {
                            val installed = packages.firstOrNull { it.pkg == entry.pkg }
                            val sameIdentity = installed == null || (installed.sourceId == entry.sourceId && installed.kind == entry.kind)
                            val sameOrigin = installed?.repositoryUrl == null || installed.repositoryUrl == repo.indexUrl
                            val canInstall = sameIdentity && sameOrigin && (installed == null || entry.versionCode > installed.versionCode)
                            Column {
                                Text("${entry.name} · ${entry.kind} · v${entry.versionCode}${if (entry.nsfw != 0) " · Restricted/mixed" else ""}")
                                Row {
                                    Button(enabled = !busy && canInstall, onClick = {
                                        operation {
                                            pending = PendingJsInstall(manager.repositoryPackage(repo.indexUrl, entry), repo.indexUrl)
                                        }
                                    }) {
                                        Text(when {
                                            !sameIdentity || !sameOrigin -> "Update blocked: different source or publisher"
                                            installed == null -> "Install"
                                            entry.versionCode > installed.versionCode -> "Update"
                                            else -> "Installed"
                                        })
                                    }
                                    if (installed != null) TextButton(enabled = !busy, onClick = { uninstall(installed) }) { Text("Uninstall") }
                                }
                            }
                        }
                    }
                }

                val listedPackages = repositories.flatMap { it.entries }.map { it.pkg }.toSet()
                packages.filter { it.pkg !in listedPackages }.forEach { pkg ->
                    item(key = "installed:${pkg.pkg}") {
                        Text("${pkg.name} · ${pkg.kind} · installed v${pkg.versionCode}")
                        TextButton(enabled = !busy, onClick = { uninstall(pkg) }) { Text("Uninstall") }
                    }
                }
            }
        }

        pending?.let { candidate ->
            AlertDialog(
                onDismissRequest = { pending = null },
                title = { Text("Trust this extension?") },
                text = {
                    Text("This script can make web requests and store source preferences. Install only code you trust." +
                        (candidate.repositoryUrl?.let { "\n\nRepository: $it" } ?: ""))
                },
                confirmButton = {
                    TextButton(onClick = {
                        pending = null
                        operation {
                            manager.install(candidate.data, candidate.repositoryUrl)
                            graph.videoExtensions.loadInstalled()
                            message = "Extension installed."
                        }
                    }) { Text("Trust and install") }
                },
                dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
            )
        }
    }
}

internal fun java.io.InputStream.readBytesBounded(limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        require(output.size() + count <= limit) { "Payload exceeds $limit bytes" }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
