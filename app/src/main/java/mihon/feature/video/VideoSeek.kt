package mihon.feature.video

internal object VideoSeek {
    const val BACK_MS = 10_000L
    const val FORWARD_MS = 10_000L

    fun target(position: Long, duration: Long, backwards: Boolean): Long {
        val target = (position + if (backwards) -BACK_MS else FORWARD_MS).coerceAtLeast(0)
        return if (duration >= 0) target.coerceAtMost(duration) else target
    }

    fun scrub(position: Long, duration: Long, distance: Float, width: Int): Long {
        if (duration <= 0 || width <= 0) return position
        // One screen width represents two minutes, or the whole video when shorter.
        val offset = (distance / width * minOf(duration, 120_000L)).toLong()
        return (position + offset).coerceIn(0, duration)
    }
}
