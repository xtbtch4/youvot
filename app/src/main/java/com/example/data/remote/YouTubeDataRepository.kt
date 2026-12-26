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

    private val fastClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val pipedInstances = listOf(
        "https://api.piped.private.coffee",
        "https://pipedapi.kavin.rocks",
        "https://pipedapi-libre.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://pipedapi.leptons.xyz",
        "https://pipedapi.nosebs.ru",
        "https://piped-api.privacy.com.de",
        "https://api.piped.yt",
        "https://pipedapi.owo.si",
        "https://pipedapi.ducks.party",
    )

    private val defaultInvidiousInstances = listOf(
        "https://inv.nadeko.net",
        "https://invidious.nerdvpn.de",
        "https://yt.chocolatemoo53.com",
        "https://invidious.tiekoetter.com",
    )

    @Volatile
    private var cachedInvidiousHosts: List<String> = emptyList()

    @Volatile
    private var cachedInvidiousAtMs: Long = 0L

    fun getKnownInvidiousHosts(): List<String> {
        val merged = (cachedInvidiousHosts + defaultInvidiousInstances).distinct()
        return merged.ifEmpty { defaultInvidiousInstances }
    }

    private fun refreshInvidiousHostsIfStale(): List<String> {
        val now = System.currentTimeMillis()
        if (cachedInvidiousHosts.isNotEmpty() && now - cachedInvidiousAtMs < TimeUnit.MINUTES.toMillis(15)) {
            return getKnownInvidiousHosts()
        }
        try {
            val raw = httpGet("https://api.invidious.io/instances.json?sort_by=type,users", useFastClient = true)
            val arr = JSONArray(raw)
            val found = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val entry = arr.optJSONArray(i) ?: continue
                val meta = entry.optJSONObject(1) ?: continue
                if (!meta.optCleanString("type").equals("https", ignoreCase = true)) continue
                if (!meta.optBoolean("api", false)) continue
                val uri = meta.optCleanString("uri").trimEnd('/')
                if (uri.startsWith("https://")) {
                    found.add(uri)
                }
                if (found.size >= 8) break
            }
            if (found.isNotEmpty()) {
                cachedInvidiousHosts = found
                cachedInvidiousAtMs = now
            }
        } catch (_: Throwable) {
            // Keep default list
        }
        return getKnownInvidiousHosts()
    }

    suspend fun fetchTrending(region: String = "US"): Result<Pair<List<VideoItem>, String>> =
        withContext(Dispatchers.IO) {
            val cleanRegion = region.uppercase().take(2).ifEmpty { "US" }
            var lastError: Throwable? = null

            for (host in pipedInstances) {
                try {
                    val body = httpGet("$host/trending?region=$cleanRegion", useFastClient = true)
                    val array = JSONArray(body)
                    val items = parsePipedVideoList(array)
                    if (items.isNotEmpty()) {
                        return@withContext Result.success(items to host.removePrefix("https://"))
                    }
                } catch (t: Throwable) {
                    lastError = t
                }
            }

            val invHosts = refreshInvidiousHostsIfStale()
            for (host in invHosts) {
                try {
                    val body = httpGet("$host/api/v1/trending?region=$cleanRegion", useFastClient = true)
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
                    val body = httpGet("$host/search?q=$encoded&filter=videos", useFastClient = true)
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

            val invHosts = refreshInvidiousHostsIfStale()
            for (host in invHosts) {
                try {
                    val body = httpGet("$host/api/v1/search?q=$encoded&type=video", useFastClient = true)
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
            val invHosts = refreshInvidiousHostsIfStale()
            val deadlineMs = System.currentTimeMillis() + 14_000L

            // 1. Try Invidious first because it supports proxied streams (local=true) and reliable /api/v1/captions
            for (host in invHosts.take(4)) {
                if (System.currentTimeMillis() > deadlineMs) break
                try {
                    val body = httpGet("$host/api/v1/videos/$videoId?local=true", useFastClient = true)
                    val json = JSONObject(body)
                    val title = json.optCleanString("title")
                    if (title.isBlank()) continue
                    val isLive = json.optBoolean("liveNow", false)
                    val tracks = parseInvidiousCaptions(host, json.optJSONArray("captions"))
                        .ifEmpty { if (!isLive) fetchInvidiousCaptionsEndpoint(host, videoId) else emptyList() }
                        .ifEmpty { if (!isLive) scrapeYouTubeCaptionTracks(videoId) else emptyList() }

                    val formatStreams = json.optJSONArray("formatStreams")
                    val directVideoUrl = pickInvidiousStreamUrl(host, formatStreams)
                        ?: if (!isLive) "$host/latest_version?id=$videoId&itag=18&local=true" else null

                    val item = VideoItem(
                        id = videoId,
                        title = title,
                        channelName = json.optCleanString("author", "YouTube"),
                        thumbnailUrl = YouTubeUrlParser.thumbnailUrl(videoId),
                        durationSec = json.optLong("lengthSeconds", 0L).coerceAtLeast(0L),
                        viewCount = json.optLong("viewCount", 0L).coerceAtLeast(0L),
                        uploadedText = json.optCleanString("publishedText"),
                    )
                    return@withContext Result.success(
                        VideoDetails(
                            item = item,
                            description = json.optCleanString("description").take(2500),
                            subtitles = tracks,
                            directVideoUrl = directVideoUrl,
                            sourceInstance = host.removePrefix("https://"),
                            invidiousHost = host,
                            isLive = isLive,
                        )
                    )
                } catch (_: Throwable) {
                    // Try next instance
                }
            }

            // 2. Try Piped streams endpoint (gives metadata, direct HLS/MP4 stream URL, and caption tracks)
            for (host in pipedInstances.take(5)) {
                if (System.currentTimeMillis() > deadlineMs) break
                try {
                    val body = httpGet("$host/streams/$videoId", useFastClient = true)
                    val json = JSONObject(body)
                    val title = json.optCleanString("title")
                    if (title.isBlank()) continue
                    val isLive = json.optBoolean("livestream", false)
                    val tracks = mutableListOf<SubtitleTrack>()
                    val subs = json.optJSONArray("subtitles") ?: JSONArray()
                    for (i in 0 until subs.length()) {
                        val s = subs.optJSONObject(i) ?: continue
                        val rawUrl = s.optCleanString("url")
                        if (rawUrl.isBlank()) continue
                        val fullUrl = if (rawUrl.startsWith("http")) rawUrl else "$host$rawUrl"
                        tracks.add(
                            SubtitleTrack(
                                code = s.optCleanString("code", "en"),
                                name = s.optCleanString("name", s.optCleanString("code", "Subtitles")),
                                url = fullUrl,
                                mimeType = s.optCleanString("mimeType", "text/vtt"),
                                isAutoGenerated = s.optBoolean("autoGenerated", false),
                            )
                        )
                    }
                    val directVideoUrl = pickPipedMuxedStreamUrl(json)
                    val audioStreams = json.optJSONArray("audioStreams")
                    val bestAudio = audioStreams?.optJSONObject(0)?.optCleanString("url")?.ifBlank { null }
                    val finalTracks = if (tracks.isEmpty() && !isLive) {
                        scrapeYouTubeCaptionTracks(videoId)
                    } else {
                        tracks
                    }
                    val item = VideoItem(
                        id = videoId,
                        title = title,
                        channelName = json.optCleanString("uploader", "YouTube"),
                        thumbnailUrl = json.optCleanString("thumbnailUrl")
                            .ifBlank { YouTubeUrlParser.thumbnailUrl(videoId) },
                        durationSec = json.optLong("duration", 0L).coerceAtLeast(0L),
                        viewCount = json.optLong("views", 0L).coerceAtLeast(0L),
                        uploadedText = json.optCleanString("uploadDate"),
                    )
                    return@withContext Result.success(
                        VideoDetails(
                            item = item,
                            description = json.optCleanString("description").take(2500),
                            subtitles = finalTracks,
                            directVideoUrl = directVideoUrl,
                            directAudioUrl = bestAudio,
                            sourceInstance = host.removePrefix("https://"),
                            invidiousHost = invHosts.firstOrNull(),
                            isLive = isLive,
                        )
                    )
                } catch (_: Throwable) {
                    // Try next instance
                }
            }

            // 3. Fallback: YouTube oEmbed + direct watch-page captionTracks scrape
            val scrapedTracks = scrapeYouTubeCaptionTracks(videoId)
            val fallbackInvHost = invHosts.firstOrNull()
            try {
                val watchEncoded = URLEncoder.encode(YouTubeUrlParser.watchUrl(videoId), "UTF-8")
                val body = httpGet("https://www.youtube.com/oembed?url=$watchEncoded&format=json", useFastClient = true)
                val json = JSONObject(body)
                return@withContext Result.success(
                    VideoDetails(
                        item = VideoItem(
                            id = videoId,
                            title = json.optCleanString("title", "Видео $videoId"),
                            channelName = json.optCleanString("author_name", "YouTube"),
                            thumbnailUrl = json.optCleanString("thumbnail_url")
                                .ifBlank { YouTubeUrlParser.thumbnailUrl(videoId) },
                        ),
                        description = "",
                        subtitles = scrapedTracks,
                        directVideoUrl = null,
                        sourceInstance = "youtube.com",
                        invidiousHost = fallbackInvHost,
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
                        subtitles = scrapedTracks,
                        directVideoUrl = null,
                        sourceInstance = "direct",
                        invidiousHost = fallbackInvHost,
                    )
                )
            }
        }

    private fun parseInvidiousCaptions(host: String, captions: JSONArray?): List<SubtitleTrack> {
        if (captions == null) return emptyList()
        val tracks = mutableListOf<SubtitleTrack>()
        for (i in 0 until captions.length()) {
            val c = captions.optJSONObject(i) ?: continue
            val rawUrl = c.optCleanString("url")
            if (rawUrl.isBlank()) continue
            val fullUrl = if (rawUrl.startsWith("http")) rawUrl else "$host$rawUrl"
            tracks.add(
                SubtitleTrack(
                    code = c.optCleanString("language_code", "en"),
                    name = c.optCleanString("label", "Subtitles"),
                    url = fullUrl,
                    mimeType = "text/vtt",
                    isAutoGenerated = c.optCleanString("label").contains("auto", ignoreCase = true),
                )
            )
        }
        return tracks
    }

    private fun fetchInvidiousCaptionsEndpoint(host: String, videoId: String): List<SubtitleTrack> {
        return try {
            val raw = httpGet("$host/api/v1/captions/$videoId", useFastClient = true)
            val json = JSONObject(raw)
            parseInvidiousCaptions(host, json.optJSONArray("captions"))
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun pickPipedMuxedStreamUrl(json: JSONObject): String? {
        val videoStreams = json.optJSONArray("videoStreams")
        if (videoStreams != null) {
            var bestUrl: String? = null
            var bestHeight = -1
            for (i in 0 until videoStreams.length()) {
                val stream = videoStreams.optJSONObject(i) ?: continue
                if (stream.optBoolean("videoOnly", true)) continue
                val url = stream.optCleanString("url")
                if (!url.startsWith("https://")) continue
                val height = stream.optInt("height", 360)
                val qualityScore = if (height in 360..720) height + 1000 else height
                if (qualityScore > bestHeight) {
                    bestHeight = qualityScore
                    bestUrl = url
                }
            }
            if (bestUrl != null) return bestUrl
        }
        val hls = json.optCleanString("hls")
        return hls.takeIf { it.startsWith("https://") }
    }

    private fun pickInvidiousStreamUrl(host: String, formatStreams: JSONArray?): String? {
        if (formatStreams == null) return null
        var bestUrl: String? = null
        var bestRank = -1
        for (i in 0 until formatStreams.length()) {
            val s = formatStreams.optJSONObject(i) ?: continue
            val rawUrl = s.optCleanString("url")
            val url = when {
                rawUrl.startsWith("https://") -> rawUrl
                rawUrl.startsWith("/") -> "$host$rawUrl"
                else -> continue
            }
            val container = s.optCleanString("container")
            val quality = s.optCleanString("qualityLabel")
            val rank = when {
                container == "mp4" && quality.startsWith("720") -> 4
                container == "mp4" && quality.startsWith("360") -> 3
                container == "mp4" -> 2
                else -> 1
            }
            if (rank > bestRank) {
                bestRank = rank
                bestUrl = url
            }
        }
        return bestUrl
    }

    private fun scrapeYouTubeCaptionTracks(videoId: String): List<SubtitleTrack> {
        return try {
            val html = httpGet(
                url = "https://www.youtube.com/watch?v=$videoId&hl=en",
                extraHeaders = mapOf(
                    "Accept-Language" to "en-US,en;q=0.9",
                    "User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
                ),
                useFastClient = true,
            )
            val marker = "\"captionTracks\":"
            val startIdx = html.indexOf(marker)
            if (startIdx == -1) return emptyList()
            val arrayStart = html.indexOf('[', startIdx + marker.length)
            if (arrayStart == -1) return emptyList()

            var depth = 0
            var arrayEnd = -1
            for (i in arrayStart until html.length) {
                when (html[i]) {
                    '[' -> depth++
                    ']' -> {
                        depth--
                        if (depth == 0) {
                            arrayEnd = i
                            break
                        }
                    }
                }
            }
            if (arrayEnd == -1) return emptyList()

            val arr = JSONArray(html.substring(arrayStart, arrayEnd + 1))
            val tracks = mutableListOf<SubtitleTrack>()
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i) ?: continue
                var baseUrl = t.optCleanString("baseUrl")
                    .replace("\\u0026", "&")
                if (!baseUrl.startsWith("https://")) continue
                if (!baseUrl.contains("fmt=")) {
                    baseUrl += "&fmt=vtt"
                }
                val code = t.optCleanString("languageCode", "en")
                val nameObj = t.optJSONObject("name")
                val label = nameObj?.optCleanString("simpleText")
                    ?.ifBlank {
                        nameObj.optJSONArray("runs")?.optJSONObject(0)?.optCleanString("text").orEmpty()
                    }
                    .orEmpty()
                    .ifBlank { code }
                val kind = t.optCleanString("kind")
                tracks.add(
                    SubtitleTrack(
                        code = code,
                        name = label,
                        url = baseUrl,
                        mimeType = "text/vtt",
                        isAutoGenerated = kind == "asr",
                    )
                )
            }
            tracks
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun fetchSubtitles(track: SubtitleTrack): Result<List<SubtitleCue>> =
        withContext(Dispatchers.IO) {
            val urlsToTry = buildList {
                add(track.url)
                if (track.url.contains("timedtext") && !track.url.contains("fmt=")) {
                    add("${track.url}&fmt=vtt")
                }
            }
            var lastError: Throwable? = null
            for (url in urlsToTry) {
                try {
                    val raw = httpGet(
                        url = url,
                        extraHeaders = mapOf(
                            "User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
                        ),
                        useFastClient = true,
                    )
                    val cues = SubtitleParser.parse(raw)
                    if (cues.isNotEmpty()) {
                        return@withContext Result.success(cues)
                    }
                } catch (t: Throwable) {
                    lastError = t
                }
            }
            Result.failure(lastError ?: IllegalStateException("Файл субтитров пуст"))
        }

    private fun parsePipedVideoList(array: JSONArray): List<VideoItem> {
        val list = mutableListOf<VideoItem>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val type = obj.optCleanString("type", "stream")
            if (type.isNotEmpty() && type != "stream") continue
            val url = obj.optCleanString("url")
            val id = YouTubeUrlParser.extractVideoId(url)
                ?: url.substringAfter("v=", "").substringBefore("&").takeIf { it.length == 11 }
                ?: continue
            val title = obj.optCleanString("title")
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
        return list.distinctBy { it.id }
    }

    private fun parseInvidiousVideoList(array: JSONArray): List<VideoItem> {
        val list = mutableListOf<VideoItem>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optCleanString("videoId").takeIf { it.length == 11 } ?: continue
            val title = obj.optCleanString("title")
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
        return list.distinctBy { it.id }
    }

    private fun JSONObject.optCleanString(key: String, fallback: String = ""): String {
        if (isNull(key)) return fallback
        val value = optString(key, "").trim()
        return if (value.isEmpty() || value.equals("null", ignoreCase = true)) fallback else value
    }

    private fun httpGet(
        url: String,
        extraHeaders: Map<String, String> = emptyMap(),
        useFastClient: Boolean = false,
    ): String {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", "NewTubeVOT/1.0 (Android)")
            .header("Accept", "application/json, text/vtt, text/html, text/plain, */*")
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        val activeClient = if (useFastClient) fastClient else client
        activeClient.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} от $url")
            }
            return resp.body?.string().orEmpty()
        }
    }
}
