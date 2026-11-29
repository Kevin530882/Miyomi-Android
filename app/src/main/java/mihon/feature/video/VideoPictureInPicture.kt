package mihon.feature.video

/** Pure transition decisions shared by the Activity and its JVM tests. */
internal object VideoPictureInPicture {
    enum class StopAction { RETAIN, PAUSE, CLOSE }

    fun aspectRatio(width: Int, height: Int, pixelRatio: Float): Pair<Int, Int> {
        val ratio = if (width > 0 && height > 0 && pixelRatio.isFinite() && pixelRatio > 0f) {
            width.toDouble() * pixelRatio / height
        } else {
            16.0 / 9.0
        }
        return (ratio.coerceIn(1.0 / 2.39, 2.39) * 1000).toInt().coerceIn(419, 2390) to 1000
    }

    fun mayApplyLandscape(inPip: Boolean, enteringPip: Boolean, finishing: Boolean): Boolean =
        !inPip && !enteringPip && !finishing

    fun stopAction(
        inPip: Boolean,
        enteringPip: Boolean,
        changingConfigurations: Boolean,
        finishing: Boolean,
        interactive: Boolean,
        locked: Boolean,
    ): StopAction = when {
        changingConfigurations -> StopAction.RETAIN
        finishing -> StopAction.CLOSE
        enteringPip -> StopAction.RETAIN
        inPip && interactive && !locked -> StopAction.CLOSE
        inPip -> StopAction.RETAIN
        else -> StopAction.PAUSE
    }

    fun closeOnDestroy(finishing: Boolean, changingConfigurations: Boolean): Boolean =
        finishing && !changingConfigurations
}
