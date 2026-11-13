package eu.kanade.presentation.manga.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Keep Comics' backdrop treatment confined to the measured header, including its app bar inset. */
@Composable
internal fun DetailsHeaderBackground(modifier: Modifier, artwork: @Composable (Modifier) -> Unit) {
    val colors = listOf(Color.Transparent, MaterialTheme.colorScheme.background)
    artwork(
        modifier.drawWithContent {
            drawContent()
            drawRect(brush = Brush.verticalGradient(colors))
        }.blur(4.dp).alpha(0.2f),
    )
}
