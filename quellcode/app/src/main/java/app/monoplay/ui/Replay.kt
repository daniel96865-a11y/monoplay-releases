package app.monoplay.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.monoplay.AppViewModel
import app.monoplay.data.Channel
import app.monoplay.data.Program
import java.util.Calendar

private fun midnight(t: Long, minusDays: Int = 0): Long = Calendar.getInstance().apply {
    timeInMillis = t
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    add(Calendar.DAY_OF_YEAR, -minusDays)
}.timeInMillis

/** Vergangene Sendungen eines Senders, nach Tagen. [onPick] bekommt auch die übrigen, damit es danach weiterläuft. */
@Composable
fun ReplayPanel(vm: AppViewModel, ch: Channel, onClose: () -> Unit, onPick: (Program, List<Program>) -> Unit) {
    val c = LocalUi.current.colors
    val list by produceState<List<Program>?>(null, ch.key, vm.guide) { value = vm.replayPrograms(ch) }
    val now = vm.now
    val days = ch.archiveDays.coerceIn(1, 14)
    var day by remember { mutableIntStateOf(0) }
    val from = midnight(now, day)
    val to = if (day == 0) now else midnight(now, day - 1)
    Panel("Rückblick: ${ch.name}", onClose, scroll = false) {
        LazyRow(contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(List(days + 1) { it }) { i, d ->
                Chip(when (d) { 0 -> "Heute"; 1 -> "Gestern"; else -> day(midnight(now, d)) }, d == day, Modifier.focusFirst(i == 0)) { day = d }
            }
        }
        val all = list
        if (all == null) { Spinner("Sendungen laden", Modifier.fillMaxWidth().padding(30.dp)); return@Panel }
        val shown = remember(all, from, to) { all.filter { it.start in from until to }.asReversed() }
        // Ohne Programmdaten lässt sich trotzdem stundenweise zurückspringen.
        val rows = shown.ifEmpty { remember(from, to) { hours(from, to, now - ch.archiveDays * 86_400_000L) } }
        Txt(
            if (shown.isNotEmpty()) "Neueste zuerst. Danach läuft die nächste Sendung weiter."
            else if (rows.isEmpty()) "An diesem Tag ist nichts aufgezeichnet." else "Keine Sendungen bekannt. Wähle eine Uhrzeit.",
            Type.small, c.dim, Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
        LazyColumn(Modifier.fillMaxWidth()) {
            itemsIndexed(rows) { _, p ->
                val running = now < p.end && shown.isNotEmpty()
                PanelRow(
                    "${clock(p.start)}  ${p.title}", if (running) "Läuft gerade, von Anfang an ansehen" else p.desc.take(120), Icons.Rounded.Replay,
                ) { onPick(p, if (shown.isNotEmpty()) all else rows) }
            }
        }
    }
}

private fun hours(from: Long, to: Long, oldest: Long): List<Program> {
    val h = 3_600_000L
    return generateSequence(from) { it + h }.takeWhile { it + h <= to }.filter { it >= oldest }
        .map { Program(it, it + h, "Uhr bis ${clock(it + h)}", "") }.toList().asReversed()
}
