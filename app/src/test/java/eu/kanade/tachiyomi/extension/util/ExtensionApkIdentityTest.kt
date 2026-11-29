package eu.kanade.tachiyomi.extension.util

import eu.kanade.tachiyomi.util.storage.fileProviderAuthority
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ExtensionApkIdentityTest {
    @Test
    fun `authority follows runtime id for every distribution`() {
        listOf(
            "app.miyomi",
            "app.miyomi.dev",
            "app.miyomi.foss",
            "app.miyomi.debug",
            "app.miyomi.benchmark",
            "app.mihon",
            "app.mihon.dev",
        )
            .forEach { fileProviderAuthority(it) shouldBe "$it.provider" }
    }

    @Test
    fun `matching index and APK packages are accepted without a video prefix`() {
        listOf("madarascans", "comicasura", "asurascans").forEach {
            val pkg = "eu.kanade.tachiyomi.extension.en.$it"
            verifyExtensionApkIdentity(pkg, pkg, comic = true)
        }
    }

    @Test
    fun `mismatched packages and wrong content types retain distinct errors`() {
        shouldThrow<IllegalStateException> {
            verifyExtensionApkIdentity("expected", null, comic = false)
        }.message shouldBe "Downloaded file is not a valid extension APK"
        shouldThrow<IllegalStateException> {
            verifyExtensionApkIdentity("expected", "different", comic = true)
        }.message shouldBe "Downloaded APK package mismatch: expected=expected actual=different"
        shouldThrow<IllegalStateException> {
            verifyExtensionApkIdentity("same", "same", comic = false)
        }.message shouldBe "Downloaded APK is not a Comics extension"
    }
}
