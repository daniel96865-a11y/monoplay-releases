package app.monoplay.data

import java.text.Normalizer

/** Ein Sender aus einer EPG-Datei. [ref] ist über alle Quellen eindeutig. */
data class EpgChannel(val source: String, val country: String, val id: String, val names: List<String>) {
    val ref: String get() = "$source|${id.lowercase()}"
    val title: String get() = names.firstOrNull { it.isNotBlank() }?.replace(Regex("^[A-Z]{2} - "), "") ?: id
}

/**
 * Macht aus "WOW: SKY CINEMA ACTION ᴴᴰ ◉" und "DE - Sky Cinema Action" denselben Schlüssel.
 * Zahlen bleiben immer erhalten, damit Sky Sport 1 nie bei Sky Sport 2 landet.
 */
object ChannelNames {
    private val marks = Regex("\\p{M}+")
    private val split = Regex("[^\\p{L}\\p{N}]+")
    private val fullHd = Regex("\\b(full|ultra)[ _-]?hd\\b")
    private val hdPlus = Regex("\\bhd\\s*\\+")
    private val quality = Regex("(\\d{3,4}[pi]|\\d{2,3}fps|[xh]\\.?26[45]|hdr\\d*)")
    private val noise = setOf(
        "hd", "fhd", "uhd", "sd", "qhd", "hdtv", "fullhd", "ultrahd", "4k", "8k", "hevc", "avc", "raw", "fps", "dolby", "dd", "ddp", "atmos",
        "audio", "stereo", "hq", "lq", "low", "backup", "bkp", "ott", "vip", "hdr", "dv", "multi", "sub", "and", "und", "h264", "h265",
    )
    private val soft = setOf("tv", "fernsehen", "channel", "the", "television", "sender", "programm")
    private val countryEnds = setOf("de", "ger", "german", "germany", "deutschland", "deutsch", "at", "aut", "ch", "sui", "tr", "uk", "fr", "pl", "nl", "us", "usa", "hr", "rs", "gr", "ro", "al", "pt", "se")
    private val prefix = Regex("^[^\\p{L}\\p{N}]*([\\p{L}\\p{N}+ ]{1,14}?)\\s*[:|\\])▎┃★✦•»>]+\\s*(.+)$")
    private val dashPrefix = Regex("^[^\\p{L}\\p{N}]*([\\p{L}]{2,4})\\s+[-–]\\s+(.+)$")

    /** Ganzer Name nach dem Zusammenziehen. Nur echte Umbenennungen und gängige Kurzformen. */
    private val alias = mapOf(
        "ard" to "daserste", "erste" to "daserste", "ersteard" to "daserste", "ardaserste" to "daserste", "arddaserste" to "daserste",
        "kabelclassics" to "kabel1classics", "sky1" to "skyone", "n24" to "welt", "weltn24" to "welt", "n24welt" to "welt",
        "history" to "history", "historychannel" to "history", "thehistorychannel" to "history", "discoverychannel" to "discovery",
        "crimeplusinvestigation" to "crimeinvestigation", "ci" to "crimeinvestigation", "13thstreetuniversal" to "13thstreet",
        "13street" to "13thstreet", "syfy" to "skyscifi", "scifi" to "skyscifi", "homegardentv" to "hgtv", "natgeo" to "nationalgeographic",
        "natgeowild" to "nationalgeographicwild", "tntserie" to "warnertvserie", "tntfilm" to "warnertvfilm", "tntcomedy" to "warnertvcomedy",
        "universalchannel" to "universaltv", "universal" to "universaltv", "cnn" to "cnninternational", "cnnint" to "cnninternational",
        "skycinemapremieren" to "skycinemapremiere", "skycinema" to "skycinemapremiere", "skysportbuli" to "skysportbundesliga",
        "skysportnewshd" to "skysportnews", "nickelodeon" to "nick", "sportdigital" to "sportdigitalfussball", "rtltelevision" to "rtl",
        "deluxe" to "deluxemusic", "bbcworldnews" to "bbcworld", "skytopevent" to "skysporttopevent", "skyformel1" to "skysportf1",
        "skysportformel1" to "skysportf1", "skyf1" to "skysportf1", "skypremierleague" to "skysportpremierleague",
        "spiegeltvgeschichte" to "spiegelgeschichte", "disney" to "disneychannel", "kikaard" to "kika", "kinderkanal" to "kika",
        "skydocumentary" to "skydocumentaries", "skymix" to "skysportmix", "skytennis" to "skysporttennis", "skygolf" to "skysportgolf",
        "servustv" to "servustvosterreich", "servus" to "servustvosterreich", "euronewsger" to "euronews", "aljazeera" to "aljazeeraenglish",
    )
    private val parts = listOf(
        "prosieben" to "pro7", "kabeleins" to "kabel1", "rtlzwei" to "rtl2", "rtlii" to "rtl2", "skybundesliga" to "skysportbundesliga",
        "neunlive" to "9live", "zdfneo" to "zdfneo", "sat1gold" to "sat1gold",
    )
    private val numbers = mapOf("eins" to "1", "zwei" to "2", "ii" to "2", "iii" to "3")
    private val regional = setOf("ndr", "wdr", "br", "swr", "mdr", "rbb", "hr", "sr", "rtl", "sat1")
    private val regions = setOf(
        "nord", "west", "sud", "ost", "nrw", "hessen", "bayern", "niedersachsen", "nds", "bremen", "hb", "hh", "sh", "hamburg", "berlin",
        "brandenburg", "sachsen", "anhalt", "thuringen", "bw", "rp", "rlp", "rhlpf", "baden", "wurttemberg", "rheinland", "pfalz", "koln",
        "dusseldorf", "dortmund", "essen", "bonn", "munster", "aachen", "bielefeld", "duisburg", "siegen", "wuppertal", "mv", "mecklenburg",
        "vorpommern", "schleswig", "holstein", "lokalzeit", "saarland", "franken", "s", "fs", "fernsehen", "regional",
    )

    class Keys(val exact: List<String>, val soft: List<String>, val region: String)

    private fun fold(raw: String): String =
        Normalizer.normalize(raw, Normalizer.Form.NFKD).lowercase().replace("ß", "ss").replace(marks, "")

    private fun tokens(folded: String): List<String> {
        val t = folded.replace(fullHd, " ").replace(hdPlus, " ").replace("+", " plus ").split(split)
            .filter { it.isNotEmpty() && it !in noise && !quality.matches(it) }.toMutableList()
        while (t.size > 1 && t.first() in countryEnds) t.removeAt(0)
        while (t.size > 1 && t.last() in countryEnds) t.removeAt(t.size - 1)
        return t.map { numbers[it] ?: it }
    }

    private fun join(t: List<String>): String {
        var s = t.joinToString("")
        for ((a, b) in parts) s = s.replace(a, b)
        return alias[s] ?: s
    }

    /** Name ohne und mit Vorsatz wie "WOW:", "DE |" oder "VIP -". */
    private fun variants(folded: String): List<String> {
        val out = arrayListOf(folded)
        prefix.find(folded)?.let { out += it.groupValues[2] }
        dashPrefix.find(folded)?.let { out += it.groupValues[2] }
        return out
    }

    fun keys(raw: String): Keys {
        val exact = LinkedHashSet<String>()
        val softKeys = LinkedHashSet<String>()
        var region = ""
        for (v in variants(fold(raw))) {
            val t = tokens(v)
            if (t.isEmpty()) continue
            join(t).let { if (it.length >= 2 || it.any(Char::isDigit)) exact += it }
            val less = t.filter { it !in soft }
            if (less.isNotEmpty() && less.size < t.size) join(less).let { if (it.length >= 3) softKeys += it }
            if (region.isEmpty()) {
                val head = if (t.size > 1 && t[0] == "sat" && t[1] == "1") "sat1" to t.drop(2) else t[0] to t.drop(1)
                if (head.first in regional && head.second.isNotEmpty() && head.second.all { it in regions }) region = head.first
            }
        }
        return Keys(exact.toList(), softKeys.toList(), region)
    }

    private val countryWords: Map<String, String> = buildMap {
        PublicEpg.countries.forEach { c -> c.words.forEach { put(it, c.code) } }
    }

    /** Land aus dem Vorsatz ("TR: ...") oder aus der Kategorie ("Türkei | Sport"). Leer, wenn nichts darauf hinweist. */
    fun country(name: String, category: String): String {
        val f = fold(name)
        (prefix.find(f)?.groupValues?.get(1) ?: dashPrefix.find(f)?.groupValues?.get(1))?.trim()?.let { p -> countryWords[p]?.let { return it } }
        val first = f.split(split).firstOrNull { it.isNotEmpty() }.orEmpty()
        if (first.length in 2..3) countryWords[first]?.let { return it }
        return categoryCountry(category)
    }

    fun categoryCountry(category: String): String {
        val t = fold(category).split(split).filter { it.isNotEmpty() }
        t.forEachIndexed { i, w -> if (w.length > 3 || i == 0) countryWords[w]?.let { return it } }
        return ""
    }

    private val timeshift = Regex("\\+\\s*\\d{1,2}\\s*h?\\b")
    fun isTimeshift(name: String) = timeshift.containsMatchIn(fold(name).replace(hdPlus, " "))

    fun digits(s: String) = s.filter(Char::isDigit)
}

/** Findet zu einem Sender der Playlist die passenden Sender einer oder mehrerer EPG-Quellen. */
class ChannelIndex(channels: List<EpgChannel>) {
    private class Entry(val c: EpgChannel, val rank: Int)
    class Hit(val channel: EpgChannel, val sure: Boolean)

    private val exact = HashMap<String, ArrayList<Entry>>()
    private val soft = HashMap<String, ArrayList<Entry>>()
    private val byId = HashMap<String, ArrayList<Entry>>()
    private val buckets = HashMap<String, ArrayList<String>>()

    init {
        channels.forEachIndexed { i, c ->
            val e = Entry(c, i)
            byId.getOrPut(c.id.lowercase()) { ArrayList() } += e
            (c.names + c.id.substringBeforeLast('.').replace('.', ' ')).forEach { n ->
                val k = ChannelNames.keys(n)
                k.exact.forEach { x -> exact.getOrPut(x) { ArrayList() }.let { l -> if (l.none { it.c === c }) l += e } }
                (k.soft + k.exact).forEach { x -> soft.getOrPut(x) { ArrayList() }.let { l -> if (l.none { it.c === c }) l += e } }
            }
        }
        soft.keys.forEach { k -> if (k.length >= 7) buckets.getOrPut(k.take(2)) { ArrayList() } += k }
    }

    /** Beste Treffer zuerst. Mehrere, weil manche Quellen zu einem Sender nichts enthalten. */
    fun find(name: String, epgId: String, country: String): List<Hit> {
        val k = ChannelNames.keys(name)
        val out = LinkedHashMap<EpgChannel, Boolean>()
        fun add(l: List<Entry>?, sure: Boolean) {
            l?.filter { allowed(country, it.c.country) }
                ?.sortedWith(compareBy({ if (it.c.country == country) 0 else 1 }, { it.rank }))
                ?.forEach { if (it.c !in out) out[it.c] = sure }
        }
        k.exact.forEach { add(exact[it], true) }
        if (epgId.isNotEmpty()) add(byId[epgId.lowercase()], true)
        if (out.isEmpty()) (k.soft + k.exact).forEach { add(soft[it], true) }
        if (out.isEmpty() && k.region.isNotEmpty()) add(exact[k.region], true)
        if (out.isEmpty()) (k.exact + k.soft).forEach { q -> if (out.isEmpty()) fuzzy(q)?.let { add(soft[it], false) } }
        return out.map { Hit(it.key, it.value) }
    }

    /** Tippfehler und Mehrzahl ("Premieren"). Nur bei gleicher Zahl und eindeutigem besten Treffer. */
    private fun fuzzy(q: String): String? {
        if (q.length < 8) return null
        val max = if (q.length >= 14) 2 else 1
        val digits = ChannelNames.digits(q)
        var best = max + 1
        var hit: String? = null
        var tie = false
        buckets[q.take(2)]?.forEach { c ->
            if (kotlin.math.abs(c.length - q.length) <= max && ChannelNames.digits(c) == digits) {
                val d = distance(q, c, best)
                if (d < best) { best = d; hit = c; tie = false } else if (d == best && d <= max) tie = true
            }
        }
        return if (tie) null else hit
    }

    private fun distance(a: String, b: String, limit: Int): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            var low = i
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                if (cur[j] < low) low = cur[j]
            }
            if (low > limit) return low
            prev = cur
        }
        return prev[b.length]
    }

    private fun allowed(want: String, have: String): Boolean =
        want.isEmpty() || have.isEmpty() || want == have || (want in german && have in german)

    private companion object { val german = setOf("de", "at", "ch") }
}

/** Freie EPG-Sammlungen, die täglich neu erstellt werden. */
object PublicEpg {
    class Country(val code: String, val label: String, val words: List<String>, val org: String?, val share: String?)
    class Source(val id: String, val country: String, val url: String)

    val countries = listOf(
        Country("de", "Deutschland", listOf("de", "ger", "deu", "germany", "german", "deutschland", "deutsch", "deutsche"), "de", "DE1"),
        Country("at", "Österreich", listOf("at", "aut", "austria", "osterreich"), "at", "AT1"),
        Country("ch", "Schweiz", listOf("ch", "sui", "switzerland", "schweiz"), "ch", "CH1"),
        Country("tr", "Türkei", listOf("tr", "tur", "turkey", "turkiye", "turkei", "turkish", "turk"), "tr", "TR1"),
        Country("uk", "Großbritannien", listOf("uk", "gb", "gbr", "england", "britain", "british"), "uk", "UK1"),
        Country("us", "USA", listOf("us", "usa", "america", "american"), null, "US2"),
        Country("fr", "Frankreich", listOf("fr", "fra", "france", "frankreich", "french"), "fr", "FR1"),
        Country("it", "Italien", listOf("it", "ita", "italy", "italia", "italien"), "it", "IT1"),
        Country("es", "Spanien", listOf("es", "esp", "spain", "espana", "spanien"), "es", "ES1"),
        Country("pt", "Portugal", listOf("pt", "por", "portugal"), "pt", "PT1"),
        Country("pl", "Polen", listOf("pl", "pol", "poland", "polska", "polen"), "pl", "PL1"),
        Country("nl", "Niederlande", listOf("nl", "nld", "netherlands", "niederlande", "holland"), "nl", "NL1"),
        Country("hr", "Kroatien", listOf("hr", "cro", "croatia", "kroatien", "hrvatska"), "hr", "HR1"),
        Country("rs", "Serbien", listOf("rs", "srb", "serbia", "serbien", "srbija"), "rs", "RS1"),
        Country("al", "Albanien", listOf("al", "alb", "albania", "albanien", "shqip"), "al", "AL1"),
        Country("gr", "Griechenland", listOf("gr", "gre", "greece", "griechenland"), "gr", "GR1"),
        Country("ro", "Rumänien", listOf("ro", "rom", "romania", "rumanien"), "ro", "RO1"),
        Country("se", "Schweden", listOf("se", "swe", "sweden", "schweden"), "se", "SE1"),
    )

    fun sources(codes: Collection<String>): List<Source> = countries.filter { it.code in codes }.flatMap { c ->
        listOfNotNull(
            c.org?.let { Source("org-${c.code}", c.code, "https://iptv-epg.org/files/epg-$it.xml.gz") },
            c.share?.let { Source("share-${c.code}", c.code, "https://epgshare01.online/epgshare01/epg_ripper_$it.xml.gz") },
        )
    }

    /** Welche Länder kommen in der Playlist vor? Höchstens vier, damit nicht unnötig viel geladen wird. */
    fun detect(channels: List<Channel>, categories: List<Category>): List<String> {
        val names = categories.associate { it.id to it.name }
        val count = HashMap<String, Int>()
        channels.forEach { c ->
            val k = ChannelNames.country(c.name, names[c.categoryId].orEmpty())
            if (k.isNotEmpty()) count[k] = (count[k] ?: 0) + 1
        }
        val found = count.filterValues { it >= 10 }.entries.sortedByDescending { it.value }.take(4).map { it.key }
        return found.ifEmpty { listOf("de") }
    }
}
