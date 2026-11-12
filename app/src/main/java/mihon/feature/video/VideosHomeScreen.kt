package mihon.feature.video

import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import eu.kanade.presentation.components.DropdownMenu
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.main.MainActivity
import kotlinx.coroutines.delay
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Add
import mihon.icons.materialsymbols.rounded.Check
import mihon.icons.materialsymbols.rounded.Search
import mihon.icons.materialsymbols.roundedfilled.PlayArrow
import tachiyomi.presentation.core.components.material.Scaffold

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun VideosHomeScreen(onOpenLibrary: () -> Unit) {
    val context = LocalContext.current
    val noEpisodesMessage = stringResource(R.string.video_home_no_episodes)
    val browseAllLabel = stringResource(R.string.video_home_browse_all)
    val graph = context.appGraph
    val navigator = LocalNavigator.currentOrThrow
    val scope = rememberCoroutineScope()
    val state by graph.videoHome.state.collectAsStateWithLifecycle()
    val library by graph.videoStore.library.collectAsStateWithLifecycle(emptyList())
    val history by graph.videoStore.history.collectAsStateWithLifecycle(emptyList())
    val continuing = remember(history) { continueWatching(history) }
    val savedScroll = rememberSaveableStateHolder()
    var playing by remember { mutableStateOf<String?>(null) }
    var libraryTitle by remember { mutableStateOf<VideoTitle?>(null) }
    fun open(title: VideoTitle, play: Boolean) {
        if (playing != null) return
        scope.launchUiAction(context) {
            playing = title.url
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
                    val episode =
                        history.firstOrNull {
                            it.title.id == saved.id && it.episode.position > 0 && !it.episode.watched
                        }?.episode
                            ?: resumeVideoEpisode(episodes)
                            ?: error(noEpisodesMessage)
                    context.startActivity(VideoPlayerActivity.intent(context, episode.id))
                }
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
    libraryTitle?.let { current ->
        VideoLibraryMembershipDialog(current, { libraryTitle = null }) { updated ->
            scope.launchUiAction(context) {
                graph.videoStore.save(updated)
                libraryTitle = null
            }
        }
    }
    Surface(color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val heroMaxHeight = maxHeight * 0.6f
            Scaffold(topBar = {
                Column {
                    Row(
                        Modifier.background(MaterialTheme.colorScheme.background).statusBarsPadding()
                            .padding(horizontal = VideoHomePadding, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.video_home_title),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(enabled = state.selected != null, onClick = {
                            state.selected?.let { navigator.push(VideoSourceScreen(it.id, startWithSearch = true)) }
                        }) {
                            Icon(MaterialSymbols.Rounded.Search, stringResource(R.string.video_search_source))
                        }
                        IconButton(onClick = onOpenLibrary) {
                            Icon(
                                rememberAnimatedVectorPainter(
                                    AnimatedImageVector.animatedVectorResource(R.drawable.animated_library),
                                    false,
                                ),
                                stringResource(R.string.video_home_my_list),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Box(Modifier.padding(horizontal = VideoHomePadding).padding(bottom = 12.dp)) {
                        SourceSelector(state, graph.videoHome::select)
                    }
                }
            }) { padding ->
                savedScroll.SaveableStateProvider(state.selected?.key ?: "no-source") {
                    val listState = rememberLazyListState()
                    val heroVisible by remember {
                        derivedStateOf { listState.layoutInfo.visibleItemsInfo.any { it.key == "hero" } }
                    }
                    val atGridEnd by remember {
                        derivedStateOf {
                            listState.layoutInfo.visibleItemsInfo.lastOrNull()?.key ==
                                "browse-more"
                        }
                    }
                    LaunchedEffect(atGridEnd, state.feed.browsePage) {
                        if (atGridEnd && state.feed.browseError == null) graph.videoHome.loadMore()
                    }
                    PullToRefreshBox(
                        isRefreshing = state.feed.loading && state.feed.featured != null,
                        onRefresh = graph.videoHome::refresh,
                        modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                bottom =
                                padding.calculateBottomPadding() + 28.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(24.dp),
                        ) {
                            val initialLoading =
                                state.initializing || (state.feed.loading && state.feed.heroTitles.isEmpty())
                            if (initialLoading || state.feed.heroTitles.isNotEmpty()) {
                                item(key = "hero") {
                                    VideoHero(
                                        state.feed.heroTitles,
                                        initialLoading,
                                        heroVisible,
                                        playing,
                                        history,
                                        library,
                                        heroMaxHeight,
                                        { open(it, true) },
                                        { open(it, false) },
                                        { title ->
                                            scope.launchUiAction(context) {
                                                libraryTitle = graph.videoStore.find(title.sourceId, title.url)
                                                    ?: graph.videoStore.save(title)
                                            }
                                        },
                                    )
                                }
                            }
                            if (continuing.isNotEmpty()) {
                                item(key = "continue-watching") {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        VideoSectionHeading(stringResource(R.string.video_home_continue_watching)) {
                                            navigator.push(ComicHistoryScreen)
                                        }
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = VideoHomePadding),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            items(continuing, key = { it.title.id }) { entry ->
                                                VideoHomePoster(
                                                    entry.title,
                                                    Modifier.width(VideoHomePosterWidth),
                                                    entry.episode,
                                                    showEpisodeNumber =
                                                    !(entry.title.kind == VideoKind.MOVIE && entry.episodeCount == 1) &&
                                                        entry.title.genre?.contains("Movie", ignoreCase = true) != true,
                                                ) {
                                                    context.startActivity(
                                                        VideoPlayerActivity.intent(context, entry.episode.id),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (library.isNotEmpty()) {
                                item(key = "my-library") {
                                    VideoRail(
                                        stringResource(R.string.video_library_title),
                                        library,
                                        seeAll = onOpenLibrary,
                                    ) {
                                        open(it, false)
                                    }
                                }
                            }
                            if (initialLoading) {
                                items(2, key = { "rail-loading:$it" }) { VideoRailSkeleton() }
                            } else {
                                state.feed.rails.filter { it.kind != VideoHomeRailKind.GENRE }.forEach { rail ->
                                    val heroUrls = state.feed.heroTitles.map { it.url }.toSet()
                                    val titles = if (rail.kind ==
                                        VideoHomeRailKind.POPULAR
                                    ) {
                                        rail.titles.filterNot { it.url in heroUrls }
                                    } else {
                                        rail.titles
                                    }
                                    if (titles.isNotEmpty()) {
                                        item(key = rail.key) {
                                            val label = stringResource(
                                                if (rail.kind ==
                                                    VideoHomeRailKind.POPULAR
                                                ) {
                                                    R.string.video_home_popular
                                                } else {
                                                    R.string.video_home_recently_added
                                                },
                                            )
                                            VideoRail(label, titles, seeAll = {
                                                state.selected?.let {
                                                    navigator.push(
                                                        VideoSourceScreen(
                                                            it.id,
                                                            startWithLatest =
                                                            rail.kind == VideoHomeRailKind.LATEST,
                                                            categoryLabel = label,
                                                        ),
                                                    )
                                                }
                                            }) { open(it, false) }
                                        }
                                    }
                                }
                            }
                            if (!initialLoading &&
                                (state.feed.errors.isNotEmpty() || state.sourceError != null)
                            ) {
                                item(key = "retry") {
                                    Column(Modifier.padding(horizontal = VideoHomePadding)) {
                                        Text(
                                            (state.feed.errors + listOfNotNull(state.sourceError)).joinToString("\n"),
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                        TextButton(onClick = graph.videoHome::refresh) {
                                            Text(stringResource(R.string.video_home_retry))
                                        }
                                    }
                                }
                            }
                            if (!initialLoading && state.selected == null) {
                                item(key = "no-source") {
                                    Column(Modifier.padding(horizontal = VideoHomePadding)) {
                                        Text(
                                            stringResource(R.string.video_home_add_sources),
                                            style = MaterialTheme.typography.titleLarge,
                                        )
                                        Text(stringResource(R.string.video_home_source_help))
                                        TextButton(onClick = {
                                            scope.launchUiAction(context) {
                                                HomeScreen.openTab(HomeScreen.Tab.Browse())
                                            }
                                        }) { Text(stringResource(R.string.video_home_browse_extensions)) }
                                    }
                                }
                            }
                            if (initialLoading || state.feed.seeAll.isNotEmpty()) {
                                item(key = "browse-header") {
                                    VideoSectionHeading(stringResource(R.string.video_home_browse_all)) {
                                        state.selected?.let {
                                            navigator.push(
                                                VideoSourceScreen(
                                                    it.id,
                                                    categoryLabel = browseAllLabel,
                                                ),
                                            )
                                        }
                                    }
                                }
                                if (initialLoading) {
                                    items(2, key = { "grid-loading:$it" }) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(horizontal = VideoHomePadding),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            repeat(3) {
                                                VideoShimmer(Modifier.weight(1f).aspectRatio(VIDEO_HOME_POSTER_RATIO))
                                            }
                                        }
                                    }
                                } else {
                                    items(state.feed.seeAll.chunked(3), key = { "grid:${it.first().url}" }) { row ->
                                        Row(
                                            Modifier.fillMaxWidth().padding(horizontal = VideoHomePadding),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            row.forEach { title ->
                                                VideoHomePoster(title, Modifier.weight(1f)) { open(title, false) }
                                            }
                                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                                        }
                                    }
                                }
                                if (state.feed.browseHasNext) {
                                    item(key = "browse-more") {
                                        Box(
                                            Modifier.fillMaxWidth().height(48.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (state.feed.browseError !=
                                                null
                                            ) {
                                                TextButton(onClick = graph.videoHome::loadMore) {
                                                    Text(stringResource(R.string.video_home_retry))
                                                }
                                            } else {
                                                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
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
private fun VideoHero(
    titles: List<VideoTitle>,
    loading: Boolean,
    active: Boolean,
    playing: String?,
    history: List<VideoHistoryEntry>,
    library: List<VideoTitle>,
    heightLimit: Dp,
    play: (VideoTitle) -> Unit,
    details: (VideoTitle) -> Unit,
    toggleLibrary: (VideoTitle) -> Unit,
) {
    val repository = LocalContext.current.appGraph.videoHome
    val metadata by repository.details.collectAsStateWithLifecycle()
    val pager = rememberPagerState { if (loading) 1 else titles.size }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val navigator = LocalNavigator.currentOrThrow
    val tab = LocalTabNavigator.current.current
    val visible = active && lifecycle == Lifecycle.State.RESUMED && navigator.lastItem == HomeScreen && tab == VideosTab
    var touching by remember { mutableStateOf(false) }
    LaunchedEffect(visible, touching, loading, titles.map { "${it.sourceId}:${it.url}" }) {
        // Do not key on isScrollInProgress: our own animation changes it and cancels itself.
        if (visible && !loading && !touching) {
            autoAdvanceVideoHero(
                pageCount = { pager.pageCount },
                currentPage = { pager.settledPage },
                scrolling = { pager.isScrollInProgress },
                advance = { pager.animateScrollToPage(it) },
            )
        }
    }
    LaunchedEffect(visible, pager.settledPage, titles, loading) {
        if (visible && !loading &&
            titles.isNotEmpty()
        ) {
            repository.loadDetails(titles[pager.settledPage.coerceAtMost(titles.lastIndex)])
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cardWidth = minOf(maxWidth - (VideoHomePadding + 8.dp) * 2, 420.dp, heightLimit * 3f / 4f)
        val cardHeight = cardWidth * 4f / 3f
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HorizontalPager(
                state = pager,
                modifier = Modifier.width(cardWidth).height(cardHeight).clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            touching = true
                            try {
                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                } while (event.changes.any { it.pressed })
                            } finally {
                                touching = false
                            }
                        }
                    },
                pageSpacing = 16.dp,
                userScrollEnabled = !loading,
            ) { page ->
                val surface = MaterialTheme.colorScheme.surface
                if (loading) {
                    VideoShimmer(Modifier.fillMaxSize())
                } else {
                    val original = titles[page]
                    val title = metadata["${original.sourceId}:${original.url}"] ?: original
                    val inLibrary = library.any { it.sourceId == title.sourceId && it.url == title.url }
                    Box(
                        Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(surface)
                            .clickable(enabled = playing == null) { details(original) },
                    ) {
                        VideoArtwork(
                            title,
                            modifier = Modifier.fillMaxSize(),
                            showLoading = true,
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter,
                        )
                        Box(
                            Modifier.fillMaxSize().background(
                                Brush.verticalGradient(
                                    0f to surface.copy(alpha = 0f),
                                    0.65f to surface.copy(alpha = 0f),
                                    0.82f to surface.copy(alpha = 0.92f),
                                    1f to surface,
                                ),
                            ),
                        )
                        Column(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                title.title,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    shadow = androidx.compose.ui.graphics.Shadow(color = surface, blurRadius = 8f),
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val info = videoHeroMetadata(title)
                            if (info.isNotBlank()) {
                                Text(
                                    info,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val resume = history.any {
                                it.title.sourceId == title.sourceId && it.title.url == title.url &&
                                    it.episode.position > 0 && !it.episode.watched
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { play(original) },
                                    enabled = playing == null,
                                    modifier = Modifier.weight(1f).height(48.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                ) {
                                    Icon(MaterialSymbols.RoundedFilled.PlayArrow, null, Modifier.size(20.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        stringResource(
                                            if (resume) R.string.video_home_resume else R.string.video_home_play,
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                FilledTonalButton(
                                    onClick = { toggleLibrary(original) },
                                    enabled = playing == null,
                                    modifier = Modifier.weight(1f).height(48.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                ) {
                                    Icon(
                                        if (inLibrary) MaterialSymbols.Rounded.Check else MaterialSymbols.Rounded.Add,
                                        null,
                                        Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        stringResource(R.string.video_home_my_list),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                repeat(if (loading) 5 else titles.size) { index ->
                    Box(
                        Modifier.padding(3.dp).size(6.dp).clip(CircleShape).background(
                            if (!loading && index == pager.currentPage) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        ),
                    )
                }
            }
        }
    }
}
