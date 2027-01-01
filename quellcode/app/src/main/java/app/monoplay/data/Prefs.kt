package app.monoplay.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

enum class AppTheme(val label: String) {
    BLACK("Schwarz"), WHITE("Weiß"), GRAPHITE("Graphit"), MIDNIGHT("Mitternacht"),
    FOREST("Wald"), WINE("Weinrot"), PLUM("Pflaume"), SYSTEM("Wie das Gerät"),
}

enum class Accent(val label: String, val argb: Long) {
    NEUTRAL("Schwarz-Weiß", 0), RED("Rot", 0xFFFF4D4D), ORANGE("Orange", 0xFFFF8A3D), GOLD("Gold", 0xFFF2C14E),
    GREEN("Grün", 0xFF3DDC84), TEAL("Türkis", 0xFF2DD4CF), BLUE("Blau", 0xFF4D9BFF), VIOLET("Violett", 0xFF9B7BFF),
    PINK("Pink", 0xFFFF6FB5), CUSTOM("Eigene Farbe", 0),
}

enum class Corners(val label: String, val dp: Int) { SHARP("Eckig", 0), SOFT("Leicht", 8), ROUND("Rund", 16), EXTRA("Sehr rund", 26) }
enum class PosterSize(val label: String, val dp: Int) { S("Klein", 96), M("Mittel", 116), L("Groß", 148), XL("Sehr groß", 184) }
enum class LiveLayout(val label: String) { LIST("Liste"), COMPACT("Kompakte Liste"), GRID("Kacheln") }
enum class VodLayout(val label: String) { TILES("Kategorien als Kacheln"), SHELVES("Reihen je Kategorie"), GRID("Raster") }
enum class SortBy(val label: String) { PLAYLIST("Wie in der Playlist"), NAME("A bis Z"), NEWEST("Neueste zuerst"), RATING("Beste Bewertung") }
enum class BufferSize(val label: String, val minMs: Int, val maxMs: Int, val startMs: Int) {
    SMALL("Klein, schnellstes Umschalten", 8_000, 20_000, 250),
    NORMAL("Normal", 20_000, 50_000, 500),
    LARGE("Groß, für schwaches Netz", 45_000, 120_000, 2_500),
}
enum class Resize(val label: String) { FIT("Anpassen"), ZOOM("Zuschneiden"), FILL("Strecken") }
enum class Decoder(val label: String) { AUTO("Automatisch"), SOFTWARE("Software bevorzugen") }
enum class LiveFormat(val label: String, val ext: String) { TS("MPEG-TS", "ts"), HLS("HLS (m3u8)", "m3u8") }
enum class SubtitleSize(val label: String, val fraction: Float) { S("Klein", 0.04f), M("Mittel", 0.053f), L("Groß", 0.07f), XL("Sehr groß", 0.09f) }
enum class SubtitleStyle(val label: String) { OUTLINE("Weiß mit Kontur"), BOX("Weiß auf Schwarz"), YELLOW("Gelb mit Kontur") }

/** Alle Einstellungen. Jede Änderung wird sofort gespeichert und die Oberfläche zieht automatisch nach. */
class Prefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    init {
        // Inhalte ab 18 sind von Anfang an sichtbar. Wer beim Update schon eine PIN hat, behält den bisherigen Schutz.
        // Wird einmal festgeschrieben, damit eine später gesetzte PIN nichts von selbst ausblendet.
        if (!sp.contains("hideAdult")) sp.edit().putBoolean("hideAdult", !sp.getString("pin", "").isNullOrEmpty()).apply()
    }

    // Aussehen
    var theme by enum("theme", AppTheme.BLACK)
    var accent by enum("accent", Accent.NEUTRAL)
    var accentHue by int("accentHue", 200)
    var corners by enum("corners", Corners.ROUND)
    var textScale by int("textScale", 100)
    var posterSize by enum("posterSize", PosterSize.M)
    var liveLayout by enum("liveLayout", LiveLayout.LIST)
    var vodLayout by enum("vodLayout", VodLayout.TILES)
    var animations by bool("animations", true)
    var showTitles by bool("showTitles", true)
    var showNumbers by bool("showNumbers", true)
    var showCounts by bool("showCounts", true)
    var showClock by bool("showClock", true)
    var colorIcons by bool("colorIcons", true)
    var navLabels by bool("navLabels", true)

    // Listen
    var sortLive by enum("sortLive", SortBy.PLAYLIST)
    var sortVod by enum("sortVod", SortBy.PLAYLIST)
    var startSection by enum("startSection", Section.LIVE)
    /** Bereich, Kategorie und Scrollposition auch nach einem Neustart der App wiederherstellen. */
    var rememberPlace by bool("rememberPlace", true)
    var lastSection by enum("lastSection", Section.LIVE)
    var startLastChannel by bool("startLastChannel", false)

    // Wiedergabe
    var buffer by enum("buffer", BufferSize.NORMAL)
    var resize by enum("resize", Resize.FIT)
    var decoder by enum("decoder", Decoder.AUTO)
    var tunneling by bool("tunneling", false)
    var matchRate by bool("matchRate", true)
    var liveFormat by enum("liveFormat", LiveFormat.TS)
    var reconnect by bool("reconnect", true)
    var autoNext by bool("autoNext", true)
    var resume by bool("resume", true)
    var seekSeconds by int("seekSeconds", 10)
    var controlsSeconds by int("controlsSeconds", 5)
    var gestures by bool("gestures", true)
    var startLandscape by bool("startLandscape", false)
    var pip by bool("pip", true)
    var invertZap by bool("invertZap", false)
    var externalPlayer by bool("externalPlayer", false)
    var compatUa by bool("compatUa", true)
    var userAgent by string("userAgent", "")

    // Ton und Untertitel
    var audioLang by string("audioLang", "de")
    var subtitleLang by string("subtitleLang", "")
    var subtitleSize by enum("subtitleSize", SubtitleSize.M)
    var subtitleStyle by enum("subtitleStyle", SubtitleStyle.OUTLINE)

    // EPG
    var epgEnabled by bool("epgEnabled", true)
    var epgSource by enum("epgSource", EpgSource.COMBINED)
    /** Ländercodes mit Komma. Leer: automatisch erkennen. */
    var epgCountries by string("epgCountries", "")
    var epgExtraUrl by string("epgExtraUrl", "")
    var epgPreferPublic by bool("epgPreferPublic", false)
    var epgRefreshHours by int("epgRefreshHours", 12)
    var epgFutureHours by int("epgFutureHours", 24)
    var epgPastHours by int("epgPastHours", 3)
    var epgOffsetHours by int("epgOffsetHours", 0)

    // Playlist und Schutz
    var playlistRefreshHours by int("playlistRefreshHours", 24)
    var hideAdult by bool("hideAdult", false)
    var autoUpdate by bool("autoUpdate", true)
    var lastUpdateCheck by string("lastUpdateCheck", "")
    /** Zuletzt gestartete Fassung, um nach einem Update die Neuigkeiten zu zeigen. */
    var lastVersion by int("lastVersion", 0)
    var skippedVersion by int("skippedVersion", 0)
    var pin by string("pin", "")
    var currentPlaylist by string("currentPlaylist", "")

    fun resetAppearance() {
        theme = AppTheme.BLACK; accent = Accent.NEUTRAL; accentHue = 200; corners = Corners.ROUND; textScale = 100
        posterSize = PosterSize.M; liveLayout = LiveLayout.LIST; vodLayout = VodLayout.TILES; animations = true
        showTitles = true; showNumbers = true; showCounts = true; showClock = true; navLabels = true; colorIcons = true
    }

    // Playlists, Favoriten, Verlauf
    fun loadPlaylists(): List<Playlist> = array("playlists").mapNotNull { e ->
        val o = e.obj() ?: return@mapNotNull null
        Playlist(
            id = o.str("id"), name = o.str("name"),
            type = PlaylistType.entries.firstOrNull { it.name == o.str("type") } ?: return@mapNotNull null,
            url = o.str("url"), user = o.str("user"), pass = o.str("pass"), epgUrl = o.str("epg"),
        )
    }

    fun savePlaylists(list: List<Playlist>) = put("playlists", JsonArray().apply {
        list.forEach { p ->
            add(JsonObject().apply {
                addProperty("id", p.id); addProperty("name", p.name); addProperty("type", p.type.name)
                addProperty("url", p.url); addProperty("user", p.user); addProperty("pass", p.pass)
                addProperty("epg", p.epgUrl)
            })
        }
    })

    fun loadKeys(name: String, playlist: String): List<String> = array("$name.$playlist").map { it.asString }
    fun saveKeys(name: String, playlist: String, keys: Collection<String>) =
        put("$name.$playlist", JsonArray().apply { keys.forEach { add(it) } })

    fun loadHistory(playlist: String): List<HistoryEntry> = array("history.$playlist").mapNotNull { e ->
        val o = e.obj() ?: return@mapNotNull null
        HistoryEntry(
            key = o.str("k"), section = if (o.str("s") == "SERIES") Section.SERIES else Section.MOVIES,
            title = o.str("t"), subtitle = o.str("u"), image = o.str("i"), source = o.str("src"),
            position = o.str("p").toLongOrNull() ?: 0, duration = o.str("d").toLongOrNull() ?: 0,
            updated = o.str("at").toLongOrNull() ?: 0, seriesKey = o.str("sk"),
        )
    }

    fun saveHistory(playlist: String, list: List<HistoryEntry>) = put("history.$playlist", JsonArray().apply {
        list.forEach { h ->
            add(JsonObject().apply {
                addProperty("k", h.key); addProperty("s", h.section.name); addProperty("t", h.title)
                addProperty("u", h.subtitle); addProperty("i", h.image); addProperty("src", h.source)
                addProperty("p", h.position); addProperty("d", h.duration); addProperty("at", h.updated)
                addProperty("sk", h.seriesKey)
            })
        }
    })

    fun forget(playlist: String) {
        val e = sp.edit()
        sp.all.keys.filter { it.endsWith(".$playlist") }.forEach { e.remove(it) }
        e.apply()
    }

    private fun array(key: String): List<com.google.gson.JsonElement> =
        runCatching { JsonParser.parseString(sp.getString(key, null) ?: "[]").asJsonArray.toList() }.getOrDefault(emptyList())

    private fun put(key: String, a: JsonArray) { sp.edit().putString(key, a.toString()).apply() }

    private fun bool(k: String, d: Boolean) = Pref(sp.getBoolean(k, d)) { sp.edit().putBoolean(k, it).apply() }
    private fun int(k: String, d: Int) = Pref(sp.getInt(k, d)) { sp.edit().putInt(k, it).apply() }
    private fun string(k: String, d: String) = Pref(sp.getString(k, d) ?: d) { sp.edit().putString(k, it).apply() }
    private inline fun <reified E : Enum<E>> enum(k: String, d: E): Pref<E> {
        val saved = sp.getString(k, null)
        return Pref(enumValues<E>().firstOrNull { it.name == saved } ?: d) { sp.edit().putString(k, it.name).apply() }
    }

    class Pref<T>(initial: T, private val save: (T) -> Unit) : ReadWriteProperty<Any?, T> {
        private var state by mutableStateOf(initial)
        override fun getValue(thisRef: Any?, property: KProperty<*>): T = state
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) { state = value; save(value) }
    }
}
