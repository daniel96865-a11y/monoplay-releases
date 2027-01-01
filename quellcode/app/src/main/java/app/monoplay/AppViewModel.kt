package app.monoplay

import android.app.Application
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.monoplay.data.*
import kotlinx.coroutines.CancellationException
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

const val ALL = "*all"
/** Wirklich alles in einer Liste. [ALL] zeigt dagegen zuerst die Kategorien. */
const val EVERY = "*every"
const val FAV = "*fav"
const val RECENT = "*recent"
const val NEW = "*new"

/** Schwere Arbeit mit niedriger Priorität: die Oberfläche hat immer Vorfahrt. */
private val Background = java.util.concurrent.Executors.newFixedThreadPool(2) { r ->
    Thread { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }.apply { isDaemon = true; name = "hintergrund" }
}.asCoroutineDispatcher()

sealed interface Screen {
    val id: String

    data object Home : Screen { override val id = "home" }
    data object Guide : Screen { override val id = "guide" }
    data object Search : Screen { override val id = "search" }
    data class Settings(val page: String = "") : Screen { override val id = "settings:$page" }
    data class EditPlaylist(val playlistId: String = "") : Screen { override val id = "edit:$playlistId" }
    data class MovieDetail(val key: String) : Screen { override val id = "movie:$key" }
    data class SeriesDetail(val key: String) : Screen { override val id = "series:$key" }
}

data class VodItem(
    val key: String,
    val section: Section,
    val title: String,
    val subtitle: String,
    val image: String,
    val source: String,
    val seriesKey: String = "",
    /** Gesetzt bei Catch-up: fertige Adresse, kein Verlaufseintrag. */
    val directUrl: String = "",
    /** Weitere Adressen, falls die erste nicht geht. */
    val otherUrls: List<String> = emptyList(),
)

sealed interface PlayRequest {
    val index: Int

    data class Live(val channels: List<Channel>, override val index: Int) : PlayRequest
    data class Vod(val items: List<VodItem>, override val index: Int, val fromStart: Boolean = false,
        /** Filme oder Serien, deren Fassung das Gerät nicht zeigen konnte. */
        val failed: Set<String> = emptySet()) : PlayRequest
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(private val app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    val repo = Repository(File(app.filesDir, "playlists"))

    var playlists by mutableStateOf(prefs.loadPlaylists())
        private set
    var current by mutableStateOf<Playlist?>(null)
        private set
    var library by mutableStateOf(Library())
        private set
    var guide by mutableStateOf(Guide())
        private set
    var loading by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
    var epgStatus by mutableStateOf("")
        private set

    var favorites by mutableStateOf<Set<String>>(emptySet())
        private set
    var recentChannels by mutableStateOf<List<String>>(emptyList())
        private set
    var history by mutableStateOf<List<HistoryEntry>>(emptyList())
        private set
    var hidden by mutableStateOf<Set<String>>(emptySet())
        private set

    var stack by mutableStateOf<List<Screen>>(listOf(Screen.Home))
        private set
    var section by mutableStateOf(if (prefs.rememberPlace) prefs.lastSection else prefs.startSection)
    val category = mutableStateMapOf<Section, String>()
    var player by mutableStateOf<PlayRequest?>(null)
        private set
    var inPip by mutableStateOf(false)
    var now by mutableLongStateOf(System.currentTimeMillis())
        private set
    var sleepUntil by mutableLongStateOf(0L)

    // ---------- Gemerkte Positionen ----------
    // Liegen hier statt in der Oberfläche, damit Drehen, Player und Seitenwechsel sie nicht zurücksetzen.

    private val lists = HashMap<String, LazyListState>()
    private val grids = HashMap<String, LazyGridState>()
    private val scrolls = HashMap<String, ScrollState>()
    private var places: Map<String, Pair<Int, Int>> = emptyMap()

    fun listState(key: String, initial: Int = 0): LazyListState =
        lists.getOrPut(key) { places[key]?.let { LazyListState(it.first, it.second) } ?: LazyListState(initial, 0) }
    fun gridState(key: String): LazyGridState =
        grids.getOrPut(key) { places[key]?.let { LazyGridState(it.first, it.second) } ?: LazyGridState(0, 0) }
    fun scrollState(key: String): ScrollState = scrolls.getOrPut(key) { ScrollState(0) }

    private fun loadPlaces(p: Playlist) {
        lists.clear(); grids.clear(); places = emptyMap()
        if (!prefs.rememberPlace) return
        places = prefs.loadKeys("place", p.id).mapNotNull { s ->
            val parts = s.split('\t')
            if (parts.size != 3) null else parts[0] to ((parts[1].toIntOrNull() ?: 0) to (parts[2].toIntOrNull() ?: 0))
        }.toMap()
        prefs.loadKeys("category", p.id).forEach { s ->
            Section.entries.firstOrNull { it.name == s.substringBefore('=') }?.let { category[it] = s.substringAfter('=') }
        }
    }

    /** Wird beim Verlassen der App und beim Wechsel der Playlist aufgerufen. */
    fun savePlaces() {
        val p = current ?: return
        prefs.lastSection = section
        // Noch nicht geöffnete Listen behalten ihren alten Stand.
        val all = LinkedHashMap(places)
        lists.forEach { (k, v) -> if (k.startsWith("h:")) all[k] = v.firstVisibleItemIndex to v.firstVisibleItemScrollOffset }
        grids.forEach { (k, v) -> if (k.startsWith("h:")) all[k] = v.firstVisibleItemIndex to v.firstVisibleItemScrollOffset }
        prefs.saveKeys("place", p.id, all.filterValues { it.first > 0 || it.second > 0 }.map { (k, v) -> "$k\t${v.first}\t${v.second}" }.takeLast(400))
        prefs.saveKeys("category", p.id, category.map { (k, v) -> "${k.name}=$v" })
    }

    private val detailCache = HashMap<String, Details>()
    private val listCache = HashMap<String, List<MediaItemInfo>>()
    private fun cacheKey(s: Section, cat: String, visible: List<Category>, sort: SortBy) = "$s|$cat|$sort|${visible.hashCode()}"
    /** Schon einmal berechnete Liste. So steht beim Zurückgehen sofort alles wieder da. */
    fun cachedItems(s: Section, cat: String, visible: List<Category>, sort: SortBy): List<MediaItemInfo>? = listCache[cacheKey(s, cat, visible, sort)]
    fun cachedDetails(key: String): Details? = detailCache[key]
    var searchText by mutableStateOf("")
    var searchResult: Map<Section, List<MediaItemInfo>> = emptyMap()

    // ---------- Funktionierende Wege je Sender ----------

    private val ways = HashMap<String, String>()
    fun wayOf(c: Channel): String? = ways[c.key]
    fun rememberWay(c: Channel, id: String, isDefault: Boolean) {
        if (isDefault && c.key !in ways || ways[c.key] == id) return
        ways[c.key] = id
        current?.let { p -> prefs.saveKeys("ways", p.id, ways.map { (k, v) -> "$k=$v" }) }
    }

    var epgBusy by mutableStateOf(false)
        private set
    @Volatile private var epgRun = 0
    /** Von Hand zugeordnete EPG-Sender: Sender -> EpgChannel.ref oder NO_EPG. */
    var epgOverrides by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** [ref] null: wieder automatisch. Gilt für alle Fassungen (HD, SD, ...) dieses Senders. */
    fun assignEpg(c: Channel, ref: String?) {
        val name = ChannelNames.keys(c.name).exact
        val same = library.channels.filter { it.key == c.key || ChannelNames.keys(it.name).exact == name }.map { it.key }
        epgOverrides = if (ref == null) epgOverrides - same.toSet() else epgOverrides + same.associateWith { ref }
        current?.let { p -> prefs.saveKeys("epgmap", p.id, epgOverrides.map { (k, v) -> "$k\t$v" }) }
        loadEpg(false)
    }

    /** Fernseher: Menü und Kategorien links. Klappen ein, sobald der Fokus in der Liste steht. */
    var menuOpen by mutableStateOf(true)
    /** Nach dem Öffnen einer Kachel soll der Fokus gleich auf dem ersten Eintrag stehen. */
    var focusContent = false
    var startFocused = false

    var settingsPage by mutableStateOf("look")

    /** Auf dem Fernseher: hier soll der Fokus stehen, wenn man aus Player oder Detailseite zurückkommt. */
    var focusKey = ""

    private var loadJob: Job? = null
    /** Nur ein Schreiber, damit nie ein älterer Stand einen neueren überschreibt. */
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private var epgJob: Job? = null


    // ---------- Navigation ----------

    fun go(s: Screen) { stack = stack + s }
    fun back(): Boolean {
        if (stack.size <= 1) return false
        when (val s = stack.last()) {
            is Screen.MovieDetail -> focusKey = s.key
            is Screen.SeriesDetail -> focusKey = s.key
            else -> Unit
        }
        stack = stack.dropLast(1)
        return true
    }
    fun home() { stack = listOf(Screen.Home) }

    // ---------- Playlists ----------

    fun open(p: Playlist, first: Boolean = false) {
        if (!first) savePlaces()
        current = p
        prefs.currentPlaylist = p.id
        library = Library(); guide = Guide(); epgStatus = ""
        playlistWork = null; epgWork = null; results = emptyList()
        newKeys = LinkedHashSet(prefs.loadKeys("new", p.id))
        lastPlaylistNews = prefs.loadKeys("newsplaylist", p.id).firstOrNull().orEmpty()
        lastEpgNews = prefs.loadKeys("newsepg", p.id).firstOrNull().orEmpty()
        category.clear(); detailCache.clear(); listCache.clear(); replayCache.clear()
        searchText = ""; searchResult = emptyMap()
        loadPlaces(p)
        epgOverrides = prefs.loadKeys("epgmap", p.id).associate { it.substringBefore('\t') to it.substringAfter('\t') }
        ways.clear()
        prefs.loadKeys("ways", p.id).forEach { ways[it.substringBefore('=')] = it.substringAfter('=') }
        favorites = prefs.loadKeys("fav", p.id).toSet()
        recentChannels = prefs.loadKeys("recent", p.id)
        hidden = prefs.loadKeys("hidden", p.id).toSet()
        history = prefs.loadHistory(p.id)
        refresh(force = false, first = first)
    }

    fun refresh(force: Boolean, first: Boolean = false) {
        val p = current ?: return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            error = null
            loading = "Playlist wird geöffnet"
            val updated = repo.lastUpdate(p)
            val hours = prefs.playlistRefreshHours
            val stale = updated > 0 && hours > 0 && p.type != PlaylistType.M3U_FILE &&
                System.currentTimeMillis() - updated > hours * 3_600_000L
            // Erst den gespeicherten Stand zeigen, danach im Hintergrund aktualisieren.
            val ok = load(p, force, quiet = false)
            if (ok && first) startLastChannel()
            if (ok && stale && !force) load(p, true, quiet = true)
            if (current?.id == p.id) loading = null
            if (ok) loadEpg(force)
        }
    }

    private suspend fun load(p: Playlist, fetch: Boolean, quiet: Boolean): Boolean {
        val ua = prefs.userAgent
        val old = library
        val show = reporter("Playlist") { w -> if (current?.id == p.id) { if (!quiet && library.isEmpty) loading = w?.step ?: loading; playlistWork = w } }
        // Ist schon etwas zu sehen, läuft das Laden mit niedriger Priorität, damit nichts ruckelt.
        val result = withContext(if (old.isEmpty) Dispatchers.IO else Background) { runCatching { repo.load(p, fetch, ua, show) to System.currentTimeMillis() } }
        playlistWork = null
        if (current?.id != p.id) return false
        result.onSuccess { (lib, _) ->
            if (fetch) {
                val changes = if (old.isEmpty) null else withContext(Background) { compare(old, lib) }
                if (current?.id != p.id) return false
                if (changes != null && !changes.isEmpty) saveNew(p, changes.keys())
                val total = "${count(lib.channels.size)} Sender, ${count(lib.movies.size)} Filme, ${count(lib.series.size)} Serien"
                report(UpdateResult(
                    if (changes == null) "Playlist geladen" else "Playlist aktualisiert",
                    changes?.lines().orEmpty().ifEmpty { if (changes == null) emptyList() else listOf("Nichts Neues, alles aktuell") },
                    total, changes?.isEmpty == false,
                ), p, "playlist")
            }
            library = lib; detailCache.clear(); listCache.clear()
        }
        result.onFailure {
            if (old.isEmpty) { if (!quiet) error = explain(it) }
            else if (fetch) report(UpdateResult("Playlist nicht aktualisiert", listOf(explain(it)), "Der alte Stand bleibt erhalten.", false), p, "")
        }
        return result.isSuccess || !old.isEmpty
    }

    // ---------- Fortschritt und Neues ----------

    var playlistWork by mutableStateOf<Work?>(null)
        private set
    var epgWork by mutableStateOf<Work?>(null)
        private set
    var results by mutableStateOf<List<UpdateResult>>(emptyList())
        private set
    /** Letztes Ergebnis je Bereich als Text für die Einstellungen. */
    var lastPlaylistNews by mutableStateOf("")
        private set
    var lastEpgNews by mutableStateOf("")
        private set
    var newKeys by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Meldet höchstens fünfmal pro Sekunde, damit die Anzeige selbst nicht bremst. */
    private fun reporter(title: String, set: (Work?) -> Unit): OnStep {
        var last = 0L
        var lastStep = ""
        return { step, part, detail ->
            val t = android.os.SystemClock.elapsedRealtime()
            if (t - last > 200 || step != lastStep && t - last > 60) {
                last = t; lastStep = step
                val w = Work(title, step, (part * 100).toInt().coerceIn(0, 99), detail)
                viewModelScope.launch { set(w) }
            }
        }
    }

    private fun report(r: UpdateResult, p: Playlist, kind: String) {
        results = results.filter { it.title != r.title }.takeLast(1) + r
        if (kind.isNotEmpty()) {
            val text = java.text.SimpleDateFormat("d.M., HH:mm", java.util.Locale.GERMANY).format(java.util.Date()) + ": " + r.news.joinToString(", ").ifEmpty { r.total }
            if (kind == "epg") lastEpgNews = text else lastPlaylistNews = text
            prefs.saveKeys("news$kind", p.id, listOf(text))
        }
        viewModelScope.launch { delay(10_000); dismiss(r) }
    }
    fun dismiss(r: UpdateResult) { results = results.filter { it !== r } }

    private fun saveNew(p: Playlist, keys: List<String>) {
        newKeys = LinkedHashSet(keys)
        prefs.saveKeys("new", p.id, keys)
    }
    fun newCount(s: Section): Int = newKeys.count { library.byKey(s, it) != null }

    /** Öffnet den ersten Bereich, in dem es Neues gibt. */
    fun showNew() {
        results = emptyList()
        val s = (listOf(section) + Section.entries).firstOrNull { newCount(it) > 0 } ?: return
        home(); section = s; category[s] = NEW
    }

    fun loadEpg(force: Boolean) {
        val p = current ?: return
        if (!prefs.epgEnabled) { epgJob?.cancel(); epgRun++; epgBusy = false; epgWork = null; guide = Guide(); epgStatus = "Ausgeschaltet"; return }
        epgJob?.cancel()
        val lib = library
        val run = ++epgRun
        epgBusy = true
        epgJob = viewModelScope.launch {
            epgStatus = "Wird geladen"
            val ua = prefs.userAgent
            val o = EpgOptions(
                prefs.epgSource, prefs.epgCountries.split(',').filter { it.isNotBlank() }, prefs.epgExtraUrl, prefs.epgPreferPublic, epgOverrides,
                prefs.epgRefreshHours * 3_600_000L, prefs.epgPastHours, prefs.epgFutureHours, prefs.epgOffsetHours,
            )
            val signature = o.signature(repo.lastUpdate(p))
            if (guide.isEmpty || !force) {
                val saved = withContext(Dispatchers.IO) { runCatching { repo.savedGuide(p) }.getOrNull() }
                if (run != epgRun) return@launch
                if (saved != null && !saved.guide.isEmpty) {
                    if (guide.isEmpty) { guide = saved.guide; now = System.currentTimeMillis() }
                    // Frisch genug: nichts neu laden und nichts neu vergleichen.
                    val limit = minOf(prefs.epgRefreshHours, prefs.epgFutureHours / 2).coerceAtLeast(1) * 3_600_000L
                    if (!force && saved.signature == signature && System.currentTimeMillis() - saved.time < limit) {
                        guide = saved.guide
                        epgBusy = false; epgStatus = summary(saved.guide)
                        return@launch
                    }
                }
            }
            val before = guide
            val show = reporter("Programm") { w -> if (epgBusy && epgRun == run && w != null) { epgWork = w; epgStatus = "${w.step}, ${w.percent} %" } }
            val r = withContext(Background) {
                runCatching {
                    repo.guide(p, lib, ua, o, force, partial = { g ->
                        viewModelScope.launch { if (epgRun == run && guide.isEmpty) guide = g }
                    }) { step, part, detail ->
                        // Ein überholter Durchlauf bricht hier ab, statt im Hintergrund weiterzuladen.
                        if (epgRun != run) throw CancellationException()
                        show(step, part, detail)
                    }
                }
            }
            if (current?.id != p.id || run != epgRun) return@launch
            epgBusy = false; epgWork = null
            r.onSuccess {
                val fresh = withContext(Background) { newPrograms(before, it) }
                if (run != epgRun) return@launch
                guide = it
                epgStatus = summary(it)
                val more = it.channelCount - before.channelCount
                report(UpdateResult(
                    "Programm aktualisiert",
                    listOfNotNull(
                        if (fresh > 0) "+${count(fresh)} Sendungen" else "Keine neuen Sendungen",
                        if (more > 0 && !before.isEmpty) "+${count(more)} Sender mit Programm" else null,
                    ),
                    if (it.total > 0) "${count(it.channelCount)} von ${count(it.total)} Sendern (${it.channelCount * 100 / it.total} %)" else "", fresh > 0,
                ), p, "epg")
                if (!it.isEmpty) withContext(Dispatchers.IO) { runCatching { repo.saveGuide(p, it, signature) } }
            }
            r.onFailure { epgStatus = "Fehler: " + explain(it) }
        }
    }

    private fun summary(g: Guide) = if (g.isEmpty) "Keine passenden Programmdaten" else "${g.channelCount} von ${g.total} Sendern mit Programm"

    private fun explain(t: Throwable): String = when (t) {
        is java.net.UnknownHostException -> "Server nicht gefunden. Adresse und Internetverbindung prüfen."
        is java.net.SocketTimeoutException -> "Der Server antwortet nicht. Später noch einmal versuchen."
        is java.net.ConnectException -> "Keine Verbindung zum Server. Adresse und Port prüfen."
        is java.net.MalformedURLException -> "Die Adresse ist ungültig."
        is OutOfMemoryError -> "Die Playlist ist zu groß für dieses Gerät."
        else -> t.message ?: "Unbekannter Fehler"
    }

    /** Prüft die Playlist und speichert sie nur, wenn sie sich laden lässt. */
    fun savePlaylist(p: Playlist, file: Uri?, onDone: (String?) -> Unit) {
        saving = true
        viewModelScope.launch {
            val ua = prefs.userAgent
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    if (file != null) {
                        val input = app.contentResolver.openInputStream(file) ?: error("Datei lässt sich nicht öffnen.")
                        input.use { i -> repo.m3uFile(p.id).outputStream().use { o -> i.copyTo(o) } }
                    }
                    repo.load(p, true, ua, reporter("Playlist") { w -> if (saving) playlistWork = w })
                    repo.clearEpg(p)
                    Unit
                }
            }
            saving = false; playlistWork = null
            r.onFailure {
                if (playlists.none { q -> q.id == p.id }) withContext(Dispatchers.IO) { repo.delete(p.id) }
                onDone(explain(it))
            }
            r.onSuccess {
                playlists = if (playlists.any { it.id == p.id }) playlists.map { if (it.id == p.id) p else it } else playlists + p
                prefs.savePlaylists(playlists)
                onDone(null)
                home()
                open(p)
                val lib = withContext(Dispatchers.IO) { repo.savedLibrary(p) }
                if (lib != null) report(UpdateResult("Playlist geladen", emptyList(), "${count(lib.channels.size)} Sender, ${count(lib.movies.size)} Filme, ${count(lib.series.size)} Serien", false), p, "playlist")
            }
        }
    }
    private var saving = false

    fun addDemo(onDone: (String?) -> Unit) {
        val id = newId()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                app.assets.open("demo.m3u").use { i -> repo.m3uFile(id).outputStream().use { i.copyTo(it) } }
            }
            savePlaylist(Playlist(id, "Demo", PlaylistType.M3U_FILE, ""), null, onDone)
        }
    }

    fun deletePlaylist(p: Playlist) {
        playlists = playlists.filter { it.id != p.id }
        prefs.savePlaylists(playlists)
        prefs.forget(p.id)
        viewModelScope.launch(Dispatchers.IO) { repo.delete(p.id) }
        if (current?.id == p.id) {
            val next = playlists.firstOrNull()
            current = null // sonst würde die Position der gelöschten Playlist wieder gespeichert
            if (next != null) open(next) else {
                loadJob?.cancel(); epgJob?.cancel()
                current = null; library = Library(); guide = Guide(); loading = null; error = null
                prefs.currentPlaylist = ""
                home()
            }
        }
    }

    fun newId(): String = UUID.randomUUID().toString()

    // ---------- Sichtbare Inhalte ----------

    private val adultWords = listOf("xxx", "adult", "18+", "+18", "porn", "erotik", "erotic")
    fun isAdult(c: Category): Boolean = c.name.lowercase().let { n -> adultWords.any { it in n } }
    private fun hiddenId(s: Section, c: Category) = s.name + ":" + c.id
    fun isHidden(s: Section, c: Category) = hiddenId(s, c) in hidden

    fun toggleHidden(s: Section, c: Category) {
        val id = hiddenId(s, c)
        hidden = if (id in hidden) hidden - id else hidden + id
        current?.let { prefs.saveKeys("hidden", it.id, hidden) }
    }

    fun categories(s: Section): List<Category> =
        library.categories(s).filter { !isHidden(s, it) && !(prefs.hideAdult && isAdult(it)) }

    /** Ergebnis wird im Hintergrund berechnet, siehe HomeScreen. */
    fun items(lib: Library, s: Section, cat: String, visible: List<Category>, sort: SortBy): List<MediaItemInfo> {
        val everything = visible.size == lib.categories(s).size
        val ids = visible.mapTo(HashSet()) { it.id }
        fun ok(i: MediaItemInfo) = everything || i.categoryId in ids
        return when (cat) {
            NEW -> newKeys.mapNotNull { lib.byKey(s, it) }.filter(::ok)
            FAV -> favorites.mapNotNull { lib.byKey(s, it) }.filter(::ok)
            RECENT -> when (s) {
                Section.LIVE -> recentChannels.mapNotNull { lib.channelByKey[it] }
                Section.MOVIES -> history.filter { it.section == s }.mapNotNull { lib.movieByKey[it.key] }
                Section.SERIES -> history.filter { it.section == s }.mapNotNull { lib.seriesByKey[it.seriesKey] }.distinct()
            }.filter(::ok)
            ALL, EVERY -> sorted(if (everything) lib.all(s) else lib.all(s).filter(::ok), sort)
            else -> sorted(lib.inCategory(s, cat), sort)
        }
    }

    suspend fun loadItems(s: Section, cat: String, visible: List<Category>, sort: SortBy): List<MediaItemInfo> {
        val lib = library
        cachedItems(s, cat, visible, sort)?.let { return it }
        val r = withContext(Dispatchers.Default) { items(lib, s, cat, visible, sort) }
        if (lib === library) listCache[cacheKey(s, cat, visible, sort)] = r
        return r
    }

    private fun sorted(l: List<MediaItemInfo>, sort: SortBy): List<MediaItemInfo> = when (sort) {
        SortBy.PLAYLIST -> l
        SortBy.NAME -> l.sortedBy { it.name.lowercase() }
        SortBy.NEWEST -> l.sortedByDescending { if (it is Movie) it.added else if (it is Series) it.added else 0L }
        SortBy.RATING -> l.sortedByDescending {
            (if (it is Movie) it.rating else if (it is Series) it.rating else "").replace(',', '.').toFloatOrNull() ?: 0f
        }
    }

    fun search(lib: Library, query: String): Map<Section, List<MediaItemInfo>> {
        val words = query.lowercase().split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyMap()
        return Section.entries.associateWith { s ->
            val ids = categories(s).mapTo(HashSet()) { it.id }
            lib.all(s).asSequence()
                .filter { it.categoryId in ids && (it as? Channel)?.isDivider != true }
                .filter { i -> i.name.lowercase().let { n -> words.all { it in n } } }
                .take(150).toList()
        }
    }

    suspend fun details(item: MediaItemInfo): Result<Details> {
        detailCache[item.key]?.let { return Result.success(it) }
        val p = current ?: return Result.failure(IllegalStateException("Keine Playlist"))
        val ua = prefs.userAgent
        return withContext(Dispatchers.IO) {
            runCatching {
                when (item) {
                    is Movie -> repo.details(p, item, ua)
                    is Series -> repo.details(p, item, ua)
                    is Channel -> Details()
                }
            }
        }.fold({ detailCache[item.key] = it; Result.success(it) }, { Result.failure(Exception(explain(it))) })
    }

    // ---------- Favoriten und Verlauf ----------

    fun toggleFavorite(key: String) {
        favorites = if (key in favorites) favorites - key else favorites + key
        current?.let { prefs.saveKeys("fav", it.id, favorites) }
    }

    fun continueWatching(s: Section): List<HistoryEntry> {
        val l = history.filter { it.section == s && !it.finished && it.position > 30_000 }
        return if (s == Section.SERIES) l.distinctBy { it.seriesKey } else l
    }

    fun historyOf(key: String) = history.firstOrNull { it.key == key }

    fun savePosition(item: VodItem, position: Long, duration: Long) {
        if (item.directUrl.isNotEmpty() || duration <= 0 || position < 5_000) return
        val e = HistoryEntry(
            item.key, item.section, item.title, item.subtitle, item.image, item.source,
            position, duration, System.currentTimeMillis(), item.seriesKey,
        )
        history = (listOf(e) + history.filter { it.key != item.key }).take(300)
        val p = current ?: return
        val copy = history
        viewModelScope.launch(writer) { prefs.saveHistory(p.id, copy) }
    }

    fun setWatched(item: VodItem, watched: Boolean) {
        if (watched) savePosition(item, 100_000, 100_000) else removeHistory(item.key)
    }

    fun removeHistory(key: String) {
        history = history.filter { it.key != key }
        current?.let { prefs.saveHistory(it.id, history) }
    }

    fun clearHistory() {
        history = emptyList(); recentChannels = emptyList()
        current?.let { prefs.saveHistory(it.id, history); prefs.saveKeys("recent", it.id, recentChannels) }
    }

    fun clearFavorites() {
        favorites = emptySet()
        current?.let { prefs.saveKeys("fav", it.id, favorites) }
    }

    fun channelWatched(c: Channel) {
        recentChannels = (listOf(c.key) + recentChannels.filter { it != c.key }).take(40)
        current?.let { prefs.saveKeys("recent", it.id, recentChannels) }
    }

    // ---------- Wiedergabe ----------

    private fun startLastChannel() {
        if (!prefs.startLastChannel || player != null) return
        val c = recentChannels.firstOrNull()?.let { library.channelByKey[it] } ?: return
        val list = library.channels
        play(PlayRequest.Live(list, list.indexOf(c).coerceAtLeast(0)))
    }

    fun playChannel(c: Channel, all: List<Channel>) {
        val list = all.filter { !it.isDivider || it.key == c.key }
        val i = list.indexOfFirst { it.key == c.key }
        play(if (i >= 0) PlayRequest.Live(list, i) else PlayRequest.Live(listOf(c), 0))
    }

    fun playMovie(m: Movie, fromStart: Boolean = false) =
        play(PlayRequest.Vod(listOf(VodItem(m.key, Section.MOVIES, m.name, "", m.image, m.source)), 0, fromStart))

    fun episodeItem(s: Series, e: Episode) = VodItem(
        e.key, Section.SERIES, s.name, "S${e.season} F${e.number}  ${e.title}", s.image, e.source, s.key,
    )

    fun playEpisode(s: Series, episodes: List<Episode>, e: Episode, fromStart: Boolean = false) =
        play(PlayRequest.Vod(episodes.map { episodeItem(s, it) }, episodes.indexOf(e).coerceAtLeast(0), fromStart))

    fun playHistory(h: HistoryEntry) {
        // Bei Serien die ganze Folgenliste laden, damit es danach automatisch weitergehen kann.
        val s = library.seriesByKey[h.seriesKey]
        val single = VodItem(h.key, h.section, h.title, h.subtitle, h.image, h.source, h.seriesKey)
        if (s == null) { play(PlayRequest.Vod(listOf(single), 0)); return }
        viewModelScope.launch {
            val eps = details(s).getOrNull()?.episodes.orEmpty()
            val e = eps.firstOrNull { it.key == h.key }
            if (e != null) playEpisode(s, eps, e) else play(PlayRequest.Vod(listOf(single), 0))
        }
    }

    /**
     * Sucht denselben Film oder dieselbe Folge in einer Fassung ohne Dolby Vision und spielt sie ab.
     * Liefert false, wenn die Playlist keine hat.
     */
    suspend fun playOtherVersion(r: PlayRequest.Vod, item: VodItem): Boolean {
        val lib = library
        val isSeries = item.section == Section.SERIES
        val own: MediaItemInfo = (if (isSeries) lib.seriesByKey[item.seriesKey] else lib.movieByKey[item.key]) ?: return false
        val failed = r.failed + own.key
        val ids = categories(item.section).mapTo(HashSet()) { it.id }
        val found = withContext(Dispatchers.Default) {
            Versions.others(own, lib.all(item.section)).filter { it.categoryId in ids && it.key !in failed }.take(4)
        }
        fun start(next: PlayRequest.Vod, name: String): Boolean {
            if (player !== r) return true // Inzwischen geschlossen oder etwas anderes gewählt.
            toast("Dein Gerät kann Dolby Vision nicht zeigen. Es läuft „$name“.")
            play(next)
            return true
        }
        if (!isSeries) {
            val m = found.firstOrNull() as? Movie ?: return false
            return start(PlayRequest.Vod(listOf(VodItem(m.key, Section.MOVIES, m.name, "", m.image, m.source)), 0, r.fromStart, failed), m.name)
        }
        val wanted = details(own).getOrNull()?.episodes?.firstOrNull { it.key == item.key } ?: return false
        for (s in found.filterIsInstance<Series>()) {
            val eps = details(s).getOrNull()?.episodes.orEmpty()
            val i = eps.indexOfFirst { it.season == wanted.season && it.number == wanted.number }
            if (i >= 0) return start(PlayRequest.Vod(eps.map { episodeItem(s, it) }, i, r.fromStart, failed), s.name)
        }
        return false
    }

    fun canReplay(c: Channel, p: Program): Boolean =
        c.archiveDays > 0 && current?.type == PlaylistType.XTREAM && p.start < now &&
            p.start > now - c.archiveDays * 86_400_000L

    private val replayCache = HashMap<String, List<Program>>()

    /** Vergangenes Programm eines Senders. Fragt den Anbieter direkt, damit es unabhängig von der EPG-Einstellung reicht. */
    suspend fun replayPrograms(c: Channel): List<Program> {
        val pl = current ?: return emptyList()
        val ua = prefs.userAgent
        val table = replayCache[c.key] ?: withContext(Dispatchers.IO) {
            runCatching { repo.programTable(pl, c, ua) }.getOrDefault(emptyList())
        }.also { if (it.isNotEmpty()) replayCache[c.key] = it }
        val limit = System.currentTimeMillis()
        // Hat der Anbieter keine eigene Liste, hilft das Programm aus dem EPG.
        return EpgMerge.fill(table.filter { !EpgMerge.isJunk(it.title) }, guide.programs(c)).filter { it.start < limit && canReplay(c, it) }
    }

    /** [queue]: folgende Sendungen, damit es danach von selbst weitergeht. [live]: dorthin führt Zurück. */
    fun playArchive(c: Channel, p: Program, queue: List<Program> = emptyList(), live: PlayRequest.Live? = null) {
        val pl = current ?: return
        val list = (listOf(p) + queue.filter { it.start > p.start && canReplay(c, it) }.sortedBy { it.start }).take(40)
        val items = list.mapNotNull { x ->
            val urls = repo.archiveUrls(pl, library.account, c, x)
            if (urls.isEmpty()) null else VodItem(
                "A" + c.key + x.start, Section.LIVE, x.title, c.name + ", " + java.text.SimpleDateFormat("EE HH:mm", java.util.Locale.GERMANY).format(java.util.Date(x.start)),
                c.image, "", directUrl = urls[0], otherUrls = urls.drop(1),
            )
        }
        if (items.isEmpty()) return
        returnTo = live
        play(PlayRequest.Vod(items, 0, true))
    }
    private var returnTo: PlayRequest? = null

    private fun play(r: PlayRequest) { player = r }
    /** Nach einem Rückblick geht es zurück zum laufenden Sender, außer [all] ist gesetzt. */
    fun closePlayer(all: Boolean = false) {
        val back = returnTo
        returnTo = null
        player = if (all) null else back
        if (player == null) sleepUntil = 0
        now = System.currentTimeMillis()
    }

    fun streamUrl(section: Section, source: String, liveExt: String = prefs.liveFormat.ext): String =
        current?.let { repo.url(it, section, source, liveExt) }.orEmpty()

    // ---------- Update der App ----------

    var update by mutableStateOf<AppUpdate?>(null)
        private set
    /** Fenster mit den Neuigkeiten und dem Knopf zum Aktualisieren. */
    var updateOpen by mutableStateOf(false)
    var updateWork by mutableStateOf<Work?>(null)
        private set
    var updateStatus by mutableStateOf("")
        private set
    /** Nach einem Update: was seit der vorigen Fassung neu ist. */
    var whatsNew by mutableStateOf<List<Release>>(emptyList())

    fun changelog(): List<Release> = runCatching {
        Updater.releases(JsonParser.parseString(app.assets.open("changelog.json").reader().use { it.readText() }).asJsonArray)
    }.getOrDefault(emptyList())

    private fun startUpdater() {
        val last = prefs.lastVersion
        if (last < BuildConfig.VERSION_CODE) {
            if (last > 0 || playlists.isNotEmpty()) whatsNew = changelog().filter { it.code > (if (last > 0) last else BuildConfig.VERSION_CODE - 1) }
            prefs.lastVersion = BuildConfig.VERSION_CODE
        }
        viewModelScope.launch {
            delay(4_000)
            File(app.cacheDir, "updates").listFiles()?.forEach { it.delete() }
            while (true) {
                if (prefs.autoUpdate && System.currentTimeMillis() - (prefs.lastUpdateCheck.toLongOrNull() ?: 0) > 6 * 3_600_000L) checkUpdate(false)
                delay(3_600_000)
            }
        }
    }

    fun checkUpdate(byHand: Boolean) {
        if (updateWork != null) return
        viewModelScope.launch {
            updateStatus = "Suche nach einer neuen Version"
            val r = withContext(Dispatchers.IO) { runCatching { Updater.parse(Http.text(BuildConfig.UPDATE_URL + "update.json", ""), BuildConfig.VERSION_CODE) } }
            r.onFailure { updateStatus = if (byHand) "Gerade nicht erreichbar. Später noch einmal versuchen." else "" }
            r.onSuccess { u ->
                prefs.lastUpdateCheck = System.currentTimeMillis().toString()
                update = u
                updateStatus = if (u == null) "Du hast die neueste Version." else "Version ${u.name} ist da."
                if (u != null && (byHand || u.code != prefs.skippedVersion)) updateOpen = true
            }
        }
    }

    fun skipUpdate() { update?.let { prefs.skippedVersion = it.code }; updateOpen = false }

    fun installUpdate() {
        val u = update ?: return
        if (updateWork != null) return
        viewModelScope.launch {
            val title = "Version ${u.name}"
            updateWork = Work(title, "Update wird geladen", 0, "")
            val show = reporter(title) { w -> if (updateWork != null) updateWork = w }
            val f = File(File(app.cacheDir, "updates"), u.file)
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    if (!f.exists() || Updater.sha256(f) != u.sha256) Http.download(BuildConfig.UPDATE_URL + u.file, "", f) { n, t ->
                        val all = if (t > 0) t else u.size
                        show("Update wird geladen", if (all > 0) n.toFloat() / all else 0f, "${megabytes(n)} von ${megabytes(all)} MB")
                    }
                    if (Updater.sha256(f) != u.sha256) { f.delete(); throw java.io.IOException("Die Datei ist beschädigt. Bitte noch einmal laden.") }
                }
            }
            updateWork = null
            r.onFailure { updateStatus = explain(it); toast(updateStatus) }
            r.onSuccess {
                updateStatus = "Geladen. Android fragt jetzt, ob installiert werden soll."
                val uri = androidx.core.content.FileProvider.getUriForFile(app, app.packageName + ".files", f)
                val i = android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { app.startActivity(i) }.onFailure { toast("Das Gerät kann die Datei nicht öffnen.") }
            }
        }
    }

    val isXtream get() = current?.type == PlaylistType.XTREAM

    fun toast(s: String) { Toast.makeText(app, s, Toast.LENGTH_LONG).show() }

    // Steht am Ende, damit alle Felder oben schon angelegt sind.
    init {
        (playlists.firstOrNull { it.id == prefs.currentPlaylist } ?: playlists.firstOrNull())?.let { open(it, first = true) }
        startUpdater()
        viewModelScope.launch {
            while (true) {
                delay(20_000)
                now = System.currentTimeMillis()
            }
        }
    }
}
