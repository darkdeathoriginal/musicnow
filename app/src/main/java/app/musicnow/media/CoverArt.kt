package app.musicnow.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/** Square cover from the video thumbnail; music uploads keep their artwork in the middle. */
class CoverArt {
    private val http = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build()

    fun load(videoId: String): ByteArray? {
        // the 4:3 sizes (hqdefault, sddefault) have black bars, so only 16:9 ones are used
        for (name in listOf("maxresdefault", "hq720", "mqdefault")) {
            val image = runCatching { fetch("https://i.ytimg.com/vi/$videoId/$name.jpg") }.getOrNull() ?: continue
            return squareJpeg(image)
        }
        return null
    }

    private fun fetch(url: String): Bitmap? =
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (response.isSuccessful) BitmapFactory.decodeStream(response.body.byteStream()) else null
        }

    private fun squareJpeg(image: Bitmap): ByteArray {
        val side = minOf(image.width, image.height)
        val square = Bitmap.createBitmap(image, (image.width - side) / 2, (image.height - side) / 2, side, side)
        return ByteArrayOutputStream().also { square.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }
}
