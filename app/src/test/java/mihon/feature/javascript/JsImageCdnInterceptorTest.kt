package mihon.feature.javascript

import io.kotest.matchers.shouldBe
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test

class JsImageCdnInterceptorTest {
    @Test
    fun `known image CDN follows bounded fallback order and preserves Referer`() {
        val urls = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor(JsImageCdnInterceptor).addInterceptor { chain ->
            val request = chain.request()
            urls += request.url.toString()
            request.header("Referer") shouldBe "https://toontop.io/"
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (urls.size < 3) 403 else 200).message("Fixture").body("fixture".toResponseBody()).build()
        }.build()
        val request = Request.Builder().url("https://rx.qvzra.org/image.png?x=1")
            .header("Referer", "https://toontop.io/").build()
        client.newCall(request).execute().use { it.code shouldBe 200 }
        urls shouldBe listOf(
            "https://rx.qvzra.org/image.png?x=1",
            "https://rx.qvzra.org/image.png?x=1&v=1",
            "https://rx.rzyn.net/image.png?x=1",
        )
    }

    @Test
    fun `rate limiting and unrelated hosts do not fan out requests`() {
        for (url in listOf("https://rx.qvzra.org/image.png", "https://unrelated.invalid/image.png")) {
            var count = 0
            val client = OkHttpClient.Builder().addInterceptor(JsImageCdnInterceptor).addInterceptor { chain ->
                count++
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(429).message("Fixture").body("".toResponseBody()).build()
            }.build()
            client.newCall(Request.Builder().url(url).build()).execute().close()
            count shouldBe 1
        }
    }
}
