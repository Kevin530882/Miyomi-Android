package mihon.feature.video

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import eu.kanade.tachiyomi.util.system.setForegroundSafely
import eu.kanade.tachiyomi.util.system.toast
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import mihon.app.di.appGraph
import tachiyomi.i18n.MR
import java.util.concurrent.TimeUnit

class VideoLibraryUpdateWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    private val notifier = VideoLibraryUpdateNotifier(context, id)

    override suspend fun doWork(): Result {
        // Earlier scheduled requests have no custom tags or input. Only tagged manual requests require a scope.
        val automatic = TAG_MANUAL !in tags
        if (automatic && WORK_NAME_RUN !in tags) {
            // Cancel applies to this one-time run, leaving the periodic trigger scheduled for the next interval.
            return if (enqueue(applicationContext, VideoLibraryUpdateScope.All, manual = false)) {
                Result.success()
            } else {
                Result.retry()
            }
        }
        val scope = decodeScope(inputData, automatic) ?: return Result.failure()
        var started = false
        try {
            val result = applicationContext.appGraph.videoLibrary.update(
                scope,
                onStarted = {
                    started = true
                    setForegroundSafely()
                },
                onProgress = notifier::progress,
            )
            notifier.complete(result)
            if (automatic) applicationContext.appGraph.videoTracking.syncPending()
            // Like Comics, surface individual source errors without repeatedly re-running successful titles.
            return Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: VideoLibraryUpdateAlreadyRunning) {
            return if (automatic) Result.retry() else Result.failure()
        } catch (e: Exception) {
            notifier.complete(VideoLibraryUpdateResult(listOfNotNull(e.message), emptyList()))
            return Result.failure()
        } finally {
            if (started) notifier.cancelProgress()
        }
    }

    override suspend fun getForegroundInfo() = ForegroundInfo(
        VideoLibraryUpdateNotifier.PROGRESS_ID,
        notifier.progressNotification(),
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
    )

    companion object {
        private const val TAG = "VideoLibraryUpdate"
        private const val WORK_NAME_AUTO = "video_library_updates"
        private const val TAG_MANUAL = "VideoLibraryUpdate-manual"
        private const val WORK_NAME_RUN = "VideoLibraryUpdate-run"
        private const val KEY_SCOPE = "scope"
        private const val KEY_CATEGORY = "category"
        private val startLock = Mutex()

        internal fun encodeScope(scope: VideoLibraryUpdateScope): Data = when (scope) {
            VideoLibraryUpdateScope.All -> workDataOf(KEY_SCOPE to "all")
            is VideoLibraryUpdateScope.Category -> workDataOf(KEY_SCOPE to "category", KEY_CATEGORY to scope.name)
        }

        internal fun decodeScope(data: Data, automatic: Boolean = false): VideoLibraryUpdateScope? = if (automatic) {
            VideoLibraryUpdateScope.All
        } else {
            when (data.getString(KEY_SCOPE)) {
                "all" -> VideoLibraryUpdateScope.All
                "category" -> data.getString(KEY_CATEGORY)?.takeIf { it.isNotBlank() }
                    ?.let(VideoLibraryUpdateScope::Category)
                else -> null
            }
        }

        suspend fun startNow(context: Context, scope: VideoLibraryUpdateScope): Boolean =
            enqueue(context, scope, manual = true)

        private suspend fun enqueue(
            context: Context,
            scope: VideoLibraryUpdateScope,
            manual: Boolean,
        ): Boolean = startLock.withLock {
            val manager = context.workManager
            val pending = manager.getWorkInfosByTagFlow(TAG).first().any {
                WORK_NAME_RUN in it.tags && !it.state.isFinished
            }
            if (pending || context.appGraph.videoLibrary.isUpdating.value) {
                if (manual) context.toast(MR.strings.update_already_running)
                return@withLock false
            }
            val request = OneTimeWorkRequestBuilder<VideoLibraryUpdateWorker>()
                .addTag(TAG).addTag(WORK_NAME_RUN)
                .addTag(if (manual) TAG_MANUAL else WORK_NAME_AUTO)
                .setInputData(encodeScope(scope))
                .apply {
                    if (!manual) {
                        setConstraints(
                            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
                        )
                    }
                }.build()
            manager.enqueueUniqueWork(WORK_NAME_RUN, ExistingWorkPolicy.KEEP, request).await()
            if (manual) context.toast(MR.strings.updating_library)
            true
        }

        fun schedule(context: Context) {
            context.workManager.enqueueUniquePeriodicWork(
                WORK_NAME_AUTO,
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<VideoLibraryUpdateWorker>(12, TimeUnit.HOURS)
                    .addTag(TAG).addTag(WORK_NAME_AUTO)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build(),
            )
        }
    }
}
