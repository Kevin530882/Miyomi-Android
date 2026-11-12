package mihon.feature.video

internal fun videoHeroMetadata(title: VideoTitle): String = title.genre.orEmpty().split(',')
    .map { it.trim() }
    .filter { it.isNotEmpty() && it.lowercase() !in listOf("movie", "series", "tv", "tv series") }
    .take(3)
    .joinToString(" \u2022 ")
