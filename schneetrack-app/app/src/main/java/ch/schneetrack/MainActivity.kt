package ch.schneetrack

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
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

class MainActivity : Activity() {

    private lateinit var container: FrameLayout
    private lateinit var navRec: TextView
    private lateinit var navSeason: TextView
    private lateinit var navDay: TextView

    private var days: MutableList<Day> = ArrayList()
    private var current: Day? = null
    private var tab = 0          // 0 Aufnahme, 1 Saison, 2 Tag
    private var dayTab = 0       // 0 Track, 1 Karte, 2 Analyse, 3 Profil

    private var recTab = 0       // 0 Werte, 1 Laeufe, 2 Karte
    private var recRoot: View? = null
    private var recBody: FrameLayout? = null
    private val recTabs = ArrayList<TextView>()
    private var runsBox: LinearLayout? = null
    private var liveMap: TrackView? = null
    private var lastRunCount = -1
    private var fab: TextView? = null
    private var pauseFab: TextView? = null
    private var statusLabel: TextView? = null
    private var profileChart: ChartView? = null
    private var gpsBars: GpsBarsView? = null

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
            if (current != null) {
                dayTab = 0
                showTab(2)
            }
        }
        refreshLive()
    }

    override fun onPause() {
        Recorder.onChange = null
        super.onPause()
    }

    // ---------- Rahmen ----------

    private fun buildFrame() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(C.BG)
        root.fitsSystemWindows = true

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.BOTTOM
        head.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 6))
        head.addView(Ui.text(this, "SchneeTrack", 18f, C.TX, true))
        root.addView(head)

        container = FrameLayout(this)
        root.addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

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
        val view = when (i) {
            0 -> recScreen()
            1 -> seasonScreen()
            else -> dayScreen()
        }
        container.addView(view, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun scroll(content: View, bottomPad: Int = 16): ScrollView {
        val s = ScrollView(this)
        s.isFillViewport = true
        s.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, bottomPad))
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

    private fun put(root: View?, tag: String, value: String) {
        root?.findViewWithTag<TextView>(tag)?.text = value
    }

    // ---------- Das Armaturenbrett ----------

    /** Baut das Kachelraster. Gefuellt wird es danach von fillDashboard(). */
    private fun dashboard(): LinearLayout {
        val col = column()

        col.addView(
            Ui.grid(
                this, listOf(
                    Ui.bigTile(
                        this, "▼", "Max. Geschwindigkeit", "km/h", "mx",
                        "Durchschnitt" to "avg", null, C.AC
                    ),
                    Ui.bigTile(
                        this, "▼", "Ski-Distanz", "km", "skid",
                        "▲ Aufstieg" to "updist", "Gesamt" to "totdist"
                    ),
                    Ui.bigTile(
                        this, "▼", "Ski Vertikale", "m", "vert",
                        "▲ Steigung" to "asc", "Gesamt" to "verttot", C.DN
                    ),
                    Ui.bigTile(
                        this, "", "Höhe", "m", "ele",
                        "Max" to "elemax", "Min" to "elemin"
                    )
                ), 2
            )
        )

        col.addView(
            Ui.grid(
                this, listOf(
                    Ui.smallTile(this, "▼ Läufe", "runs"),
                    Ui.smallTile(this, "◣ Neigung", "slope"),
                    Ui.smallTile(this, "Dauer", "dur", C.AC)
                ), 3
            )
        )

        val lat = Ui.text(this, "–––––", 13f, C.TX, true)
        lat.tag = "lat"
        lat.gravity = Gravity.CENTER
        val lon = Ui.text(this, "–––––", 13f, C.TX, true)
        lon.tag = "lon"
        lon.gravity = Gravity.CENTER
        val bars = GpsBarsView(this)
        gpsBars = bars
        val barWrap = LinearLayout(this)
        barWrap.gravity = Gravity.CENTER
        barWrap.addView(bars)

        col.addView(
            Ui.grid(
                this, listOf(
                    Ui.miniTile(this, "Breite", lat),
                    Ui.miniTile(this, "GPS", barWrap),
                    Ui.miniTile(this, "Länge", lon)
                ), 3
            )
        )

        val chart = ChartView(this, C.AC, false, "m ü. M.")
        profileChart = chart
        col.addView(Ui.card(this, "Profil", chart))
        return col
    }

    private fun fillDashboard(
        root: View?, s: Stats?, durMs: Long, lat: Double?, lon: Double?,
        liveSlope: Boolean
    ) {
        if (s == null || s.n < 4) {
            for (t in listOf("mx", "avg", "skid", "updist", "totdist", "vert", "asc",
                "verttot", "ele", "elemax", "elemin", "runs", "slope")) put(root, t, "0")
            put(root, "dur", Fmt.dur(durMs))
            profileChart?.setValues(DoubleArray(0))
        } else {
            put(root, "mx", Fmt.num(s.maxSp * 3.6, 1))
            put(root, "avg", Fmt.num(s.avgSp * 3.6, 1))
            put(root, "skid", Fmt.num(s.skiDist / 1000.0, 2))
            put(root, "updist", Fmt.num((s.dist - s.skiDist) / 1000.0, 2))
            put(root, "totdist", Fmt.num(s.dist / 1000.0, 2))
            put(root, "vert", Fmt.num(s.desc, 0))
            put(root, "asc", Fmt.num(s.asc, 0))
            put(root, "verttot", Fmt.num(s.asc + s.desc, 0))
            put(root, "ele", if (s.eleNow == null) "–" else Fmt.num(s.eleNow, 0))
            put(root, "elemax", Fmt.m(s.eleMax))
            put(root, "elemin", Fmt.m(s.eleMin))
            put(root, "runs", s.runs.size.toString())
            put(root, "slope", Fmt.grad(if (liveSlope) s.curSlope else s.maxSlope))
            put(root, "dur", Fmt.dur(durMs))
            profileChart?.setValues(s.ele)
        }
        val loc = java.util.Locale.US
        put(root, "lat", if (lat == null) "–––––" else String.format(loc, "%.4f", lat))
        put(root, "lon", if (lon == null) "–––––" else String.format(loc, "%.4f", lon))
    }

    // ---------- Aufnahme: drei Reiter ----------

    private fun recScreen(): View {
        lastRunCount = -1
        val outer = LinearLayout(this)
        outer.orientation = LinearLayout.VERTICAL

        val strip = LinearLayout(this)
        strip.orientation = LinearLayout.HORIZONTAL
        recTabs.clear()
        for ((i, lab) in listOf("Werte", "Läufe", "Karte").withIndex()) {
            val t = Ui.text(this, lab.uppercase(), 12f, if (i == recTab) C.AC else C.MU, true)
            t.gravity = Gravity.CENTER
            t.setPadding(0, Ui.dp(this, 9), 0, Ui.dp(this, 9))
            t.setOnClickListener {
                recTab = i
                lastRunCount = -1
                for ((k, other) in recTabs.withIndex()) other.setTextColor(if (k == i) C.AC else C.MU)
                recBody?.removeAllViews()
                recBody?.addView(recTabContent(), FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                refreshLive()
            }
            recTabs.add(t)
            strip.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        outer.addView(strip)
        val sep = View(this)
        sep.setBackgroundColor(C.LINE)
        outer.addView(sep, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 1)))

        val body = FrameLayout(this)
        recBody = body
        body.addView(recTabContent(), FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        outer.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val frame = FrameLayout(this)
        frame.addView(outer, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val pause = Ui.fab(this, "❚❚", C.CARD2)
        pause.setTextColor(C.TX)
        pause.setOnClickListener { togglePause() }
        val plp = FrameLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 52))
        plp.gravity = Gravity.BOTTOM or Gravity.END
        plp.bottomMargin = Ui.dp(this, 24)
        plp.marginEnd = Ui.dp(this, 92)
        frame.addView(pause, plp)
        pauseFab = pause

        val main = Ui.fab(this, "▶", C.AC)
        main.setOnClickListener { if (Recorder.recording) confirmStop() else startRecording() }
        val flp = FrameLayout.LayoutParams(Ui.dp(this, 68), Ui.dp(this, 68))
        flp.gravity = Gravity.BOTTOM or Gravity.END
        flp.bottomMargin = Ui.dp(this, 16)
        flp.marginEnd = Ui.dp(this, 16)
        frame.addView(main, flp)
        fab = main

        recRoot = frame
        refreshLive()
        return frame
    }

    private fun recTabContent(): View {
        val col = column()
        when (recTab) {
            0 -> {
                col.addView(Ui.spacer(this, 10))
                col.addView(dashboard())
                val st = Ui.text(this, Recorder.statusText, 12.5f, C.MU)
                st.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 10))
                statusLabel = st
                col.addView(st)
                val batt = Ui.button(this, "Akku-Optimierung prüfen", false)
                batt.setOnClickListener { openBatterySettings() }
                col.addView(batt)
            }
            1 -> {
                col.addView(Ui.spacer(this, 10))
                val head = Ui.text(this, "Jede Abfahrt ab 40 Tiefenmetern einzeln", 12.5f, C.MU)
                head.setPadding(0, 0, 0, Ui.dp(this, 8))
                col.addView(head)
                val box = column()
                runsBox = box
                col.addView(box)
            }
            else -> {
                col.addView(Ui.spacer(this, 10))
                val map = TrackView(this)
                map.aspect = 1.25f
                map.pistes = prefs().getBoolean("pistes", true)
                liveMap = map
                col.addView(Ui.card(this, "Gefahrene Spur – Farbe = Geschwindigkeit", map))
                val hint = Ui.text(this,
                    "Die Spur wächst mit jeder Aufzeichnung mit. Die Karte darunter " +
                        "braucht beim ersten Laden Empfang.", 12.5f, C.MU)
                col.addView(hint)
            }
        }
        col.addView(Ui.spacer(this, 92))
        return scroll(col, 0)
    }

    private fun updateRunList() {
        val box = runsBox ?: return
        val st = Recorder.stats
        val n = st?.runs?.size ?: 0
        if (n == lastRunCount) return
        lastRunCount = n
        box.removeAllViews()
        if (st == null || n == 0) {
            box.addView(Ui.text(this,
                "Noch keine Abfahrt erkannt. Sobald du 40 Höhenmeter am Stück " +
                    "verloren hast, erscheint hier die erste.", 14f, C.MU))
            return
        }
        for ((i, r) in st.runs.withIndex()) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.background = Ui.roundBg(this, C.CARD, 14, 1)
            row.setPadding(Ui.dp(this, 12), Ui.dp(this, 11), Ui.dp(this, 12), Ui.dp(this, 11))

            val num = Ui.text(this, (i + 1).toString(), 20f, C.AC, true)
            num.gravity = Gravity.CENTER
            num.setPadding(0, 0, Ui.dp(this, 12), 0)
            row.addView(num)

            val mid = column()
            mid.addView(Ui.text(this, Fmt.m(r.drop.toDouble()) + " Tiefenmeter", 15f, C.DN, true))
            mid.addView(Ui.text(this,
                Fmt.km(r.dist, 2) + " · " + Fmt.dur(r.ms) + " · ab " + r.top + " m", 12.5f, C.MU))
            row.addView(mid, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            val right = column()
            right.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            val v = Ui.text(this, Fmt.kmh(r.maxSp, 0), 16f, C.TX, true)
            v.gravity = Gravity.END
            val l = Ui.text(this, "Max", 11.5f, C.MU)
            l.gravity = Gravity.END
            right.addView(v)
            right.addView(l)
            row.addView(right)

            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.bottomMargin = Ui.dp(this, 8)
            box.addView(row, lp)
        }
    }

    private fun refreshLive() {
        if (tab != 0 || recRoot == null) return

        when (recTab) {
            0 -> {
                statusLabel?.text = Recorder.statusText
                val last = Recorder.pts.lastOrNull()
                fillDashboard(recRoot, Recorder.stats, Recorder.elapsed(), last?.lat, last?.lon, true)
                val acc = Recorder.accuracy
                gpsBars?.level = when {
                    acc < 0 -> 0
                    acc <= 8 -> 4
                    acc <= 15 -> 3
                    acc <= 25 -> 2
                    acc <= 40 -> 1
                    else -> 0
                }
            }
            1 -> updateRunList()
            else -> {
                val st = Recorder.stats
                if (st != null && Recorder.pts.size > 3) {
                    liveMap?.setTrack(ArrayList(Recorder.pts), st)
                }
            }
        }

        fab?.text = if (Recorder.recording) "■" else "▶"
        fab?.background = Ui.circle(this, if (Recorder.recording) C.DN else C.AC)
        pauseFab?.visibility = if (Recorder.recording) View.VISIBLE else View.GONE
        pauseFab?.text = if (Recorder.paused) "▶" else "❚❚"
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
        if (!Recorder.recording) return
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
            val e = Ui.text(this, "Noch keine Schneesporttage.\n\nStarte eine Aufnahme – " +
                "nach dem Stoppen erscheint der Tag hier.", 15f, C.MU)
            e.gravity = Gravity.CENTER
            e.setPadding(0, Ui.dp(this, 60), 0, 0)
            col.addView(e)
            return scroll(col)
        }

        var desc = 0.0; var dist = 0.0; var mov = 0L; var runs = 0; var mx = 0.0
        for (d in days) {
            val s = d.stats
            desc += s.desc; dist += s.dist; mov += s.movMs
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
        row.setOnClickListener { current = d; dayTab = 0; showTab(2) }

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

    // ---------- Einzelner Tag, mit vier Reitern ----------

    private fun dayScreen(): View {
        val outer = column()
        val d = current ?: return scroll(outer)

        val name = EditText(this)
        name.setText(d.name)
        name.setTextColor(C.TX)
        name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 19f)
        name.inputType = InputType.TYPE_CLASS_TEXT
        name.setBackgroundColor(0x00000000)
        name.setPadding(Ui.dp(this, 14), Ui.dp(this, 4), Ui.dp(this, 14), 0)
        name.setOnFocusChangeListener { _, focus ->
            if (!focus) {
                d.name = name.text.toString().take(40).ifBlank { "Schneesporttag" }
                Store.save(this, d)
            }
        }
        outer.addView(name)

        val sub = Ui.text(this,
            Fmt.datum(d.t) + " · " + Fmt.uhr(d.t) + "–" + Fmt.uhr(d.tEnd), 12.5f, C.MU)
        sub.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), Ui.dp(this, 8))
        outer.addView(sub)

        val strip = LinearLayout(this)
        strip.orientation = LinearLayout.HORIZONTAL
        val labels = listOf("Track", "Karte", "Analyse", "Profil")
        val body = FrameLayout(this)
        val tabs = ArrayList<TextView>()
        for ((i, lab) in labels.withIndex()) {
            val t = Ui.text(this, lab.uppercase(), 12f, if (i == dayTab) C.AC else C.MU, true)
            t.gravity = Gravity.CENTER
            t.setPadding(0, Ui.dp(this, 9), 0, Ui.dp(this, 9))
            t.setOnClickListener {
                dayTab = i
                for ((k, other) in tabs.withIndex()) other.setTextColor(if (k == i) C.AC else C.MU)
                body.removeAllViews()
                body.addView(dayTabContent(d))
            }
            tabs.add(t)
            strip.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        val sep = View(this)
        sep.setBackgroundColor(C.LINE)
        outer.addView(strip)
        outer.addView(sep, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 1)))

        body.addView(dayTabContent(d))
        outer.addView(body, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val wrap = ScrollView(this)
        wrap.isFillViewport = true
        wrap.addView(outer)
        return wrap
    }

    private fun dayTabContent(d: Day): View {
        val s = d.stats
        val col = column()
        col.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 16))

        when (dayTab) {
            0 -> {
                val grid = dashboard()
                col.addView(grid)
                fillDashboard(grid, s, s.durMs, d.pts.firstOrNull()?.lat, d.pts.firstOrNull()?.lon, false)
                gpsBars?.level = 4
                col.addView(exportRow(d))
            }
            1 -> {
                var usePistes = prefs().getBoolean("pistes", true)
                val map = TrackView(this)
                map.aspect = 1.15f
                map.pistes = usePistes
                map.setTrack(d.pts, s)

                val cMap = chip("Karte")
                val cPiste = chip("Pisten")
                fun style() {
                    paintChip(cMap, !usePistes)
                    paintChip(cPiste, usePistes)
                }
                cMap.setOnClickListener {
                    usePistes = false
                    prefs().edit().putBoolean("pistes", false).apply()
                    map.pistes = false
                    style()
                }
                cPiste.setOnClickListener {
                    usePistes = true
                    prefs().edit().putBoolean("pistes", true).apply()
                    map.pistes = true
                    style()
                }
                style()

                val row = LinearLayout(this)
                row.orientation = LinearLayout.HORIZONTAL
                row.setPadding(0, 0, 0, Ui.dp(this, 10))
                val lp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
                lp.marginEnd = Ui.dp(this, 8)
                row.addView(cMap, lp)
                row.addView(cPiste, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ))
                col.addView(row)

                col.addView(Ui.card(this, "Farbe = Geschwindigkeit", map))
                col.addView(Ui.tileRow(this,
                    Ui.tile(this, Fmt.km(d.stats.dist), "Distanz"),
                    Ui.tile(this, Fmt.dur(s.durMs), "Dauer")))
            }
            2 -> {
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
            }
            else -> {
                val ele = ChartView(this, C.AC, false, "m ü. M.")
                ele.setValues(s.ele)
                col.addView(Ui.card(this, "Höhenprofil", ele))
                col.addView(Ui.tileRow(this,
                    Ui.tile(this, Fmt.m(s.eleMax), "höchster Punkt"),
                    Ui.tile(this, Fmt.m(s.eleMin), "tiefster Punkt")))
                col.addView(Ui.tileRow(this,
                    Ui.tile(this, Fmt.m(s.desc), "Tiefenmeter", C.DN),
                    Ui.tile(this, Fmt.grad(s.maxSlope), "steilste Neigung")))
            }
        }
        return col
    }

    private fun exportRow(d: Day): View {
        val col = column()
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
        return col
    }

    private fun prefs() = getSharedPreferences("schneetrack", MODE_PRIVATE)

    /** Umschalter zwischen Basiskarte und Pistenebene. */
    private fun chip(label: String): TextView {
        val t = Ui.text(this, label, 13f, C.MU, true)
        t.gravity = Gravity.CENTER
        t.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8))
        t.isClickable = true
        return t
    }

    private fun paintChip(t: TextView, on: Boolean) {
        t.setTextColor(if (on) 0xFF05121C.toInt() else C.MU)
        t.background = Ui.roundBg(this, if (on) C.AC else C.CARD2, 20, if (on) 0 else 1)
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
                val dd = Day(Store.newId(), "Wiederhergestellt " + Fmt.tag(live[0].t), live)
                Store.save(this, dd)
                Store.clearLive(this)
                days = Store.load(this)
                current = dd
                dayTab = 0
                showTab(2)
            }
            .setNegativeButton("Verwerfen") { _, _ -> Store.clearLive(this) }
            .show()
    }
}
