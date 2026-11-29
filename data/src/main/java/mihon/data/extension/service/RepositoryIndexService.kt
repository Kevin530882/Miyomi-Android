package mihon.data.extension.service

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.await
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mihon.data.extension.model.NetworkLegacyExtensionRepo
import mihon.domain.extension.model.ExtensionStore
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.security.MessageDigest

@Inject
class RepositoryIndexService(private val network: NetworkHelper, private val json: Json, private val context: Context) {
    suspend fun open(value: String): Response {
        var url = extensionResourceUrl(value.trim()).toHttpUrl()
        if (url.host == "github.com" && url.pathSegments.size >= 2) {
            val segments = url.pathSegments.filter { it.isNotBlank() }
            val branch = if (segments.getOrNull(2) == "tree") {
                segments.drop(3).joinToString("/")
            } else {
                val response = request("https://api.github.com/repos/${segments[0]}/${segments[1]}")
                response.use {
                    json.parseToJsonElement(
                        it.body.string(),
                    ).jsonObject.getValue("default_branch").jsonPrimitive.content
                }
            }
            url = "https://raw.githubusercontent.com/${segments[0]}/${segments[1]}/$branch".toHttpUrl()
        }
        val last = url.pathSegments.lastOrNull()
        if (last in setOf("index.min.json", "index.json", "repo.json", "index.pb")) return request(url.toString())
        val base = url.toString().trimEnd('/')
        for (name in listOf("repo.json", "index.min.json", "index.json")) {
            val response = rawRequest("$base/$name")
            if (response.code == 404) {
                response.close()
                continue
            }
            return checked(response)
        }
        throw RepositoryException(RepositoryProblem.NOT_FOUND)
    }

    private suspend fun rawRequest(url: String): Response = try {
        network.client.newCall(GET(url)).await()
    } catch (_: IOException) {
        throw RepositoryException(RepositoryProblem.NETWORK)
    }

    private fun checked(response: Response): Response {
        if (response.isSuccessful) return response
        val problem = if (response.code == 404) RepositoryProblem.NOT_FOUND else RepositoryProblem.NETWORK
        response.close()
        throw RepositoryException(problem)
    }

    private suspend fun request(url: String) = checked(rawRequest(url))

    /** An array-only repository can be trusted by the certificate of its first signed APK. */
    suspend fun legacy(
        body: String,
        url: String,
        fetchStore: suspend (String) -> Result<ExtensionStore>,
    ): ExtensionStore {
        val base = repositoryBase(url)
        val metadata = rawRequest("$base/repo.json").use { response ->
            if (response.isSuccessful) {
                runCatching { json.decodeFromString<NetworkLegacyExtensionRepo>(response.body.string()) }.getOrNull()
            } else {
                null
            }
        }
        // Match upstream: metadata can retire a legacy array (including placeholder catalogs).
        // Return the redirect before parsing the array, which may intentionally be empty.
        metadata?.indexV2?.let { index ->
            return fetchStore(index).getOrThrow()
        }
        val provisional = metadata?.toExtensionStore("$base/${url.substringAfterLast('/')}") ?: ExtensionStore(
            "$base/${url.substringAfterLast('/')}",
            base.toHttpUrl().pathSegments.filter { it.isNotBlank() }
                .take(2).joinToString("/").ifBlank { base.toHttpUrl().host },
            "",
            "",
            ExtensionStore.Contact(base, null),
            true,
            null,
        )
        val entries = parseLegacyRepository(json, body, provisional)
        if (metadata != null) return provisional
        val file = File.createTempFile("repo-certificate-", ".apk", context.cacheDir)
        try {
            request(entries.first().apkUrl).use { response ->
                response.body.byteStream().use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(8192)
                        var size = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            size += count
                            require(size <= 100L * 1024 * 1024)
                            output.write(buffer, 0, count)
                        }
                    }
                }
            }
            @Suppress("DEPRECATION")
            val pkg = context.packageManager.getPackageArchiveInfo(
                file.absolutePath,
                if (Build.VERSION.SDK_INT >=
                    28
                ) {
                    PackageManager.GET_SIGNING_CERTIFICATES
                } else {
                    PackageManager.GET_SIGNATURES
                },
            )

            @Suppress("DEPRECATION")
            val certificates = if (Build.VERSION.SDK_INT >=
                28
            ) {
                pkg?.signingInfo?.apkContentsSigners
            } else {
                pkg?.signatures
            }
            val certificate = requireNotNull(certificates?.firstOrNull())
            val key = MessageDigest.getInstance("SHA-256").digest(certificate.toByteArray()).joinToString("") {
                "%02x".format(it)
            }
            return provisional.copy(signingKey = key, badgeLabel = provisional.name)
        } finally {
            file.delete()
        }
    }
}
