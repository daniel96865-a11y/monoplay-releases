package app.monoplay.data

import com.google.gson.JsonArray
import com.google.gson.JsonParser
import java.io.File
import java.security.MessageDigest
import java.util.IdentityHashMap
import java.util.Locale

/** Laufende Arbeit, sichtbar als Karte mit Prozent. */
data class Work(val title: String, val step: String, val percent: Int, val detail: String)

/** Ergebnis nach dem Aktualisieren. [news] enthält Zeilen wie "+12 Sender". */
data class UpdateResult(val title: String, val news: List<String>, val total: String, val hasNew: Boolean)

/** Text, Anteil von 0 bis 1 und Zusatz wie "12.345 Sender" oder "3,2 von 9,7 MB". */
typealias OnStep = (String, Float, String) -> Unit

fun count(n: Int): String = String.format(Locale.GERMANY, "%,d", n)
fun megabytes(b: Long): String = String.format(Locale.GERMANY, "%.1f", b / 1_000_000.0)

/** Was ist seit dem letzten Stand dazugekommen? */
class Changes(
    val channels: List<Channel>, val movies: List<Movie>, val series: List<Series>,
    /** Bekannte Serien, die der Anbieter seitdem erweitert hat. */
    val extended: List<Series>,
    val removed: Int,
) {
    val isEmpty get() = channels.isEmpty() && movies.isEmpty() && series.isEmpty() && extended.isEmpty()
    fun keys(): List<String> = (channels.take(400) + movies.sortedByDescending { it.added }.take(400) +
        (series + extended).sortedByDescending { it.added }.take(400)).map { it.key }

    fun lines(): List<String> = listOfNotNull(
        channels.size.takeIf { it > 0 }?.let { "+${count(it)} Sender" },
        movies.size.takeIf { it > 0 }?.let { "+${count(it)} ${if (it == 1) "Film" else "Filme"}" },
        series.size.takeIf { it > 0 }?.let { "+${count(it)} ${if (it == 1) "Serie" else "Serien"}" },
        extended.size.takeIf { it > 0 }?.let { "${count(it)} ${if (it == 1) "Serie" else "Serien"} mit neuen Folgen" },
        removed.takeIf { it > 0 }?.let { "${count(it)} entfernt" },
    )
}

fun compare(old: Library, new: Library): Changes {
    // Manche Anbieter vergeben Nummern oder Adressen neu. Gleicher Name zählt deshalb nicht als neu.
    fun <T : MediaItemInfo> fresh(a: List<T>, b: List<T>): List<T> {
        val keys = a.mapTo(HashSet(a.size * 2)) { it.key }
        val candidates = b.filter { it.key !in keys }
        if (candidates.isEmpty()) return candidates
        val names = a.mapTo(HashSet(a.size * 2)) { it.name.lowercase() }
        return candidates.filter { it.name.lowercase() !in names }
    }
    val channels = fresh(old.channels, new.channels).filter { !it.isDivider }
    val movies = fresh(old.movies, new.movies)
    val series = fresh(old.series, new.series)
    val extended = new.series.filter { s ->
        val o = old.seriesByKey[s.key]
        o != null && (s.added > o.added && o.added > 0 || s.episodes.size > o.episodes.size)
    }
    val removed = fresh(new.channels, old.channels).count { !it.isDivider } + fresh(new.movies, old.movies).size + fresh(new.series, old.series).size
    return Changes(channels, movies, series, extended, removed)
}

/** Sendungen, die im alten Programm noch nicht standen. HD- und SD-Fassungen zählen nur einmal. */
fun newPrograms(old: Guide, new: Guide): Int {
    val seen = IdentityHashMap<ChannelEpg, Boolean>()
    var n = 0
    new.entries.forEach { (key, e) ->
        if (e.programs.isEmpty() || seen.put(e, true) != null) return@forEach
        val before = old.entries[key]?.programs.orEmpty()
        if (before.isEmpty()) n += e.programs.size else {
            val known = before.mapTo(HashSet(before.size * 2)) { it.start to it.title }
            n += e.programs.count { (it.start to it.title) !in known }
        }
    }
    return n
}

/** Neue Fassung der App. */
class AppUpdate(val code: Int, val name: String, val file: String, val sha256: String, val size: Long, val changes: List<Release>)
class Release(val code: Int, val name: String, val notes: List<String>)

object Updater {
    private val safeName = Regex("[A-Za-z0-9._-]+\\.apk")

    fun releases(a: JsonArray?): List<Release> = a?.mapNotNull { e ->
        val o = e.obj() ?: return@mapNotNull null
        Release(o.str("code").toIntOrNull() ?: return@mapNotNull null, o.str("name"), (o.get("notes") as? JsonArray)?.map { it.asString }.orEmpty())
    }.orEmpty().sortedByDescending { it.code }

    /** null: nichts Neues oder unbrauchbare Angaben. */
    fun parse(json: String, current: Int): AppUpdate? {
        val o = runCatching { JsonParser.parseString(json) }.getOrNull().obj() ?: return null
        val code = o.str("versionCode").toIntOrNull() ?: return null
        val file = o.str("file")
        val sha = o.str("sha256").lowercase()
        if (code <= current || !safeName.matches(file) || sha.length != 64) return null
        return AppUpdate(code, o.str("versionName"), file, sha, o.str("size").toLongOrNull() ?: 0, releases(o.get("changes") as? JsonArray).filter { it.code > current })
    }

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = i.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
