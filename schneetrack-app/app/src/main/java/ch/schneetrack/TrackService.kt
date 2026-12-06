package ch.schneetrack

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.BatteryManager
import android.os.PowerManager

/**
 * Nimmt im Vordergrunddienst GPS auf - laeuft weiter, wenn der Bildschirm
 * aus ist oder eine andere App offen ist. Die Hoehe kommt vom
 * Luftdrucksensor, sobald er einmal am GPS geeicht ist.
 */
class TrackService : Service(), LocationListener, SensorEventListener {

    companion object {
        const val ACTION_START = "ch.schneetrack.START"
        const val ACTION_STOP = "ch.schneetrack.STOP"
        const val ACTION_PAUSE = "ch.schneetrack.PAUSE"
        const val ACTION_RESUME = "ch.schneetrack.RESUME"
        const val CHANNEL = "aufnahme"
        const val NOTE_ID = 42

        /** Wird gesetzt, wenn der Dienst selbst einen Tag gespeichert hat. */
        var lastSavedId: String? = null
    }

    private var lm: LocationManager? = null
    private var sm: SensorManager? = null
    private var baroSensor: Sensor? = null
    private var wake: PowerManager.WakeLock? = null

    private var pressure = Double.NaN      // geglaetteter Luftdruck in hPa
    private var seaLevel = Double.NaN      // Referenzdruck auf Meereshoehe
    private var lastNote = 0L
    private var sinceSave = 0
    private var sinceBattery = 0
    private var ecoActive = false

    // Automatische Pause bei Stillstand
    private var autoPaused = false
    private var stillSince = 0L
    private var stillAnchor: Pt? = null
    private var pauseAnchor: Pt? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                finishAndSave()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                autoPaused = false
                Recorder.paused = true
                Recorder.statusText = "Pausiert"
                Recorder.notifyUi()
                updateNote()
                return START_STICKY
            }
            ACTION_RESUME -> {
                autoPaused = false
                stillSince = 0L
                stillAnchor = null
                Recorder.paused = false
                Recorder.statusText = "Aufnahme läuft"
                Recorder.notifyUi()
                updateNote()
                return START_STICKY
            }
        }
        if (!Recorder.recording) start()
        return START_STICKY
    }

    private fun start() {
        createChannel()
        val note = buildNote("Suche GPS-Signal …")
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTE_ID, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTE_ID, note)
        }

        Recorder.reset()
        ecoActive = false
        autoPaused = false
        stillSince = 0L
        stillAnchor = null
        Recorder.recording = true
        Recorder.startedAt = System.currentTimeMillis()
        Recorder.statusText = "Suche GPS-Signal …"
        Recorder.notifyUi()

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SchneeTrack:aufnahme").apply {
            setReferenceCounted(false)
            acquire(14 * 60 * 60 * 1000L)
        }

        sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        baroSensor = sm?.getDefaultSensor(Sensor.TYPE_PRESSURE)
        baroSensor?.let { sm?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }

        lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        try {
            requestUpdates(false)
            checkBattery()
        } catch (e: SecurityException) {
            Recorder.statusText = "Standortfreigabe fehlt"
            Recorder.notifyUi()
        } catch (e: Exception) {
            Recorder.statusText = "GPS nicht verfügbar"
            Recorder.notifyUi()
        }
    }

    /**
     * Fordert die Ortung an. Im Sparmodus seltener und erst ab acht Metern
     * Bewegung - das kostet etwas Genauigkeit und spart spuerbar Strom.
     */
    private fun requestUpdates(eco: Boolean) {
        try {
            lm?.removeUpdates(this)
        } catch (e: Exception) {
        }
        try {
            lm?.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                if (eco) 5000L else 1000L,
                if (eco) 8f else 0f,
                this
            )
        } catch (e: SecurityException) {
            Recorder.statusText = "Standortfreigabe fehlt"
            Recorder.notifyUi()
        } catch (e: Exception) {
        }
    }

    /** Schaut nach dem Akkustand und schaltet den Sparmodus um. */
    private fun checkBattery() {
        val sp = getSharedPreferences("schneetrack", Context.MODE_PRIVATE)
        val wanted = if (!sp.getBoolean("eco", false)) {
            false
        } else {
            val bm = getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            pct in 0..sp.getInt("ecoLimit", 20)
        }
        if (wanted == ecoActive) return
        ecoActive = wanted
        Recorder.eco = wanted
        requestUpdates(wanted)
        updateNote()
    }

    /** Beenden, speichern und Dienst herunterfahren. */
    private fun finishAndSave() {
        val pts = ArrayList(Recorder.pts)
        stopEverything()
        if (pts.size >= 30) {
            val gebiet = Resorts.nearest(pts)
            val label = if (gebiet != null) gebiet + " · " + Fmt.tag(pts[0].t)
            else "Schneesporttag " + Fmt.tag(pts[0].t)
            val day = Day(Store.newId(), label, pts)
            Store.save(this, day)
            lastSavedId = day.id
        }
        Store.clearLive(this)
        Recorder.reset()
        Recorder.notifyUi()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopEverything() {
        try {
            lm?.removeUpdates(this)
        } catch (e: Exception) {
        }
        baroSensor?.let { sm?.unregisterListener(this) }
        wake?.let { if (it.isHeld) it.release() }
        wake = null
    }

    override fun onDestroy() {
        stopEverything()
        super.onDestroy()
    }

    // ---------- GPS ----------

    override fun onLocationChanged(loc: Location) {
        if (!Recorder.recording) return
        if (Recorder.paused && !autoPaused) return

        val acc = loc.accuracy.toDouble()
        Recorder.accuracy = acc
        if (acc > 40.0) {
            Recorder.statusText = "GPS schwach (±" + Math.round(acc) + " m)"
            Recorder.notifyUi()
            return
        }

        val t = if (loc.time > 0) loc.time else System.currentTimeMillis()
        val here = Pt(loc.latitude, loc.longitude, null, t)

        // Automatisch pausiert: erst bei echter Bewegung weitermachen
        if (autoPaused) {
            val anchor = pauseAnchor
            if (anchor == null || Analyzer.dist(anchor, here) > 25.0) {
                autoPaused = false
                Recorder.paused = false
                stillSince = 0L
                stillAnchor = null
                Recorder.statusText = "Weiter aufgenommen"
                Recorder.notifyUi()
                updateNote()
            } else {
                return
            }
        }

        val last = Recorder.pts.lastOrNull()
        if (last != null && t - last.t < 900L) return

        // Hoehe: zuerst Barometer (sobald geeicht), sonst GPS
        val gpsAlt: Double? = when {
            Build.VERSION.SDK_INT >= 34 && loc.hasMslAltitude() -> loc.mslAltitudeMeters
            loc.hasAltitude() -> loc.altitude
            else -> null
        }
        if (gpsAlt != null && acc < 20.0 && !pressure.isNaN()) {
            val target = Analyzer.seaLevelFrom(pressure, gpsAlt)
            seaLevel = if (seaLevel.isNaN()) target else seaLevel + 0.002 * (target - seaLevel)
        }
        val ele: Double? = if (!pressure.isNaN() && !seaLevel.isNaN()) {
            Recorder.baro = true
            Analyzer.altitudeFrom(pressure, seaLevel)
        } else gpsAlt ?: last?.ele

        Recorder.pts.add(
            Pt(loc.latitude, loc.longitude, ele?.let { Math.round(it * 10.0) / 10.0 }, t)
        )
        Recorder.lastSpeed = if (loc.hasSpeed()) loc.speed.toDouble() else quickSpeed()
        Recorder.statusText = "Aufnahme läuft · ±" + Math.round(acc) + " m · " +
            Recorder.pts.size + " Punkte" + (if (ecoActive) " · Sparmodus" else "")

        if (Recorder.pts.size % 10 == 0) Recorder.stats = Analyzer.analyze(Recorder.pts)

        checkStill(here, t)

        sinceBattery++
        if (sinceBattery >= 20) {
            sinceBattery = 0
            checkBattery()
        }

        sinceSave++
        if (sinceSave >= 25) {
            sinceSave = 0
            Store.saveLive(this, Recorder.pts)
        }

        Recorder.notifyUi()
        if (System.currentTimeMillis() - lastNote > (if (ecoActive) 20000 else 5000)) updateNote()
    }

    /**
     * Haelt die Aufnahme an, wenn sich zehn Minuten lang nichts bewegt hat.
     * Das spart Strom und macht die Fahrzeit ehrlicher.
     */
    private fun checkStill(here: Pt, now: Long) {
        if (!getSharedPreferences("schneetrack", Context.MODE_PRIVATE)
                .getBoolean("autoPause", true)
        ) return

        val anchor = stillAnchor
        if (anchor == null || Analyzer.dist(anchor, here) > 20.0) {
            stillAnchor = here
            stillSince = now
            return
        }
        if (stillSince > 0L && now - stillSince > 10 * 60 * 1000L) {
            autoPaused = true
            Recorder.paused = true
            pauseAnchor = here
            Recorder.statusText = "Automatisch pausiert – keine Bewegung"
            Recorder.notifyUi()
            updateNote()
        }
    }

    private fun quickSpeed(): Double {
        val n = Recorder.pts.size
        if (n < 2) return 0.0
        val a = Recorder.pts[n - 2]
        val b = Recorder.pts[n - 1]
        val dt = (b.t - a.t) / 1000.0
        if (dt <= 0) return 0.0
        val v = Analyzer.dist(a, b) / dt
        return if (v < 45) v else 0.0
    }

    @Deprecated("Von LocationListener verlangt")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
    }

    override fun onProviderDisabled(provider: String) {
        Recorder.statusText = "GPS ist ausgeschaltet"
        Recorder.notifyUi()
    }

    override fun onProviderEnabled(provider: String) {
        Recorder.statusText = "GPS wieder da"
        Recorder.notifyUi()
    }

    // ---------- Luftdruck ----------

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type != Sensor.TYPE_PRESSURE) return
        val p = e.values[0].toDouble()
        if (p < 300 || p > 1100) return
        pressure = if (pressure.isNaN()) p else pressure + 0.2 * (p - pressure)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
    }

    // ---------- Benachrichtigung ----------

    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, "Aufnahme", NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            ch.enableVibration(false)
            ch.setSound(null, null)
            nm.createNotificationChannel(ch)
        }
    }

    private fun icon(): android.graphics.drawable.Icon =
        android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_stat)

    private fun buildNote(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, TrackService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pause = PendingIntent.getService(
            this, 2,
            Intent(this, TrackService::class.java)
                .setAction(if (Recorder.paused) ACTION_RESUME else ACTION_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(
                if (autoPaused) "SchneeTrack pausiert automatisch"
                else if (Recorder.paused) "SchneeTrack pausiert"
                else "SchneeTrack nimmt auf"
            )
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(icon(), if (Recorder.paused) "Weiter" else "Pause", pause).build())
            .addAction(Notification.Action.Builder(icon(), "Stopp", stop).build())
            .build()
    }

    private fun updateNote() {
        lastNote = System.currentTimeMillis()
        val s = Recorder.stats
        val text = if (s == null || s.n < 10) {
            Recorder.statusText
        } else {
            Fmt.num(s.desc, 0) + " Tiefenmeter · " + s.runs.size + " Abfahrten · " +
                Fmt.kmh(s.maxSp, 0) + " max" + (if (ecoActive) " · Sparmodus" else "")
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTE_ID, buildNote(text))
    }
}
