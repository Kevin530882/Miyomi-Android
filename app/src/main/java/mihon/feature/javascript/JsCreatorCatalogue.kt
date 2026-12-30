package mihon.feature.javascript

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Instant
import java.util.PriorityQueue
import java.util.concurrent.TimeUnit

/** Large public creator arrays stay on disk; JavaScript receives one projected page. */
internal class JsCreatorCatalogue(private val directory: File, private val client: OkHttpClient) {
    private data class Ranked(val row: JsonObject, val score: Double, val index: Int)

    @Synchronized
    fun query(packageId: String, url: String, query: String, page: Int, order: String): JsonObject {
        JsHttpPolicy.requireUrl(url, allowHttp = false)
        require(page in 1..100 && order in listOf("popular", "updated")) { "Invalid creator catalogue query" }
        val key = MessageDigest.getInstance("SHA-256").digest((packageId + "\n" + url).toByteArray())
            .joinToString("") { "%02x".format(it) }
        directory.mkdirs()
        val file = File(directory, "$key.json")
        if (!file.isFile || System.currentTimeMillis() - file.lastModified() > 30 * 60 * 1000L) {
            val temporary = File.createTempFile("creators-", ".tmp", directory)
            try {
                val request = Request.Builder().url(url).header("Accept", "text/css").build()
                client.newBuilder().followSslRedirects(false).callTimeout(10, TimeUnit.SECONDS).build()
                    .newCall(request).execute().use { response ->
                        check(response.isSuccessful) { "Creator catalogue HTTP ${response.code}" }
                        JsHttpPolicy.requireUrl(response.request.url.toString(), false)
                        require(response.body.contentLength() <= MAX_BYTES) { "Creator catalogue exceeds 64 MiB" }
                        response.body.byteStream().use { input ->
                            temporary.outputStream().use { output ->
                                val buffer = ByteArray(8192)
                                var total = 0
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    require(total <= MAX_BYTES) { "Creator catalogue exceeds 64 MiB" }
                                    output.write(buffer, 0, count)
                                }
                            }
                        }
                    }
                temporary.inputStream().use { visit(it) { _, _ -> } }
                Files.move(
                    temporary.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } finally {
                temporary.delete()
            }
        }
        val best = compareByDescending<Ranked> { it.score }.thenBy { it.index }
        val top = PriorityQueue(best.reversed())
        val needle = query.trim().lowercase()
        var count = 0
        file.inputStream().use { input ->
            visit(input) { row, index ->
                val service = row.text("service")
                if (service != "discord" && (
                        needle.isEmpty() || row.text("name").lowercase().contains(needle) ||
                            row.text("public_id").lowercase().contains(needle) || row.text("id") == query.trim()
                        )
                ) {
                    val value = row[if (order == "popular") "favorited" else "updated"]?.jsonPrimitive
                    val score = value?.doubleOrNull?.let { if (order == "updated") it * 1000 else it }
                        ?: runCatching { Instant.parse(value?.content).toEpochMilli().toDouble() }.getOrDefault(
                            if (order ==
                                "popular"
                            ) {
                                -1.0
                            } else {
                                0.0
                            },
                        )
                    val projection = JsonObject(row.filterKeys { it in setOf("id", "name", "service", "public_id") })
                    top.add(Ranked(projection, score, index))
                    if (top.size > page * 50) top.poll()
                    count++
                }
            }
        }
        val rows = top.sortedWith(best).drop((page - 1) * 50).map { it.row }
        return buildJsonObject {
            put("items", JsonArray(rows))
            put("hasNextPage", count > page * 50)
        }
    }

    companion object {
        private const val MAX_BYTES = 64 * 1024 * 1024

        /** Scan one JSON object at a time, including escaped braces and Unicode. */
        internal fun visit(input: InputStream, consume: (JsonObject, Int) -> Unit) {
            val stream = input.buffered()
            fun token(): Int {
                var c: Int
                do {
                    c = stream.read()
                } while (c in listOf(9, 10, 13, 32))
                return c
            }
            require(token() == '['.code) { "Creator catalogue must be a JSON array" }
            var next = token()
            var index = 0
            if (next != ']'.code) {
                while (true) {
                    require(next == '{'.code && index < 1_000_000) { "Invalid creator catalogue row" }
                    val objectBytes = ByteArrayOutputStream()
                    var depth = 0
                    var quoted = false
                    var escaped = false
                    do {
                        val c = next
                        require(c >= 0 && objectBytes.size() < 256 * 1024) { "Creator row truncated or too large" }
                        objectBytes.write(c)
                        if (quoted) {
                            if (escaped) {
                                escaped = false
                            } else if (c == 92) {
                                escaped = true
                            } else if (c == 34) {
                                quoted = false
                            }
                        } else {
                            when (c) {
                                34 -> quoted = true
                                123, 91 -> depth++
                                125, 93 -> depth--
                            }
                        }
                        if (depth > 0) next = stream.read()
                    } while (depth > 0)
                    val row = Json.parseToJsonElement(objectBytes.toString("UTF-8")).jsonObject
                    require(
                        listOf("id", "name", "service").all {
                            (row[it] as? JsonPrimitive)?.isString == true &&
                                row.text(it).isNotEmpty()
                        },
                    ) { "Creator identity absent" }
                    consume(row, index++)
                    next = token()
                    if (next == ']'.code) break
                    require(next == ','.code) { "Invalid creator separator" }
                    next = token()
                }
            }
            require(token() == -1) { "Trailing creator catalogue data" }
        }
    }
}
