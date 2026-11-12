package mihon.feature.video

import androidx.media3.exoplayer.offline.Download
import eu.kanade.tachiyomi.data.download.model.Download as ChapterDownload

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun videoChapterDownloadState(download: VideoDownloadState?): ChapterDownload.State = when (download?.state) {
    null -> ChapterDownload.State.NOT_DOWNLOADED
    Download.STATE_COMPLETED -> ChapterDownload.State.DOWNLOADED
    Download.STATE_FAILED -> ChapterDownload.State.ERROR
    Download.STATE_DOWNLOADING -> ChapterDownload.State.DOWNLOADING
    else -> ChapterDownload.State.QUEUE
}
