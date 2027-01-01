package app.monoplay.data

enum class Section(val label: String) { LIVE("Live-TV"), MOVIES("Filme"), SERIES("Serien") }

enum class PlaylistType { XTREAM, M3U_URL, M3U_FILE }

data class Playlist(
    val id: String,
    val name: String,
    val type: PlaylistType,
    /** Xtream: Serveradresse, M3U_URL: Link, M3U_FILE: leer (Datei liegt im App-Speicher). */
    val url: String,
    val user: String = "",
    val pass: String = "",
    val epgUrl: String = "",
)

data class Category(val id: String, val name: String)

/** Gemeinsame Basis für alles, was in einer Liste auftaucht. */
sealed interface MediaItemInfo {
    val key: String
    val name: String
    val image: String
    val categoryId: String
}

/**
 * [source] ist bei M3U die vollständige Adresse, bei Xtream nur "id.endung".
 * So bleiben Favoriten und Verlauf gültig, wenn sich Zugangsdaten ändern.
 */
data class Channel(
    override val key: String,
    override val name: String,
    override val image: String,
    override val categoryId: String,
    val source: String,
    val epgId: String,
    val number: Int,
    val archiveDays: Int = 0,
    val userAgent: String = "",
    val referer: String = "",
) : MediaItemInfo {
    /** Viele Listen enthalten Zwischenüberschriften als Sender getarnt, z. B. "### SPORT ###". */
    val isDivider: Boolean = startsLikeDivider(name)
    val dividerTitle: String get() = name.trim { !it.isLetterOrDigit() }.ifEmpty { name }
}

private fun startsLikeDivider(s: String): Boolean {
    var i = 0
    while (i < s.length && s[i].isWhitespace()) i++
    return i + 1 < s.length && s[i] in DIVIDER && s[i + 1] in DIVIDER
}
private const val DIVIDER = "#=*_-─━═•▬|"

data class Movie(
    override val key: String,
    override val name: String,
    override val image: String,
    override val categoryId: String,
    val source: String,
    val rating: String = "",
    val added: Long = 0,
) : MediaItemInfo

data class Series(
    override val key: String,
    override val name: String,
    override val image: String,
    override val categoryId: String,
    val remoteId: String,
    val plot: String = "",
    val genre: String = "",
    val rating: String = "",
    val year: String = "",
    val backdrop: String = "",
    val added: Long = 0,
    /** Nur bei M3U gefüllt, Xtream lädt Folgen erst beim Öffnen. */
    val episodes: List<Episode> = emptyList(),
) : MediaItemInfo

data class Episode(
    val key: String,
    val title: String,
    val season: Int,
    val number: Int,
    val source: String,
    val image: String = "",
    val plot: String = "",
    val duration: String = "",
)

data class Details(
    val plot: String = "",
    val genre: String = "",
    val cast: String = "",
    val director: String = "",
    val year: String = "",
    val duration: String = "",
    val rating: String = "",
    val backdrop: String = "",
    val episodes: List<Episode> = emptyList(),
)

data class AccountInfo(
    val status: String = "",
    val expires: Long = 0,
    val maxConnections: String = "",
    val timezone: String = "",
)

data class Program(val start: Long, val end: Long, val title: String, val desc: String)

class Library(
    val liveCategories: List<Category> = emptyList(),
    val channels: List<Channel> = emptyList(),
    val movieCategories: List<Category> = emptyList(),
    val movies: List<Movie> = emptyList(),
    val seriesCategories: List<Category> = emptyList(),
    val series: List<Series> = emptyList(),
    val epgUrl: String = "",
    val account: AccountInfo = AccountInfo(),
) {
    private val channelsByCategory = channels.groupBy { it.categoryId }
    private val moviesByCategory = movies.groupBy { it.categoryId }
    private val seriesByCategory = series.groupBy { it.categoryId }
    val channelByKey = channels.associateBy { it.key }
    val movieByKey = movies.associateBy { it.key }
    val seriesByKey = series.associateBy { it.key }

    val isEmpty get() = channels.isEmpty() && movies.isEmpty() && series.isEmpty()

    fun categories(s: Section): List<Category> = when (s) {
        Section.LIVE -> liveCategories
        Section.MOVIES -> movieCategories
        Section.SERIES -> seriesCategories
    }

    fun all(s: Section): List<MediaItemInfo> = when (s) {
        Section.LIVE -> channels
        Section.MOVIES -> movies
        Section.SERIES -> series
    }

    fun inCategory(s: Section, id: String): List<MediaItemInfo> = when (s) {
        Section.LIVE -> channelsByCategory[id]
        Section.MOVIES -> moviesByCategory[id]
        Section.SERIES -> seriesByCategory[id]
    }.orEmpty()

    fun byKey(s: Section, key: String): MediaItemInfo? = when (s) {
        Section.LIVE -> channelByKey[key]
        Section.MOVIES -> movieByKey[key]
        Section.SERIES -> seriesByKey[key]
    }
}

/** Fertiges Programm je Sender der Playlist, siehe EpgMerge. */
class Guide(
    val entries: Map<String, ChannelEpg> = emptyMap(),
    /** Öffentliche Sender zum Zuordnen von Hand. */
    val publicChannels: List<EpgChannel> = emptyList(),
    val countries: List<String> = emptyList(),
    val problems: List<String> = emptyList(),
) {
    val counts: Map<EpgStatus, Int> = entries.values.groupingBy { it.status }.eachCount()
    val total get() = entries.size
    val channelCount = entries.values.count { it.programs.isNotEmpty() }
    val isEmpty get() = channelCount == 0

    fun info(c: Channel): ChannelEpg? = entries[c.key]
    fun programs(c: Channel): List<Program> = entries[c.key]?.programs.orEmpty()

    fun nowIndex(list: List<Program>, now: Long): Int {
        var lo = 0
        var hi = list.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val p = list[mid]
            when {
                now < p.start -> hi = mid - 1
                now >= p.end -> lo = mid + 1
                else -> return mid
            }
        }
        return -1
    }

    fun now(c: Channel, now: Long): Program? {
        val l = programs(c)
        return l.getOrNull(nowIndex(l, now))
    }

    fun next(c: Channel, now: Long): Program? = programs(c).firstOrNull { it.start > now }
}

data class HistoryEntry(
    val key: String,
    val section: Section,
    val title: String,
    val subtitle: String,
    val image: String,
    val source: String,
    val position: Long,
    val duration: Long,
    val updated: Long,
    val seriesKey: String = "",
) {
    val progress: Float
        get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val finished: Boolean get() = progress > 0.94f
}
