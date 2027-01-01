package app.monoplay

import android.app.PictureInPictureParams
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import app.monoplay.player.PlayerHost
import app.monoplay.ui.*

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private val isTv by lazy {
        (getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            packageManager.hasSystemFeature("amazon.hardware.fire_tv")
    }

    /** Wenig Arbeitsspeicher: dort lieber ohne Übergänge, dafür ohne Ruckeln. */
    private val isWeak by lazy {
        val m = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val info = android.app.ActivityManager.MemoryInfo().also { m.getMemoryInfo(it) }
        m.isLowRamDevice || info.totalMem < 2_200_000_000L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { App(vm, isTv, isWeak) { light -> lightBars(light) } }
    }

    private fun lightBars(light: Boolean) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.isAppearanceLightStatusBars = light
        c.isAppearanceLightNavigationBars = light
    }

    override fun onStop() {
        vm.savePlaces()
        super.onStop()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < 26 || isTv || vm.player == null || !vm.prefs.pip || vm.prefs.externalPlayer) return
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        vm.inPip = isInPictureInPictureMode
    }
}

@Composable
private fun App(vm: AppViewModel, tv: Boolean, weak: Boolean, lightBars: (Boolean) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = tv || maxWidth >= 700.dp
        MonoplayTheme(vm.prefs, tv, wide, weak) {
            val ui = LocalUi.current
            val request = vm.player
            SideEffect { lightBars(ui.colors.light && request == null) }
            val holder = rememberSaveableStateHolder()
            Box(Modifier.fillMaxSize().background(ui.colors.bg)) {
                if (request != null) PlayerHost(vm, request)
                else if (vm.playlists.isEmpty() && vm.stack.size == 1) EditPlaylistScreen(vm, "", welcome = true)
                else {
                    BackHandler(vm.stack.size > 1) { vm.back() }
                    Crossfade(vm.stack.last(), animationSpec = if (ui.animations) tween(220) else snap(), label = "seite") { s ->
                        // Hält Scrollposition und Eingaben je Seite, auch während der Player offen ist.
                        holder.SaveableStateProvider(s.id) {
                            when (s) {
                                Screen.Home -> HomeScreen(vm)
                                Screen.Guide -> GuideScreen(vm)
                                Screen.Search -> SearchScreen(vm)
                                is Screen.Settings -> SettingsScreen(vm, s.page)
                                is Screen.EditPlaylist -> EditPlaylistScreen(vm, s.playlistId, welcome = false)
                                is Screen.MovieDetail -> MovieScreen(vm, s.key)
                                is Screen.SeriesDetail -> SeriesScreen(vm, s.key)
                            }
                        }
                    }
                    WorkOverlay(vm, Modifier.align(if (ui.wide) Alignment.BottomEnd else Alignment.BottomCenter))
                }
                if (request == null) UpdatePanels(vm)
            }
        }
    }
}
