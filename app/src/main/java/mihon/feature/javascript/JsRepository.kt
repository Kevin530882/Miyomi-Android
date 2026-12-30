package mihon.feature.javascript

import eu.kanade.tachiyomi.extension.model.Extension
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import mihon.data.extension.service.RepositoryContentMismatch
import mihon.data.extension.service.RepositoryException
import mihon.data.extension.service.RepositoryProblem
import mihon.domain.extension.model.ContentWarning
import mihon.domain.extension.model.ExtensionStore
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Shared JSON repository reader, separate from the Android APK repository pipeline. */
internal object JsRepository {
    @Serializable
    data class Entry(
        val pkg: String,
        val sourceId: String,
        val name: String,
        val kind: String,
        val versionCode: Long,
        val apiVersion: Int,
        val packageUrl: String,
        val packageSha256: String,
        val packageSize: Int,
        val nsfw: Int = 1,
        val language: String = "en",
        val baseUrl: String = "",
        val iconUrl: String? = null,
        val contentWarning: String = "",
        val version: String? = null,
        val packageGroup: String? = null,
    )

    @Serializable
    private data class Index(val extensions: List<Entry>, val meta: Metadata? = null)

    @Serializable
    private data class Metadata(val name: String? = null)

    private val json = Json { ignoreUnknownKeys = true }

    private fun download(client: OkHttpClient, raw: String, limit: Int): ByteArray {
        val url = raw.toHttpUrl()
        require(url.isHttps) { "Repository URLs must use HTTPS" }
        return client.newBuilder().callTimeout(10, TimeUnit.SECONDS).followSslRedirects(false).build()
            .newCall(Request.Builder().url(url).build()).execute().use { response ->
                require(response.isSuccessful && response.request.url.isHttps) { "Repository HTTP ${response.code}" }
                response.body.byteStream().readBytesBounded(limit).also {
                    require(it.size <= limit) { "Repository payload limit exceeded" }
                }
            }
    }

    fun canonicalUrl(raw: String): String {
        val url = raw.trim().toHttpUrl()
        require(url.isHttps) { "Repository URLs must use HTTPS" }
        return url.newBuilder().fragment(null).build().toString()
    }

    /** Null means a native catalogue; malformed shared feeds still fail validation. */
    fun parseIfSupported(raw: String): List<Entry>? {
        val root = runCatching { json.parseToJsonElement(raw) }.getOrNull() as? JsonObject ?: return null
        val entries = root["extensions"] as? JsonArray ?: return null
        val shared = entries.any { element ->
            val entry = element as? JsonObject
            entry != null && ("packageSha256" in entry || ("sourceId" in entry && "apiVersion" in entry))
        }
        if (!shared) return null
        return json.decodeFromString<Index>(raw).extensions.also(::validateEntries)
    }

    fun parseRepositoryIfSupported(raw: String, url: String): SavedJsRepository? {
        val entries = parseIfSupported(raw) ?: return null
        val name = json.decodeFromString<Index>(raw).meta?.name?.trim()?.takeIf { it.isNotBlank() }
        return SavedJsRepository(canonicalUrl(url), entries, name)
    }

    fun probeRepository(client: OkHttpClient, url: String): SavedJsRepository? {
        // Native repository roots and protobuf feeds have their own discovery/decoder.
        val bytes = runCatching { download(client, url, 4 * 1024 * 1024) }.getOrNull() ?: return null
        return parseRepositoryIfSupported(bytes.toString(Charsets.UTF_8), url)
    }

    fun probe(client: OkHttpClient, url: String): List<Entry>? = probeRepository(client, url)?.entries

    fun requireKind(entries: List<Entry>, kind: String, url: String) {
        require(kind in listOf("comic", "video"))
        if (entries.isEmpty()) throw RepositoryException(RepositoryProblem.EMPTY)
        if (entries.none { it.kind == kind }) throw RepositoryContentMismatch(kind != "video", url)
    }

    fun index(client: OkHttpClient, url: String): List<Entry> {
        return repository(client, url).entries
    }

    fun repository(client: OkHttpClient, url: String): SavedJsRepository {
        val raw = download(client, url, 4 * 1024 * 1024).toString(Charsets.UTF_8)
        return parseRepositoryIfSupported(raw, url) ?: error("No valid JavaScript extension entries")
    }

    fun validateEntries(entries: List<Entry>) {
        require(entries.map { it.pkg }.distinct().size == entries.size) { "Duplicate package identity" }
        require(entries.map { it.sourceId }.distinct().size == entries.size) { "Duplicate source identity" }
        entries.forEach {
            require(it.pkg.matches(Regex("[a-zA-Z0-9_.-]{1,160}")) && it.name.isNotBlank() && it.nsfw in 0..1)
            require(
                it.sourceId.matches(Regex("[1-9][0-9]*")) &&
                    it.sourceId.toLongOrNull()?.let { id -> id > 0 } == true,
            )
            require(it.kind in listOf("comic", "video") && it.apiVersion == 1 && it.versionCode > 0)
            require(it.packageSize in 1..3 * 1024 * 1024 && it.packageSha256.matches(Regex("[a-f0-9]{64}")))
            // Older saved catalogues predate the optional Browse metadata fields.
            require(it.packageGroup == null || it.packageGroup.matches(Regex("miyomi\\.group\\.[a-f0-9]{24}"))) {
                "Invalid upstream package group"
            }
            require(
                it.language.isNotBlank() &&
                    (
                        it.baseUrl.isEmpty() ||
                            runCatching { JsHttpPolicy.requireUrl(it.baseUrl, allowHttp = true) }.isSuccess
                        ),
            )
        }
    }

    fun availableExtensions(
        repositories: List<SavedJsRepository>,
        kind: String,
    ): List<Extension.Available> {
        require(kind in listOf("comic", "video"))
        return repositories.flatMap { repository ->
            val store = extensionStore(repository.indexUrl, repository.name)
            repository.entries.filter { it.kind == kind }.groupBy { it.packageGroup ?: it.pkg }.values.map { entries ->
                val entry = entries.first()
                val indexUrl = repository.indexUrl.toHttpUrl()
                Extension.Available(
                    name = entry.name,
                    pkgName = entry.packageGroup ?: entry.pkg,
                    versionName = entry.version ?: entry.versionCode.toString(),
                    versionCode = entries.fold(0L) { total, item -> Math.addExact(total, item.versionCode) },
                    libVersion = 1.6,
                    lang = if (entry.packageGroup != null) "all" else entry.language,
                    contentWarning = entries.map { member ->
                        when (member.contentWarning.uppercase()) {
                            "MIXED" -> ContentWarning.MIXED
                            "NSFW" -> ContentWarning.NSFW
                            else -> if (member.nsfw == 0) ContentWarning.SAFE else ContentWarning.NSFW
                        }
                    }.maxBy {
                        if (it == ContentWarning.NSFW) {
                            2
                        } else if (it == ContentWarning.MIXED) {
                            1
                        } else {
                            0
                        }
                    },
                    /* Each source keeps its own language and identity below. */
                    sources = entries.map { member ->
                        Extension.Available.Source(
                            id = member.sourceId.toLong(),
                            lang = member.language,
                            name = member.name,
                            baseUrl = member.baseUrl,
                        )
                    },
                    apkUrl = indexUrl.resolve(entry.packageUrl)?.toString() ?: entry.packageUrl,
                    iconUrl = entry.iconUrl?.let(indexUrl::resolve)?.toString().orEmpty(),
                    store = store,
                    isJavaScript = true,
                    sourcePkgName = entry.packageGroup ?: entry.pkg,
                    sha256 = entry.packageSha256,
                    size = entries.sumOf { it.packageSize.toLong() },
                )
            }
        }
    }

    fun extensionStore(url: String, repositoryName: String? = null): ExtensionStore {
        val canonical = canonicalUrl(url)
        val parsed = canonical.toHttpUrl()
        val isGitHubRaw = parsed.host == "raw.githubusercontent.com" && parsed.pathSegments.size >= 2
        val name = repositoryName ?: if (isGitHubRaw) parsed.pathSegments[1] else parsed.host
        // A namespaced UI identity, never an APK certificate or publisher signature.
        val signingKey = "javascript:$canonical"
        val website = if (isGitHubRaw) {
            "https://github.com/${parsed.pathSegments[0]}/${parsed.pathSegments[1]}"
        } else {
            parsed.resolve(".")!!.toString()
        }
        return ExtensionStore(
            indexUrl = canonical,
            name = name,
            badgeLabel = "JavaScript",
            signingKey = signingKey,
            contact = ExtensionStore.Contact(website = website, discord = null),
            isLegacy = false,
            extensionListUrl = null,
        )
    }

    fun packageData(client: OkHttpClient, indexUrl: String, entry: Entry): String {
        val url = indexUrl.toHttpUrl().resolve(entry.packageUrl) ?: error("Invalid package URL")
        val bytes = download(client, url.toString(), 3 * 1024 * 1024)
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        require(bytes.size == entry.packageSize && hash == entry.packageSha256) { "Package integrity mismatch" }
        val data = bytes.toString(Charsets.UTF_8)
        val pkg = json.decodeFromString<JsPackage>(data)
        require(
            pkg.pkg == entry.pkg && pkg.sourceId == entry.sourceId && pkg.kind == entry.kind &&
                pkg.versionCode == entry.versionCode && pkg.apiVersion == entry.apiVersion,
        ) { "Index/package identity mismatch" }
        return data
    }
}

internal fun java.io.InputStream.readBytesBounded(limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        require(output.size() + count <= limit) { "Payload exceeds $limit bytes" }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
