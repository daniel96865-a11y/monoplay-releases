package app.monoplay.ui

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.monoplay.*
import app.monoplay.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Auf Fernseher und Tablet stehen die Seiten rechts neben dem Menü. */
private val LocalEmbedded = staticCompositionLocalOf { false }

@Composable
private fun Modifier.pageFocus(active: Boolean = true) = focusFirst(active && !LocalEmbedded.current)

@Composable
private fun Title(vm: AppViewModel, title: String) {
    if (LocalEmbedded.current) Txt(title, Type.display, modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 4.dp), lines = 1)
    else Header(title, { vm.back() })
}

@Composable
private fun Page(vm: AppViewModel, id: String, title: String, content: @Composable ColumnScope.() -> Unit) {
    val ui = LocalUi.current
    Column(Modifier.fillMaxSize()) {
        Title(vm, title)
        Column(
            Modifier.fillMaxWidth().verticalScroll(vm.scrollState("settings:$id")).padding(horizontal = ui.edge - 4.dp).widthIn(max = 720.dp).padding(bottom = 50.dp),
            content = content,
        )
    }
}

/** Zusammengehörige Einstellungen in einer Karte, mit feinen Trennlinien dazwischen. */
@Composable
private fun Card(title: String = "", note: String = "", content: @Composable ColumnScope.() -> Unit) {
    val ui = LocalUi.current
    val c = ui.colors
    Column(Modifier.padding(top = if (title.isEmpty()) 14.dp else 22.dp)) {
        if (title.isNotEmpty()) Txt(title, Type.item, c.dim, Modifier.padding(start = 16.dp, bottom = 8.dp))
        Column(
            Modifier.fillMaxWidth().clip(ui.shape).background(c.line),
            verticalArrangement = Arrangement.spacedBy(1.dp), content = content,
        )
        if (note.isNotEmpty()) Txt(note, Type.small, c.dim, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
    }
}

/** Freier Inhalt innerhalb einer Karte. */
@Composable
private fun Block(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().background(LocalUi.current.colors.surface).padding(16.dp), content = content)

@Composable
private fun SettingRow(
    title: String, sub: String = "", value: String = "", icon: ImageVector? = null, tint: Tint = Tint.SLATE,
    modifier: Modifier = Modifier, selected: Boolean = false, arrow: Boolean = true, danger: Boolean = false,
    trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit,
) {
    val ui = LocalUi.current
    val c = ui.colors
    // Die Zeile füllt die Karte eckig aus, der Rahmen hat deren Rundung. Sonst schneidet die Karte ihm die Ecken ab.
    Tap(onClick, modifier.fillMaxWidth(), RectangleShape, if (selected) c.raised else c.surface, ring = ui.shape) {
        Row(
            Modifier.heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (icon != null) MenuIcon(icon, tint)
            Column(Modifier.weight(1f)) {
                Txt(title, Type.item, if (danger) red(c.light) else c.text, lines = 2)
                if (sub.isNotEmpty()) Txt(sub, Type.small, c.dim, lines = 3)
            }
            if (value.isNotEmpty()) Txt(value, Type.body, c.dim, Modifier.widthIn(max = 170.dp), lines = 2, align = TextAlign.End)
            if (trailing != null) trailing() else if (arrow) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = c.dim)
        }
    }
}

private fun red(light: Boolean) = if (light) Color(0xFFB3261E) else Color(0xFFFF8A80)

@Composable
private fun MenuIcon(icon: ImageVector, tint: Tint) {
    val ui = LocalUi.current
    if (LocalColorIcons.current) ColorIcon(icon, tint, 36.dp) else Box(
        Modifier.size(36.dp).clip(ui.small).background(ui.colors.raised), contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(21.dp), tint = ui.colors.text) }
}

private val LocalColorIcons = staticCompositionLocalOf { true }

@Composable
private fun Toggle(title: String, sub: String, on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    val ui = LocalUi.current
    val c = ui.colors
    SettingRow(title, sub, modifier = modifier, trailing = {
        Box(
            Modifier.size(50.dp, 30.dp).clip(ui.pill).background(if (on) c.accent else c.raised).border(1.dp, if (on) c.accent else c.line, ui.pill).padding(4.dp),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
        ) { Box(Modifier.size(22.dp).clip(ui.pill).background(if (on) c.onAccent else c.dim)) }
    }) { onChange(!on) }
}

@Composable
private fun <T> Choice(title: String, options: List<T>, value: T, label: (T) -> String, sub: String = "", modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SettingRow(title, sub, label(value), modifier = modifier) { open = true }
    if (open) Panel(title, { open = false }) {
        if (sub.isNotEmpty()) Txt(sub, Type.small, LocalUi.current.colors.dim, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp))
        options.forEach { o ->
            PanelRow(label(o), selected = o == value, modifier = Modifier.focusFirst(o == value)) { onPick(o); open = false }
        }
    }
}

@Composable
private fun TextSetting(title: String, value: String, empty: String, hint: String, onSave: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SettingRow(title, hint, value.ifEmpty { empty }) { open = true }
    if (open) Panel(title, { open = false }) {
        var t by remember { mutableStateOf(value) }
        Txt(hint, Type.small, LocalUi.current.colors.dim, Modifier.padding(12.dp))
        Field(t, title, Modifier.focusFirst(), action = ImeAction.Done) { t = it }
        Btn("Speichern", Modifier.fillMaxWidth().padding(top = 12.dp), primary = true) { onSave(t.trim()); open = false }
    }
}

@Composable
private fun Confirm(title: String, text: String, action: String, onClose: () -> Unit, onOk: () -> Unit) = Panel(title, onClose) {
    Txt(text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
    Btn(action, Modifier.fillMaxWidth().padding(vertical = 6.dp), primary = true) { onClose(); onOk() }
    Btn("Abbrechen", Modifier.fillMaxWidth().focusFirst(), onClick = onClose)
}

private val languages = listOf("" to "Keine Vorgabe", "de" to "Deutsch", "en" to "Englisch", "tr" to "Türkisch", "fr" to "Französisch", "es" to "Spanisch", "it" to "Italienisch", "pl" to "Polnisch", "ru" to "Russisch", "ar" to "Arabisch", "nl" to "Niederländisch", "pt" to "Portugiesisch")
private fun language(code: String) = languages.firstOrNull { it.first == code }
    ?: (code to Locale.forLanguageTag(code).getDisplayLanguage(Locale.GERMAN))
private fun hours(h: Int) = when { h == 0 -> "Nur von Hand"; h == 1 -> "1 Stunde"; h < 48 -> "$h Stunden"; else -> "${h / 24} Tage" }

@Composable
fun SettingsScreen(vm: AppViewModel, page: String) {
    val p = vm.prefs
    val ui = LocalUi.current
    var unlocked by rememberSaveable { mutableStateOf(p.pin.isEmpty()) }
    if (!unlocked && page.isEmpty()) {
        PinPanel("PIN eingeben", { vm.back() }) { ok -> (ok == p.pin).also { if (it) unlocked = true } }
        return
    }
    CompositionLocalProvider(LocalColorIcons provides p.colorIcons) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            if (ui.wide && page.isEmpty()) Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(370.dp).fillMaxHeight()) { MainMenu(vm, vm.settingsPage) { vm.settingsPage = it } }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    CompositionLocalProvider(LocalEmbedded provides true) { key(vm.settingsPage) { SettingsPage(vm, vm.settingsPage) } }
                }
            }
            else if (page.isEmpty()) MainMenu(vm, "") { vm.settingsPage = it; vm.go(Screen.Settings(it)) }
            else SettingsPage(vm, page)
        }
    }
}

@Composable
private fun MainMenu(vm: AppViewModel, selected: String, onOpen: (String) -> Unit) {
    val p = vm.prefs
    // Der Eintrag, auf dem die Fernbedienung zuletzt stand.
    val last = remember { arrayOfNulls<FocusRequester>(1) }
    @Composable
    fun entry(icon: ImageVector, tint: Tint, title: String, sub: String, id: String, first: Boolean = false) {
        val spot = remember { FocusRequester() }
        SettingRow(
            title, sub, icon = icon, tint = tint,
            modifier = Modifier.focusRequester(spot).onFocusChanged { if (it.hasFocus) last[0] = spot }.focusFirst(if (selected.isEmpty()) first else id == selected),
            selected = id == selected || (id == "epg" && selected == "epgcheck"),
        ) { onOpen(id) }
    }

    // Von rechts zurück geht es dorthin, wo man zuletzt war, nicht zu dem Eintrag auf gleicher Höhe.
    Box(Modifier.focusProperties { onEnter = { if (requestedFocusDirection == FocusDirection.Left) last[0]?.requestFocus() } }.focusGroup()) {
        Page(vm, "main", "Einstellungen") {
            PlaylistCard(vm)
            Card("Inhalte") {
                entry(Icons.Rounded.Dns, Tint.BLUE, "Playlists", vm.current?.name ?: "Noch keine Playlist", "playlists", true)
                entry(Icons.Rounded.DateRange, Tint.AMBER, "Programmführer", if (p.epgEnabled) vm.epgStatus.ifEmpty { p.epgSource.label } else "Ausgeschaltet", "epg")
                entry(Icons.Rounded.Lock, Tint.RED, "Kategorien und Jugendschutz", if (p.pin.isEmpty()) "Ausblenden, PIN" else "Mit PIN gesperrt", "protect")
            }
            Card("Darstellung") {
                entry(Icons.Rounded.Palette, Tint.PINK, "Aussehen", "${p.theme.label}, ${p.accent.label}", "look")
                entry(Icons.Rounded.GridView, Tint.GREEN, "Listen und Start", "Sortierung, Ansicht, Startseite", "lists")
            }
            Card("Player") {
                entry(Icons.Rounded.PlayArrow, Tint.VIOLET, "Bild und Empfang", "Umschalten, Puffer, Verbindung", "playback")
                entry(Icons.Rounded.TouchApp, Tint.BLUE, "Bedienung", "Gesten, Querformat, Bild im Bild", "controls")
                entry(Icons.Rounded.Subtitles, Tint.TEAL, "Ton und Untertitel", "${language(p.audioLang).second}, ${p.subtitleSize.label}", "tracks")
            }
            Card("App") {
                entry(Icons.Rounded.SystemUpdate, Tint.GREEN, "Updates", if (vm.update != null) "Version ${vm.update?.name} ist da" else "Version ${BuildConfig.VERSION_NAME}", "update")
                entry(Icons.Rounded.Storage, Tint.SLATE, "Gespeicherte Daten", "Verlauf, Favoriten, Speicher", "data")
            }
        }
    }
}

/** Übersicht oben: welche Playlist läuft und was sie enthält. */
@Composable
private fun PlaylistCard(vm: AppViewModel) {
    val c = LocalUi.current.colors
    val pl = vm.current ?: return
    val acc = vm.library.account
    val fmt = remember { SimpleDateFormat("d.M.yyyy", Locale.GERMANY) }
    Card {
        Block {
            Txt(pl.name, Type.title, lines = 1)
            Txt(
                if (acc.expires > 0) "Läuft bis ${fmt.format(Date(acc.expires))}" else if (pl.type == PlaylistType.XTREAM) "Xtream-Zugang" else "M3U-Playlist",
                Type.small, c.dim,
            )
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Section.entries.forEach { s ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (vm.prefs.colorIcons) ColorIcon(s.icon(), s.tint(), 28.dp) else Icon(s.icon(), null, Modifier.size(24.dp), tint = c.text)
                        Txt("%,d".format(Locale.GERMANY, vm.library.all(s).size), Type.title, lines = 1)
                        Txt(s.label, Type.small, c.dim, lines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsPage(vm: AppViewModel, page: String) {
    val p = vm.prefs
    when (page) {
        "playlists" -> PlaylistsPage(vm)
        "look" -> LookPage(vm)
        "lists" -> Page(vm, page, "Listen und Start") {
            Card("Beim Öffnen der App") {
                Toggle("Dort weitermachen, wo ich war", "Bereich, Kategorie und Position bleiben erhalten.", p.rememberPlace, Modifier.pageFocus()) { p.rememberPlace = it }
                if (!p.rememberPlace) Choice("Startseite", Section.entries, p.startSection, { it.label }) { p.startSection = it }
                Toggle("Letzten Sender starten", "Der zuletzt gesehene Sender läuft sofort los.", p.startLastChannel) { p.startLastChannel = it }
            }
            Card("Live-TV") {
                Choice("Ansicht", LiveLayout.entries, p.liveLayout, { it.label }) { p.liveLayout = it }
                Choice("Sortierung", listOf(SortBy.PLAYLIST, SortBy.NAME), p.sortLive, { it.label }) { p.sortLive = it }
                Toggle("Sendernummern", "", p.showNumbers) { p.showNumbers = it }
            }
            Card("Filme und Serien") {
                Choice("Ansicht", VodLayout.entries, p.vodLayout, { it.label }) { p.vodLayout = it }
                Choice("Sortierung", SortBy.entries, p.sortVod, { it.label }) { p.sortVod = it }
                Toggle("Titel unter Postern", "", p.showTitles) { p.showTitles = it }
            }
            Card("Kategorien") { Toggle("Anzahl anzeigen", "Wie viele Einträge eine Kategorie hat.", p.showCounts) { p.showCounts = it } }
        }
        "playback" -> Page(vm, page, "Bild und Empfang") {
            Card("Umschalten", "Ein kleiner Puffer schaltet am schnellsten um. Bei Rucklern einen größeren wählen.") {
                Choice("Puffer", BufferSize.entries, p.buffer, { it.label }, modifier = Modifier.pageFocus()) { p.buffer = it }
                Choice("Live-Format", LiveFormat.entries, p.liveFormat, { it.label }, "Womit bei Xtream begonnen wird.") { p.liveFormat = it }
            }
            Card("Wenn ein Sender nicht geht", "Die App probiert mehrere Wege und merkt sich, welcher bei diesem Sender klappt.") {
                Toggle("Automatisch neu verbinden", "", p.reconnect) { p.reconnect = it }
                Toggle("Kompatible Kennung", "Meldet sich beim Server wie VLC, wenn er die App sonst ablehnt.", p.compatUa) { p.compatUa = it }
                TextSetting("User-Agent", p.userAgent, "Standard", "Eigene Kennung. Leer lassen für den Standard.") { p.userAgent = it }
                Toggle("Immer externen Player nehmen", "Öffnet alles in einer anderen App wie VLC.", p.externalPlayer) { p.externalPlayer = it }
            }
            Card("Bild") {
                Choice("Bildformat", Resize.entries, p.resize, { it.label }) { p.resize = it }
                Choice("Dekoder", Decoder.entries, p.decoder, { it.label }, "Software hilft, wenn das Bild schwarz bleibt.") { p.decoder = it }
                Toggle("Tunneling", "Kann 4K auf manchen Fernsehern flüssiger machen.", p.tunneling) { p.tunneling = it }
                Toggle("Bildtakt anpassen", "Filme und Serien laufen gleichmäßiger. Der Fernseher kann beim Start kurz schwarz werden.", p.matchRate) { p.matchRate = it }
            }
        }
        "controls" -> Page(vm, page, "Bedienung") {
            Card("Player") {
                Toggle("Wischgesten", "Links Helligkeit, rechts Lautstärke, Doppeltipp springt.", p.gestures, Modifier.pageFocus()) { p.gestures = it }
                Toggle("Im Querformat starten", "Nur auf dem Handy. Im Player gibt es dafür auch einen Knopf.", p.startLandscape) { p.startLandscape = it }
                Toggle("Bild im Bild", "Läuft beim Verlassen der App klein weiter.", p.pip) { p.pip = it }
                Choice("Bedienelemente ausblenden", listOf(3, 5, 8, 15), p.controlsSeconds, { "Nach $it s" }) { p.controlsSeconds = it }
            }
            Card("Filme und Serien") {
                Toggle("An gemerkter Stelle weiter", "", p.resume) { p.resume = it }
                Toggle("Nächste Folge automatisch", "", p.autoNext) { p.autoNext = it }
                Choice("Sprungweite", listOf(5, 10, 15, 30, 60), p.seekSeconds, { "$it Sekunden" }) { p.seekSeconds = it }
            }
            Card("Fernbedienung") {
                Toggle("Umschalten umkehren", "Pfeil nach oben wechselt zum vorigen Sender.", p.invertZap) { p.invertZap = it }
            }
        }
        "tracks" -> Page(vm, page, "Ton und Untertitel") {
            Card("Sprache", "Wählst du im Player eine andere Sprache, wird sie hier übernommen.") {
                Choice("Ton", languages, language(p.audioLang), { it.second }, modifier = Modifier.pageFocus()) { p.audioLang = it.first }
                Choice("Untertitel", languages, language(p.subtitleLang), { if (it.first.isEmpty()) "Aus" else it.second }) { p.subtitleLang = it.first }
            }
            Card("Aussehen der Untertitel") {
                Choice("Größe", SubtitleSize.entries, p.subtitleSize, { it.label }) { p.subtitleSize = it }
                Choice("Stil", SubtitleStyle.entries, p.subtitleStyle, { it.label }) { p.subtitleStyle = it }
            }
        }
        "epg" -> EpgPage(vm)
        "epgcheck" -> EpgCheckPage(vm)
        "update" -> UpdatePage(vm)
        "protect" -> ProtectPage(vm)
        "data" -> DataPage(vm)
    }
}

@Composable
private fun EpgPage(vm: AppViewModel) {
    val p = vm.prefs
    val c = LocalUi.current.colors
    val embedded = LocalEmbedded.current
    var lands by remember { mutableStateOf(false) }
    val picked = p.epgCountries.split(',').filter { it.isNotBlank() }
    Page(vm, "epg", "Programmführer") {
        Card {
            Toggle("Programm anzeigen", if (p.epgEnabled) vm.epgStatus else "", p.epgEnabled, Modifier.pageFocus()) { p.epgEnabled = it; vm.loadEpg(false) }
        }
        if (!p.epgEnabled) return@Page
        Card("Woher kommt das Programm?", "Kombinieren füllt Sender ohne Programm aus öffentlichen Sammlungen auf und vergleicht den Rest.") {
            EpgSource.entries.forEach { s ->
                SettingRow(
                    s.label,
                    when (s) {
                        EpgSource.COMBINED -> "Empfohlen: vergleichen, korrigieren und Lücken füllen."
                        EpgSource.PLAYLIST -> "Nur was dein Anbieter liefert."
                        EpgSource.PUBLIC -> "Das Programm deines Anbieters wird ignoriert."
                    },
                    selected = s == p.epgSource, arrow = false,
                    trailing = { if (s == p.epgSource) Icon(Icons.Rounded.Check, "Gewählt", Modifier.size(22.dp), tint = c.accent) else Spacer(Modifier.size(22.dp)) },
                ) { if (p.epgSource != s) { p.epgSource = s; vm.loadEpg(false) } }
            }
        }
        val g = vm.guide
        if (g.total > 0) Card("Abdeckung", g.problems.joinToString("\n")) {
            Block {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt("${g.channelCount * 100 / g.total} %", Type.display)
                    Txt("${g.channelCount} von ${g.total} Sendern haben Programm", Type.small, c.dim, Modifier.padding(bottom = 6.dp))
                }
                ProgressLine(g.channelCount.toFloat() / g.total, Modifier.padding(vertical = 10.dp), 6.dp)
                EpgStatus.entries.forEach { s ->
                    val n = g.counts[s] ?: 0
                    if (n > 0) Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Txt(s.label, Type.body, modifier = Modifier.weight(1f))
                        Txt(n.toString(), Type.item)
                    }
                }
            }
            if (p.epgSource != EpgSource.PLAYLIST) SettingRow("Vergleich ansehen", "Sender prüfen und Programm von Hand zuordnen") {
                if (embedded) vm.settingsPage = "epgcheck" else vm.go(Screen.Settings("epgcheck"))
            }
        }
        if (p.epgSource != EpgSource.PLAYLIST) Card("Öffentliches Programm", "Quellen: iptv-epg.org und epgshare01.online, kostenlos und täglich neu.") {
            val auto = vm.guide.countries
            SettingRow(
                "Länder",
                if (picked.isEmpty()) "Automatisch: " + PublicEpg.countries.filter { it.code in auto }.joinToString { it.label }.ifEmpty { "nach deiner Playlist" }
                else PublicEpg.countries.filter { it.code in picked }.joinToString { it.label },
            ) { lands = true }
            if (p.epgSource == EpgSource.COMBINED) Toggle(
                "Bei Widerspruch öffentlich nehmen", "Sonst gilt das Programm deiner Playlist.", p.epgPreferPublic,
            ) { p.epgPreferPublic = it; vm.loadEpg(false) }
            TextSetting("Eigene EPG-Adresse", p.epgExtraUrl, "Keine", "Zusätzlicher XMLTV-Link. Wird zuerst benutzt.") {
                p.epgExtraUrl = if (it.isEmpty() || it.contains("://")) it else "https://$it"
                vm.loadEpg(false)
            }
        }
        Card("Aktualisieren") {
            SettingRow("Jetzt neu laden", vm.epgWork?.let { "${it.step}, ${it.percent} %" } ?: vm.lastEpgNews, arrow = false, trailing = { Icon(Icons.Rounded.Refresh, null, Modifier.size(20.dp), tint = c.dim) }) { vm.loadEpg(true) }
            Choice("Automatisch neu laden", listOf(3, 6, 12, 24, 48, 72), p.epgRefreshHours, { "Alle " + hours(it) }) { p.epgRefreshHours = it }
        }
        Card("Zeitraum", "Mehr Stunden brauchen mehr Speicher.") {
            Choice("Vorschau", listOf(12, 24, 48, 72, 168), p.epgFutureHours, ::hours) { p.epgFutureHours = it; vm.loadEpg(false) }
            Choice("Rückblick", listOf(1, 3, 12, 24, 72, 168), p.epgPastHours, ::hours, "Für Sender mit Archiv höher stellen.") { p.epgPastHours = it; vm.loadEpg(false) }
            if (p.epgSource != EpgSource.PUBLIC) Choice("Zeit verschieben", (-12..12).toList(), p.epgOffsetHours, { if (it > 0) "+$it Std." else "$it Std." }, "Nur für das Programm der Playlist.") { p.epgOffsetHours = it; vm.loadEpg(false) }
        }
    }
    if (lands) Panel("Länder", { lands = false; vm.loadEpg(false) }) {
        PanelRow("Automatisch erkennen", "Anhand deiner Kategorien und Sendernamen", selected = picked.isEmpty(), modifier = Modifier.focusFirst()) { p.epgCountries = "" }
        PublicEpg.countries.forEach { k ->
            val on = k.code in picked
            PanelRow(k.label, icon = if (on) Icons.Rounded.Check else null, selected = on) {
                p.epgCountries = (if (on) picked - k.code else picked + k.code).joinToString(",")
            }
        }
    }
}

/** Alle Sender nach Ergebnis des Vergleichs. Antippen ordnet das Programm von Hand zu. */
@Composable
private fun EpgCheckPage(vm: AppViewModel) {
    val ui = LocalUi.current
    val c = ui.colors
    val g = vm.guide
    val embedded = LocalEmbedded.current
    BackHandler(embedded) { vm.settingsPage = "epg" }
    var show by rememberSaveable { mutableStateOf(if ((g.counts[EpgStatus.NONE] ?: 0) > 0) EpgStatus.NONE else EpgStatus.AGREE) }
    var open by remember { mutableStateOf<Channel?>(null) }
    val list = remember(g, show) { vm.library.channels.filter { g.info(it)?.status == show } }
    Column(Modifier.fillMaxSize()) {
        Title(vm, "Programm prüfen")
        LazyColumn(
            Modifier.widthIn(max = 760.dp), vm.listState("settings:epgcheck:$show"),
            contentPadding = PaddingValues(start = ui.edge - 4.dp, end = ui.edge - 4.dp, bottom = 50.dp),
        ) {
            item {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EpgStatus.entries.forEach { s -> Chip(s.label, s == show, count = g.counts[s] ?: 0) { show = s } }
                }
                Txt(
                    when (show) {
                        EpgStatus.AGREE -> "Playlist und öffentliches Programm zeigen dasselbe."
                        EpgStatus.SHIFTED -> "Die Uhrzeit der Playlist war verschoben und wurde richtiggestellt."
                        EpgStatus.FILLED -> "Hier fehlte das Programm oder es war unbrauchbar. Jetzt kommt es aus der öffentlichen Quelle."
                        EpgStatus.CONFLICT -> "Beide zeigen etwas anderes. Stimmt das Programm nicht, tippe den Sender an."
                        EpgStatus.OWN -> "Im öffentlichen Programm gibt es dazu nichts Passendes."
                        EpgStatus.NONE -> "Kein Programm gefunden. Tippe einen Sender an und wähle den passenden selbst."
                    },
                    Type.small, c.dim, Modifier.padding(start = 4.dp, bottom = 10.dp),
                )
                if (vm.epgBusy) Txt(vm.epgStatus, Type.small, c.accent, Modifier.padding(start = 4.dp, bottom = 10.dp))
            }
            items(list, key = { it.key }) { ch ->
                val info = g.info(ch)
                val now = info?.programs?.let { l -> l.getOrNull(g.nowIndex(l, vm.now)) }
                val sub = listOfNotNull(
                    info?.match?.let { "Zugeordnet: ${it.title}" + if (ch.key in vm.epgOverrides) " (von Hand)" else "" },
                    info?.shiftMinutes?.takeIf { it != 0 }?.let { "${if (it > 0) "+" else ""}$it Minuten" },
                    now?.let { "Jetzt: ${it.title}" },
                ).joinToString("\n")
                Box(Modifier.padding(bottom = 4.dp).clip(ui.small)) { SettingRow(ch.name, sub) { open = ch } }
            }
        }
    }
    open?.let { EpgAssignPanel(vm, it) { open = null } }
}

/** Öffentlichen Sender von Hand auswählen. */
@Composable
fun EpgAssignPanel(vm: AppViewModel, ch: Channel, onClose: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val fixed = vm.epgOverrides[ch.key]
    val current = vm.guide.info(ch)?.match?.ref
    val all = vm.guide.publicChannels
    val hits = remember(all, q) {
        val words = q.lowercase().split(' ').filter { it.isNotBlank() }
        // Ohne Eingabe stehen die ähnlichsten Namen oben.
        if (words.isEmpty()) {
            val mine = ch.name.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }.toSet()
            all.map { e -> e to e.title.lowercase().split(' ', '.').count { it in mine } }.filter { it.second > 0 }.sortedByDescending { it.second }.take(40).map { it.first }
        } else all.filter { e -> e.title.lowercase().let { t -> words.all { it in t } } }.take(80)
    }
    fun pick(ref: String?) { vm.assignEpg(ch, ref); onClose() }
    Panel("Programm für ${ch.name}", onClose, scroll = false) {
        Field(q, "Sender suchen", Modifier.padding(bottom = 10.dp), action = ImeAction.Search) { q = it }
        LazyColumn(Modifier.fillMaxWidth()) {
            item { PanelRow("Automatisch", "Die App sucht selbst nach dem Namen", selected = fixed == null, modifier = Modifier.focusFirst()) { pick(null) } }
            item { PanelRow("Nichts zuordnen", "Nur das Programm der Playlist verwenden", selected = fixed == NO_EPG) { pick(NO_EPG) } }
            items(hits, key = { it.ref }) { e ->
                PanelRow(
                    e.title, (PublicEpg.countries.firstOrNull { it.code == e.country }?.label ?: "Eigene Quelle") + if (e.ref == current) ", jetzt zugeordnet" else "",
                    selected = e.ref == fixed,
                ) { pick(e.ref) }
            }
        }
    }
}

@Composable
private fun UpdatePage(vm: AppViewModel) {
    val p = vm.prefs
    val c = LocalUi.current.colors
    val u = vm.update
    val log = remember { vm.changelog() }
    Page(vm, "update", "Updates") {
        Card("Deine Version ${BuildConfig.VERSION_NAME}", vm.updateStatus) {
            if (u != null) SettingRow("Version ${u.name} laden", "${megabytes(u.size)} MB", vm.updateWork?.let { "${it.percent} %" }.orEmpty(), Icons.Rounded.SystemUpdate, Tint.GREEN, Modifier.pageFocus()) { vm.updateOpen = true }
            SettingRow("Nach Updates suchen", arrow = false, modifier = Modifier.pageFocus(u == null), trailing = { Icon(Icons.Rounded.Refresh, null, Modifier.size(20.dp), tint = c.dim) }) { vm.checkUpdate(true) }
            Toggle("Automatisch suchen", "Meldet sich, sobald es eine neue Version gibt.", p.autoUpdate) { p.autoUpdate = it }
        }
        log.forEach { r ->
            Card("Neu in ${r.name}") {
                Block { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { r.notes.forEach { Txt("•  $it") } } }
            }
        }
    }
}

/** Kleine Vorschau, die jede Änderung sofort zeigt. */
@Composable
private fun LookPreview(vm: AppViewModel) {
    val ui = LocalUi.current
    val c = ui.colors
    Column(
        Modifier.padding(top = 10.dp).fillMaxWidth().clip(ui.shape).background(c.bg).border(1.dp, c.line, ui.shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Alle", "Sport", "Kino").forEachIndexed { i, t ->
                Box(Modifier.clip(ui.pill).background(if (i == 0) c.accent else c.surface).padding(horizontal = 14.dp, vertical = 7.dp)) {
                    Txt(t, Type.small, if (i == 0) c.onAccent else c.text)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(66.dp, 46.dp).clip(ui.small).background(c.raised), contentAlignment = Alignment.Center) { Txt("TV", Type.item, c.dim) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Txt("Beispielsender", Type.item, lines = 1)
                Txt("Die Abendshow", Type.small, c.dim, lines = 1)
                ProgressLine(0.6f)
            }
        }
        Row(Modifier.fillMaxWidth().clip(ui.pill).background(c.surface).padding(6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            Section.entries.forEach { s ->
                if (vm.prefs.colorIcons) ColorIcon(s.icon(), s.tint(), 30.dp)
                else Icon(s.icon(), null, Modifier.size(30.dp).padding(3.dp), tint = if (s == Section.LIVE) c.accent else c.dim)
            }
        }
    }
}

@Composable
private fun LookPage(vm: AppViewModel) {
    val p = vm.prefs
    val ui = LocalUi.current
    val c = ui.colors
    Page(vm, "look", "Aussehen") {
        LookPreview(vm)
        Card("Design") {
            Block {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppTheme.entries.forEachIndexed { i, t ->
                        val b = basePalette(t, !c.light)
                        val on = p.theme == t
                        Tap({ p.theme = t }, Modifier.width(100.dp).pageFocus(i == 0), ui.small, b.surface, 1.05f) {
                            Column(
                                Modifier.fillMaxWidth().border(if (on) 2.dp else 1.dp, if (on) c.accent else c.line, ui.small).padding(11.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(Modifier.size(40.dp, 7.dp).clip(ui.pill).background(b.text))
                                Box(Modifier.size(60.dp, 7.dp).clip(ui.pill).background(b.dim))
                                Txt(t.label, Type.small, b.text, Modifier.padding(top = 5.dp), lines = 1)
                            }
                        }
                    }
                }
            }
        }
        Card("Farben") {
            Block {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Accent.entries.forEach { a ->
                        val col = accentColor(a, p.accentHue, basePalette(p.theme, !c.light))
                        Tap({ p.accent = a }, Modifier.size(50.dp), CircleShape, Color.Transparent, 1.08f, align = Alignment.Center) {
                            Box(Modifier.size(38.dp).clip(CircleShape).background(col).border(1.dp, c.line, CircleShape), contentAlignment = Alignment.Center) {
                                if (p.accent == a) Icon(Icons.Rounded.Check, a.label, Modifier.size(20.dp), tint = c.onAccent)
                                else if (a == Accent.CUSTOM) Icon(Icons.Rounded.Edit, a.label, Modifier.size(17.dp), tint = Color.Black)
                            }
                        }
                    }
                }
                if (p.accent == Accent.CUSTOM) Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Btn("−") { p.accentHue = (p.accentHue + 350) % 360 }
                    Box(Modifier.weight(1f).height(26.dp).clip(ui.pill).background(c.accent))
                    Btn("+") { p.accentHue = (p.accentHue + 10) % 360 }
                }
            }
            Toggle("Bunte Symbole", "Live-TV, Filme, Serien und Einstellungen in Farbe.", p.colorIcons) { p.colorIcons = it }
        }
        Card("Form und Größe") {
            Choice("Ecken", Corners.entries, p.corners, { it.label }) { p.corners = it }
            Choice("Textgröße", listOf(80, 90, 100, 110, 120, 135, 150), p.textScale, { "$it %" }) { p.textScale = it }
            Choice("Poster", PosterSize.entries, p.posterSize, { it.label }) { p.posterSize = it }
        }
        Card("Details") {
            Toggle("Animationen", "", p.animations) { p.animations = it }
            Toggle("Beschriftung in der Leiste", "", p.navLabels) { p.navLabels = it }
            Toggle("Uhrzeit", "Auf Fernseher und Tablet oben rechts.", p.showClock) { p.showClock = it }
        }
        Card { SettingRow("Aussehen zurücksetzen", "Zurück zu Schwarz-Weiß mit bunten Symbolen", arrow = false) { p.resetAppearance() } }
    }
}

@Composable
private fun ProtectPage(vm: AppViewModel) {
    val p = vm.prefs
    var pinOpen by remember { mutableStateOf(false) }
    var s by rememberSaveable { mutableStateOf(vm.section) }
    val lib = vm.library
    val ui = LocalUi.current
    Column(Modifier.fillMaxSize()) {
        Title(vm, "Kategorien und Jugendschutz")
        LazyColumn(
            Modifier.widthIn(max = 720.dp), vm.listState("settings:protect:$s"),
            contentPadding = PaddingValues(start = ui.edge - 4.dp, end = ui.edge - 4.dp, bottom = 50.dp),
        ) {
            item {
                Card("Jugendschutz") {
                    Toggle("Inhalte ab 18 ausblenden", "Erkennt Kategorien am Namen.", p.hideAdult, Modifier.pageFocus()) { p.hideAdult = it }
                    Toggle("Einstellungen mit PIN sperren", "Ändern kann dann nur, wer die PIN kennt.", p.pin.isNotEmpty()) { if (it) pinOpen = true else p.pin = "" }
                }
            }
            item {
                Txt("Sichtbare Kategorien", Type.item, ui.colors.dim, Modifier.padding(start = 16.dp, top = 22.dp, bottom = 8.dp))
                Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Section.entries.forEach { x -> Chip(x.label, x == s) { s = x } }
                }
            }
            items(lib.categories(s)) { k ->
                Box(Modifier.padding(bottom = 4.dp).clip(ui.small)) {
                    Toggle(k.name, "${lib.inCategory(s, k.id).size} Einträge", !vm.isHidden(s, k)) { vm.toggleHidden(s, k) }
                }
            }
        }
    }
    if (pinOpen) PinPanel("Neue PIN wählen", { pinOpen = false }) { p.pin = it; pinOpen = false; vm.toast("PIN gespeichert"); true }
}

@Composable
private fun DataPage(vm: AppViewModel) {
    var ask by remember { mutableStateOf("") }
    val size by produceState(0L) { value = withContext(Dispatchers.IO) { vm.repo.cacheSize() } }
    Page(vm, "data", "Gespeicherte Daten") {
        Card("Speicher") { SettingRow("Playlists und Programm", value = "${size / 1_000_000} MB", arrow = false, modifier = Modifier.pageFocus()) {} }
        Card("Löschen", "Gilt nur für die geöffnete Playlist.") {
            SettingRow("Verlauf löschen", "${vm.history.size} Titel, ${vm.recentChannels.size} Sender", arrow = false, danger = true) { ask = "h" }
            SettingRow("Favoriten löschen", "${vm.favorites.size} Einträge", arrow = false, danger = true) { ask = "f" }
        }
    }
    if (ask == "h") Confirm("Verlauf löschen?", "Gemerkte Stellen und zuletzt gesehene Sender dieser Playlist gehen verloren.", "Löschen", { ask = "" }) { vm.clearHistory() }
    if (ask == "f") Confirm("Favoriten löschen?", "Alle Favoriten dieser Playlist gehen verloren.", "Löschen", { ask = "" }) { vm.clearFavorites() }
}

@Composable
private fun PlaylistsPage(vm: AppViewModel) {
    val fmt = remember { SimpleDateFormat("d.M.yyyy", Locale.GERMANY) }
    val p = vm.prefs
    var menuId by remember { mutableStateOf("") }
    var deleteId by remember { mutableStateOf("") }
    val acc = vm.library.account
    Page(vm, "playlists", "Playlists") {
        Card("Deine Playlists") {
            vm.playlists.forEachIndexed { i, pl ->
                val active = pl.id == vm.current?.id
                SettingRow(
                    pl.name, (if (pl.type == PlaylistType.XTREAM) "Xtream" else "M3U") + if (active && acc.expires > 0) ", läuft bis ${fmt.format(Date(acc.expires))}" else "",
                    if (active) "Aktiv" else "", Icons.Rounded.Dns, if (active) Tint.GREEN else Tint.SLATE, Modifier.pageFocus(i == 0),
                ) { menuId = pl.id }
            }
            SettingRow("Playlist hinzufügen", icon = Icons.Rounded.Add, tint = Tint.BLUE) { vm.go(Screen.EditPlaylist()) }
        }
        if (vm.current != null) Card("Aktualisieren", "Automatisch passiert es beim Öffnen der App im Hintergrund.") {
            SettingRow(
                "Jetzt aktualisieren", vm.playlistWork?.let { "${it.step}, ${it.percent} %" } ?: vm.lastPlaylistNews, arrow = false,
                trailing = { Icon(Icons.Rounded.Refresh, null, Modifier.size(20.dp), tint = LocalUi.current.colors.dim) },
            ) { if (vm.playlistWork == null) vm.refresh(true) }
            if (vm.newKeys.isNotEmpty()) SettingRow("Neu hinzugefügt", "Seit der letzten Aktualisierung", count(vm.newKeys.size)) { vm.showNew() }
            Choice("Automatisch", listOf(0, 6, 12, 24, 48, 168), p.playlistRefreshHours, { if (it == 0) hours(it) else "Alle " + hours(it) }) { p.playlistRefreshHours = it }
        }
    }
    vm.playlists.firstOrNull { it.id == menuId }?.let { pl ->
        Panel(pl.name, { menuId = "" }) {
            if (pl.id != vm.current?.id) PanelRow("Öffnen", icon = Icons.Rounded.PlayArrow, modifier = Modifier.focusFirst()) { menuId = ""; vm.home(); vm.open(pl) }
            else {
                if (acc.status.isNotEmpty()) Txt("Status: ${acc.status}, Verbindungen: ${acc.maxConnections.ifEmpty { "?" }}", Type.small, LocalUi.current.colors.dim, Modifier.padding(12.dp))
                PanelRow("Jetzt aktualisieren", icon = Icons.Rounded.Refresh, modifier = Modifier.focusFirst()) { menuId = ""; vm.refresh(true) }
            }
            PanelRow("Bearbeiten", icon = Icons.Rounded.Edit) { menuId = ""; vm.go(Screen.EditPlaylist(pl.id)) }
            PanelRow("Entfernen", icon = Icons.Rounded.Delete) { menuId = ""; deleteId = pl.id }
        }
    }
    vm.playlists.firstOrNull { it.id == deleteId }?.let { pl ->
        Confirm("${pl.name} entfernen?", "Favoriten und Verlauf dieser Playlist werden mit gelöscht.", "Entfernen", { deleteId = "" }) { vm.deletePlaylist(pl) }
    }
}

/** Playlist anlegen oder bearbeiten. Ist gleichzeitig der Startbildschirm beim ersten Öffnen. */
@Composable
fun EditPlaylistScreen(vm: AppViewModel, playlistId: String, welcome: Boolean) {
    val ui = LocalUi.current
    val c = ui.colors
    val old = remember(playlistId) { vm.playlists.firstOrNull { it.id == playlistId } }
    var type by rememberSaveable { mutableStateOf(old?.type ?: PlaylistType.XTREAM) }
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var url by rememberSaveable { mutableStateOf(old?.url.orEmpty()) }
    var user by rememberSaveable { mutableStateOf(old?.user.orEmpty()) }
    var pass by rememberSaveable { mutableStateOf(old?.pass.orEmpty()) }
    var epg by rememberSaveable { mutableStateOf(old?.epgUrl.orEmpty()) }
    // Beim Bearbeiten sind Name und EPG-Link gleich zu sehen.
    var more by rememberSaveable { mutableStateOf(old != null) }
    var file by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) file = it }

    fun save() {
        if (busy) return
        problem = null
        val id = old?.id ?: vm.newId()
        // Ein get.php-Link wird automatisch als Xtream-Zugang angelegt: bessere Sortierung, Poster und Programm.
        val x = if (type == PlaylistType.M3U_URL) Repository.xtreamFromLink(url) else null
        val p = when {
            x != null -> Playlist(id, name.trim().ifEmpty { "Meine Playlist" }, PlaylistType.XTREAM, x.first, x.second, x.third, epg.trim())
            type == PlaylistType.XTREAM -> Playlist(id, name.trim().ifEmpty { "Meine Playlist" }, type, Repository.cleanServer(url), user.trim(), pass.trim(), epg.trim())
            else -> Playlist(id, name.trim().ifEmpty { "Meine Playlist" }, type, url.trim().let { if (type == PlaylistType.M3U_URL && !it.contains("://")) "http://$it" else it }, epgUrl = epg.trim())
        }
        problem = when {
            type == PlaylistType.XTREAM && (url.isBlank() || user.isBlank() || pass.isBlank()) -> "Bitte Server, Benutzername und Passwort ausfüllen."
            type == PlaylistType.M3U_URL && url.isBlank() -> "Bitte den Link zur Playlist einfügen."
            type == PlaylistType.M3U_FILE && file == null && old?.type != PlaylistType.M3U_FILE -> "Bitte eine Datei auswählen."
            else -> null
        }
        if (problem != null) return
        busy = true
        vm.savePlaylist(p, file.takeIf { type == PlaylistType.M3U_FILE }) { busy = false; problem = it }
    }

    val form: @Composable ColumnScope.() -> Unit = {
        TypePicker(type) { type = it }
        // Ohne aufgeklappte Zusatzangaben ist das letzte Pflichtfeld auch das letzte auf der Tastatur.
        val last = if (more) ImeAction.Next else ImeAction.Done
        when (type) {
            PlaylistType.XTREAM -> {
                Field(url, "Server, z. B. http://server.tv:8080", type = KeyboardType.Uri) { url = it }
                Field(user, "Benutzername") { user = it }
                Field(pass, "Passwort", password = true, type = KeyboardType.Password, action = last, onDone = ::save) { pass = it }
            }
            PlaylistType.M3U_URL -> Field(url, "Link zur Playlist", type = KeyboardType.Uri, action = last, onDone = ::save) { url = it }
            PlaylistType.M3U_FILE -> Btn(if (file == null) "Datei auswählen" else "Datei ausgewählt", Modifier.fillMaxWidth(), icon = Icons.Rounded.FolderOpen) {
                try { picker.launch(arrayOf("*/*")) } catch (e: ActivityNotFoundException) { problem = "Dieses Gerät hat keine Dateiauswahl. Nutze stattdessen einen Link." }
            }
        }
        MoreToggle(more) { more = !more }
        if (more) {
            Field(name, "Name (frei wählbar)") { name = it }
            Field(epg, "EPG-Link (optional)", type = KeyboardType.Uri, action = ImeAction.Done, onDone = ::save) { epg = it }
        }
        if (welcome && ui.wide) Spacer(Modifier.weight(1f))
        problem?.let { Txt(it, Type.item, if (c.light) Color(0xFFB3261E) else Color(0xFFFF8A80)) }
        if (busy) vm.playlistWork?.let { BigProgress(it, Modifier.fillMaxWidth().padding(vertical = 10.dp)) } ?: Spinner("Playlist wird geprüft", Modifier.fillMaxWidth().padding(10.dp))
        else {
            Btn(if (old == null) "Playlist hinzufügen" else "Speichern", Modifier.fillMaxWidth(), primary = true, onClick = ::save)
            if (welcome) Btn("Erst mit Testvideos ausprobieren", Modifier.fillMaxWidth()) { busy = true; vm.addDemo { busy = false; problem = it } }
        }
    }

    if (welcome) WelcomeLayout(form)
    else Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Header(if (old == null) "Playlist hinzufügen" else "Playlist bearbeiten", { vm.back() })
        Column(Modifier.widthIn(max = 560.dp).padding(horizontal = ui.edge).padding(bottom = 50.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = form)
    }
}
