package eu.kanade.tachiyomi.ui.category

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.fastMap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.category.CategoryScreen
import eu.kanade.presentation.category.components.CategoryCreateDialog
import eu.kanade.presentation.category.components.CategoryDeleteDialog
import eu.kanade.presentation.category.components.CategoryRenameDialog
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import mihon.feature.video.VideoCategoriesContent
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen
import kotlin.math.abs

class CategoryScreen(private val initialTab: Int = 0) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val pager = rememberPagerState(initialPage = initialTab.coerceIn(0, 1)) { 2 }
        val scope = rememberCoroutineScope()
        var handlePressed by remember { mutableStateOf(false) }
        Scaffold(topBar = { scrollBehavior ->
            Column {
                AppBar(
                    title = stringResource(MR.strings.action_edit_categories),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
                PrimaryTabRow(selectedTabIndex = pager.currentPage, indicator = {
                    TabRowDefaults.PrimaryIndicator(
                        width = Dp.Unspecified,
                        modifier = Modifier.tabIndicatorLayout { measurable, constraints, positions ->
                            val current = positions[pager.currentPage]
                            val fraction = pager.currentPageOffsetFraction
                            val target = positions[
                                (pager.currentPage + if (fraction >= 0) 1 else -1)
                                    .coerceIn(0, positions.lastIndex),
                            ]
                            val width = lerp(current.contentWidth, target.contentWidth, abs(fraction)).roundToPx()
                            val left = lerp(
                                current.left + (current.width - current.contentWidth) / 2,
                                target.left + (target.width - target.contentWidth) / 2,
                                abs(fraction),
                            ).roundToPx()
                            val indicator = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                            layout(constraints.maxWidth, indicator.height) { indicator.placeRelative(left, 0) }
                        },
                    )
                }) {
                    listOf("Videos", "Comics").forEachIndexed { index, label ->
                        Tab(pager.currentPage == index, {
                            scope.launch { pager.animateScrollToPage(index) }
                        }, text = { Text(label) })
                    }
                }
            }
        }) { padding ->
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
                userScrollEnabled = !handlePressed,
                overscrollEffect = null,
            ) { page ->
                if (page == 0) {
                    VideoCategoriesContent(navigator::pop) { handlePressed = it }
                } else {
                    ComicCategoriesContent { handlePressed = it }
                }
            }
        }
    }

    @Composable
    private fun ComicCategoriesContent(onDragHandlePressed: (Boolean) -> Unit) {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = metroViewModel<CategoryViewModel>()
        val state by viewModel.state.collectAsStateWithLifecycle()

        if (state is CategoryScreenState.Loading) {
            LoadingScreen()
            return
        }

        val successState = state as CategoryScreenState.Success

        CategoryScreen(
            state = successState,
            onClickCreate = { viewModel.showDialog(CategoryDialog.Create) },
            onClickRename = { viewModel.showDialog(CategoryDialog.Rename(it)) },
            onClickDelete = { viewModel.showDialog(CategoryDialog.Delete(it)) },
            onChangeOrder = viewModel::changeOrder,
            navigateUp = navigator::pop,
            showHeader = false,
            onDragHandlePressed = onDragHandlePressed,
        )

        when (val dialog = successState.dialog) {
            null -> {}
            CategoryDialog.Create -> {
                CategoryCreateDialog(
                    onDismissRequest = viewModel::dismissDialog,
                    onCreate = viewModel::createCategory,
                    categories = successState.categories.fastMap { it.name },
                )
            }
            is CategoryDialog.Rename -> {
                CategoryRenameDialog(
                    onDismissRequest = viewModel::dismissDialog,
                    onRename = { viewModel.renameCategory(dialog.category, it) },
                    categories = successState.categories.fastMap { it.name },
                    category = dialog.category.name,
                )
            }
            is CategoryDialog.Delete -> {
                CategoryDeleteDialog(
                    onDismissRequest = viewModel::dismissDialog,
                    onDelete = { viewModel.deleteCategory(dialog.category.id) },
                    category = dialog.category.name,
                )
            }
        }

        LaunchedEffect(Unit) {
            viewModel.events.collectLatest { event ->
                if (event is CategoryEvent.LocalizedMessage) {
                    context.toast(event.stringRes)
                }
            }
        }
    }
}
