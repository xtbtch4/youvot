package com.example.data.remote

import com.example.model.SubtitleCue
import com.example.model.SubtitleTrack
import com.example.model.VideoDetails
import com.example.model.VideoItem
import com.example.util.SubtitleParser
import com.example.util.YouTubeUrlParser
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

class YouTubeDataRepository {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val pipedInstances = listOf(
        "https://api.piped.private.coffee",
        "https://pipedapi.adminforge.de",
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.ducks.party",
    )

    private val invidiousInstances = listOf(
        "https://inv.nadeko.net",
        "https://invidious.nerdvpn.de",
        "https://yewtu.be",
    )

    suspend fun fetchTrending(region: String = "US"): Result<Pair<List<VideoItem>, String>> =
        withContext(Dispatchers.IO) {
            val cleanRegion = region.uppercase().take(2).ifEmpty { "US" }
            var lastError: Throwable? = null

            for (host in pipedInstances) {
                try {
                    val body = httpGet("$host/trending?region=$cleanRegion")
                    val array = JSONArray(body)
                    val items = parsePipedVideoList(array)
                    if (items.isNotEmpty()) {
                        return@withContext Result.success(items to host.removePrefix("https://"))
                    }
                } catch (t: Throwable) {
                    lastError = t
                }
            }

            for (host in invidiousInstances) {
                try {
                    val body = httpGet("$host/api/v1/trending?region=$cleanRegion")
                    val array = JSONArray(body)
                    val items = parseInvidiousVideoList(array)
                    if (items.isNotEmpty()) {
                        return@withContext Result.success(items to host.removePrefix("https://"))
                    }
                } catch (t: Throwable) {
                    lastError = t
                }
            }

            Result.failure(
                lastError ?: IllegalStateException("Серверы ленты YouTube временно недоступны")
            )
        }

    suspend fun searchVideos(query: String): Result<Pair<List<VideoItem>, String>> =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            var lastError: Throwable? = null

            for (host in pipedInstances) {
                try {
                    val body = httpGet("$host/search?q=$encoded&filter=videos")
                    val json = JSONObject(body)
                    val itemsArray = json.optJSONArray("items") ?: JSONArray()
                    val items = parsePipedVideoList(itemsArray)
                    if (items.isNotEmpty()) {
                        return@withContext Result.success(items to host.removePrefix("https://"))
                    }
                } catch (t: Throwable) {
                    lastError = t
                }
            }

            for (host in invidiousInstances) {
                try {
                    val body = httpGet("$host/api/v1/search?q=$encoded&type=video")
                    val array = JSONArray(body)
                    val items = parseInvidiousVideoList(array)
                    if (items.isNotEmpty()) {
                        return@withContext Result.success(items to host.removePrefix("https://"))
                    }
                } catch (t: Throwable) {
                    lastError = t
                }
            }

            Result.failure(lastError ?: IllegalStateException("Не удалось выполнить поиск"))
        }

    suspend fun fetchVideoDetails(videoId: String): Result<VideoDetails> =
        withContext(Dispatchers.IO) {
            // 1. Try Piped streams endpoint (gives full metadata + real caption tracks)
            for (host in pipedInstances) {
                try {
                    val body = httpGet("$host/streams/$videoId")
                    val json = JSONObject(body)
                    val title = json.optString("title")
                    if (title.isBlank()) continue
                    val tracks = mutableListOf<SubtitleTrack>()
                    val subs = json.optJSONArray("subtitles") ?: JSONArray()
                    for (i in 0 until subs.length()) {
                        val s = subs.optJSONObject(i) ?: continue
                        val url = s.optString("url")
                        if (url.isBlank()) continue
                        tracks.add(
                            SubtitleTrack(
                                code = s.optString("code", "en"),
                                name = s.optString("name", s.optString("code", "Subtitles")),
                                url = url,
                                mimeType = s.optString("mimeType", "text/vtt"),
                                isAutoGenerated = s.optBoolean("autoGenerated", false),
                            )
                        )
                    }
                    val audioStreams = json.optJSONArray("audioStreams")
                    val bestAudio = audioStreams?.optJSONObject(0)?.optString("url")?.ifBlank { null }
                    val item = VideoItem(
                        id = videoId,
                        title = title,
                        channelName = json.optString("uploader", "YouTube"),
                        thumbnailUrl = json.optString("thumbnailUrl").ifBlank { YouTubeUrlParser.thumbnailUrl(videoId) },
                        durationSec = json.optLong("duration", 0L),
                        viewCount = json.optLong("views", 0L),
                        uploadedText = json.optString("uploadDate", ""),
                    )
                    return@withContext Result.success(
                        VideoDetails(
                            item = item,
                            description = json.optString("description", "").take(2500),
                            subtitles = tracks,
                            directAudioUrl = bestAudio,
                            sourceInstance = host.removePrefix("https://"),
                        )
                    )
                } catch (_: Throwable) {
                    // Try next instance
                }
            }

            // 2. Try Invidious video endpoint
            for (host in invidiousInstances) {
                try {
                    val body = httpGet("$host/api/v1/videos/$videoId")
                    val json = JSONObject(body)
                    val title = json.optString("title")
                    if (title.isBlank()) continue
                    val tracks = mutableListOf<SubtitleTrack>()
                    val captions = json.optJSONArray("captions") ?: JSONArray()
                    for (i in 0 until captions.length()) {
                        val c = captions.optJSONObject(i) ?: continue
                        val rawUrl = c.optString("url")
                        if (rawUrl.isBlank()) continue
                        val fullUrl = if (rawUrl.startsWith("http")) rawUrl else "$host$rawUrl"
                        tracks.add(
                            SubtitleTrack(
                                code = c.optString("language_code", "en"),
                                name = c.optString("label", "Subtitles"),
                                url = fullUrl,
                                mimeType = "text/vtt",
                                isAutoGenerated = c.optString("label").contains("auto", ignoreCase = true),
                            )
                        )
                    }
                    val item = VideoItem(
                        id = videoId,
                        title = title,
                        channelName = json.optString("author", "YouTube"),
                        thumbnailUrl = YouTubeUrlParser.thumbnailUrl(videoId),
                        durationSec = json.optLong("lengthSeconds", 0L),
                        viewCount = json.optLong("viewCount", 0L),
                        uploadedText = json.optString("publishedText", ""),
                    )
                    return@withContext Result.success(
                        VideoDetails(
                            item = item,
                            description = json.optString("description", "").take(2500),
                            subtitles = tracks,
                            sourceInstance = host.removePrefix("https://"),
                        )
                    )
                } catch (_: Throwable) {
                    // Try next instance
                }
            }

            // 3. Fallback: official YouTube oEmbed endpoint for basic title/channel metadata
            try {
                val watchEncoded = URLEncoder.encode(YouTubeUrlParser.watchUrl(videoId), "UTF-8")
                val body = httpGet("https://www.youtube.com/oembed?url=$watchEncoded&format=json")
                val json = JSONObject(body)
                return@withContext Result.success(
                    VideoDetails(
                        item = VideoItem(
                            id = videoId,
                            title = json.optString("title", "Видео $videoId"),
                            channelName = json.optString("author_name", "YouTube"),
                            thumbnailUrl = json.optString("thumbnail_url")
                                .ifBlank { YouTubeUrlParser.thumbnailUrl(videoId) },
                        ),
                        description = "",
                        subtitles = emptyList(),
                        sourceInstance = "youtube.com/oembed",
                    )
                )
            } catch (_: Throwable) {
                Result.success(
                    VideoDetails(
                        item = VideoItem(
                            id = videoId,
                            title = "Видео $videoId",
                            channelName = "YouTube",
                            thumbnailUrl = YouTubeUrlParser.thumbnailUrl(videoId),
                        ),
                        sourceInstance = "direct",
                    )
                )
            }
        }

    suspend fun fetchSubtitles(track: SubtitleTrack): Result<List<SubtitleCue>> =
        withContext(Dispatchers.IO) {
            try {
                val raw = httpGet(track.url)
                val cues = SubtitleParser.parse(raw)
                if (cues.isEmpty()) {
                    Result.failure(IllegalStateException("Файл субтитров пуст"))
                } else {
                    Result.success(cues)
                }
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    private fun parsePipedVideoList(array: JSONArray): List<VideoItem> {
        val list = mutableListOf<VideoItem>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val type = obj.optString("type", "stream")
            if (type.isNotEmpty() && type != "stream") continue
            val url = obj.optString("url")
            val id = YouTubeUrlParser.extractVideoId(url)
                ?: url.substringAfter("v=", "").substringBefore("&").takeIf { it.length == 11 }
                ?: continue
            val title = obj.optString("title").trim()
            if (title.isEmpty()) continue
            list.add(
                VideoItem(
                    id = id,
                    title = title,
                    channelName = obj.optCleanString("uploaderName", "YouTube"),
                    thumbnailUrl = obj.optCleanString("thumbnail")
                        .ifBlank { YouTubeUrlParser.thumbnailUrl(id) },
                    durationSec = obj.optLong("duration", 0L).coerceAtLeast(0L),
                    viewCount = obj.optLong("views", 0L).coerceAtLeast(0L),
                    uploadedText = obj.optCleanString("uploadedDate"),
                )
            )
        }
        return list
    }

    private fun parseInvidiousVideoList(array: JSONArray): List<VideoItem> {
        val list = mutableListOf<VideoItem>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("videoId").takeIf { it.length == 11 } ?: continue
            val title = obj.optString("title").trim()
            if (title.isEmpty()) continue
            list.add(
                VideoItem(
                    id = id,
                    title = title,
                    channelName = obj.optCleanString("author", "YouTube"),
                    thumbnailUrl = YouTubeUrlParser.thumbnailUrl(id),
                    durationSec = obj.optLong("lengthSeconds", 0L).coerceAtLeast(0L),
                    viewCount = obj.optLong("viewCount", 0L).coerceAtLeast(0L),
                    uploadedText = obj.optCleanString("publishedText"),
                )
            )
        }
        return list
    }

    private fun JSONObject.optCleanString(key: String, fallback: String = ""): String {
        if (isNull(key)) return fallback
        val value = optString(key, "").trim()
        return if (value.isEmpty() || value.equals("null", ignoreCase = true)) fallback else value
    }

    private fun httpGet(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "NewTubeVOT/1.0 (Android)")
            .header("Accept", "application/json, text/vtt, text/plain, */*")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} от $url")
            }
            return resp.body?.string().orEmpty()
        }
    }
}
