package mihon.feature.video

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import eu.kanade.presentation.library.components.CoverTextOverlay
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Favorite
import mihon.icons.materialsymbols.rounded.Sync
import mihon.icons.materialsymbols.roundedfilled.Favorite
import mihon.icons.materialsymbols.roundedfilled.PlayArrow
import java.io.File

/** Every video surface uses the extension's image headers, including hotlink-protected covers. */
@Composable
internal fun VideoArtwork(title: VideoTitle, hero: Boolean = false, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val installed by context.appGraph.videoExtensions.installed.collectAsStateWithLifecycle()
    val custom = videoCustomCover(context, title).takeIf { it.isFile }
    val primary: Any? = if (hero) title.background ?: custom ?: title.cover else custom ?: title.cover
    var fallback by remember(primary, title.catalogCover) { mutableStateOf(false) }
    val request = remember(primary, fallback, title.catalogCover, title.customCoverVersion, installed) {
        val headers = NetworkHeaders.Builder()
        val source = installed.flatMap { it.sources }.firstOrNull { it.id == title.sourceId } as? AnimeHttpSource
        source?.headers?.forEach { (name, value) -> headers.set(name, value) }
        ImageRequest.Builder(context).data(if (fallback) title.catalogCover ?: title.cover else primary)
            .memoryCacheKey("video-cover:${title.id}:$primary:${title.customCoverVersion}:$fallback")
            .httpHeaders(headers.build()).crossfade(220).build()
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Icon(
            painterResource(R.drawable.ic_video),
            null,
            Modifier.size(40.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
        )
        AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onError = {
            fallback = true
        })
    }
}

internal fun videoCustomCover(context: android.content.Context, title: VideoTitle) =
    File(context.filesDir, "video_covers/${title.id}.png")

@Composable
internal fun VideoGridItem(title: VideoTitle, modifier: Modifier = Modifier, open: () -> Unit) {
    Box(modifier.clip(MaterialTheme.shapes.small).clickable(onClick = open).padding(4.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.67f).clip(RoundedCornerShape(4.dp))) {
            VideoArtwork(title, modifier = Modifier.fillMaxSize())
            CoverTextOverlay(title = title.title)
        }
    }
}

@Composable
internal fun VideoCategoryDialog(
    title: VideoTitle,
    dismiss: () -> Unit,
    showRemoveAction: Boolean = true,
    save: (VideoTitle) -> Unit,
) {
    val availableCategories by LocalContext.current.appGraph.videoStore.categories.collectAsStateWithLifecycle(
        listOf("Default"),
    )
    var selected by remember(title.id) {
        mutableStateOf(if (title.favorite) title.libraryCategories().toSet() else emptySet())
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Library categories") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Select categories, or leave unchecked to save in Default.",
                    style = MaterialTheme.typography.bodySmall,
                )
                availableCategories.filterNot { it == "Default" }.forEach { category ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                            value = category in selected,
                            role = Role.Checkbox,
                        ) {
                            selected = if (category in selected) selected - category else selected + category
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(category in selected, null)
                        Text(category, Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
        },
        dismissButton = {
            Row {
                if (showRemoveAction && title.favorite) {
                    TextButton(onClick = { save(title.copy(favorite = false, categories = emptyList())) }) {
                        Text("Remove from library")
                    }
                }
                TextButton(onClick = dismiss) { Text("Cancel") }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                save(
                    title.copy(
                        favorite = true,
                        categories = availableCategories.filterNot { it == "Default" }.filter {
                            it in
                                selected
                        }.ifEmpty { listOf("Default") },
                    ),
                )
            }) { Text("OK") }
        },
    )
}

@Composable
internal fun VideoInfoHeader(
    title: VideoTitle,
    resume: VideoEpisode?,
    library: () -> Unit,
    editCategories: () -> Unit,
    cover: () -> Unit,
    tracking: () -> Unit,
    play: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            VideoArtwork(
                title,
                modifier = Modifier.width(112.dp).aspectRatio(0.67f)
                    .clip(MaterialTheme.shapes.small).clickable(onClickLabel = "View cover", onClick = cover),
            )
            Column(
                Modifier.weight(1f).height(112.dp / 0.67f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    title.title,
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.titleLarge,
                    lineHeight = 1.2.em,
                    autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 22.sp),
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
                listOfNotNull(
                    title.author?.takeIf {
                        it.isNotBlank()
                    },
                    title.artist?.takeIf { it.isNotBlank() },
                ).distinct().forEach {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    title.libraryCategories().joinToString(" / "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            VideoInfoAction(
                if (title.favorite) MaterialSymbols.RoundedFilled.Favorite else MaterialSymbols.Rounded.Favorite,
                if (title.favorite) "In library" else "Add to library",
                Modifier.weight(1f),
                library,
                editCategories,
            )
            VideoInfoAction(MaterialSymbols.Rounded.Sync, "Tracking", Modifier.weight(1f), tracking)
            FilledTonalButton(
                onClick = play,
                enabled = resume != null,
                modifier = Modifier.weight(2f),
                shape = RoundedCornerShape(24.dp),
            ) {
                Icon(MaterialSymbols.RoundedFilled.PlayArrow, null)
                Spacer(Modifier.width(6.dp))
                val number = resume?.number?.takeIf { it >= 0 }?.let {
                    if (it % 1f ==
                        0f
                    ) {
                        it.toInt().toString()
                    } else {
                        it.toString()
                    }
                }
                Text(
                    if (number ==
                        null
                    ) {
                        "Resume"
                    } else {
                        "Resume at episode $number"
                    },
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        title.description?.takeIf { it.isNotBlank() }?.let { description ->
            var expanded by rememberSaveable(title.id) { mutableStateOf(false) }
            Column(Modifier.animateContentSize()) {
                Text(
                    description,
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Show less" else "Show more") }
            }
        }
    }
}

@Composable
private fun VideoInfoAction(
    icon: ImageVector,
    label: String,
    modifier: Modifier,
    click: () -> Unit,
    longClick: (() -> Unit)? = null,
) {
    Column(
        modifier.combinedClickable(onClick = click, onLongClick = longClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label)
        Text(label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelSmall, maxLines = 2)
    }
}
