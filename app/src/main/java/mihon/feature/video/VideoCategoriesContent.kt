package mihon.feature.video

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.kanade.presentation.category.CategoryScreen
import eu.kanade.presentation.category.components.CategoryCreateDialog
import eu.kanade.presentation.category.components.CategoryDeleteDialog
import eu.kanade.presentation.category.components.CategoryRenameDialog
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.ui.category.CategoryDialog
import eu.kanade.tachiyomi.ui.category.CategoryScreenState
import mihon.app.di.appGraph

@Composable
fun VideoCategoriesContent(navigateUp: () -> Unit, onDragHandlePressed: (Boolean) -> Unit) {
    val context = LocalContext.current
    val store = context.appGraph.videoStore
    val categories by store.categoryDefinitions.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<CategoryDialog?>(null) }
    fun run(action: suspend () -> Unit) {
        scope.launchUiAction(context) {
            action()
            dialog = null
        }
    }
    CategoryScreen(
        state = CategoryScreenState.Success(categories),
        onClickCreate = { dialog = CategoryDialog.Create },
        onClickRename = { dialog = CategoryDialog.Rename(it) },
        onClickDelete = { dialog = CategoryDialog.Delete(it) },
        onChangeOrder = { category, index -> run { store.reorderCategory(category.name, index) } },
        navigateUp = navigateUp,
        showHeader = false,
        onDragHandlePressed = onDragHandlePressed,
    )
    when (val current = dialog) {
        null -> Unit
        CategoryDialog.Create -> CategoryCreateDialog(
            onDismissRequest = { dialog = null },
            onCreate = { name -> run { store.createCategory(name) } },
            categories = categories.map { it.name } + "Default",
        )
        is CategoryDialog.Rename -> CategoryRenameDialog(
            onDismissRequest = { dialog = null },
            onRename = { name -> run { store.changeCategory(current.category.name, name) } },
            categories = categories.map { it.name } + "Default",
            category = current.category.name,
        )
        is CategoryDialog.Delete -> CategoryDeleteDialog(
            onDismissRequest = { dialog = null },
            onDelete = { run { store.changeCategory(current.category.name, null) } },
            category = current.category.name,
        )
    }
}
