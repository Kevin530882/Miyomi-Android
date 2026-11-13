package mihon.feature.video

internal data class VideoDescription(val prose: String, val details: List<Pair<String?, String>>)

internal fun parseVideoDescription(raw: String?): VideoDescription {
    val prose = mutableListOf<String>()
    val details = mutableListOf<Pair<String?, String>>()
    raw.orEmpty().lines().forEach { line ->
        val parts = line.split(" | ")
        parts.forEach { part ->
            val clean = part.replace("*", "").replace('|', ' ').trim()
            val label = Regex("""^([\p{L}][\p{L}\p{N} ()/._-]{0,38}):\s*(.*)$""").matchEntire(clean)
            when {
                clean.isBlank() -> Unit
                Regex("""^[\u2605\u2b50]+\s*\d+(?:\.\d+)?(?:\s*/\s*10)?$""").matches(clean) -> Unit
                label != null -> details += label.groupValues[1] to label.groupValues[2]
                parts.size > 1 || details.isNotEmpty() -> details += null to clean
                else -> prose += clean
            }
        }
    }
    return VideoDescription(prose.joinToString("\n"), details)
}

internal fun VideoTitle.asManga() = tachiyomi.domain.manga.model.Manga.create().copy(
    id = id, source = sourceId, url = url, title = title, author = author, artist = artist,
    description = description, genre = genre?.split(',')?.map { it.trim() }, status = status.toLong(),
    thumbnailUrl = cover, favoriteAt = if (favorite) tachiyomi.domain.manga.model.Manga.UNKNOWN_FAVORITE_AT else null,
    initialized = initialized, notes = notes, chapterFlags = episodeFlags,
)

// The old studio subtitle was a library classification, including titles saved before kind was set.
internal fun VideoTitle.classificationKind(): VideoKind = if (kind != VideoKind.DEFAULT) {
    kind
} else {
    when {
        "Anime" in libraryCategories() -> VideoKind.ANIME
        "Movie/Series" in libraryCategories() -> VideoKind.MOVIE
        "18+" in libraryCategories() -> VideoKind.ADULT
        else -> VideoKind.DEFAULT
    }
}
