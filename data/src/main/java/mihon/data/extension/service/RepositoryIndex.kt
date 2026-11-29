package mihon.data.extension.service

import eu.kanade.tachiyomi.extension.model.Extension
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import logcat.logcat
import mihon.data.extension.model.NetworkExtensionStore
import mihon.data.extension.model.NetworkLegacyExtension
import mihon.data.extension.model.NetworkVideoExtensionStore
import mihon.domain.extension.model.ExtensionStore
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.BufferedSource

class RepositoryContentMismatch(val video: Boolean, val url: String) : IllegalArgumentException()

enum class RepositoryProblem { NETWORK, NOT_FOUND, NOT_JSON, EMPTY, FORMAT, DUPLICATE }
class RepositoryException(val problem: RepositoryProblem) : IllegalArgumentException(problem.name)

/** Diagnose the other upstream wire format without accepting it as this media type. */
inline fun <reified T> readRepositoryProto(
    source: BufferedSource,
    protoBuf: ProtoBuf,
    video: Boolean,
    url: String,
    listOnly: Boolean = false,
): T {
    val bytes = source.readByteArray()
    val decoded = try {
        protoBuf.decodeFromByteArray<T>(bytes)
    } catch (original: IllegalArgumentException) {
        val other = runCatching {
            if (video) {
                if (listOnly) {
                    protoBuf.decodeFromByteArray<NetworkExtensionStore.ExtensionList>(bytes)
                } else {
                    protoBuf.decodeFromByteArray<NetworkExtensionStore>(bytes)
                }
            } else {
                if (listOnly) {
                    protoBuf.decodeFromByteArray<NetworkVideoExtensionStore.ExtensionList>(bytes)
                } else {
                    protoBuf.decodeFromByteArray<NetworkVideoExtensionStore>(bytes)
                }
            }
        }.getOrNull()
        rejectWrongRepositoryContent(other, video, url)
        throw original
    }
    rejectWrongRepositoryContent(decoded, video, url)
    return decoded
}

fun rejectWrongRepositoryContent(value: Any?, video: Boolean, url: String) {
    val packages = when (value) {
        is NetworkExtensionStore -> value.extensionList?.extensions?.map { it.packageName }
        is NetworkExtensionStore.ExtensionList -> value.extensions.map { it.packageName }
        is NetworkVideoExtensionStore -> value.extensionList?.extensions?.map { it.packageName }
        is NetworkVideoExtensionStore.ExtensionList -> value.extensions.map { it.packageName }
        else -> null
    }.orEmpty()
    val expected = if (video) "eu.kanade.tachiyomi.animeextension." else "eu.kanade.tachiyomi.extension."
    val opposite = if (video) "eu.kanade.tachiyomi.extension." else "eu.kanade.tachiyomi.animeextension."
    if (packages.none { it.startsWith(expected) } && packages.any { it.startsWith(opposite) }) {
        throw RepositoryContentMismatch(!video, url)
    }
}

/** Keep valid modern entries when an unrelated publisher entry is malformed. Wire models stay upstream-compatible. */
inline fun <reified T> readRepositoryJson(source: BufferedSource, json: Json, video: Boolean): T {
    val root = json.parseToJsonElement(source.readUtf8()).jsonObject
    val list = root["extensionList"]?.jsonObject ?: root
    val entries = list["extensions"] as? JsonArray ?: return json.decodeFromJsonElement(root)
    // JsonNames aliases can overwrite a canonical field when both are supplied.
    // Modern catalogs legitimately offer a companion JAR beside the installable APK.
    val aliases = setOf("packageUrl", "jarUrl", "dexUrl", "zipUrl")
    val normalized = entries.map { element ->
        val entry = element as? JsonObject ?: return@map element
        val resources = entry["resources"] as? JsonObject ?: return@map entry
        if ("apkUrl" !in resources) return@map entry
        JsonObject(entry + ("resources" to JsonObject(resources.filterKeys { it !in aliases })))
    }
    val valid = normalized.filterIndexed { ordinal, entry ->
        try {
            val library = if (video) {
                json.decodeFromJsonElement<mihon.data.extension.model.NetworkVideoExtensionStore.Extension>(entry)
                    .extensionLib
            } else {
                json.decodeFromJsonElement<mihon.data.extension.model.NetworkExtensionStore.Extension>(entry)
                    .extensionLib
            }
            require(library.toDoubleOrNull()?.let { it.isFinite() && it > 0 } == true)
            true
        } catch (_: IllegalArgumentException) {
            logcat(priority = LogPriority.WARN, tag = "MiyomiExt") { "Skipping malformed repository entry $ordinal" }
            false
        }
    }
    val updatedList = JsonObject(list + ("extensions" to JsonArray(valid)))
    val updatedRoot = if ("extensionList" in root) JsonObject(root + ("extensionList" to updatedList)) else updatedList
    return json.decodeFromJsonElement(updatedRoot)
}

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
