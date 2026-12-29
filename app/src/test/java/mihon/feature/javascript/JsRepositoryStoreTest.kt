package mihon.feature.javascript

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Path

class JsRepositoryStoreTest {
    @TempDir
    lateinit var temporary: Path

    private val entry = JsRepository.Entry(
        "miyomi.comic.en.test", "9223372036854775807", "Test", "comic", 1, 1,
        "packages/test.json", "0".repeat(64), 1,
    )

    private fun open(): JsRepositoryStore {
        val file = temporary.resolve("repositories.json").toFile()
        return JsRepositoryStore({ file.takeIf { it.exists() }?.readText() }, { file.writeText(it) })
    }

    @Test
    fun `saved catalogue and exact source ID survive recreating the store`() {
        open().save("https://repo.example/comic/index.json", listOf(entry))
        val restored = open().repositories.value.single()
        restored.entries.single().sourceId shouldBe "9223372036854775807"
        restored.indexUrl shouldBe "https://repo.example/comic/index.json"
    }

    @Test
    fun `refresh replaces only its own catalogue and removal retains the other repository`() {
        val store = open()
        store.save("https://repo.example/comic/index.json", listOf(entry))
        store.save("https://repo.example/video/index.json", emptyList())
        store.save("https://repo.example/comic/index.json", listOf(entry.copy(versionCode = 2)))
        open().repositories.value.first { it.indexUrl.contains("comic") }.entries.single().versionCode shouldBe 2L
        store.remove("https://repo.example/comic/index.json")
        open().repositories.value.single().indexUrl shouldBe "https://repo.example/video/index.json"
    }

    @Test
    fun `failed persistence does not replace a known good catalogue`() {
        var saved: String? = null
        var fail = false
        val store = JsRepositoryStore({ saved }, { if (fail) throw IOException("disk unavailable") else saved = it })
        store.save("https://repo.example/index.json", listOf(entry))
        val original = saved
        fail = true
        shouldThrow<IOException> { store.save("https://repo.example/index.json", listOf(entry.copy(versionCode = 2))) }
        store.repositories.value.single().entries.single().versionCode shouldBe 1L
        saved shouldBe original
    }

    @Test
    fun `invalid and duplicate source IDs are rejected before persistence`() {
        val store = open()
        shouldThrow<IllegalArgumentException> { store.save("https://repo.example/index.json", listOf(entry, entry.copy(pkg = "another.pkg"))) }
        shouldThrow<IllegalArgumentException> { store.save("https://repo.example/index.json", listOf(entry.copy(sourceId = "9223372036854775808"))) }
        store.repositories.value shouldBe emptyList()
    }
}
