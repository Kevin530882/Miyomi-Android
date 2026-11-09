package eu.kanade.presentation.util

import android.content.Context
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import kotlin.coroutines.cancellation.CancellationException

/** Keep an operation failure local to its action, so the screen and its other controls remain usable. */
fun CoroutineScope.launchUiAction(context: Context, action: suspend CoroutineScope.() -> Unit) = launch {
    try {
        action()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        if (e is VirtualMachineError || e is ThreadDeath) throw e
        logcat(LogPriority.ERROR, e) { "User operation failed" }
        context.toast(e.message?.takeIf { it.isNotBlank() } ?: "Unable to complete the operation. Please try again.")
    }
}
