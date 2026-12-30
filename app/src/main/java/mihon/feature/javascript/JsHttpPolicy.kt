package mihon.feature.javascript

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object JsHttpPolicy {
    fun requireUrl(value: String, allowHttp: Boolean) {
        val url = value.toHttpUrlOrNull()
        require(url != null) { "Invalid source URL: $value" }
        require(url.isHttps || allowHttp) {
            "HTTP source requests are disabled. Enable them in Settings → Browse for trusted sources."
        }
    }

    fun validateResult(value: JsonElement, allowHttp: Boolean, pages: Boolean = false) {
        when (value) {
            is JsonArray -> value.forEach { validateResult(it, allowHttp, pages) }
            is JsonObject -> value.forEach { (key, item) ->
                if (key in setOf("url", "coverUrl") && item is JsonPrimitive) {
                    item.contentOrNull?.takeIf {
                        pages || key == "coverUrl" || Regex("^[A-Za-z][A-Za-z0-9+.-]*://").containsMatchIn(it) ||
                            it.startsWith("//")
                    }?.let {
                        requireUrl(it, allowHttp)
                    }
                } else if (item is JsonArray || item is JsonObject) {
                    validateResult(item, allowHttp)
                }
            }
            is JsonPrimitive -> if (pages) value.contentOrNull?.let { requireUrl(it, allowHttp) }
        }
    }
}
