package com.convx.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.convx.music.LocalPlayerConnection
import com.convx.music.models.MediaMetadata
import com.convx.music.playback.queues.YouTubeQueue
import com.music.innertube.YouTube
import com.music.innertube.models.WatchEndpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

private data class VideoHomeItem(
    val id: String,
    val title: String,
    val channel: String,
    val thumbnail: String,
    val views: String,
)

@Composable
fun YouTubeVideoHomeScreen() {
    val player = LocalPlayerConnection.current
    var videos by remember { mutableStateOf<List<VideoHomeItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }

    fun text(node: JsonElement?): String? {
        val obj = node as? JsonObject ?: return (node as? JsonPrimitive)?.contentOrNull
        obj["simpleText"]?.jsonPrimitive?.contentOrNull?.let { return it }
        obj["content"]?.jsonPrimitive?.contentOrNull?.let { return it }
        return (obj["runs"] as? JsonArray)?.joinToString("") {
            val run = it as? JsonObject
            text(run?.get("text") ?: run?.get("content")).orEmpty()
        }?.takeIf { it.isNotBlank() }
    }

    fun findTextField(node: JsonElement?, vararg names: String): String? {
        when (node) {
            is JsonObject -> {
                for (name in names) {
                    node[name]?.let { value ->
                        text(value)?.takeIf { it.isNotBlank() }?.let { return it }
                    }
                }
                node.values.forEach { child ->
                    findTextField(child, *names)?.let { return it }
                }
            }
            is JsonArray -> node.forEach { child ->
                findTextField(child, *names)?.let { return it }
            }
            else -> Unit
        }
        return null
    }

    fun findVideoId(node: JsonElement?): String? {
        when (node) {
            is JsonObject -> {
                for (key in listOf("videoId", "contentId")) {
                    val value = node[key]?.jsonPrimitive?.contentOrNull
                    if (!value.isNullOrBlank() && value.matches(Regex("[A-Za-z0-9_-]{11}"))) return value
                }
                node["watchEndpoint"]?.jsonObject?.get("videoId")?.jsonPrimitive?.contentOrNull
                    ?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }?.let { return it }
                node.values.forEach { child -> findVideoId(child)?.let { return it } }
            }
            is JsonArray -> node.forEach { child -> findVideoId(child)?.let { return it } }
            else -> Unit
        }
        return null
    }

    fun bestImage(node: JsonElement?): String? {
        if (node == null) return null
        val urls = mutableListOf<Pair<Int, String>>()
        fun collect(value: JsonElement) {
            when (value) {
                is JsonObject -> {
                    val url = value["url"]?.jsonPrimitive?.contentOrNull
                    if (!url.isNullOrBlank() && (url.startsWith("https://") || url.startsWith("http://"))) {
                        urls += ((value["width"]?.jsonPrimitive?.intOrNull ?: 0) to url)
                    }
                    value.values.forEach(::collect)
                }
                is JsonArray -> value.forEach(::collect)
                else -> Unit
            }
        }
        collect(node)
        return urls.maxByOrNull { it.first }?.second
    }

    fun walk(node: JsonElement, output: MutableList<VideoHomeItem>) {
        when (node) {
            is JsonObject -> {
                val renderer = node["videoRenderer"] as? JsonObject
                    ?: node["gridVideoRenderer"] as? JsonObject
                    ?: node["reelItemRenderer"] as? JsonObject
                val lockup = node["lockupViewModel"] as? JsonObject
                if (renderer != null) {
                    val id = renderer["videoId"]?.jsonPrimitive?.contentOrNull
                    val title = text(renderer["title"]).orEmpty()
                    val channel = text(renderer["ownerText"] ?: renderer["shortBylineText"]).orEmpty()
                    val views = text(renderer["viewCountText"]).orEmpty()
                    val thumb = bestImage(renderer["thumbnail"])
                    if (!id.isNullOrBlank() && title.isNotBlank() && !thumb.isNullOrBlank() && output.none { it.id == id }) {
                        output += VideoHomeItem(id, title, channel, thumb, views)
                    }
                } else if (lockup != null) {
                    // YouTube's 2026 WEB feed increasingly uses lockupViewModel instead
                    // of videoRenderer. Read its contentId/title/image structure as well.
                    val id = findVideoId(lockup)
                    val metadata = lockup["metadata"]?.jsonObject?.get("lockupMetadataViewModel")
                    val title = text(metadata?.jsonObject?.get("title"))
                        ?: findTextField(lockup, "title", "headline", "videoTitle").orEmpty()
                    val rows = metadata?.jsonObject?.get("metadata")?.jsonObject
                        ?.get("contentMetadataViewModel")?.jsonObject?.get("metadataRows") as? JsonArray
                    val parts = rows.orEmpty().flatMap { row ->
                        row.jsonObject["metadataParts"]?.jsonArray.orEmpty().mapNotNull { part ->
                            text(part.jsonObject["text"])
                        }
                    }
                    val views = parts.firstOrNull { it.contains("view", true) || it.matches(Regex(".*\\d.*")) }.orEmpty()
                    val channel = parts.firstOrNull { it != views && !it.contains("ago", true) }.orEmpty()
                    val thumb = bestImage(lockup["contentImage"]) ?: bestImage(lockup)
                    if (!id.isNullOrBlank() && title.isNotBlank() && !thumb.isNullOrBlank() && output.none { it.id == id }) {
                        output += VideoHomeItem(id, title, channel, thumb, views)
                    }
                }
                // Generic fallback for YouTube's evolving WEB response renderers.
                // Any 11-character video id paired with a title and thumbnail is a playable feed item.
                if (renderer == null && lockup == null) {
                    val id = findVideoId(node)
                    val title = findTextField(node, "title", "headline", "videoTitle").orEmpty()
                    val thumb = bestImage(node)
                    if (!id.isNullOrBlank() && title.isNotBlank() && !thumb.isNullOrBlank() &&
                        output.none { it.id == id }
                    ) {
                        val channel = findTextField(node, "ownerText", "shortBylineText", "channelName").orEmpty()
                        val views = findTextField(node, "viewCountText", "videoCountText").orEmpty()
                        output += VideoHomeItem(id, title, channel, thumb, views)
                    }
                }
                node.values.forEach { walk(it, output) }
            }
            is JsonArray -> node.forEach { walk(it, output) }
            else -> Unit
        }
    }

    LaunchedEffect(refreshKey) {
        loading = true
        error = null
        try {
            val found = withContext(Dispatchers.IO) {
                val homeRaw = YouTube.browseYouTubeVideosRaw()
                val homeItems = mutableListOf<VideoHomeItem>()
                walk(Json.parseToJsonElement(homeRaw), homeItems)
                if (homeItems.isNotEmpty()) {
                    homeItems
                } else {
                    // Guest home browse can return an unsupported or empty renderer layout.
                    // Fall back to the standard YouTube video search endpoint.
                    val searchRaw = YouTube.searchYouTubeVideosRaw("popular videos")
                    val searchItems = mutableListOf<VideoHomeItem>()
                    walk(Json.parseToJsonElement(searchRaw), searchItems)
                    searchItems
                }
            }
            videos = found.distinctBy { it.id }
            if (videos.isEmpty()) error = "YouTube Home और video search दोनों से वीडियो नहीं मिले। Network या YouTube response की जाँच जरूरी है।"
        } catch (e: Exception) {
            error = e.message ?: "YouTube feed लोड नहीं हो सकी"
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("YouTube", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.weight(1f))
            Text("VIDEOS", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            videos.isEmpty() -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(error ?: "कोई वीडियो नहीं मिला")
                Spacer(Modifier.height(12.dp))
                Button(onClick = {
                    videos = emptyList()
                    loading = true
                    error = null
                    refreshKey++
                }) { Text("Retry") }
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                items(videos, key = { it.id }) { video ->
                    Column(Modifier.fillMaxWidth().clickable {
                        player?.playQueue(
                            YouTubeQueue(
                                WatchEndpoint(videoId = video.id),
                                MediaMetadata(
                                    id = video.id,
                                    title = video.title,
                                    artists = listOf(MediaMetadata.Artist(null, video.channel.ifBlank { "YouTube" })),
                                    duration = -1,
                                    thumbnailUrl = video.thumbnail,
                                    musicVideoType = "MUSIC_VIDEO_TYPE_OMV"
                                )
                            )
                        )
                    }) {
                        AsyncImage(
                            model = video.thumbnail,
                            contentDescription = video.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                        Text(video.title, style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 9.dp))
                        Text(
                            listOf(video.channel, video.views).filter { it.isNotBlank() }.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }

}
