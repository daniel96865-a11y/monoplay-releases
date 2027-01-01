package app.monoplay.data

enum class Mode { AUTO, HLS, PROGRESSIVE }

/**
 * Ein Weg, einen Live-Sender zu öffnen. Anbieter sind sehr unterschiedlich: manche liefern nur HLS, manche
 * nur TS, manche unter falscher Endung und manche nur für bekannte Player-Kennungen.
 */
data class Attempt(
    val id: String,
    /** Nur Xtream: "ts", "m3u8" oder leer für die alte Adressform ohne /live/ und Endung. */
    val ext: String,
    val mode: Mode,
    val compatUa: Boolean = false,
    /** Kurze Pause davor, damit der Server die alte Verbindung freigibt. */
    val pauseMs: Long = 0,
)

fun liveAttempts(xtream: Boolean, preferredExt: String, compat: Boolean, remembered: String?): List<Attempt> {
    val ways = if (xtream) {
        val other = if (preferredExt == "ts") "m3u8" else "ts"
        listOf(
            Attempt(preferredExt, preferredExt, Mode.AUTO),
            Attempt(other, other, Mode.AUTO),
            Attempt("$preferredExt-ua", preferredExt, Mode.AUTO, compatUa = true),
            Attempt("raw", "", Mode.AUTO, compatUa = compat),
            Attempt("raw-hls", "", Mode.HLS, compatUa = compat),
            Attempt("m3u8-prog", "m3u8", Mode.PROGRESSIVE, compatUa = compat),
        )
    } else listOf(
        Attempt("auto", "", Mode.AUTO),
        Attempt("hls", "", Mode.HLS),
        Attempt("auto-ua", "", Mode.AUTO, compatUa = true),
        Attempt("hls-ua", "", Mode.HLS, compatUa = true),
        Attempt("prog-ua", "", Mode.PROGRESSIVE, compatUa = compat),
    )
    val usable = ways.filter { compat || !it.id.endsWith("-ua") }
    val sorted = usable.sortedByDescending { it.id == remembered } // stabil: nur der bekannte Weg rutscht nach vorn
    return listOf(sorted[0], sorted[0].copy(pauseMs = 600)) + sorted.drop(1)
}
