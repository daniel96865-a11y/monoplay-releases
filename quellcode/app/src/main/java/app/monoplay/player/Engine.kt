package app.monoplay.player

import android.content.Context
import android.graphics.Color
import android.os.Handler
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import app.monoplay.data.Decoder
import app.monoplay.data.Http
import app.monoplay.data.Mode
import app.monoplay.data.Prefs
import app.monoplay.data.Resize
import app.monoplay.data.SubtitleStyle
import java.util.Locale

/** Baut den Player nach den Einstellungen auf und kapselt alles, was direkt mit Media3 zu tun hat. */
class Engine(context: Context, private val prefs: Prefs, live: Boolean) {
    private val http = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(8_000)
        .setReadTimeoutMs(15_000)
    private val data = DefaultDataSource.Factory(context, http)
    private val tsFlags =
        DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
    private val extractors = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true).setTsExtractorFlags(tsFlags)
    // Bei Live schnell aufgeben, damit sofort der nächste Weg versucht wird.
    private val policy = DefaultLoadErrorHandlingPolicy(if (live) 1 else 4)
    private val auto = DefaultMediaSourceFactory(data, extractors).setLoadErrorHandlingPolicy(policy)
    private val hls = HlsMediaSource.Factory(data).setExtractorFactory(DefaultHlsExtractorFactory(tsFlags, true)).setLoadErrorHandlingPolicy(policy)
    private val progressive = ProgressiveMediaSource.Factory(data, extractors).setLoadErrorHandlingPolicy(policy)

    private val selector = DefaultTrackSelector(context).apply {
        setParameters(
            buildUponParameters()
                .setTunnelingEnabled(prefs.tunneling)
                .setPreferredAudioLanguage(prefs.audioLang.ifEmpty { null })
                .setPreferredTextLanguage(prefs.subtitleLang.ifEmpty { null })
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, prefs.subtitleLang.isEmpty()),
        )
    }

    private var dolby: DolbyRenderer? = null
    /** Was die App bei Dolby Vision gerade selbst umrechnet, sonst leer. */
    val dolbyNote: String get() = dolby?.note.orEmpty()

    val player: ExoPlayer = run {
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildVideoRenderers(
                context: Context, extensionRendererMode: Int, mediaCodecSelector: MediaCodecSelector, enableDecoderFallback: Boolean,
                eventHandler: Handler, eventListener: VideoRendererEventListener, allowedVideoJoiningTimeMs: Long, out: ArrayList<Renderer>,
            ) {
                val listener = FirstFrameListener(eventListener) { dolby?.shownOn(it) ?: it }
                out += DolbyRenderer(
                    MediaCodecVideoRenderer.Builder(context).setCodecAdapterFactory(codecAdapterFactory).setMediaCodecSelector(mediaCodecSelector)
                        .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs).setEnableDecoderFallback(enableDecoderFallback)
                        .setEventHandler(eventHandler).setEventListener(listener).setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY),
                ).also { dolby = it }
            }
        }.setEnableDecoderFallback(true)
            // Gerätedecoder zuerst, FFmpeg springt für Dolby, DTS und MP2 ein.
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        if (prefs.decoder == Decoder.SOFTWARE) renderers.setMediaCodecSelector { mime, secure, tunneling ->
            MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling).sortedBy { if (it.softwareOnly) 0 else 1 }
        }
        val b = prefs.buffer
        val load = DefaultLoadControl.Builder()
            .setBufferDurationsMs(b.minMs, b.maxMs, if (live) b.startMs else b.startMs + 700, b.startMs * 2 + 500)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(auto)
            .setTrackSelector(selector)
            .setLoadControl(load)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }

    fun load(url: String, startMs: Long, mode: Mode, userAgent: String, referer: String) {
        http.setUserAgent(userAgent.ifBlank { prefs.userAgent.ifBlank { Http.DEFAULT_UA } })
        http.setDefaultRequestProperties(if (referer.isBlank()) emptyMap() else mapOf("Referer" to referer))
        val path = url.substringBefore('?').lowercase()
        val mime = when {
            mode == Mode.PROGRESSIVE -> null
            path.endsWith(".m3u8") || mode == Mode.HLS -> MimeTypes.APPLICATION_M3U8
            path.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
            else -> null
        }
        val item = MediaItem.Builder().setUri(url).setMimeType(mime).build()
        val source = when {
            mode == Mode.PROGRESSIVE -> progressive.createMediaSource(item)
            mime == MimeTypes.APPLICATION_M3U8 -> hls.createMediaSource(item)
            else -> auto.createMediaSource(item)
        }
        if (startMs > 0) player.setMediaSource(source, startMs) else player.setMediaSource(source)
        player.prepare()
        player.playWhenReady = true
    }

    fun release() = player.release()

    fun style(view: PlayerView, resize: Resize) {
        view.resizeMode = when (resize) {
            Resize.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            Resize.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            Resize.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        }
        val box = prefs.subtitleStyle == SubtitleStyle.BOX
        view.subtitleView?.apply {
            setApplyEmbeddedStyles(false)
            setFractionalTextSize(prefs.subtitleSize.fraction)
            setStyle(
                CaptionStyleCompat(
                    if (prefs.subtitleStyle == SubtitleStyle.YELLOW) Color.YELLOW else Color.WHITE,
                    if (box) 0xCC000000.toInt() else Color.TRANSPARENT, Color.TRANSPARENT,
                    if (box) CaptionStyleCompat.EDGE_TYPE_NONE else CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, null,
                ),
            )
        }
    }
}

class TrackOption(val label: String, val selected: Boolean, val lang: String?, val apply: () -> Unit)

fun trackOptions(player: Player, tracks: Tracks, type: Int): List<TrackOption> {
    val disabled = type in player.trackSelectionParameters.disabledTrackTypes
    val out = ArrayList<TrackOption>()
    val overridden = player.trackSelectionParameters.overrides.values.any { it.type == type }
    if (type == C.TRACK_TYPE_TEXT) out += TrackOption("Aus", disabled, "") {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, true).build()
    }
    if (type == C.TRACK_TYPE_VIDEO) out += TrackOption("Automatisch", !overridden, null) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(type).build()
    }
    tracks.groups.filter { it.type == type }.forEach { g ->
        for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            val sel = !disabled && g.isTrackSelected(i) && (type != C.TRACK_TYPE_VIDEO || overridden)
            out += TrackOption(label(g.getTrackFormat(i), type, out.size + 1), sel, g.getTrackFormat(i).language?.takeIf { it != "und" }) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(type, false)
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
            }
        }
    }
    return out
}

/** Kennung der Dolby-Vision-Spur, wenn das Gerät keine der Bildspuren abspielen kann, sonst null. */
fun missingDolbyVision(t: Tracks): String? {
    val video = t.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
    // Was das Gerät nur vielleicht überfordert, versucht der Player trotzdem. Das zählt hier nicht als fehlend.
    if (video.any { it.isSupported(true) }) return null
    return video.map { it.getTrackFormat(0) }.firstOrNull { it.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION }?.let { it.codecs.orEmpty() }
}

private fun label(f: Format, type: Int, n: Int): String {
    if (type == C.TRACK_TYPE_VIDEO) return buildString {
        append(if (f.height > 0) "${f.height}p" else "Spur $n")
        if (f.frameRate > 30) append(" ${Math.round(f.frameRate)} fps")
        if (f.bitrate > 0) append(", %.1f Mbit/s".format(f.bitrate / 1_000_000f))
    }
    val lang = f.language?.takeIf { it != "und" }?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.GERMAN) }
    val ch = when (f.channelCount) { 1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> null }
    return listOfNotNull(lang, f.label, ch).distinct().joinToString(", ").ifEmpty { "Spur $n" }
}

fun explain(e: PlaybackException): String = when (e.errorCode) {
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Der Server ist nicht erreichbar."
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "Der Server lehnt diesen Stream ab. Vielleicht ist er offline oder es laufen zu viele Verbindungen."
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "Dieser Stream existiert nicht mehr."
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
        "Dein Gerät kann dieses Format nicht abspielen. Versuche in den Einstellungen den Software-Dekoder oder einen externen Player."
    else -> "Dieser Stream lässt sich nicht abspielen. (${e.errorCodeName})"
}
