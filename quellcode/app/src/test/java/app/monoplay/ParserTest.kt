package app.monoplay

import app.monoplay.data.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.util.zip.GZIPOutputStream

class ParserTest {
    private val m3u = """
        #EXTM3U url-tvg="http://epg.example/x.xml.gz"
        #EXTINF:-1 tvg-id="ard.de" tvg-logo="http://l/a.png" group-title="Deutschland",DE: Das Erste HD
        http://s/live/u/p/1.ts
        #EXTINF:-1 tvg-id="" group-title="Sport, Live",Sport 1, der Sender
        #EXTVLCOPT:http-user-agent=Foo
        http://s/2.m3u8
        #EXTINF:-1 group-title="Kino",Der Testfilm (2020)
        http://s/movie/u/p/3.mkv
        #EXTINF:-1 group-title="Serien DE",Beispiel S02 E01 Rückkehr
        http://s/series/u/p/5.mkv
        #EXTINF:-1 group-title="Serien DE",Beispiel S01E02
        http://s/series/u/p/4.mkv
        #EXTINF:-1,Nackt
        http://s/9
    """.trimIndent()

    @Test fun m3uIsSorted() {
        val l = M3uParser.parse(StringReader(m3u))
        assertEquals("http://epg.example/x.xml.gz", l.epgUrl)
        assertEquals(listOf("Deutschland", "Sport, Live", "Ohne Gruppe"), l.liveCategories.map { it.name })
        assertEquals("Sport 1, der Sender", l.channels[1].name)
        assertEquals("Foo", l.channels[1].userAgent)
        assertEquals("", l.channels[2].userAgent)
        assertEquals(1, l.movies.size)
        assertEquals("Beispiel", l.series.single().name)
        assertEquals(listOf(1 to 2, 2 to 1), l.series.single().episodes.map { it.season to it.number })
        assertEquals("Rückkehr", l.series.single().episodes[1].title)
    }

    @Test fun xtreamToleratesOddTypes() {
        val c = XtreamParser.channels(StringReader("""[{"num":"1","name":"A","stream_id":7,"stream_icon":null,"category_id":"3","tv_archive":1,"tv_archive_duration":"5"},{"name":"x"}]"""))
        assertEquals("7", c.single().source); assertEquals(5, c.single().archiveDays)
        assertTrue(XtreamParser.channels(StringReader("{}")).isEmpty())
        assertTrue(XtreamParser.channels(StringReader("""{"user_info":{"auth":0}}""")).isEmpty())
        assertNull(XtreamParser.account("""{"user_info":{"auth":0}}"""))
        assertEquals("Active", XtreamParser.account("""{"user_info":{"auth":1,"status":"Active","exp_date":"1800000000"}}""")!!.status)
        val map = XtreamParser.seriesDetails("""{"info":{"backdrop_path":["b"]},"episodes":{"1":[{"id":"9","episode_num":1,"title":"P","container_extension":"mkv","season":1,"info":[]}]}}""")
        assertEquals("9.mkv", map.episodes.single().source); assertEquals("b", map.backdrop)
        assertEquals(1, XtreamParser.seriesDetails("""{"episodes":[[{"id":9}]]}""").episodes.size)
        assertEquals(Details(), XtreamParser.movieDetails("""{"info":[]}"""))
    }

    @Test fun guideMatchesByIdAndName() {
        assertEquals(1798830900000L, XmltvParser.parseTime("20270101201500 +0100") + 0)
        val xml = """<?xml version="1.0"?><!DOCTYPE tv SYSTEM "xmltv.dtd"><tv>
            <channel id="ARD.de"><display-name>Das Erste</display-name></channel>
            <channel id="s1"><display-name>Sport 1, der Sender</display-name></channel>
            <programme start="20270101201500 +0100" stop="20270101214500 +0100" channel="ARD.de"><title>Tat &amp; Ort</title><desc>x</desc></programme>
            <programme start="20270101200000 +0100" stop="20270101201500 +0100" channel="ARD.de"><title>Schau</title></programme>
            <programme start="20270101200000 +0100" stop="20270101210000 +0100" channel="s1"><title>Spiel</title></programme>
            <programme start="20200101200000 +0100" stop="20200101210000 +0100" channel="s1"><title>Alt</title></programme>"""
        val zip = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(xml.toByteArray()) } }.toByteArray()
        val t = XmltvParser.parseTime("20270101201500 +0100")
        // Datei ist absichtlich abgeschnitten (kein </tv>)
        val list = XmltvParser.channels(zip.inputStream().maybeGunzip(), "x", "")
        assertEquals(listOf("ARD.de", "s1"), list.map { it.id })
        val p = XmltvParser.programs(zip.inputStream().maybeGunzip(), setOf("ard.de", "s1"), t - 7_200_000, t + 7_200_000)
        assertEquals(listOf("Schau", "Tat & Ort"), p["ard.de"]!!.map { it.title })
        assertEquals("Spiel", p["s1"]!!.single().title)
    }

    @Test fun namesMatch() {
        fun e(vararg n: String) = n.map { EpgChannel("org-de", "de", it, listOf("DE - $it")) }
        val i = ChannelIndex(
            e("Das Erste", "ZDF", "RTL", "RTLZWEI", "SAT.1", "SAT.1 GOLD", "ProSieben", "ProSieben MAXX", "Kabel Eins", "Kabel Eins Doku", "n-tv", "WELT",
                "Sky Cinema Action", "Sky Cinema Premiere", "SkyAtlantic", "Sky Sport 1", "Sky Sport 2", "Sky Sport Bundesliga", "Sky Sport Bundesliga 1",
                "Sky Documentaries", "NDR", "MDR", "WDR", "Crime+Investigation", "HISTORY", "DAZN 1", "DAZN 2", "SPORT1", "Eurosport 1", "zdf_neo") +
                EpgChannel("org-tr", "tr", "Kanal D", listOf("TR - Kanal D")),
        )
        fun f(n: String, land: String = "") = i.find(n, "", land).firstOrNull()?.channel?.id
        mapOf(
            "WOW: SKY CINEMA ACTION ᴴᴰ ◉" to "Sky Cinema Action", "WOW: SKY CINEMA PREMIEREN FHD" to "Sky Cinema Premiere",
            "WOW: SKY ATLANTIC ᴴᴰ ◉" to "SkyAtlantic", "DE: Das Erste Full HD" to "Das Erste", "|DE| ARD HD" to "Das Erste", "DE - RTL II SD" to "RTLZWEI",
            "RTL 2 HEVC" to "RTLZWEI", "PRO7 HD+" to "ProSieben", "ProSieben 1080p" to "ProSieben", "DE| PRO 7 MAXX UHD" to "ProSieben MAXX", "Kabel 1 FHD" to "Kabel Eins",
            "Kabel 1 Doku HD" to "Kabel Eins Doku", "SAT 1 HD RAW" to "SAT.1", "SAT1 GOLD" to "SAT.1 GOLD", "NTV HD" to "n-tv", "VIP: ZDF NEO 4K" to "zdf_neo",
            "SKY SPORT 2 [FHD] 50fps" to "Sky Sport 2", "SKY BUNDESLIGA 1 HD" to "Sky Sport Bundesliga 1", "NDR Hamburg HD" to "NDR", "MDR Sachsen-Anhalt" to "MDR",
            "GER: The History Channel HD" to "HISTORY", "CRIME & INVESTIGATION" to "Crime+Investigation", "DAZN 2 ᶠᴴᴰ" to "DAZN 2", "SPORT 1 HD" to "SPORT1",
            "RTL" to "RTL", "WELT (720p)" to "WELT", "Sky Documentary HD" to "Sky Documentaries",
        ).forEach { (n, want) -> assertEquals(n, want, f(n)) }
        listOf("Sky Sport 3 HD", "Sky Sport 11", "DAZN 3", "RTL Living", "SAT.1 emotions", "Eurosport 2", "Kino 1").forEach { assertNull(it, f(it)) }
        assertEquals("Kanal D", f("TR: KANAL D HD", "tr")); assertNull(f("UK: RTL", "uk"))
        assertEquals("tr", ChannelNames.country("Kanal D", "Türkei | Ulusal")); assertEquals("de", ChannelNames.country("DE: RTL", "")); assertEquals("", ChannelNames.country("WOW: SKY ONE", "WOW"))
        assertTrue(ChannelNames.isTimeshift("RTL +1")); assertFalse(ChannelNames.isTimeshift("RTL HD+"))
    }

    @Test fun guidesAreCompared() {
        val h = 3_600_000L
        val base = 500_000 * h
        fun l(vararg t: String, shift: Long = 0) = t.mapIndexed { i, x -> Program(base + i * h + shift, base + (i + 1) * h + shift, x, "") }
        val pub = l("Tagesschau", "Tatort: Der Fall", "Wetter", "Quiz", "Nachtmagazin")
        val m = EpgChannel("s", "de", "a", listOf("A"))
        fun go(own: List<Program>, sure: Boolean = true, pref: Boolean = false) = EpgMerge.merge(own, pub, m, sure, pref)
        assertEquals(EpgStatus.AGREE, go(l("Tagesschau", "Tatort", "Wetter")).status)
        assertEquals(pub.map { it.start }, go(l("Tagesschau", "Tatort", "Wetter")).programs.map { it.start })
        go(l("Tagesschau", "Tatort", "Wetter", "Quiz", shift = h)).let { assertEquals(EpgStatus.SHIFTED, it.status); assertEquals(-60, it.shiftMinutes); assertEquals(base, it.programs[0].start) }
        assertEquals(EpgStatus.FILLED, go(emptyList()).status)
        assertEquals(EpgStatus.FILLED, go(l("No information", "TimeShift 14", "-")).status)
        val other = l("Kochen", "Angeln", "Basteln", "Malen")
        go(other, pref = true).let { assertEquals(EpgStatus.CONFLICT, it.status); assertEquals("Tagesschau", it.programs[0].title) }
        assertEquals("Kochen", go(other, sure = false, pref = true).programs[0].title)
        assertEquals("Kochen", go(other).programs[0].title)
    }

    @Test fun guideSurvivesSaving() {
        val e = ChannelEpg(listOf(Program(1, 2, "Tür & Tor", "")), EpgStatus.SHIFTED, EpgChannel("s", "de", "X.de", listOf("X")), -60)
        val f = java.io.File.createTempFile("guide", ".bin")
        GuideCache.write(f, Guide(mapOf("a" to e, "b" to e, "c" to ChannelEpg(emptyList(), EpgStatus.NONE)), listOf(e.match!!), listOf("de")), "sig")
        val r = GuideCache.read(f)!!
        assertEquals("sig", r.signature); assertEquals(3, r.guide.total); assertEquals(2, r.guide.channelCount)
        assertSame(r.guide.entries["a"], r.guide.entries["b"])
        assertEquals("Tür & Tor", r.guide.entries["a"]!!.programs[0].title); assertEquals("X", r.guide.entries["a"]!!.match!!.title); assertEquals(-60, r.guide.entries["a"]!!.shiftMinutes)
        f.writeText("kaputt"); assertNull(GuideCache.read(f))
    }

    @Test fun newThingsAreFound() {
        fun ch(k: String, n: String) = Channel(k, n, "", "", "1", "", 1)
        val old = Library(channels = listOf(ch("L1", "A"), ch("L2", "B")), movies = listOf(Movie("M1", "F", "", "", "1")), series = listOf(Series("S1", "S", "", "", "1", added = 5), Series("S2", "T", "", "", "2", added = 5)))
        val new = Library(channels = listOf(ch("L1", "A"), ch("L9", "B"), ch("L3", "C"), ch("L4", "### X ###")), movies = emptyList(), series = listOf(Series("S1", "S", "", "", "1", added = 9), Series("S2", "T", "", "", "2", added = 5), Series("S3", "U", "", "", "3")))
        val c = compare(old, new)
        assertEquals(listOf("L3"), c.channels.map { it.key }); assertEquals(listOf("S3"), c.series.map { it.key }); assertEquals(listOf("S1"), c.extended.map { it.key }); assertEquals(1, c.removed)
        assertEquals(listOf("+1 Sender", "+1 Serie", "1 Serie mit neuen Folgen", "1 entfernt"), c.lines())
        assertTrue(compare(old, old).isEmpty)
        fun g(vararg t: String) = Guide(ChannelEpg(t.mapIndexed { i, x -> Program(i.toLong(), i + 1L, x, "") }, EpgStatus.OWN).let { mapOf("a" to it, "b" to it) })
        assertEquals(1, newPrograms(g("x", "y"), g("x", "y", "z"))); assertEquals(2, newPrograms(Guide(), g("x", "y")))
    }

    @Test fun libraryCacheIsIdentical() {
        val l = M3uParser.parse(StringReader(m3u))
        val f = java.io.File.createTempFile("lib", ".bin")
        LibraryCache.write(f, l)
        val r = LibraryCache.read(f)!!
        assertEquals(l.channels, r.channels); assertEquals(l.movies, r.movies); assertEquals(l.series, r.series); assertEquals(l.liveCategories, r.liveCategories); assertEquals(l.epgUrl, r.epgUrl)
        f.writeBytes(f.readBytes().copyOf(60)); assertNull(LibraryCache.read(f))
    }

    @Test fun appUpdates() {
        val sha = "a".repeat(64)
        fun j(code: Int, file: String = "Monoplay-2.0.apk", s: String = sha) =
            """{"versionCode":$code,"versionName":"2.0","file":"$file","sha256":"$s","size":5,"changes":[{"code":6,"name":"1.5","notes":["alt"]},{"code":9,"name":"2.0","notes":["neu"]}]}"""
        val u = Updater.parse(j(9), 7)!!
        assertEquals(listOf("2.0"), u.changes.map { it.name })
        assertNull(Updater.parse(j(7), 7)); assertNull(Updater.parse(j(9, "../x.apk"), 7)); assertNull(Updater.parse(j(9, "https://b/x.apk"), 7)); assertNull(Updater.parse(j(9, s = "1"), 7)); assertNull(Updater.parse("404: Not Found", 7))
    }

    @Test fun replay() {
        val l = XtreamParser.programTable("""{"epg_listings":[{"title":"VGFnZXNzY2hhdSDDvGJlcg==","description":"","start_timestamp":"200","stop_timestamp":"300"},{"title":"Klartext !","start_timestamp":100,"stop_timestamp":200},{"title":"eA==","start_timestamp":"5","stop_timestamp":"1"}]}""")
        assertEquals(listOf("Klartext !", "Tagesschau über"), l.map { it.title }); assertEquals(200_000L, l[1].start)
        assertTrue(XtreamParser.programTable("[]").isEmpty())
        val p = Playlist("a", "a", PlaylistType.XTREAM, "http://h", "u", "p"); val c = Channel("k", "n", "", "", "7", "", 1, archiveDays = 3)
        val u = Repository(java.io.File(".")).archiveUrls(p, AccountInfo(timezone = "Europe/London"), c, Program(1798830900000L, 1798830900000L + 5_400_000, "x", ""))
        assertEquals("http://h/timeshift/u/p/90/2027-01-01:19-15/7.ts", u[0]); assertEquals(3, u.size)
    }

    @Test fun liveWays() {
        val w = liveAttempts(true, "ts", true, null)
        assertEquals(listOf("ts", "ts", "m3u8", "ts-ua"), w.take(4).map { it.id })
        assertEquals("raw", liveAttempts(true, "ts", true, "raw")[0].id)
        assertTrue(liveAttempts(false, "ts", false, null).none { it.compatUa })
        val p = Playlist("a", "a", PlaylistType.XTREAM, "http://h", "u", "p")
        assertEquals("http://h/u/p/5", Repository(java.io.File(".")).url(p, Section.LIVE, "5", ""))
        val h = M3uParser.parse(StringReader("#EXTINF:-1,A\n#EXTHTTP:{\"User-Agent\":\"X 1\",\"Referer\":\"http://r\"}\nhttp://s/1\n#EXTINF:-1,B\nhttp://s/2|User-Agent=Foo%20Bar")).channels
        assertEquals("X 1", h[0].userAgent); assertEquals("http://r", h[0].referer); assertEquals("Foo Bar", h[1].userAgent)
    }

    @Test fun dividers() {
        fun ch(n: String) = Channel("k", n, "", "", "1", "", 1)
        assertTrue(ch("### WOW ENTERTAINMENT").isDivider); assertEquals("SPORT", ch("=== SPORT ===").dividerTitle)
        assertFalse(ch("|DE| Das Erste").isDivider); assertFalse(ch("WOW: SKY CRIME").isDivider)
    }

    @Test fun addresses() {
        assertEquals("http://a.b:80", Repository.cleanServer("a.b:80/"))
        assertEquals(Triple("http://a.b:80", "u", "p w"), Repository.xtreamFromLink("http://a.b:80/get.php?username=u&password=p%20w&type=m3u_plus"))
        assertNull(Repository.xtreamFromLink("http://a.b/list.m3u"))
    }
}
