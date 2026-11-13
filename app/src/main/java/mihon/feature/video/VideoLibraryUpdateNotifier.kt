package mihon.feature.video

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.cancelNotification
import eu.kanade.tachiyomi.util.system.createFileInCacheDir
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.notify
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import tachiyomi.core.common.Constants
import tachiyomi.core.common.i18n.pluralStringResource
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import java.text.NumberFormat
import java.util.UUID
import mihon.icons.materialsymbols.R as MaterialSymbolsR

/** Comics' ongoing/progress/cancel lifecycle, using separate IDs for simultaneous video updates. */
internal class VideoLibraryUpdateNotifier(private val context: Context, workId: UUID) {
    private val hideContent get() = context.appGraph.securityPreferences.hideNotificationContent.get()
    private val builder = context.notificationBuilder(Notifications.CHANNEL_LIBRARY_PROGRESS) {
        setContentTitle(context.getString(R.string.video_library_screen_title))
        setSmallIcon(R.drawable.ic_miyomi_notification)
        setOngoing(true)
        setOnlyAlertOnce(true)
        addAction(
            MaterialSymbolsR.drawable.rounded_close,
            context.stringResource(MR.strings.action_cancel),
            context.workManager.createCancelPendingIntent(workId),
        )
    }
    private var lastProgress = 0L

    fun progressNotification(): Notification = builder.build()

    fun progress(progress: VideoLibraryUpdateProgress) {
        val now = SystemClock.elapsedRealtime()
        if (progress.current < progress.total && now - lastProgress < 500) return
        lastProgress = now
        val percent = NumberFormat.getPercentInstance().format(
            if (progress.total == 0) 0.0 else progress.current.toDouble() / progress.total,
        )
        builder.setContentTitle(
            context.getString(
                R.string.video_library_update_progress,
                context.stringResource(MR.strings.notification_updating_progress, percent),
            ),
        )
            .setContentText(context.getString(R.string.video_library_update_count, progress.current, progress.total))
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (hideContent) null else progress.title?.title))
            .setProgress(progress.total.coerceAtLeast(1), progress.current, progress.total == 0)
        context.notify(PROGRESS_ID, builder.build())
    }

    suspend fun complete(result: VideoLibraryUpdateResult) {
        if (result.updates.isNotEmpty()) {
            val titles = result.updates.map { it.title }.distinctBy { it.id }
            context.notify(UPDATES_ID, Notifications.CHANNEL_NEW_CHAPTERS) {
                setContentTitle(context.getString(R.string.video_library_new_episodes))
                setContentText(
                    context.getString(
                        R.string.video_library_update_summary,
                        context.resources.getQuantityString(
                            R.plurals.video_library_new_episode_count,
                            result.updates.size,
                            result.updates.size,
                        ),
                        context.resources.getQuantityString(
                            R.plurals.video_library_title_count,
                            titles.size,
                            titles.size,
                        ),
                    ),
                )
                if (!hideContent) {
                    setStyle(NotificationCompat.BigTextStyle().bigText(titles.joinToString("\n") { it.title }))
                }
                setSmallIcon(R.drawable.ic_miyomi_notification)
                setAutoCancel(true)
                setContentIntent(updatesIntent())
            }
        }
        if (result.errors.isNotEmpty()) {
            val file = withContext(Dispatchers.IO) {
                context.createFileInCacheDir("miyomi_video_update_errors.txt").apply {
                    writeText(result.errors.joinToString("\n"))
                }
            }
            context.notify(ERROR_ID, Notifications.CHANNEL_LIBRARY_ERROR) {
                setContentTitle(context.getString(R.string.video_library_update_errors))
                setContentText(context.stringResource(MR.strings.action_show_errors))
                setSmallIcon(R.drawable.ic_miyomi_notification)
                setContentIntent(NotificationReceiver.openErrorLogPendingActivity(context, file.getUriCompat(context)))
            }
        }
    }

    fun cancelProgress() = context.cancelNotification(PROGRESS_ID)

    private fun updatesIntent(): PendingIntent = PendingIntent.getActivity(
        context,
        UPDATES_ID,
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            action = Constants.SHORTCUT_UPDATES
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val PROGRESS_ID = -801
        private const val ERROR_ID = -802
        private const val UPDATES_ID = -803
    }
}
