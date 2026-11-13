package mihon.feature.extensions

import android.content.Context
import eu.kanade.tachiyomi.extension.model.Extension

internal fun Context.stageExtensionOrigin(extension: Extension.Available) {
    getSharedPreferences("extension_origins", Context.MODE_PRIVATE).edit()
        .putString("pending:${extension.pkgName}", extension.store.indexUrl)
        .putLong("version:${extension.pkgName}", extension.versionCode).apply()
}

internal fun Context.confirmExtensionOrigin(extension: Extension.Installed) {
    val prefs = getSharedPreferences("extension_origins", Context.MODE_PRIVATE)
    if (prefs.getLong("version:${extension.pkgName}", -1) != extension.versionCode) return
    val url = prefs.getString("pending:${extension.pkgName}", null) ?: return
    prefs.edit().putString(extension.pkgName, url).remove("pending:${extension.pkgName}")
        .remove("version:${extension.pkgName}").apply()
}

internal fun Context.extensionOrigin(pkg: String): String? =
    getSharedPreferences("extension_origins", Context.MODE_PRIVATE).getString(pkg, null)
