package mihon.feature.video

import android.app.Notification
import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.DefaultDownloaderFactory
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadHelper
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.offline.DownloaderFactory
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import mihon.app.di.appGraph
import mihon.core.metro.AppCoroutineScope
import okhttp3.Headers
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Serializable
internal data class OfflineTrack(val url: String, val language: String, val mime: String? = null)

@Serializable
internal data class VideoDownloadMetadata(
    val episodeId: Long,
    val sourceId: Long,
    val label: String,
    val headers: Map<String, String>,
    val audio: List<OfflineTrack> = emptyList(),
    val subtitles: List<OfflineTrack> = emptyList(),
) {
    val ids get() = listOf("$episodeId:video") + audio.indices.map { "$episodeId:audio:$it" } +
        subtitles.indices.map { "$episodeId:subtitle:$it" }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun isComplete(states: Map<String, Int?>) = ids.all { states[it] == Download.STATE_COMPLETED }
}

internal data class VideoDownloadState(val state: Int, val percent: Int, val error: String? = null)

@UnstableApi
internal class VideoDownloadPlan(
    val helper: DownloadHelper,
    val video: Video,
    val heights: List<Int>,
    val sourceId: Long,
) {
    fun release() = helper.release()
}

/** Persistent queue and non-evicting internal media storage, independent of comic auto-delete preferences. */
@UnstableApi
@Inject
@SingleIn(AppScope::class)
class VideoDownloads(
    private val context: Context,
    private val streams: VideoStreams,
    private val extensions: VideoExtensionManager,
    private val network: NetworkHelper,
    private val json: Json,
    @AppCoroutineScope private val scope: CoroutineScope,
) {
    private val database by lazy { StandaloneDatabaseProvider(context) }
    private val cache by lazy {
        SimpleCache(File(context.filesDir, "video_downloads"), NoOpCacheEvictor(), database)
    }
    private val index by lazy { DefaultDownloadIndex(database, "miyomi_video") }
    private val stateFlow = MutableStateFlow<Map<Long, VideoDownloadState>>(emptyMap())
    internal val states = stateFlow.asStateFlow()
    private var polling: Job? = null
    private val queuePreferences = context.getSharedPreferences("video_download_queue", Context.MODE_PRIVATE)
    internal val queueOrder =
        MutableStateFlow(queuePreferences.getString("order", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() })
    private val queueLock = kotlinx.coroutines.sync.Mutex()

    internal fun reorderQueue(ids: List<Long>) {
        queueOrder.value = ids.distinct()
        queuePreferences.edit().putString("order", queueOrder.value.joinToString(",")).apply()
        scheduleQueue()
    }

    private fun scheduleQueue() {
        scope.launch {
            queueLock.lock()
            try {
                val queued = withContext(Dispatchers.IO) { allDownloads() }.filter {
                    it.state != Download.STATE_COMPLETED && it.state != Download.STATE_FAILED &&
                        it.state != Download.STATE_REMOVING && it.state != Download.STATE_RESTARTING &&
                        it.stopReason != 1
                }
                val next = videoQueuePriorities(
                    queued.map { it.request.id.substringBefore(':').toLong() },
                    queueOrder.value,
                )
                queued.forEach {
                    val reason = if (it.request.id.substringBefore(':').toLong() in next) 0 else 2
                    if (it.stopReason != reason) manager.setStopReason(it.request.id, reason)
                }
            } finally {
                queueLock.unlock()
            }
        }
    }

    internal fun pauseAll(paused: Boolean) {
        if (paused) {
            DownloadService.sendPauseDownloads(context, VideoDownloadService::class.java, false)
        } else {
            states.value.filterValues { it.state != Download.STATE_COMPLETED }.keys.forEach { pause(it, false) }
            DownloadService.sendResumeDownloads(context, VideoDownloadService::class.java, false)
        }
    }

    val manager: DownloadManager by lazy {
        DownloadManager(
            context,
            index,
            DownloaderFactory { request ->
                val metadata = json.decodeFromString<VideoDownloadMetadata>(request.data.decodeToString())
                // A service restart may precede source discovery on the home screen.
                val upstream = runBlocking(Dispatchers.IO) {
                    if (metadata.sourceId != DIRECT_VIDEO_SOURCE && extensions.installed.value.isEmpty()) {
                        extensions.loadInstalled()
                    }
                    upstream(metadata.sourceId, metadata.headers)
                }
                DefaultDownloaderFactory(
                    CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(upstream),
                    Executor { it.run() },
                ).createDownloader(request)
            },
        ).apply {
            maxParallelDownloads = 2
            minRetryCount = 3
            addListener(object : DownloadManager.Listener {
                override fun onInitialized(downloadManager: DownloadManager) {
                    refreshStates()
                    scheduleQueue()
                }
                override fun onDownloadChanged(
                    downloadManager: DownloadManager,
                    download: Download,
                    finalException: Exception?,
                ) {
                    refreshStates()
                }
                override fun onDownloadRemoved(
                    downloadManager: DownloadManager,
                    download: Download,
                ) {
                    refreshStates()
                    scheduleQueue()
                }
                override fun onIdle(downloadManager: DownloadManager) = refreshStates()
            })
            resumeDownloads()
        }
    }

    private fun upstream(sourceId: Long, headers: Map<String, String>): DataSource.Factory {
        val source = extensions.installed.value.flatMap {
            it.sources
        }.firstOrNull { it.id == sourceId } as? AnimeHttpSource
        return OkHttpDataSource.Factory(source?.client ?: network.client).setDefaultRequestProperties(headers)
    }

    internal fun observe() {
        manager
        DownloadService.start(context, VideoDownloadService::class.java)
        refreshStates()
        if (polling?.isActive != true) {
            polling = scope.launch {
                while (isActive) {
                    delay(1000)
                    if (manager.currentDownloads.isNotEmpty()) refreshStates()
                }
            }
        }
    }

    private fun refreshStates() {
        scheduleQueue()
        scope.launch(Dispatchers.IO) {
            val downloads = allDownloads()
            stateFlow.value =
                downloads.groupBy { it.request.id.substringBefore(':').toLong() }.mapValues { (_, group) ->
                    val primary = group.firstOrNull { it.request.id.endsWith(":video") }
                    val meta = primary?.let {
                        json.decodeFromString<VideoDownloadMetadata>(it.request.data.decodeToString())
                    }
                    val complete = meta?.isComplete(group.associate { it.request.id to it.state }) == true
                    val active = group.firstOrNull { it.state == Download.STATE_FAILED }
                        ?: group.firstOrNull { it.state != Download.STATE_COMPLETED }
                    VideoDownloadState(
                        state = if (complete) {
                            Download.STATE_COMPLETED
                        } else if (active?.stopReason ==
                            2
                        ) {
                            Download.STATE_QUEUED
                        } else {
                            active?.state ?: Download.STATE_QUEUED
                        },
                        percent = group.map { it.percentDownloaded.coerceAtLeast(0f) }.average().toInt(),
                        error = if (group.any { it.state == Download.STATE_FAILED }) {
                            "Download failed. Retry or delete."
                        } else {
                            null
                        },
                    )
                }
        }
    }

    private fun allDownloads(): List<Download> = index.getDownloads().use { cursor ->
        buildList { while (cursor.moveToNext()) add(cursor.download) }
    }

    internal suspend fun prepare(title: VideoTitle, stream: Video): VideoDownloadPlan {
        val resolved = streams.resolve(title, stream)
        require(!resolved.usesHttpServer()) { "This source's local HTTP stream cannot be saved offline." }
        val source = extensions.installed.value.flatMap {
            it.sources
        }.firstOrNull { it.id == title.sourceId } as? AnimeHttpSource
        val headers = (source?.headers?.newBuilder() ?: Headers.Builder()).apply {
            resolved.headers?.forEach { (key, value) -> set(key, value) }
        }.build()
        val video = resolved.copy(headers = headers)
        val mime = streams.mimeType(video, source?.client ?: network.client)
        val item = MediaItem.Builder().setUri(video.videoUrl).setMimeType(mime).build()
        val helper = DownloadHelper.forMediaItem(
            context,
            item,
            DefaultRenderersFactory(context),
            upstream(title.sourceId, headers.toMap()),
        )
        try {
            suspendCancellableCoroutine { continuation ->
                helper.prepare(object : DownloadHelper.Callback {
                    override fun onPrepared(
                        helper: DownloadHelper,
                    ) {
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                    override fun onPrepareError(helper: DownloadHelper, e: IOException) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }
                })
            }
            val heights = (0 until helper.periodCount).flatMap { period ->
                helper.getTracks(period).groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { group ->
                    (0 until group.length).filter { group.isTrackSupported(it) }.map { group.getTrackFormat(it).height }
                }
            }.filter { it > 0 }.distinct().sortedDescending()
            return VideoDownloadPlan(helper, video, heights, title.sourceId)
        } catch (e: Exception) {
            helper.release()
            throw e
        }
    }

    internal fun enqueue(episode: VideoEpisode, plan: VideoDownloadPlan, height: Int?) {
        val params = DefaultTrackSelector.Parameters.Builder(context).setForceHighestSupportedBitrate(true).apply {
            if (height != null) setMinVideoSize(0, height).setMaxVideoSize(Int.MAX_VALUE, height)
        }.build()
        repeat(plan.helper.periodCount) { plan.helper.replaceTrackSelections(it, params) }
        if (plan.helper.periodCount > 0) {
            val groups = (0 until plan.helper.periodCount).flatMap { plan.helper.getTracks(it).groups }
            fun languages(type: Int) = groups.filter { it.type == type }.flatMap { group ->
                (0 until group.length).filter {
                    group.isTrackSupported(it)
                }.map { group.getTrackFormat(it).language.orEmpty() }
            }.distinct().toTypedArray()
            plan.helper.addAudioLanguagesToSelection(*languages(C.TRACK_TYPE_AUDIO))
            plan.helper.addTextLanguagesToSelection(true, *languages(C.TRACK_TYPE_TEXT))
        }
        val metadata = VideoDownloadMetadata(
            episodeId = episode.id,
            sourceId = plan.sourceId,
            label = height?.let { "${it}p" } ?: plan.video.videoTitle.ifBlank { "Source quality" },
            headers = plan.video.headers?.toMap().orEmpty(),
            audio = plan.video.audioTracks.map { OfflineTrack(it.url, it.lang) },
            subtitles = plan.video.subtitleTracks.map { OfflineTrack(it.url, it.lang, subtitleMime(it.url)) },
        )
        val data = json.encodeToString(metadata).encodeToByteArray()
        val primary = plan.helper.getDownloadRequest("${episode.id}:video", data)
        val requests = listOf(primary) + metadata.audio.mapIndexed { i, track ->
            DownloadRequest.Builder("${episode.id}:audio:$i", track.url.toUri()).setData(data).build()
        } + metadata.subtitles.mapIndexed { i, track ->
            DownloadRequest.Builder("${episode.id}:subtitle:$i", track.url.toUri()).setData(data).build()
        }
        requests.forEach { DownloadService.sendAddDownload(context, VideoDownloadService::class.java, it, false) }
        observe()
    }

    internal fun enqueueBatch(requests: List<VideoUpdate>, height: Int?) {
        scope.launch {
            requests.forEach { (title, episode) ->
                try {
                    val stream = streams.list(title, episode).firstOrNull() ?: error("Streams unavailable")
                    val plan = prepare(title, stream)
                    try {
                        enqueue(episode, plan, height)
                    } finally {
                        plan.release()
                    }
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    context.toast(
                        context.getString(
                            eu.kanade.tachiyomi.R.string.video_download_failed,
                            episode.name,
                            e.message.orEmpty(),
                        ),
                    )
                }
            }
        }
    }

    internal suspend fun retry(episodeId: Long) {
        withContext(Dispatchers.IO) { allDownloads().filter { it.request.id.startsWith("$episodeId:") } }.forEach {
            DownloadService.sendAddDownload(context, VideoDownloadService::class.java, it.request, false)
        }
    }

    internal fun pause(episodeId: Long, paused: Boolean) {
        scope.launch {
            withContext(Dispatchers.IO) { allDownloads().filter { it.request.id.startsWith("$episodeId:") } }.forEach {
                DownloadService.sendSetStopReason(
                    context,
                    VideoDownloadService::class.java,
                    it.request.id,
                    if (paused) 1 else 0,
                    false,
                )
            }
        }
    }

    internal suspend fun delete(episodeId: Long) {
        withContext(Dispatchers.IO) { allDownloads().filter { it.request.id.startsWith("$episodeId:") } }.forEach {
            DownloadService.sendRemoveDownload(context, VideoDownloadService::class.java, it.request.id, false)
        }
    }

    /** Null upstream makes a completed download physically incapable of falling back to the network. */
    internal fun offlineDataSource(): DataSource.Factory = CacheDataSource.Factory().setCache(cache)
        .setUpstreamDataSourceFactory(null).setCacheWriteDataSinkFactory(null)

    internal suspend fun offline(episodeId: Long): Pair<DownloadRequest, VideoDownloadMetadata>? = withContext(
        Dispatchers.IO,
    ) {
        val primary = index.getDownload("$episodeId:video") ?: return@withContext null
        val metadata = json.decodeFromString<VideoDownloadMetadata>(primary.request.data.decodeToString())
        if (!metadata.isComplete(metadata.ids.associateWith { index.getDownload(it)?.state })) return@withContext null
        primary.request to metadata
    }
}

internal fun subtitleMime(url: String): String = when (url.substringBefore('?').substringAfterLast('.').lowercase()) {
    "srt" -> MimeTypes.APPLICATION_SUBRIP
    "ass", "ssa" -> MimeTypes.TEXT_SSA
    else -> MimeTypes.TEXT_VTT
}

@UnstableApi
class VideoDownloadService : DownloadService(
    2041,
    DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    "video_downloads",
    R.string.video_downloads,
    0,
) {
    override fun getDownloadManager() = appGraph.videoDownloads.manager
    override fun getScheduler() = PlatformScheduler(this, 2042)
    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification =
        DownloadNotificationHelper(this, "video_downloads").buildProgressNotification(
            this,
            R.drawable.ic_miyomi_notification,
            null,
            getString(R.string.video_downloads),
            downloads,
            notMetRequirements,
        )
}
