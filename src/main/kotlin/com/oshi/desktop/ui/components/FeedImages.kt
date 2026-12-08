package com.oshi.desktop.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * __FEED_V2_2026_12_08__ Pictures of public Feed posts (`https://oshi-messenger.com/c/<h>/media/<id>`).
 *
 * They live outside `/v2`, so the privacy relay does not carry them: fetching one shows this
 * computer's IP to the server. Same rule as the phones (iOS b4d95acd3): while the privacy relay is
 * on, nothing is fetched until the reader clicks that picture ([autoLoad] false); a copy already in
 * memory still shows. Only https on oshi-messenger.com / .org, ≤ 12 MB, decoded off the UI thread
 * and kept in a small in-memory LRU (never written to disk).
 */
object FeedImages {
    private val HOSTS = setOf("oshi-messenger.com", "www.oshi-messenger.com", "oshi-messenger.org", "www.oshi-messenger.org")
    private const val MAX_BYTES = 12 * 1024 * 1024
    private const val CACHE = 120

    /** Tests and screenshots install a fetcher; null = the network. */
    @Volatile var fetcher: ((String) -> ByteArray?)? = null

    /** False while the privacy relay (OHTTP) is on: click to load. */
    @Volatile var autoLoadOverride: Boolean? = null

    val autoLoad: Boolean get() = autoLoadOverride ?: !runCatching { com.oshi.desktop.net.DesktopOhttp.isEnabled() }.getOrDefault(false)

    private val cache = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > CACHE
    }

    fun cached(url: String): ImageBitmap? = synchronized(cache) { cache[url] }

    fun allowed(url: String): Boolean = runCatching {
        val u = URI(url)
        u.scheme == "https" && u.host?.lowercase() in HOSTS
    }.getOrDefault(false)

    private val client by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build() }

    /** Blocking: bytes → bitmap, or null. */
    fun load(url: String): ImageBitmap? {
        cached(url)?.let { return it }
        if (!allowed(url) && fetcher == null) return null
        val bytes = fetcher?.invoke(url) ?: runCatching {
            val r = client.send(HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(20)).GET().build(), HttpResponse.BodyHandlers.ofInputStream())
            if (r.statusCode() !in 200..299) null else r.body().use { it.readNBytes(MAX_BYTES + 1) }.takeIf { it.size <= MAX_BYTES }
        }.getOrNull() ?: return null
        val bmp = runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull() ?: return null
        synchronized(cache) { cache[url] = bmp }
        return bmp
    }
}

/** The picture at [url]: cached, auto-loaded, or loaded when [requested] (click to load). */
@Composable
fun rememberFeedImage(url: String?, requested: Boolean): ImageBitmap? {
    var bmp by remember(url) { mutableStateOf(url?.let { FeedImages.cached(it) }) }
    val go = url != null && bmp == null && (FeedImages.autoLoad || requested)
    LaunchedEffect(url, go) {
        if (!go || url == null) return@LaunchedEffect
        bmp = withContext(Dispatchers.IO) { FeedImages.load(url) }
    }
    return bmp
}
