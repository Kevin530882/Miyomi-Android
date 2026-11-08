package eu.kanade.tachiyomi.data.backup

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionKind
import eu.kanade.tachiyomi.data.backup.models.BackupInstalledExtension
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import mihon.feature.video.VideoExtensionManager
import java.io.File
import java.security.MessageDigest

/** Packages are restored privately, retaining normal repository/signature trust checks. */
@Inject
class InstalledExtensionBackup(
    private val context: Context,
    private val comics: ExtensionManager,
    private val videos: VideoExtensionManager,
) {
    suspend fun create(writer: BackupWriter): List<BackupInstalledExtension> = withContext(Dispatchers.IO) {
        videos.loadInstalled()
        val comicSources = comics.loadedExtensionsFlow.first().associate { ext ->
            ext.pkgName to
                ext.sources.map { it.id }
        }
        val videoSources = videos.installed.value.associate { ext -> ext.pkg to ext.sources.map { it.id } }
        packages().map { (original, path) ->
            currentCoroutineContext().ensureActive()
            val snapshot = File.createTempFile("backup-extension-", ".apk", context.cacheDir)
            try {
                require(path.length() in 1..MAX_EXTENSION_APK_BYTES) { "Invalid APK size: ${original.packageName}" }
                path.copyTo(snapshot, overwrite = true)
                val pkg = ExtensionLoader.getArchivePackageInfo(context, snapshot) ?: error("Invalid extension APK")
                require(pkg.packageName == original.packageName) { "Extension changed during backup" }
                val kind = requireNotNull(kind(pkg)) { "Not a source extension" }
                val signatures = ExtensionLoader.getSignatures(pkg).orEmpty().map { it.lowercase() }
                require(signatures.isNotEmpty()) { "Extension is not signed: ${pkg.packageName}" }
                val entry = BackupInstalledExtension(
                    kind = kind,
                    packageName = pkg.packageName,
                    versionCode = PackageInfoCompat.getLongVersionCode(pkg),
                    sha256 = extensionSha256(snapshot),
                    signatures = signatures,
                    sourceIds = (
                        if (kind ==
                            BackupExtensionKind.COMIC
                        ) {
                            comicSources
                        } else {
                            videoSources
                        }
                        )[pkg.packageName].orEmpty(),
                )
                writer.writeExtension(snapshot)
                entry
            } finally {
                snapshot.delete()
            }
        }
    }

    suspend fun restore(entry: BackupInstalledExtension, apk: File) = withContext(Dispatchers.IO) {
        val pkg = ExtensionLoader.getArchivePackageInfo(context, apk) ?: error("Invalid extension APK")
        val actual = identity(pkg)
        val existing = packages().firstOrNull { it.first.packageName == entry.packageName }?.first?.let(::identity)
        if (!validateExtensionRestore(entry, actual, extensionSha256(apk), existing)) return@withContext
        when (entry.kind) {
            BackupExtensionKind.COMIC -> ExtensionLoader.installPrivateExtensionFile(context, apk, pkg)
            BackupExtensionKind.VIDEO -> videos.restoreApk(apk, entry.packageName)
        }
    }

    suspend fun reload() {
        comics.reloadInstalled()
        videos.loadInstalled()
    }

    private fun identity(pkg: PackageInfo) = ExtensionApkIdentity(
        packageName = pkg.packageName,
        kind = requireNotNull(kind(pkg)) { "Not a source extension" },
        versionCode = PackageInfoCompat.getLongVersionCode(pkg),
        signatures = ExtensionLoader.getSignatures(pkg).orEmpty().map { it.lowercase() },
    )

    private fun kind(pkg: PackageInfo): BackupExtensionKind? = when {
        pkg.reqFeatures.orEmpty().any { it.name == "tachiyomi.animeextension" } -> BackupExtensionKind.VIDEO
        pkg.reqFeatures.orEmpty().any { it.name == "tachiyomi.extension" } -> BackupExtensionKind.COMIC
        else -> null
    }

    @Suppress("DEPRECATION")
    private fun packages(): List<Pair<PackageInfo, File>> {
        val flags =
            PackageManager.GET_CONFIGURATIONS or PackageManager.GET_META_DATA or PackageManager.GET_SIGNATURES or
                (if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0)
        val shared = context.packageManager.getInstalledPackages(flags).filter { kind(it) != null }.map {
            it to File(requireNotNull(it.applicationInfo?.sourceDir))
        }
        val private = listOf("exts", "video_extensions").flatMap { directory ->
            File(context.filesDir, directory).listFiles().orEmpty().filter {
                it.isFile && it.extension == "ext"
            }.map { file ->
                val pkg = ExtensionLoader.getArchivePackageInfo(context, file)
                    ?: error("Cannot read installed extension: ${file.name}")
                require(kind(pkg) != null) { "Invalid installed extension: ${file.name}" }
                pkg to file
            }
        }
        return (shared + private).groupBy { it.first.packageName }.values.map { candidates ->
            candidates.maxBy { PackageInfoCompat.getLongVersionCode(it.first) }
        }.sortedBy { it.first.packageName }
    }
}

internal data class ExtensionApkIdentity(
    val kind: BackupExtensionKind,
    val packageName: String,
    val versionCode: Long,
    val signatures: List<String>,
)

internal fun validateExtensionManifest(entries: List<BackupInstalledExtension>) {
    require(entries.map { it.packageName }.distinct().size == entries.size) { "Duplicate extension packages in backup" }
    entries.forEach { entry ->
        require(entry.packageName.matches(Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+"))) {
            "Invalid extension package"
        }
        require(entry.sha256.matches(Regex("[a-fA-F0-9]{64}"))) { "Invalid extension digest" }
        require(entry.signatures.isNotEmpty() && entry.signatures.all { it.matches(Regex("[a-fA-F0-9]{64}")) }) {
            "Invalid extension signing certificate"
        }
    }
}

internal fun validateExtensionRestore(
    entry: BackupInstalledExtension,
    actual: ExtensionApkIdentity,
    sha256: String,
    installed: ExtensionApkIdentity?,
): Boolean {
    validateExtensionManifest(listOf(entry))
    require(entry.sha256.equals(sha256, true)) { "Extension APK checksum mismatch" }
    require(
        entry.packageName == actual.packageName && entry.kind == actual.kind && entry.versionCode == actual.versionCode,
    ) {
        "Extension APK identity differs from backup manifest"
    }
    require(
        entry.signatures.map {
            it.lowercase()
        }.toSet() == actual.signatures.toSet(),
    ) { "Extension signing certificate mismatch" }
    if (installed != null) {
        require(installed.kind == actual.kind && actual.signatures.containsAll(installed.signatures)) {
            "Extension signing key differs from the installed extension"
        }
        if (installed.versionCode >= actual.versionCode) return false
    }
    return true
}

internal fun extensionSha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
