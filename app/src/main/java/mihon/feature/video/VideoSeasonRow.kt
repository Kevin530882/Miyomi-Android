package mihon.feature.video

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.R
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.KeyboardArrowUp

@Composable
internal fun VideoSeasonRow(
    season: VideoTitle,
    episodes: List<VideoEpisode>,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    displayName: String = season.title,
) {
    val rotation by animateFloatAsState(if (expanded) 0f else 180f, label = "Season chevron")
    ListItem(
        headlineContent = { Text(displayName) },
        supportingContent = if (season.contentInitialized) {
            { Text(stringResource(R.string.video_season_counts, episodes.size, episodes.count { it.watched })) }
        } else {
            null
        },
        leadingContent = { VideoArtwork(season, modifier = Modifier.size(56.dp, 80.dp)) },
        trailingContent = {
            Icon(MaterialSymbols.Rounded.KeyboardArrowUp, null, Modifier.rotate(rotation))
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
        modifier = modifier.clickable(onClick = onClick),
    )
}

@Composable
internal fun VideoSeasonSkeleton() {
    Row(Modifier.fillMaxWidth().padding(16.dp)) {
        Box(Modifier.size(56.dp, 80.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh))
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Spacer(Modifier.height(20.dp))
            Box(Modifier.fillMaxWidth(0.7f).height(20.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh))
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth(0.45f).height(16.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh))
        }
    }
}
