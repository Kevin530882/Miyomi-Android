package mihon.feature.video

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import eu.kanade.presentation.library.components.CoverTextOverlay
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import mihon.app.di.appGraph
import java.io.File

/** Every video surface uses the extension's image headers, including hotlink-protected covers. */
@Composable
internal fun VideoArtwork(
    title: VideoTitle,
    hero: Boolean = false,
    modifier: Modifier = Modifier,
    showLoading: Boolean = false,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center,
    onImageError: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val installed by context.appGraph.videoExtensions.installed.collectAsStateWithLifecycle()
    val custom = videoCustomCover(context, title).takeIf { it.isFile }
    val primary: Any? = if (hero) title.background ?: custom ?: title.cover else custom ?: title.cover
    var fallback by remember(primary, title.catalogCover) { mutableStateOf(false) }
    var loading by remember(primary) { mutableStateOf(true) }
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
        if (showLoading && loading) VideoShimmer(Modifier.fillMaxSize())
        AsyncImage(
            request,
            null,
            Modifier.fillMaxSize(),
            contentScale = contentScale,
            alignment = alignment,
            onSuccess = {
                loading =
                    false
            },
            onError = {
                onImageError?.invoke()
                if (!fallback && title.catalogCover != null &&
                    title.catalogCover != primary
                ) {
                    fallback = true
                } else {
                    loading = false
                }
            },
        )
    }
}

internal fun videoCustomCover(context: Context, title: VideoTitle) =
    File(context.filesDir, "video_covers/${title.id}.png")

/** Shared observable identity set; no per-card database lookups or title matching. */
@Composable
internal fun VideoSourceArtwork(title: VideoTitle, modifier: Modifier = Modifier, showLoading: Boolean = false) {
    val keys by LocalContext.current.appGraph.videoStore.libraryKeys.collectAsStateWithLifecycle()
    val favorite = (title.sourceId to title.url) in keys
    Box(modifier) {
        VideoArtwork(
            title,
            modifier = Modifier.fillMaxSize().alpha(
                if (favorite) {
                    eu.kanade.presentation.library.components.CommonMangaItemDefaults.BrowseFavoriteCoverAlpha
                } else {
                    1f
                },
            ),
            showLoading = showLoading,
        )
        Row(Modifier.align(Alignment.TopStart).padding(4.dp)) {
            eu.kanade.presentation.browse.components.InLibraryBadge(enabled = favorite)
        }
    }
}

@Composable
internal fun VideoGridItem(title: VideoTitle, modifier: Modifier = Modifier, open: () -> Unit) {
    Box(modifier.clip(MaterialTheme.shapes.small).clickable(onClick = open).padding(4.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.67f).clip(RoundedCornerShape(4.dp))) {
            VideoSourceArtwork(title, modifier = Modifier.fillMaxSize())
            CoverTextOverlay(title = title.title)
        }
    }
}

@Composable
internal fun VideoLibraryMembershipDialog(title: VideoTitle, dismiss: () -> Unit, save: (VideoTitle) -> Unit) {
    if (title.favorite) {
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("Remove from library?") },
            text = { Text(title.title) },
            confirmButton = {
                TextButton(onClick = { save(title.copy(favorite = false, categories = emptyList())) }) {
                    Text("Remove")
                }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
        )
    } else {
        val context = LocalContext.current
        val graph = context.appGraph
        val navigator = cafe.adriel.voyager.navigator.LocalNavigator.currentOrThrow
        var duplicates by remember { mutableStateOf<List<VideoTitle>?>(null) }
        var addAnyway by rememberSaveable(title.id) { mutableStateOf(false) }
        androidx.compose.runtime.LaunchedEffect(title.id) { duplicates = graph.videoStore.duplicates(title) }
        val matches = duplicates
        if (matches == null) return
        if (matches.isNotEmpty() && !addAnyway) {
            var counts by remember { mutableStateOf(emptyMap<Long, Long>()) }
            val installed by graph.videoExtensions.installed.collectAsStateWithLifecycle()
            androidx.compose.runtime.LaunchedEffect(matches) {
                counts = matches.associate { it.id to graph.videoStore.episodes(it.id).size.toLong() }
            }
            eu.kanade.presentation.manga.DuplicateMangaDialog(
                duplicates = matches.map {
                    tachiyomi.domain.manga.model.MangaWithChapterCount(
                        it.asManga(),
                        counts[it.id] ?: 0,
                    )
                },
                onDismissRequest = dismiss,
                onConfirm = { addAnyway = true },
                dismissOnConfirm = false,
                sourceMissing = { manga -> installed.none { it.sources.any { source -> source.id == manga.source } } },
                onOpenManga = { navigator.push(VideoDetailsScreen(it.id)) },
                onMigrate = { navigator.push(VideoMigrationTargetScreen(it.id, title.id)) },
                sourceProvider = { manga ->
                    val source = installed.flatMap { it.sources }.firstOrNull { it.id == manga.source }
                    tachiyomi.domain.source.model.StubSource(
                        manga.source,
                        source?.lang.orEmpty(),
                        source?.name ?: manga.source.toString(),
                    )
                },
                coverContent = { manga, modifier ->
                    VideoArtwork(
                        matches.first {
                            it.id == manga.id
                        },
                        modifier = modifier.clip(MaterialTheme.shapes.small),
                    )
                },
                countLabel = {
                    androidx.compose.ui.res.pluralStringResource(
                        eu.kanade.tachiyomi.R.plurals.video_episode_count,
                        it,
                        it,
                    )
                },
            )
        } else {
            VideoCategoryDialog(title, dismiss, showRemoveAction = false, save = save)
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
