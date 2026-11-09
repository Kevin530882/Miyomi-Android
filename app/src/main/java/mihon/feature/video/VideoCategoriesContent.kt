package mihon.feature.video

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import kotlin.coroutines.cancellation.CancellationException

@Composable
fun VideoCategoriesContent() {
    val context = LocalContext.current
    val store = context.appGraph.videoStore
    val categories by store.categories.collectAsStateWithLifecycle(listOf("Default"))
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun run(action: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true
            try {
                action()
                editing = null
                deleting = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                context.toast(e.message)
            } finally {
                busy = false
            }
        }
    }
    LazyColumn {
        item {
            TextButton(onClick = {
                editing = ""
                name = ""
            }) { Text("Add category") }
        }
        items(categories, key = { it }) { category ->
            ListItem(headlineContent = { Text(category) }, supportingContent = {
                if (category == "Default") Text("Videos without a custom category appear here")
            }, trailingContent = {
                if (category != "Default") {
                    Row {
                        TextButton(onClick = {
                            editing = category
                            name = category
                        }) { Text("Rename") }
                        TextButton(onClick = { deleting = category }) { Text("Delete") }
                    }
                }
            })
        }
    }
    editing?.let { old ->
        AlertDialog(
            onDismissRequest = {
                if (!busy) editing = null
            },
            title = { Text(if (old.isEmpty()) "Add category" else "Rename category") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = !busy && name.isNotBlank(), onClick = {
                    run { if (old.isEmpty()) store.createCategory(name) else store.changeCategory(old, name) }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
    deleting?.let { category ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete $category?") },
            text = {
                Column(Modifier.padding(4.dp)) {
                    Text(
                        "Videos keep their other categories or move to Default. Your library and watch progress are preserved.",
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    run { store.changeCategory(category, null) }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}
