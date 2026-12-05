package ch.schneetrack

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.app.Activity
import android.app.AlertDialog

class MainActivity : Activity() {

    private lateinit var root: LinearLayout
    private lateinit var container: FrameLayout
    private lateinit var navRec: TextView
    private lateinit var navSeason: TextView
    private lateinit var navDay: TextView

    private var days: MutableList<Day> = ArrayList()
    private var current: Day? = null
    private var tab = 0            // 0 Aufnahme, 1 Saison, 2 Tag

    // Aufnahme-Ansicht
    private var speedLabel: TextView? = null
    private var statusLabel: TextView? = null
    private var liveBox: LinearLayout? = null
    private var startBtn: TextView? = null
    private var ctlBox: LinearLayout? = null
    private var pauseBtn: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildFrame()
        days = Store.load(this)
        showTab(0)
        askPermissions()
        offerRecovery()
    }

    override fun onResume() {
        super.onResume()
        Recorder.onChange = { runOnUiThread { refreshLive() } }
        TrackService.lastSavedId?.let { id ->
            TrackService.lastSavedId = null
            days = Store.load(this)
            current = days.firstOrNull { it.id == id }
            if (current != null) showTab(2)
        }
        refreshLive()
    }

    override fun onPause() {
        Recorder.onChange = null
        super.onPause()
    }

    // ---------- Rahmen ----------

    private fun buildFrame() {
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(C.BG)
        root.fitsSystemWindows = true

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.BOTTOM
        head.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 8))
        head.addView(Ui.text(this, "SchneeTrack", 19f, C.TX, true))
        val sub = Ui.text(this, "  Aufnahme & Auswertung", 12f, C.MU)
        head.addView(sub)
        root.addView(head)

        container = FrameLayout(this)
        root.addView(
            container,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        val nav = LinearLayout(this)
        nav.orientation = LinearLayout.HORIZONTAL
        nav.setBackgroundColor(0xFF0C141F.toInt())
        nav.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 10))
        navRec = navButton("Aufnahme") { showTab(0) }
        navSeason = navButton("Saison") { showTab(1) }
        navDay = navButton("Tag") {
            if (current == null) current = days.lastOrNull()
            if (current == null) toast("Noch kein Tag vorhanden.") else showTab(2)
        }
        for (b in listOf(navRec, navSeason, navDay)) {
            nav.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(nav)
        setContentView(root)
    }

    private fun navButton(label: String, onTap: () -> Unit): TextView {
        val t = Ui.text(this, label, 12f, C.MU)
        t.gravity = Gravity.CENTER
        t.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6))
        t.setOnClickListener { onTap() }
        return t
    }

    private fun showTab(i: Int) {
        tab = i
        navRec.setTextColor(if (i == 0) C.AC else C.MU)
        navSeason.setTextColor(if (i == 1) C.AC else C.MU)
        navDay.setTextColor(if (i == 2) C.AC else C.MU)
        container.removeAllViews()
        container.addView(
            when (i) {
                0 -> recScreen()
                1 -> seasonScreen()
                else -> dayScreen()
            }
        )
    }

    private fun scroll(content: View): ScrollView {
        val s = ScrollView(this)
        s.isFillViewport = true
        s.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 16))
        s.clipToPadding = false
        s.addView(content)
        return s
    }

    private fun column(): LinearLayout {
        val l = LinearLayout(this)
        l.orientation = LinearLayout.VERTICAL
        l.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        return l
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    // ---------- Aufnahme ----------

    private fun recScreen(): View {
        val col = column()

        val sp = Ui.text(this, "0.0", 64f, C.AC, true)
        sp.gravity = Gravity.CENTER
        sp.setPadding(0, Ui.dp(this, 14), 0, 0)
        speedLabel = sp
        col.addView(sp)

        val unit = Ui.text(this, "KM/H", 13f, C.MU)
        unit.gravity = Gravity.CENTER
        col.addView(unit)

        val st = Ui.text(this, Recorder.statusText, 13f, C.MU)
        st.gravity = Gravity.CENTER
        st.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 14))
        statusLabel = st
        col.addView(st)

        val box = column()
        liveBox = box
        col.addView(box)

        val start = Ui.button(this, "Aufnahme starten", true)
        start.setOnClickListener { startRecording() }
        startBtn = start
        col.addView(start)

        val ctl = LinearLayout(this)
        ctl.orientation = LinearLayout.HORIZONTAL
        val pause = Ui.button(this, if (Recorder.paused) "Weiter" else "Pause", false)
        pause.setOnClickListener { togglePause() }
        pauseBtn = pause
        val stop = Ui.button(this, "Stopp & speichern", true, C.DN)
        stop.setOnClickListener { confirmStop() }
        val lpA = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lpA.marginEnd = Ui.dp(this, 5)
        val lpB = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lpB.marginStart = Ui.dp(this, 5)
        ctl.addView(pause, lpA)
        ctl.addView(stop, lpB)
        ctlBox = ctl
        col.addView(ctl)

        val hint = Ui.text(
            this,
            "Der Bildschirm darf aus sein und du darfst die App verlassen – die " +
                "Aufnahme läuft im Hintergrund weiter. In der Benachrichtigung " +
                "kannst du jederzeit pausieren oder stoppen.",
            12.5f, C.MU
        )
        hint.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 10))
        col.addView(hint)

        val batt = Ui.button(this, "Akku-Optimierung prüfen", false)
        batt.setOnClickListener { openBatterySettings() }
        col.addView(batt)

        col.addView(Ui.spacer(this, 10))
        refreshLive()
        return scroll(col)
    }

    private fun refreshLive() {
        if (tab != 0) return
        val sp = speedLabel ?: return
        sp.text = Fmt.num(Recorder.lastSpeed * 3.6, 1)
        sp.setTextColor(if (Recorder.recording && !Recorder.paused) C.UP else C.AC)
        statusLabel?.text = Recorder.statusText
        startBtn?.visibility = if (Recorder.recording) View.GONE else View.VISIBLE
        ctlBox?.visibility = if (Recorder.recording) View.VISIBLE else View.GONE
        pauseBtn?.text = if (Recorder.paused) "Weiter" else "Pause"

        val box = liveBox ?: return
        box.removeAllViews()
        val s = Recorder.stats
        if (s == null || s.n < 6) {
            box.addView(Ui.tileRow(this,
                Ui.tile(this, "–", "Tiefenmeter", C.DN),
                Ui.tile(this, "–", "Distanz")))
            box.addView(Ui.tileRow(this,
                Ui.tile(this, "–", "Abfahrten"),
                Ui.tile(this, Fmt.dur(Recorder.elapsed()), "Dauer")))
            return
        }
        box.addView(Ui.tileRow(this,
            Ui.tile(this, Fmt.m(s.desc), "Tiefenmeter", C.DN),
            Ui.tile(this, Fmt.km(s.dist, 2), "Distanz")))
        box.addView(Ui.tileRow(this,
            Ui.tile(this, s.runs.size.toString(), "Abfahrten"),
            Ui.tile(this, Fmt.kmh(s.maxSp), "Max", C.AC)))
        box.addView(Ui.tileRow(this,
            Ui.tile(this, Fmt.m(s.eleMax), if (Recorder.baro) "höchster Punkt (Barometer)" else "höchster Punkt"),
            Ui.tile(this, Fmt.dur(Recorder.elapsed()), "Dauer")))
    }

    private fun startRecording() {
        if (!hasLocation()) {
            askPermissions()
            toast("Bitte Standortzugriff erlauben.")
            return
        }
        val i = Intent(this, TrackService::class.java).setAction(TrackService.ACTION_START)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
        refreshLive()
    }

    private fun togglePause() {
        val action = if (Recorder.paused) TrackService.ACTION_RESUME else TrackService.ACTION_PAUSE
        startService(Intent(this, TrackService::class.java).setAction(action))
    }

    private fun confirmStop() {
        AlertDialog.Builder(this)
            .setTitle("Aufnahme beenden?")
            .setMessage("Der Tag wird gespeichert.")
            .setPositiveButton("Beenden") { _, _ ->
                startService(Intent(this, TrackService::class.java).setAction(TrackService.ACTION_STOP))
            }
            .setNegativeButton("Abbrechen", null)
            .show()
    }

    // ---------- Saison ----------

    private fun seasonScreen(): View {
        val col = column()
        if (days.isEmpty()) {
            val e = Ui.text(this, "Noch keine Schneesporttage.\n\nStarte oben eine Aufnahme – " +
                "nach dem Stoppen erscheint der Tag hier.", 15f, C.MU)
            e.gravity = Gravity.CENTER
            e.setPadding(0, Ui.dp(this, 60), 0, 0)
            col.addView(e)
            return scroll(col)
        }

        var desc = 0.0; var asc = 0.0; var dist = 0.0; var mov = 0L; var runs = 0; var mx = 0.0
        for (d in days) {
            val s = d.stats
            desc += s.desc; asc += s.asc; dist += s.dist; mov += s.movMs
            runs += s.runs.size; if (s.maxSp > mx) mx = s.maxSp
        }
        col.addView(Ui.tileRow(this,
            Ui.tile(this, days.size.toString(), "Schneesporttage", C.AC),
            Ui.tile(this, Fmt.m(desc), "Tiefenmeter total", C.DN)))
        col.addView(Ui.tileRow(this,
            Ui.tile(this, Fmt.km(dist), "Distanz total"),
            Ui.tile(this, Fmt.kmh(mx), "Saison-Bestwert", C.AC)))
        col.addView(Ui.tileRow(this,
            Ui.tile(this, runs.toString(), "Abfahrten total"),
            Ui.tile(this, Fmt.dur(mov), "Fahrzeit total")))

        val bars = BarsView(this)
        bars.setDays(days.takeLast(10))
        col.addView(Ui.card(this, "Tiefenmeter pro Tag", bars))

        for (d in days.reversed()) col.addView(dayRow(d))
        col.addView(Ui.spacer(this, 10))
        return scroll(col)
    }

    private fun dayRow(d: Day): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.background = Ui.roundBg(this, C.CARD, 14, 1)
        row.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12))
        row.isClickable = true
        row.setOnClickListener { current = d; showTab(2) }

        val left = column()
        left.addView(Ui.text(this, d.name, 15.5f, C.TX, true))
        left.addView(Ui.text(this,
            Fmt.datum(d.t) + " · " + Fmt.km(d.stats.dist) + " · " + d.stats.runs.size + " Abf.",
            12.5f, C.MU))
        row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val right = column()
        right.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        val v = Ui.text(this, Fmt.m(d.stats.desc), 17f, C.DN, true)
        v.gravity = Gravity.END
        val l = Ui.text(this, "Tiefenmeter", 12f, C.MU)
        l.gravity = Gravity.END
        right.addView(v)
        right.addView(l)
        row.addView(right)

        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.bottomMargin = Ui.dp(this, 9)
        row.layoutParams = lp
        return row
    }

    // ---------- Einzelner Tag ----------

    private fun dayScreen(): View {
        val col = column()
        val d = current ?: return scroll(col)
        val s = d.stats

        val name = EditText(this)
        name.setText(d.name)
        name.setTextColor(C.TX)
        name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 20f)
        name.inputType = InputType.TYPE_CLASS_TEXT
        name.setBackgroundColor(0x00000000)
        name.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 2))
        name.setOnFocusChangeListener { _, focus ->
            if (!focus) {
                d.name = name.text.toString().take(40).ifBlank { "Schneesporttag" }
                Store.save(this, d)
            }
        }
        col.addView(name)
        col.addView(Ui.text(this,
            Fmt.datum(d.t) + " · " + Fmt.uhr(d.t) + "–" + Fmt.uhr(d.tEnd), 13f, C.MU))
        col.addView(Ui.spacer(this, 12))

        col.addView(Ui.tileRow(this,
            Ui.tile(this, Fmt.m(s.desc), "Tiefenmeter (Abfahrt)", C.DN),
            Ui.tile(this, Fmt.m(s.asc), "Aufstieg / Lift", C.UP)))
        col.addView(Ui.tileRow(this,
            Ui.tile(this, Fmt.km(s.dist), "Distanz"),
            Ui.tile(this, s.runs.size.toString(), "Abfahrten")))
        col.addView(Ui.tileRow(this,
            Ui.tile(this, Fmt.kmh(s.maxSp), "Max. Geschwindigkeit", C.AC),
            Ui.tile(this, Fmt.kmh(s.avgSp), "Ø in Bewegung")))
        col.addView(Ui.tileRow(this,
            Ui.tile(this, Fmt.m(s.eleMax), "höchster Punkt"),
            Ui.tile(this, Fmt.m(s.eleMin), "tiefster Punkt")))
        col.addView(Ui.tileRow(this,
            Ui.tile(this, Fmt.dur(s.durMs), "Gesamtdauer"),
            Ui.tile(this, Fmt.dur(s.movMs), "Fahrzeit")))

        val map = TrackView(this)
        map.setTrack(d.pts, s)
        col.addView(Ui.card(this, "Karte – Farbe = Geschwindigkeit", map))

        val ele = ChartView(this, C.AC, false, "m ü. M.")
        ele.setValues(s.ele)
        col.addView(Ui.card(this, "Höhenprofil", ele))

        val spd = ChartView(this, C.UP, true, "km/h")
        spd.setValues(DoubleArray(s.sp.size) { if (s.sp[it].isNaN()) Double.NaN else s.sp[it] * 3.6 })
        col.addView(Ui.card(this, "Geschwindigkeit", spd))

        val runs = column()
        if (s.runs.isEmpty()) {
            runs.addView(Ui.text(this, "Keine Abfahrt über 40 Tiefenmeter erkannt.", 13.5f, C.MU))
        } else {
            runs.addView(runLine("#", "Tiefenm.", "Distanz", "Max", "Zeit", C.MU))
            for ((i, r) in s.runs.withIndex()) {
                runs.addView(runLine(
                    (i + 1).toString(), r.drop.toString() + " m",
                    Fmt.km(r.dist, 2), Fmt.kmh(r.maxSp, 0), Fmt.dur(r.ms), C.TX
                ))
            }
        }
        col.addView(Ui.card(this, "Abfahrten", runs))

        val gpx = Ui.button(this, "GPX exportieren", false)
        gpx.setOnClickListener {
            val path = Gpx.export(this, d)
            toast(if (path != null) "Gespeichert unter $path" else "Export hat nicht geklappt.")
        }
        col.addView(gpx)

        val del = Ui.button(this, "Diesen Tag löschen", false, C.DN)
        del.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Tag löschen?")
                .setMessage(d.name + " wird endgültig gelöscht.")
                .setPositiveButton("Löschen") { _, _ ->
                    Store.delete(this, d.id)
                    days = Store.load(this)
                    current = null
                    showTab(1)
                }
                .setNegativeButton("Abbrechen", null)
                .show()
        }
        col.addView(del)
        col.addView(Ui.spacer(this, 14))
        return scroll(col)
    }

    private fun runLine(a: String, b: String, c: String, d: String, e: String, color: Int): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6))
        val w = floatArrayOf(0.8f, 1.4f, 1.4f, 1.4f, 1.2f)
        for ((i, s) in listOf(a, b, c, d, e).withIndex()) {
            val t = Ui.text(this, s, 13.5f, color)
            row.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w[i]))
        }
        return row
    }

    // ---------- Berechtigungen ----------

    private fun hasLocation(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun askPermissions() {
        val want = ArrayList<String>()
        if (!hasLocation()) want.add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) want.add(Manifest.permission.POST_NOTIFICATIONS)
        if (want.isNotEmpty()) requestPermissions(want.toTypedArray(), 7)
    }

    private fun openBatterySettings() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.parse("package:$packageName")))
            toast("Unter „Akku“ auf „Uneingeschränkt“ stellen.")
        } catch (e: Exception) {
            toast("Einstellungen konnten nicht geöffnet werden.")
        }
    }

    // ---------- Wiederherstellung ----------

    private fun offerRecovery() {
        if (Recorder.recording) return
        val live = Store.loadLive(this)
        if (live.size < 30) return
        AlertDialog.Builder(this)
            .setTitle("Unterbrochene Aufnahme")
            .setMessage("Es liegen ${live.size} GPS-Punkte vom ${Fmt.datum(live[0].t)} bereit. Als Tag speichern?")
            .setPositiveButton("Speichern") { _, _ ->
                val d = Day(Store.newId(), "Wiederhergestellt " + Fmt.tag(live[0].t), live)
                Store.save(this, d)
                Store.clearLive(this)
                days = Store.load(this)
                current = d
                showTab(2)
            }
            .setNegativeButton("Verwerfen") { _, _ -> Store.clearLive(this) }
            .show()
    }
}
