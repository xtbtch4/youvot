package com.example.util

import java.util.Locale

object YouTubeUrlParser {

    private val idPattern = Regex("^[a-zA-Z0-9_-]{11}$")
    private val patterns = listOf(
        Regex("""(?:https?://)?(?:www\.|m\.|music\.)?youtube\.com/watch\?.*?v=([a-zA-Z0-9_-]{11})"""),
        Regex("""(?:https?://)?youtu\.be/([a-zA-Z0-9_-]{11})"""),
        Regex("""(?:https?://)?(?:www\.|m\.)?youtube\.com/shorts/([a-zA-Z0-9_-]{11})"""),
        Regex("""(?:https?://)?(?:www\.|m\.)?youtube\.com/embed/([a-zA-Z0-9_-]{11})"""),
        Regex("""(?:https?://)?(?:www\.|m\.)?youtube\.com/live/([a-zA-Z0-9_-]{11})"""),
    )

    fun extractVideoId(rawInput: String): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        if (idPattern.matches(trimmed)) return trimmed

        for (regex in patterns) {
            val match = regex.find(trimmed)
            if (match != null) return match.groupValues[1]
        }

        // Also handle shared text that contains a YouTube URL mixed with title
        val urlInsideText = Regex("""https?://\S+""").find(trimmed)?.value
        if (urlInsideText != null && urlInsideText != trimmed) {
            return extractVideoId(urlInsideText)
        }
        return null
    }

    fun thumbnailUrl(videoId: String): String =
        "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

    fun watchUrl(videoId: String): String =
        "https://www.youtube.com/watch?v=$videoId"

    fun formatDuration(seconds: Long): String {
        if (seconds <= 0L) return ""
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%d:%02d", m, s)
        }
    }

    fun formatTimestampMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        return formatDuration(totalSec).ifEmpty { "0:00" }
    }

    fun formatViews(views: Long): String {
        if (views <= 0L) return ""
        return when {
            views >= 1_000_000_000L -> String.format(Locale.US, "%.1fB просм.", views / 1_000_000_000.0)
            views >= 1_000_000L -> String.format(Locale.US, "%.1fM просм.", views / 1_000_000.0)
            views >= 1_000L -> String.format(Locale.US, "%.0fK просм.", views / 1_000.0)
            else -> "$views просм."
        }
    }
}
