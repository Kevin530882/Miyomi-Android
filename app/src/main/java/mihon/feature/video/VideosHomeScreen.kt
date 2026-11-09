package mihon.feature.video

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.main.MainActivity
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowForward
import mihon.icons.materialsymbols.rounded.Refresh
import mihon.icons.materialsymbols.rounded.Search
import mihon.icons.materialsymbols.roundedfilled.PlayArrow
import tachiyomi.presentation.core.components.material.Scaffold
import kotlin.coroutines.cancellation.CancellationException

private val DubBadge = Regex("\\bdub(?:bed)?\\b", RegexOption.IGNORE_CASE)
private val SubBadge = Regex("\\bsub(?:bed)?\\b", RegexOption.IGNORE_CASE)
private val QualityBadge = Regex("\\b(?:2160p|1080p|720p|4K|HD)\\b", RegexOption.IGNORE_CASE)
private val MovieBadge = Regex("\\bmovie\\b", RegexOption.IGNORE_CASE)

@Composable
fun VideosHomeScreen(onOpenLibrary: () -> Unit) {
    val context = LocalContext.current
    val graph = context.appGraph
    val navigator = LocalNavigator.currentOrThrow
    val scope = rememberCoroutineScope()
    val state by graph.videoHome.state.collectAsStateWithLifecycle()
    val library by graph.videoStore.library.collectAsStateWithLifecycle(emptyList())
    val savedScroll = rememberSaveableStateHolder()
    var playing by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    VideoErrorToast((state.feed.errors + listOfNotNull(state.sourceError, actionError)).firstOrNull())
    val noEpisodes = stringResource(R.string.video_home_no_episodes)
    fun open(title: VideoTitle, play: Boolean) {
        if (playing != null) return
        scope.launchUiAction(context) {
            playing = title.url
            actionError = null
            try {
                val saved = graph.videoStore.find(title.sourceId, title.url) ?: graph.videoStore.save(title)
                if (!play) {
                    navigator.push(VideoDetailsScreen(saved.id))
                } else {
                    var episodes = graph.videoStore.episodes(saved.id)
                    if (episodes.isEmpty()) {
                        val seasons = graph.videoLibrary.refresh(saved)
                        if (seasons.isNotEmpty()) {
                            navigator.push(VideoDetailsScreen(saved.id))
                            return@launchUiAction
                        }
                        episodes = graph.videoStore.episodes(saved.id)
                    }
                    val episode = resumeVideoEpisode(episodes)
                        ?: error(noEpisodes)
                    context.startActivity(VideoPlayerActivity.intent(context, episode.id))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                actionError = e.message
            } finally {
                playing = null
            }
        }
    }
    LaunchedEffect(state.initializing, state.feed.loading) {
        if (!state.initializing && !state.feed.loading) (context as? MainActivity)?.ready = true
    }
    LaunchedEffect(Unit) {
        graph.videoHome.activate()
        VideoLibraryUpdateWorker.schedule(context)
    }
    Surface(color = MaterialTheme.colorScheme.background) {
        Scaffold(topBar = {
            Column(
                Modifier.background(
                    MaterialTheme.colorScheme.background,
                ).statusBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.video_home_title),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(enabled = state.selected != null, onClick = {
                        state.selected?.let { navigator.push(VideoSourceScreen(it.id, startWithSearch = true)) }
                    }) { Icon(MaterialSymbols.Rounded.Search, stringResource(R.string.video_search_source)) }
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.primary,
                        ),
                        onClick = {
                            onOpenLibrary()
                        },
                    ) { Text(stringResource(R.string.video_home_my_list)) }
                    IconButton(
                        onClick = graph.videoHome::refresh,
                        enabled =
                        state.selected != null && !state.feed.loading,
                    ) {
                        Icon(MaterialSymbols.Rounded.Refresh, stringResource(R.string.video_home_refresh))
                    }
                }
                SourceSelector(state, graph.videoHome::select)
            }
        }) { padding ->
            savedScroll.SaveableStateProvider(state.selected?.key ?: "no-source") {
                LazyColumn(
                    state = rememberLazyListState(),
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                    contentPadding = PaddingValues(
                        top = padding.calculateTopPadding(),
                        bottom =
                        padding.calculateBottomPadding() + 28.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    if (state.initializing || (state.feed.loading && state.feed.featured == null)) {
                        item(key = "loading") { CatalogSkeleton() }
                    } else if (state.selected == null) {
                        item(key = "empty") {
                            CatalogMessage(
                                stringResource(R.string.video_home_add_sources),
                                state.sourceError ?: stringResource(R.string.video_home_source_help),
                            )
                            TextButton(modifier = Modifier.padding(horizontal = 12.dp), onClick = {
                                scope.launchUiAction(context) { HomeScreen.openTab(HomeScreen.Tab.Browse()) }
                            }) { Text(stringResource(R.string.video_home_browse_extensions)) }
                        }
                    }
                    if (state.feed.errors.isNotEmpty() || state.sourceError != null || actionError != null) {
                        item(key = "errors") {
                            TextButton(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                enabled = !state.feed.loading,
                                onClick = graph.videoHome::refresh,
                            ) {
                                Text(stringResource(R.string.video_home_retry))
                            }
                            val source = graph.videoExtensions.installed.value.flatMap { it.sources }
                                .firstOrNull { it.id == state.selected?.id }
                            if (source is eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource) {
                                TextButton(modifier = Modifier.padding(horizontal = 12.dp), onClick = {
                                    navigator.push(VideoSourceSettingsScreen(source.id))
                                }) { Text(stringResource(R.string.video_source_settings)) }
                            }
                        }
                    }
                    state.feed.featured?.let { featured ->
                        item(key = "featured") {
                            FeaturedVideo(featured, playing == featured.url, playing == null, {
                                open(featured, true)
                            }, { open(featured, false) })
                        }
                    }
                    if (state.feed.loading && state.feed.featured != null) {
                        item(key = "refreshing") {
                            Text(
                                stringResource(R.string.video_home_refreshing),
                                Modifier.padding(horizontal = 20.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (state.selected != null && !state.initializing && !state.feed.loading &&
                        state.feed.rails.isEmpty() &&
                        state.feed.errors.isEmpty()
                    ) {
                        item(key = "empty-catalog") {
                            CatalogMessage(
                                stringResource(R.string.video_home_empty_catalog),
                                stringResource(R.string.video_home_try_source),
                            )
                        }
                    }
                    item(key = "my-list") {
                        VideoRail(
                            "My Library",
                            library.filter { it.sourceId == state.selected?.id },
                            seeAll = { onOpenLibrary() },
                        ) { open(it, false) }
                    }
                    state.feed.rails.forEach { rail ->
                        item(key = rail.key) {
                            val title = when (rail.kind) {
                                VideoHomeRailKind.POPULAR -> stringResource(R.string.video_home_popular)
                                VideoHomeRailKind.LATEST -> stringResource(R.string.video_home_recently_added)
                                VideoHomeRailKind.GENRE -> rail.genre.orEmpty()
                            }
                            VideoRail(title, rail.titles, seeAll = {
                                state.selected?.let {
                                    navigator.push(
                                        VideoSourceScreen(
                                            it.id,
                                            startWithLatest = rail.kind == VideoHomeRailKind.LATEST,
                                            categoryLabel = title,
                                            genre = rail.genre,
                                        ),
                                    )
                                }
                            }) { open(it, false) }
                        }
                        if (rail.kind == VideoHomeRailKind.LATEST ||
                            (
                                rail.kind == VideoHomeRailKind.POPULAR &&
                                    state.feed.rails.none { it.kind == VideoHomeRailKind.LATEST }
                                )
                        ) {
                            item(key = "see-all") {
                                Column(
                                    Modifier.padding(horizontal = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    VideoSectionHeading("See All") {
                                        state.selected?.let {
                                            navigator.push(VideoSourceScreen(it.id, categoryLabel = "See All"))
                                        }
                                    }
                                    state.feed.seeAll.chunked(3).forEach { row ->
                                        Row(Modifier.fillMaxWidth()) {
                                            row.forEach { title ->
                                                VideoGridItem(title, Modifier.weight(1f)) { open(title, false) }
                                            }
                                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceSelector(state: VideoHomeState, select: (Long) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(state.sources) { expanded = false }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { if (state.sources.isNotEmpty()) expanded = it }) {
        OutlinedTextField(
            value = state.selected?.let { sourceLabel(it) } ?: stringResource(R.string.video_home_no_sources),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(stringResource(R.string.video_home_source)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(
                ExposedDropdownMenuAnchorType.PrimaryNotEditable,
                enabled = state.sources.isNotEmpty(),
            ),
            shape = RoundedCornerShape(10.dp),
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.primary,
                focusedLabelColor = MaterialTheme.colorScheme.primary,
                unfocusedLabelColor = MaterialTheme.colorScheme.primary,
            ),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            state.sources.forEach { source ->
                DropdownMenuItem(text = { Text(sourceLabel(source)) }, onClick = {
                    expanded = false
                    select(source.id)
                })
            }
        }
    }
}

private fun sourceLabel(source: VideoHomeSource) =
    source.name + source.language.takeIf { it.isNotBlank() }?.let { " (${it.uppercase()})" }.orEmpty()

@Composable
private fun FeaturedVideo(
    title: VideoTitle,
    playing: Boolean,
    enabled: Boolean,
    play: () -> Unit,
    details: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Box(
            Modifier.fillMaxWidth().height(minOf(maxWidth / 1.15f, 460.dp))
                .clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer),
        ) {
            VideoArtwork(title, hero = true, Modifier.fillMaxSize())
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, MaterialTheme.colorScheme.background.copy(alpha = 0.95f)),
                        startY = 100f,
                    ),
                ),
            )
            Column(
                Modifier.align(Alignment.BottomStart).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.video_home_featured),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium,
                    letterSpacing = 1.2.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    title.title,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                title.genre?.takeIf {
                    it.isNotBlank()
                }?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = play,
                        enabled = enabled || playing,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        if (playing) {
                            CircularProgressIndicator(
                                Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.background,
                            )
                        } else {
                            Icon(MaterialSymbols.RoundedFilled.PlayArrow, null)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.video_home_play), fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = details, enabled = enabled) {
                        Text(stringResource(R.string.video_home_details), color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoSectionHeading(label: String, seeAll: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = seeAll).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(MaterialSymbols.AutoMirroredRounded.ArrowForward, null, Modifier.padding(horizontal = 12.dp))
    }
}

@Composable
private fun VideoRail(label: String, titles: List<VideoTitle>, seeAll: () -> Unit, open: (VideoTitle) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        VideoSectionHeading(label, seeAll)
        LazyRow(
            state = rememberLazyListState(),
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(titles.take(10), key = { "${it.sourceId}:${it.url}" }) { title ->
                Box(
                    Modifier.width(
                        138.dp,
                    ).aspectRatio(
                        0.66f,
                    ).clip(
                        RoundedCornerShape(8.dp),
                    ).background(
                        MaterialTheme.colorScheme.surfaceContainer,
                    ).clickable(onClickLabel = stringResource(R.string.video_home_details)) {
                        open(title)
                    },
                ) {
                    VideoArtwork(title, hero = false, Modifier.fillMaxSize())
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, MaterialTheme.colorScheme.background.copy(alpha = 0.96f)),
                                startY = 140f,
                            ),
                        ),
                    )
                    Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        videoHomeBadges(title).take(2).forEach { badge ->
                            Surface(
                                shape = RoundedCornerShape(3.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ) {
                                Text(
                                    badge,
                                    Modifier.padding(horizontal = 5.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                    Text(
                        title.title,
                        Modifier.align(Alignment.BottomStart).padding(10.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

internal fun videoHomeBadges(title: VideoTitle): List<String> = buildList {
    val text = "${title.title} ${title.genre.orEmpty()}"
    if (DubBadge.containsMatchIn(text)) add("Dub")
    if (SubBadge.containsMatchIn(text)) add("Sub")
    QualityBadge.find(text)?.value?.let { add(it.uppercase()) }
    if (MovieBadge.containsMatchIn(title.genre.orEmpty())) add("Movie")
}

@Composable
private fun CatalogMessage(title: String, message: String) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun CatalogSkeleton() {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(
            Modifier.fillMaxWidth().padding(
                horizontal = 20.dp,
            ).aspectRatio(0.95f).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer),
        )
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(3) {
                Box(
                    Modifier.width(
                        138.dp,
                    ).height(
                        206.dp,
                    ).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainer),
                )
            }
        }
    }
}
