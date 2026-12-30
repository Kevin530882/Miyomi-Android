package mihon.feature.javascript

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.ByteArrayOutputStream

/** Pixel permutation only: the descriptor never executes source-supplied code. */
@Serializable
internal data class JsImageTiles(val type: String, val columns: Int, val rows: Int, val tiles: List<Int>) {
    init {
        require(type == "tiles" && columns in 1..64 && rows in 1..64) { "Unsupported image transform" }
        require(tiles.size == columns * rows && tiles.toSet() == (tiles.indices).toSet()) {
            "Image tiles must form a complete permutation"
        }
    }

    fun fragment(): String = "miyomi-tiles=" + Json.encodeToString(this)

    companion object {
        fun fromFragment(value: String?): JsImageTiles? = value?.takeIf { it.startsWith("miyomi-tiles=") }
            ?.let { Json.decodeFromString<JsImageTiles>(it.removePrefix("miyomi-tiles=")) }
    }
}

internal object JsTileImageInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val transform = chain.request().tag(JsImageTiles::class.java) ?: return chain.proceed(chain.request())
        // Transformed PNG bytes cannot be resumed against ranges of the original image.
        val response = chain.proceed(chain.request().newBuilder().removeHeader("Range").build())
        if (!response.isSuccessful) return response
        return response.use {
            require(it.code == 200) { "Image transform requires the complete image response" }
            val bytes = it.body.byteStream().readBytesBounded(32 * 1024 * 1024)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            require(
                bounds.outWidth > 0 && bounds.outHeight > 0 &&
                    bounds.outWidth.toLong() * bounds.outHeight <= 32_000_000,
            ) {
                "Transformed image dimensions exceed limits"
            }
            val source = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) { "Invalid image" }
            try {
                val width = source.width / transform.columns
                val height = source.height / transform.rows
                require(width > 0 && height > 0) { "Image smaller than tile grid" }
                val output = Bitmap.createBitmap(
                    width * transform.columns,
                    height * transform.rows,
                    Bitmap.Config.ARGB_8888,
                )
                try {
                    val canvas = Canvas(output)
                    transform.tiles.forEachIndexed { index, destination ->
                        val x = index % transform.columns * width
                        val y = index / transform.columns * height
                        val dx = destination % transform.columns * width
                        val dy = destination / transform.columns * height
                        canvas.drawBitmap(
                            source,
                            Rect(x, y, x + width, y + height),
                            Rect(dx, dy, dx + width, dy + height),
                            null,
                        )
                    }
                    val buffer = ByteArrayOutputStream()
                    check(output.compress(Bitmap.CompressFormat.PNG, 100, buffer))
                    it.newBuilder().removeHeader(
                        "Content-Encoding",
                    ).removeHeader("Content-Length").removeHeader("Content-Range")
                        .header(
                            "Content-Type",
                            "image/png",
                        ).body(buffer.toByteArray().toResponseBody("image/png".toMediaType())).build()
                } finally {
                    output.recycle()
                }
            } finally {
                source.recycle()
            }
        }
    }
}
