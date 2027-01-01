package app.monoplay.player

/**
 * Umrechnungsdaten eines Dolby-Vision-Bilds (Profil 5), fertig für den Shader.
 * Aufbau und Rechenweg folgen den offenen Projekten libdovi und libplacebo.
 */
class DolbyFrame(
    /** Je Kanal 8 innere Grenzen, unbenutzte sind sehr groß. */
    val pivots: FloatArray,
    /** Je Kanal kleinster und größter erlaubter Wert. */
    val limits: FloatArray,
    /** Je Kanal 8 Abschnitte: Polynom (a, b, c, 0) oder MMR (Konstante, 0, 0, Ordnung). */
    val coeffs: FloatArray,
    /** Je Kanal 8 Abschnitte mit 3 Ordnungen zu 7 Werten, als 6 vec4 (xyz_, wxyz je Ordnung). */
    val mmr: FloatArray,
    /** Spaltenweise wie in OpenGL. */
    val toLms: FloatArray,
    val offset: FloatArray,
    val toRgb: FloatArray,
    /** Hellste Stelle der Szene als PQ-Wert 0..1. */
    val maxPq: Float,
    val newScene: Boolean,
) {
    companion object {
        const val PIECES = 8
        const val CODED_MAX = 1023f

        /** Übliche Werte von Profil 5, falls einem Bild die Daten fehlen. */
        val DEFAULT: DolbyFrame by lazy {
            val c = FloatArray(3 * PIECES * 4)
            for (i in 0 until 3) c[i * PIECES * 4 + 1] = 1f
            DolbyFrame(
                FloatArray(3 * PIECES) { 1e9f }, floatArrayOf(0f, 1f, 0f, 1f, 0f, 1f), c, FloatArray(3 * PIECES * 24),
                DolbyRpuParser.lms(intArrayOf(8192, 799, 1681, 8192, -933, 1091, 8192, 267, -5545)), floatArrayOf(0f, 0.5f, 0.5f),
                DolbyRpuParser.rgb(intArrayOf(17081, -349, -349, -349, 17081, -349, -349, -349, 17081)), 0.751f, true,
            )
        }
    }
}

/** Liest die Zusatzdaten (RPU) aus den Videodaten. Merkt sich Werte, auf die sich spätere Bilder beziehen. */
class DolbyRpuParser {
    private class Curves(val pivots: FloatArray, val limits: FloatArray, val coeffs: FloatArray, val mmr: FloatArray)
    private class Matrices(val toLms: FloatArray, val offset: FloatArray, val toRgb: FloatArray, val maxPq: Float)

    private var curves: Curves? = null
    private var matrices: Matrices? = null

    /** [nal] ab dem NAL-Kopf, also 7C 01 19 ... Liefert null, wenn die Daten beschädigt oder unbekannt sind. */
    fun parse(nal: ByteArray, from: Int = 0, to: Int = nal.size): DolbyFrame? = try { read(unescape(nal, from + 2, to)) } catch (e: RuntimeException) { null }

    private fun read(d: ByteArray): DolbyFrame? {
        var end = d.size
        while (end > 0 && d[end - 1] == 0.toByte()) end--
        if (end < 7 || d[0] != 25.toByte() || d[end - 1] != 0x80.toByte()) return null
        val sum = (0 until 4).fold(0) { a, i -> (a shl 8) or (d[end - 5 + i].toInt() and 255) }
        if (crc(d, 1, end - 5) != sum) return null

        val b = Bits(d, 8, (end - 5) * 8)
        if (b.bits(6) != 2) return null
        val format = b.bits(11)
        b.bits(8)
        if (b.bits(1) == 0) return null
        b.bits(1)
        val isFloat = b.bits(2)
        val denom = if (isFloat == 0) b.ue() else 32
        b.bits(3)
        var depth = 10
        var residual = false
        var compressed = false
        if (format and 0x700 == 0) {
            depth = b.ue() + 8
            b.ue(); b.ue(); b.bits(1)
            compressed = b.bits(3) == 1
            b.bits(1)
            residual = b.bits(1) == 0
        }
        val hasMatrices = b.bits(1) == 1
        val reuse = b.bits(1) == 1
        if (reuse) b.ue() else curves = curves(b, isFloat != 0, denom, depth, residual && format and 0x700 == 0)
        var scene = false
        var level1 = -1f
        if (hasMatrices) {
            b.ue(); b.ue()
            scene = b.ue() == 1
            if (!compressed) matrices = matrices(b)
            level1 = level1(b)
        }
        val c = curves ?: return null
        val m = matrices ?: return null
        return DolbyFrame(c.pivots, c.limits, c.coeffs, c.mmr, m.toLms, m.offset, m.toRgb, if (level1 > 0) level1 else m.maxPq, scene)
    }

    private fun curves(b: Bits, isFloat: Boolean, denom: Int, depth: Int, residual: Boolean): Curves {
        val max = ((1 shl depth) - 1).toFloat()
        fun signed(): Float =
            if (isFloat) Float.fromBits(b.bits(32)) else (b.se() + b.bits(denom).toLong().and(0xffffffffL).toDouble() / (1L shl denom)).toFloat()

        val n = DolbyFrame.PIECES
        val pivots = FloatArray(3 * n) { 1e9f }
        val limits = FloatArray(6)
        val coeffs = FloatArray(3 * n * 4)
        val mmr = FloatArray(3 * n * 24)
        b.ue(); b.ue(); b.ue()
        val pieces = IntArray(3)
        for (c in 0 until 3) {
            val count = b.ue() + 2
            require(count in 2..n + 1)
            pieces[c] = count - 1
            var at = 0
            for (i in 0 until count) {
                at += b.bits(depth) // Jede Grenze steht als Abstand zur vorigen.
                val v = at / max
                when (i) { 0 -> limits[c * 2] = v; count - 1 -> limits[c * 2 + 1] = v; else -> pivots[c * n + i - 1] = v }
            }
        }
        if (residual) { b.bits(3); b.bits(depth); b.bits(depth) }
        b.ue(); b.ue()
        for (c in 0 until 3) for (i in 0 until pieces[c]) {
            val at = (c * n + i) * 4
            when (b.ue()) {
                0 -> {
                    val order = b.ue() + 1
                    require(order <= 2)
                    require(order != 1 || b.bits(1) == 0) // Lineare Zwischenwerte kommen in der Praxis nicht vor.
                    for (k in 0..order) coeffs[at + k] = signed()
                }
                1 -> {
                    val order = b.bits(2) + 1
                    require(order <= 3)
                    coeffs[at] = signed()
                    coeffs[at + 3] = order.toFloat()
                    for (o in 0 until order) for (k in 0 until 7) mmr[(c * n + i) * 24 + o * 8 + if (k < 3) k else k + 1] = signed()
                }
                else -> error("Unbekannte Kurve")
            }
        }
        return Curves(pivots, limits, coeffs, mmr)
    }

    private fun matrices(b: Bits): Matrices {
        val toLms = lms(IntArray(9) { b.bits(16).toShort().toInt() })
        val offset = FloatArray(3) { ((b.bits(32).toLong() and 0xffffffffL) / (1L shl 28).toDouble()).toFloat() }
        val toRgb = rgb(IntArray(9) { b.bits(16).toShort().toInt() })
        b.bits(32); b.bits(16); b.bits(32); b.bits(11)
        b.bits(12)
        val max = b.bits(12) / 4095f
        b.bits(10)
        return Matrices(toLms, offset, toRgb, max)
    }

    /** Helligkeit der Szene. Fehlt sie, gilt die des Studiomonitors. */
    private fun level1(b: Bits): Float {
        val blocks = b.ue()
        b.align()
        for (i in 0 until blocks) {
            val length = b.ue()
            val level = b.bits(8)
            val end = b.at + length * 8
            if (level == 1) { b.bits(12); return b.bits(12) / 4095f }
            b.at = end
        }
        return -1f
    }

    private class Bits(private val d: ByteArray, var at: Int, private val end: Int) {
        fun bits(n: Int): Int {
            require(at + n <= end)
            var v = 0
            for (i in 0 until n) { v = (v shl 1) or ((d[at shr 3].toInt() shr (7 - (at and 7))) and 1); at++ }
            return v
        }
        fun ue(): Int {
            var zeros = 0
            while (bits(1) == 0) zeros++
            require(zeros < 31)
            return (1 shl zeros) - 1 + bits(zeros)
        }
        fun se(): Int = ue().let { if (it and 1 == 1) (it + 1) / 2 else -(it / 2) }
        fun align() { at = (at + 7) and 7.inv() }
    }

    companion object {
        private val table = IntArray(256) { i -> var c = i shl 24; repeat(8) { c = if (c < 0) (c shl 1) xor 0x04C11DB7 else c shl 1 }; c }
        private fun crc(d: ByteArray, from: Int, to: Int): Int {
            var c = -1
            for (i in from until to) c = (c shl 8) xor table[(c ushr 24) xor (d[i].toInt() and 255)]
            return c
        }

        private fun unescape(d: ByteArray, from: Int, to: Int): ByteArray {
            val out = ByteArray(to - from)
            var n = 0
            var zeros = 0
            for (i in from until to) {
                val v = d[i]
                if (zeros >= 2 && v == 3.toByte()) { zeros = 0; continue }
                zeros = if (v == 0.toByte()) zeros + 1 else 0
                out[n++] = v
            }
            return out.copyOf(n)
        }

        /** Sucht die Zusatzdaten in einem Bild. Sie stehen ganz hinten, daher von dort. Liefert Anfang und Ende oder null. */
        fun find(d: ByteArray, size: Int): IntArray? {
            var end = size
            var i = size - 4
            while (i >= 0) {
                if (d[i] == 0.toByte() && d[i + 1] == 0.toByte() && d[i + 2] == 1.toByte()) {
                    if ((d[i + 3].toInt() and 0x7E) shr 1 == 62) return intArrayOf(i + 3, end)
                    end = i
                }
                i--
            }
            return null
        }

        private fun columns(m: FloatArray) = FloatArray(9) { m[it % 3 * 3 + it / 3] }
        internal fun lms(raw: IntArray) = columns(FloatArray(9) { raw[it] / 8192f })

        // Umkehrung der festen Dolby-Matrix von BT.2020 nach LMS.
        private val fixed = floatArrayOf(
            3.06441879f, -2.16597676f, 0.10155818f, -0.65612108f, 1.78554118f, -0.12943749f, 0.01736321f, -0.04725154f, 1.03004253f,
        )
        internal fun rgb(raw: IntArray) = columns(FloatArray(9) { i -> (0 until 3).sumOf { k -> (fixed[i / 3 * 3 + k] * raw[k * 3 + i % 3] / 16384f).toDouble() }.toFloat() })
    }
}
