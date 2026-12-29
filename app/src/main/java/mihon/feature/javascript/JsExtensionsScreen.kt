package mihon.feature.javascript

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import tachiyomi.presentation.core.components.material.Scaffold

object JsExtensionsScreen : Screen() {
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val graph = context.appGraph
        val manager = graph.jsPackages
        val packages by manager.packages.collectAsState()
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        var pending by remember { mutableStateOf<String?>(null) }
        var message by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var repositoryUrl by remember { mutableStateOf("") }
        var loadedRepositoryUrl by remember { mutableStateOf("") }
        var entries by remember { mutableStateOf<List<JsRepository.Entry>>(emptyList()) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                scope.launch {
                    try {
                        pending = withContext(Dispatchers.IO) {
                            context.contentResolver.openInputStream(uri)?.use {
                                val bytes = it.readBytesBounded(3 * 1024 * 1024)
                                bytes.toString(Charsets.UTF_8)
                            } ?: error("Cannot read package")
                        }
                    } catch (e: Exception) {
                        message = e.message.orEmpty()
                    }
                }
            }
        }
        Scaffold(topBar = { AppBar(title = "JavaScript extensions", navigateUp = navigator::pop) }) { padding ->
            Column(
                Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "Import a Miyomi SDK v1 JSON package. Installed scripts appear alongside your existing sources. Repository scripts require the same explicit trust confirmation as local packages.",
                )
                Button(onClick = {
                    picker.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                }, enabled = !busy) { Text("Import extension") }
                OutlinedTextField(value = repositoryUrl, onValueChange = { repositoryUrl = it }, label = { Text("HTTPS JavaScript index URL") }, enabled = !busy)
                Button(enabled = !busy && repositoryUrl.isNotBlank(), onClick = {
                    scope.launch {
                        busy = true
                        try {
                            val url = repositoryUrl.trim()
                            entries = manager.repositoryEntries(url)
                            loadedRepositoryUrl = url
                            message = "Repository loaded. Install only code from publishers you trust."
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) { message = e.message.orEmpty() }
                        finally { busy = false }
                    }
                }) { Text("Load repository") }
                entries.forEach { entry ->
                    TextButton(enabled = !busy, onClick = {
                        scope.launch {
                            busy = true
                            try { pending = manager.repositoryPackage(loadedRepositoryUrl, entry) }
                            catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (e: Exception) { message = e.message.orEmpty() }
                            finally { busy = false }
                        }
                    }) { Text("${entry.name} · ${entry.kind} · v${entry.versionCode}${if (entry.nsfw != 0) " · Restricted/mixed" else ""} — import/update") }
                }
                if (message.isNotEmpty()) Text(message)
                packages.forEach { pkg ->
                    Text("${pkg.name} Â· ${pkg.kind} Â· v${pkg.versionCode}")
                    TextButton(onClick = {
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { manager.remove(pkg) }
                                graph.videoExtensions.loadInstalled()
                            } catch (e: Exception) {
                                message = e.message.orEmpty()
                            }
                        }
                    }, enabled = !busy) { Text("Uninstall") }
                }
            }
        }
        if (pending != null) {
            AlertDialog(
                onDismissRequest = { pending = null },
                title = { Text("Trust this extension?") },
                text = {
                    Text(
                        "This script can make web requests and store its own source preferences. Import only extension packages you trust.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val data = pending ?: return@TextButton
                        pending = null
                        scope.launch {
                            busy = true
                            try {
                                manager.install(data)
                                graph.videoExtensions.loadInstalled()
                                message = "Extension installed"
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                message = e.message.orEmpty()
                            } finally {
                                busy = false
                            }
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
