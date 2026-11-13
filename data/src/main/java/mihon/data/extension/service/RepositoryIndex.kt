package mihon.data.extension.service

import eu.kanade.tachiyomi.extension.model.Extension
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement
import logcat.LogPriority
import logcat.logcat
import mihon.data.extension.model.NetworkLegacyExtension
import mihon.domain.extension.model.ExtensionStore
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.BufferedSource

class RepositoryContentMismatch(val video: Boolean, val url: String) : IllegalArgumentException()

enum class RepositoryProblem { NETWORK, NOT_FOUND, NOT_JSON, EMPTY, FORMAT, DUPLICATE }
class RepositoryException(val problem: RepositoryProblem) : IllegalArgumentException(problem.name)

/** A protobuf index starts with tag 0x0a, which is also a JSON newline: never trim binary input. */
fun repositoryFormat(source: BufferedSource, json: Json): Byte {
    val probe = source.peek()
    var whitespace = 0L
    while (probe.request(1) && probe.buffer[0].toInt().toChar() in " \t\r\n") {
        probe.skip(1)
        whitespace++
    }
    if (!probe.request(1)) throw RepositoryException(RepositoryProblem.EMPTY)
    val first = probe.readByte()
    if (first.toInt().toChar() in "[{") {
        source.skip(whitespace)
        try {
            json.parseToJsonElement(source.peek().readUtf8())
        } catch (_: IllegalArgumentException) {
            throw RepositoryException(RepositoryProblem.NOT_JSON)
        }
        return first
    }
    if (first.toInt().toChar() == '<') throw RepositoryException(RepositoryProblem.NOT_JSON)
    return source.peek().readByte()
}

fun repositoryBase(value: String): String {
    val url = extensionResourceUrl(value.trim()).toHttpUrl()
    require(url.scheme == "https" || url.scheme == "http")
    val path = url.pathSegments.filter { it.isNotEmpty() }.toMutableList()
    if (path.lastOrNull() in setOf("index.min.json", "index.json", "repo.json", "index.pb")) path.removeLast()
    return url.newBuilder().encodedPath("/" + path.joinToString("/")).query(null).fragment(null).build()
        .toString().trimEnd('/')
}

/** Decode each entry independently. kotlinx serialization reads Long directly, including quoted numbers. */
fun parseLegacyRepository(json: Json, body: String, store: ExtensionStore): List<Extension.Available> {
    val array = try {
        json.parseToJsonElement(body) as? JsonArray
    } catch (_: IllegalArgumentException) {
        null
    }
        ?: throw RepositoryException(RepositoryProblem.NOT_JSON)
    if (array.isEmpty()) throw RepositoryException(RepositoryProblem.EMPTY)
    val tolerant = Json(json) { ignoreUnknownKeys = true }
    val entries = array.mapIndexedNotNull { index, element ->
        try {
            val entry = tolerant.decodeFromJsonElement<NetworkLegacyExtension>(element)
            require(
                entry.pkg.startsWith("eu.kanade.tachiyomi.extension.") ||
                    entry.pkg.startsWith("eu.kanade.tachiyomi.animeextension."),
            )
            require(entry.code >= 0 && entry.apk.isNotBlank())
            entry.toAvailableExtension(store, repositoryBase(store.indexUrl))
        } catch (_: IllegalArgumentException) {
            logcat(priority = LogPriority.DEBUG, tag = "MiyomiExt") { "Skipped malformed repository entry #$index" }
            null
        }
    }
    if (entries.isEmpty()) throw RepositoryException(RepositoryProblem.FORMAT)
    return entries
}

fun repositoryContent(entries: List<Extension.Available>, video: Boolean, url: String): List<Extension.Available> {
    val prefix = if (video) "eu.kanade.tachiyomi.animeextension." else "eu.kanade.tachiyomi.extension."
    val matching = entries.filter { it.pkgName.startsWith(prefix) }
    if (matching.isEmpty() && entries.isNotEmpty()) throw RepositoryContentMismatch(!video, url)
    return matching
}
