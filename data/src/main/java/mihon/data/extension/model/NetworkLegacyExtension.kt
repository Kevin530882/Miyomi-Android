package mihon.data.extension.model

import android.annotation.SuppressLint
import eu.kanade.tachiyomi.extension.model.Extension
import kotlinx.serialization.Serializable
import mihon.domain.extension.model.ContentWarning
import mihon.domain.extension.model.ExtensionStore

@SuppressLint("UnsafeOptInUsageError")
@Serializable
data class NetworkLegacyExtension(
    val name: String,
    val pkg: String,
    val apk: String,
    val lang: String,
    val code: Long,
    val version: String,
    val nsfw: Int = 0,
    val sources: List<Source>? = null,
    val entryClasses: List<String> = emptyList(),
    val sha256: String? = null,
    val signingCertificate: String? = null,
    val packageSignature: String? = null,
    val icon: String? = null,
    val size: Long? = null,
) {
    @Serializable
    data class Source(
        val id: Long,
        val lang: String,
        val name: String,
        val baseUrl: String = "",
    )

    fun toAvailableExtension(store: ExtensionStore, storeBaseUrl: String): Extension.Available {
        val cleanPkg = pkg.replace(Regex("-\\d+$"), "")
        return Extension.Available(
            name = name.removePrefix("Tachiyomi: ").removePrefix("Aniyomi: "),
            pkgName = cleanPkg,
            apkUrl = "$storeBaseUrl/apk/$apk",
            iconUrl = icon ?: "$storeBaseUrl/icon/$cleanPkg.png",
            libVersion = version.substringBeforeLast('.').toDoubleOrNull() ?: 1.0,
            versionCode = code,
            versionName = version,
            lang = lang,
            contentWarning = if (nsfw == 1) ContentWarning.NSFW else ContentWarning.SAFE,
            sources = if (sources.isNullOrEmpty()) {
                listOf(
                    Extension.Available.Source(
                        id = 0,
                        name = name,
                        lang = lang,
                        baseUrl = "",
                    ),
                )
            } else {
                sources.map { source ->
                    Extension.Available.Source(
                        id = source.id,
                        name = source.name,
                        lang = source.lang,
                        baseUrl = source.baseUrl,
                    )
                }
            },
            store = store,
            entryClasses = entryClasses,
            sha256 = sha256,
            signingCertificate = signingCertificate,
            packageSignature = packageSignature,
            size = size,
        )
    }
}
