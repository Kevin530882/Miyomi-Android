package mihon.feature.video

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.anilist.AnilistInterceptor
import eu.kanade.tachiyomi.data.track.myanimelist.MyAnimeListInterceptor
import eu.kanade.tachiyomi.data.track.shikimori.ShikimoriInterceptor
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.floor

data class VideoTrackSearch(val id: Long, val title: String)

/** Anime endpoints share existing OAuth sessions, never manga registration/update methods. */
@Inject
@SingleIn(AppScope::class)
class VideoTrackingClient(
    private val trackers: TrackerManager,
    private val network: NetworkHelper,
    private val store: VideoStore,
    private val json: Json,
) {
    private val syncLock = Mutex()
    fun services(): List<eu.kanade.tachiyomi.data.track.Tracker> = listOf<eu.kanade.tachiyomi.data.track.Tracker>(
        trackers.myAnimeList,
        trackers.aniList,
        trackers.shikimori,
    ).filter {
        it.isLoggedIn
    }

    private fun client(id: Long) = network.client.newBuilder().addInterceptor(
        when (id) {
            1L -> MyAnimeListInterceptor(trackers.myAnimeList)
            2L -> AnilistInterceptor(trackers.aniList, trackers.aniList.getPassword())
            4L -> ShikimoriInterceptor(trackers.shikimori)
            else -> error("Unsupported video tracker")
        },
    ).build()

    private suspend fun request(id: Long, request: Request) = client(id).newCall(request).awaitSuccess().use {
        json.parseToJsonElement(it.body.string())
    }

    private suspend fun graphql(query: String, variables: JsonObject): JsonObject {
        val body = buildJsonObject {
            put("query", query)
            put("variables", variables)
        }
        val response = request(
            2,
            Request.Builder().url("https://graphql.anilist.co")
                .post(body.toString().toRequestBody("application/json".toMediaType())).build(),
        ).jsonObject
        require(response["errors"] == null) { "AniList rejected the request: ${response["errors"]}" }
        return response.getValue("data").jsonObject
    }

    suspend fun search(service: Long, query: String): List<VideoTrackSearch> = withContext(Dispatchers.IO) {
        require(query.isNotBlank())
        when (service) {
            2L -> graphql(
                "query(\$search:String!){Page(perPage:20){media(search:\$search,type:ANIME){id title{userPreferred}}}}",
                buildJsonObject { put("search", query) },
            ).getValue("Page").jsonObject.getValue("media").jsonArray.map {
                val media = it.jsonObject
                VideoTrackSearch(
                    media.getValue("id").jsonPrimitive.long,
                    media.getValue("title").jsonObject.text("userPreferred"),
                )
            }
            1L -> {
                val url = "https://api.myanimelist.net/v2/anime".toHttpUrl().newBuilder().addQueryParameter(
                    "q",
                    query,
                ).addQueryParameter("limit", "20").build()
                request(service, Request.Builder().url(url).build()).jsonObject.getValue("data").jsonArray.map {
                    val node = it.jsonObject.getValue("node").jsonObject
                    VideoTrackSearch(node.getValue("id").jsonPrimitive.long, node.text("title"))
                }
            }
            4L -> {
                val url = "$SHIKI/animes".toHttpUrl().newBuilder().addQueryParameter(
                    "search",
                    query,
                ).addQueryParameter("limit", "20").build()
                request(service, Request.Builder().url(url).build()).jsonArray.map {
                    val media = it.jsonObject
                    VideoTrackSearch(media.getValue("id").jsonPrimitive.long, media.text("name"))
                }
            }
            else -> error("Unsupported video tracker")
        }
    }

    /** Fetch before binding and syncing, so existing remote progress is never reduced. */
    private suspend fun remote(titleId: Long, service: Long, mediaId: Long): Pair<VideoTracking, Long?> {
        require(mediaId > 0)
        return when (service) {
            2L -> {
                val media = graphql(
                    "query(\$id:Int!){Media(id:\$id,type:ANIME){episodes mediaListEntry{progress status}}}",
                    buildJsonObject { put("id", mediaId) },
                ).getValue("Media").jsonObject
                val entry = media["mediaListEntry"] as? JsonObject
                VideoTracking(
                    titleId,
                    service,
                    mediaId,
                    media.int("episodes"),
                    entry?.int("progress") ?: 0,
                    if (entry?.text("status") ==
                        "COMPLETED"
                    ) {
                        "completed"
                    } else if (entry?.text("status") ==
                        "CURRENT"
                    ) {
                        "watching"
                    } else {
                        "planned"
                    },
                ) to
                    null
            }
            1L -> {
                val media = request(
                    service,
                    Request.Builder().url(
                        "https://api.myanimelist.net/v2/anime/$mediaId?fields=num_episodes,my_list_status",
                    ).build(),
                ).jsonObject
                val entry = media["my_list_status"] as? JsonObject
                VideoTracking(
                    titleId,
                    service,
                    mediaId,
                    media.int("num_episodes"),
                    entry?.int("num_episodes_watched") ?: 0,
                    if (entry?.text("status") ==
                        "completed"
                    ) {
                        "completed"
                    } else if (entry?.text("status") ==
                        "watching"
                    ) {
                        "watching"
                    } else {
                        "planned"
                    },
                ) to
                    null
            }
            4L -> {
                val media = request(service, Request.Builder().url("$SHIKI/animes/$mediaId").build()).jsonObject
                val url = "$SHIKI/v2/user_rates".toHttpUrl().newBuilder()
                    .addQueryParameter("user_id", trackers.shikimori.getUsername())
                    .addQueryParameter(
                        "target_type",
                        "Anime",
                    ).addQueryParameter("target_id", mediaId.toString()).build()
                val entry = request(service, Request.Builder().url(url).build()).jsonArray.firstOrNull()?.jsonObject
                VideoTracking(
                    titleId,
                    service,
                    mediaId,
                    media.int("episodes"),
                    entry?.int("episodes") ?: 0,
                    if (entry?.text("status") ==
                        "completed"
                    ) {
                        "completed"
                    } else if (entry?.text("status") ==
                        "watching"
                    ) {
                        "watching"
                    } else {
                        "planned"
                    },
                ) to
                    entry?.get("id")?.jsonPrimitive?.long
            }
            else -> error("Unsupported video tracker")
        }
    }

    suspend fun bind(titleId: Long, service: Long, mediaId: Long) = withContext(Dispatchers.IO) {
        store.saveTrack(remote(titleId, service, mediaId).first)
        recordCompletion(titleId)
    }

    suspend fun recordPlayback(titleId: Long) {
        store.tracks(titleId).filter { it.status != "watching" && it.status != "completed" }.forEach {
            store.updateTrack(titleId, it.trackerId) { current ->
                if (current.status == "completed") current else current.copy(status = "watching", dirty = true)
            }
        }
    }

    suspend fun recordCompletion(titleId: Long) {
        val episodes = store.episodes(titleId)
        val progress = if (episodes.any { it.seasonOrder > 0 }) {
            orderedVideoEpisodes(episodes).takeWhile { it.watched }.size
        } else {
            episodes.filter { it.watched && it.number.isFinite() && it.number >= 1 }
                .maxOfOrNull { floor(it.number.toDouble()).toInt() } ?: return
        }
        store.tracks(titleId).forEach { track ->
            store.updateTrack(titleId, track.trackerId) { current ->
                if (progress > current.progress) current.copy(progress = progress, dirty = true) else current
            }
        }
    }

    suspend fun sync(titleId: Long): List<String> = syncLock.withLock {
        withContext(Dispatchers.IO) {
            store.tracks(titleId).filter { it.dirty }.mapNotNull { local ->
                try {
                    require(services().any { it.id == local.trackerId }) { "Tracker is not logged in" }
                    val (remote, rateId) = remote(titleId, local.trackerId, local.mediaId)
                    val progress = maxOf(local.progress, remote.progress)
                    val completed =
                        remote.status == "completed" || (remote.totalEpisodes > 0 && progress >= remote.totalEpisodes)
                    val status = if (completed) "completed" else "watching"
                    val boundedProgress = if (remote.totalEpisodes >
                        0
                    ) {
                        progress.coerceAtMost(remote.totalEpisodes)
                    } else {
                        progress
                    }
                    when (local.trackerId) {
                        2L -> graphql(
                            "mutation(\$id:Int!,\$progress:Int!,\$status:MediaListStatus!){SaveMediaListEntry(mediaId:\$id,progress:\$progress,status:\$status){id}}",
                            buildJsonObject {
                                put("id", local.mediaId)
                                put("progress", boundedProgress)
                                put("status", if (completed) "COMPLETED" else "CURRENT")
                            },
                        )
                        1L -> request(
                            1,
                            Request.Builder().url(
                                "https://api.myanimelist.net/v2/anime/${local.mediaId}/my_list_status",
                            )
                                .put(
                                    FormBody.Builder().add(
                                        "num_watched_episodes",
                                        boundedProgress.toString(),
                                    ).add("status", status).build(),
                                ).build(),
                        )
                        4L -> {
                            val body = FormBody.Builder().add(
                                "user_rate[episodes]",
                                boundedProgress.toString(),
                            ).add("user_rate[status]", status)
                            val builder = Request.Builder()
                            if (rateId == null) {
                                body.add(
                                    "user_rate[user_id]",
                                    trackers.shikimori.getUsername(),
                                ).add(
                                    "user_rate[target_id]",
                                    local.mediaId.toString(),
                                ).add("user_rate[target_type]", "Anime")
                                builder.url("$SHIKI/v2/user_rates").post(body.build())
                            } else {
                                builder.url("$SHIKI/v2/user_rates/$rateId").put(body.build())
                            }
                            request(4, builder.build())
                        }
                    }
                    // A playback write may have advanced progress while the network request was in flight.
                    store.updateTrack(titleId, local.trackerId) { latest ->
                        if (latest.mediaId != local.mediaId) {
                            latest
                        } else {
                            remote.copy(
                                progress = maxOf(latest.progress, boundedProgress),
                                status = status,
                                dirty = latest.progress > boundedProgress,
                            )
                        }
                    }
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    "${trackers.get(local.trackerId)?.name}: ${e.message}"
                }
            }
        }
    }

    suspend fun syncPending() = store.pendingTrackTitles().flatMap { sync(it) }

    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.content.orEmpty()
    private fun JsonObject.int(key: String) = this[key]?.jsonPrimitive?.intOrNull ?: 0

    companion object {
        private const val SHIKI = "https://shikimori.one/api"
    }
}
