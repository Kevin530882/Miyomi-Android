package mihon.data.extension.service

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.okio.decodeFromBufferedSource
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import mihon.data.extension.model.NetworkLegacyExtensionRepo
import mihon.data.extension.model.NetworkVideoExtensionStore
import mihon.data.extension.model.toAvailableExtensions
import mihon.domain.extension.model.ExtensionStore
import okio.BufferedSource
import okio.buffer
import okio.gzip
import tachiyomi.core.common.util.system.logcat
import kotlin.coroutines.cancellation.CancellationException

@Inject
@SingleIn(AppScope::class)
class VideoExtensionStoreService(
    private val network: NetworkHelper,
    private val json: Json,
    private val protoBuf: ProtoBuf,
    private val indexes: RepositoryIndexService,
) {
    // Video Protobuf extensions use field 8 for isTorrent and field 9 for sources.
    // Keep their decoder separate from the comic wire format.
    suspend fun fetch(indexUrl: String): Result<ExtensionStore> = withContext(Dispatchers.IO) { fetchStore(indexUrl) }

    private suspend fun fetchStore(indexUrl: String): Result<ExtensionStore> {
        var updatedIndexUrl: String = extensionResourceUrl(indexUrl)
        return try {
            val response = indexes.open(updatedIndexUrl)
            updatedIndexUrl = response.request.url.toString()
            val store = response.body.source().decompressIfGzipped().use { source ->
                val networkStore = when (
                    repositoryFormat(source, json)
                ) {
                    // "[..."
                    0x5B.toByte() -> {
                        return Result.success(indexes.legacy(source.readUtf8(), updatedIndexUrl, ::fetchStore))
                    }
                    // "{..."
                    0x7B.toByte() -> try {
                        json.decodeFromBufferedSource<NetworkLegacyExtensionRepo>(source.peek())
                    } catch (_: IllegalArgumentException) {
                        readRepositoryJson<NetworkVideoExtensionStore>(source, json, video = true)
                    }
                    else -> readRepositoryProto<NetworkVideoExtensionStore>(
                        source,
                        protoBuf,
                        video = true,
                        url = updatedIndexUrl,
                    )
                }

                if (networkStore is NetworkLegacyExtensionRepo && networkStore.indexV2 != null) {
                    return fetchStore(networkStore.indexV2)
                }

                networkStore.toExtensionStore(updatedIndexUrl)
            }
            Result.success(store)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) {
                "Failed to read extension repository: $updatedIndexUrl"
            }
            Result.failure(e)
        }
    }

    suspend fun getExtensions(store: ExtensionStore): Result<List<Extension.Available>> = withContext(Dispatchers.IO) {
        try {
            val extensions = if (store.extensionListUrl != null) {
                val response = network.client.newCall(
                    GET(extensionResourceUrl(store.extensionListUrl!!)),
                ).awaitSuccess()
                response.body.source().decompressIfGzipped().use { source ->
                    when (
                        repositoryFormat(source, json)
                    ) {
                        // "{..."
                        0x7B.toByte() -> readRepositoryJson<NetworkVideoExtensionStore.ExtensionList>(
                            source,
                            json,
                            video = true,
                        )
                        else -> readRepositoryProto<NetworkVideoExtensionStore.ExtensionList>(
                            source,
                            protoBuf,
                            video = true,
                            url = store.indexUrl,
                            listOnly = true,
                        )
                    }
                        .toAvailableExtensions(store)
                }
            } else if (!store.isLegacy) {
                val response = network.client.newCall(GET(extensionResourceUrl(store.indexUrl))).awaitSuccess()
                response.body.source().decompressIfGzipped().use { source ->
                    when (
                        repositoryFormat(source, json)
                    ) {
                        // "{..."
                        0x7B.toByte() -> readRepositoryJson<NetworkVideoExtensionStore>(source, json, video = true)
                        else -> readRepositoryProto<NetworkVideoExtensionStore>(
                            source,
                            protoBuf,
                            video = true,
                            url = store.indexUrl,
                        )
                    }
                        .extensionList!!
                        .toAvailableExtensions(store)
                }
            } else {
                val index = store.indexUrl.takeIf { it.endsWith("/index.min.json") || it.endsWith("/index.json") }
                    ?: "${repositoryBase(store.indexUrl)}/index.min.json"
                network.client.newCall(GET(extensionResourceUrl(index))).awaitSuccess().use { response ->
                    parseLegacyRepository(json, response.body.string(), store)
                }
            }
            Result.success(repositoryContent(extensions, video = true, store.indexUrl))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to get video extensions from ${store.indexUrl}" }
            Result.failure(e)
        }
    }

    private fun BufferedSource.decompressIfGzipped(): BufferedSource {
        val isGzip = peek().use { peeked ->
            try {
                peeked.readShort().toInt() == 0x1f8b
            } catch (_: Exception) {
                false
            }
        }

        return if (isGzip) gzip().buffer() else this
    }
}
