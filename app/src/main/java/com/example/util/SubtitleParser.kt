package com.example.util

import com.example.model.SubtitleCue

object SubtitleParser {

    private val timeLineRegex = Regex(
        """(\d{1,2}:)?\d{2}:\d{2}[.,]\d{3}\s*-->\s*(\d{1,2}:)?\d{2}:\d{2}[.,]\d{3}"""
    )
    private val xmlTextRegex = Regex(
        """<text\s+start="([0-9.]+)"(?:\s+dur="([0-9.]+)")?[^>]*>(.*?)</text>""",
        setOf(RegexOption.DOT_MATCHES_ALL)
    )
    private val htmlTagRegex = Regex("""<[^>]+>""")

    fun parse(rawContent: String): List<SubtitleCue> {
        val content = rawContent.trimStart('\uFEFF').trim()
        if (content.isEmpty()) return emptyList()

        val rawCues = if (content.contains("<transcript") || content.contains("<text start=")) {
            parseXmlTimedText(content)
        } else {
            parseVttOrSrt(content)
        }
        return deduplicateRollingCues(rawCues)
    }

    private fun parseVttOrSrt(content: String): List<SubtitleCue> {
        val normalized = content.replace("\r\n", "\n").replace("\r", "\n")
        val blocks = normalized.split(Regex("\n{2,}"))
        val cues = mutableListOf<SubtitleCue>()
        var idx = 0

        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            if (lines[0].startsWith("WEBVTT") || lines[0].startsWith("NOTE") || lines[0].startsWith("STYLE")) {
                continue
            }

            val timeIdx = lines.indexOfFirst { timeLineRegex.containsMatchIn(it) }
            if (timeIdx == -1) continue

            val timeLine = lines[timeIdx]
            val parts = timeLine.split("-->")
            if (parts.size < 2) continue

            val startMs = parseTimestampToMs(parts[0].trim())
            val endToken = parts[1].trim().split(Regex("\\s+")).firstOrNull().orEmpty()
            val endMs = parseTimestampToMs(endToken).coerceAtLeast(startMs + 800L)

            val text = lines.drop(timeIdx + 1)
                .joinToString(" ")
                .replace(htmlTagRegex, "")
                .let(::decodeEntities)
                .replace(Regex("\\s+"), " ")
                .trim()

            if (text.isNotEmpty()) {
                cues.add(
                    SubtitleCue(
                        index = idx++,
                        startMs = startMs,
                        endMs = endMs,
                        originalText = text,
                    )
                )
            }
        }
        return cues
    }

    private fun parseXmlTimedText(xml: String): List<SubtitleCue> {
        val cues = mutableListOf<SubtitleCue>()
        var idx = 0
        for (match in xmlTextRegex.findAll(xml)) {
            val startSec = match.groupValues[1].toDoubleOrNull() ?: continue
            val durSec = match.groupValues[2].toDoubleOrNull() ?: 2.5
            val text = match.groupValues[3]
                .replace(htmlTagRegex, " ")
                .let(::decodeEntities)
                .replace(Regex("\\s+"), " ")
                .trim()
            if (text.isNotEmpty()) {
                val startMs = (startSec * 1000).toLong()
                val endMs = ((startSec + durSec) * 1000).toLong().coerceAtLeast(startMs + 800L)
                cues.add(SubtitleCue(idx++, startMs, endMs, text))
            }
        }
        return cues
    }

    /**
     * YouTube auto-captions often repeat the previous line as a rolling prefix.
     * Strip exact duplicates and tiny flash cues for cleaner TTS and translation.
     */
    private fun deduplicateRollingCues(raw: List<SubtitleCue>): List<SubtitleCue> {
        if (raw.isEmpty()) return emptyList()
        val result = mutableListOf<SubtitleCue>()
        for (cue in raw) {
            val prev = result.lastOrNull()
            if (prev == null) {
                result.add(cue.copy(index = 0))
                continue
            }
            if (cue.originalText.equals(prev.originalText, ignoreCase = true)) {
                result[result.lastIndex] = prev.copy(endMs = maxOf(prev.endMs, cue.endMs))
                continue
            }
            val cleanedText = if (
                cue.originalText.startsWith(prev.originalText, ignoreCase = true) &&
                cue.originalText.length > prev.originalText.length + 2
            ) {
                cue.originalText.removePrefix(prev.originalText).trim()
            } else {
                cue.originalText
            }
            if (cleanedText.isNotEmpty() && cleanedText != prev.originalText) {
                result.add(cue.copy(index = result.size, originalText = cleanedText))
            }
        }
        return result
    }

    fun parseTimestampToMs(raw: String): Long {
        val clean = raw.replace(',', '.').trim()
        val parts = clean.split(":")
        return try {
            when (parts.size) {
                3 -> {
                    val h = parts[0].toLong()
                    val m = parts[1].toLong()
                    val s = (parts[2].toDouble() * 1000.0).toLong()
                    (h * 3600L + m * 60L) * 1000L + s
                }
                2 -> {
                    val m = parts[0].toLong()
                    val s = (parts[1].toDouble() * 1000.0).toLong()
                    m * 60_000L + s
                }
                else -> 0L
            }
        } catch (_: Exception) {
            0L
        }
    }

    private fun decodeEntities(text: String): String = text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")
        .replace(Regex("&#(\\d+);")) { m ->
            m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
        }

    /**
     * Converts pasted plain text lines into evenly paced cues so users can
     * translate and voice-over videos even when captions are disabled.
     */
    fun fromPlainText(text: String, totalDurationSec: Long): List<SubtitleCue> {
        val sentences = text.replace("\r\n", "\n")
            .split(Regex("(?<=[.!?])\\s+|\\n+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (sentences.isEmpty()) return emptyList()
        val totalMs = (if (totalDurationSec > 10) totalDurationSec else sentences.size * 4L) * 1000L
        val slotMs = (totalMs / sentences.size).coerceIn(2200L, 9000L)
        return sentences.mapIndexed { i, line ->
            SubtitleCue(
                index = i,
                startMs = i * slotMs,
                endMs = (i + 1) * slotMs,
                originalText = line,
            )
        }
    }
}
