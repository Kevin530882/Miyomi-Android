package mihon.feature.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import tachiyomi.presentation.core.components.material.Scaffold

object CloudSyncScreen : Screen() {
    @Composable
    override fun Content() {
        val sync = LocalContext.current.appGraph.cloudSync
        val prefs = sync.preferences
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        var endpoint by rememberSaveable { mutableStateOf(prefs.getString("endpoint", "").orEmpty()) }
        var key by remember { mutableStateOf(prefs.getString("write_key", "").orEmpty()) }
        var enabled by rememberSaveable { mutableStateOf(prefs.getBoolean("enabled", false)) }
        var message by remember { mutableStateOf(prefs.getString("error", null).orEmpty()) }
        var busy by remember { mutableStateOf(false) }
        fun save(): Boolean = try {
            sync.configure(endpoint.trim(), key, enabled)
            true
        } catch (e: Exception) {
            message = e.message.orEmpty()
            false
        }
        Scaffold(topBar = { AppBar(title = "Google Drive sync", navigateUp = navigator::pop) }) { padding ->
            Column(
                Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    "Sync comics, videos, read/watched status, bookmarks and resume positions " +
                        "through your Google Apps Script bridge. No Google login is needed in this app.",
                )
                Text("Drive folder: ${CloudSync.FOLDER_ID}", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it },
                    label = { Text("Apps Script deployment URL") },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("Write key") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Switch(enabled, { enabled = it }, enabled = !busy)
                    Text("Sync automatically when connected")
                }
                Text(
                    "Automatic sync runs periodically and when opening the app. Sync now before switching devices.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = {
                    if (save()) message = "Sync settings saved"
                }, enabled = !busy) { Text("Save settings") }
                Button(onClick = {
                    if (save()) {
                        scope.launch {
                            busy = true
                            try {
                                sync.sync()
                                message = "Synced successfully at ${java.util.Date()}"
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                message = e.message ?: "Sync failed; your changes remain on this device"
                            } finally {
                                busy = false
                            }
                        }
                    }
                }, enabled = !busy) { Text(if (busy) "Syncing…" else "Sync now") }
                val lastSync = prefs.getLong("last_sync", 0)
                if (lastSync > 0) Text("Last successful sync: ${java.util.Date(lastSync)}")
                if (message.isNotEmpty()) Text(message)
            }
        }
    }
}
