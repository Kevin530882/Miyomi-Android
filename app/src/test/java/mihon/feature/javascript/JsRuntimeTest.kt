package mihon.feature.javascript

import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Test

class JsRuntimeTest {
    @Test
    fun `checked host network failures retain their cause instead of a ClassCastException`() {
        val networkError = java.io.IOException("Source HTTP 403: open the source WebView")
        val error = shouldThrowAny {
            JsRuntime { _, _ -> throw networkError }.call(
                "function getDetails() { return miyomi.request('https://source.invalid', 'GET', {}, null); }",
                "getDetails",
            )
        }
        (error is org.mozilla.javascript.WrappedException) shouldBe true
        (error as org.mozilla.javascript.WrappedException).wrappedException shouldBe networkError
    }

    @Test
    fun `calls the iOS handler contract with JSON values and synchronous HTTP bridge`() {
        val runtime = JsRuntime { method, args ->
            method shouldBe "request"
            args[0].jsonPrimitive.content shouldBe "https://example.invalid/catalog"
            buildJsonObject {
                put("ok", true)
                put("body", "example")
            }
        }
        val result = runtime.call(
            """
            function search(query, page) {
                var result = miyomi.request('https://example.invalid/catalog', 'GET', {}, null);
                return {items: [{url: '/a', title: query + result.body}], hasNextPage: page < 2};
            }
            """.trimIndent(),
            "search",
            JsonArray(listOf(JsonPrimitive("Test "), JsonPrimitive(1))),
        )
        result.jsonObject["hasNextPage"] shouldBe JsonPrimitive(true)
        result.jsonObject.getValue("items").jsonArray[0].jsonObject["title"] shouldBe JsonPrimitive("Test example")
    }

    @Test
    fun `supports encoded JSON results returned by existing iOS scripts`() {
        JsRuntime { _, _ ->
            JsonNull
        }.call("function getPages() { return '[\"https://example.invalid/a.png\"]'; }", "getPages")
            .jsonArray.size shouldBe 1
    }

    @Test
    fun `scripts cannot access Java packages`() {
        shouldThrowAny { JsRuntime { _, _ -> JsonNull }.call("java.lang.System.exit(0)", null) }
    }

    @Test
    fun `interrupts an infinite loop`() {
        shouldThrowAny { JsRuntime(timeoutMillis = 50) { _, _ -> JsonNull }.call("while (true) {}", null) }
    }
}
