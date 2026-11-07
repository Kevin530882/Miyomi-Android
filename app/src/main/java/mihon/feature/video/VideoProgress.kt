package mihon.feature.video

internal object VideoProgress {
    fun isWatched(position: Long, duration: Long, ended: Boolean): Boolean =
        ended || (duration > 0 && position >= duration * 0.9)
}
