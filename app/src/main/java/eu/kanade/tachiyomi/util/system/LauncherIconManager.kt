package eu.kanade.tachiyomi.util.system

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import eu.kanade.domain.ui.model.ThemeMode
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

internal object LauncherIconManager {
    private const val LIGHT_ALIAS = "eu.kanade.tachiyomi.ui.main.LightLauncherAlias"
    private const val DARK_ALIAS = "eu.kanade.tachiyomi.ui.main.DarkLauncherAlias"

    fun isDark(mode: ThemeMode, systemIsDark: Boolean): Boolean = when (mode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> systemIsDark
    }

    fun update(context: Context, mode: ThemeMode) {
        setIcon(context.packageManager, context.packageName, isDark(mode, context.applicationContext.isNightMode()))
    }

    @Synchronized
    internal fun setIcon(manager: PackageManager, packageName: String, dark: Boolean): Boolean {
        return try {
            val lightAlias = ComponentName.createRelative(packageName, LIGHT_ALIAS)
            val darkAlias = ComponentName.createRelative(packageName, DARK_ALIAS)
            val selected = if (dark) darkAlias else lightAlias
            val inactive = if (dark) lightAlias else darkAlias
            fun enabled(component: ComponentName, manifestDefault: Boolean) =
                when (manager.getComponentEnabledSetting(component)) {
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> manifestDefault
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                    else -> false
                }

            // Enable first: if this fails, the previous launcher remains available.
            if (!enabled(selected, manifestDefault = !dark)) {
                manager.setComponentEnabledSetting(
                    selected,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
            if (enabled(inactive, manifestDefault = dark)) {
                manager.setComponentEnabledSetting(
                    inactive,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
            true
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Unable to update the Miyomi launcher icon" }
            false
        }
    }
}
