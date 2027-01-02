package app.monoplay

import app.monoplay.player.RateMeter
import app.monoplay.player.bestRate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameRateTest {
    private val film = 24000 / 1001f

    private fun measure(fps: Double, skip: Set<Int> = emptySet()): Float {
        val m = RateMeter()
        // Zeiten auf ganze Millisekunden gerundet, wie in MKV-Dateien.
        for (i in 0 until 300) if (i !in skip) m.add(Math.round(i * 1000 / fps) * 1000).let { if (it != 0f) return it }
        return 0f
    }

    @Test fun measuresRoundedTimes() {
        assertEquals(25f, measure(25.0), 0.001f)
        assertEquals(50f, measure(50.0), 0.001f)
        assertEquals(film, measure(24000 / 1001.0), 0.001f)
        assertEquals(0f, measure(17.0), 0f)
    }

    @Test fun droppedFramesDoNotLowerTheRate() = assertEquals(25f, measure(25.0, setOf(10, 11, 40, 77)), 0.001f)

    @Test fun startsOverAfterSeek() {
        val m = RateMeter()
        for (i in 0 until 50) m.add(i * 40_000L)
        var r = 0f
        for (i in 0 until 97) r = maxOf(r, m.add(900_000_000L + i * 20_000L))
        assertEquals(50f, r, 0.001f)
    }

    @Test fun picksFittingScreenRate() {
        val tv = listOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f)
        assertEquals(50f, bestRate(25f, 60f, tv)!!, 0f)
        assertEquals(23.976f, bestRate(film, 60f, tv)!!, 0f)
        assertEquals(59.94f, bestRate(30000 / 1001f, 50f, tv)!!, 0f)
        assertNull(bestRate(25f, 50f, tv))
        val phone = listOf(60f, 90f, 120f)
        assertEquals(120f, bestRate(film, 60f, phone)!!, 0f)
        assertNull(bestRate(25f, 60f, phone)) // Kein Takt passt, dann nichts umstellen.
        assertNull(bestRate(film, 120f, phone))
        assertNull(bestRate(0f, 60f, tv))
    }
}
