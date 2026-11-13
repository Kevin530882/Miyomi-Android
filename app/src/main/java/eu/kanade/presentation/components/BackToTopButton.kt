package eu.kanade.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import eu.kanade.tachiyomi.R
import kotlinx.coroutines.launch
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.KeyboardArrowUp

@Composable
fun BackToTopButton(state: LazyListState, modifier: Modifier = Modifier) {
    val visible by remember(state) {
        derivedStateOf {
            val info = state.layoutInfo
            state.canScrollBackward && (
                state.firstVisibleItemIndex >= info.visibleItemsInfo.size.coerceAtLeast(1) ||
                    state.firstVisibleItemScrollOffset >= info.viewportSize.height
                )
        }
    }
    BackToTopButton(visible, modifier) {
        if (state.firstVisibleItemIndex > 100) state.scrollToItem(20)
        state.animateScrollToItem(0)
    }
}

@Composable
fun BackToTopButton(state: LazyGridState, modifier: Modifier = Modifier) {
    val visible by remember(state) {
        derivedStateOf {
            val info = state.layoutInfo
            state.canScrollBackward && (
                state.firstVisibleItemIndex >= info.visibleItemsInfo.size.coerceAtLeast(1) ||
                    state.firstVisibleItemScrollOffset >= info.viewportSize.height
                )
        }
    }
    BackToTopButton(visible, modifier) {
        if (state.firstVisibleItemIndex > 100) state.scrollToItem(20)
        state.animateScrollToItem(0)
    }
}

@Composable
private fun BackToTopButton(visible: Boolean, modifier: Modifier, scroll: suspend () -> Unit) {
    val scope = rememberCoroutineScope()
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn() + scaleIn(),
        exit = fadeOut() + scaleOut(),
    ) {
        SmallFloatingActionButton(
            onClick = { scope.launch { scroll() } },
            shape = CircleShape,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Icon(MaterialSymbols.Rounded.KeyboardArrowUp, stringResource(R.string.back_to_top))
        }
    }
}
