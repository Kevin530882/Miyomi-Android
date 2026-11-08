package mihon.data.extension.service

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Use GitHub's file host directly instead of its web redirect endpoint. */
fun extensionResourceUrl(value: String): String {
    val url = value.toHttpUrlOrNull() ?: return value
    val segments = url.pathSegments
    if (url.scheme != "https" || url.host != "github.com" || segments.size < 5 || segments[2] != "raw") return value
    return url.newBuilder().host("raw.githubusercontent.com").removePathSegment(2).build().toString()
}
