package app.legendai

data class Cue(val start: Long, val end: Long, val text: String)

private val timing = Regex("""(?:(\d+):)?(\d\d):(\d\d)[,.](\d{3})\s*-->\s*(?:(\d+):)?(\d\d):(\d\d)[,.](\d{3})""")

fun parseSubtitles(raw: String): List<Cue> =
    raw.replace("\r", "").split(Regex("\n\\s*\n")).mapNotNull { block ->
        val lines = block.trim().lines()
        val i = lines.indexOfFirst { timing.containsMatchIn(it) }
        if (i < 0) return@mapNotNull null
        val v = timing.find(lines[i])!!.groupValues.drop(1).map { it.toLongOrNull() ?: 0L }
        fun ms(o: Int) = ((v[o] * 60 + v[o + 1]) * 60 + v[o + 2]) * 1000 + v[o + 3]
        Cue(ms(0), ms(4), lines.drop(i + 1).joinToString("\n").replace(Regex("<[^>]+>"), ""))
    }.sortedBy { it.start }

fun clock(ms: Long) = "%02d:%02d:%02d".format(ms / 3600000, ms / 60000 % 60, ms / 1000 % 60)

fun export(cues: List<Cue>, vtt: Boolean, offset: Long): String {
    fun t(ms: Long): String {
        val x = (ms + offset).coerceAtLeast(0)
        return clock(x) + (if (vtt) "." else ",") + "%03d".format(x % 1000)
    }
    return (if (vtt) "WEBVTT\n\n" else "") + cues.mapIndexed { i, c ->
        "${i + 1}\n${t(c.start)} --> ${t(c.end)}\n${c.text}\n"
    }.joinToString("\n")
}
