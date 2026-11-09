package mihon.feature.video

import io.kotest.matchers.shouldBe
import mihon.feature.extensions.CompiledExtensionPackage
import mihon.feature.extensions.packageSha256
import mihon.feature.extensions.verifyPackageSignature
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.security.KeyPairGenerator
import java.security.Signature

class CompiledExtensionPackageTest {
    @TempDir lateinit var directory: File
    private val metadata =
        CompiledExtensionPackage(
            "example.video", "Example", 1, 17.0,
            listOf(
                "example.video.Source",
            ),
            "a".repeat(64), "", "", "b".repeat(64), 0, "example.jar",
        )

    @Test fun `publisher signature binds executable version entry classes and content rating`() {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(keys.private)
            update(metadata.signedDescriptor())
            sign()
        }
        verifyPackageSignature(keys.public, metadata.signedDescriptor(), signature) shouldBe true
        listOf(
            metadata.copy(versionCode = 2),
            metadata.copy(entryClasses = listOf("other.Source")),
            metadata.copy(sha256 = "c".repeat(64)),
            metadata.copy(pkg = "other.package"),
            metadata.copy(contentWarning = 2),
        ).forEach {
            verifyPackageSignature(keys.public, it.signedDescriptor(), signature) shouldBe false
        }
    }

    @Test fun `package digest changes when downloaded bytecode is modified`() {
        val file = File(directory, "example.dex").apply { writeText("abc") }
        packageSha256(file) shouldBe "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        file.appendText("x")
        (packageSha256(file) == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad") shouldBe false
    }
}
