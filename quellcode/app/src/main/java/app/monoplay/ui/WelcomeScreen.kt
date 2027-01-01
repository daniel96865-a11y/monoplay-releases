package app.monoplay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.monoplay.data.PlaylistType
import app.monoplay.data.Section

/**
 * Rahmen für den ersten Start. Auf Fernseher und Tablet steht die Vorstellung links und das Formular rechts,
 * damit ohne Scrollen alles zu sehen ist. Auf dem Handy steht beides untereinander.
 */
@Composable
fun WelcomeLayout(form: @Composable ColumnScope.() -> Unit) {
    val ui = LocalUi.current
    val c = ui.colors
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Brush.linearGradient(listOf(c.surface, c.bg, c.bg)))
            .windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
    ) {
        // Handy im Querformat und eingeblendete Tastatur: dann nur Name und Text.
        val low = maxHeight < 400.dp
        // Immer gleich hoch, sonst springt die Auswahl beim Wechsel der Playlist-Art unter dem Fokus weg.
        val formHeight = (maxHeight - 48.dp).coerceIn(0.dp, 500.dp)
        if (!ui.wide) Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = ui.edge).padding(top = 40.dp, bottom = 50.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Intro(tiles = true)
            Spacer(Modifier.height(8.dp))
            form()
        } else Row(
            Modifier.fillMaxSize().padding(horizontal = ui.edge + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(0.8f), verticalArrangement = Arrangement.spacedBy(14.dp)) { Intro(tiles = !low) }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 24.dp).heightIn(min = formHeight)
                    .clip(ui.shape).background(c.surface).border(1.dp, c.line, ui.shape).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp), content = form,
            )
        }
    }
}

@Composable
private fun Intro(tiles: Boolean) {
    val ui = LocalUi.current
    val c = ui.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        AppMark(if (ui.wide) 60.dp else 52.dp)
        Txt("Monoplay", if (ui.wide) Type.display.copy(fontSize = 42.sp, lineHeight = 48.sp) else Type.display.copy(fontSize = 36.sp, lineHeight = 42.sp), lines = 1)
    }
    Txt("Füge deine Playlist hinzu. Sender, Filme und Serien werden genau so sortiert, wie dein Anbieter sie aufteilt.", color = c.dim)
    if (tiles) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Section.entries.forEach { s ->
            val tone = Color(s.tint().to)
            Column(
                Modifier.weight(1f).clip(ui.shape)
                    .background(Brush.verticalGradient(listOf(tone.copy(alpha = 0.30f).compositeOver(c.surface), tone.copy(alpha = 0.08f).compositeOver(c.surface))))
                    .padding(vertical = if (ui.wide) 18.dp else 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                ColorIcon(s.icon(), s.tint(), 38.dp)
                Txt(s.label, Type.item, lines = 1)
            }
        }
    }
}

/** Das App-Symbol, in den Farben des gewählten Designs. */
@Composable
private fun AppMark(size: Dp) {
    val c = LocalUi.current.colors
    Box(Modifier.size(size).clip(CircleShape).background(c.text), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(size * 0.74f), tint = c.bg)
    }
}

/** Auswahl der Playlist-Art über die ganze Breite, mit kurzer Erklärung darunter. */
@Composable
fun TypePicker(type: PlaylistType, onPick: (PlaylistType) -> Unit) {
    val ui = LocalUi.current
    val c = ui.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(ui.shape).background(c.raised).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TypeTab("Xtream", Icons.Rounded.Dns, type == PlaylistType.XTREAM, Modifier.weight(1f).focusFirst()) { onPick(PlaylistType.XTREAM) }
            TypeTab("M3U-Link", Icons.Rounded.Link, type == PlaylistType.M3U_URL, Modifier.weight(1f)) { onPick(PlaylistType.M3U_URL) }
            TypeTab("M3U-Datei", Icons.Rounded.FolderOpen, type == PlaylistType.M3U_FILE, Modifier.weight(1f)) { onPick(PlaylistType.M3U_FILE) }
        }
        Txt(
            when (type) {
                PlaylistType.XTREAM -> "Mit Server, Benutzername und Passwort von deinem Anbieter."
                PlaylistType.M3U_URL -> "Mit dem Link zu deiner Playlist."
                PlaylistType.M3U_FILE -> "Mit einer Playlist-Datei, die auf diesem Gerät liegt."
            },
            Type.small, c.dim, Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun TypeTab(text: String, icon: ImageVector, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ui = LocalUi.current
    val c = ui.colors
    val fg = if (selected) c.onAccent else c.text
    Tap(onClick, modifier, ui.small, if (selected) c.accent else Color.Transparent, align = Alignment.Center) { focused ->
        // Der Fokusrahmen hat dieselbe Farbe wie die Auswahl. Ein Ring innen macht ihn trotzdem sichtbar.
        if (focused && selected) Box(Modifier.matchParentSize().padding(4.dp).border(2.dp, c.onAccent, ui.small))
        Row(
            Modifier.padding(horizontal = 6.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (ui.wide) Icon(icon, null, Modifier.size(17.dp), tint = fg)
            Txt(text, Type.body, fg, lines = 1, align = TextAlign.Center)
        }
    }
}

/** Klappt die Angaben auf, die man nicht braucht. */
@Composable
fun MoreToggle(open: Boolean, onClick: () -> Unit) {
    val ui = LocalUi.current
    val c = ui.colors
    Tap(onClick, Modifier.fillMaxWidth(), ui.small) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt("Name und EPG-Link (optional)", color = c.dim, modifier = Modifier.weight(1f), lines = 1)
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (open) "Zuklappen" else "Aufklappen", Modifier.size(20.dp), tint = c.dim)
        }
    }
}
