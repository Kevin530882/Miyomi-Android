package mihon.feature.video

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import mihon.feature.extensions.unwrapExtensionApk
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExtensionZipTest {
    @TempDir lateinit var directory: File

    private fun archive(entries: Map<String, ByteArray>): File = File(directory, "download.part").also { file ->
        ZipOutputStream(file.outputStream()).use { output ->
            entries.forEach { (name, bytes) ->
                output.putNextEntry(ZipEntry(name))
                output.write(bytes)
                output.closeEntry()
            }
        }
    }

    @Test fun `ZIP wrapper extracts one APK into the staging file without trusting entry paths`() {
        val file = archive(mapOf("../../extension.apk" to "compiled apk".toByteArray()))
        unwrapExtensionApk(file, "https://example.org/package.ZIP?token=test")
        file.readText() shouldBe "compiled apk"
        File(directory.parentFile, "extension.apk").exists() shouldBe false
    }

    @Test fun `ZIP with multiple extension packages is rejected without changing the download`() {
        val file = archive(mapOf("one.apk" to byteArrayOf(1), "two.apk" to byteArrayOf(2)))
        val original = file.readBytes()
        shouldThrow<IllegalArgumentException> { unwrapExtensionApk(file, "https://example.org/package.zip") }
        file.readBytes() shouldBe original
    }

    @Test fun `expanded ZIP payload obeys the extension size limit`() {
        val file = archive(mapOf("extension.apk" to ByteArray(32)))
        shouldThrow<IllegalArgumentException> { unwrapExtensionApk(file, "https://example.org/package.zip", 16) }
        File(directory, "download.part.unpacked").exists() shouldBe false
    }

    @Test fun `raw compiled ZIP remains intact for detached signature validation`() {
        val file = archive(mapOf("classes.dex" to byteArrayOf(100, 101, 120, 10)))
        val original = file.readBytes()
        unwrapExtensionApk(file, "https://example.org/package.zip")
        file.readBytes() shouldBe original
    }
}
