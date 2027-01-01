package app.monoplay.data

import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class EpgSource(val label: String) { COMBINED("Beides kombinieren"), PLAYLIST("Nur aus der Playlist"), PUBLIC("Nur öffentlich") }

/** Handzuordnung: diesem Sender kein öffentliches Programm geben. */
const val NO_EPG = "-"

class EpgOptions(
    val source: EpgSource,
    /** Leer: automatisch aus der Playlist erkennen. */
    val countries: List<String> = emptyList(),
    val extraUrl: String = "",
    val preferPublic: Boolean = false,
    val overrides: Map<String, String> = emptyMap(),
    val maxAgeMs: Long = 12 * 3_600_000L,
    val pastHours: Int = 3,
    val futureHours: Int = 24,
    val offsetHours: Int = 0,
) {
    /** Ändert sich etwas davon, muss neu verglichen werden. */
    fun signature(playlistUpdated: Long): String =
        listOf(source, countries, extraUrl, preferPublic, overrides.hashCode(), pastHours, futureHours, offsetHours, playlistUpdated).joinToString("|")
}

/** Lädt Playlists, speichert sie auf dem Gerät und baut Adressen. Alle Aufrufe blockieren: im IO-Thread nutzen. */
class Repository(private val root: File) {

    private fun dir(p: Playlist) = File(root, p.id).apply { mkdirs() }
    fun m3uFile(id: String) = File(File(root, id).apply { mkdirs() }, "list.m3u")
    private fun epgFile(p: Playlist) = File(dir(p), "epg.xml")
    fun clearEpg(p: Playlist) { epgFile(p).delete(); guideFile(p).delete() }
    fun delete(id: String) { File(root, id).deleteRecursively() }
    fun cacheSize(): Long = root.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    fun lastUpdate(p: Playlist): Long = File(dir(p), "updated").let { if (it.exists()) it.lastModified() else 0 }

    private fun libraryFile(p: Playlist) = File(dir(p), "library.bin")

    /** Schnellster Weg beim Start: die zuletzt fertig sortierte Fassung. */
    fun savedLibrary(p: Playlist): Library? = LibraryCache.read(libraryFile(p))?.takeIf { !it.isEmpty }

    fun load(p: Playlist, refresh: Boolean, ua: String, progress: OnStep): Library {
        val hasCache = lastUpdate(p) > 0
        val fetch = refresh || !hasCache
        if (!fetch) savedLibrary(p)?.let { return it }
        val lib = if (p.type == PlaylistType.XTREAM) loadXtream(p, fetch, ua, progress) else loadM3u(p, fetch, ua, progress)
        if (lib.isEmpty) throw IOException("In dieser Playlist wurde nichts Abspielbares gefunden.")
        progress("Wird gespeichert", 0.97f, "${count(lib.channels.size)} Sender, ${count(lib.movies.size)} Filme, ${count(lib.series.size)} Serien")
        try { LibraryCache.write(libraryFile(p), lib) } catch (e: IOException) { libraryFile(p).delete() }
        if (fetch) File(dir(p), "updated").apply { writeText("1"); setLastModified(System.currentTimeMillis()) }
        return lib
    }

    /** Anteil eines Downloads. Ohne bekannte Größe nähert er sich langsam dem Ende, statt zu raten. */
    private fun part(done: Long, total: Long): Float =
        if (total > 0) (done.toFloat() / total).coerceAtMost(0.99f) else 1f - 1f / (1f + done / 6_000_000f)
    private fun size(done: Long, total: Long) = if (total in 1..100_000) "" else if (total > done) "${megabytes(done)} von ${megabytes(total)} MB" else "${megabytes(done)} MB"

    private fun loadM3u(p: Playlist, fetch: Boolean, ua: String, progress: OnStep): Library {
        val f = m3uFile(p.id)
        if (fetch && p.type == PlaylistType.M3U_URL) {
            progress("Playlist wird geladen", 0f, "")
            Http.download(p.url, ua, f) { d, t -> progress("Playlist wird geladen", part(d, t) * 0.75f, size(d, t)) }
        }
        if (!f.exists()) throw IOException("Die Playlist-Datei fehlt. Bitte neu hinzufügen.")
        progress("Playlist wird sortiert", 0.8f, "${megabytes(f.length())} MB")
        return f.inputStream().use { M3uParser.parse(it.maybeGunzip().reader()) }
    }

    private fun api(p: Playlist, action: String = "", extra: String = ""): String =
        "${p.url}/player_api.php?username=${Http.enc(p.user)}&password=${Http.enc(p.pass)}" +
            (if (action.isEmpty()) "" else "&action=$action") + extra

    private fun loadXtream(p: Playlist, fetch: Boolean, ua: String, progress: OnStep): Library {
        val d = dir(p)
        val acc = File(d, "account.json")
        if (fetch) {
            progress("Anmeldung", 0f, "")
            val json = Http.text(api(p), ua)
            XtreamParser.account(json) ?: throw IOException("Anmeldung abgelehnt. Benutzername oder Passwort stimmt nicht.")
            acc.writeText(json)
        }
        val errors = ArrayList<Exception>()
        var from = 0.03f
        var found = ""
        fun <T> part(action: String, label: String, weight: Float, parse: (java.io.Reader) -> List<T>): List<T> {
            val f = File(d, "$action.json")
            if (fetch) try {
                progress("$label laden", from, found)
                Http.download(api(p, action), ua, f) { n, t -> progress("$label laden", from + part(n, t) * weight, listOf(found, size(n, t)).filter { it.isNotEmpty() }.joinToString(", ")) }
            } catch (e: Exception) {
                errors += e // Einzelne Bereiche dürfen fehlen, z. B. Anbieter ohne Filme.
            }
            from += weight
            if (!f.exists()) return emptyList()
            return try {
                f.inputStream().use { parse(it.maybeGunzip().bufferedReader()) }.also { l ->
                    if (!action.endsWith("categories")) found = listOf(found, "${count(l.size)} ${if (label == "Live-TV") "Sender" else label}").filter { it.isNotEmpty() }.joinToString(", ")
                    progress("$label sortiert", from, found)
                }
            } catch (e: Exception) {
                errors += e
                emptyList()
            }
        }

        val liveCats = part("get_live_categories", "Live-TV", 0.02f, XtreamParser::categories)
        val live = part("get_live_streams", "Live-TV", 0.20f, XtreamParser::channels)
        val vodCats = part("get_vod_categories", "Filme", 0.02f, XtreamParser::categories)
        val vod = part("get_vod_streams", "Filme", 0.35f, XtreamParser::movies)
        val serCats = part("get_series_categories", "Serien", 0.02f, XtreamParser::categories)
        val ser = part("get_series", "Serien", 0.30f, XtreamParser::series)
        if (live.isEmpty() && vod.isEmpty() && ser.isEmpty() && errors.isNotEmpty()) throw errors.first()

        return Library(
            clean(liveCats, live), live, clean(vodCats, vod), vod, clean(serCats, ser), ser,
            epgUrl = "${p.url}/xmltv.php?username=${Http.enc(p.user)}&password=${Http.enc(p.pass)}",
            account = acc.takeIf { it.exists() }?.let { XtreamParser.account(it.readText()) } ?: AccountInfo(),
        )
    }

    /** Behält die Reihenfolge des Anbieters, entfernt leere Kategorien und ergänzt unbekannte. */
    private fun clean(cats: List<Category>, items: List<MediaItemInfo>): List<Category> {
        val used = items.mapTo(LinkedHashSet()) { it.categoryId }
        val known = cats.mapTo(HashSet()) { it.id }
        return cats.filter { it.id in used } + used.filter { it !in known }.map { Category(it, "Sonstige") }
    }

    fun details(p: Playlist, m: Movie, ua: String): Details {
        if (p.type != PlaylistType.XTREAM) return Details()
        return XtreamParser.movieDetails(Http.text(api(p, "get_vod_info", "&vod_id=${m.source.substringBefore('.')}"), ua))
    }

    fun details(p: Playlist, s: Series, ua: String): Details {
        if (p.type != PlaylistType.XTREAM) return Details(episodes = s.episodes)
        return XtreamParser.seriesDetails(Http.text(api(p, "get_series_info", "&series_id=${Http.enc(s.remoteId)}"), ua))
    }

    private fun guideFile(p: Playlist) = File(dir(p), "guide.bin")
    fun savedGuide(p: Playlist): GuideCache.Saved? = GuideCache.read(guideFile(p))
    fun saveGuide(p: Playlist, g: Guide, signature: String) {
        try { GuideCache.write(guideFile(p), g, signature) } catch (e: java.io.IOException) { guideFile(p).delete() }
    }

    private fun publicFile(id: String) = File(File(root, "public").apply { mkdirs() }, "$id.xml.gz")

    private fun fetch(url: String, f: File, ua: String, maxAgeMs: Long, force: Boolean, onBytes: (Long, Long) -> Unit): Exception? {
        if (!force && f.exists() && System.currentTimeMillis() - f.lastModified() <= maxAgeMs) return null
        return try { Http.download(url, ua, f, onBytes); null } catch (e: Exception) { e }
    }

    fun guide(p: Playlist, lib: Library, ua: String, o: EpgOptions, force: Boolean, partial: ((Guide) -> Unit)? = null, progress: OnStep = { _, _, _ -> }): Guide {
        if (lib.channels.isEmpty()) return Guide()
        val channels = lib.channels.filter { !it.isDivider }
        val category = lib.liveCategories.associate { it.id to it.name }
        val now = System.currentTimeMillis()
        val from = now - o.pastHours * 3_600_000L
        val to = now + o.futureHours * 3_600_000L
        val problems = ArrayList<String>()

        // 1. Programm der Playlist
        var own: Map<String, List<Program>> = emptyMap()
        val ownId = HashMap<String, String>()
        val url = p.epgUrl.ifBlank { lib.epgUrl }
        if (o.source != EpgSource.PUBLIC && url.isNotBlank()) {
            progress("Programm der Playlist", 0f, "")
            val f = epgFile(p)
            val e = fetch(url, f, ua, o.maxAgeMs, force) { d, t -> progress("Programm der Playlist", part(d, t) * 0.3f, size(d, t)) }
            progress("Programm der Playlist wird gelesen", 0.32f, "")
            if (e != null) problems += "Playlist-EPG: ${e.message ?: "nicht erreichbar"}"
            if (f.exists()) try {
                val list = f.inputStream().use { XmltvParser.channels(it.maybeGunzip(), "own", "") }
                val known = list.mapTo(HashSet()) { it.id.lowercase() }
                val index = ChannelIndex(list)
                channels.forEach { c ->
                    val id = c.epgId.lowercase()
                    // Steht die ID nicht in der Datei, über den Namen suchen.
                    if (id.isNotEmpty() && (id in known || list.isEmpty())) ownId[c.key] = id
                    else if (!ChannelNames.isTimeshift(c.name)) index.find(c.name, "", "").firstOrNull { it.sure }?.let { ownId[c.key] = it.channel.id.lowercase() }
                }
                own = f.inputStream().use { XmltvParser.programs(it.maybeGunzip(), ownId.values.toHashSet(), from, to, o.offsetHours * 3_600_000L) }
            } catch (e: Exception) {
                problems += "Playlist-EPG ist beschädigt"
            }
        }

        // Zwischenstand: das Programm der Playlist ist schon brauchbar, während der Rest noch lädt.
        if (partial != null && own.isNotEmpty() && o.source == EpgSource.COMBINED) {
            val shared = HashMap<String, ChannelEpg>()
            partial(Guide(channels.associate { c ->
                val id = ownId[c.key].orEmpty()
                c.key to shared.getOrPut(id) { own[id].orEmpty().let { ChannelEpg(it, if (it.isEmpty()) EpgStatus.NONE else EpgStatus.OWN) } }
            }))
        }

        // 2. Öffentliche Quellen
        val countries = o.countries.ifEmpty { PublicEpg.detect(channels, lib.liveCategories) }
        val publicList = ArrayList<EpgChannel>()
        val programs = HashMap<String, List<Program>>()
        val hits = HashMap<String, List<ChannelIndex.Hit>>()
        if (o.source != EpgSource.PLAYLIST) {
            val sources = (if (o.extraUrl.isBlank()) emptyList() else listOf(PublicEpg.Source("extra-" + Integer.toHexString(o.extraUrl.hashCode()), "", o.extraUrl))) +
                PublicEpg.sources(countries)
            val files = ArrayList<Pair<PublicEpg.Source, File>>()
            sources.forEachIndexed { i, s ->
                val name = "Öffentliches Programm ${i + 1} von ${sources.size}"
                val start = 0.42f + 0.33f * i / sources.size
                progress(name, start, "")
                val f = publicFile(s.id)
                // Die Sammlungen werden nur einmal am Tag neu gebaut, öfter laden bringt nichts.
                val e = fetch(s.url, f, ua, maxOf(o.maxAgeMs, 6 * 3_600_000L), force) { d, t -> progress(name, start + part(d, t) * 0.33f / sources.size, size(d, t)) }
                if (e != null) problems += "${s.url.substringAfter("//").substringBefore('/')}: ${e.message ?: "nicht erreichbar"}"
                if (f.exists()) try {
                    publicList += f.inputStream().use { XmltvParser.channels(it.maybeGunzip(), s.id, s.country) }
                    files += s to f
                } catch (e: Exception) {
                    f.delete()
                }
            }
            progress("Sender werden zugeordnet", 0.76f, "${count(channels.size)} Sender")
            val index = ChannelIndex(publicList)
            val byRef = publicList.associateBy { it.ref }
            val cache = HashMap<String, List<ChannelIndex.Hit>>()
            channels.forEach { c ->
                val fixed = o.overrides[c.key]
                val h = when {
                    fixed == NO_EPG -> emptyList()
                    fixed != null && byRef[fixed] != null -> listOf(ChannelIndex.Hit(byRef.getValue(fixed), true))
                    ChannelNames.isTimeshift(c.name) -> emptyList()
                    else -> {
                        val land = ChannelNames.country(c.name, category[c.categoryId].orEmpty())
                        cache.getOrPut(c.name + "|" + c.epgId + "|" + land) { index.find(c.name, c.epgId, land) }
                    }
                }
                if (h.isNotEmpty()) hits[c.key] = h.take(4)
            }
            val wanted = hits.values.flatten().groupBy({ it.channel.source }, { it.channel.id.lowercase() })
            files.forEachIndexed { i, (s, f) ->
                progress("Sendungen werden gelesen", 0.78f + 0.12f * i / files.size, "")
                val ids = wanted[s.id]?.toHashSet() ?: return@forEachIndexed
                runCatching { f.inputStream().use { XmltvParser.programs(it.maybeGunzip(), ids, from, to) } }.getOrNull()
                    ?.forEach { (id, l) -> programs["${s.id}|$id"] = l }
            }
        }

        // 3. Vergleichen und zusammensetzen. HD-, FHD- und SD-Fassungen teilen sich das Ergebnis.
        progress("Programm wird verglichen", 0.9f, "")
        val done = HashMap<String, ChannelEpg>()
        val result = HashMap<String, ChannelEpg>(channels.size * 2)
        channels.forEachIndexed { i, c ->
            if (i % 50 == 0) progress("Programm wird verglichen", 0.9f + 0.1f * i / channels.size, "${count(i)} von ${count(channels.size)} Sendern")
            val id = ownId[c.key].orEmpty()
            val ownList = own[id].orEmpty()
            val candidates = hits[c.key].orEmpty()
            val hit = candidates.firstOrNull { h -> programs[h.channel.ref].orEmpty().any { !EpgMerge.isJunk(it.title) } } ?: candidates.firstOrNull()
            result[c.key] = done.getOrPut("$id#${hit?.channel?.ref}") {
                // Zweite öffentliche Quelle füllt Lücken der ersten.
                var pub = hit?.let { programs[it.channel.ref] }.orEmpty().filter { !EpgMerge.isJunk(it.title) }
                candidates.filter { it !== hit && it.sure && it.channel.country == hit?.channel?.country }.forEach { h ->
                    pub = EpgMerge.fill(pub, programs[h.channel.ref].orEmpty().filter { !EpgMerge.isJunk(it.title) })
                }
                EpgMerge.merge(ownList, pub, hit?.channel, hit?.sure == true, o.preferPublic)
            }
        }
        return Guide(result, publicList, if (o.source == EpgSource.PLAYLIST) emptyList() else countries, problems)
    }

    fun url(p: Playlist, section: Section, source: String, liveExt: String = "ts"): String {
        if (p.type != PlaylistType.XTREAM) return source
        val cred = "${Http.enc(p.user)}/${Http.enc(p.pass)}"
        return when (section) {
            Section.LIVE -> if (liveExt.isEmpty()) "${p.url}/$cred/$source" else "${p.url}/live/$cred/$source.$liveExt"
            Section.MOVIES -> "${p.url}/movie/$cred/$source"
            Section.SERIES -> "${p.url}/series/$cred/$source"
        }
    }

    fun programTable(p: Playlist, c: Channel, ua: String): List<Program> =
        XtreamParser.programTable(Http.text(api(p, "get_simple_data_table", "&stream_id=${Http.enc(c.source)}"), ua))

    /**
     * Nachträglich ansehen (Catch-up). Xtream erwartet die Startzeit in der Zeitzone des Servers.
     * Server sind unterschiedlich eingerichtet, deshalb mehrere Adressen, die beste zuerst.
     */
    fun archiveUrls(p: Playlist, acc: AccountInfo, c: Channel, prog: Program): List<String> {
        if (p.type != PlaylistType.XTREAM || c.archiveDays <= 0) return emptyList()
        val fmt = SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US)
        if (acc.timezone.isNotEmpty()) fmt.timeZone = TimeZone.getTimeZone(acc.timezone)
        val minutes = ((prog.end - prog.start) / 60_000).coerceAtLeast(1)
        val start = fmt.format(Date(prog.start))
        val path = "${p.url}/timeshift/${Http.enc(p.user)}/${Http.enc(p.pass)}/$minutes/$start/${c.source}"
        return listOf(
            "$path.ts", "$path.m3u8",
            "${p.url}/streaming/timeshift.php?username=${Http.enc(p.user)}&password=${Http.enc(p.pass)}&stream=${c.source}&start=$start&duration=$minutes",
        )
    }

    companion object {
        /** Räumt die eingegebene Serveradresse auf. */
        fun cleanServer(input: String): String {
            var s = input.trim()
            if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "http://$s"
            s = s.substringBefore('?').trimEnd('/')
            for (end in listOf("/player_api.php", "/get.php", "/xmltv.php", "/c")) s = s.removeSuffix(end)
            return s.trimEnd('/')
        }

        /** Ein Link der Form .../get.php?username=..&password=.. ist in Wahrheit ein Xtream-Zugang. */
        fun xtreamFromLink(link: String): Triple<String, String, String>? {
            val l = link.trim()
            if (!l.contains("/get.php?", true)) return null
            val q = l.substringAfter('?').split('&').associate {
                it.substringBefore('=').lowercase() to
                    runCatching { URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }.getOrDefault("")
            }
            val u = q["username"].orEmpty()
            val pw = q["password"].orEmpty()
            return if (u.isEmpty() || pw.isEmpty()) null else Triple(cleanServer(l), u, pw)
        }
    }
}
