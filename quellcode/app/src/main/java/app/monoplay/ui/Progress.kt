package app.monoplay.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.monoplay.AppViewModel
import app.monoplay.BuildConfig
import app.monoplay.Screen
import app.monoplay.data.Release
import app.monoplay.data.UpdateResult
import app.monoplay.data.Work

/** Große Anzeige, solange es noch nichts anderes zu sehen gibt. */
@Composable
fun BigProgress(w: Work, modifier: Modifier = Modifier) {
    val c = LocalUi.current.colors
    Column(modifier.widthIn(max = 420.dp).padding(horizontal = 30.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Txt("${w.percent} %", Type.display)
        Bar(w.percent)
        Txt(w.step, Type.item, lines = 1)
        Txt(w.detail.ifEmpty { " " }, Type.small, c.dim, lines = 2, align = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun Bar(percent: Int) {
    val p by animateFloatAsState(percent / 100f, label = "fortschritt")
    ProgressLine(p, height = 5.dp)
}

/** Karten für laufende Arbeit und Ergebnisse. Liegen über der Seite und nehmen nie den Fokus weg. */
@Composable
fun WorkOverlay(vm: AppViewModel, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    val work = listOfNotNull(vm.updateWork, vm.playlistWork.takeIf { !vm.library.isEmpty }, vm.epgWork)
    if (work.isEmpty() && vm.results.isEmpty()) return
    // Auf dem Handy liegt unten die Leiste, aber nur auf der Startseite.
    val bottom = if (!ui.wide && vm.stack.last() == Screen.Home) 104.dp else 16.dp
    Column(
        modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = bottom).widthIn(max = 380.dp).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        vm.results.forEach { ResultCard(vm, it) }
        work.forEach { WorkCard(it) }
    }
}

@Composable
private fun WorkCard(w: Work) {
    val ui = LocalUi.current
    val c = ui.colors
    Column(
        Modifier.fillMaxWidth().clip(ui.shape).background(c.raised).border(1.dp, c.line, ui.shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt(w.title, Type.item, modifier = Modifier.weight(1f), lines = 1)
            Txt("${w.percent} %", Type.title)
        }
        Bar(w.percent)
        Txt(w.step + if (w.detail.isEmpty()) "" else ": ${w.detail}", Type.small, c.dim, lines = 2)
    }
}

@Composable
private fun ResultCard(vm: AppViewModel, r: UpdateResult) {
    val ui = LocalUi.current
    val c = ui.colors
    val playlist = r.hasNew && r.title.startsWith("Playlist")
    val body: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            ColorIcon(if (r.hasNew) Icons.Rounded.FiberNew else Icons.Rounded.Check, if (r.hasNew) Tint.GREEN else Tint.SLATE, 36.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Txt(r.title, Type.item, lines = 1)
                if (r.news.isNotEmpty()) Txt(r.news.joinToString("   "), Type.body, if (r.hasNew) c.accent else c.dim, lines = 3)
                if (r.total.isNotEmpty()) Txt(r.total, Type.small, c.dim, lines = 2)
            }
            if (playlist && !ui.tv) Icon(Icons.Rounded.ChevronRight, "Neues ansehen", Modifier.size(22.dp), tint = c.dim)
        }
    }
    // Mit der Fernbedienung nicht anwählbar, sonst spränge der Fokus mitten in der Bedienung hierher.
    if (ui.tv) Box(Modifier.fillMaxWidth().clip(ui.shape).background(c.raised).border(1.dp, c.line, ui.shape)) { body() }
    else Tap({ if (playlist) vm.showNew() else vm.dismiss(r) }, Modifier.fillMaxWidth().border(1.dp, c.line, ui.shape), ui.shape, c.raised) { body() }
}

@Composable
private fun Notes(list: List<Release>) {
    val c = LocalUi.current.colors
    list.forEach { r ->
        Txt("Version ${r.name}", Type.item, c.dim, Modifier.padding(start = 12.dp, top = 10.dp, bottom = 4.dp))
        r.notes.forEach { n ->
            Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt("•", color = c.accent)
                Txt(n, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Erscheint von selbst, sobald eine neue Version da ist, und einmal nach jedem Update. */
@Composable
fun UpdatePanels(vm: AppViewModel) {
    val u = vm.update
    if (vm.updateOpen && u != null) Panel("Version ${u.name} ist da", { vm.updateOpen = false }) {
        val w = vm.updateWork
        if (w != null) BigProgress(w, Modifier.fillMaxWidth().padding(vertical = 14.dp))
        else {
            Btn("Jetzt aktualisieren", Modifier.fillMaxWidth().padding(bottom = 8.dp).focusFirst(), Icons.Rounded.SystemUpdate, true) { vm.installUpdate() }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("Später", Modifier.weight(1f)) { vm.updateOpen = false }
                Btn("Überspringen", Modifier.weight(1f)) { vm.skipUpdate() }
            }
        }
        Notes(u.changes)
    } else if (vm.whatsNew.isNotEmpty()) Panel("Das ist neu", { vm.whatsNew = emptyList() }) {
        Notes(vm.whatsNew)
        Btn("Alles klar", Modifier.fillMaxWidth().padding(top = 14.dp).focusFirst(), primary = true) { vm.whatsNew = emptyList() }
    }
}
