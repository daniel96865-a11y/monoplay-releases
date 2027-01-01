package app.monoplay.player

import android.view.Surface
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.VideoSize
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener

/** Dolby-Vision-Profil aus der Kennung, z. B. 5 bei "dvhe.05.06", sonst 0. */
fun dolbyProfile(f: Format): Int =
    if (f.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION) 0 else f.codecs?.split('.')?.getOrNull(1)?.toIntOrNull() ?: 0

/**
 * Spielt Dolby Vision auch ohne passenden Dekoder ab: Im Video steckt normales HEVC.
 * Profil 7 hat dort ein gewöhnliches HDR-Bild. Bei Profil 5 müssen die Farben umgerechnet werden, siehe [DolbyScreen].
 */
class DolbyRenderer(builder: Builder) : MediaCodecVideoRenderer(builder) {
    private var screen: DolbyScreen? = null
    @Volatile private var output: Any? = null
    private val parser = DolbyRpuParser()
    private val frames = HashMap<Long, DolbyFrame>()
    private var bytes = ByteArray(0)

    /** Der Player erwartet die Meldung zum ersten Bild für seine eigene Fläche, sonst bleibt der Vorhang davor zu. */
    fun shownOn(surface: Any): Any = if (surface === input) output ?: surface else surface
    @Volatile private var input: Surface? = null

    /** Für die Anzeige unter Optionen. */
    @Volatile var note = ""
        private set
    private var read = 0
    private var total = 0

    private fun replaced(s: MediaCodecSelector, f: Format): Format? {
        val profile = dolbyProfile(f)
        if (profile != 5 && profile != 7) return null
        if (s.getDecoderInfos(MimeTypes.VIDEO_DOLBY_VISION, false, false).any { it.isFormatSupported(f) }) return null
        if (profile == 5 && !DolbyScreen.possible) return null
        return f.buildUpon().setSampleMimeType(MimeTypes.VIDEO_H265).setCodecs(null)
            .setInitializationData(f.initializationData.take(1)) // Dahinter stehen nur Angaben für Dolby-Dekoder.
            .apply { if (profile == 5) setColorInfo(null) }.build()
    }

    override fun supportsFormat(mediaCodecSelector: MediaCodecSelector, format: Format): Int =
        super.supportsFormat(mediaCodecSelector, replaced(mediaCodecSelector, format) ?: format)

    override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? {
        val from = checkNotNull(formatHolder.format)
        val to = replaced(MediaCodecSelector.DEFAULT, from)
        val convert = to != null && dolbyProfile(from) == 5
        if (to != null) formatHolder.format = to
        note = if (to == null) "" else "Dolby Vision ${dolbyProfile(from)}"
        read = 0; total = 0
        if (convert && screen == null) {
            screen = DolbyScreen.create()
            input = screen?.input
            route()
        } else if (!convert && screen != null) {
            val old = screen
            screen = null
            old?.show(null)
            super.handleMessage(Renderer.MSG_SET_VIDEO_OUTPUT, output)
            old?.release()
        }
        return super.onInputFormatChanged(formatHolder)
    }

    private fun route() {
        val s = screen ?: return
        // Erst die Fläche vom Dekoder lösen, denn zwei Zeichner gleichzeitig erlaubt Android nicht.
        super.handleMessage(Renderer.MSG_SET_VIDEO_OUTPUT, s.input)
        s.show(output as? Surface)
    }

    override fun handleMessage(messageType: Int, message: Any?) {
        if (messageType != Renderer.MSG_SET_VIDEO_OUTPUT) { super.handleMessage(messageType, message); return }
        output = message
        val s = screen
        if (s == null) super.handleMessage(messageType, message) else s.show(message as? Surface)
    }

    override fun onQueueInputBuffer(buffer: DecoderInputBuffer) {
        val data = buffer.data
        if (screen != null && data != null) {
            val view = data.duplicate()
            val n = view.remaining()
            if (bytes.size < n) bytes = ByteArray(n + n / 2)
            view.get(bytes, 0, n)
            val f = DolbyRpuParser.find(bytes, n)?.let { parser.parse(bytes, it[0], it[1]) }
            total++
            if (f != null) { read++; frames[buffer.timeUs - outputStreamOffsetUs] = f }
            if (total % 24 == 1) note = "Dolby Vision 5, Farbdaten bei $read von $total Bildern"
            if (frames.size > 200) frames.clear()
        }
        super.onQueueInputBuffer(buffer)
    }

    override fun renderOutputBufferV21(codec: MediaCodecAdapter, index: Int, presentationTimeUs: Long, releaseTimeNs: Long) {
        screen?.let { s -> frames.remove(presentationTimeUs)?.let { s.announce(releaseTimeNs, it) } }
        super.renderOutputBufferV21(codec, index, presentationTimeUs, releaseTimeNs)
    }

    override fun onPositionReset(positionUs: Long, joining: Boolean) {
        frames.clear()
        super.onPositionReset(positionUs, joining)
    }

    override fun onRelease() {
        super.onRelease()
        screen?.release()
        screen = null
    }
}

/** Gibt alles weiter und setzt beim ersten Bild die Fläche ein, die der Player kennt. */
class FirstFrameListener(private val to: VideoRendererEventListener, private val known: (Any) -> Any) : VideoRendererEventListener {
    // Einzeln, weil Kotlins "by" die Java-Methoden mit Vorgabe nicht weiterleitet.
    override fun onRenderedFirstFrame(output: Any, renderTimeMs: Long) = to.onRenderedFirstFrame(known(output), renderTimeMs)
    override fun onVideoEnabled(counters: DecoderCounters) = to.onVideoEnabled(counters)
    override fun onVideoDecoderInitialized(decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) =
        to.onVideoDecoderInitialized(decoderName, initializedTimestampMs, initializationDurationMs)
    override fun onVideoInputFormatChanged(format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) =
        to.onVideoInputFormatChanged(format, decoderReuseEvaluation)
    override fun onDroppedFrames(count: Int, elapsedMs: Long) = to.onDroppedFrames(count, elapsedMs)
    override fun onVideoFrameProcessingOffset(totalProcessingOffsetUs: Long, frameCount: Int) = to.onVideoFrameProcessingOffset(totalProcessingOffsetUs, frameCount)
    override fun onVideoSizeChanged(videoSize: VideoSize) = to.onVideoSizeChanged(videoSize)
    override fun onVideoDecoderReleased(decoderName: String) = to.onVideoDecoderReleased(decoderName)
    override fun onVideoDisabled(counters: DecoderCounters) = to.onVideoDisabled(counters)
    override fun onVideoCodecError(videoCodecError: Exception) = to.onVideoCodecError(videoCodecError)
}
