package app.monoplay.player

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import java.util.TreeMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Sitzt zwischen Dekoder und Bildschirm: nimmt die Bilder des Dekoders in [input] an, rechnet die Farben auf dem
 * Grafikchip um und zeichnet sie auf die mit [show] gesetzte Fläche.
 */
class DolbyScreen private constructor() {
    private val thread = HandlerThread("DolbyScreen").apply { start() }
    private val handler = Handler(thread.looper)
    private lateinit var display: EGLDisplay
    private lateinit var config: EGLConfig
    private lateinit var context: EGLContext
    private lateinit var idle: EGLSurface
    private var target: EGLSurface? = null
    private var program = 0
    private lateinit var texture: SurfaceTexture
    private val places = HashMap<String, Int>()
    private val matrix = FloatArray(16)
    private var hasFrame = false
    private var last = DolbyFrame.DEFAULT
    private var bright = 0f

    lateinit var input: Surface
        private set

    /** Umrechnungsdaten nach Ausgabezeit. Füllt der Wiedergabe-Thread, leert der Zeichen-Thread. */
    private val waiting = TreeMap<Long, DolbyFrame>()

    fun announce(releaseNs: Long, frame: DolbyFrame) = synchronized(waiting) {
        waiting[releaseNs] = frame
        while (waiting.size > 64) waiting.pollFirstEntry()
    }

    /** Wartet, bis die alte Fläche wirklich frei ist, denn danach darf das System sie abbauen. */
    fun show(surface: Surface?) = onThread {
        target?.let { EGL14.eglMakeCurrent(display, idle, idle, context); EGL14.eglDestroySurface(display, it) }
        target = null
        if (surface == null || !surface.isValid) return@onThread
        val s = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        if (s == null || s == EGL14.EGL_NO_SURFACE) { Log.w(TAG, "Keine Zeichenfläche: ${EGL14.eglGetError()}"); return@onThread }
        target = s
        if (hasFrame) draw(0)
    }

    fun release() {
        onThread {
            target?.let { EGL14.eglDestroySurface(display, it) }
            target = null
            if (::input.isInitialized) input.release()
            if (::texture.isInitialized) texture.release()
            if (::context.isInitialized) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (::idle.isInitialized) EGL14.eglDestroySurface(display, idle)
                EGL14.eglDestroyContext(display, context)
            }
        }
        thread.quitSafely()
    }

    private fun onThread(block: () -> Unit) {
        val done = CountDownLatch(1)
        handler.post { try { block() } catch (e: RuntimeException) { Log.w(TAG, e) } finally { done.countDown() } }
        done.await(2, TimeUnit.SECONDS)
    }

    private fun setUp() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1)) { "EGL fehlt" }
        val found = arrayOfNulls<EGLConfig>(1)
        val want = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE,
        )
        EGL14.eglChooseConfig(display, want, 0, found, 0, 1, v, 0)
        config = checkNotNull(found[0]) { "OpenGL ES 3 fehlt" }
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "OpenGL ES 3 fehlt" }
        idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, idle, idle, context)) { "OpenGL startet nicht" }
        val ext = GLES30.glGetString(GLES30.GL_EXTENSIONS).orEmpty().split(' ')
        check("GL_EXT_YUV_target" in ext && "GL_OES_EGL_image_external_essl3" in ext) { "Grafikchip gibt keine Rohfarben heraus" }

        program = try { link(DolbyShader.FRAGMENT) } catch (e: IllegalStateException) { Log.w(TAG, e); link(DolbyShader.FRAGMENT_PLAIN) }
        GLES30.glUseProgram(program)
        GLES30.glGenTextures(1, v, 0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, v[0])
        for (p in intArrayOf(GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_TEXTURE_MAG_FILTER)) GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GLES30.GL_LINEAR)
        for (p in intArrayOf(GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_TEXTURE_WRAP_T)) GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GLES30.GL_CLAMP_TO_EDGE)
        texture = SurfaceTexture(v[0])
        texture.setOnFrameAvailableListener({ nextFrame() }, handler)
        input = Surface(texture)
    }

    private fun link(fragment: String): Int {
        val v = IntArray(1)
        val p = GLES30.glCreateProgram()
        listOf(GLES30.GL_VERTEX_SHADER to DolbyShader.VERTEX, GLES30.GL_FRAGMENT_SHADER to fragment).forEach { (type, text) ->
            val s = GLES30.glCreateShader(type)
            GLES30.glShaderSource(s, text)
            GLES30.glCompileShader(s)
            GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, v, 0)
            check(v[0] != 0) { "Shader: " + GLES30.glGetShaderInfoLog(s) }
            GLES30.glAttachShader(p, s)
        }
        GLES30.glLinkProgram(p)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, v, 0)
        check(v[0] != 0) { "Shader: " + GLES30.glGetProgramInfoLog(p) }
        return p
    }

    private fun nextFrame() {
        try {
            texture.updateTexImage()
        } catch (e: RuntimeException) { Log.w(TAG, e); return }
        val time = texture.timestamp
        synchronized(waiting) {
            waiting.floorEntry(time + 1000)?.let { last = it.value }
            waiting.headMap(time, true).clear()
        }
        // Die Helligkeit wandert innerhalb einer Szene langsam mit, damit nichts flackert.
        val goal = last.maxPq.coerceIn(0.62f, 1f)
        bright = if (last.newScene || bright == 0f) goal else bright + (goal - bright) * 0.08f
        hasFrame = true
        draw(time)
    }

    private fun place(name: String) = places.getOrPut(name) { GLES30.glGetUniformLocation(program, name) }

    private fun draw(timeNs: Long) {
        val to = target ?: return
        if (!EGL14.eglMakeCurrent(display, to, to, context)) return
        val size = IntArray(2)
        EGL14.eglQuerySurface(display, to, EGL14.EGL_WIDTH, size, 0)
        EGL14.eglQuerySurface(display, to, EGL14.EGL_HEIGHT, size, 1)
        GLES30.glViewport(0, 0, size[0], size[1])
        texture.getTransformMatrix(matrix)
        val f = last
        GLES30.glUniformMatrix4fv(place("crop"), 1, false, matrix, 0)
        GLES30.glUniform1fv(place("pivots"), 24, f.pivots, 0)
        GLES30.glUniform2fv(place("limits"), 3, f.limits, 0)
        GLES30.glUniform4fv(place("coeffs"), 24, f.coeffs, 0)
        GLES30.glUniform4fv(place("mmr"), 144, f.mmr, 0)
        GLES30.glUniformMatrix3fv(place("toLms"), 1, false, f.toLms, 0)
        GLES30.glUniform3fv(place("offset"), 1, f.offset, 0)
        GLES30.glUniformMatrix3fv(place("toRgb"), 1, false, f.toRgb, 0)
        GLES30.glUniform1f(place("maxPq"), bright)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        if (timeNs > 0) EGLExt.eglPresentationTimeANDROID(display, to, timeNs)
        EGL14.eglSwapBuffers(display, to)
    }

    companion object {
        private const val TAG = "DolbyScreen"

        /** Liefert null, wenn der Grafikchip die Umrechnung nicht beherrscht. */
        fun create(): DolbyScreen? {
            val s = DolbyScreen()
            var ok = false
            s.onThread { try { s.setUp(); ok = true } catch (e: RuntimeException) { Log.w(TAG, "Umrechnung nicht möglich", e) } }
            if (!ok) s.release()
            return s.takeIf { ok }
        }

        @Volatile private var checked: Boolean? = null
        val possible: Boolean
            get() = checked ?: synchronized(this) { checked ?: (create()?.also { it.release() } != null).also { checked = it } }
    }
}
