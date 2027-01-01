package app.monoplay.data

import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.GZIPInputStream

object Http {
    const val DEFAULT_UA = "Monoplay/1.1 (Android)"
    /** Nur für "Kompatible Kennung": manche Server lassen ausschließlich bekannte Player zu. */
    const val COMPAT_UA = "VLC/3.0.21 LibVLC/3.0.21"

    /** Öffnet eine Adresse, folgt auch Weiterleitungen zwischen http und https. */
    private fun <T> open(address: String, ua: String, block: (InputStream, Long) -> T): T {
        var url = URL(address)
        repeat(6) {
            val c = url.openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15_000
                c.readTimeout = 60_000
                c.instanceFollowRedirects = false
                c.setRequestProperty("User-Agent", ua.ifBlank { DEFAULT_UA })
                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location") ?: throw IOException("Weiterleitung ohne Ziel")
                    url = URL(url, loc)
                } else {
                    if (code !in 200..299) throw IOException(
                        when (code) {
                            401, 403 -> "Zugriff verweigert ($code). Zugangsdaten prüfen."
                            404 -> "Adresse nicht gefunden (404)."
                            in 500..599 -> "Der Server hat gerade ein Problem ($code)."
                            else -> "Server antwortet mit Fehler $code."
                        },
                    )
                    return c.inputStream.use { block(it, c.getHeaderField("Content-Length")?.toLongOrNull() ?: -1) }
                }
            } finally {
                c.disconnect()
            }
        }
        throw IOException("Zu viele Weiterleitungen")
    }

    fun text(url: String, ua: String): String = open(url, ua) { i, _ -> i.maybeGunzip().reader().readText() }

    /** Lädt erst in eine Hilfsdatei. Bricht der Download ab, bleibt der alte Stand erhalten. */
    fun download(url: String, ua: String, target: File, onBytes: ((Long, Long) -> Unit)? = null) {
        target.parentFile?.mkdirs()
        val tmp = File(target.path + ".tmp")
        // Viele Server nennen keine Größe. Dann ist die letzte Fassung der beste Anhaltspunkt.
        val guess = if (target.exists()) target.length() else -1
        try {
            open(url, ua) { i, length ->
                tmp.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = i.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        onBytes?.invoke(done, if (length > 0) length else guess)
                    }
                }
            }
            if (tmp.length() == 0L) throw IOException("Der Server hat nichts geliefert.")
            target.delete()
            if (!tmp.renameTo(target)) throw IOException("Datei konnte nicht gespeichert werden.")
        } finally {
            tmp.delete()
        }
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}

/** Erkennt gzip am Dateianfang, egal wie die Datei heißt. */
fun InputStream.maybeGunzip(): InputStream {
    val b = BufferedInputStream(this, 64 * 1024)
    b.mark(2)
    val one = b.read()
    val two = b.read()
    b.reset()
    return if (one == 0x1f && two == 0x8b) BufferedInputStream(GZIPInputStream(b, 64 * 1024), 64 * 1024) else b
}
