package eu.kanade.tachiyomi.data.backup

import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionKind
import eu.kanade.tachiyomi.data.backup.models.BackupInstalledExtension
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.restore.RestoreOptions
import io.kotest.matchers.shouldBe
import kotlinx.serialization.protobuf.ProtoBuf
import okio.Buffer
import okio.buffer
import okio.sink
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException

class InstalledExtensionBackupTest {
    @TempDir lateinit var directory: File
    private val certificate = "a".repeat(64)
    private val identity =
        ExtensionApkIdentity(BackupExtensionKind.VIDEO, "test.video.example", 12, listOf(certificate))

    private fun descriptor(
        file: File,
        kind: BackupExtensionKind = BackupExtensionKind.VIDEO,
    ) = BackupInstalledExtension(
        kind,
        identity.packageName,
        identity.versionCode,
        extensionSha256(file),
        identity.signatures,
        listOf(123L),
    )

    @Test
    fun `installed APKs stream alongside the library and metadata reads omit binary content`() {
        val first = File(directory, "first.apk").apply { writeBytes(ByteArray(500_000) { (it % 251).toByte() }) }
        val second = File(directory, "second.apk").apply { writeText("second installed extension") }
        val manifest =
            listOf(
                descriptor(first),
                descriptor(second).copy(packageName = "test.comic.example", kind = BackupExtensionKind.COMIC),
            )
        val manga = BackupManga(source = 123, url = "/series", title = "Series")
        val encoded = Buffer()
        BackupWriter(encoded, ProtoBuf).apply {
            writeExtension(first)
            writeEntry(manga)
            writeExtension(second)
            writeMetadata(Backup(emptyList(), backupInstalledExtensions = manifest))
        }
        val bytes = encoded.readByteArray()
        val reader = BackupReader(Buffer().write(bytes), ProtoBuf)
        reader.nextEntry() shouldBe true
        reader.readEntry().title shouldBe manga.title
        reader.nextEntry() shouldBe false
        val metadata = reader.readMetadata()
        metadata.backupInstalledExtensions shouldBe manifest
        metadata.backupExtensionApks shouldBe emptyList()
        reader.extensionCount shouldBe 2
        val apks = BackupReader(Buffer().write(bytes), ProtoBuf)
        listOf(first, second).forEachIndexed { index, expected ->
            apks.nextExtension() shouldBe true
            val restored = File(directory, "$index-restored.apk")
            restored.sink().buffer().use { apks.readExtensionTo(it) }
            extensionSha256(restored) shouldBe extensionSha256(expected)
        }
        apks.nextExtension() shouldBe false
        val plain = ProtoBuf.decodeFromByteArray(Backup.serializer(), bytes)
        plain.backupManga.single().title shouldBe manga.title
        plain.backupExtensionApks.map { it.size } shouldBe listOf(first.length().toInt(), second.length().toInt())
    }

    @Test
    fun `old backups without installed APKs still restore normally`() {
        val bytes = ProtoBuf.encodeToByteArray(Backup.serializer(), Backup(emptyList()))
        val reader = BackupReader(Buffer().write(bytes), ProtoBuf)
        reader.nextExtension() shouldBe false
        reader.readMetadata().backupInstalledExtensions shouldBe emptyList()
        reader.extensionCount shouldBe 0
    }

    @Test
    fun `APKs with changed bytes package kind or certificate are rejected before installation`() {
        val apk = File(directory, "extension.apk").apply { writeText("signed extension fixture") }
        val entry = descriptor(apk)
        validateExtensionRestore(entry, identity, entry.sha256, null) shouldBe true
        assertThrows<IllegalArgumentException> { validateExtensionRestore(entry, identity, "b".repeat(64), null) }
        listOf(
            identity.copy(packageName = "test.other"),
            identity.copy(kind = BackupExtensionKind.COMIC),
            identity.copy(versionCode = 13),
            identity.copy(signatures = listOf("b".repeat(64))),
        ).forEach {
            assertThrows<IllegalArgumentException> { validateExtensionRestore(entry, it, entry.sha256, null) }
        }
    }

    @Test
    fun `restore retains equal or newer installed versions and rejects publisher replacement`() {
        val apk = File(directory, "extension.apk").apply { writeText("extension fixture") }
        val entry = descriptor(apk)
        validateExtensionRestore(entry, identity, entry.sha256, identity) shouldBe false
        validateExtensionRestore(entry, identity, entry.sha256, identity.copy(versionCode = 15)) shouldBe false
        validateExtensionRestore(entry, identity, entry.sha256, identity.copy(versionCode = 10)) shouldBe true
        assertThrows<IllegalArgumentException> {
            validateExtensionRestore(entry, identity, entry.sha256, identity.copy(signatures = listOf("b".repeat(64))))
        }
        assertThrows<IllegalArgumentException> { validateExtensionManifest(listOf(entry, entry)) }
    }

    @Test
    fun `truncated APK data fails both metadata scans and extraction`() {
        val apk = File(directory, "extension.apk").apply { writeText("extension fixture") }
        val buffer = Buffer()
        BackupWriter(buffer, ProtoBuf).writeExtension(apk)
        val truncated = buffer.readByteArray().dropLast(1).toByteArray()
        assertThrows<IOException> { BackupReader(Buffer().write(truncated), ProtoBuf).nextEntry() }
        val reader = BackupReader(Buffer().write(truncated), ProtoBuf)
        reader.nextExtension() shouldBe true
        assertThrows<IOException> { reader.readExtensionTo(Buffer()) }
    }

    @Test
    fun `installed extensions are enabled for old option arrays and can be explicitly excluded`() {
        BackupOptions.fromBooleanArray(BooleanArray(11)).installedExtensions shouldBe true
        RestoreOptions.fromBooleanArray(BooleanArray(6)).installedExtensions shouldBe true
        BackupOptions.fromBooleanArray(
            BackupOptions(installedExtensions = false).asBooleanArray(),
        ).installedExtensions shouldBe
            false
        RestoreOptions.fromBooleanArray(
            RestoreOptions(installedExtensions = false).asBooleanArray(),
        ).installedExtensions shouldBe
            false
    }
}
