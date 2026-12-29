package mihon.feature.javascript

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class SavedJsRepository(
    val indexUrl: String,
    val entries: List<JsRepository.Entry>,
    val name: String? = null,
)

/** The catalogue survives navigation, restarts and extension uninstallation. */
internal class JsRepositoryStore(
    private val readText: () -> String?,
    private val writeText: (String) -> Unit,
) {
    @Serializable
    private data class Snapshot(val version: Int = 1, val repositories: List<SavedJsRepository>)

    private val json = Json { ignoreUnknownKeys = true }
    var loadError: String? = null
        private set
    private val state = MutableStateFlow(load())
    val repositories = state.asStateFlow()

    private fun load(): List<SavedJsRepository> = try {
        val text = readText()
        if (text == null) {
            emptyList()
        } else {
            require(text.toByteArray().size <= 32 * 1024 * 1024)
            val snapshot = json.decodeFromString<Snapshot>(text)
            require(snapshot.version == 1)
            require(snapshot.repositories.map { it.indexUrl }.distinct().size == snapshot.repositories.size)
            snapshot.repositories.onEach {
                require(JsRepository.canonicalUrl(it.indexUrl) == it.indexUrl)
                JsRepository.validateEntries(it.entries)
            }
        }
    } catch (_: Exception) {
        loadError = "Saved JavaScript repositories could not be read. " +
            "Add or refresh the repository to recover its catalogue."
        emptyList()
    }

    @Synchronized
    fun save(url: String, entries: List<JsRepository.Entry>, name: String? = null) {
        val canonical = JsRepository.canonicalUrl(url)
        JsRepository.validateEntries(entries)
        val next = state.value.filterNot { it.indexUrl == canonical } + SavedJsRepository(canonical, entries, name)
        persist(next)
    }

    @Synchronized
    fun remove(url: String) {
        persist(state.value.filterNot { it.indexUrl == JsRepository.canonicalUrl(url) })
    }

    private fun persist(next: List<SavedJsRepository>) {
        val text = json.encodeToString(Snapshot(repositories = next))
        require(text.toByteArray().size <= 32 * 1024 * 1024) { "Saved repository catalogues exceed the storage limit" }
        writeText(text)
        state.value = next
        loadError = null
    }
}
