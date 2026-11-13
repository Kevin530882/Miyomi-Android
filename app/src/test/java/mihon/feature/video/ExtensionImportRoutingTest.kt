package mihon.feature.video

import io.kotest.matchers.shouldBe
import mihon.feature.extensions.isCompiledExtensionImport
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ExtensionImportRoutingTest {
    @TempDir lateinit var directory: File

    @Test
    fun `network APK and user APK never enter compiled import regardless of ZIP magic`() {
        isCompiledExtensionImport(null) shouldBe false
        val apk = File(directory, "extension.apk").apply { writeBytes(byteArrayOf(0x50, 0x4b, 3, 4)) }
        isCompiledExtensionImport(apk) shouldBe false
        listOf("jar", "dex", "zip").forEach {
            isCompiledExtensionImport(File(directory, "extension.$it")) shouldBe true
        }
    }
}
