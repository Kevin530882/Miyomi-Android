package mihon.feature.video

/** A missing category must never silently widen a category request to the whole library. */
sealed interface VideoLibraryUpdateScope {
    data object All : VideoLibraryUpdateScope

    data class Category(val name: String) : VideoLibraryUpdateScope {
        init {
            require(name.isNotBlank())
        }
    }

    fun includes(title: VideoTitle): Boolean = when (this) {
        All -> true
        is Category -> name in title.libraryCategories()
    }
}

data class VideoLibraryUpdateProgress(val current: Int, val total: Int, val title: VideoTitle?)

data class VideoLibraryUpdateResult(val errors: List<String>, val updates: List<VideoUpdate>)

internal class VideoLibraryUpdateAlreadyRunning : IllegalStateException()
