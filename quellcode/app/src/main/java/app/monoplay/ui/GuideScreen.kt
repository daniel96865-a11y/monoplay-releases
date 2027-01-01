package app.monoplay.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.monoplay.*
import app.monoplay.data.*
import kotlinx.coroutines.launch

private const val DP_PER_MIN = 4f

@Composable
fun GuideScreen(vm: AppViewModel) {
    val ui = LocalUi.current
    val c = ui.colors
    val lib = vm.library
    val guide = vm.guide
    val cats = remember(lib, vm.hidden, vm.prefs.hideAdult) { vm.categories(Section.LIVE) }
    val selected = vm.category[Section.LIVE]?.takeIf { id -> id.startsWith("*") || cats.any { it.id == id } } ?: ALL
    val channels = remember(lib, cats, selected, vm.favorites) {
        vm.items(lib, Section.LIVE, selected, cats, vm.prefs.sortLive).filterIsInstance<Channel>().filter { !it.isDivider }
    }

    val half = 30 * 60_000L
    val start = remember(guide) { (System.currentTimeMillis() - vm.prefs.epgPastHours * 3_600_000L) / half * half }
    val end = remember(start) { start + (vm.prefs.epgPastHours + vm.prefs.epgFutureHours) * 3_600_000L }
    val scroll = vm.scrollState("guide:$start")
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val logoWidth = if (ui.wide) 150.dp else 84.dp
    fun nowPx() = with(density) { ((System.currentTimeMillis() - start) / 60_000f * DP_PER_MIN - 40f).coerceAtLeast(0f).dp.roundToPx() }
    LaunchedEffect(start, scroll.maxValue > 0) { if (scroll.value == 0) scroll.scrollTo(nowPx()) }

    var info by remember { mutableStateOf<Pair<Channel, Program>?>(null) }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Header("Programm", { vm.back() }) {
            IconBtn(Icons.Rounded.Refresh, "Programm neu laden") { vm.loadEpg(true) }
            Btn("Jetzt", icon = Icons.Rounded.Schedule) { scope.launch { scroll.animateScrollTo(nowPx()) } }
        }
        CategorySelect(vm, Section.LIVE, cats, selected, "Alle Sender", overview = false)
        if (guide.isEmpty) {
            Empty("Noch kein Programm", vm.epgStatus.ifEmpty { "Die Playlist liefert keine Programmdaten." }) {
                Btn("Neu laden", Modifier.focusFirst(), Icons.Rounded.Refresh, true) { vm.loadEpg(true) }
            }
            return@Column
        }
        val total = ((end - start) / 60_000f * DP_PER_MIN).dp
        Row(Modifier.padding(start = ui.edge, top = 6.dp)) {
            DayLabel(start, scroll, Modifier.width(logoWidth))
            Row(Modifier.horizontalScroll(scroll, enabled = false).width(total)) {
                var t = start
                while (t < end) {
                    Txt(clock(t), Type.small, c.dim, Modifier.width((30 * DP_PER_MIN).dp))
                    t += half
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), vm.listState("h:guide:$selected"), contentPadding = PaddingValues(top = 6.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(channels, key = { _, x -> x.key }) { i, ch ->
                GuideRow(
                    vm, ch, start, end, scroll, logoWidth, i == 0,
                    onChannel = { vm.focusKey = ch.key; vm.playChannel(ch, channels) },
                    onProgram = { p ->
                        if (vm.now >= p.start && vm.now < p.end) { vm.focusKey = ch.key; vm.playChannel(ch, channels) } else info = ch to p
                    },
                    onInfo = { p -> info = ch to p },
                )
            }
        }
    }

    info?.let { (ch, p) ->
        Panel(p.title, { info = null }) {
            Txt("${ch.name}\n${day(p.start)}, ${clock(p.start)} bis ${clock(p.end)}", Type.small, c.dim, Modifier.padding(horizontal = 12.dp))
            Txt(p.desc.ifEmpty { "Keine Beschreibung vorhanden." }, modifier = Modifier.padding(12.dp))
            val running = vm.now >= p.start && vm.now < p.end
            if (running) Btn("Ansehen", Modifier.fillMaxWidth().focusFirst(), primary = true) { info = null; vm.playChannel(ch, channels) }
            else if (vm.canReplay(ch, p)) Btn("Rückblick ansehen", Modifier.fillMaxWidth().focusFirst(), Icons.Rounded.Replay, true) { info = null; vm.playArchive(ch, p) }
            else Btn("Schließen", Modifier.fillMaxWidth().focusFirst()) { info = null }
        }
    }
}

/** Eigene Funktion, damit beim Scrollen nur dieser Text neu gezeichnet wird und nicht die ganze Seite. */
@Composable
private fun DayLabel(start: Long, scroll: ScrollState, modifier: Modifier) {
    val px = LocalDensity.current.density
    val text by remember(start, px) { derivedStateOf { day(start + (scroll.value / px / DP_PER_MIN * 60_000).toLong()) } }
    Txt(text, Type.small, LocalUi.current.colors.dim, modifier, lines = 1)
}

@Composable
private fun GuideRow(
    vm: AppViewModel, ch: Channel, start: Long, end: Long, scroll: ScrollState, logoWidth: androidx.compose.ui.unit.Dp, first: Boolean,
    onChannel: () -> Unit, onProgram: (Program) -> Unit, onInfo: (Program) -> Unit,
) {
    val ui = LocalUi.current
    val c = ui.colors
    val guide = vm.guide
    val now = vm.now
    val density = LocalDensity.current
    val programs = remember(ch.key, guide) { guide.programs(ch).filter { it.end > start && it.start < end } }
    Row(Modifier.fillMaxWidth().height(62.dp).padding(start = ui.edge)) {
        Tap(onChannel, Modifier.width(logoWidth - 8.dp).fillMaxHeight().focusReturn(vm, ch.key).focusFirst(first && vm.focusKey.isEmpty()), ui.small, c.surface) {
            Picture(ch.image, ch.name, Modifier.fillMaxSize().padding(7.dp), androidx.compose.ui.layout.ContentScale.Fit)
        }
        Spacer(Modifier.width(8.dp))
        Row(Modifier.fillMaxHeight().horizontalScroll(scroll)) {
            var at = start
            if (programs.isEmpty()) {
                Tap(onChannel, Modifier.width(((end - start) / 60_000f * DP_PER_MIN).dp).fillMaxHeight().padding(end = 4.dp), ui.small, c.surface) {
                    // Text wandert mit, damit er immer im Bild steht.
                    Txt("Keine Programmdaten", Type.small, c.dim, Modifier.offset { androidx.compose.ui.unit.IntOffset(scroll.value, 0) }.padding(12.dp))
                }
                at = end
            }
            programs.forEach { p ->
                val from = maxOf(p.start, at)
                val to = minOf(p.end, end)
                if (to <= from) return@forEach
                if (from > at) Spacer(Modifier.width(((from - at) / 60_000f * DP_PER_MIN).dp))
                val running = now >= p.start && now < p.end
                Tap(
                    { onProgram(p) }, Modifier.width(((to - from) / 60_000f * DP_PER_MIN).dp).fillMaxHeight().padding(end = 4.dp),
                    ui.small, if (running) c.raised else c.surface, onLongClick = { onInfo(p) },
                ) {
                    if (running) Box(
                        Modifier.fillMaxHeight().fillMaxWidth(((now - p.start).toFloat() / (p.end - p.start)).coerceIn(0f, 1f))
                            .background(c.accent.copy(alpha = 0.16f)),
                    )
                    // Ist der Anfang schon aus dem Bild gescrollt, rückt der Titel mit, damit er lesbar bleibt.
                    val left = with(density) { ((from - start) / 60_000f * DP_PER_MIN).dp.toPx() }
                    val room = with(density) { ((to - from) / 60_000f * DP_PER_MIN - 90f).coerceAtLeast(0f).dp.toPx() }
                    Column(
                        Modifier.offset { androidx.compose.ui.unit.IntOffset((scroll.value - left).coerceIn(0f, room).toInt(), 0) }.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Txt(p.title, Type.item, if (p.end <= now) c.dim else c.text, lines = 1)
                        Txt(clock(p.start) + if (p.end <= now && vm.canReplay(ch, p)) "  ·  Rückblick" else "", Type.small, c.dim, lines = 1)
                    }
                }
                at = to
            }
            if (at < end) Spacer(Modifier.width(((end - at) / 60_000f * DP_PER_MIN).dp))
        }
    }
}
