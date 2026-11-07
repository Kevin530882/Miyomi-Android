package mihon.feature.video

internal object VideoSeek {
    const val BACK_MS = 5_000L
    const val FORWARD_MS = 15_000L

    fun target(position: Long, duration: Long, backwards: Boolean): Long {
        val target = (position + if (backwards) -BACK_MS else FORWARD_MS).coerceAtLeast(0)
        return if (duration >= 0) target.coerceAtMost(duration) else target
    }
}
