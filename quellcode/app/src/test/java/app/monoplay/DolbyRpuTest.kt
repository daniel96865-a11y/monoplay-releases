package app.monoplay

import app.monoplay.player.DolbyFrame
import app.monoplay.player.DolbyRpuParser
import org.junit.Assert.*
import org.junit.Test

/** Die Beispieldaten stammen aus der offenen Bibliothek libdovi 3.5. */
class DolbyRpuTest {
    private fun bytes(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private val plain = bytes(
        "7c01190809004061b6506f003ff801ffc00fffd0000008000006800000400000340000030200000301c80000c7c1a448003f16c110c8000042fa95c0" +
        "000003000200000300020000030010ae7fa8ffa8ffa8d0ae7fa8ffa8ffa8d0ae7fffc000000300000300000300190803e0385440300803ddc2bc0080" +
        "500000030000030000030120c07d0000200000030005301c004004000209007fc000450b010000030057413d0f80",
    )
    private val curves = bytes(
        "7c01190809004061b6506ec004b12c69e007ff003ffea051ebbccccce19999a9fd70a44199999fc28f6a83d70af9999a8147ae53fd70a4fe56042035" +
        "3f8fd8106400000427efa3fcac0906a7f109fbe8ff2b0241a9fc3f958110353f8fd810640000040d4fe3f604190000030109fbe8ff2b0241a9fc3f95" +
        "81098147ae7f958120d4fe3f2b02206a7f1fb020c80000084fdf47ec08320000030213f7d1fe56048353f87f2b02206a7f39000018f834890007e2d8" +
        "22190000085f52b800000300004000000300400000030215cff51ff51ff51a15cff51ff51ff51a15cffff8000003000003000003000321007c070a88" +
        "300803ddc2bc0080500000030000030000030120c07d0000200000030005301c004004000209007fc000450b01000003009464ab9180",
    )

    private fun near(a: FloatArray, b: FloatArray, e: Float = 1e-5f) = assertArrayEquals(a, b, e)

    @Test fun plainFrameMatchesDefault() {
        val f = DolbyRpuParser().parse(plain)!!
        val d = DolbyFrame.DEFAULT
        near(d.toLms, f.toLms); near(d.toRgb, f.toRgb); near(d.offset, f.offset)
        near(d.coeffs, f.coeffs); near(d.limits, f.limits)
        assertEquals(3000 / 4095f, f.maxPq, 1e-6f)
    }

    @Test fun curvesAreRead() {
        val f = DolbyRpuParser().parse(curves)!!
        near(floatArrayOf(300 / 1023f, 600 / 1023f), f.pivots.copyOfRange(0, 2))
        near(floatArrayOf(0f, 1f, 0f, 1f, 0f, 1f), f.limits)
        near(floatArrayOf(0.01f, 0.9f, 0.05f, 0f, -0.02f, 1.05f, -0.03f, 0f, 0.03f, 0.95f, 0.01f, 0f), f.coeffs.copyOfRange(0, 12))
        near(floatArrayOf(-0.01f, 0f, 0f, 3f), f.coeffs.copyOfRange(32, 36))
        near(floatArrayOf(0.01f, 0f, 0f, 2f), f.coeffs.copyOfRange(64, 68))
        // Erste Ordnung des ersten Farbkanals: 1 beim eigenen Wert plus kleine Anteile der anderen.
        val m = FloatArray(7) { j -> (if (j == 1) 1f else 0f) + 0.013f * ((j * 3 + 1) % 7 - 3) }
        near(floatArrayOf(m[0], m[1], m[2], 0f, m[3], m[4], m[5], m[6]), f.mmr.copyOfRange(8 * 24, 8 * 24 + 8))
    }

    @Test fun foundBehindThePicture() {
        val sc = bytes("00000001")
        val frame = sc + bytes("2601aabbcc") + bytes("000001") + bytes("4001aa") + sc + plain
        val at = DolbyRpuParser.find(frame, frame.size)!!
        assertEquals(frame.size - plain.size, at[0]); assertEquals(frame.size, at[1])
        assertNotNull(DolbyRpuParser().parse(frame, at[0], at[1]))
        // Auch wenn danach noch etwas kommt.
        val more = frame + bytes("000001") + bytes("7e01ff")
        assertNotNull(DolbyRpuParser.find(more, more.size)!!.let { DolbyRpuParser().parse(more, it[0], it[1]) })
        assertNull(DolbyRpuParser.find(sc + bytes("2601aabbcc"), 9))
    }

    @Test fun damagedDataIsRefused() {
        val bad = curves.clone().also { it[40] = (it[40] + 1).toByte() }
        assertNull(DolbyRpuParser().parse(bad))
        for (n in 0..curves.size step 7) assertNull(DolbyRpuParser().parse(curves.copyOf(n).also { if (n == curves.size) it[9]++ }))
    }
}
