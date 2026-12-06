package ch.schneetrack

/**
 * Gemeinsamer Zustand der laufenden Aufnahme.
 * Alles wird nur im Haupt-Thread angefasst (Location- und Sensor-Callbacks
 * laufen auf dem Main-Looper), darum ohne Synchronisierung.
 */
object Recorder {

    val pts = ArrayList<Pt>()

    var recording = false
    var paused = false
    var startedAt = 0L
    var accuracy = -1.0
    var baro = false          // Luftdrucksensor liefert Hoehe
    var eco = false           // Sparmodus aktiv (seltenere Ortung, keine Kacheln)
    var lastSpeed = 0.0
    var statusText = "Bereit"

    /** Live berechnete Werte, vom Dienst alle paar Punkte aktualisiert. */
    var stats: Stats? = null

    /** Die Oberflaeche haengt sich hier ein, solange sie sichtbar ist. */
    var onChange: (() -> Unit)? = null

    fun notifyUi() {
        onChange?.invoke()
    }

    fun reset() {
        pts.clear()
        recording = false
        paused = false
        startedAt = 0L
        accuracy = -1.0
        lastSpeed = 0.0
        eco = false
        stats = null
        statusText = "Bereit"
    }

    fun elapsed(): Long = if (startedAt == 0L) 0L else System.currentTimeMillis() - startedAt
}
