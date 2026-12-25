package com.creatix.chatapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import com.creatix.chatapp.ui.theme.onReceivedBubble
import com.creatix.chatapp.ui.theme.onSentBubble

data class LinkInfo(val url: String, val title: String, val desc: String, val image: String)

/** معاينة الرابط: بتتجاب من تليفون اللي بيشوف الرسالة (HTTPS بس)، ومتخزنة في الذاكرة. */
object LinkPreviewLoader {
    private val cache = HashMap<String, LinkInfo?>()
    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true).build()
    private val urlRegex = Regex("https://[^\\s]+")

    fun firstUrl(text: String): String? = urlRegex.find(text)?.value?.trimEnd('.', ',', ')', '!', '؟')

    private fun meta(html: String, prop: String): String {
        val r1 = Regex("<meta[^>]+(?:property|name)=[\"']$prop[\"'][^>]*content=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
        val r2 = Regex("<meta[^>]+content=[\"']([^\"']*)[\"'][^>]*(?:property|name)=[\"']$prop[\"']", RegexOption.IGNORE_CASE)
        return (r1.find(html)?.groupValues?.get(1) ?: r2.find(html)?.groupValues?.get(1) ?: "").trim()
    }

    suspend fun load(url: String): LinkInfo? {
        synchronized(cache) { if (cache.containsKey(url)) return cache[url] }
        val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase()
        val blocked = host == null || host == "localhost" || host.endsWith(".local") ||
            Regex("^[0-9.]+$").matches(host) || host.contains(":")
        val info = if (blocked) null else withContext(Dispatchers.IO) {
            try {
                http.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android) Chatapp").build()).execute().use { resp ->
                    val type = resp.header("Content-Type").orEmpty()
                    if (!resp.isSuccessful || !type.contains("html", true)) return@use null
                    val src = resp.body?.source() ?: return@use null
                    src.request(150_000)
                    val html = src.buffer.copy().readUtf8().take(150_000)
                    val title = meta(html, "og:title").ifBlank {
                        Regex("<title[^>]*>([^<]*)</title>", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.trim().orEmpty()
                    }
                    val img = meta(html, "og:image").let { if (it.startsWith("https://")) it else "" }
                    if (title.isBlank()) null else LinkInfo(url, title.take(120), meta(html, "og:description").take(160), img)
                }
            } catch (e: Exception) { null }
        }
        synchronized(cache) { cache[url] = info }
        return info
    }
}

@Composable
fun LinkPreviewCard(text: String, isMine: Boolean) {
    val url = remember(text) { LinkPreviewLoader.firstUrl(text) } ?: return
    var info by remember(url) { mutableStateOf<LinkInfo?>(null) }
    LaunchedEffect(url) { info = LinkPreviewLoader.load(url) }
    val i = info ?: return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(
        Modifier.padding(top = 4.dp).clip(RoundedCornerShape(10.dp))
            .background(if (isMine) MaterialTheme.colorScheme.onSentBubble.copy(alpha = 0.15f) else MaterialTheme.colorScheme.onReceivedBubble.copy(alpha = 0.15f))
            .clickable { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(i.url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    ) {
        if (i.image.isNotBlank()) AsyncImage(model = i.image, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().heightIn(max = 130.dp))
        Column(Modifier.padding(8.dp)) {
            Text(i.title, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (isMine) MaterialTheme.colorScheme.onSentBubble else MaterialTheme.colorScheme.onSurface)
            if (i.desc.isNotBlank()) Text(i.desc, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (isMine) MaterialTheme.colorScheme.onSentBubble.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
