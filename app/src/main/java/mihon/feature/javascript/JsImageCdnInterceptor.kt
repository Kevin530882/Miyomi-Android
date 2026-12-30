package mihon.feature.javascript

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

internal object JsImageCdnInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.host.matches(Regex("rx\\.qvzr[a-z]\\.org"))) return chain.proceed(request)
        val urls = listOf(
            request.url,
            request.url.newBuilder().setQueryParameter("v", "1").build(),
            request.url.newBuilder().host("rx.rzyn.net").build(),
        ).distinct()
        for (url in urls.dropLast(1)) {
            val response = try {
                chain.proceed(request.newBuilder().url(url).build())
            } catch (error: IOException) {
                if (chain.call().isCanceled()) throw error
                continue
            }
            if (response.isSuccessful || response.code == 429) return response
            response.close()
        }
        return chain.proceed(request.newBuilder().url(urls.last()).build())
    }
}
