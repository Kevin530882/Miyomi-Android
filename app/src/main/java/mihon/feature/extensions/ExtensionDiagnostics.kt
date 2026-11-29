package mihon.feature.extensions

import android.content.Context
import android.util.Log
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File

/** Opt in on a release build with: adb shell setprop log.tag.MiyomiExt DEBUG. */
internal object ExtensionDiagnostics {
    const val TAG = "MiyomiExt"

    fun debug(message: () -> String) {
        if (BuildConfig.DEBUG || Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, message())
    }

    fun failure(expected: String, actual: String?) {
        Log.w(TAG, "APK identity rejected: expected=$expected actual=$actual")
    }

    fun installFailure(pkg: String, error: Throwable) {
        Log.w(TAG, "Install failed: pkg=$pkg cause=${error.javaClass.simpleName}")
    }

    /** Preserve exception types and stack frames while removing source-controlled private values. */
    fun loadFailure(pkg: String, error: Throwable): String {
        val cause = generateSequence(error) { it.cause }.last()
        fun redact(value: String) = value
            .replace(Regex("https?://[^\\s]+"), "<URL>")
            .replace(Regex("[\\w.%+-]+@[\\w.-]+\\.[A-Za-z]{2,}"), "<email>")
            .replace(Regex("(?i)(authorization|cookie|token|password)[=:][^\\r\\n]*"), "$1=<redacted>")
            .replace(Regex("(?i)(?:[a-z]:\\\\|/storage/|/data/user/)[^\\r\\n]*"), "<path>")
        Log.e(TAG, "Extension load failed: $pkg")
        redact(error.stackTraceToString()).lineSequence().forEach { Log.e(TAG, it) }
        return "${cause.javaClass.name}: ${redact(cause.message.orEmpty().lineSequence().firstOrNull().orEmpty())}"
    }

    fun url(value: String): String = value.toHttpUrlOrNull()?.newBuilder()
        ?.username("")?.password("")?.query(null)?.fragment(null)?.build()?.toString() ?: "<invalid URL>"

    fun downloaded(file: File, directory: File) = debug {
        val header = file.inputStream().use { input ->
            ByteArray(8).let { bytes ->
                val count = input.read(bytes).coerceAtLeast(0)
                bytes.take(count).joinToString("") { "%02x".format(it) }
            }
        }
        "Downloaded: path=<app>/${directory.name}/${file.name} name=${file.name} size=${file.length()} header=$header"
    }
}

/** Network listings always use the ordinary APK pipeline, even when their bytes start with PK. */
internal fun isCompiledExtensionImport(localFile: File?): Boolean =
    localFile?.extension?.lowercase() in setOf("jar", "dex", "zip")

internal fun verifyRepositoryFile(
    file: File,
    extension: eu.kanade.tachiyomi.extension.model.Extension.Available,
    context: Context,
) {
    extension.size?.let { require(file.length() == it) { context.getString(R.string.extension_size_mismatch) } }
    extension.sha256?.let {
        require(packageSha256(file).equals(it, true)) { context.getString(R.string.extension_checksum_mismatch) }
    }
}
