package app.monoplay.player

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.ui.PlayerView
import app.monoplay.*
import app.monoplay.data.*
import app.monoplay.ui.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun Context.activity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

private fun launchExternal(ctx: Context, vm: AppViewModel, url: String): Boolean = try {
    ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(url), "video/*"))
    true
} catch (e: ActivityNotFoundException) {
    vm.toast("Keine passende Player-App gefunden. Installiere zum Beispiel VLC.")
    false
}

/** Übergibt an eine andere App, wenn das so eingestellt ist. */
@Composable
fun PlayerHost(vm: AppViewModel, request: PlayRequest) {
    val ctx = LocalContext.current
    if (!vm.prefs.externalPlayer) { key(request) { PlayerScreen(vm, request) }; return }
    LaunchedEffect(request) {
        val url = when (request) {
            is PlayRequest.Live -> vm.streamUrl(Section.LIVE, request.channels[request.index].source).also { vm.channelWatched(request.channels[request.index]) }
            is PlayRequest.Vod -> request.items[request.index].let { it.directUrl.ifEmpty { vm.streamUrl(it.section, it.source) } }
        }
        launchExternal(ctx, vm, url)
        vm.closePlayer()
    }
}

private enum class Side { NONE, CHANNELS, TRACKS, MORE, REPLAY }

@Composable
private fun PlayerScreen(vm: AppViewModel, request: PlayRequest) {
    val ctx = LocalContext.current
    val prefs = vm.prefs
    val ui = LocalUi.current
    val scope = rememberCoroutineScope()
    val engine = remember { Engine(ctx, prefs, request is PlayRequest.Live) }
    val player = engine.player

    val channels = (request as? PlayRequest.Live)?.channels
    val items = (request as? PlayRequest.Vod)?.items
    val live = channels != null
    val count = channels?.size ?: items!!.size

    var index by remember { mutableIntStateOf(request.index) }
    // Auf dem Fernseher zeigt Live-TV beim Umschalten nur ein Infobanner ohne Fokus, damit Hoch/Runter weiter zappt.
    var controls by remember { mutableStateOf(!(ui.tv && live)) }
    var banner by remember { mutableStateOf(ui.tv && live) }
    var poke by remember { mutableIntStateOf(0) }
    var side by remember { mutableStateOf(Side.NONE) }
    var locked by remember { mutableStateOf(false) }
    var resize by remember { mutableStateOf(prefs.resize) }
    var speed by remember { mutableFloatStateOf(1f) }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var position by remember { mutableLongStateOf(0L) }
    var length by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var digits by remember { mutableStateOf("") }
    var loads by remember { mutableIntStateOf(0) }
    var hint by remember { mutableStateOf("") }

    // Nur intern für Wiederholversuche, muss die Oberfläche nicht neu zeichnen.
    val retry = remember { object { var tries = 0; var ways = emptyList<Attempt>(); var step = 0; var ready = false; var job: Job? = null; var stopped = false; var switched = 0L; var warned = false } }

    val channel = channels?.get(index)
    val item = items?.get(index)
    fun save() { if (item != null || items != null) vm.savePosition(items!![index], player.currentPosition, player.duration.takeIf { it != C.TIME_UNSET } ?: 0) }

    fun load(at: Long) {
        failure = null
        buffering = true
        loads++
        if (channels != null) {
            val ch = channels[index]
            if (retry.ways.isEmpty()) retry.ways = liveAttempts(vm.isXtream, prefs.liveFormat.ext, prefs.compatUa, vm.wayOf(ch))
            val way = retry.ways[retry.step]
            engine.load(
                vm.streamUrl(Section.LIVE, ch.source, way.ext), 0, way.mode,
                ch.userAgent.ifEmpty { if (way.compatUa) Http.COMPAT_UA else "" }, ch.referer,
            )
        } else {
            val v = items!![index]
            engine.load(if (retry.step > 0) v.otherUrls[retry.step - 1] else v.directUrl.ifEmpty { vm.streamUrl(v.section, v.source) }, at, Mode.AUTO, "", "")
        }
    }

    fun switchTo(i: Int) {
        if (count < 2 && i != index) return
        val n = Math.floorMod(i, count)
        if (n == index) return
        if (!live) save()
        index = n
        if (ui.tv) { banner = true; if (failure != null) controls = false } else controls = true
        poke++
    }

    fun seekBy(seconds: Int) {
        val max = if (length > 0) length else Long.MAX_VALUE
        player.seekTo((player.currentPosition + seconds * 1000L).coerceIn(0, max))
        position = player.currentPosition
        hint = if (seconds > 0) "+$seconds s" else "$seconds s"
        poke++
    }

    // Gewähltes Bildformat gilt auch für die nächsten Sender und nach einem Neustart.
    fun nextResize() { resize = Resize.entries[(resize.ordinal + 1) % Resize.entries.size]; prefs.resize = resize }

    fun exit() {
        if (live) channels?.get(index)?.let { vm.focusKey = it.key } else save()
        vm.closePlayer()
    }

    /** Live: entweder den nächsten Weg versuchen oder nach einem Abriss neu verbinden. */
    fun recover(timeout: Boolean, reason: String) {
        retry.job?.cancel()
        val wait: Long
        if (!retry.ready) {
            // Nach einer Zeitüberschreitung bringt derselbe Weg noch einmal nichts.
            val from = retry.ways[retry.step].id
            retry.step++
            while (timeout && retry.step < retry.ways.size && retry.ways[retry.step].id == from) retry.step++
            if (retry.step >= retry.ways.size) { retry.step = 0; player.stop(); status = ""; buffering = false; failure = reason; controls = true; return }
            if (retry.step > 1) status = "Anderer Weg wird versucht"
            wait = retry.ways[retry.step].pauseMs
        } else {
            if (!prefs.reconnect || retry.tries >= 8) { player.stop(); status = ""; buffering = false; failure = reason; controls = true; return }
            wait = (400L shl retry.tries).coerceAtMost(8_000)
            retry.tries++
            status = "Verbindung wird neu aufgebaut"
        }
        buffering = true
        retry.job = scope.launch { if (wait > 0) { player.stop(); delay(wait) }; load(0) }
    }

    fun otherVersion(codec: String) {
        player.stop()
        buffering = true
        status = "Andere Fassung wird gesucht"
        retry.job?.cancel()
        retry.job = scope.launch {
            if (vm.playOtherVersion(request as PlayRequest.Vod, items!![index])) return@launch
            status = ""; buffering = false; controls = true
            failure = "Diese Fassung ist in Dolby Vision, und dein Gerät kann das Bild nicht zeigen. Nimm eine Fassung ohne „DV“ im Namen, falls dein Anbieter eine hat." +
                if (codec.isEmpty()) "" else "\n($codec)"
        }
    }

    fun onError(e: PlaybackException) {
        if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) { player.seekToDefaultPosition(); player.prepare(); return }
        val at = player.currentPosition
        if (live) { recover(false, explain(e)); return }
        // Scheitert die eigene Umrechnung von Dolby Vision, bleibt noch eine andere Fassung.
        if (engine.dolbyNote.isNotEmpty() && e.errorCode in 4000..4999) { otherVersion(engine.dolbyNote); return }
        // Rückblick: Server kennen unterschiedliche Adressen dafür.
        if (!retry.ready && retry.step < items!![index].otherUrls.size) {
            retry.step++
            status = "Anderer Weg wird versucht"; buffering = true
            load(at); return
        }
        if (prefs.reconnect && retry.tries < 5) {
            retry.tries++
            status = "Verbindung wird neu aufgebaut"
            buffering = true
            retry.job?.cancel()
            retry.job = scope.launch { delay((1000L shl retry.tries).coerceAtMost(12_000)); load(at) }
        } else {
            status = ""; buffering = false; failure = explain(e); controls = true
        }
    }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state != Player.STATE_IDLE) buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY && live) {
                    if (!retry.ready) vm.rememberWay(channels!![index], retry.ways[retry.step].id, retry.step < 2 && vm.wayOf(channels[index]) == null)
                }
                if (state == Player.STATE_READY) { retry.ready = true; if (!live) retry.tries = 0; status = ""; failure = null }
                if (state == Player.STATE_ENDED) {
                    if (live) recover(false, "Der Sender hat die Übertragung beendet.")
                    else {
                        save()
                        if (prefs.autoNext && index < count - 1) switchTo(index + 1) else exit()
                    }
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onTracksChanged(t: Tracks) {
                tracks = t
                // Dolby Vision ohne passenden Dekoder ergäbe nur Ton zu schwarzem Bild. Dann lieber eine andere Fassung nehmen.
                val dv = if (request is PlayRequest.Vod) missingDolbyVision(t) else null
                if (dv != null) { otherVersion(dv); return }
                fun unsupported(type: Int) = t.groups.filter { it.type == type }.let { g -> g.isNotEmpty() && g.none { it.isSupported } }
                val what = if (unsupported(C.TRACK_TYPE_VIDEO)) "Bildformat" else if (unsupported(C.TRACK_TYPE_AUDIO)) "Tonformat" else ""
                if (what.isNotEmpty() && !retry.warned) { retry.warned = true; vm.toast("Dein Gerät kennt das $what nicht. Unter Optionen kannst du eine andere App nehmen.") }
            }
            override fun onPlayerError(error: PlaybackException) = onError(error)
        }
        player.addListener(l)
        onDispose {
            if (!live) save()
            retry.job?.cancel()
            player.removeListener(l)
            engine.release()
        }
    }

    // Live-TV bleibt außen vor, sonst würde der Fernseher bei jedem Umschalten kurz schwarz.
    val screen = remember { ScreenRate(ctx.activity()) }
    val meter = remember(index) { RateMeter() }
    var fps by remember(index) { mutableFloatStateOf(0f) }
    DisposableEffect(player, index) {
        val main = Handler(Looper.getMainLooper())
        val l = VideoFrameMetadataListener { timeUs, _, _, _ ->
            val r = meter.add(timeUs)
            if (r > 0f) main.post { fps = r; if (!live && prefs.matchRate) screen.match(r) }
        }
        player.setVideoFrameMetadataListener(l)
        onDispose { player.clearVideoFrameMetadataListener(l); main.removeCallbacksAndMessages(null) }
    }
    DisposableEffect(screen) { onDispose { screen.reset() } }

    LaunchedEffect(index) {
        retry.job?.cancel()
        retry.tries = 0; retry.step = 0; retry.ways = emptyList(); retry.ready = false; retry.warned = false; status = ""
        position = 0; length = 0
        if (channels != null) {
            // Der erste Wechsel startet sofort. Nur beim schnellen Durchzappen kurz warten, was am Ende gewählt ist.
            val t = System.currentTimeMillis()
            val fast = t - retry.switched < 500
            retry.switched = t
            if (fast) { buffering = true; player.stop(); delay(220) }
            load(0)
            delay(4000) // Beim schnellen Durchschalten nicht jeden Sender in den Verlauf schreiben.
            vm.channelWatched(channels[index])
        } else {
            val first = index == request.index && (request as PlayRequest.Vod).fromStart
            val h = vm.historyOf(items!![index].key)
            load(if (first || !prefs.resume || h == null || h.finished) 0 else h.position)
        }
    }

    // Manche Server schweigen einfach, statt einen Fehler zu melden. Dann nach kurzer Zeit selbst weitermachen.
    LaunchedEffect(loads, buffering) {
        if (live && buffering && loads > 0) {
            delay(if (retry.ready) 12_000 else 8_000)
            recover(true, "Dieser Sender antwortet nicht.")
        }
    }

    LaunchedEffect(player) {
        var n = 0
        var stable = 0
        while (true) {
            delay(500)
            // Erst nach 10 Sekunden ruhigem Lauf zählen neue Abrisse wieder von vorn.
            stable = if (player.isPlaying) stable + 1 else 0
            if (stable == 20) retry.tries = 0
            position = player.currentPosition
            length = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
            if (++n % 20 == 0 && !live && player.isPlaying) save()
            if (vm.sleepUntil in 1..System.currentTimeMillis()) { if (!live) save(); vm.closePlayer(all = true); vm.toast("Einschlaftimer abgelaufen") }
        }
    }

    LaunchedEffect(poke, controls, playing, side, dragging) {
        if (controls && playing && side == Side.NONE && dragging == null) { delay(prefs.controlsSeconds * 1000L); controls = false }
    }
    LaunchedEffect(poke, banner, buffering) {
        if (banner && !buffering) { delay(prefs.controlsSeconds * 1000L); banner = false }
    }
    LaunchedEffect(hint, poke) { if (hint.isNotEmpty()) { delay(900); hint = "" } }
    LaunchedEffect(digits) {
        if (digits.isNotEmpty() && channels != null) {
            delay(1600)
            val i = channels.indexOfFirst { it.number.toString() == digits }
            if (i >= 0) switchTo(i) else vm.toast("Kein Sender mit der Nummer $digits")
            digits = ""
        }
    }

    fun openExternal() {
        val url = if (channels != null) vm.streamUrl(Section.LIVE, channels[index].source)
        else items!![index].let { it.directUrl.ifEmpty { vm.streamUrl(it.section, it.source) } }
        if (launchExternal(ctx, vm, url)) exit()
    }

    // Vollbild, Querformat und Verhalten beim Verlassen der App
    val activity = remember(ctx) { ctx.activity() }
    DisposableEffect(Unit) {
        val w = activity?.window
        val bars = w?.let { WindowCompat.getInsetsController(it, it.decorView) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            bars?.show(WindowInsetsCompat.Type.systemBars())
            if (!ui.tv) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            if (w != null) w.attributes = w.attributes.apply { screenBrightness = -1f }
        }
    }
    // Nur Handy und Tablet: startet so, wie das Gerät gehalten wird. Der Knopf im Player dreht um.
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var turned by remember { mutableStateOf(!ui.tv && prefs.startLandscape) }
    LaunchedEffect(Unit) { if (turned) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
    fun rotate() {
        turned = !isLandscape
        activity?.requestedOrientation =
            if (turned) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        poke++
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) {
                // Live-Verbindung freigeben: viele Anbieter erlauben nur eine gleichzeitig.
                retry.job?.cancel()
                if (live) { player.stop(); retry.stopped = true; buffering = false } else { save(); player.pause() }
            }
            if (e == Lifecycle.Event.ON_START && retry.stopped) { retry.stopped = false; load(0) }
        }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }

    BackHandler {
        when {
            side != Side.NONE -> side = Side.NONE
            locked -> controls = true
            // Selbst gedreht: Zurück führt erst wieder ins Hochformat.
            !ui.tv && turned && isLandscape && !prefs.startLandscape -> rotate()
            ui.tv && controls && failure == null -> controls = false
            else -> exit()
        }
    }

    val root = remember { FocusRequester() }
    LaunchedEffect(controls, side) { if (!controls && side == Side.NONE) runCatching { root.requestFocus() } }

    fun onKey(e: KeyEvent): Boolean {
        val down = e.type == KeyEventType.KeyDown
        when (e.key) {
            Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> { if (down) { if (player.isPlaying) player.pause() else player.play(); controls = true; poke++ }; return true }
            Key.MediaNext, Key.ChannelUp -> { if (down) switchTo(index + 1); return true }
            Key.MediaPrevious, Key.ChannelDown -> { if (down) switchTo(index - 1); return true }
            Key.MediaFastForward -> { if (down && !live) seekBy(prefs.seekSeconds); return true }
            Key.MediaRewind -> { if (down && !live) seekBy(-prefs.seekSeconds); return true }
            else -> Unit
        }
        val vertical = e.key == Key.DirectionUp || e.key == Key.DirectionDown
        val zapOnError = live && failure != null && side == Side.NONE && vertical
        if ((controls || side != Side.NONE) && !zapOnError) { poke++; return false }
        val code = e.nativeKeyEvent.keyCode
        if (live && code in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9) {
            if (down && digits.length < 5) digits += (code - android.view.KeyEvent.KEYCODE_0)
            return true
        }
        return when (e.key) {
            // Erst beim Loslassen reagieren, sonst löst derselbe Druck gleich die Pause-Taste aus.
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { if (!down) { controls = true; poke++ }; true }
            Key.DirectionUp, Key.DirectionDown -> {
                if (down) {
                    if (live) switchTo(index + if ((e.key == Key.DirectionUp) != prefs.invertZap) 1 else -1) else { controls = true; poke++ }
                }
                true
            }
            Key.DirectionLeft -> { if (down) { if (live) side = Side.CHANNELS else seekBy(-prefs.seekSeconds) }; true }
            Key.DirectionRight -> { if (down) { if (live) { controls = true; poke++ } else seekBy(prefs.seekSeconds) }; true }
            else -> false
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent(::onKey).focusRequester(root).focusable()) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    isFocusable = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    keepScreenOn = true
                    setKeepContentOnPlayerReset(true) // beim Umschalten letztes Bild statt Schwarz
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    this.player = player
                }
            },
            update = { engine.style(it, resize) },
            modifier = Modifier.fillMaxSize(),
        )

        if (!vm.inPip) {
            if (!ui.tv) TouchLayer(
                gestures = prefs.gestures && !locked, seekable = !live, activity = activity,
                onTap = { if (side != Side.NONE) side = Side.NONE else { controls = !controls; poke++ } },
                onSeek = { dir -> seekBy(dir * prefs.seekSeconds) },
                onHint = { hint = it; poke++ },
            )

            if (buffering && failure == null) Spinner(status, Modifier.align(Alignment.Center))
            val big = digits.ifEmpty { hint }
            if (big.isNotEmpty()) Txt(
                big, Type.display, Color.White,
                Modifier.align(Alignment.TopCenter).padding(top = 40.dp).clip(ui.pill).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 22.dp, vertical = 8.dp),
            )

            AnimatedVisibility((controls || banner) && side != Side.CHANNELS, enter = fadeIn(), exit = fadeOut()) {
                if (locked) Box(Modifier.fillMaxSize().padding(30.dp), contentAlignment = Alignment.CenterStart) {
                    IconBtn(Icons.Rounded.Lock, "Entsperren", size = 56.dp, filled = true) { locked = false; poke++ }
                } else Controls(
                    vm = vm, buttons = controls, channel = channel, item = item, playing = playing, showPlay = !buffering || live.not(),
                    position = dragging?.let { (it * length).toLong() } ?: position, length = length, many = count > 1, failure = failure,
                    onBack = ::exit,
                    onPlay = { if (player.isPlaying) player.pause() else if (live && !player.isCurrentMediaItemLive) { load(0) } else player.play(); poke++ },
                    onPrev = { switchTo(index - 1) }, onNext = { switchTo(index + 1) },
                    onSeek = ::seekBy,
                    onDrag = { dragging = it },
                    onDragEnd = { dragging?.let { player.seekTo((it * length).toLong()); position = (it * length).toLong() }; dragging = null; poke++ },
                    onRetry = { retry.tries = 0; retry.step = 0; retry.ready = false; load(player.currentPosition) },
                    onExternal = { openExternal() },
                    onList = { side = Side.CHANNELS }, onTracks = { side = Side.TRACKS }, onMore = { side = Side.MORE },
                    onReplay = { side = Side.REPLAY },
                    onRestart = { p -> vm.playArchive(channel!!, p, live = PlayRequest.Live(channels!!, index)) },
                    onResize = { nextResize(); hint = resize.label; poke++ },
                    onLock = { locked = true; poke++ }, landscape = isLandscape, onRotate = ::rotate,
                )
            }

            if (side == Side.CHANNELS && channels != null) QuickList(vm, channels, index, Modifier.align(Alignment.CenterStart)) { i ->
                side = Side.NONE
                switchTo(i)
            }
        }
    }

    if (side == Side.TRACKS) Panel("Ton, Untertitel und Qualität", { side = Side.NONE }) {
        listOf(C.TRACK_TYPE_AUDIO to "Ton", C.TRACK_TYPE_TEXT to "Untertitel", C.TRACK_TYPE_VIDEO to "Qualität").forEachIndexed { n, (type, title) ->
            Txt(title, Type.small, ui.colors.dim, Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp))
            val options = trackOptions(player, tracks, type)
            if (options.isEmpty()) Txt("Nichts verfügbar", modifier = Modifier.padding(12.dp))
            options.forEachIndexed { i, o ->
                PanelRow(o.label, selected = o.selected, modifier = Modifier.focusFirst(n == 0 && i == 0)) {
                    o.apply()
                    // Sprache als Vorliebe merken, damit sie beim nächsten Mal gleich stimmt.
                    o.lang?.let { l -> if (type == C.TRACK_TYPE_AUDIO) prefs.audioLang = l else if (type == C.TRACK_TYPE_TEXT) prefs.subtitleLang = l }
                    side = Side.NONE
                }
            }
        }
    }
    if (side == Side.REPLAY && channel != null) ReplayPanel(vm, channel, { side = Side.NONE }) { p, all ->
        vm.playArchive(channel, p, all, PlayRequest.Live(channels!!, index))
    }
    if (side == Side.MORE) Panel("Optionen", { side = Side.NONE }) {
        val favKey = channel?.key ?: item?.seriesKey?.ifEmpty { item.key }.orEmpty()
        val fav = favKey in vm.favorites
        if (item?.directUrl.isNullOrEmpty()) PanelRow(
            if (fav) "Aus Favoriten entfernen" else "Zu Favoriten", icon = if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, modifier = Modifier.focusFirst(),
        ) { vm.toggleFavorite(favKey) }
        PanelRow("Bildformat", resize.label, Icons.Rounded.AspectRatio) { nextResize() }
        PanelRow("In anderer App öffnen", "Zum Beispiel VLC", Icons.Rounded.OpenInNew) { side = Side.NONE; openExternal() }
        if (!live) PanelRow("Geschwindigkeit", "${speed}x", Icons.Rounded.Speed) {
            val s = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
            speed = s[(s.indexOf(speed) + 1) % s.size]
            player.setPlaybackSpeed(speed)
        }
        val left = ((vm.sleepUntil - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(0)
        PanelRow("Einschlaftimer", if (vm.sleepUntil == 0L) "Aus" else "Noch $left Minuten", Icons.Rounded.Timer) {
            val steps = listOf(0L, 15L, 30L, 60L, 90L, 120L)
            val next = steps.firstOrNull { it > left || (vm.sleepUntil == 0L && it > 0) } ?: 0L
            vm.sleepUntil = if (next == 0L) 0L else System.currentTimeMillis() + next * 60_000 - 1000
        }
        player.videoFormat?.let { f ->
            Txt(listOf("${f.width} × ${f.height}", f.sampleMimeType.orEmpty().removePrefix("video/"), engine.dolbyNote).filter { it.isNotEmpty() }.joinToString(), Type.small, ui.colors.dim, Modifier.padding(12.dp))
            val lost = player.videoDecoderCounters?.apply { ensureUpdated() }?.droppedBufferCount ?: 0
            Txt(
                listOf(if (fps > 0f) "%.2f Bilder/s".format(fps) else "", "Bildschirm %.2f Hz".format(screen.hz), "$lost Bilder ausgelassen")
                    .filter { it.isNotEmpty() }.joinToString(),
                Type.small, ui.colors.dim, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun TouchLayer(
    gestures: Boolean, seekable: Boolean, activity: Activity?,
    onTap: () -> Unit, onSeek: (Int) -> Unit, onHint: (String) -> Unit,
) {
    val tap by rememberUpdatedState(onTap)
    val seek by rememberUpdatedState(onSeek)
    val show by rememberUpdatedState(onHint)
    val audio = remember(activity) { activity?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(gestures, seekable) {
                detectTapGestures(
                    onDoubleTap = if (gestures && seekable) { o -> seek(if (o.x < size.width / 2) -1 else 1) } else null,
                    onTap = { tap() },
                )
            }
            .pointerInput(gestures) {
                if (!gestures || activity == null || audio == null) return@pointerInput
                var left = false
                var value = 0f
                detectVerticalDragGestures(onDragStart = { o ->
                    left = o.x < size.width / 2
                    value = if (left) activity.window.attributes.screenBrightness.let { if (it < 0) 0.5f else it }
                    else audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                }) { change, dy ->
                    change.consume()
                    value = (value - dy / size.height * 1.3f).coerceIn(0f, 1f)
                    val percent = (value * 100).toInt()
                    if (left) {
                        val w = activity.window
                        w.attributes = w.attributes.apply { screenBrightness = value.coerceAtLeast(0.01f) }
                        show("Helligkeit $percent %")
                    } else {
                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(value * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0)
                        show("Lautstärke $percent %")
                    }
                }
            },
    )
}

@Composable
private fun Controls(
    vm: AppViewModel, buttons: Boolean, channel: Channel?, item: VodItem?, playing: Boolean, showPlay: Boolean,
    position: Long, length: Long, many: Boolean, failure: String?,
    onBack: () -> Unit, onPlay: () -> Unit, onPrev: () -> Unit, onNext: () -> Unit, onSeek: (Int) -> Unit,
    onDrag: (Float) -> Unit, onDragEnd: () -> Unit, onRetry: () -> Unit, onExternal: () -> Unit,
    onList: () -> Unit, onTracks: () -> Unit, onMore: () -> Unit, onReplay: () -> Unit, onRestart: (Program) -> Unit, onResize: () -> Unit, onLock: () -> Unit, landscape: Boolean, onRotate: () -> Unit,
) {
    val ui = LocalUi.current
    val w = Color.White
    val dim = Color.White.copy(alpha = 0.7f)
    val live = channel != null
    val now = vm.now
    val program = remember(channel?.key, vm.guide, now) { channel?.let { vm.guide.now(it, now) } }
    val next = remember(channel?.key, vm.guide, now) { channel?.let { vm.guide.next(it, now) } }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(130.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent))))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(230.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f)))))

        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.displayCutout).padding(horizontal = if (ui.tv) 32.dp else 12.dp, vertical = if (ui.tv) 24.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (!ui.tv) IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück", tint = w, onClick = onBack)
            if (channel != null) Logo(channel.image, channel.name, 58.dp, 40.dp)
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Txt(channel?.let { (if (vm.prefs.showNumbers) "${it.number}  " else "") + it.name } ?: item?.title.orEmpty(), Type.title, w, lines = 1)
                val sub = item?.subtitle.orEmpty()
                if (sub.isNotEmpty()) Txt(sub, Type.small, dim, lines = 1)
            }
            if (!ui.tv) IconBtn(Icons.Rounded.Lock, "Bildschirm sperren", tint = w, onClick = onLock)
            if (ui.tv && vm.prefs.showClock) Txt(clock(now), Type.title, w)
        }

        if (failure != null) Column(
            Modifier.align(Alignment.Center).widthIn(max = 460.dp).clip(ui.shape).background(Color.Black.copy(alpha = 0.8f)).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Txt(failure, color = w, align = androidx.compose.ui.text.style.TextAlign.Center)
            Btn("Erneut versuchen", Modifier.focusFirst(), Icons.Rounded.Refresh, true, onClick = onRetry)
            Btn("In anderer App öffnen", icon = Icons.Rounded.OpenInNew, onClick = onExternal)
        } else if (!ui.tv && showPlay) Row(
            Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (landscape) 22.dp else 6.dp),
        ) {
            if (many) IconBtn(Icons.Rounded.SkipPrevious, "Zurück", size = 56.dp, tint = w, onClick = onPrev)
            if (!live) IconBtn(Icons.Rounded.FastRewind, "Zurückspulen", size = 56.dp, tint = w) { onSeek(-vm.prefs.seekSeconds) }
            IconBtn(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Abspielen", size = 74.dp, filled = true, onClick = onPlay)
            if (!live) IconBtn(Icons.Rounded.FastForward, "Vorspulen", size = 56.dp, tint = w) { onSeek(vm.prefs.seekSeconds) }
            if (many) IconBtn(Icons.Rounded.SkipNext, "Weiter", size = 56.dp, tint = w, onClick = onNext)
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = if (ui.tv) 40.dp else 20.dp, vertical = if (ui.tv) 28.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (live) {
                if (program != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Txt(program.title, Type.title, w, Modifier.weight(1f), lines = 1)
                        if (buttons && vm.canReplay(channel!!, program)) Tap({ onRestart(program) }, shape = ui.pill, bg = Color.White.copy(alpha = 0.18f)) {
                            Row(Modifier.padding(horizontal = 13.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.RestartAlt, null, Modifier.size(18.dp), tint = w)
                                Txt("Von Anfang an", Type.small, w, lines = 1)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Txt(clock(program.start), Type.small, dim)
                        ProgressLine((now - program.start).toFloat() / (program.end - program.start), Modifier.weight(1f), 4.dp)
                        Txt(clock(program.end), Type.small, dim)
                    }
                }
                if (next != null) Txt("Danach ${clock(next.start)}  ${next.title}", Type.small, dim, lines = 1)
            } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Txt(duration(position), Type.small, w)
                Slider(
                    value = if (length > 0) (position.toFloat() / length).coerceIn(0f, 1f) else 0f,
                    onValueChange = onDrag, onValueChangeFinished = onDragEnd, enabled = length > 0,
                    colors = SliderDefaults.colors(thumbColor = w, activeTrackColor = w, inactiveTrackColor = w.copy(alpha = 0.25f)),
                    modifier = Modifier.weight(1f).onPreviewKeyEvent { e ->
                        val dir = when (e.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> 0 }
                        if (dir != 0 && e.type == KeyEventType.KeyDown) onSeek(dir * vm.prefs.seekSeconds)
                        dir != 0
                    },
                )
                Txt(duration(length), Type.small, w)
            }
            if (buttons) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (ui.tv) {
                    IconBtn(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Abspielen", Modifier.focusFirst(failure == null), 54.dp, true, onClick = onPlay)
                    if (many) IconBtn(Icons.Rounded.SkipPrevious, "Zurück", tint = w, onClick = onPrev)
                    if (many) IconBtn(Icons.Rounded.SkipNext, "Weiter", tint = w, onClick = onNext)
                }
                if (live && many) IconBtn(Icons.Rounded.Menu, "Senderliste", tint = w, onClick = onList)
                if (channel != null && channel.archiveDays > 0 && vm.isXtream) IconBtn(Icons.Rounded.Replay, "Rückblick", tint = w, onClick = onReplay)
                Spacer(Modifier.weight(1f))
                IconBtn(Icons.Rounded.Subtitles, "Ton und Untertitel", tint = w, onClick = onTracks)
                IconBtn(Icons.Rounded.AspectRatio, "Bildformat", tint = w, onClick = onResize)
                IconBtn(Icons.Rounded.MoreVert, "Optionen", tint = w, onClick = onMore)
                if (!ui.tv) IconBtn(
                    if (landscape) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    if (landscape) "Hochformat" else "Querformat", tint = w, onClick = onRotate,
                )
            }
        }
    }
}

/** Senderliste über dem laufenden Bild. */
@Composable
private fun QuickList(vm: AppViewModel, channels: List<Channel>, index: Int, modifier: Modifier, onPick: (Int) -> Unit) {
    val state = rememberLazyListState((index - 2).coerceAtLeast(0))
    Box(modifier.fillMaxHeight().widthIn(max = 380.dp).fillMaxWidth().background(LocalUi.current.colors.bg.copy(alpha = 0.9f))) {
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(12.dp)) {
            itemsIndexed(channels, key = { _, c -> c.key }) { i, c ->
                ChannelRow(vm, c, true, Modifier.focusFirst(i == index), { vm.toggleFavorite(c.key) }, i == index) { onPick(i) }
            }
        }
    }
}
