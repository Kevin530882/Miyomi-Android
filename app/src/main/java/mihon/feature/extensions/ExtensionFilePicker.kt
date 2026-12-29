package mihon.feature.extensions

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.pm.PackageInfoCompat
import eu.kanade.presentation.util.launchUiAction
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.extension.util.ExtensionInstaller
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import java.io.File

/** The picker only stages bytes. Both media types retain their existing installer and trust checks. */
@Composable
fun rememberExtensionFilePicker(
    video: Boolean,
    onInstalled: () -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            context.toast("File selection cancelled")
        } else {
            scope.launchUiAction(context) {
                val staged = try {
                    withContext(Dispatchers.IO) {
                        val name =
                            context.contentResolver.query(
                                uri,
                                arrayOf(OpenableColumns.DISPLAY_NAME),
                                null,
                                null,
                                null,
                            )?.use { cursor ->
                                if (cursor.moveToFirst()) cursor.getString(0) else null
                            } ?: error("Cannot read the selected file name")
                        val format = name.substringAfterLast('.', "").lowercase()
                        require(format in setOf("jar", "dex", "zip", "apk")) {
                            "Unsupported file type. Choose a JAR, DEX, ZIP or APK extension."
                        }
                        val file = File.createTempFile("extension-import-", ".$format", context.cacheDir)
                        try {
                            val input =
                                context.contentResolver.openInputStream(uri)
                                    ?: error("Cannot read the selected extension file")
                            input.use { source ->
                                file.outputStream().use { output ->
                                    val buffer = ByteArray(8192)
                                    var size = 0L
                                    while (true) {
                                        val count = source.read(buffer)
                                        if (count < 0) break
                                        size += count
                                        require(size <= 100L * 1024 * 1024) { "Extension file exceeds 100 MB" }
                                        output.write(buffer, 0, count)
                                    }
                                }
                            }
                            require(file.length() > 0) { "The selected extension file is empty" }
                            file
                        } catch (e: Throwable) {
                            file.delete()
                            throw e
                        }
                    }
                } catch (e: SecurityException) {
                    error("Cannot read this file. Grant access in the file picker and try again.")
                } catch (e: java.io.IOException) {
                    error("Cannot read this file. Choose a readable extension file and try again.")
                }
                try {
                    val graph = context.appGraph
                    val listings = if (video) {
                        graph.videoExtensions.available.value
                    } else {
                        graph.extensionManager.availableExtensionsFlow.value
                    }
                    val listing = withContext(Dispatchers.IO) {
                        val hash = packageSha256(staged)
                        val compiled = listings.firstOrNull { it.sha256.equals(hash, true) }
                        if (compiled != null) return@withContext compiled
                        unwrapExtensionApk(staged, staged.name)
                        val pkg = ExtensionLoader.getArchivePackageInfo(context, staged)
                        listings.firstOrNull {
                            it.pkgName == pkg?.packageName &&
                                it.versionCode == pkg.let { info -> PackageInfoCompat.getLongVersionCode(info) }
                        }
                    }
                        ?: error(
                            "No matching trusted metadata. Add the publisher's repository " +
                                "and refresh Extensions, then retry.",
                        )
                    if (video) {
                        graph.videoExtensions.install(listing, staged)
                    } else {
                        val installer = graph.extensionInstaller
                        val step = installer.downloadAndInstall(
                            listing,
                            isUpdateForPrivatelyInstalled = true,
                            localFile = staged,
                        )
                            .first { it is InstallStep.Installed || it is InstallStep.Error }
                        if (step is InstallStep.Error) error(step.message)
                        graph.extensionManager.reloadInstalled()
                    }
                    context.toast("Extension installed")
                    onInstalled()
                } finally {
                    staged.delete()
                }
            }
        }
    }
    return { launcher.launch(arrayOf("*/*")) }
}
