package ch.schneetrack

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Ein GPS-Punkt. ele ist in Metern, t in Millisekunden seit 1970. */
data class Pt(val lat: Double, val lon: Double, val ele: Double?, val t: Long)

/** Eine erkannte Abfahrt. */
data class Run(
    val drop: Int,
    val dist: Double,
    val maxSp: Double,
    val ms: Long,
    val top: Int
)

/** Das Ergebnis der Auswertung eines Tages. */
class Stats(
    val n: Int,
    val dist: Double,
    val asc: Double,
    val desc: Double,
    val maxSp: Double,
    val avgSp: Double,
    val durMs: Long,
    val movMs: Long,
    val eleMin: Double?,
    val eleMax: Double?,
    val runs: List<Run>,
    val ele: DoubleArray,
    val sp: DoubleArray,
    /** Distanz, die innerhalb erkannter Abfahrten zurueckgelegt wurde. */
    val skiDist: Double = 0.0,
    /** Steilste anhaltende Neigung des Tages in Grad. */
    val maxSlope: Double = 0.0,
    /** Neigung am letzten Punkt in Grad. */
    val curSlope: Double = 0.0,
    /** Hoehe am letzten verwertbaren Punkt. */
    val eleNow: Double? = null,
    /** Anzahl erkannter Aufstiege, also im Wesentlichen Liftfahrten. */
    val lifts: Int = 0,
    /** Zeit in Abfahrten. */
    val skiMs: Long = 0L,
    /** Zeit in Aufstiegen. */
    val liftMs: Long = 0L,
    /** Rest: Anstehen, Pause, Mittagessen. */
    val restMs: Long = 0L
)

object Analyzer {

    private const val EARTH = 6371000.0
    private const val D2R = Math.PI / 180.0

    /** Mindest-Tiefenmeter, damit etwas als Abfahrt zaehlt. */
    const val MIN_RUN_DROP = 40.0

    /** Hysterese in Metern gegen Hoehenrauschen. */
    const val HYST = 3.0

    fun dist(a: Pt, b: Pt): Double {
        val dLat = (b.lat - a.lat) * D2R
        val dLon = (b.lon - a.lon) * D2R
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(a.lat * D2R) * cos(b.lat * D2R) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH * asin(min(1.0, sqrt(h)))
    }

    /** Gleitender Mittelwert ueber +/- w Werte; NaN bedeutet "kein Wert". */
    fun smooth(a: DoubleArray, w: Int): DoubleArray {
        val out = DoubleArray(a.size)
        for (i in a.indices) {
            var sum = 0.0
            var cnt = 0
            var j = maxOf(0, i - w)
            val end = minOf(a.size - 1, i + w)
            while (j <= end) {
                val v = a[j]
                if (!v.isNaN()) {
                    sum += v
                    cnt++
                }
                j++
            }
            out[i] = if (cnt > 0) sum / cnt else Double.NaN
        }
        return out
    }

    fun analyze(pts: List<Pt>): Stats {
        val n = pts.size
        if (n < 2) {
            return Stats(n, 0.0, 0.0, 0.0, 0.0, 0.0, 0L, 0L, null, null,
                emptyList(), DoubleArray(0), DoubleArray(0))
        }

        val durMs = pts[n - 1].t - pts[0].t
        val ele = smooth(DoubleArray(n) { pts[it].ele ?: Double.NaN }, 6)

        val raw = DoubleArray(n)
        var distTot = 0.0
        var movMs = 0L
        for (i in 1 until n) {
            val d = dist(pts[i - 1], pts[i])
            val dt = (pts[i].t - pts[i - 1].t) / 1000.0
            val v = if (dt > 0) d / dt else 0.0
            if (v < 45 && d < 500) {
                distTot += d
                if (v > 0.8) movMs += (dt * 1000).toLong()
            }
            raw[i] = if (v < 45) v else 0.0
        }
        val sp = smooth(raw, 2)

        var maxSp = 0.0
        for (v in sp) if (!v.isNaN() && v > maxSp) maxSp = v
        val avgSp = if (movMs > 0) distTot / (movMs / 1000.0) else 0.0

        var eleMin: Double? = null
        var eleMax: Double? = null
        for (v in ele) {
            if (v.isNaN()) continue
            if (eleMin == null || v < eleMin!!) eleMin = v
            if (eleMax == null || v > eleMax!!) eleMax = v
        }

        // Auf- und Abstieg mit Hysterese; dabei werden Abfahrten und
        // Aufstiege als eigene Abschnitte mitgefuehrt.
        var asc = 0.0
        var desc = 0.0
        val runs = ArrayList<Run>()
        var lifts = 0
        var liftMs = 0L
        var ref = Double.NaN
        var trend = 0

        var dStart = -1
        var dDrop = 0.0
        var dTop = 0.0
        var dEnd = -1

        var uStart = -1
        var uGain = 0.0
        var uEnd = -1

        fun closeDown() {
            if (dStart >= 0 && dDrop >= MIN_RUN_DROP) {
                val e = if (dEnd >= 0) minOf(dEnd, n - 1) else n - 1
                var d = 0.0
                var mx = 0.0
                var i = dStart + 1
                while (i <= e) {
                    d += dist(pts[i - 1], pts[i])
                    val v = sp[i]
                    if (!v.isNaN() && v > mx) mx = v
                    i++
                }
                runs.add(
                    Run(
                        drop = Math.round(dDrop).toInt(),
                        dist = d,
                        maxSp = mx,
                        ms = pts[e].t - pts[dStart].t,
                        top = Math.round(dTop).toInt()
                    )
                )
            }
            dStart = -1
            dDrop = 0.0
            dEnd = -1
        }

        fun closeUp() {
            if (uStart >= 0 && uGain >= MIN_RUN_DROP) {
                val e = if (uEnd >= 0) minOf(uEnd, n - 1) else n - 1
                lifts++
                liftMs += pts[e].t - pts[uStart].t
            }
            uStart = -1
            uGain = 0.0
            uEnd = -1
        }

        for (i in 0 until n) {
            val e = ele[i]
            if (e.isNaN()) continue
            if (ref.isNaN()) {
                ref = e
                continue
            }
            when (trend) {
                1 -> {
                    if (e > ref) {
                        asc += e - ref
                        uGain += e - ref
                        uEnd = i
                        ref = e
                    } else if (ref - e > HYST) {
                        closeUp()
                        trend = -1
                        desc += ref - e
                        dStart = i
                        dDrop = ref - e
                        dTop = ref
                        dEnd = i
                        ref = e
                    }
                }
                -1 -> {
                    if (e < ref) {
                        desc += ref - e
                        dDrop += ref - e
                        dEnd = i
                        ref = e
                    } else if (e - ref > HYST) {
                        closeDown()
                        trend = 1
                        asc += e - ref
                        uStart = i
                        uGain = e - ref
                        uEnd = i
                        ref = e
                    }
                }
                else -> {
                    if (e - ref > HYST) {
                        trend = 1
                        asc += e - ref
                        uStart = i
                        uGain = e - ref
                        uEnd = i
                        ref = e
                    } else if (ref - e > HYST) {
                        trend = -1
                        desc += ref - e
                        dStart = i
                        dDrop = ref - e
                        dTop = ref
                        dEnd = i
                        ref = e
                    }
                }
            }
        }
        closeDown()
        closeUp()

        var skiMs = 0L
        for (r in runs) skiMs += r.ms
        val restMs = maxOf(0L, durMs - skiMs - liftMs)

        // Neigung: Hoehenverlust gegen Horizontaldistanz ueber ein Fenster
        var maxSlope = 0.0
        var curSlope = 0.0
        val win = 10
        for (i in win until n) {
            val a = ele[i - win]
            val b = ele[i]
            if (a.isNaN() || b.isNaN()) continue
            val drop = a - b
            if (drop <= 0) continue
            var horiz = 0.0
            for (k in (i - win + 1)..i) horiz += dist(pts[k - 1], pts[k])
            if (horiz < 25) continue
            val deg = Math.toDegrees(Math.atan(drop / horiz))
            if (deg > maxSlope && deg < 70) maxSlope = deg
            if (i == n - 1) curSlope = deg
        }

        var eleNow: Double? = null
        for (i in n - 1 downTo 0) {
            if (!ele[i].isNaN()) {
                eleNow = ele[i]
                break
            }
        }

        var skiDist = 0.0
        for (r in runs) skiDist += r.dist

        return Stats(n, distTot, asc, desc, maxSp, avgSp, durMs, movMs,
            eleMin, eleMax, runs, ele, sp, skiDist, maxSlope, curSlope, eleNow,
            lifts, skiMs, liftMs, restMs)
    }

    /** Barometrische Hoehe aus Luftdruck und Referenzdruck auf Meereshoehe. */
    fun altitudeFrom(pressure: Double, seaLevel: Double): Double =
        44330.0 * (1.0 - Math.pow(pressure / seaLevel, 0.1902949))

    /** Referenzdruck, damit der gemessene Druck genau dieser Hoehe entspricht. */
    fun seaLevelFrom(pressure: Double, altitude: Double): Double =
        pressure / Math.pow(1.0 - altitude / 44330.0, 5.255)
}

/** Formatierungen, ueberall gleich (Schweizer Schreibweise: 2'480 m). */
object Fmt {

    private fun df(dec: Int): java.text.DecimalFormat {
        val sym = java.text.DecimalFormatSymbols(java.util.Locale.GERMAN)
        sym.groupingSeparator = '\''
        sym.decimalSeparator = '.'
        val f = java.text.DecimalFormat(if (dec > 0) "#,##0." + "0".repeat(dec) else "#,##0", sym)
        return f
    }

    fun num(v: Double, dec: Int = 0): String =
        if (v.isNaN() || v.isInfinite()) "–" else df(dec).format(v)

    fun dur(ms: Long): String {
        if (ms <= 0) return "–"
        val s = Math.round(ms / 1000.0)
        val h = s / 3600
        val m = Math.round((s % 3600) / 60.0)
        return if (h > 0) "${h}h ${m.toString().padStart(2, '0')} min" else "$m min"
    }

    fun kmh(mps: Double, dec: Int = 1): String =
        if (mps <= 0.0) "–" else num(mps * 3.6, dec) + " km/h"

    fun km(m: Double, dec: Int = 1): String = num(m / 1000.0, dec) + " km"

    fun m(v: Double?): String = if (v == null || v.isNaN()) "–" else num(v, 0) + " m"

    fun grad(v: Double): String = if (v <= 0.0) "0°" else num(v, 0) + "°"

    fun datum(t: Long): String =
        java.text.SimpleDateFormat("EEE, dd.MM.yyyy", java.util.Locale.GERMAN).format(java.util.Date(t))

    fun uhr(t: Long): String =
        java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMAN).format(java.util.Date(t))

    fun tag(t: Long): String =
        java.text.SimpleDateFormat("dd.MM.yyyy", java.util.Locale.GERMAN).format(java.util.Date(t))

    fun kurz(t: Long): String =
        java.text.SimpleDateFormat("dd.MM.", java.util.Locale.GERMAN).format(java.util.Date(t))
}
