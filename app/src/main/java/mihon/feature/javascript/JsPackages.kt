package mihon.feature.javascript

import android.content.Context
import android.util.Base64
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mihon.app.di.appGraph
import mihon.domain.extension.model.ContentWarning
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import java.io.File
import java.util.concurrent.TimeUnit

@Serializable
internal data class JsPackage(
    val pkg: String,
    val sourceId: String,
    val name: String,
    val kind: String,
    val baseUrl: String,
    val script: String,
    val language: String = "en",
    val versionCode: Long = 1,
    val apiVersion: Int = 1,
    val nsfw: Int = 1,
    val contentWarning: String = "",
    val repositoryUrl: String? = null,
    val packageGroup: String? = null,
)

@Inject
@SingleIn(AppScope::class)
class JsPackages(private val context: Context, private val network: NetworkHelper) {
    private val directory = File(context.filesDir, "javascript_extensions").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true }
    private val installMutex = Mutex()
    private val creatorCatalogue by lazy {
        JsCreatorCatalogue(File(context.cacheDir, "js_creator_catalogues"), network.client)
    }
    private val packageState = MutableStateFlow(readPackages())
    internal val packages = packageState.asStateFlow()
    private val repositoryFile = android.util.AtomicFile(File(context.filesDir, "javascript_repositories.json"))
    private val repositoryStore = JsRepositoryStore(
        readText = { runCatching { repositoryFile.openRead().bufferedReader().use { it.readText() } }.getOrNull() },
        writeText = { data ->
            val output = repositoryFile.startWrite()
            try {
                output.write(data.toByteArray())
                repositoryFile.finishWrite(output)
            } catch (error: Exception) {
                repositoryFile.failWrite(output)
                throw error
            }
        },
    )
    internal val repositories = repositoryStore.repositories
    internal val repositoryLoadError get() = repositoryStore.loadError

    private fun readPackages(): List<JsPackage> = directory.listFiles().orEmpty()
        .filter { it.extension == "json" }.mapNotNull {
            runCatching { json.decodeFromString<JsPackage>(it.readText()).also(::validate) }.getOrNull()
        }

    private fun validate(pkg: JsPackage) {
        require(pkg.pkg.matches(Regex("[a-zA-Z0-9_.-]{1,160}"))) { "Invalid package ID" }
        require(pkg.sourceId.toLongOrNull()?.let { it > 0 } == true) { "sourceId must be a positive decimal string" }
        require(pkg.kind in listOf("video", "comic") && pkg.apiVersion == 1) {
            "Unsupported extension API or media kind"
        }
        require(pkg.name.isNotBlank() && pkg.versionCode > 0 && pkg.nsfw in 0..1)
        JsHttpPolicy.requireUrl(pkg.baseUrl, allowHttp = true)
        require(pkg.script.toByteArray().size <= 2 * 1024 * 1024) { "Script exceeds 2 MiB" }
    }

    internal suspend fun install(data: String, repositoryUrl: String? = null) = withContext(Dispatchers.IO) {
        prepareAndPersist(listOf(data), repositoryUrl)
    }

    private suspend fun prepareAndPersist(payloads: List<String>, repositoryUrl: String?) = installMutex.withLock {
        persistPackages(payloads.map { prepareInstall(it, repositoryUrl) })
    }

    private suspend fun prepareInstall(data: String, repositoryUrl: String?): JsPackage {
        require(data.toByteArray().size <= 3 * 1024 * 1024) { "Package exceeds 3 MiB" }
        val incoming = json.decodeFromString<JsPackage>(data).also(::validate)
        val existing = packages.value.firstOrNull { it.pkg == incoming.pkg }
        val origin = repositoryUrl?.let(JsRepository::canonicalUrl)
        require(origin == null || existing?.repositoryUrl == null || existing.repositoryUrl == origin) {
            "Updates must use the installed extension's repository"
        }
        val savedOrigin = origin ?: existing?.repositoryUrl
        val group = repositories.value.firstOrNull { it.indexUrl == savedOrigin }?.entries?.firstOrNull {
            it.pkg ==
                incoming.pkg
        }?.packageGroup
        val pkg = incoming.copy(repositoryUrl = savedOrigin, packageGroup = group ?: existing?.packageGroup)
        require(existing == null || (existing.sourceId == pkg.sourceId && existing.kind == pkg.kind)) {
            "Updates must preserve source identity and media kind"
        }
        require(existing == null || pkg.versionCode >= existing.versionCode) { "Extension downgrade rejected" }
        require(
            packages.value.none {
                it.pkg != pkg.pkg && it.sourceId == pkg.sourceId
            },
        ) { "Source ID already installed" }
        val graph = context.appGraph
        if (pkg.kind == "comic") {
            val source = graph.sourceManager.get(pkg.sourceId.toLong())
            require(source == null || source is JsComicSource) { "Source ID belongs to an installed Android extension" }
        } else {
            require(
                graph.videoExtensions.installed.value.none { extension ->
                    extension.sources.any { it.id == pkg.sourceId.toLong() && it !is JsVideoSource }
                },
            ) { "Source ID belongs to an installed Android extension" }
        }
        // Import validation deliberately has no network or preference bridge.
        JsRuntime { _, _ -> error("Host calls are only available inside extension handlers") }.call(pkg.script, null)
        return pkg
    }

    @Synchronized
    private fun persistPackages(prepared: List<JsPackage>) {
        val prior = prepared.associate { pkg ->
            pkg.pkg to
                File(directory, "${pkg.pkg}.json").takeIf { it.exists() }?.readBytes()
        }
        fun write(name: String, bytes: ByteArray?) {
            val file = android.util.AtomicFile(File(directory, "$name.json"))
            if (bytes == null) {
                file.delete()
                return
            }
            val output = file.startWrite()
            try {
                output.write(bytes)
                file.finishWrite(output)
            } catch (error: Exception) {
                file.failWrite(output)
                throw error
            }
        }
        try {
            prepared.forEach { write(it.pkg, json.encodeToString(it).toByteArray()) }
        } catch (error: Exception) {
            prior.forEach { (name, bytes) ->
                try {
                    write(name, bytes)
                } catch (restore: Exception) {
                    error.addSuppressed(restore)
                }
            }
            throw error
        } finally {
            packageState.value = readPackages()
        }
    }

    internal suspend fun trySaveRepository(url: String, kind: String): Boolean = withContext(Dispatchers.IO) {
        val canonical = runCatching {
            JsRepository.canonicalUrl(mihon.data.extension.service.extensionResourceUrl(url))
        }.getOrNull()
            ?: return@withContext false
        val repository = JsRepository.probeRepository(network.client, canonical) ?: return@withContext false
        JsRepository.requireKind(repository.entries, kind, canonical)
        repositoryStore.save(canonical, repository.entries, repository.name)
        true
    }

    internal suspend fun saveRepository(url: String, kind: String? = null) = withContext(Dispatchers.IO) {
        val canonical = JsRepository.canonicalUrl(url)
        val repository = JsRepository.repository(network.client, canonical)
        if (kind != null) JsRepository.requireKind(repository.entries, kind, canonical)
        repositoryStore.save(canonical, repository.entries, repository.name)
    }

    internal suspend fun refreshRepositories(): List<String> = withContext(Dispatchers.IO) {
        buildList {
            repositories.value.forEach { repository ->
                try {
                    saveRepository(repository.indexUrl)
                } catch (error: kotlinx.coroutines.CancellationException) {
                    throw error
                } catch (error: Exception) {
                    add("${repository.indexUrl}: ${error.message}")
                }
            }
        }
    }

    internal fun availableExtensions(kind: String) = JsRepository.availableExtensions(repositories.value, kind)

    internal fun extensionStore(url: String) = JsRepository.extensionStore(
        url,
        repositories.value.firstOrNull { it.indexUrl == url }?.name,
    )

    internal suspend fun removeRepository(url: String) = withContext(Dispatchers.IO) {
        repositoryStore.remove(url)
    }

    internal suspend fun installRepositoryPackage(url: String, pkgName: String, kind: String) {
        val repository = repositories.value.firstOrNull { it.indexUrl == JsRepository.canonicalUrl(url) }
            ?: error("JavaScript repository is no longer saved")
        val requested =
            repository.entries.firstOrNull { (it.pkg == pkgName || it.packageGroup == pkgName) && it.kind == kind }
                ?: error("JavaScript extension is no longer listed in this repository")
        val entries = repository.entries.filter {
            it.kind == kind && if (requested.packageGroup == null) {
                it.pkg == requested.pkg
            } else {
                it.packageGroup == requested.packageGroup
            }
        }
        // Fetch and hash-check every member before changing installed files.
        val payloads = entries.map { repositoryPackage(repository.indexUrl, it) }
        withContext(Dispatchers.IO) { prepareAndPersist(payloads, repository.indexUrl) }
    }

    internal suspend fun repositoryPackage(url: String, entry: JsRepository.Entry) = withContext(Dispatchers.IO) {
        JsRepository.packageData(network.client, url, entry)
    }

    @Synchronized
    internal fun removeByPackage(pkgName: String) {
        val members = packages.value.filter { packageName(it) == pkgName || it.pkg == pkgName }
        require(members.isNotEmpty()) { "JavaScript extension is no longer installed" }
        members.forEach { pkg -> check(File(directory, "${pkg.pkg}.json").delete()) { "Cannot remove extension" } }
        packageState.value = readPackages()
    }

    internal fun packageName(pkg: JsPackage): String = pkg.packageGroup
        ?: repositories.value.firstOrNull {
            it.indexUrl == pkg.repositoryUrl
        }?.entries?.firstOrNull { it.pkg == pkg.pkg }?.packageGroup
        ?: pkg.pkg

    internal fun groupContentWarning(members: List<JsPackage>): ContentWarning = members.map { member ->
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
    }

    internal fun installedGroups(kind: String, installed: List<JsPackage> = packages.value): List<List<JsPackage>> =
        installed.filter { it.kind == kind }.groupBy { it.repositoryUrl to packageName(it) }.values.toList()

    @Synchronized
    internal fun remove(pkg: JsPackage) {
        check(File(directory, "${pkg.pkg}.json").delete()) { "Cannot remove extension" }
        packageState.value = readPackages()
    }

    internal fun call(pkg: JsPackage, handler: String, vararg arguments: JsonElement): JsonElement =
        JsRuntime { name, args -> bridge(pkg, name, args) }.call(pkg.script, handler, JsonArray(arguments.toList()))
            .also {
                JsHttpPolicy.validateResult(
                    it,
                    context.appGraph.sourcePreferences.allowInsecureJsHttp.get(),
                    pages = handler == "getPages" || handler == "getStreams",
                )
            }

    private fun bridge(pkg: JsPackage, name: String, args: JsonArray): JsonElement {
        fun arg(index: Int) = args.getOrNull(index)?.jsonPrimitive?.contentOrNull.orEmpty()
        val prefs = context.getSharedPreferences("js_${pkg.pkg}", Context.MODE_PRIVATE)
        return when (name) {
            "getCapabilities" -> JsonArray(
                listOf(
                    JsonPrimitive("imageTiles"),
                    JsonPrimitive("creatorCatalogue"),
                    JsonPrimitive("externalSubtitles"),
                    JsonPrimitive("externalAudio"),
                    JsonPrimitive("manualRedirects"),
                ),
            )
            "creatorCatalogue" -> {
                require(arg(0) == pkg.baseUrl.trimEnd('/') + "/api/v1/creators") {
                    "Creator catalogue must use the installed source's public endpoint"
                }
                creatorCatalogue.query(pkg.pkg, arg(0), arg(1), arg(2).toInt(), arg(3))
            }
            "log" -> JsonNull
            "getPref" -> prefs.getString(arg(0), null)?.let { json.parseToJsonElement(it) } ?: JsonNull
            "setPref" -> {
                prefs.edit().putString(arg(0), args[1].toString()).apply()
                JsonNull
            }
            "base64Encode" -> JsonPrimitive(Base64.encodeToString(arg(0).toByteArray(), Base64.NO_WRAP))
            "base64Decode" -> JsonPrimitive(String(Base64.decode(arg(0), Base64.DEFAULT)))
            "extractRegex" -> JsonArray(
                Regex(arg(1)).findAll(arg(0)).take(10_000).map {
                    JsonPrimitive(it.groupValues.getOrElse(1) { _ -> it.value })
                }.toList(),
            )
            "queryAll" -> JsonArray(
                Jsoup.parse(arg(0)).select(arg(1)).take(10_000).map { element ->
                    buildJsonObject {
                        put("text", element.text())
                        put("ownText", element.ownText())
                        put(
                            "previousText",
                            if (element.tagName() == "p") {
                                generateSequence(element.previousElementSibling()) { it.previousElementSibling() }
                                    .firstOrNull { it.text().isNotBlank() }?.text().orEmpty()
                            } else {
                                ""
                            },
                        )
                        put("html", element.html())
                        put("attrs", buildJsonObject { element.attributes().forEach { put(it.key, it.value) } })
                    }
                },
            )
            "request", "requestNoRedirect" -> {
                val allowHttp = context.appGraph.sourcePreferences.allowInsecureJsHttp.get()
                JsHttpPolicy.requireUrl(arg(0), allowHttp)
                val method = arg(1).ifBlank { "GET" }.uppercase()
                val request = Request.Builder().url(arg(0))
                (args.getOrNull(2) as? JsonObject)?.forEach { (key, value) ->
                    request.header(key, value.jsonPrimitive.content)
                }
                val contentType = (args.getOrNull(2) as? JsonObject)?.entries
                    ?.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value?.jsonPrimitive?.content
                    ?: "text/plain"
                request.method(
                    method,
                    if (method in
                        listOf("GET", "HEAD")
                    ) {
                        null
                    } else {
                        arg(3).toRequestBody(contentType.toMediaType())
                    },
                )
                network.client.newBuilder().followRedirects(
                    name != "requestNoRedirect",
                ).followSslRedirects(allowHttp).callTimeout(10, TimeUnit.SECONDS).build()
                    .newCall(request.build()).execute().use { response ->
                        JsHttpPolicy.requireUrl(response.request.url.toString(), allowHttp)
                        val bytes = response.body.byteStream().readBytesBounded(4 * 1024 * 1024)
                        require(bytes.size <= 4 * 1024 * 1024) { "Extension response exceeds 4 MiB" }
                        buildJsonObject {
                            put("ok", response.isSuccessful)
                            put("status", response.code)
                            put("body", bytes.toString(Charsets.UTF_8))
                            put("finalUrl", response.request.url.toString())
                            put("error", if (response.isSuccessful) "" else "HTTP ${response.code}")
                            put(
                                "headers",
                                buildJsonObject {
                                    response.headers.names().forEach { put(it, response.header(it).orEmpty()) }
                                },
                            )
                        }
                    }
            }
            else -> error("Unknown host API: $name")
        }
    }
}
