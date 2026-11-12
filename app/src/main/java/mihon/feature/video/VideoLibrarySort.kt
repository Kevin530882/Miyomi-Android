package mihon.feature.video

internal fun sortedVideoLibrary(
    entries: List<VideoLibraryEntry>,
    settings: VideoLibrarySettings,
): List<VideoLibraryEntry> {
    // Timestamp fallbacks must also be Long: compareBy's Comparable selector would box a bare 0 as Int.
    val comparator: Comparator<VideoLibraryEntry> = when (settings.sort) {
        1 -> compareBy { it.episodes.size.toLong() }
        2 -> compareBy { it.episodes.maxOfOrNull { ep -> ep.lastWatched } ?: 0L }
        3, 5 -> compareBy { it.episodes.maxOfOrNull { ep -> ep.uploaded } ?: 0L }
        4 -> compareBy { it.episodes.count { ep -> !ep.watched }.toLong() }
        6 -> compareBy { it.episodes.maxOfOrNull { ep -> ep.fetched } ?: 0L }
        7 -> compareBy { it.title.id }
        8 -> {
            val keys = entries.associate { entry ->
                entry.title.id to kotlin.random.Random(entry.title.id.hashCode() xor settings.randomSeed).nextLong()
            }
            compareBy { keys.getValue(it.title.id) }
        }
        else -> compareBy { it.title.title.lowercase() }
    }
    val stableComparator = comparator.thenBy { it.title.id }
    return entries.sortedWith(if (settings.descending) stableComparator.reversed() else stableComparator)
}
