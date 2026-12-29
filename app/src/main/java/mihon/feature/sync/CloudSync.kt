package mihon.feature.sync

import android.content.Context
import android.util.AtomicFile
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import mihon.app.di.appGraph
import mihon.feature.video.VideoEpisode
import mihon.feature.video.VideoStore
import mihon.feature.video.VideoTitle
import mihon.feature.video.libraryCategories
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.time.Instant

@Inject
@SingleIn(AppScope::class)
class CloudSync(
    private val context: Context,
    private val network: NetworkHelper,
    private val videos: VideoStore,
    private val mangas: MangaRepository,
    private val chapters: ChapterRepository,
) {
    private val lock = Mutex()
    private val json = syncJson
    private val stateFile = AtomicFile(File(context.filesDir, "cloud-sync-state.json"))
    val preferences = context.getSharedPreferences("cloud_sync", Context.MODE_PRIVATE)
    private val device = preferences.getString("device", null) ?: UUID.randomUUID().toString().also {
        preferences.edit().putString("device", it).commit()
    }

    fun configure(endpoint: String, writeKey: String, enabled: Boolean) {
        val validEndpoint = endpoint.matches(Regex("https://script\\.google\\.com/macros/s/[A-Za-z0-9_-]+/exec"))
        require(endpoint.isEmpty() || validEndpoint) {
            "Enter the deployed Apps Script /exec URL"
        }
        require(!enabled || (endpoint.isNotBlank() && writeKey.isNotBlank())) {
            "Set the bridge URL and write key first"
        }
        preferences.edit()
            .putString("endpoint", endpoint)
            .putString("write_key", writeKey)
            .putBoolean("enabled", enabled)
            .commit()
        val manager = WorkManager.getInstance(context)
        if (enabled) {
            val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val work = PeriodicWorkRequestBuilder<CloudSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            manager.enqueueUniquePeriodicWork("miyomi-cloud-sync", ExistingPeriodicWorkPolicy.UPDATE, work)
            enqueue()
        } else {
            manager.cancelUniqueWork("miyomi-cloud-sync")
            manager.cancelUniqueWork("miyomi-cloud-sync-now")
        }
    }

    fun enqueue() {
        if (!preferences.getBoolean("enabled", false)) return
        WorkManager.getInstance(context).enqueueUniqueWork(
            "miyomi-cloud-sync-now",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<CloudSyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
        )
    }

    private fun load(): SyncLocalState {
        val backupExists = File(stateFile.baseFile.path + ".bak").exists()
        if (!stateFile.baseFile.exists() && !backupExists) return SyncLocalState()
        return stateFile.openRead().use {
            json.decodeFromString<SyncLocalState>(it.readBytes().toString(Charsets.UTF_8))
        }
    }

    private fun persist(state: SyncLocalState) {
        val output = stateFile.startWrite()
        try {
            output.write(json.encodeToString(state).toByteArray())
            stateFile.finishWrite(output)
        } catch (e: Exception) {
            stateFile.failWrite(output)
            throw e
        }
    }

    suspend fun sync() = lock.withLock {
        withContext(Dispatchers.IO) {
            val endpoint = preferences.getString("endpoint", "").orEmpty()
            val key = preferences.getString("write_key", "").orEmpty()
            require(endpoint.isNotBlank() && key.isNotBlank()) { "Configure the Google Drive bridge first" }
            var state = load()
            state = captureSyncChanges(state, snapshot(state), device)
            persist(state) // Retain offline edits even if the request fails.
            val body = buildJsonObject {
                put("folderId", FOLDER_ID)
                put("key", key)
                put("document", json.encodeToJsonElement(SyncDocument(records = state.records)))
            }.toString()
            require(body.toByteArray().size <= MAX_BYTES) { "Sync data exceeds 10 MiB" }
            val request = Request.Builder().url(
                endpoint,
            ).post(body.toRequestBody("application/json".toMediaType())).build()
            val client = network.client.newBuilder().callTimeout(60, TimeUnit.SECONDS).build()
            val remote = client.newCall(request).execute().use {
                check(it.isSuccessful) { "Sync bridge returned HTTP ${it.code}" }
                val text = it.body.source().let { source ->
                    val buffer = okio.Buffer()
                    while (buffer.size <= MAX_BYTES && source.read(buffer, 8192) != -1L) { /* bounded read */ }
                    require(buffer.size <= MAX_BYTES) { "Sync response exceeds 10 MiB" }
                    buffer.readUtf8()
                }
                val response = json.parseToJsonElement(text).jsonObject
                check(response["ok"]?.jsonPrimitive?.booleanOrNull == true) {
                    response["error"]?.jsonPrimitive?.content ?: "Invalid sync response"
                }
                json.decodeFromJsonElement<SyncDocument>(response.getValue("document"))
            }
            require(remote.version == 1) { "Unsupported sync format" }
            validate(remote)
            // Capture edits made while the request was running before accepting remote changes.
            val afterRequest = snapshot(state)
            state = captureSyncChanges(
                state.copy(records = mergeSyncRecords(state.records, remote.records)),
                afterRequest,
                device,
            )
            val merged = mergeSyncRecords(state.records, remote.records)
            persist(state.copy(records = merged))
            applyRecords(merged, afterRequest)
            val applied = snapshot(state.copy(records = merged))
            val expected = applied.toMutableMap()
            merged.filter { it.key.field != "metadata" && it.key in applied }.forEach { expected[it.key] = it.value }
            val baseline = SyncLocalState(merged, expected.map { (k, v) -> SyncRecord(k, v, 0, "") })
            // A reader/player may still be writing while remote progress is applied. Keep those edits pending.
            persist(captureSyncChanges(baseline, applied, device))
            preferences.edit().putLong("last_sync", System.currentTimeMillis()).remove("error").apply()
        }
    }

    private fun validate(document: SyncDocument) {
        require(document.records.size <= 100_000) { "Too many sync records" }
        document.records.forEach {
            require(it.key.kind in listOf("video", "comic") && it.key.sourceId.toLongOrNull() != null)
            require(it.revision in 0..9_007_199_254_740_000 && it.device.length <= 128)
            val allowed = listOf("metadata", "inLibrary", "watched", "read", "position", "duration", "bookmark", "page")
            require(it.key.field in allowed)
            require(it.key.url.isNotBlank() && it.device.isNotBlank())
            when (it.key.field) {
                "metadata" -> require(it.value is JsonObject)
                "inLibrary", "watched", "read", "bookmark" -> require(
                    (it.value as? JsonPrimitive)?.booleanOrNull != null,
                )
                else -> require((it.value as? JsonPrimitive)?.longOrNull?.let { value -> value >= 0 } == true)
            }
        }
    }

    private suspend fun snapshot(state: SyncLocalState): Map<SyncKey, JsonElement> = buildMap {
        val favorites = videos.favorites()
        val videoTitles = (favorites + favorites.flatMap { videos.seasons(it.id) }).distinctBy { it.id }
        for (title in videoTitles) {
            fun field(name: String, value: JsonElement, unit: String = "") {
                put(SyncKey("video", title.sourceId.toString(), title.url, unit, name), value)
            }
            field(
                "metadata",
                buildJsonObject {
                    put("title", title.title)
                    put("cover", title.cover)
                    put("parentUrl", title.parentUrl)
                    put("fetchType", title.fetchType.name)
                    put("seasonNumber", title.seasonNumber.toString())
                    put("seasonOrder", title.seasonOrder.toString())
                    put("description", title.description)
                    put("author", title.author)
                    put("genre", title.genre)
                    put("categories", JsonArray(title.libraryCategories().map(::JsonPrimitive)))
                },
            )
            field("inLibrary", JsonPrimitive(title.favorite))
            videos.episodes(title.id).filter { it.titleId == title.id }.forEach { ep ->
                field(
                    "metadata",
                    buildJsonObject {
                        put("name", ep.name)
                        put("number", ep.number.toString())
                    },
                    ep.url,
                )
                field("watched", JsonPrimitive(ep.watched), ep.url)
                field("position", JsonPrimitive(ep.position), ep.url)
                field("duration", JsonPrimitive(ep.duration), ep.url)
                field("bookmark", JsonPrimitive(ep.bookmark), ep.url)
            }
        }
        for (manga in mangas.getFavorites()) {
            fun field(name: String, value: JsonElement, unit: String = "") {
                put(SyncKey("comic", manga.source.toString(), manga.url, unit, name), value)
            }
            field(
                "metadata",
                buildJsonObject {
                    put("title", manga.title)
                    put("cover", manga.thumbnailUrl)
                },
            )
            field("inLibrary", JsonPrimitive(true))
            chapters.getChapterByMangaId(manga.id).forEach { ch ->
                field(
                    "metadata",
                    buildJsonObject {
                        put("name", ch.name)
                        put("number", ch.chapterNumber.toString())
                    },
                    ch.url,
                )
                field("read", JsonPrimitive(ch.read), ch.url)
                field("page", JsonPrimitive(ch.lastPageRead), ch.url)
                field("bookmark", JsonPrimitive(ch.bookmark), ch.url)
            }
        }
        // Membership removals are explicit; missing progress never deletes the other device's data.
        state.observed.filter { it.key.field == "inLibrary" && it.key.unitUrl.isEmpty() }.forEach {
            if (it.key !in this) put(it.key, JsonPrimitive(false))
        }
    }

    private suspend fun applyRecords(records: List<SyncRecord>, baseline: Map<SyncKey, JsonElement>) {
        val groups = records.groupBy { Triple(it.key.kind, it.key.sourceId, it.key.url) }
        // Parents precede their seasons.
        val ordered = groups.entries.sortedBy { (_, values) ->
            val metadata = values.firstOrNull { it.key.unitUrl.isEmpty() && it.key.field == "metadata" }
            metadata?.value?.jsonObject?.get("parentUrl")?.jsonPrimitive?.contentOrNull != null
        }
        for ((identity, fields) in ordered) {
            if (fields.all { baseline[it.key] == it.value }) continue
            val (kind, source, url) = identity
            val titleFields = fields.filter { it.key.unitUrl.isEmpty() }.associate { it.key.field to it.value }
            val metadata = titleFields["metadata"] as? JsonObject ?: continue
            val member = titleFields["inLibrary"]?.jsonPrimitive?.booleanOrNull ?: false
            val units = fields.filter { it.key.unitUrl.isNotEmpty() }.groupBy { it.key.unitUrl }
            if (kind == "video") {
                val existing = videos.find(source.toLong(), url)
                val parentUrl = metadata["parentUrl"]?.jsonPrimitive?.contentOrNull
                if (existing == null && !member && parentUrl == null) continue
                val parent = parentUrl?.let { videos.find(source.toLong(), it) }
                val original = existing ?: VideoTitle(
                    sourceId = source.toLong(),
                    url = url,
                    title = metadata.text("title"),
                )
                val title = videos.saveCloudTitle(
                    original.copy(
                        title = metadata.text("title"),
                        cover = metadata["cover"]?.jsonPrimitive?.contentOrNull,
                        favorite = member,
                        parentId = parent?.id ?: existing?.parentId,
                        parentUrl = parentUrl,
                        fetchType = if (metadata["fetchType"]?.jsonPrimitive?.contentOrNull == "Seasons") {
                            eu.kanade.tachiyomi.animesource.model.FetchType.Seasons
                        } else {
                            original.fetchType
                        },
                        seasonNumber = metadata["seasonNumber"]?.jsonPrimitive?.doubleOrNull ?: original.seasonNumber,
                        seasonOrder = metadata["seasonOrder"]?.jsonPrimitive?.longOrNull ?: original.seasonOrder,
                        description = metadata["description"]?.jsonPrimitive?.contentOrNull ?: original.description,
                        author = metadata["author"]?.jsonPrimitive?.contentOrNull ?: original.author,
                        genre = metadata["genre"]?.jsonPrimitive?.contentOrNull ?: original.genre,
                        categories =
                        (metadata["categories"] as? JsonArray)?.map { it.jsonPrimitive.content }
                            ?: existing?.categories.orEmpty(),
                    ),
                    baseline[SyncKey(kind, source, url, field = "inLibrary")]?.jsonPrimitive?.booleanOrNull ?: false,
                )
                val episodes = units.mapNotNull { (unitUrl, values) ->
                    val data = values.associate { it.key.field to it.value }
                    val meta = data["metadata"] as? JsonObject ?: return@mapNotNull null
                    VideoEpisode(
                        titleId = title.id,
                        url = unitUrl,
                        name = meta.text("name"),
                        number =
                        meta["number"]?.jsonPrimitive?.floatOrNull ?: -1f,
                    )
                }
                videos.syncEpisodes(title.id, episodes)
                for (episode in videos.episodes(title.id).filter { it.titleId == title.id }) {
                    val values = units[episode.url]?.associate { it.key.field to it.value } ?: continue
                    fun incoming(field: String, current: JsonPrimitive): JsonPrimitive {
                        val before = baseline[SyncKey(kind, source, url, episode.url, field)]
                        return selectSyncValue(before, current, values[field]).jsonPrimitive
                    }
                    videos.applyCloudProgress(
                        episode,
                        incoming("position", JsonPrimitive(episode.position)).longOrNull ?: episode.position,
                        incoming("duration", JsonPrimitive(episode.duration)).longOrNull ?: episode.duration,
                        incoming("watched", JsonPrimitive(episode.watched)).booleanOrNull ?: episode.watched,
                        incoming("bookmark", JsonPrimitive(episode.bookmark)).booleanOrNull ?: episode.bookmark,
                    )
                }
            } else {
                val existing = mangas.getMangaByUrlAndSourceId(url, source.toLong())
                if (existing == null && !member) continue
                val manga = existing ?: mangas.insertNetworkManga(
                    listOf(
                        Manga.create().copy(
                            source = source.toLong(),
                            url = url,
                            title = metadata.text("title"),
                            thumbnailUrl = metadata["cover"]?.jsonPrimitive?.contentOrNull,
                        ),
                    ),
                ).first()
                val beforeMembership = baseline[SyncKey(kind, source, url, field = "inLibrary")]
                if ((beforeMembership == null && !manga.favorite) ||
                    beforeMembership == JsonPrimitive(manga.favorite)
                ) {
                    mangas.updateMembershipIfUnchanged(
                        manga,
                        MangaUpdate(manga.id) {
                            favoriteAt = if (member) {
                                manga.favoriteAt ?: Instant.fromEpochMilliseconds(System.currentTimeMillis())
                            } else {
                                null
                            }
                        },
                    )
                }
                val existingChapters = chapters.getChapterByMangaId(manga.id).associateBy { it.url }
                val added = units.mapNotNull { (unitUrl, values) ->
                    if (unitUrl in existingChapters) return@mapNotNull null
                    val meta =
                        values.firstOrNull { it.key.field == "metadata" }?.value as? JsonObject
                            ?: return@mapNotNull null
                    Chapter.create().copy(
                        mangaId = manga.id,
                        url = unitUrl,
                        name = meta.text("name"),
                        chapterNumber =
                        meta["number"]?.jsonPrimitive?.doubleOrNull ?: -1.0,
                    )
                }
                if (added.isNotEmpty()) chapters.updateFromRemote(emptyList(), added, emptyList())
                chapters.getChapterByMangaId(manga.id).forEach { ch ->
                    val values = units[ch.url]?.associate { it.key.field to it.value } ?: return@forEach
                    fun incoming(field: String, current: JsonPrimitive): JsonPrimitive {
                        val before = baseline[SyncKey(kind, source, url, ch.url, field)]
                        return selectSyncValue(before, current, values[field]).jsonPrimitive
                    }
                    chapters.updateProgressIfUnchanged(
                        ch,
                        ChapterUpdate(ch.id) {
                            read = incoming("read", JsonPrimitive(ch.read)).booleanOrNull ?: ch.read
                            bookmark = incoming("bookmark", JsonPrimitive(ch.bookmark)).booleanOrNull ?: ch.bookmark
                            lastPageRead = incoming("page", JsonPrimitive(ch.lastPageRead)).intOrNull ?: ch.lastPageRead
                        },
                    )
                }
            }
        }
    }

    companion object {
        const val FOLDER_ID = "1Xg5qxdQY5geaeTL7FJdGgTg7CSZdCLR6"
        private const val MAX_BYTES = 10 * 1024 * 1024
    }
}

private fun JsonObject.text(key: String) = get(key)?.jsonPrimitive?.contentOrNull.orEmpty()

class CloudSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sync = applicationContext.appGraph.cloudSync
        if (!sync.preferences.getBoolean("enabled", false)) return Result.success()
        return try {
            sync.sync()
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            sync.preferences.edit().putString("error", e.message ?: "Sync failed").apply()
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}
