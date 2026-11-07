package eu.kanade.tachiyomi.ui.browse

import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.TabContent
import eu.kanade.presentation.components.TabbedScreen
import eu.kanade.presentation.util.Tab
import eu.kanade.presentation.util.rememberAnimatedVectorPainter
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.browse.extension.ExtensionsViewModel
import eu.kanade.tachiyomi.ui.browse.extension.extensionsTab
import eu.kanade.tachiyomi.ui.browse.migration.sources.migrateSourceTab
import eu.kanade.tachiyomi.ui.browse.source.sourcesTab
import eu.kanade.tachiyomi.ui.main.MainActivity
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import mihon.feature.video.videoBrowseTab
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import androidx.compose.material3.Tab as MaterialTab

data object BrowseTab : Tab {

    override val options: TabOptions
        @Composable
        get() {
            val isSelected = LocalTabNavigator.current.current.key == key
            val enter = AnimatedImageVector.animatedVectorResource(R.drawable.animated_browse_enter)
            val exit = AnimatedImageVector.animatedVectorResource(R.drawable.animated_browse_exit)
            return TabOptions(
                index = 3u,
                title = stringResource(MR.strings.browse),
                icon = rememberAnimatedVectorPainter(enter, exit, isSelected),
            )
        }

    private val switchToExtensionTabChannel = Channel<Unit>(1, BufferOverflow.DROP_OLDEST)

    fun showExtension() {
        switchToExtensionTabChannel.trySend(Unit)
    }

    @Composable
    override fun Content() {
        val context = LocalContext.current

        // Hoisted for extensions tab's search bar
        val extensionsViewModel = metroViewModel<ExtensionsViewModel>()
        val extensionsSearchQuery by extensionsViewModel.searchQuery.collectAsStateWithLifecycle()
        val comicUpdates by extensionsViewModel.updatesCount.collectAsStateWithLifecycle()

        val comicState = rememberPagerState { 3 }
        val comicPage = comicState.currentPage
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        var videoSearchQuery by rememberSaveable { mutableStateOf<String?>(null) }
        val comicTabs = listOf(
            sourcesTab(),
            extensionsTab(extensionsViewModel),
            migrateSourceTab(),
        )
        val tabs = listOf(
            videoBrowseTab(videoSearchQuery),
            TabContent(
                titleRes = MR.strings.label_comics,
                badgeNumber = comicUpdates.takeIf { it > 0 },
                searchEnabled = comicPage == 1,
                actions = comicTabs[comicPage].actions,
            ) { padding, snackbar ->
                Column(Modifier.fillMaxSize()) {
                    PrimaryTabRow(selectedTabIndex = comicPage) {
                        comicTabs.forEachIndexed { index, tab ->
                            MaterialTab(
                                selected = comicPage == index,
                                onClick = { scope.launch { comicState.animateScrollToPage(index) } },
                                text = {
                                    tachiyomi.presentation.core.components.material.TabText(
                                        text = stringResource(tab.titleRes),
                                        badgeCount = tab.badgeNumber,
                                    )
                                },
                            )
                        }
                    }
                    HorizontalPager(comicState, Modifier.weight(1f)) { page ->
                        comicTabs[page].content(padding, snackbar)
                    }
                }
            },
        )

        val state = rememberPagerState { tabs.size }

        TabbedScreen(
            titleRes = MR.strings.browse,
            tabs = tabs,
            state = state,
            searchQuery = if (state.currentPage == 0) videoSearchQuery else extensionsSearchQuery,
            onChangeSearchQuery = { query ->
                if (state.currentPage == 0) videoSearchQuery = query else extensionsViewModel.search(query)
            },
            pillTabs = true,
            userScrollEnabled = false,
        )
        LaunchedEffect(Unit) {
            switchToExtensionTabChannel.receiveAsFlow()
                .collectLatest {
                    comicState.scrollToPage(1)
                    state.scrollToPage(1)
                }
        }

        LaunchedEffect(Unit) {
            (context as? MainActivity)?.ready = true
        }
    }
}
