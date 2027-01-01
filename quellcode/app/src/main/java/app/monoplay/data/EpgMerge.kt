package app.monoplay.data

import java.text.Normalizer
import kotlin.math.abs

enum class EpgStatus(val label: String) {
    AGREE("Stimmt überein"), SHIFTED("Uhrzeit korrigiert"), FILLED("Ergänzt"),
    CONFLICT("Weicht ab"), OWN("Nur Playlist"), NONE("Ohne Programm"),
}

class ChannelEpg(
    val programs: List<Program>,
    val status: EpgStatus,
    /** Öffentlicher Sender, mit dem verglichen oder ergänzt wurde. */
    val match: EpgChannel? = null,
    val shiftMinutes: Int = 0,
)

/** Vergleicht das Programm der Playlist mit dem öffentlichen und setzt daraus eines zusammen. */
object EpgMerge {
    private const val MIN = 60_000L
    private val junk = Regex(
        "no match today|kein programm|nicht mehr verf|no (program|info|data|epg)|keine (programm|info|daten)|ohne titel|unknown|unbekannt" +
            "|to be announced|^tba$|^n/?a$|^timeshift \\d+$|^programm(e)?$|^sendung$",
    )
    private val marks = Regex("\\p{M}+")
    private val words = Regex("[^\\p{L}\\p{N}]+")
    private val filler = setOf("der", "die", "das", "the", "und", "and", "a", "ein", "eine", "in", "im", "live", "neu", "film", "staffel", "folge")

    fun isJunk(title: String): Boolean = title.none { it.isLetterOrDigit() } || junk.containsMatchIn(title.trim().lowercase())

    private fun tokens(t: String): Set<String> = Normalizer.normalize(t, Normalizer.Form.NFKD).lowercase().replace("ß", "ss").replace(marks, "")
        .split(words).filterTo(HashSet()) { it.isNotEmpty() && it !in filler }

    fun similar(a: String, b: String): Boolean = similar(tokens(a), tokens(b))

    private fun similar(a: Set<String>, b: Set<String>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        // Untertitel stehen oft nur in einer Quelle dabei, deshalb zählt die kürzere Fassung.
        return a.count { it in b } >= minOf(a.size, b.size) * 0.66f
    }

    private val offsets = listOf(0, 60, -60, 120, -120, 180, -180, 30, -30, 240, -240, 300, -300, 360, -360)

    /** Ergebnis: Anteil gleicher Sendungen und die Verschiebung in Minuten, bei der er am größten ist. */
    private fun compare(own: List<Program>, pub: List<Program>): Triple<Float, Float, Int>? {
        val from = pub.first().start
        val to = pub.last().end
        val o = own.filter { it.end > from - 6 * 60 * MIN && it.start < to + 6 * 60 * MIN }.take(60).map { it to tokens(it.title) }
        val p = pub.map { it to tokens(it.title) }
        if (o.size < 3) return null
        fun score(minutes: Int): Float? {
            var seen = 0
            var hit = 0
            for ((a, ta) in o) {
                val s = a.start + minutes * MIN
                val e = a.end + minutes * MIN
                if (e <= from || s >= to) continue
                seen++
                if (p.any { (b, tb) -> abs(b.start - s) <= 20 * MIN && similar(ta, tb) }) hit++
            }
            return if (seen >= 3) hit.toFloat() / seen else null
        }
        val zero = score(0) ?: return null
        var best = zero
        var shift = 0
        if (zero < 0.5f) offsets.drop(1).forEach { m -> score(m)?.let { if (it > best + 0.15f) { best = it; shift = m } } }
        return Triple(zero, best, shift)
    }

    /** Lücken in [base] mit [other] füllen. */
    fun fill(base: List<Program>, other: List<Program>): List<Program> {
        if (other.isEmpty()) return base
        if (base.isEmpty()) return other
        val out = ArrayList<Program>(base.size + other.size)
        fun gap(from: Long, to: Long) {
            if (to - from < 5 * MIN) return
            other.forEach { p ->
                val s = maxOf(p.start, from)
                val e = minOf(p.end, to)
                if (e - s >= 5 * MIN) out += p.copy(start = s, end = e)
            }
        }
        var at = Long.MIN_VALUE / 2
        var j = 0
        for (b in base) {
            gap(at, b.start)
            // Fehlende Beschreibung übernehmen, wenn es dieselbe Sendung ist.
            while (j < other.size && other[j].end <= b.start) j++
            val o = other.getOrNull(j)
            out += if (b.desc.isEmpty() && o != null && o.desc.isNotEmpty() && o.start < b.end && similar(b.title, o.title)) b.copy(desc = o.desc) else b
            at = maxOf(at, b.end)
        }
        gap(at, Long.MAX_VALUE / 2)
        return out
    }

    fun merge(ownRaw: List<Program>, pubRaw: List<Program>, match: EpgChannel?, sure: Boolean, preferPublic: Boolean): ChannelEpg {
        val own = ownRaw.filter { !isJunk(it.title) }
        val pub = pubRaw.filter { !isJunk(it.title) }
        if (pub.isEmpty()) return ChannelEpg(ownRaw, if (ownRaw.isEmpty()) EpgStatus.NONE else EpgStatus.OWN, match)
        if (own.isEmpty()) return ChannelEpg(pub, EpgStatus.FILLED, match)
        val c = compare(own, pub)
            // Zu wenig zum Vergleichen: das Wenige behalten und den Rest auffüllen.
            ?: return ChannelEpg(fill(own, pub), EpgStatus.FILLED, match)
        val (_, best, shift) = c
        return when {
            best >= 0.4f && shift == 0 -> ChannelEpg(if (preferPublic) fill(pub, own) else fill(own, pub), EpgStatus.AGREE, match)
            best >= 0.5f -> {
                val moved = own.map { it.copy(start = it.start + shift * MIN, end = it.end + shift * MIN) }
                ChannelEpg(if (preferPublic) fill(pub, moved) else fill(moved, pub), EpgStatus.SHIFTED, match, shift)
            }
            // Widerspruch: bei unsicherer Zuordnung nie das öffentliche Programm nehmen.
            preferPublic && sure -> ChannelEpg(pub, EpgStatus.CONFLICT, match)
            else -> ChannelEpg(ownRaw, EpgStatus.CONFLICT, match)
        }
    }
}
