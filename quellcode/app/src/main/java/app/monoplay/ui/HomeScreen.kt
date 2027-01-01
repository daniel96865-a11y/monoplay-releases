package app.monoplay.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import app.monoplay.*
import app.monoplay.data.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun Section.icon(): ImageVector = when (this) {
    Section.LIVE -> Icons.Rounded.LiveTv
    Section.MOVIES -> Icons.Rounded.Movie
    Section.SERIES -> Icons.Rounded.VideoLibrary
}

fun Section.tint(): Tint = when (this) {
    Section.LIVE -> Tint.RED
    Section.MOVIES -> Tint.VIOLET
    Section.SERIES -> Tint.TEAL
}

private val timeFormat = SimpleDateFormat("HH:mm", Locale.GERMANY)
private val dayFormat = SimpleDateFormat("EE, d. MMM", Locale.GERMANY)
fun clock(t: Long): String = timeFormat.format(Date(t))
fun day(t: Long): String = dayFormat.format(Date(t))

@Composable
fun HomeScreen(vm: AppViewModel) {
    val ui = LocalUi.current
    if (ui.wide) {
        Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            SideFold(!ui.tv || vm.menuOpen) { Rail(vm) }
            SectionPage(vm, Modifier.weight(1f))
        }
    } else {
        Box(Modifier.fillMaxSize()) {
            SectionPage(vm, Modifier.fillMaxSize().statusBarsPadding())
            BottomBar(vm, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** Klappt seitlich ein und aus. */
@Composable
private fun SideFold(open: Boolean, content: @Composable () -> Unit) {
    val anim = LocalUi.current.animations
    AnimatedVisibility(
        open,
        enter = expandHorizontally(if (anim) tween(180) else snap(), Alignment.End), exit = shrinkHorizontally(if (anim) tween(180) else snap(), Alignment.End),
    ) { content() }
}

@Composable
private fun BottomBar(vm: AppViewModel, modifier: Modifier) {
    val ui = LocalUi.current
    val c = ui.colors
    Box(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, c.bg.copy(alpha = 0.92f), c.bg)))
            .navigationBarsPadding().padding(start = 18.dp, end = 18.dp, top = 26.dp, bottom = 12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().clip(ui.pill).background(c.surface).border(1.dp, c.line, ui.pill).padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Section.entries.forEach { s ->
                val on = vm.section == s
                val fg = if (on && vm.prefs.colorIcons) c.text else if (on) c.onAccent else c.dim
                Tap({ vm.section = s }, Modifier.weight(1f), ui.pill, if (on && vm.prefs.colorIcons) c.raised else if (on) c.accent else Color.Transparent, align = Alignment.Center) {
                    Column(
                        Modifier.padding(vertical = if (vm.prefs.navLabels) 7.dp else 13.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (vm.prefs.colorIcons) ColorIcon(s.icon(), s.tint(), 30.dp, s.label) else Icon(s.icon(), s.label, Modifier.size(23.dp), tint = fg)
                        if (vm.prefs.navLabels) Txt(s.label, Type.small, fg, lines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun Rail(vm: AppViewModel) {
    val ui = LocalUi.current
    val c = ui.colors
    val width = if (vm.prefs.navLabels) 92.dp else 72.dp

    @Composable
    fun entry(icon: ImageVector, tone: Tint, label: String, on: Boolean, first: Boolean = false, onClick: () -> Unit) {
        val colored = vm.prefs.colorIcons
        val fg = if (on && colored) c.text else if (on) c.onAccent else c.dim
        Tap(onClick, Modifier.fillMaxWidth().focusFirst(first), ui.shape, if (on && colored) c.raised else if (on) c.accent else Color.Transparent, align = Alignment.Center) { focused ->
            Column(Modifier.padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val tint = if (focused && !on) c.text else fg
                if (colored) ColorIcon(icon, tone, 32.dp, label) else Icon(icon, label, Modifier.size(23.dp), tint = tint)
                if (vm.prefs.navLabels) Txt(label, Type.small, tint, lines = 1)
            }
        }
    }
    Column(
        Modifier.fillMaxHeight().width(width).background(c.surface).verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = if (ui.tv) 24.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // Nur beim allerersten Mal, sonst holt sich das Menü beim Aufklappen den Fokus.
        val start = remember { if (vm.focusKey.isEmpty() && !vm.startFocused) vm.section.also { vm.startFocused = true } else null }
        Section.entries.forEach { s -> entry(s.icon(), s.tint(), s.label, vm.section == s, s == start) { vm.section = s } }
        if (vm.prefs.epgEnabled) entry(Icons.Rounded.DateRange, Tint.AMBER, "Programm", false) { vm.go(Screen.Guide) }
        entry(Icons.Rounded.Search, Tint.BLUE, "Suche", false) { vm.go(Screen.Search) }
        entry(Icons.Rounded.Settings, Tint.SLATE, "Optionen", false) { vm.go(Screen.Settings()) }
    }
}

@Composable
private fun SectionPage(vm: AppViewModel, modifier: Modifier) {
    val ui = LocalUi.current
    val c = ui.colors
    val s = vm.section
    val lib = vm.library
    val cats = remember(lib, s, vm.hidden, vm.prefs.hideAdult) { vm.categories(s) }
    val selected = vm.category[s]?.takeIf { id -> id.startsWith("*") || cats.any { it.id == id } } ?: ALL
    var sorter by remember { mutableStateOf(false) }

    val folded = ui.tv && !vm.menuOpen
    val focus = LocalFocusManager.current
    val menu = remember { FocusRequester() }
    var unfold by remember { mutableIntStateOf(0) }
    fun openMenu() { vm.menuOpen = true; unfold++ }
    LaunchedEffect(unfold) {
        if (unfold == 0) return@LaunchedEffect
        // Die Kategorie muss im Bild sein, sonst kann sie den Fokus nicht bekommen.
        val i = listOf(ALL, FAV, RECENT, EVERY).indexOf(selected).let { if (it >= 0) it else if (selected == NEW) 4 else cats.indexOfFirst { c -> c.id == selected } + (if (vm.newCount(s) > 0) 6 else 5) }
        val state = vm.listState("h:column:$s")
        if (state.layoutInfo.visibleItemsInfo.none { it.index == i }) state.scrollToItem((i - 3).coerceAtLeast(0))
        for (n in 1..10) { delay(40); if (runCatching { menu.requestFocus() }.isSuccess) break }
    }
    // In der Übersicht bleibt das Menü stehen, dort würden sonst die Kacheln springen.
    LaunchedEffect(selected) { if (selected == ALL) vm.menuOpen = true }

    BackHandler(selected != ALL) {
        // Die Übersicht öffnet sich bei der Kachel, aus der man kommt.
        val i = cats.indexOfFirst { it.id == selected }
        if (i >= 0) {
            vm.focusKey = "c:$selected"
            val grid = vm.gridState("h:$s:tiles")
            if (ui.tv && grid.layoutInfo.visibleItemsInfo.none { it.key == vm.focusKey }) grid.requestScrollToItem((i - 2).coerceAtLeast(0))
        }
        vm.category[s] = ALL
    }
    BackHandler(folded) { openMenu() }

    Column(modifier.onKeyEvent { e ->
        if (!folded || e.key != Key.DirectionLeft || e.type != KeyEventType.KeyDown) false
        else { if (!focus.moveFocus(FocusDirection.Left)) openMenu(); true }
    }) {
        Row(
            Modifier.fillMaxWidth().padding(start = ui.edge, end = ui.edge - 8.dp, top = if (ui.tv) 20.dp else 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (vm.prefs.colorIcons) ColorIcon(s.icon(), s.tint(), 36.dp, modifier = Modifier.padding(end = 11.dp))
            // Eingeklappt steht oben, in welcher Kategorie man gerade ist.
            val title = if (!folded) s.label else when (selected) {
                FAV -> "Favoriten"; RECENT -> "Zuletzt gesehen"; EVERY -> everyLabel(s); NEW -> "Neu"
                else -> cats.firstOrNull { it.id == selected }?.name ?: s.label
            }
            Txt(title, Type.display, modifier = Modifier.weight(1f), lines = 1)
            if (ui.tv && s == Section.LIVE && vm.epgBusy && vm.guide.isEmpty) Txt("Programm: ${vm.epgStatus}", Type.small, c.dim, Modifier.padding(end = 16.dp), lines = 1)
            if (vm.prefs.showClock && ui.wide) Txt(clock(vm.now), Type.title, c.dim, Modifier.padding(end = 10.dp))
            IconBtn(Icons.Rounded.Tune, "Ansicht und Sortierung") { sorter = true }
            if (!ui.wide) {
                if (s == Section.LIVE && vm.prefs.epgEnabled) IconBtn(Icons.Rounded.DateRange, "Programmführer") { vm.go(Screen.Guide) }
                IconBtn(Icons.Rounded.Search, "Suche") { vm.go(Screen.Search) }
                IconBtn(Icons.Rounded.Settings, "Einstellungen") { vm.go(Screen.Settings()) }
            }
        }
        if (!ui.wide) CategorySelect(vm, s, cats, selected, "Kategorien", overview = true)

        val loading = vm.loading
        val error = vm.error
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                lib.isEmpty && error != null -> Empty("Playlist lässt sich nicht öffnen", error) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Btn("Erneut versuchen", Modifier.focusFirst(), Icons.Rounded.Refresh, true) { vm.refresh(true) }
                        Btn("Bearbeiten") { vm.go(Screen.EditPlaylist(vm.current?.id.orEmpty())) }
                    }
                }
                lib.isEmpty && loading != null -> vm.playlistWork?.let { BigProgress(it, Modifier.align(Alignment.Center)) }
                    ?: Spinner(loading, Modifier.align(Alignment.Center))
                ui.wide -> Row(Modifier.fillMaxSize()) {
                    SideFold(!folded) { CategoryColumn(vm, s, cats, selected, menu) }
                    Box(
                        Modifier.weight(1f).fillMaxHeight()
                            .onFocusChanged { if (it.hasFocus && ui.tv && selected != ALL) vm.menuOpen = false },
                    ) { key(s, selected) { SectionContent(vm, s, cats, selected) } }
                }
                else -> key(s, selected) { SectionContent(vm, s, cats, selected) }
            }
        }
    }

    if (sorter) ViewPanel(vm, s) { sorter = false }
}

private fun everyLabel(s: Section) = when (s) {
    Section.LIVE -> "Alle Sender"
    Section.MOVIES -> "Alle Filme"
    Section.SERIES -> "Alle Serien"
}

private fun tint(i: Int) = Tint.entries[i % (Tint.entries.size - 1)]

/** Feste Auswahl ohne seitliches Blättern: ein Knopf für die Kategorie, daneben Favoriten und Verlauf. */
@Composable
fun CategorySelect(vm: AppViewModel, s: Section, cats: List<Category>, selected: String, allLabel: String, overview: Boolean) {
    val ui = LocalUi.current
    val c = ui.colors
    var open by remember { mutableStateOf(false) }
    val cat = cats.firstOrNull { it.id == selected }
    val name = when (selected) { ALL -> allLabel; EVERY -> everyLabel(s); FAV -> "Favoriten"; RECENT -> "Zuletzt gesehen"; NEW -> "Neu hinzugefügt"; else -> cat?.name.orEmpty() }
    val count = if (cat != null) vm.library.inCategory(s, cat.id).size else if (selected == ALL && overview) cats.size else -1
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ui.edge, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Tap({ open = true }, Modifier.weight(1f).height(50.dp), ui.pill, c.surface, align = Alignment.CenterStart) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.GridView, null, Modifier.size(19.dp), tint = c.text)
                Txt(name, Type.item, modifier = Modifier.weight(1f), lines = 1)
                if (count >= 0 && vm.prefs.showCounts) Txt(count.toString(), Type.small, c.dim)
                Icon(Icons.Rounded.KeyboardArrowDown, "Kategorie wählen", Modifier.size(22.dp), tint = c.dim)
            }
        }
        listOf(Triple(FAV, Icons.Rounded.Favorite, "Favoriten"), Triple(RECENT, Icons.Rounded.History, "Zuletzt gesehen")).forEach { (id, icon, label) ->
            val on = selected == id
            Tap({ vm.category[s] = if (on) ALL else id }, Modifier.size(50.dp), ui.pill, if (on) c.accent else c.surface, 1.05f, align = Alignment.Center) {
                Icon(icon, label, Modifier.size(21.dp), tint = if (on) c.onAccent else c.text)
            }
        }
    }
    if (open) CategoryPicker(vm, s, cats, selected, allLabel, overview) { open = false }
}

@Composable
private fun CategoryPicker(
    vm: AppViewModel, s: Section, cats: List<Category>, selected: String, allLabel: String, overview: Boolean, onClose: () -> Unit,
) {
    var q by remember { mutableStateOf("") }
    val list = remember(q, cats) { cats.filter { it.name.contains(q.trim(), true) } }
    val at = cats.indexOfFirst { it.id == selected }
    // Öffnet gleich bei der gewählten Kategorie.
    val state = rememberLazyListState(if (at >= 0) at + (if (overview) 1 else 0) else 0)
    fun pick(id: String) { vm.category[s] = id; onClose() }
    Panel(s.label, onClose, scroll = false) {
        if (cats.size > 12) Field(q, "Kategorie suchen", Modifier.padding(bottom = 10.dp)) { q = it }
        LazyColumn(Modifier.fillMaxWidth(), state) {
            if (q.isBlank()) {
                item { PanelRow(allLabel, selected = selected == ALL, modifier = Modifier.focusFirst(at < 0)) { pick(ALL) } }
                if (overview) item { PanelRow(everyLabel(s), selected = selected == EVERY) { pick(EVERY) } }
            }
            items(list, key = { it.id }) { c ->
                PanelRow(
                    c.name, "${vm.library.inCategory(s, c.id).size} Einträge", selected = c.id == selected,
                    modifier = Modifier.focusFirst(c.id == selected),
                ) { pick(c.id) }
            }
        }
    }
}

/** Fernseher und Tablet: alle Kategorien untereinander, links neben dem Inhalt. */
@Composable
private fun CategoryColumn(vm: AppViewModel, s: Section, cats: List<Category>, selected: String, menu: FocusRequester) {
    val ui = LocalUi.current
    val c = ui.colors

    @Composable
    fun entry(id: String, name: String, icon: ImageVector?, count: Int) {
        val on = selected == id
        Tap({ vm.category[s] = id }, Modifier.fillMaxWidth().then(if (on) Modifier.focusRequester(menu) else Modifier), ui.small, if (on) c.accent else Color.Transparent) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val fg = if (on) c.onAccent else c.text
                if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = fg)
                Txt(name, if (on) Type.item else Type.body, fg, Modifier.weight(1f), lines = 1)
                if (count >= 0 && vm.prefs.showCounts) Txt(count.toString(), Type.small, if (on) c.onAccent.copy(alpha = 0.75f) else c.dim)
            }
        }
    }
    val news = remember(vm.newKeys, vm.library, s) { vm.newCount(s) }
    LazyColumn(
        Modifier.width(if (ui.tv) 250.dp else 220.dp).fillMaxHeight(), vm.listState("h:column:$s"),
        contentPadding = PaddingValues(start = ui.edge - 12.dp, top = 6.dp, bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item { entry(ALL, "Übersicht", Icons.Rounded.GridView, -1) }
        item { entry(FAV, "Favoriten", Icons.Rounded.Favorite, -1) }
        item { entry(RECENT, "Zuletzt gesehen", Icons.Rounded.History, -1) }
        item { entry(EVERY, everyLabel(s), s.icon(), vm.library.all(s).size) }
        if (news > 0) item { entry(NEW, "Neu", Icons.Rounded.FiberNew, news) }
        item { Box(Modifier.padding(vertical = 8.dp, horizontal = 12.dp).fillMaxWidth().height(1.dp).background(c.line)) }
        items(cats, key = { it.id }) { entry(it.id, it.name, null, vm.library.inCategory(s, it.id).size) }
    }
}

/** Übersicht: jede Kategorie eine Kachel, in der Reihenfolge der Playlist. */
@Composable
private fun CategoryTiles(vm: AppViewModel, s: Section, cats: List<Category>) {
    val ui = LocalUi.current
    val c = ui.colors
    val lib = vm.library
    val resume = remember(vm.history, s) { vm.continueWatching(s).take(20) }
    val news = remember(vm.newKeys, vm.library, s) { vm.newCount(s) }
    if (cats.isEmpty()) { Empty("Hier ist nichts", "Diese Playlist enthält keine Einträge für ${s.label}."); return }
    LazyVerticalGrid(
        GridCells.Adaptive(if (ui.wide) 200.dp else 150.dp), Modifier.fillMaxSize(), vm.gridState("h:$s:tiles"),
        contentPadding = PaddingValues(start = ui.edge, end = ui.edge, top = 6.dp, bottom = bottomSpace),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (resume.isNotEmpty()) item(key = "resume", span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Txt("Weiterschauen", Type.title, lines = 1)
                LazyRow(
                    state = vm.listState("h:$s:resume"), contentPadding = PaddingValues(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(resume, key = { it.key }) { h ->
                        Poster(
                            h.title, h.image, "", vm.prefs.posterSize.dp.dp, Modifier.focusReturn(vm, h.key), progress = h.progress, sub = h.subtitle,
                            onLongClick = { vm.removeHistory(h.key) },
                        ) { vm.focusKey = h.key; vm.playHistory(h) }
                    }
                }
            }
        }
        // Auf dem Fernseher steht dieser Eintrag schon in der linken Spalte.
        if (!ui.wide) item(key = "every", span = { GridItemSpan(maxLineSpan) }) {
            Tap({ vm.category[s] = EVERY }, Modifier.fillMaxWidth(), ui.shape, c.surface) {
                Row(
                    Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (vm.prefs.colorIcons) ColorIcon(s.icon(), s.tint(), 34.dp) else Icon(s.icon(), null, Modifier.size(26.dp), tint = c.text)
                    Txt(everyLabel(s), Type.item, modifier = Modifier.weight(1f), lines = 1)
                    Txt(lib.all(s).size.toString(), Type.small, c.dim)
                    Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = c.dim)
                }
            }
        }
        if (news > 0) item(key = "new", span = { GridItemSpan(maxLineSpan) }) {
            Tap({ vm.focusContent = ui.tv; vm.category[s] = NEW }, Modifier.fillMaxWidth(), ui.shape, c.surface) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (vm.prefs.colorIcons) ColorIcon(Icons.Rounded.FiberNew, Tint.GREEN, 34.dp) else Icon(Icons.Rounded.FiberNew, null, Modifier.size(26.dp), tint = c.text)
                    Column(Modifier.weight(1f)) {
                        Txt("Neu hinzugefügt", Type.item, lines = 1)
                        Txt("Seit der letzten Aktualisierung", Type.small, c.dim, lines = 1)
                    }
                    Txt(news.toString(), Type.small, c.dim)
                    Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = c.dim)
                }
            }
        }
        itemsIndexed(cats, key = { _, k -> "c:" + k.id }, contentType = { _, _ -> 1 }) { i, k ->
            val content = lib.inCategory(s, k.id)
            val pictures = remember(content) { content.asSequence().filter { it.image.isNotBlank() && (it as? Channel)?.isDivider != true }.take(3).toList() }
            Tap({ vm.focusKey = "c:" + k.id; vm.focusContent = ui.tv; vm.category[s] = k.id }, Modifier.fillMaxWidth().height(118.dp).focusReturn(vm, "c:" + k.id), ui.shape, c.surface, 1.04f) {
                if (vm.prefs.colorIcons) Box(
                    Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(tint(i).from).copy(alpha = 0.20f), Color(tint(i).to).copy(alpha = 0.04f)))),
                )
                Column(Modifier.fillMaxSize().padding(13.dp)) {
                    Row(Modifier.height(34.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pictures.forEach { p ->
                            Box(Modifier.size(if (s == Section.LIVE) 38.dp else 25.dp, 34.dp).clip(ui.small).background(c.raised)) {
                                Picture(
                                    p.image, "", Modifier.fillMaxSize().padding(if (s == Section.LIVE) 4.dp else 0.dp),
                                    if (s == Section.LIVE) androidx.compose.ui.layout.ContentScale.Fit else androidx.compose.ui.layout.ContentScale.Crop,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Txt(k.name, Type.item, lines = 2)
                    if (vm.prefs.showCounts) Txt(content.size.toString(), Type.small, c.dim)
                }
            }
        }
    }
}

@Composable
private fun ViewPanel(vm: AppViewModel, s: Section, onClose: () -> Unit) {
    val p = vm.prefs
    Panel("Ansicht und Sortierung", onClose) {
        val sorts = if (s == Section.LIVE) listOf(SortBy.PLAYLIST, SortBy.NAME) else SortBy.entries
        sorts.forEachIndexed { i, x ->
            PanelRow(x.label, selected = x == if (s == Section.LIVE) p.sortLive else p.sortVod, modifier = Modifier.focusFirst(i == 0)) {
                if (s == Section.LIVE) p.sortLive = x else p.sortVod = x
            }
        }
        Txt("Ansicht", Type.small, LocalUi.current.colors.dim, Modifier.padding(start = 12.dp, top = 16.dp, bottom = 6.dp))
        if (s == Section.LIVE) LiveLayout.entries.forEach { x -> PanelRow(x.label, selected = x == p.liveLayout) { p.liveLayout = x } }
        else VodLayout.entries.forEach { x -> PanelRow(x.label, selected = x == p.vodLayout) { p.vodLayout = x } }
    }
}

@Composable
private fun SectionContent(vm: AppViewModel, s: Section, cats: List<Category>, selected: String) {
    val lib = vm.library
    val sort = if (s == Section.LIVE) vm.prefs.sortLive else vm.prefs.sortVod
    if (selected == ALL) {
        if (s == Section.LIVE || vm.prefs.vodLayout == VodLayout.TILES) { CategoryTiles(vm, s, cats); return }
        if (vm.prefs.vodLayout == VodLayout.SHELVES) { Shelves(vm, s, cats, sort); return }
    }

    // Große Listen werden abseits der Oberfläche sortiert, damit nichts ruckelt.
    val place = "h:$s:$selected:$sort"
    val list = if (selected == FAV || selected == RECENT || selected == NEW) {
        remember(lib, selected, cats, vm.favorites, vm.recentChannels, vm.history, vm.newKeys) { vm.items(lib, s, selected, cats, sort) }
    } else {
        val items by produceState(vm.cachedItems(s, selected, cats, sort), lib, selected, cats, sort) {
            value = vm.loadItems(s, selected, cats, sort)
        }
        items ?: return
    }
    if (list.isEmpty()) {
        when (selected) {
            FAV -> Empty("Noch keine Favoriten", "Halte einen Sender oder Titel gedrückt, um ihn hier abzulegen.")
            RECENT -> Empty("Noch nichts gesehen", "Was du zuletzt geschaut hast, erscheint hier.")
            else -> Empty("Hier ist nichts", "Diese Playlist enthält keine Einträge für ${s.label}.")
        }
        return
    }
    if (s == Section.LIVE) ChannelList(vm, list.filterIsInstance<Channel>(), cats, selected == EVERY && sort == SortBy.PLAYLIST, place)
    else PosterGrid(vm, list, place)
}

/** Setzt nach dem Öffnen einer Kachel den Fokus auf den ersten passenden Eintrag, genau einmal. */
@Composable
private fun Modifier.focusEnter(vm: AppViewModel, match: () -> Boolean): Modifier =
    focusFirst(remember { (vm.focusContent && match()).also { if (it) vm.focusContent = false } })

private val bottomSpace = 120.dp

@Composable
private fun PosterGrid(vm: AppViewModel, list: List<MediaItemInfo>, place: String) {
    val ui = LocalUi.current
    LazyVerticalGrid(
        GridCells.Adaptive(vm.prefs.posterSize.dp.dp), Modifier.fillMaxSize(), vm.gridState(place),
        contentPadding = PaddingValues(start = ui.edge, end = ui.edge, top = 8.dp, bottom = bottomSpace),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        itemsIndexed(list, key = { _, x -> x.key }, contentType = { _, _ -> 0 }) { i, x -> MediaPoster(vm, x, null, Modifier.focusEnter(vm) { i == vm.gridState(place).firstVisibleItemIndex }) }
    }
}

@Composable
fun MediaPoster(vm: AppViewModel, item: MediaItemInfo, width: Int?, modifier: Modifier = Modifier) {
    val rating = when (item) { is Movie -> item.rating; is Series -> item.rating; is Channel -> "" }
    val h = if (item is Movie) vm.historyOf(item.key) else null
    Poster(
        item.name, item.image, rating, width?.dp, modifier.focusReturn(vm, item.key),
        favorite = item.key in vm.favorites, progress = h?.progress ?: 0f, showTitle = vm.prefs.showTitles, isNew = item.key in vm.newKeys,
        onLongClick = {
            vm.toggleFavorite(item.key)
            vm.toast(if (item.key in vm.favorites) "Zu Favoriten hinzugefügt" else "Aus Favoriten entfernt")
        },
    ) {
        vm.focusKey = item.key
        if (item is Movie) vm.go(Screen.MovieDetail(item.key)) else vm.go(Screen.SeriesDetail(item.key))
    }
}

/** Startansicht für Filme und Serien: je Kategorie eine Reihe, in der Reihenfolge der Playlist. */
@Composable
private fun Shelves(vm: AppViewModel, s: Section, cats: List<Category>, sort: SortBy) {
    val ui = LocalUi.current
    val lib = vm.library
    val resume = remember(vm.history, s) { vm.continueWatching(s).take(20) }
    val w = vm.prefs.posterSize.dp
    if (cats.isEmpty()) { Empty("Hier ist nichts", "Diese Playlist enthält keine Einträge für ${s.label}."); return }
    LazyColumn(Modifier.fillMaxSize(), vm.listState("h:$s:shelves"), contentPadding = PaddingValues(top = 6.dp, bottom = bottomSpace), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        if (resume.isNotEmpty()) item(key = "resume") {
            Shelf("Weiterschauen", null, vm.listState("h:$s:resume")) {
                items(resume, key = { it.key }) { h ->
                    Poster(
                        h.title, h.image, "", w.dp, Modifier.focusReturn(vm, h.key), progress = h.progress, sub = h.subtitle,
                        onLongClick = { vm.removeHistory(h.key) },
                    ) { vm.focusKey = h.key; vm.playHistory(h) }
                }
            }
        }
        items(cats, key = { it.id }) { c ->
            val items by produceState(vm.cachedItems(s, c.id, cats, sort).orEmpty().take(25), lib, c.id, sort) {
                value = vm.loadItems(s, c.id, cats, sort).take(25)
            }
            Shelf(c.name, { vm.category[s] = c.id }, if (items.isEmpty()) null else vm.listState("h:$s:shelf:${c.id}:$sort")) {
                items(items, key = { it.key }) { MediaPoster(vm, it, w) }
                // Platzhalter hält die Höhe, bis die Einträge da sind.
                if (items.isEmpty()) item { Box(Modifier.size(w.dp, (w * 3 / 2 + 40).dp)) }
            }
        }
    }
}

@Composable
private fun Shelf(title: String, onAll: (() -> Unit)?, state: LazyListState?, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val ui = LocalUi.current
    Column {
        Row(Modifier.fillMaxWidth().padding(start = ui.edge, end = ui.edge - 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(title, Type.title, modifier = Modifier.weight(1f), lines = 1)
            if (onAll != null) Tap(onAll, shape = ui.pill) { Txt("Alle zeigen", Type.small, ui.colors.dim, Modifier.padding(10.dp)) }
        }
        LazyRow(
            state = state ?: rememberLazyListState(), contentPadding = PaddingValues(horizontal = ui.edge, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), content = content,
        )
    }
}

// ---------- Live-TV ----------

@Composable
private fun ChannelList(vm: AppViewModel, list: List<Channel>, cats: List<Category>, grouped: Boolean, place: String) {
    val ui = LocalUi.current
    var menuKey by rememberSaveable { mutableStateOf("") }
    val open: (Channel) -> Unit = { vm.focusKey = it.key; vm.playChannel(it, list) }

    if (vm.prefs.liveLayout == LiveLayout.GRID) {
        LazyVerticalGrid(
            GridCells.Adaptive((vm.prefs.posterSize.dp * 1.25f).dp), Modifier.fillMaxSize(), vm.gridState(place),
            contentPadding = PaddingValues(start = ui.edge, end = ui.edge, top = 8.dp, bottom = bottomSpace),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(list.filter { !it.isDivider }, key = { _, x -> x.key }) { i, c ->
                ChannelTile(vm, c, Modifier.focusEnter(vm) { i == vm.gridState(place).firstVisibleItemIndex }, { menuKey = c.key }) { open(c) }
            }
        }
    } else {
        // Überschriften je Gruppe, so wie die Playlist aufgeteilt ist.
        val rows = remember(list, cats, grouped) {
            if (!grouped) list else {
                val by = list.groupBy { it.categoryId }
                cats.flatMap { c -> by[c.id]?.let { listOf<Any>(c) + it }.orEmpty() }
            }
        }
        LazyColumn(
            Modifier.fillMaxSize(), vm.listState(place),
            contentPadding = PaddingValues(start = ui.edge - 8.dp, end = ui.edge - 8.dp, top = 4.dp, bottom = bottomSpace),
        ) {
            itemsIndexed(rows, key = { _, x -> if (x is Channel) x.key else "c:" + (x as Category).id }, contentType = { _, x -> x is Channel && !x.isDivider }) { i, r ->
                if (r is Channel && r.isDivider) Txt(r.dividerTitle, Type.title, modifier = Modifier.padding(start = 8.dp, top = 18.dp, bottom = 6.dp), lines = 1)
                else if (r is Channel) ChannelRow(vm, r, vm.prefs.liveLayout == LiveLayout.COMPACT, Modifier.focusEnter(vm) { i >= vm.listState(place).firstVisibleItemIndex }.focusReturn(vm, r.key), { menuKey = r.key }) { open(r) }
                else if (r is Category) Txt(r.name, Type.title, modifier = Modifier.padding(start = 8.dp, top = 18.dp, bottom = 6.dp), lines = 1)
            }
        }
    }
    vm.library.channelByKey[menuKey]?.let { c -> ChannelPanel(vm, c, { menuKey = "" }) { menuKey = ""; open(c) } }
}

@Composable
fun ChannelRow(
    vm: AppViewModel, ch: Channel, compact: Boolean, modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null, active: Boolean = false, onClick: () -> Unit,
) {
    val ui = LocalUi.current
    val c = ui.colors
    val now = vm.now
    val guide = vm.guide
    val programs = remember(ch.key, guide) { guide.programs(ch) }
    val idx = remember(programs, now) { guide.nowIndex(programs, now) }
    val p = programs.getOrNull(idx)
    Tap(onClick, modifier.fillMaxWidth(), ui.shape, if (active) c.raised else Color.Transparent, onLongClick = onLongClick) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = if (compact) 5.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            if (compact) Logo(ch.image, ch.name, 46.dp, 32.dp) else Logo(ch.image, ch.name, 74.dp, 52.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (vm.prefs.showNumbers) Txt(ch.number.toString(), Type.small, c.dim)
                    Txt(ch.name, Type.item, modifier = Modifier.weight(1f, fill = false), lines = 1)
                    if (ch.key in vm.newKeys) NewBadge()
                    if (ch.key in vm.favorites) Icon(Icons.Rounded.Favorite, "Favorit", Modifier.size(13.dp), tint = c.accent)
                    if (ch.archiveDays > 0) Icon(Icons.Rounded.Replay, "Rückblick möglich", Modifier.size(13.dp), tint = c.dim)
                }
                if (p != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Txt(p.title, Type.small, c.dim, Modifier.weight(1f), lines = 1)
                        Txt("bis ${clock(p.end)}", Type.small, c.dim)
                    }
                    if (!compact) ProgressLine((now - p.start).toFloat() / (p.end - p.start), Modifier.padding(top = 3.dp))
                }
            }
        }
    }
}

@Composable
private fun ChannelTile(vm: AppViewModel, ch: Channel, modifier: Modifier, onLongClick: () -> Unit, onClick: () -> Unit) {
    val ui = LocalUi.current
    val p = remember(ch.key, vm.guide, vm.now) { vm.guide.now(ch, vm.now) }
    Column {
        Tap(onClick, modifier.fillMaxWidth().aspectRatio(16f / 10f).focusReturn(vm, ch.key), ui.shape, ui.colors.raised, 1.05f, onLongClick) {
            Picture(ch.image, ch.name, Modifier.fillMaxSize().padding(16.dp), androidx.compose.ui.layout.ContentScale.Fit, Type.item)
            if (ch.key in vm.favorites) Icon(Icons.Rounded.Favorite, "Favorit", Modifier.padding(9.dp).size(14.dp), tint = ui.colors.accent)
            if (p != null) ProgressLine(
                (vm.now - p.start).toFloat() / (p.end - p.start), Modifier.align(Alignment.BottomCenter).padding(9.dp),
            )
        }
        Txt(ch.name, Type.small, modifier = Modifier.padding(top = 6.dp, start = 2.dp), lines = 1)
        if (p != null) Txt(p.title, Type.small, ui.colors.dim, Modifier.padding(start = 2.dp), lines = 1)
    }
}

/** Langer Druck auf einen Sender: Favorit, Programm und Rückblick. */
@Composable
fun ChannelPanel(vm: AppViewModel, ch: Channel, onClose: () -> Unit, onPlay: () -> Unit) {
    val programs = remember(ch.key, vm.guide) { vm.guide.programs(ch) }
    val now = vm.now
    val state = rememberLazyListState((vm.guide.nowIndex(programs, now)).coerceAtLeast(0))
    val fav = ch.key in vm.favorites
    var assign by remember { mutableStateOf(false) }
    if (assign) { EpgAssignPanel(vm, ch) { assign = false }; return }
    var replay by remember { mutableStateOf(false) }
    if (replay) { ReplayPanel(vm, ch, { replay = false }) { p, all -> onClose(); vm.playArchive(ch, p, all) }; return }
    Panel(ch.name, onClose, scroll = false) {
        PanelRow("Ansehen", icon = Icons.Rounded.PlayArrow, modifier = Modifier.focusFirst(), onClick = onPlay)
        PanelRow(if (fav) "Aus Favoriten entfernen" else "Zu Favoriten", icon = if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder) {
            vm.toggleFavorite(ch.key)
        }
        if (ch.archiveDays > 0 && vm.isXtream) {
            val running = programs.getOrNull(vm.guide.nowIndex(programs, now))
            if (running != null && vm.canReplay(ch, running)) PanelRow("Von Anfang an", running.title, Icons.Rounded.RestartAlt) { onClose(); vm.playArchive(ch, running) }
            PanelRow("Rückblick", if (ch.archiveDays == 1) "Die letzten 24 Stunden" else "Die letzten ${ch.archiveDays} Tage", Icons.Rounded.Replay) { replay = true }
        }
        if (vm.prefs.epgEnabled && vm.prefs.epgSource != EpgSource.PLAYLIST) {
            val info = vm.guide.info(ch)
            PanelRow("Programm zuordnen", listOfNotNull(info?.match?.title, info?.status?.label).joinToString(", "), Icons.Rounded.DateRange) { assign = true }
        }
        if (programs.isEmpty()) Txt("Für diesen Sender gibt es keine Programmdaten.", Type.small, LocalUi.current.colors.dim, Modifier.padding(12.dp))
        LazyColumn(Modifier.fillMaxWidth(), state) {
            items(programs) { p ->
                val running = now >= p.start && now < p.end
                val replay = vm.canReplay(ch, p)
                PanelRow(
                    "${clock(p.start)}  ${p.title}",
                    when {
                        running -> "Läuft gerade bis ${clock(p.end)}"
                        replay -> "${day(p.start)}, Rückblick verfügbar"
                        else -> day(p.start)
                    },
                    icon = if (replay && !running) Icons.Rounded.Replay else if (running) Icons.Rounded.PlayArrow else null,
                ) {
                    if (running) onPlay() else if (replay) { onClose(); vm.playArchive(ch, p, programs) }
                }
            }
        }
    }
}
