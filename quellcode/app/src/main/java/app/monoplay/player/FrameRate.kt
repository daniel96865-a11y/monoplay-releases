package app.monoplay.player

import android.app.Activity
import android.os.Build
import android.view.Display
import kotlin.math.abs
import kotlin.math.roundToInt

private val RATES = floatArrayOf(24000 / 1001f, 24f, 25f, 30000 / 1001f, 30f, 50f, 60000 / 1001f, 60f)

/** Nächste übliche Bildrate, damit kleine Messfehler keine Rolle spielen. Ungewöhnliche Werte ergeben 0. */
fun usualRate(fps: Float): Float = RATES.minBy { abs(it - fps) }.takeIf { abs(it - fps) / it < 0.004f } ?: 0f

/** Misst die Bildrate aus den Zeiten der gezeigten Bilder, denn viele Dateien geben sie nicht an. */
class RateMeter {
    private val times = LongArray(97)
    private var n = 0
    private var fps = 0f

    fun reset() { n = 0; fps = 0f }

    /** Gibt die Bildrate einmal zurück, sobald sie feststeht, sonst 0. */
    fun add(timeUs: Long): Float {
        if (fps != 0f) return 0f
        // Nach einem Sprung von vorn messen.
        if (n > 0 && timeUs - times[n - 1] !in 1..500_000) n = 0
        times[n++] = timeUs
        if (n < times.size) return 0f
        val gaps = LongArray(n - 1) { times[it + 1] - times[it] }
        val usual = gaps.sorted()[gaps.size / 2]
        // Ausgelassene Bilder zählen mit, sonst fiele die Rate zu niedrig aus.
        val frames = gaps.sumOf { (it.toDouble() / usual).roundToInt().coerceAtLeast(1) }
        fps = usualRate(frames * 1_000_000f / (times[n - 1] - times[0]))
        n = 0
        return fps
    }
}

/** Wie weit der Bildschirmtakt von einem glatten Vielfachen der Bildrate entfernt ist. */
private fun off(hz: Float, fps: Float): Float {
    val times = (hz / fps).roundToInt()
    return if (times == 0) 1f else abs(hz / fps - times) / times
}

/** Der Takt aus [rates], in dem jedes Bild gleich lange steht, oder null, wenn der jetzige bleiben soll. */
fun bestRate(fps: Float, now: Float, rates: List<Float>): Float? {
    if (fps <= 0f) return null
    val fit = rates.filter { off(it, fps) < 0.002f }
    val least = fit.minOfOrNull { off(it, fps) } ?: return null
    if (off(now, fps) <= least + 0.0003f) return null
    val best = fit.filter { off(it, fps) <= least + 0.0003f }.sorted()
    // Unter 47 Hz wirkt die Bedienung zäh, das nur nehmen, wenn es nichts anderes gibt.
    return best.firstOrNull { it > 47f } ?: best.last()
}

/** Stellt den Bildschirm auf einen Takt, der zur Bildrate passt. Die Auflösung bleibt gleich. */
class ScreenRate(private val activity: Activity?) {
    @Suppress("DEPRECATION")
    private val display: Display? get() = if (Build.VERSION.SDK_INT >= 30) activity?.display else activity?.windowManager?.defaultDisplay

    val hz: Float get() = display?.refreshRate ?: 0f

    fun match(fps: Float) {
        val d = display ?: return
        val now = d.mode
        val same = d.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
        val rate = bestRate(fps, now.refreshRate, same.map { it.refreshRate }) ?: return
        want(same.first { it.refreshRate == rate }.modeId)
    }

    fun reset() = want(0)

    private fun want(mode: Int) {
        val w = activity?.window ?: return
        if (w.attributes.preferredDisplayModeId == mode) return
        w.attributes = w.attributes.apply { preferredDisplayModeId = mode }
    }
}
