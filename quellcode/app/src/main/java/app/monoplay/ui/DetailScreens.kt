package app.monoplay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.monoplay.*
import app.monoplay.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
private fun rememberDetails(vm: AppViewModel, item: MediaItemInfo?): State<Result<Details>?> =
    produceState<Result<Details>?>(item?.let { vm.cachedDetails(it.key) }?.let { Result.success(it) }, item?.key, vm.library) { if (item != null) value = vm.details(item) }

@Composable
private fun Hero(
    vm: AppViewModel, item: MediaItemInfo, d: Details, buttons: @Composable RowScope.() -> Unit,
) {
    val ui = LocalUi.current
    val c = ui.colors
    val fav = item.key in vm.favorites
    Box(Modifier.fillMaxWidth()) {
        val back = d.backdrop.ifEmpty { (item as? Series)?.backdrop.orEmpty() }.ifEmpty { item.image }
        Picture(back, "", Modifier.fillMaxWidth().height(if (ui.wide) 340.dp else 420.dp))
        Box(
            Modifier.fillMaxWidth().height(if (ui.wide) 341.dp else 421.dp)
                .background(Brush.verticalGradient(listOf(c.bg.copy(alpha = 0.45f), c.bg.copy(alpha = 0.55f), c.bg))),
        )
        Column(
            Modifier.padding(horizontal = ui.edge).padding(top = if (ui.wide) 90.dp else 210.dp).widthIn(max = 760.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.Bottom) {
                Picture(item.image, item.name, Modifier.size(if (ui.wide) 130.dp else 104.dp, if (ui.wide) 195.dp else 156.dp).clip(ui.shape).background(c.raised))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Txt(item.name, Type.display, lines = 4)
                    val meta = listOf(
                        d.year.ifEmpty { (item as? Series)?.year.orEmpty() }, d.duration,
                        d.rating.ifEmpty { (item as? Series)?.rating ?: (item as? Movie)?.rating.orEmpty() }.let { if (it.isEmpty()) "" else "★ $it" },
                    ).filter { it.isNotBlank() }
                    if (meta.isNotEmpty()) Txt(meta.joinToString("   "), Type.item, c.dim)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                buttons()
                IconBtn(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (fav) "Aus Favoriten entfernen" else "Zu Favoriten") { vm.toggleFavorite(item.key) }
            }
            val genre = d.genre.ifEmpty { (item as? Series)?.genre.orEmpty() }
            if (genre.isNotEmpty()) Txt(genre, Type.small, c.dim)
            val plot = d.plot.ifEmpty { (item as? Series)?.plot.orEmpty() }
            if (plot.isNotEmpty()) Txt(plot)
            if (d.director.isNotEmpty()) Txt("Regie: ${d.director}", Type.small, c.dim)
            if (d.cast.isNotEmpty()) Txt("Mit ${d.cast}", Type.small, c.dim, lines = 3)
        }
        IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück", Modifier.statusBarsPadding().padding(10.dp)) { vm.back() }
    }
}

fun duration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun MovieScreen(vm: AppViewModel, key: String) {
    val m = vm.library.movieByKey[key]
    if (m == null) { LaunchedEffect(Unit) { vm.back() }; return }
    val state by rememberDetails(vm, m)
    val h = vm.historyOf(m.key)?.takeIf { !it.finished && vm.prefs.resume }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 60.dp)) {
        item {
            Hero(vm, m, state?.getOrNull() ?: Details()) {
                Btn(if (h != null) "Weiter ab ${duration(h.position)}" else "Abspielen", Modifier.focusFirst(), Icons.Rounded.PlayArrow, true) { vm.playMovie(m) }
                if (h != null) IconBtn(Icons.Rounded.Replay, "Von vorn") { vm.playMovie(m, true) }
            }
        }
    }
}

@Composable
fun SeriesScreen(vm: AppViewModel, key: String) {
    val ui = LocalUi.current
    val c = ui.colors
    val s = vm.library.seriesByKey[key]
    if (s == null) { LaunchedEffect(Unit) { vm.back() }; return }
    val state by rememberDetails(vm, s)
    val d = state?.getOrNull()
    val eps = d?.episodes.orEmpty()
    val seasons = remember(eps) { eps.map { it.season }.distinct() }
    // Weiter bei der zuletzt gesehenen Folge, sonst bei der nächsten.
    val next = remember(eps, vm.history) {
        val last = vm.history.firstOrNull { it.seriesKey == s.key }
        val i = eps.indexOfFirst { it.key == last?.key }
        when { i < 0 -> eps.firstOrNull(); last?.finished == true -> eps.getOrNull(i + 1) ?: eps[i]; else -> eps[i] }
    }
    var picked by rememberSaveable(key) { mutableIntStateOf(-1) }
    val season = if (picked in seasons) picked else next?.season ?: seasons.firstOrNull() ?: 1
    val shown = remember(eps, season) { eps.filter { it.season == season } }

    LazyColumn(Modifier.fillMaxSize(), if (eps.isEmpty()) androidx.compose.foundation.lazy.rememberLazyListState() else vm.listState("series:$key"), contentPadding = PaddingValues(bottom = 60.dp)) {
        item {
            Hero(vm, s, d ?: Details()) {
                if (next != null) Btn("S${next.season} F${next.number} ansehen", Modifier.focusFirst(vm.focusKey == s.key), Icons.Rounded.PlayArrow, true) {
                    vm.focusKey = s.key; vm.playEpisode(s, eps, next)
                }
            }
        }
        if (state == null) item { Spinner("Folgen laden", Modifier.fillMaxWidth().padding(40.dp)) }
        state?.exceptionOrNull()?.let { e -> item { Empty("Folgen konnten nicht geladen werden", e.message.orEmpty()) } }
        if (d != null && eps.isEmpty()) item { Empty("Keine Folgen", "Der Anbieter liefert zu dieser Serie keine Folgen.") }
        if (seasons.size > 1) item {
            LazyRow(contentPadding = PaddingValues(horizontal = ui.edge, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(seasons) { n -> Chip("Staffel $n", n == season) { picked = n } }
            }
        } else item { Spacer(Modifier.height(18.dp)) }
        items(shown, key = { it.key }) { e ->
            val h = vm.historyOf(e.key)
            Tap(
                { vm.focusKey = e.key; vm.playEpisode(s, eps, e) },
                Modifier.padding(horizontal = ui.edge - 8.dp).fillMaxWidth().focusReturn(vm, e.key),
                onLongClick = {
                    val w = h?.finished != true
                    vm.setWatched(vm.episodeItem(s, e), w)
                    vm.toast(if (w) "Als gesehen markiert" else "Als ungesehen markiert")
                },
            ) {
                Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(128.dp, 72.dp).clip(ui.small).background(c.raised)) {
                        Picture(e.image.ifEmpty { s.image }, "Folge ${e.number}", Modifier.fillMaxSize())
                        if (h != null) ProgressLine(h.progress, Modifier.align(Alignment.BottomCenter).padding(6.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Txt("${e.number}. ${e.title}", Type.item, if (h?.finished == true) c.dim else c.text, lines = 2)
                        if (e.duration.isNotEmpty()) Txt(e.duration, Type.small, c.dim)
                        if (e.plot.isNotEmpty()) Txt(e.plot, Type.small, c.dim, lines = 2)
                    }
                    if (h?.finished == true) Icon(Icons.Rounded.Check, "Gesehen", Modifier.size(18.dp), tint = c.accent)
                }
            }
        }
    }
}

@Composable
fun SearchScreen(vm: AppViewModel) {
    val ui = LocalUi.current
    val q = vm.searchText
    val found by produceState(vm.searchResult, q, vm.library) {
        delay(250)
        val lib = vm.library
        value = withContext(Dispatchers.Default) { vm.search(lib, q) }
        vm.searchResult = value
    }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Header("Suche", { vm.back() })
        Field(
            q, "Sender, Filme oder Serien", Modifier.padding(horizontal = ui.edge).focusFirst(q.isEmpty()), action = ImeAction.Search,
        ) { vm.searchText = it }
        val channels = found[Section.LIVE].orEmpty().filterIsInstance<Channel>()
        if (q.isNotBlank() && found.isNotEmpty() && found.values.all { it.isEmpty() }) Empty("Nichts gefunden", "Versuche es mit einem kürzeren Begriff.")
        LazyVerticalGrid(
            GridCells.Adaptive(vm.prefs.posterSize.dp.dp), Modifier.fillMaxSize(), vm.gridState("search:$q"),
            contentPadding = PaddingValues(start = ui.edge, end = ui.edge, top = 12.dp, bottom = 60.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (channels.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Txt("Live-TV", Type.title) }
                items(channels, key = { it.key }, span = { GridItemSpan(maxLineSpan) }) { ch ->
                    ChannelRow(vm, ch, true, Modifier.focusReturn(vm, ch.key), { vm.toggleFavorite(ch.key) }) { vm.focusKey = ch.key; vm.playChannel(ch, channels) }
                }
            }
            listOf(Section.MOVIES, Section.SERIES).forEach { s ->
                val l = found[s].orEmpty()
                if (l.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { Txt(s.label, Type.title, modifier = Modifier.padding(top = 10.dp)) }
                    items(l, key = { it.key }) { MediaPoster(vm, it, null) }
                }
            }
        }
    }
}
