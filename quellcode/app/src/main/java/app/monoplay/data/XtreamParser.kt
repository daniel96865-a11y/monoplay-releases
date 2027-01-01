package app.monoplay.data

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.Reader

/**
 * Xtream-Panels liefern Zahlen mal als Text, mal als Zahl, leere Listen als Objekt usw.
 * Deshalb wird hier alles tolerant gelesen statt mit festen Datenklassen.
 */
object XtreamParser {

    /** Liest eine Liste von Objekten im Stream und gibt je Objekt die einfachen Felder weiter. */
    private fun forEachObject(reader: Reader, wanted: Set<String>, block: (Map<String, String>) -> Unit) {
        val r = JsonReader(reader)
        r.isLenient = true
        when (r.peek()) {
            JsonToken.BEGIN_ARRAY -> {
                r.beginArray()
                while (r.hasNext()) readObject(r, wanted)?.let(block)
                r.endArray()
            }
            JsonToken.BEGIN_OBJECT -> { // {"1": {...}, "2": {...}} oder Fehlerobjekt
                r.beginObject()
                while (r.hasNext()) { r.nextName(); readObject(r, wanted)?.let(block) }
                r.endObject()
            }
            else -> r.skipValue()
        }
    }

    private fun readObject(r: JsonReader, wanted: Set<String>): Map<String, String>? {
        if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); return null }
        val m = HashMap<String, String>()
        r.beginObject()
        while (r.hasNext()) {
            val n = r.nextName()
            if (n !in wanted) { r.skipValue(); continue }
            when (r.peek()) {
                JsonToken.STRING, JsonToken.NUMBER -> m[n] = r.nextString()
                JsonToken.BEGIN_ARRAY -> { // z. B. backdrop_path: erstes Element
                    r.beginArray()
                    while (r.hasNext()) {
                        if (n !in m && r.peek() == JsonToken.STRING) m[n] = r.nextString() else r.skipValue()
                    }
                    r.endArray()
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        return m
    }

    fun categories(reader: Reader): List<Category> {
        val out = ArrayList<Category>()
        forEachObject(reader, setOf("category_id", "category_name")) { m ->
            val id = m["category_id"] ?: return@forEachObject
            out += Category(id, m["category_name"]?.trim().orEmpty().ifEmpty { "Kategorie $id" })
        }
        return out.distinctBy { it.id }
    }

    private val liveFields = setOf(
        "num", "name", "stream_id", "stream_icon", "epg_channel_id", "category_id", "tv_archive", "tv_archive_duration",
    )

    fun channels(reader: Reader): List<Channel> {
        val out = ArrayList<Channel>()
        forEachObject(reader, liveFields) { m ->
            val id = m["stream_id"] ?: return@forEachObject
            out += Channel(
                key = "L$id", name = m["name"]?.trim().orEmpty().ifEmpty { "Sender $id" },
                image = m["stream_icon"].orEmpty(), categoryId = m["category_id"].orEmpty(),
                source = id, epgId = m["epg_channel_id"].orEmpty(),
                number = m["num"]?.toIntOrNull() ?: (out.size + 1),
                archiveDays = if (m["tv_archive"] == "1") m["tv_archive_duration"]?.toIntOrNull() ?: 1 else 0,
            )
        }
        return out.distinctBy { it.key }
    }

    private val vodFields =
        setOf("name", "stream_id", "stream_icon", "category_id", "container_extension", "rating", "added")

    fun movies(reader: Reader): List<Movie> {
        val out = ArrayList<Movie>()
        forEachObject(reader, vodFields) { m ->
            val id = m["stream_id"] ?: return@forEachObject
            out += Movie(
                key = "M$id", name = m["name"]?.trim().orEmpty().ifEmpty { "Film $id" },
                image = m["stream_icon"].orEmpty(), categoryId = m["category_id"].orEmpty(),
                source = id + "." + (m["container_extension"]?.ifBlank { null } ?: "mp4"),
                rating = rating(m["rating"]), added = m["added"]?.toLongOrNull() ?: 0,
            )
        }
        return out.distinctBy { it.key }
    }

    private val seriesFields = setOf(
        "name", "series_id", "cover", "category_id", "plot", "genre", "rating",
        "releaseDate", "release_date", "backdrop_path", "last_modified",
    )

    fun series(reader: Reader): List<Series> {
        val out = ArrayList<Series>()
        forEachObject(reader, seriesFields) { m ->
            val id = m["series_id"] ?: return@forEachObject
            out += Series(
                key = "S$id", name = m["name"]?.trim().orEmpty().ifEmpty { "Serie $id" },
                image = m["cover"].orEmpty(), categoryId = m["category_id"].orEmpty(), remoteId = id,
                plot = m["plot"].orEmpty().take(600), genre = m["genre"].orEmpty(), rating = rating(m["rating"]),
                year = (m["releaseDate"] ?: m["release_date"]).orEmpty().take(4),
                backdrop = m["backdrop_path"].orEmpty(), added = m["last_modified"]?.toLongOrNull() ?: 0,
            )
        }
        return out.distinctBy { it.key }
    }

    /** Gibt null zurück, wenn die Anmeldung abgelehnt wurde. */
    fun account(json: String): AccountInfo? {
        val root = runCatching { JsonParser.parseString(json) }.getOrNull().obj() ?: return null
        val u = root["user_info"].obj() ?: return null
        if (u.str("auth") == "0") return null
        return AccountInfo(
            status = u.str("status"),
            expires = (u.str("exp_date").toLongOrNull() ?: 0) * 1000,
            maxConnections = u.str("max_connections"),
            timezone = root["server_info"].obj()?.str("timezone").orEmpty(),
        )
    }

    /** Programm eines einzelnen Senders samt Vergangenheit. Titel und Texte kommen in Base64. */
    fun programTable(json: String): List<Program> {
        val list = runCatching { JsonParser.parseString(json) }.getOrNull().obj()?.get("epg_listings") as? JsonArray ?: return emptyList()
        return list.mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            val start = (o.str("start_timestamp").toLongOrNull() ?: return@mapNotNull null) * 1000
            val end = (o.str("stop_timestamp").toLongOrNull() ?: return@mapNotNull null) * 1000
            if (end <= start) null else Program(start, end, base64(o.str("title")).ifBlank { "Ohne Titel" }, base64(o.str("description")).take(300))
        }.distinctBy { it.start }.sortedBy { it.start }
    }

    /** java.util.Base64 gibt es erst ab Android 8. */
    internal fun base64(s: String): String {
        val out = java.io.ByteArrayOutputStream(s.length)
        var bits = 0
        var n = 0
        for (c in s) {
            val v = when (c) {
                in 'A'..'Z' -> c - 'A'; in 'a'..'z' -> c - 'a' + 26; in '0'..'9' -> c - '0' + 52
                '+', '-' -> 62; '/', '_' -> 63; '=', '\n', '\r' -> continue
                else -> return s // gar nicht verschlüsselt
            }
            bits = (bits shl 6) or v
            n += 6
            if (n >= 8) { n -= 8; out.write(bits shr n and 0xff) }
        }
        return out.toByteArray().toString(Charsets.UTF_8).trim()
    }

    fun movieDetails(json: String): Details {
        val info = JsonParser.parseString(json).obj()?.get("info").obj() ?: return Details()
        return Details(
            plot = info.first("plot", "description"), genre = info.str("genre"),
            cast = info.first("cast", "actors"), director = info.str("director"),
            year = info.first("releasedate", "release_date", "releaseDate").take(4),
            duration = info.str("duration"), rating = rating(info.str("rating")),
            backdrop = info.firstImage("backdrop_path"),
        )
    }

    fun seriesDetails(json: String): Details {
        val root = JsonParser.parseString(json).obj() ?: return Details()
        val info = root["info"].obj() ?: JsonObject()
        val eps = ArrayList<Episode>()
        fun add(e: JsonElement?, fallbackSeason: Int) {
            val o = e.obj() ?: return
            val id = o.str("id").ifEmpty { return }
            val i = o["info"].obj() ?: JsonObject()
            val num = o.str("episode_num").toIntOrNull() ?: (eps.size + 1)
            eps += Episode(
                key = "E$id", title = o.str("title").ifEmpty { "Folge $num" },
                season = o.str("season").toIntOrNull() ?: fallbackSeason, number = num,
                source = id + "." + o.str("container_extension").ifEmpty { "mp4" },
                image = i.str("movie_image"), plot = i.first("plot", "overview"), duration = i.str("duration"),
            )
        }
        when (val e = root["episodes"]) {
            is JsonObject -> e.entrySet().forEach { (k, v) ->
                (v as? JsonArray)?.forEach { add(it, k.toIntOrNull() ?: 1) }
            }
            is JsonArray -> e.forEachIndexed { idx, s ->
                if (s is JsonArray) s.forEach { add(it, idx + 1) } else add(s, 1)
            }
            else -> Unit
        }
        return Details(
            plot = info.str("plot"), genre = info.str("genre"), cast = info.str("cast"),
            director = info.str("director"), year = info.first("releaseDate", "release_date", "releasedate").take(4),
            rating = rating(info.str("rating")), backdrop = info.firstImage("backdrop_path"),
            episodes = eps.distinctBy { it.key }.sortedWith(compareBy({ it.season }, { it.number })),
        )
    }

    private fun rating(s: String?): String {
        val v = s?.trim()?.replace(',', '.')?.toDoubleOrNull() ?: return ""
        return if (v <= 0) "" else String.format(java.util.Locale.GERMANY, "%.1f", v)
    }
}

internal fun JsonElement?.obj(): JsonObject? = this as? JsonObject
internal fun JsonObject.str(n: String): String {
    val e = get(n) ?: return ""
    return if (e.isJsonPrimitive) e.asString.trim() else ""
}
internal fun JsonObject.first(vararg names: String): String =
    names.firstNotNullOfOrNull { n -> str(n).ifEmpty { null } }.orEmpty()
internal fun JsonObject.firstImage(n: String): String {
    val e = get(n)
    if (e is JsonArray) return e.firstOrNull { it.isJsonPrimitive }?.asString.orEmpty()
    return str(n)
}
