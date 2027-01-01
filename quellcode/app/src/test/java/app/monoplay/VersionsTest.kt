package app.monoplay

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import app.monoplay.data.Series
import app.monoplay.data.Versions
import app.monoplay.player.missingDolbyVision
import org.junit.Assert.*
import org.junit.Test

class VersionsTest {
    private fun s(name: String) = Series(name, name, "", "", "")
    private fun others(name: String, vararg all: String) = Versions.others(s(name), (all.toList() + name).map(::s)).map { it.name }

    @Test fun findsVersionWithoutDolbyVision() = assertEquals(
        listOf("4K-DE - Frisco King (2026)", "DE - Frisco King (2026)", "Frisco King"),
        others(
            "4K-DE-DV - Frisco King (2026)",
            "Frisco King", "DE - Frisco King (2026)", "EN - Frisco King (2026)", "4K-DE - Frisco King (2026)", "DE - Frisco King (1999)",
            "DE - Frisco King Kong (2026)", "DE - Tulsa King (2022)", "Frisco King (2026) [Dolby Vision]",
        ),
    )

    @Test fun otherSpellings() {
        assertEquals(listOf("|DE| Die Brücke (2024) (4K)"), others("DE: Die Brucke (2024) 4K DV", "|DE| Die Brücke (2024) (4K)"))
        assertEquals(listOf("[MULTI] Dune"), others("4K-DE-DV - Dune (2021)", "[MULTI] Dune"))
    }

    @Test fun titleWordsAreKept() {
        assertEquals("it", Versions.read("IT (2017)").title)
        assertEquals("mission impossible", Versions.read("DE - Mission: Impossible (1996)").title)
        assertEquals("alien romulus", Versions.read("Alien: Romulus").title)
        assertEquals("1917", Versions.read("4K-DE - 1917 (2019)").title)
        assertEquals(emptyList<String>(), others("4K-DE-DV - Dune (2021)", "DE - Dune: Part Two (2024)", "DE - Dune (1984)"))
    }

    private fun tracks(mime: String, codecs: String?, support: Int) = Tracks(
        listOf(Tracks.Group(TrackGroup("v", Format.Builder().setSampleMimeType(mime).setCodecs(codecs).build()), false, intArrayOf(support), booleanArrayOf(false))),
    )

    @Test fun onlyMissingDolbyVisionCounts() {
        assertEquals("dvhe.05.06", missingDolbyVision(tracks(MimeTypes.VIDEO_DOLBY_VISION, "dvhe.05.06", C.FORMAT_UNSUPPORTED_SUBTYPE)))
        assertNull(missingDolbyVision(tracks(MimeTypes.VIDEO_DOLBY_VISION, "dvhe.08.06", C.FORMAT_HANDLED)))
        assertNull(missingDolbyVision(tracks(MimeTypes.VIDEO_DOLBY_VISION, "dvhe.08.06", C.FORMAT_EXCEEDS_CAPABILITIES)))
        assertNull(missingDolbyVision(tracks(MimeTypes.VIDEO_H265, null, C.FORMAT_UNSUPPORTED_SUBTYPE)))
        assertNull(missingDolbyVision(Tracks.EMPTY))
    }
}
