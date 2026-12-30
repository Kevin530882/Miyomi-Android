package mihon.feature.javascript

import io.kotest.assertions.throwables.shouldThrowAny
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class JsHttpPolicyTest {
    @Test
    fun `serialized Movies Mod unit identity is opaque even when it contains HTTPS`() {
        val identity = Json.parseToJsonElement(
            """{"url":"{\"urls\":[{\"url\":\"https://host.invalid/file\"}]}"}""",
        )
        JsHttpPolicy.validateResult(identity, false)
        shouldThrowAny { JsHttpPolicy.validateResult(identity, false, pages = true) }
    }

    @Test
    fun `opaque source identities may contain colons while media URLs stay validated`() {
        JsHttpPolicy.validateResult(
            Json.parseToJsonElement("""{"url":"hardcore-leveling-warrior:-earth-game#236"}"""),
            false,
        )
        for (url in listOf("javascript:alert(1)", "file:///tmp/image", "relative-image")) {
            shouldThrowAny {
                JsHttpPolicy.validateResult(Json.parseToJsonElement("""[{"url":"$url"}]"""), false, pages = true)
            }
        }
    }

    @Test
    fun `HTTP requires explicit opt in while HTTPS remains usable`() {
        JsHttpPolicy.requireUrl("https://example.invalid", false)
        shouldThrowAny { JsHttpPolicy.requireUrl("http://192.168.1.2:8080", false) }
        JsHttpPolicy.requireUrl("http://192.168.1.2:8080", true)
        for (url in listOf("file:///etc/passwd", "javascript:alert(1)", "//host/path", "https://")) {
            shouldThrowAny { JsHttpPolicy.requireUrl(url, true) }
        }
    }

    @Test
    fun `returned covers pages and streams cannot bypass the setting`() {
        for (json in listOf(
            """{"items":[{"url":"/series/a","coverUrl":"http://images.invalid/a"}]}""",
            """[{"url":"http://video.invalid/stream.m3u8"}]""",
            """["http://images.invalid/page"]""",
        )) {
            val result = Json.parseToJsonElement(json)
            shouldThrowAny { JsHttpPolicy.validateResult(result, false, pages = true) }
            JsHttpPolicy.validateResult(result, true, pages = true)
        }
        JsHttpPolicy.validateResult(
            Json.parseToJsonElement("""{"url":"raw-slug","coverUrl":"https://images.invalid/a"}"""),
            false,
        )
    }
}
