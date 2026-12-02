package ai.agent44.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * A small image loader for the SDK's screens (avatars, attachments, article and update
 * images), so the SDK needs no image library. Images are fetched without the SDK's
 * headers (the key and identity stay with agent44's API), downsampled to the size asked
 * for, and kept in a memory cache.
 */
internal object ImageLoader {
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    }
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 16).toInt().coerceAtLeast(4 * 1024 * 1024)) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private const val MAX_BYTES = 20 * 1024 * 1024

    suspend fun load(url: String, targetPx: Int): ImageBitmap? {
        val key = "$targetPx|$url"
        cache.get(key)?.let { return it.asImageBitmap() }
        return withContext(Dispatchers.IO) {
            try {
                if (!(url.startsWith("https://") || url.startsWith("http://"))) return@withContext null
                val bytes = client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val body = response.body ?: return@use null
                    if (body.contentLength() > MAX_BYTES) return@use null
                    body.bytes().takeIf { it.size <= MAX_BYTES }
                } ?: return@withContext null
                decode(bytes, targetPx)?.also { cache.put(key, it) }?.asImageBitmap()
            } catch (e: Exception) {
                null
            } catch (e: OutOfMemoryError) {
                null
            }
        }
    }

    fun decode(bytes: ByteArray, targetPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetPx && bounds.outHeight / (sample * 2) >= targetPx / 4) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

/** An image from [url], drawn [placeholder] while it loads and if it fails. */
@Composable
internal fun RemoteImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    targetPx: Int = 512,
    placeholder: @Composable () -> Unit = {},
) {
    val bitmap by produceState<ImageBitmap?>(null, url, targetPx) { value = url?.let { ImageLoader.load(it, targetPx) } }
    val image = bitmap
    if (image == null) {
        Box(modifier.semantics { if (contentDescription != null) this.contentDescription = contentDescription }) { placeholder() }
    } else {
        Image(image, contentDescription, modifier, contentScale = contentScale)
    }
}

/** A local picture (just attached) or null. */
internal fun localBitmap(bytes: ByteArray?, targetPx: Int = 512): ImageBitmap? =
    bytes?.let { runCatching { ImageLoader.decode(it, targetPx)?.asImageBitmap() }.getOrNull() }

