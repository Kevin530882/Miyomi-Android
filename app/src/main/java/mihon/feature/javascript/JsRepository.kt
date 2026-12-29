package mihon.feature.javascript

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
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
    )

    @Serializable
    private data class Index(val extensions: List<Entry>)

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

    fun index(client: OkHttpClient, url: String): List<Entry> {
        val entries = json.decodeFromString<Index>(download(client, url, 4 * 1024 * 1024).toString(Charsets.UTF_8)).extensions
        validateEntries(entries)
        return entries
    }

    fun validateEntries(entries: List<Entry>) {
        require(entries.map { it.pkg }.distinct().size == entries.size) { "Duplicate package identity" }
        require(entries.map { it.sourceId }.distinct().size == entries.size) { "Duplicate source identity" }
        entries.forEach {
            require(it.pkg.matches(Regex("[a-zA-Z0-9_.-]{1,160}")) && it.name.isNotBlank() && it.nsfw in 0..1)
            require(it.sourceId.matches(Regex("[1-9][0-9]*")) && it.sourceId.toLongOrNull()?.let { id -> id > 0 } == true)
            require(it.kind in listOf("comic", "video") && it.apiVersion == 1 && it.versionCode > 0)
            require(it.packageSize in 1..3 * 1024 * 1024 && it.packageSha256.matches(Regex("[a-f0-9]{64}")))
        }
    }

    fun packageData(client: OkHttpClient, indexUrl: String, entry: Entry): String {
        val url = indexUrl.toHttpUrl().resolve(entry.packageUrl) ?: error("Invalid package URL")
        val bytes = download(client, url.toString(), 3 * 1024 * 1024)
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        require(bytes.size == entry.packageSize && hash == entry.packageSha256) { "Package integrity mismatch" }
        val data = bytes.toString(Charsets.UTF_8)
        val pkg = json.decodeFromString<JsPackage>(data)
        require(pkg.pkg == entry.pkg && pkg.sourceId == entry.sourceId && pkg.kind == entry.kind &&
            pkg.versionCode == entry.versionCode && pkg.apiVersion == entry.apiVersion) { "Index/package identity mismatch" }
        return data
    }
}
