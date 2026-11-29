package mihon.feature.video

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowForward

internal val VideoHomePadding = 16.dp
internal val VideoHomePosterWidth = 138.dp
internal const val VIDEO_HOME_POSTER_RATIO = 0.67f

internal fun continueWatching(history: List<VideoHistoryEntry>): List<VideoHistoryEntry> = history
    .filter {
        it.episode.position > 0 && !it.episode.watched &&
            !VideoProgress.isWatched(it.episode.position, it.episode.duration, false)
    }
    .sortedByDescending { it.episode.lastWatched }
    .distinctBy { it.title.id }
    .take(20)

@Composable
internal fun VideoSectionHeading(label: String, seeAll: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (seeAll == null) Modifier else Modifier.clickable(onClick = seeAll))
            .padding(horizontal = VideoHomePadding, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (seeAll != null) Icon(MaterialSymbols.AutoMirroredRounded.ArrowForward, null)
    }
}

@Composable
internal fun VideoHomePoster(
    title: VideoTitle,
    modifier: Modifier = Modifier,
    episode: VideoEpisode? = null,
    showEpisodeNumber: Boolean = true,
    showLibraryMark: Boolean = episode == null,
    open: () -> Unit,
) {
    Box(
        modifier.aspectRatio(VIDEO_HOME_POSTER_RATIO).clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = open),
    ) {
        if (showLibraryMark) {
            VideoSourceArtwork(title, modifier = Modifier.fillMaxSize(), showLoading = true)
        } else {
            VideoArtwork(title, modifier = Modifier.fillMaxSize(), showLoading = true)
        }
        Box(
            Modifier.fillMaxWidth().align(
                Alignment.BottomCenter,
            ).height(
                100.dp,
            ).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f)))),
        )
        Row(
            Modifier.align(if (showLibraryMark) Alignment.TopEnd else Alignment.TopStart).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            videoHomeBadges(title).take(2).forEach { badge ->
                Surface(shape = RoundedCornerShape(3.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text(
                        badge,
                        Modifier.padding(horizontal = 5.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
            Text(
                title.title,
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            episode?.number?.takeIf { it >= 0 && showEpisodeNumber }?.let { number ->
                Text(
                    "Ep ${if (number % 1f == 0f) number.toInt().toString() else number.toString()}",
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        if (episode != null) {
            LinearProgressIndicator(
                progress = {
                    if (episode.duration >
                        0
                    ) {
                        (episode.position.toFloat() / episode.duration).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
    }
}

@Composable
internal fun VideoRail(
    label: String,
    titles: List<VideoTitle>,
    seeAll: (() -> Unit)? = null,
    showLibraryMarks: Boolean = true,
    open: (VideoTitle) -> Unit,
) {
    if (titles.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        VideoSectionHeading(label, seeAll)
        LazyRow(
            contentPadding = PaddingValues(horizontal = VideoHomePadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(titles.take(20), key = { "${it.sourceId}:${it.url}" }) { title ->
                VideoHomePoster(
                    title,
                    Modifier.width(VideoHomePosterWidth),
                    showLibraryMark = showLibraryMarks,
                ) { open(title) }
            }
        }
    }
}

@Composable
internal fun VideoShimmer(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "videoSkeleton")
    val fraction by transition.animateFloat(
        0f,
        1f,
        infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmer",
    )
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val highlight = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(
        modifier.clip(RoundedCornerShape(8.dp)).drawWithCache {
            val start = -size.width + fraction * size.width * 3
            val brush = Brush.linearGradient(
                listOf(base, highlight, base),
                Offset(start, 0f),
                Offset(start + size.width, size.height),
            )
            onDrawBehind { drawRect(brush) }
        },
    )
}

@Composable
internal fun VideoRailSkeleton() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = VideoHomePadding, vertical = 12.dp)) {
            VideoShimmer(Modifier.width(130.dp).height(28.dp))
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = VideoHomePadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            userScrollEnabled = false,
        ) {
            items(3) { VideoShimmer(Modifier.width(VideoHomePosterWidth).aspectRatio(VIDEO_HOME_POSTER_RATIO)) }
        }
    }
}

internal fun videoHomeBadges(title: VideoTitle): List<String> = buildList {
    val text = "${title.title} ${title.genre.orEmpty()}"
    if (Regex("\\bdub(?:bed)?\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) add("Dub")
    if (Regex("\\bsub(?:bed)?\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) add("Sub")
    Regex("\\b(?:2160p|1080p|720p|4K|HD)\\b", RegexOption.IGNORE_CASE).find(text)?.value?.let { add(it.uppercase()) }
    if (Regex("\\bmovie\\b", RegexOption.IGNORE_CASE).containsMatchIn(title.genre.orEmpty())) add("Movie")
}
