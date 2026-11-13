package mihon.feature.video

import eu.kanade.tachiyomi.animesource.model.AnimeUpdateStrategy
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonObject

internal const val DIRECT_VIDEO_SOURCE = -1L

@Serializable(with = VideoKindSerializer::class)
enum class VideoKind { DEFAULT, ANIME, MOVIE, ADULT }

/** Accept old libraries/backups while writing only the current four classifications. */
object VideoKindSerializer : KSerializer<VideoKind> {
    override val descriptor = PrimitiveSerialDescriptor("VideoKind", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: VideoKind) = encoder.encodeString(value.name)
    override fun deserialize(decoder: Decoder): VideoKind = when (decoder.decodeString()) {
        "ANIME" -> VideoKind.ANIME
        "MOVIE", "TV" -> VideoKind.MOVIE
        "ADULT" -> VideoKind.ADULT
        else -> VideoKind.DEFAULT
    }
}

@Serializable
data class VideoTitle(
    val id: Long = 0,
    val sourceId: Long,
    val url: String,
    val title: String,
    val cover: String? = null,
    val description: String? = null,
    val kind: VideoKind = VideoKind.DEFAULT,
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
    val customCoverVersion: Long = 0,
    val notes: String = "",
    val episodeFlags: Long = 0L,
    val parentId: Long? = null,
    val parentUrl: String? = null,
    val seasonOrder: Long = 0L,
    val contentInitialized: Boolean = false,
    val notifyOnInitialize: Boolean = false,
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
    val lastWatched: Long = 0,
    val bookmark: Boolean = false,
    val sourceOrder: Long = -1L,
    val seasonOrder: Long = 0L,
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

internal fun VideoTitle.legacyLibraryCategories(): List<String> = copy(
    categories = categories.map {
        when (it) {
            "Movies", "TV" -> "Movie/Series"
            else -> it
        }
    },
).libraryCategories()

internal fun VideoTitle.libraryCategories(): List<String> = categories.filter {
    it.isNotBlank()
}.distinct().let { values ->
    values.filterNot { it == "Default" }.ifEmpty { values }
}.ifEmpty {
    listOf(
        when (kind) {
            VideoKind.DEFAULT -> "Default"
            VideoKind.ANIME -> "Anime"
            VideoKind.MOVIE -> "Movie/Series"
            VideoKind.ADULT -> "18+"
        },
    )
}

data class VideoHistoryEntry(val title: VideoTitle, val episode: VideoEpisode, val episodeCount: Int = 0)

data class VideoStatistics(
    val titles: Int = 0,
    val episodes: Int = 0,
    val watched: Int = 0,
    val watchedMillis: Long = 0,
    val completedTitles: Int = 0,
)

private val seasonPattern =
    Regex("""\b(?:season\s*|s)(\d+(?:\.\d+)?)\b|\bs(\d+)e\d+|\b(\d+)x\d+""", RegexOption.IGNORE_CASE)
private val episodePattern =
    Regex(
        """\b(?:episodes?\s*|eps?\.?\s*)(\d+(?:\.\d+)?)\b|\bs\d+e(\d+(?:\.\d+)?)\b|\b\d+x(\d+(?:\.\d+)?)\b""",
        RegexOption.IGNORE_CASE,
    )

private fun Regex.numberIn(name: String): Double? = find(name)?.groupValues?.drop(1)
    ?.firstNotNullOfOrNull { it.toDoubleOrNull() }

internal fun orderedVideoSeasons(seasons: List<VideoTitle>): List<VideoTitle> = if (seasons.any {
        it.seasonOrder > 0
    }
) {
    seasons.sortedBy { it.seasonOrder }
} else {
    videoSeasonsInWatchingOrder(seasons)
}

/** Only reorder a source list by season number when every row has an unambiguous number. */
internal fun videoSeasonsInWatchingOrder(seasons: List<VideoTitle>): List<VideoTitle> {
    val numbers = seasons.map {
        it.seasonNumber.takeIf { number -> number >= 0 } ?: seasonPattern.numberIn(it.title)
            ?: Regex("""\bpart\s*(\d+(?:\.\d+)?)\b""", RegexOption.IGNORE_CASE).numberIn(it.title)
    }
    val ordered = if (numbers.all { it != null } && numbers.distinct().size == numbers.size) {
        seasons.zip(numbers).sortedBy { it.second }.map { it.first }
    } else {
        seasons
    }
    return ordered.mapIndexed { index, season -> season.copy(seasonOrder = index.toLong() + 1) }
}

/** Source and stored identity establish ownership; shared names and artwork are never identities. */
internal fun videoSeasonBelongsTo(parent: VideoTitle, season: VideoTitle): Boolean =
    parent.sourceId == season.sourceId && parent.url != season.url &&
        (season.parentId == null || season.parentId == parent.id || season.parentUrl == parent.url)

internal fun videoSeasonNeedsNumber(parent: VideoTitle, season: VideoTitle, seasons: List<VideoTitle>): Boolean =
    season.title.isBlank() || season.title.equals(parent.title, true) ||
        seasons.count { it.title.equals(season.title, true) } > 1

internal fun orderedVideoEpisodes(episodes: List<VideoEpisode>) = episodes.sortedWith(
    compareBy<VideoEpisode> { it.seasonOrder }
        .thenBy { seasonPattern.numberIn(it.name) ?: 0.0 }
        .thenBy {
            val namedEpisode = if (seasonPattern.numberIn(it.name) != null) episodePattern.numberIn(it.name) else null
            namedEpisode ?: it.number.takeIf { number -> number >= 0 }?.toDouble() ?: Double.MAX_VALUE
        }
        .thenBy { it.uploaded.takeIf { date -> date > 0 } ?: Long.MAX_VALUE },
)

/** Normalize providers that return oldest-first batches, retaining the provider's relative source order. */
internal fun videoEpisodesWithSourceOrder(episodes: List<VideoEpisode>): List<VideoEpisode> {
    val chronological = orderedVideoEpisodes(episodes).mapIndexed { index, episode -> episode.url to index }.toMap()
    val known = episodes.filter { it.number >= 0 || it.uploaded > 0 }
    val oldestFirst =
        known.size > 1 && chronological.getValue(known.first().url) < chronological.getValue(known.last().url)
    return episodes.mapIndexed { index, episode ->
        episode.copy(sourceOrder = (if (oldestFirst) episodes.lastIndex - index else index).toLong())
    }
}

internal fun resumeVideoEpisode(episodes: List<VideoEpisode>): VideoEpisode? {
    val ordered = orderedVideoEpisodes(episodes)
    return ordered.firstOrNull { !it.watched } ?: ordered.firstOrNull()
}

/** Chronology is independent of display filters, sorting mode, and direction. */
internal fun previousVideoEpisodes(episodes: List<VideoEpisode>, selectedId: Long): List<VideoEpisode> {
    val ordered = orderedVideoEpisodes(episodes)
    val index = ordered.indexOfFirst { it.id == selectedId }
    return if (index < 0) emptyList() else ordered.take(index)
}

internal fun adjacentVideoEpisode(episodes: List<VideoEpisode>, currentId: Long, direction: Int): VideoEpisode? {
    val ordered = orderedVideoEpisodes(episodes)
    val index = ordered.indexOfFirst { it.id == currentId }
    return if (index < 0) null else ordered.getOrNull(index + direction)
}

internal fun migrationEpisodeMatch(target: VideoEpisode, previous: List<VideoEpisode>): VideoEpisode? {
    val sameName = previous.filter { it.name.equals(target.name, true) }
    if (sameName.size == 1) return sameName.single()
    if (target.number < 0) return null
    val season = seasonPattern.numberIn(target.name)
    return previous.filter { it.number == target.number && seasonPattern.numberIn(it.name) == season }.singleOrNull()
}

/** Resume/completion migrate; actual viewing time and history stay with the episode that was played. */
internal fun migrationEpisodeProgress(target: VideoEpisode, previous: VideoEpisode): VideoEpisode =
    mergeVideoEpisode(target, previous).copy(watchedMillis = target.watchedMillis, lastWatched = target.lastWatched)
