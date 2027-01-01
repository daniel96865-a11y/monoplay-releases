package app.monoplay.data

import java.io.BufferedReader
import java.io.Reader

/** Liest M3U/M3U8-Playlists zeilenweise, damit auch sehr große Listen wenig Speicher brauchen. */
object M3uParser {
    private val vodExt = setOf("mp4", "mkv", "avi", "mov", "m4v", "wmv", "flv", "mpg", "mpeg", "webm", "divx")
    private val episodeRegex =
        Regex("^(.*?)[\\s._\\-–|(\\[]*(?:S(\\d{1,3})\\s*[._\\-]?\\s*E(\\d{1,4})|\\b(\\d{1,2})x(\\d{1,3})\\b)(.*)$", RegexOption.IGNORE_CASE)
    private val headerRegex = Regex("\"(user-agent|referer|referrer)\"\\s*:\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE)
    private const val UNGROUPED = "Ohne Gruppe"

    private class Info(val attrs: Map<String, String>, val name: String)

    fun parse(reader: Reader): Library {
        val live = Bucket()
        val vod = Bucket()
        val ser = Bucket()
        val channels = ArrayList<Channel>()
        val movies = ArrayList<Movie>()
        val shows = LinkedHashMap<String, ShowBuilder>()
        val usedKeys = HashSet<String>()

        var epgUrl = ""
        var info: Info? = null
        var group = ""
        var ua = ""
        var ref = ""

        val br = reader as? BufferedReader ?: BufferedReader(reader, 64 * 1024)
        while (true) {
            val line = (br.readLine() ?: break).trim().removePrefix("\uFEFF")
            if (line.isEmpty()) continue
            if (line.startsWith("#")) {
                when {
                    line.startsWith("#EXTM3U", true) -> {
                        val a = parseInfo(line.substring(7)).attrs
                        epgUrl = (a["url-tvg"] ?: a["x-tvg-url"] ?: a["tvg-url"] ?: "")
                            .split(',').first().trim()
                    }
                    line.startsWith("#EXTINF", true) -> {
                        info = parseInfo(line.substringAfter(':', ""))
                        group = ""; ua = ""; ref = ""
                    }
                    line.startsWith("#EXTGRP:", true) -> group = line.substring(8).trim()
                    line.startsWith("#EXTHTTP:", true) -> {
                        headerRegex.findAll(line).forEach {
                            if (it.groupValues[1].equals("user-agent", true)) ua = it.groupValues[2] else ref = it.groupValues[2]
                        }
                    }
                    line.startsWith("#EXTVLCOPT:", true) -> {
                        val o = line.substring(11)
                        if (o.startsWith("http-user-agent=", true)) ua = o.substringAfter('=').trim()
                        if (o.startsWith("http-referrer=", true)) ref = o.substringAfter('=').trim()
                    }
                }
                continue
            }

            // Ab hier ist die Zeile eine Adresse, optional mit "|User-Agent=..." am Ende.
            val url = line.substringBefore('|')
            if (line.length > url.length) {
                line.substring(url.length + 1).split('&').forEach {
                    val v = runCatching { java.net.URLDecoder.decode(it.substringAfter('=', "").replace("+", "%2B"), "UTF-8") }.getOrDefault("")
                    when (it.substringBefore('=').lowercase()) {
                        "user-agent" -> ua = v
                        "referer", "referrer" -> ref = v
                    }
                }
            }
            val i = info
            info = null
            val a = i?.attrs.orEmpty()
            val name = (i?.name?.ifBlank { null } ?: a["tvg-name"]?.ifBlank { null }
                ?: url.substringAfterLast('/').substringBefore('?')).trim()
            val logo = a["tvg-logo"] ?: a["logo"] ?: ""
            val cat = (a["group-title"]?.ifBlank { null } ?: group.ifBlank { null } ?: UNGROUPED)
                .substringBefore(';').trim()

            val path = url.substringBefore('?')
            val ext = path.substringAfterLast('/').substringAfterLast('.', "").lowercase()
            val isSeriesUrl = path.contains("/series/")
            val isVod = isSeriesUrl || path.contains("/movie/") || ext in vodExt
            val m = if (isVod) episodeRegex.find(name) else null

            if (m != null || isSeriesUrl) {
                val title = m?.groupValues?.get(1)?.trim(' ', '-', '.', '_', '|', '–')?.ifBlank { null } ?: name
                val season = m?.let { it.groupValues[2].ifEmpty { it.groupValues[4] }.toIntOrNull() } ?: 1
                val showId = "$cat\u0000${title.lowercase()}"
                val show = shows.getOrPut(showId) { ShowBuilder(unique("S" + hash(showId), usedKeys), title, logo, ser.id(cat)) }
                val num = m?.let { it.groupValues[3].ifEmpty { it.groupValues[5] }.toIntOrNull() } ?: (show.episodes.size + 1)
                val rest = m?.groupValues?.get(6)?.trim(' ', '-', '.', '_', '|', '–', ')', ']', ':').orEmpty()
                show.episodes += Episode(
                    key = unique("E" + hash(url), usedKeys),
                    title = rest.ifEmpty { "Folge $num" },
                    season = season, number = num, source = url, image = logo,
                )
            } else if (isVod) {
                movies += Movie(unique("M" + hash(url), usedKeys), name, logo, vod.id(cat), url)
            } else {
                val days = (a["catchup-days"] ?: a["timeshift"] ?: a["tvg-rec"])?.toIntOrNull() ?: 0
                channels += Channel(
                    key = unique("L" + hash(url), usedKeys), name = name, image = logo,
                    categoryId = live.id(cat), source = url, epgId = a["tvg-id"].orEmpty().trim(),
                    number = a["tvg-chno"]?.toIntOrNull() ?: (channels.size + 1),
                    archiveDays = days, userAgent = ua, referer = ref,
                )
            }
        }
        return Library(
            live.list, channels, vod.list, movies, ser.list,
            shows.values.map { it.build() }, epgUrl,
        )
    }

    private class ShowBuilder(val key: String, val title: String, val logo: String, val cat: String) {
        val episodes = ArrayList<Episode>()
        fun build() = Series(
            key = key, name = title, image = logo, categoryId = cat, remoteId = "",
            episodes = episodes.sortedWith(compareBy({ it.season }, { it.number })),
        )
    }

    /** Merkt sich Gruppen in der Reihenfolge, in der sie in der Playlist stehen. */
    private class Bucket {
        private val ids = LinkedHashMap<String, Category>()
        val list get() = ids.values.toList()
        fun id(name: String) = ids.getOrPut(name) { Category(name, name) }.id
    }

    private fun parseInfo(s: String): Info {
        val attrs = HashMap<String, String>()
        var i = 0
        val n = s.length
        while (i < n) {
            val c = s[i]
            if (c == ',') return Info(attrs, s.substring(i + 1).trim())
            if (c.isLetter()) {
                val start = i
                while (i < n && (s[i].isLetterOrDigit() || s[i] == '-' || s[i] == '_')) i++
                if (i < n && s[i] == '=') {
                    val key = s.substring(start, i).lowercase()
                    i++
                    if (i < n && s[i] == '"') {
                        val end = s.indexOf('"', i + 1)
                        if (end < 0) { // kaputtes Anführungszeichen: Name hinter dem letzten Komma
                            val comma = s.lastIndexOf(',')
                            return Info(attrs, if (comma >= i) s.substring(comma + 1).trim() else "")
                        }
                        attrs[key] = s.substring(i + 1, end)
                        i = end + 1
                    } else {
                        val vs = i
                        while (i < n && s[i] != ' ' && s[i] != ',') i++
                        attrs[key] = s.substring(vs, i)
                    }
                }
            } else i++
        }
        return Info(attrs, "")
    }

    private fun unique(base: String, used: HashSet<String>): String {
        var k = base
        var n = 2
        while (!used.add(k)) k = base + "_" + n++
        return k
    }

    private fun hash(s: String): String {
        var h = -0x340d631b7bdddcdbL // FNV-1a, 64 Bit
        for (ch in s) h = (h xor ch.code.toLong()) * 0x100000001b3L
        return java.lang.Long.toHexString(h)
    }
}
