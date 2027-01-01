package app.monoplay.data

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory

/** Liest XMLTV im Stream. Erst die Senderliste, dann nur die Sendungen, die wirklich gebraucht werden. */
object XmltvParser {
    private class Stop : SAXException("fertig")

    private fun run(input: InputStream, h: DefaultHandler, empty: () -> Boolean) {
        try {
            SAXParserFactory.newInstance().newSAXParser().parse(input, h)
        } catch (e: Exception) {
            // Viele EPG-Dateien sind am Ende abgeschnitten. Was schon gelesen wurde, ist brauchbar.
            if (e !is Stop && e.cause !is Stop && empty()) throw e
        }
    }

    fun channels(input: InputStream, source: String, country: String): List<EpgChannel> {
        val out = LinkedHashMap<String, ArrayList<String>>()
        var programs = 0
        run(input, object : Base() {
            var id = ""
            override fun start(tag: String, a: Attributes) {
                when (tag) {
                    "channel" -> { id = a.getValue("id").orEmpty(); programs = 0; if (id.isNotEmpty()) out.getOrPut(id) { ArrayList() } }
                    "display-name" -> begin()
                    // Die Sender stehen vorn. Kommt lange keiner mehr, ist die Liste komplett.
                    "programme" -> if (++programs > 4000) throw Stop()
                }
            }
            override fun end(tag: String) {
                if (tag == "display-name") { val n = text(); if (n.isNotEmpty()) out[id]?.add(n) }
            }
        }) { out.isEmpty() }
        return out.map { (id, names) -> EpgChannel(source, country, id, names) }.distinctBy { it.ref }
    }

    /** [ids] in Kleinschreibung. */
    fun programs(input: InputStream, ids: Set<String>, from: Long, to: Long, offsetMs: Long = 0): Map<String, List<Program>> {
        val out = HashMap<String, ArrayList<Program>>()
        // Serientitel wiederholen sich ständig: nur einmal im Speicher halten.
        val titles = HashMap<String, String>()
        run(input, object : Base() {
            var id: String? = null
            var start = 0L
            var end = 0L
            var title = ""
            var desc = ""
            override fun start(tag: String, a: Attributes) {
                when (tag) {
                    "programme" -> {
                        val c = a.getValue("channel").orEmpty().lowercase()
                        id = null
                        if (c in ids) {
                            start = parseTime(a.getValue("start")) + offsetMs
                            end = parseTime(a.getValue("stop")) + offsetMs
                            if (end > from && start < to && end > start) id = c
                        }
                        title = ""; desc = ""
                    }
                    "title", "desc" -> if (id != null) begin()
                }
            }
            override fun end(tag: String) {
                val i = id ?: return
                when (tag) {
                    "title" -> if (title.isEmpty()) title = text() else text()
                    "desc" -> if (desc.isEmpty()) desc = text() else text()
                    "programme" -> { out.getOrPut(i) { ArrayList() } += Program(start, end, title.ifEmpty { "Ohne Titel" }.let { t -> titles.getOrPut(t) { t } }, desc); id = null }
                }
            }
        }) { out.isEmpty() }
        out.values.forEach { l -> l.sortBy { it.start } }
        return out
    }

    private abstract class Base : DefaultHandler() {
        private val buffer = StringBuilder()
        private var capture = false
        fun begin() { buffer.setLength(0); capture = true }
        fun text(): String { capture = false; return buffer.toString().trim() }
        abstract fun start(tag: String, a: Attributes)
        abstract fun end(tag: String)
        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))
        override fun startElement(uri: String?, local: String?, qName: String?, a: Attributes) = start((qName?.ifEmpty { local } ?: local).orEmpty(), a)
        override fun endElement(uri: String?, local: String?, qName: String?) = end((qName?.ifEmpty { local } ?: local).orEmpty())
        override fun characters(ch: CharArray, s: Int, len: Int) { if (capture && buffer.length < 300) buffer.append(ch, s, len) }
    }

    /** "20270101201500 +0100" -> Millisekunden. Selbst gerechnet, weil SimpleDateFormat hier zu langsam ist. */
    fun parseTime(s: String?): Long {
        if (s == null || s.length < 12) return 0
        return try {
            fun n(a: Int, b: Int) = s.substring(a, b).toInt()
            val y = n(0, 4); val mo = n(4, 6); val d = n(6, 8); val h = n(8, 10); val mi = n(10, 12)
            val sec = if (s.length >= 14 && s[12].isDigit()) n(12, 14) else 0
            val yy = if (mo <= 2) y - 1 else y
            val era = (if (yy >= 0) yy else yy - 399) / 400
            val yoe = yy - era * 400
            val doy = (153 * (mo + (if (mo > 2) -3 else 9)) + 2) / 5 + d - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            val days = era * 146097L + doe - 719468L
            var t = days * 86400L + h * 3600L + mi * 60L + sec
            val z = s.indexOfAny(charArrayOf('+', '-'), 12)
            if (z > 0 && s.length >= z + 5) {
                val off = n(z + 1, z + 3) * 3600L + n(z + 3, z + 5) * 60L
                t += if (s[z] == '+') -off else off
            }
            t * 1000
        } catch (e: NumberFormatException) {
            0
        }
    }
}
