package eu.kanade.tachiyomi.extension.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import dev.zacsweers.metro.Inject
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.extension.installer.Installer
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.await
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.isPackageInstalled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import logcat.LogPriority
import mihon.app.di.appGraph
import mihon.core.metro.AppCoroutineScope
import mihon.data.extension.service.extensionResourceUrl
import mihon.feature.extensions.CompiledComicExtensions
import mihon.feature.extensions.ExtensionDiagnostics
import mihon.feature.extensions.isCompiledExtensionImport
import mihon.feature.extensions.stageExtensionOrigin
import mihon.feature.extensions.unwrapExtensionApk
import mihon.feature.extensions.validateCompiledReplacement
import mihon.feature.extensions.verifyRepositoryFile
import okhttp3.OkHttpClient
import okhttp3.Request
import tachiyomi.core.common.util.system.logcat
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * The installer which installs, updates and uninstalls the extensions.
 *
 * @param context The application context.
 */
@Inject
class ExtensionInstaller(
    @AppCoroutineScope private val scope: CoroutineScope,
    private val context: Context,
    basePreferences: BasePreferences,
    networkHelper: NetworkHelper,
) {

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeSteps = ConcurrentHashMap<Long, MutableStateFlow<InstallStep>>()
    private val extensionInstaller = basePreferences.extensionInstaller

    private val httpClient: OkHttpClient by lazy { networkHelper.client }

    /**
     * Adds the given extension to the downloads queue and returns an observable containing its
     * step in the installation process.
     *
     * @param extension The listing to install, whose apk must be signed with its store's key.
     * @param isUpdateForPrivatelyInstalled If this is an update for a privately installed extension
     */
    fun downloadAndInstall(
        extension: Extension.Available,
        isUpdateForPrivatelyInstalled: Boolean = false,
        localFile: File? = null,
    ): Flow<InstallStep> {
        val downloadId = extension.pkgName.hashCode().toLong()
        cancelInstall(extension.pkgName)

        val step = MutableStateFlow<InstallStep>(InstallStep.Pending)
        activeSteps[downloadId] = step

        val job = scope.launch(start = CoroutineStart.LAZY) {
            val tmpFile = try {
                File.createTempFile("extension_${extension.pkgName}_", ".apk", context.cacheDir)
            } catch (e: IOException) {
                step.value = InstallStep.Error(e.message ?: "Unable to create extension download file")
                return@launch
            }
            try {
                step.value = InstallStep.Downloading
                val request = Request.Builder().url(extensionResourceUrl(extension.apkUrl)).build()
                ExtensionDiagnostics.debug {
                    "Start: name=${extension.name} pkg=${extension.pkgName} version=${extension.versionCode} " +
                        "format=${ExtensionDiagnostics.url(extension.store.indexUrl).substringAfterLast('/')} " +
                        "kind=comics " +
                        "url=${ExtensionDiagnostics.url(extension.apkUrl)} path=" +
                        (
                            if (isUpdateForPrivatelyInstalled ||
                                extensionInstaller.get() == BasePreferences.ExtensionInstaller.PRIVATE
                            ) {
                                "private"
                            } else {
                                "system:${extensionInstaller.get()}"
                            }
                            )
                }
                if (localFile != null) {
                    require(localFile.length() in 1..100L * 1024 * 1024) { "Invalid extension file size" }
                    localFile.copyTo(tmpFile, overwrite = true)
                } else {
                    httpClient.newCall(request).await().use { response ->
                        ExtensionDiagnostics.debug { "Content type: ${response.header("Content-Type")}" }
                        if (!response.isSuccessful) {
                            throw IOException(
                                "Download failed: HTTP ${response.code}",
                            )
                        }
                        // Interruptible so cancelInstall stops the body read too
                        runInterruptible {
                            response.body.byteStream().use { input ->
                                tmpFile.outputStream().use { output ->
                                    val buffer = ByteArray(8192)
                                    var total = 0L
                                    while (true) {
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        total += count
                                        require(total <= 100L * 1024 * 1024) { "Extension package is too large" }
                                        output.write(buffer, 0, count)
                                    }
                                }
                            }
                        }
                    }
                }

                // The store's index names the apk, but nothing ties what's served there to the store's key
                ExtensionDiagnostics.downloaded(tmpFile, context.cacheDir)
                verifyRepositoryFile(tmpFile, extension, context)
                val compiledImport = isCompiledExtensionImport(localFile)
                if (compiledImport) runInterruptible { unwrapExtensionApk(tmpFile, localFile!!.name) }
                val packageInfo = ExtensionLoader.getArchivePackageInfo(context, tmpFile)
                ExtensionDiagnostics.debug {
                    "Verify: expected=${extension.pkgName} actual=${packageInfo?.packageName} " +
                        "version=${packageInfo?.let { PackageInfoCompat.getLongVersionCode(it) }}"
                }
                if (packageInfo == null && compiledImport) {
                    ensureActive()
                    step.value = InstallStep.Installing
                    CompiledComicExtensions.install(context, tmpFile, extension)
                    context.stageExtensionOrigin(extension)
                    ExtensionInstallReceiver.notifyReplaced(context, extension.pkgName)
                    tmpFile.delete()
                    step.value = InstallStep.Installed
                    return@launch
                }
                val expectedPkgName = extension.pkgName.replace(Regex("-\\d+$"), "")
                if (packageInfo?.packageName != expectedPkgName) {
                    ExtensionDiagnostics.failure(expectedPkgName, packageInfo?.packageName)
                }
                verifyExtensionApkIdentity(
                    expectedPkgName,
                    packageInfo?.packageName,
                    packageInfo?.let(ExtensionLoader::isPackageAnExtension) == true,
                    {
                        context.getString(
                            eu.kanade.tachiyomi.R.string.extension_package_values,
                            expectedPkgName,
                            packageInfo?.packageName.orEmpty(),
                        )
                    },
                )
                checkNotNull(packageInfo)
                validateCompiledReplacement(
                    File(context.filesDir, "exts"),
                    context.appGraph.json,
                    packageInfo.packageName,
                    PackageInfoCompat.getLongVersionCode(packageInfo),
                    ExtensionLoader.getSignatures(packageInfo).orEmpty(),
                )
                val signatures = ExtensionLoader.getSignatures(packageInfo).orEmpty()
                val signatureMatches = signatures.any { it.equals(extension.store.signingKey, ignoreCase = true) }
                ExtensionDiagnostics.debug { "Signature: pkg=${extension.pkgName} matches=$signatureMatches" }
                check(signatureMatches) {
                    context.getString(
                        eu.kanade.tachiyomi.R.string.extension_signature_values,
                        extension.store.signingKey,
                        signatures.joinToString(),
                    )
                }

                ensureActive()
                step.value = InstallStep.Installing
                context.stageExtensionOrigin(extension)
                installApk(downloadId, tmpFile, packageInfo, isUpdateForPrivatelyInstalled)
            } catch (e: Exception) {
                if (e is CancellationException) {
                    tmpFile.delete()
                    throw e
                }
                ExtensionDiagnostics.installFailure(extension.pkgName, e)
                tmpFile.delete()
                step.value = InstallStep.Error(e.message ?: e.javaClass.simpleName)
            }
        }

        activeJobs[extension.pkgName] = job
        job.start()

        return step.asStateFlow()
            .onCompletion {
                activeJobs.remove(extension.pkgName, job)
                activeSteps.remove(downloadId, step)
                job.cancel()
            }
    }

    /**
     * Starts an intent to install the extension at the given uri.
     *
     * @param tempFile The file of the extension to install. Delete after use.
     * @param packageInfo The package info already read from [tempFile].
     * @param isUpdateForPrivatelyInstalled If this install is an update for a privately installed extension
     */
    private fun installApk(
        downloadId: Long,
        tempFile: File,
        packageInfo: PackageInfo,
        isUpdateForPrivatelyInstalled: Boolean = false,
    ) {
        if (isUpdateForPrivatelyInstalled) {
            installApkPrivately(downloadId, tempFile, packageInfo)
            return
        }

        when (val installer = extensionInstaller.get()) {
            BasePreferences.ExtensionInstaller.LEGACY -> {
                val intent = Intent(context, ExtensionInstallActivity::class.java)
                    .setDataAndType(tempFile.getUriCompat(context), APK_MIME)
                    .putExtra(EXTRA_DOWNLOAD_ID, downloadId)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)

                context.startActivity(intent)
            }

            BasePreferences.ExtensionInstaller.PRIVATE -> {
                installApkPrivately(downloadId, tempFile, packageInfo)
            }

            else -> {
                val intent = ExtensionInstallService.getIntent(
                    context,
                    downloadId,
                    tempFile.getUriCompat(context),
                    installer,
                )
                ContextCompat.startForegroundService(context, intent)
            }
        }
    }

    private fun installApkPrivately(downloadId: Long, tempFile: File, packageInfo: PackageInfo) {
        try {
            ExtensionLoader.installPrivateExtensionFile(context, tempFile, packageInfo)
            updateInstallStep(downloadId, InstallStep.Installed)
        } catch (e: Exception) {
            logcat(LogPriority.INFO, e) { "Failed to install extension privately" }
            updateInstallStep(downloadId, InstallStep.Error(e.message ?: "Private installation failed"))
        }

        tempFile.delete()
    }

    /**
     * Cancels extension install and remove from download manager and installer.
     */
    fun cancelInstall(pkgName: String) {
        activeSteps[pkgName.hashCode().toLong()]?.value = InstallStep.Idle
        activeJobs.remove(pkgName)?.cancel()
        Installer.cancelInstallQueue(pkgName.hashCode().toLong())
    }

    /**
     * Starts an intent to uninstall the extension by the given package name.
     *
     * @param pkgName The package name of the extension to uninstall
     */
    fun uninstallApk(pkgName: String) {
        CompiledComicExtensions.uninstall(context, pkgName)
        if (context.isPackageInstalled(pkgName)) {
            @Suppress("DEPRECATION")
            val intent = Intent(Intent.ACTION_UNINSTALL_PACKAGE, "package:$pkgName".toUri())
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } else {
            ExtensionLoader.uninstallPrivateExtension(context, pkgName)
            ExtensionInstallReceiver.notifyRemoved(context, pkgName)
        }
    }

    /**
     * Sets the step of the installation of an extension.
     *
     * @param downloadId The id of the download.
     * @param step New install step.
     */
    fun updateInstallStep(downloadId: Long, step: InstallStep) {
        activeSteps[downloadId]?.let { it.value = step }
    }

    companion object {
        const val APK_MIME = "application/vnd.android.package-archive"
        const val EXTRA_DOWNLOAD_ID = "ExtensionInstaller.extra.DOWNLOAD_ID"
    }
}
