package app.monoplay.data

import java.text.Normalizer

/**
 * Anbieter führen denselben Film oft mehrfach, z. B. "4K-DE-DV - Titel (2026)" und "DE - Titel (2026)".
 * Findet zu einer Dolby-Vision-Fassung, für die dem Gerät der Dekoder fehlt, die anderen Fassungen.
 */
object Versions {
    class Info(val title: String, val year: String, val langs: Set<String>, val uhd: Boolean, val dolbyVision: Boolean)

    private val marks = Regex("\\p{M}+")
    private val noLetter = Regex("[^\\p{L}\\p{N}]+")
    private val year = Regex("[(\\[]\\s*((?:19|20)\\d\\d)\\s*[)\\]]")
    private val bracket = Regex("[(\\[]([^)\\]]*)[)\\]]")
    private val prefix = Regex("^(.{1,30}?)(?:\\s+[-–—]\\s+|\\s*[|:┃]\\s*)(?=\\S)")
    private val dvWords = setOf("dv", "dovi")
    private val uhdWords = setOf("4k", "uhd", "2160p")
    private val quality = dvWords + uhdWords + setOf(
        "hd", "fhd", "sd", "hdr", "hdr10", "hevc", "h264", "h265", "x264", "x265", "1080p", "720p", "web", "webdl", "bluray", "atmos", "10bit",
    )
    private val langs = mapOf(
        "de" to "de", "ger" to "de", "deu" to "de", "german" to "de", "deutsch" to "de", "en" to "en", "eng" to "en", "english" to "en",
        "fr" to "fr", "it" to "it", "es" to "es", "tr" to "tr", "pl" to "pl", "nl" to "nl", "pt" to "pt", "ru" to "ru", "ar" to "ar",
        "multi" to "multi",
    )

    private fun fold(s: String) =
        Normalizer.normalize(s, Normalizer.Form.NFKD).lowercase().replace("ß", "ss").replace("dolby vision", "dv").replace("web-dl", "webdl").replace(marks, "")
    private fun words(s: String) = s.split(noLetter).filter { it.isNotEmpty() }

    fun read(name: String): Info {
        var rest = fold(name)
        val tags = ArrayList<String>()
        val y = year.find(rest)?.groupValues?.get(1).orEmpty()
        rest = rest.replace(year, " ")
        fun isTag(w: String) = w in quality || w in langs
        // Nur Klammern und Vorsätze abtrennen, die ausschließlich aus Kennzeichen bestehen. Sonst gehören sie zum Titel.
        rest = bracket.replace(rest) { m ->
            val w = words(m.groupValues[1])
            if (w.all(::isTag)) { tags += w; " " } else m.value
        }.trim()
        while (true) {
            val m = prefix.find(rest) ?: break
            val w = words(m.groupValues[1])
            if (!w.all(::isTag)) break
            tags += w
            rest = rest.substring(m.range.last + 1)
        }
        val t = words(rest).toMutableList()
        // Am Ende nur Bildangaben, denn "it" oder "es" kann ein Titel sein.
        while (t.size > 1 && t.last() in quality) tags += t.removeAt(t.size - 1)
        return Info(
            t.joinToString(" "), y, tags.mapNotNullTo(HashSet()) { langs[it] },
            tags.any { it in uhdWords }, tags.any { it in dvWords },
        )
    }

    /** Andere Fassungen von [item] ohne Dolby Vision, die beste zuerst. Eine andere Sprache zählt nicht als Ersatz. */
    fun <T : MediaItemInfo> others(item: T, all: List<T>): List<T> {
        val want = read(item.name)
        if (want.title.isEmpty()) return emptyList()
        val first = want.title.substringBefore(' ')
        return all.asSequence()
            .filter { it.key != item.key && fold(it.name).contains(first) }
            .map { it to read(it.name) }
            .filter { (_, i) ->
                i.title == want.title && !i.dolbyVision && (i.year == want.year || i.year.isEmpty() || want.year.isEmpty()) &&
                    (i.langs.isEmpty() || want.langs.isEmpty() || i.langs.any { it in want.langs } || "multi" in i.langs)
            }
            .sortedWith(
                compareByDescending<Pair<T, Info>> { (_, i) -> i.langs.any { it in want.langs } }
                    .thenByDescending { (_, i) -> i.year == want.year }
                    .thenByDescending { (_, i) -> i.uhd == want.uhd },
            )
            .map { it.first }.toList()
    }
}
