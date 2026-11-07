package mihon.feature.video

import eu.kanade.tachiyomi.animesource.model.AnimeUpdateStrategy
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

internal const val DIRECT_VIDEO_SOURCE = -1L

@Serializable
enum class VideoKind { ANIME, MOVIE, TV }

@Serializable
data class VideoTitle(
    val id: Long = 0,
    val sourceId: Long,
    val url: String,
    val title: String,
    val cover: String? = null,
    val description: String? = null,
    val kind: VideoKind = VideoKind.ANIME,
    val favorite: Boolean = false,
    val status: Int = 0,
    val initialized: Boolean = false,
    val genre: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val background: String? = null,
    val fetchType: FetchType = FetchType.Episodes,
    val seasonNumber: Double = -1.0,
    val updateStrategy: AnimeUpdateStrategy = AnimeUpdateStrategy.ALWAYS_UPDATE,
    val memo: JsonObject = JsonObject(emptyMap()),
    val catalogCover: String? = null,
    val categories: List<String> = emptyList(),
) {
    // Legacy detail parsers return metadata only; url/title may be uninitialized.
    // The catalogue URL remains the identity used for episode requests and saved progress.
    fun withDetails(anime: SAnime) = copy(
        title = if (favorite) {
            title
        } else {
            try {
                anime.title.takeIf { it.isNotBlank() } ?: title
            } catch (_: UninitializedPropertyAccessException) {
                title
            }
        },
        cover = anime.thumbnail_url?.takeIf { it.isNotBlank() } ?: cover,
        catalogCover = catalogCover ?: cover,
        description = anime.description ?: description,
        status = anime.status,
        initialized = true,
        genre = anime.genre ?: genre,
        author = anime.author ?: author,
        artist = anime.artist ?: artist,
        background = anime.background_url?.takeIf { it.isNotBlank() } ?: background,
        fetchType = anime.fetch_type,
        seasonNumber = anime.season_number,
        updateStrategy = anime.update_strategy,
        memo = anime.memo,
    )

    fun toSource() = SAnime.create().also {
        it.url = url
        it.title = title
        it.thumbnail_url = cover
        it.description = description
        it.status = status
        it.initialized = initialized
        it.genre = genre
        it.author = author
        it.artist = artist
        it.background_url = background
        it.fetch_type = fetchType
        it.season_number = seasonNumber
        it.update_strategy = updateStrategy
        it.memo = memo
    }

    companion object {
        fun from(sourceId: Long, anime: SAnime) = VideoTitle(
            sourceId = sourceId, url = anime.url, title = anime.title,
            cover = anime.thumbnail_url,
            catalogCover = anime.thumbnail_url,
            description = anime.description,
            status = anime.status,
            initialized = anime.initialized,
            genre = anime.genre, author = anime.author, artist = anime.artist,
            background = anime.background_url, fetchType = anime.fetch_type,
            seasonNumber = anime.season_number, updateStrategy = anime.update_strategy, memo = anime.memo,
        )
    }
}

@Serializable
data class VideoEpisode(
    val id: Long = 0,
    val titleId: Long,
    val url: String,
    val name: String,
    val number: Float,
    val uploaded: Long = 0,
    val scanlator: String? = null,
    val filler: Boolean = false,
    val summary: String? = null,
    val preview: String? = null,
    val memo: JsonObject = JsonObject(emptyMap()),
    val position: Long = 0,
    val duration: Long = 0,
    val watchedMillis: Long = 0,
    val watched: Boolean = false,
    val fetched: Long = 0,
) {
    fun toSource() = SEpisode.create().also {
        it.url = url
        it.name = name
        it.episode_number = number
        it.date_upload = uploaded
        it.scanlator = scanlator
        it.fillermark = filler
        it.summary = summary
        it.preview_url = preview
        it.memo = memo
    }

    companion object {
        fun from(titleId: Long, episode: SEpisode) = VideoEpisode(
            titleId = titleId, url = episode.url, name = episode.name, number = episode.episode_number,
            uploaded = episode.date_upload, scanlator = episode.scanlator, filler = episode.fillermark,
            summary = episode.summary, preview = episode.preview_url, memo = episode.memo,
        )
    }
}

@Serializable
data class VideoTracking(
    val titleId: Long,
    val trackerId: Long,
    val mediaId: Long,
    val totalEpisodes: Int,
    val progress: Int = 0,
    val status: String = "watching",
    val dirty: Boolean = false,
)

data class VideoUpdate(val title: VideoTitle, val episode: VideoEpisode)

internal val videoCategories = listOf("Anime", "Movies", "TV", "18+")

internal fun VideoTitle.libraryCategories(): List<String> = categories.ifEmpty {
    listOf(
        when (kind) {
            VideoKind.ANIME -> "Anime"
            VideoKind.MOVIE -> "Movies"
            VideoKind.TV -> "TV"
        },
    )
}

private val seasonPattern =
    Regex("""\b(?:season\s*|s)(\d+(?:\.\d+)?)\b|\bs(\d+)e\d+|\b(\d+)x\d+""", RegexOption.IGNORE_CASE)
private val episodePattern =
    Regex(
        """\b(?:episodes?\s*|eps?\.?\s*)(\d+(?:\.\d+)?)\b|\bs\d+e(\d+(?:\.\d+)?)\b|\b\d+x(\d+(?:\.\d+)?)\b""",
        RegexOption.IGNORE_CASE,
    )

private fun Regex.numberIn(name: String): Double? = find(name)?.groupValues?.drop(1)
    ?.firstNotNullOfOrNull { it.toDoubleOrNull() }

internal fun orderedVideoSeasons(seasons: List<VideoTitle>) = seasons.sortedBy {
    it.seasonNumber.takeIf { number -> number >= 0 } ?: seasonPattern.numberIn(it.title) ?: Double.MAX_VALUE
}

internal fun orderedVideoEpisodes(episodes: List<VideoEpisode>) = episodes.sortedWith(
    compareBy<VideoEpisode> { seasonPattern.numberIn(it.name) ?: 0.0 }
        .thenBy {
            val namedEpisode = if (seasonPattern.numberIn(it.name) != null) episodePattern.numberIn(it.name) else null
            namedEpisode ?: it.number.takeIf { number -> number >= 0 }?.toDouble() ?: Double.MAX_VALUE
        }
        .thenBy { it.uploaded.takeIf { date -> date > 0 } ?: Long.MAX_VALUE },
)

internal fun resumeVideoEpisode(episodes: List<VideoEpisode>): VideoEpisode? {
    val ordered = orderedVideoEpisodes(episodes)
    return ordered.firstOrNull { !it.watched && it.position > 0 }
        ?: ordered.firstOrNull { !it.watched } ?: ordered.firstOrNull()
}
