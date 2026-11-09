package mihon.feature.extensions

import eu.kanade.tachiyomi.extension.model.Extension
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.util.Base64
import java.util.zip.ZipFile

/** Detached signature binds the executable and its entry points to the already trusted publisher. */
@Serializable
internal data class CompiledExtensionPackage(
    val pkg: String,
    val name: String,
    val versionCode: Long,
    val libVersion: Double,
    val entryClasses: List<String>,
    val sha256: String,
    val certificate: String,
    val signature: String,
    val signingKey: String,
    val contentWarning: Int,
    val fileName: String,
    val versionName: String = "",
) {
    fun signedDescriptor(): ByteArray = listOf(
        "Miyomi extension v1",
        pkg,
        versionCode.toString(),
        libVersion.toString(),
        entryClasses.joinToString(";"),
        sha256.lowercase(),
        contentWarning.toString(),
    ).joinToString("\n").toByteArray(Charsets.UTF_8)

    fun verify(file: File) {
        require(pkg.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))) {
            "Invalid extension package name"
        }
        require(entryClasses.isNotEmpty() && entryClasses.all { it.matches(Regex("[A-Za-z_$][A-Za-z0-9_$.]*")) }) {
            "Compiled extensions require fully qualified entryClasses in the repository index"
        }
        require(file.name == fileName && fileName.matches(Regex("[A-Za-z0-9_.-]+\\.(jar|dex|zip)"))) {
            "Invalid extension filename"
        }
        require(file.length() in 1..100L * 1024 * 1024) { "Invalid compiled extension size" }
        require(sha256.matches(Regex("[a-fA-F0-9]{64}")) && packageSha256(file).equals(sha256, true)) {
            "Extension checksum does not match repository"
        }
        val cert = CertificateFactory.getInstance(
            "X.509",
        ).generateCertificate(Base64.getDecoder().decode(certificate).inputStream())
        require(sha256Bytes(cert.encoded).equals(signingKey, true)) {
            "Extension publisher does not match trusted repository"
        }
        require(verifyPackageSignature(cert.publicKey, signedDescriptor(), Base64.getDecoder().decode(signature))) {
            "Compiled extension signature is invalid"
        }
        if (file.extension == "dex") {
            require(
                file.inputStream().use {
                    val header = ByteArray(4)
                    java.io.DataInputStream(it).readFully(header)
                    header.contentEquals(byteArrayOf(100, 101, 120, 10))
                },
            ) { "Package does not contain Android DEX bytecode" }
        } else {
            ZipFile(file).use { archive ->
                require(archive.getEntry("classes.dex") != null) {
                    "JAR/ZIP extensions must contain compiled Android classes.dex"
                }
            }
        }
    }
}

internal fun compiledPackageMetadata(extension: Extension.Available): CompiledExtensionPackage {
    require(extension.pkgName.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))) {
        "Invalid extension package name"
    }
    val format = extension.apkUrl.substringBefore('?').substringBefore('#').substringAfterLast('.').lowercase()
    require(format in setOf("jar", "dex", "zip")) { "Unsupported extension package; expected APK, JAR, DEX or ZIP" }
    val hash = requireNotNull(extension.sha256) {
        "Compiled extension requires a SHA-256 checksum and publisher signature"
    }.lowercase()
    require(hash.matches(Regex("[a-f0-9]{64}"))) { "Invalid extension checksum" }
    return CompiledExtensionPackage(
        pkg = extension.pkgName,
        name = extension.name,
        versionCode = extension.versionCode,
        libVersion = extension.libVersion,
        entryClasses = extension.entryClasses,
        sha256 = hash,
        certificate = requireNotNull(extension.signingCertificate) {
            "Compiled extension requires signingCertificate"
        },
        signature = requireNotNull(extension.packageSignature) { "Compiled extension requires packageSignature" },
        signingKey = extension.store.signingKey.lowercase(),
        contentWarning = extension.contentWarning.ordinal,
        fileName = "${extension.pkgName}-$hash.$format",
        versionName = extension.versionName,
    )
}

/** The metadata rename commits a verified read-only payload; failures leave the previous record usable. */
internal fun writeCompiledExtension(
    directory: File,
    json: Json,
    staged: File,
    metadata: CompiledExtensionPackage,
) {
    directory.mkdirs()
    val record = File(directory, "${metadata.pkg}.package.json")
    val previous = record.takeIf { it.isFile }?.let { json.decodeFromString<CompiledExtensionPackage>(it.readText()) }
    require(previous == null || previous.signingKey == metadata.signingKey) { "Extension signing key changed" }
    require(previous == null || previous.versionCode <= metadata.versionCode) { "Extension downgrades are not allowed" }
    val payload = File(directory, metadata.fileName)
    if (!payload.exists()) staged.copyTo(payload)
    val committed = File(directory, "${metadata.pkg}.metadata.part")
    try {
        metadata.verify(payload)
        check(payload.setReadOnly()) { "Cannot make extension read-only" }
        committed.writeText(json.encodeToString(metadata))
        check(committed.renameTo(record)) { "Cannot save compiled extension metadata" }
        if (previous?.fileName != metadata.fileName) previous?.let { File(directory, it.fileName).delete() }
    } catch (e: Throwable) {
        if (previous?.fileName != metadata.fileName) payload.delete()
        throw e
    } finally {
        committed.delete()
    }
}

internal fun packageSha256(file: File): String {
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

/** ZIP wrappers can carry a single ordinary signed APK without inventing a second signing format. */
internal fun unwrapExtensionApk(file: File, url: String, limit: Long = 100L * 1024 * 1024) {
    if (!url.substringBefore('?').substringBefore('#').endsWith(".zip", true)) return
    val unpacked = File(file.parentFile, "${file.name}.unpacked")
    try {
        val extracted = ZipFile(file).use { archive ->
            val apks = archive.entries().asSequence().filter {
                !it.isDirectory && it.name.endsWith(".apk", true)
            }.toList()
            require(apks.size <= 1) { "ZIP must contain a single extension APK" }
            val entry = apks.singleOrNull() ?: return@use false
            require(entry.size <= limit) { "Extension package is too large" }
            archive.getInputStream(entry).use { input ->
                unpacked.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= limit) { "Extension package is too large" }
                        output.write(buffer, 0, count)
                    }
                }
            }
            true
        }
        if (extracted) unpacked.copyTo(file, overwrite = true)
    } finally {
        unpacked.delete()
    }
}

internal fun validateCompiledReplacement(
    directory: File,
    json: Json,
    pkg: String,
    version: Long,
    signatures: List<String>,
) {
    val record = File(directory, "$pkg.package.json")
    if (!record.isFile) return
    val previous = json.decodeFromString<CompiledExtensionPackage>(record.readText())
    require(version >= previous.versionCode) { "Extension downgrades are not allowed" }
    require(previous.signingKey in signatures) { "Extension signing key changed" }
}

private fun sha256Bytes(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
    "%02x".format(it)
}

internal fun verifyPackageSignature(key: PublicKey, descriptor: ByteArray, signature: ByteArray): Boolean {
    val algorithm = when (key.algorithm) {
        "RSA" -> "SHA256withRSA"
        "EC" -> "SHA256withECDSA"
        else -> error("Unsupported extension signing algorithm")
    }
    return Signature.getInstance(algorithm).run {
        initVerify(key)
        update(descriptor)
        verify(signature)
    }
}
