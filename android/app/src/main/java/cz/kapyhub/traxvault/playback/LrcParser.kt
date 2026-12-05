package cz.kapyhub.traxvault.playback

data class LyricLine(
    val timeMs: Long,
    val text: String
)

data class ParsedLyrics(
    val lines: List<LyricLine> = emptyList(),
    val isSynced: Boolean = false,
    val isInstrumental: Boolean = false,
    val rawText: String = ""
)

object LrcParser {
    private val timestampRegex = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")

    fun parse(rawText: String, status: String? = null): ParsedLyrics {
        val trimmed = rawText.trim()
        val isInst = status == "instrumental" || isInstrumentalContent(trimmed)
        if (isInst) {
            return ParsedLyrics(
                lines = listOf(LyricLine(0L, "♪ Instrumental")),
                isSynced = false,
                isInstrumental = true,
                rawText = trimmed
            )
        }
        if (trimmed.isBlank()) {
            return ParsedLyrics(rawText = "")
        }

        val timedLines = mutableListOf<LyricLine>()
        val plainLines = mutableListOf<LyricLine>()

        trimmed.lines().forEach { line ->
            val cleanLine = line.trim()
            if (cleanLine.isEmpty()) return@forEach

            val matches = timestampRegex.findAll(cleanLine).toList()
            if (matches.isNotEmpty()) {
                val text = timestampRegex.replace(cleanLine, "").trim()
                if (text.isNotEmpty()) {
                    for (m in matches) {
                        val min = m.groupValues[1].toLongOrNull() ?: 0L
                        val sec = m.groupValues[2].toLongOrNull() ?: 0L
                        val fracStr = m.groupValues[3]
                        val ms = when (fracStr.length) {
                            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                            3 -> fracStr.toLongOrNull() ?: 0L
                            else -> 0L
                        }
                        val totalMs = min * 60_000L + sec * 1_000L + ms
                        timedLines.add(LyricLine(totalMs, text))
                    }
                }
            } else if (!cleanLine.startsWith("[") || !cleanLine.endsWith("]")) {
                plainLines.add(LyricLine(-1L, cleanLine))
            }
        }

        return if (timedLines.isNotEmpty()) {
            ParsedLyrics(
                lines = timedLines.sortedBy { it.timeMs },
                isSynced = true,
                isInstrumental = false,
                rawText = trimmed
            )
        } else {
            ParsedLyrics(
                lines = plainLines,
                isSynced = false,
                isInstrumental = false,
                rawText = trimmed
            )
        }
    }

    private fun isInstrumentalContent(content: String): Boolean {
        if (content.isBlank()) return false
        val stripped = timestampRegex.replace(content, "").trim().lowercase()
        return stripped == "♪" ||
            stripped == "instrumental" ||
            stripped == "[instrumental]" ||
            stripped == "(instrumental)" ||
            stripped == "music"
    }

    fun findActiveLineIndex(lyrics: ParsedLyrics, positionMs: Long): Int {
        if (!lyrics.isSynced || lyrics.lines.isEmpty()) return -1
        var active = -1
        for (i in lyrics.lines.indices) {
            if (lyrics.lines[i].timeMs <= positionMs + 150L) {
                active = i
            } else {
                break
            }
        }
        return active
    }
}
