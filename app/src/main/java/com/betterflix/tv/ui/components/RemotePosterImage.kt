package com.betterflix.tv.ui.components

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

private object PosterCache {
    val lru = LruCache<String, ImageBitmap>(160)
    val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
}

@Composable
fun RemotePosterImage(
    url: String,
    referer: String = "",
    cookie: String = "",
    modifier: Modifier = Modifier
) {
    var bitmap by remember(url) { mutableStateOf(if (url.isNotBlank()) PosterCache.lru.get(url) else null) }

    LaunchedEffect(url, cookie) {
        if (url.isBlank() || bitmap != null) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            try {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64; rv:136.0) Gecko/20100101 Firefox/136.0")
                    .header("Accept", "image/avif,image/webp,image/png,image/jpeg,image/*;q=0.8")
                if (referer.isNotBlank()) {
                    reqBuilder.header("Referer", referer)
                }
                if (cookie.isNotBlank()) {
                    reqBuilder.header("Cookie", cookie)
                }
                PosterCache.client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val ct = resp.header("Content-Type").orEmpty().lowercase()
                    if (ct.contains("text/html")) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    if (bytes.size < 128) return@use null
                    val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        runCatching {
                            val src = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
                            ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                                val w = info.size.width
                                val h = info.size.height
                                if (w > 780 && h > 0) {
                                    decoder.setTargetSize(780, (h * 780f / w).toInt().coerceAtLeast(1))
                                }
                            }
                        }.getOrNull()
                    } else {
                        null
                    } ?: BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    bmp?.asImageBitmap()
                }
            } catch (_: Exception) {
                null
            }
        }
        if (loaded != null) {
            PosterCache.lru.put(url, loaded)
            bitmap = loaded
        }
    }

    Box(
        modifier = modifier.background(
            Brush.linearGradient(listOf(Color(0xFF1D263B), Color(0xFF101624)))
        ),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Default.Movie,
                contentDescription = null,
                tint = Color(0xFF475569)
            )
        }
    }
}
