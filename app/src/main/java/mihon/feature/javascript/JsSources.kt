package mihon.feature.javascript

import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimeRelation
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SAnimeEpisodeUpdate
import eu.kanade.tachiyomi.animesource.model.SAnimeSeasonUpdate
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Track
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

internal fun JsonObject.text(key: String): String = get(key)?.jsonPrimitive?.contentOrNull.orEmpty()
private fun JsonObject.tracks(key: String): List<Track> = (get(key) as? JsonArray).orEmpty().map { item ->
    val row = item.jsonObject
    val url = row.text("url")
    JsHttpPolicy.requireUrl(url, allowHttp = true)
    Track(url, row.text("label").ifBlank { row.text("language") }.ifBlank { "Unknown" })
}
private fun JsonObject.number(key: String) = get(key)?.jsonPrimitive?.doubleOrNull
private fun JsonObject.genres() = (get("genres") as? JsonArray)?.joinToString(", ") { it.jsonPrimitive.content }
private fun JsonObject.statusCode() = when (text("status")) {
    "ongoing" -> 1
    "completed" -> 2
    "licensed" -> 3
    else -> 0
}
private fun JsonObject.manga() = SManga.create().also {
    it.url = text("url")
    it.title = text("title")
    it.thumbnail_url = text("coverUrl").ifBlank { null }
    it.description = text("summary")
    it.author = text("author")
    it.artist = text("artist")
    it.genre = genres()
    it.status = statusCode()
    it.initialized = true
}
private fun JsonObject.anime() = SAnime.create().also {
    it.url = text("url")
    it.title = text("title")
    it.thumbnail_url = text("coverUrl").ifBlank { null }
    it.description = text("summary")
    it.author = text("author")
    it.artist = text("artist")
    it.genre = genres()
    it.status = statusCode()
    it.initialized = true
}

internal class JsComicSource(private val pkg: JsPackage, private val host: JsPackages) : HttpSource() {
    override val id = pkg.sourceId.toLong()
    override val name = pkg.name
    override val lang = pkg.language
    override val baseUrl = pkg.baseUrl
    override val supportsLatest = true
    override val client by lazy {
        super.client.newBuilder().addInterceptor(JsTileImageInterceptor).addInterceptor(JsImageCdnInterceptor).build()
    }
    private val pageHeaders = java.util.concurrent.ConcurrentHashMap<String, Headers>()
    private suspend fun catalog(handler: String, vararg args: JsonElement) = withContext(Dispatchers.IO) {
        val result = host.call(pkg, handler, *args).jsonObject
        MangasPage(
            result.getValue("items").jsonArray.map { it.jsonObject.manga() },
            result["hasNextPage"]?.jsonPrimitive?.booleanOrNull ?: false,
        )
    }
    override suspend fun getPopularManga(page: Int) = catalog("getPopular", JsonPrimitive(page))
    override suspend fun getLatestUpdates(page: Int) = catalog("getLatest", JsonPrimitive(page))
    override suspend fun getSearchManga(
        page: Int,
        query: String,
        filters: FilterList,
    ) = catalog("search", JsonPrimitive(query), JsonPrimitive(page))
    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ) = withContext(Dispatchers.IO) {
        SMangaUpdate(
            if (fetchDetails) host.call(pkg, "getDetails", JsonPrimitive(manga.url)).jsonObject.manga() else manga,
            if (fetchChapters) {
                host.call(pkg, "getChapters", JsonPrimitive(manga.url)).jsonArray.map { value ->
                    value.jsonObject.let { dto ->
                        SChapter.create().also {
                            it.url = dto.text("url")
                            it.name = dto.text("name")
                            it.chapter_number = dto.number("number")?.toFloat() ?: -1f
                            it.scanlator = dto.text("scanlator")
                        }
                    }
                }
            } else {
                chapters
            },
        )
    }
    override suspend fun getPageList(chapter: SChapter) = getPageListWithTitle(chapter, null)

    internal suspend fun getPageListWithTitle(chapter: SChapter, mangaUrl: String?) = withContext(Dispatchers.IO) {
        val result = if (mangaUrl == null) {
            host.call(pkg, "getPages", JsonPrimitive(chapter.url))
        } else {
            host.call(pkg, "getPages", JsonPrimitive(chapter.url), JsonPrimitive(mangaUrl))
        }
        result.jsonArray.mapIndexed { index, value ->
            val rawUrl = if (value is JsonPrimitive) value.content else value.jsonObject.text("url")
            val transform = (value as? JsonObject)?.get("imageTransform")?.let {
                Json.decodeFromJsonElement<JsImageTiles>(it)
            }
            val url = if (transform ==
                null
            ) {
                rawUrl
            } else {
                rawUrl.toHttpUrl().newBuilder().fragment(transform.fragment()).build().toString()
            }
            if (value is JsonObject) {
                val headers = Headers.Builder()
                (value["headers"] as? JsonObject)?.forEach { (k, v) -> headers.add(k, v.jsonPrimitive.content) }
                pageHeaders[url] = headers.build()
            }
            Page(index, chapter.url, url)
        }
    }
    override fun imageRequest(page: Page): Request {
        val image = page.imageUrl!!.toHttpUrl()
        val transform = JsImageTiles.fromFragment(image.fragment)
        return Request.Builder().url(if (transform == null) image else image.newBuilder().fragment(null).build())
            .headers(pageHeaders[page.imageUrl] ?: headers).tag(JsImageTiles::class.java, transform).build()
    }
}

internal class JsVideoSource(private val pkg: JsPackage, private val host: JsPackages) : AnimeSource {
    override val id = pkg.sourceId.toLong()
    override val name = pkg.name
    override val lang = pkg.language
    override val supportsLatest = true
    private suspend fun catalog(handler: String, vararg args: JsonElement) = withContext(Dispatchers.IO) {
        val result = host.call(pkg, handler, *args).jsonObject
        AnimesPage(
            result.getValue("items").jsonArray.map { it.jsonObject.anime() },
            result["hasNextPage"]?.jsonPrimitive?.booleanOrNull ?: false,
        )
    }
    override suspend fun getPopularAnime(page: Int) = catalog("getPopular", JsonPrimitive(page))
    override suspend fun getLatestUpdates(page: Int) = catalog("getLatest", JsonPrimitive(page))
    override suspend fun getSearchAnime(
        page: Int,
        query: String,
        filters: AnimeFilterList,
    ) = catalog("search", JsonPrimitive(query), JsonPrimitive(page))
    override suspend fun getAnimeEpisodeUpdate(
        anime: SAnime,
        episodes: List<SEpisode>,
        fetchDetails: Boolean,
        fetchEpisodes: Boolean,
    ) = withContext(Dispatchers.IO) {
        SAnimeEpisodeUpdate(
            if (fetchDetails) host.call(pkg, "getDetails", JsonPrimitive(anime.url)).jsonObject.anime() else anime,
            if (fetchEpisodes) {
                host.call(pkg, "getEpisodes", JsonPrimitive(anime.url)).jsonArray.map { value ->
                    value.jsonObject.let { dto ->
                        SEpisode.create().also {
                            it.url = dto.text("url")
                            it.name = dto.text("name")
                            it.episode_number =
                                dto.number("number")?.toFloat() ?: -1f
                        }
                    }
                }
            } else {
                episodes
            },
        )
    }
    override suspend fun getAnimeSeasonUpdate(
        anime: SAnime,
        seasons: List<SAnime>,
        fetchDetails: Boolean,
        fetchSeasons: Boolean,
    ): SAnimeSeasonUpdate =
        error("SDK v1 sources return episodes directly")
    override suspend fun getRelatedAnimeList(anime: SAnime): List<AnimeRelation> = emptyList()

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override suspend fun getVideoList(episode: SEpisode): List<Video> = withContext(Dispatchers.IO) {
        host.call(pkg, "getStreams", JsonPrimitive(episode.url)).jsonArray.map { value ->
            val dto = value.jsonObject
            val headers = Headers.Builder()
            (dto["headers"] as? JsonObject)?.forEach { (k, v) -> headers.add(k, v.jsonPrimitive.content) }
            Video(
                videoUrl = dto.text("url"),
                videoTitle = dto.text("label").ifBlank {
                    dto.text("quality")
                },
                headers = headers.build(),
                subtitleTracks = dto.tracks("subtitles"),
                audioTracks = dto.tracks("audioTracks"),
            )
        }
    }
}
