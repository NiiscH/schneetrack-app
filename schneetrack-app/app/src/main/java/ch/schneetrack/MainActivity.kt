package ch.schneetrack

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val REQ_GPX = 11
    private val REQ_ZIP = 12
    private val OHNE_DATUM = "Ohne Datum"
    private val ALLE = "Gesamt"
    private var currentSeason: String? = null
    private var themeNow = C.GRAPHIT
    /** Von wo aus ein Tag geoeffnet wurde, damit Zurueck dorthin fuehrt. */
    private var dayFrom = 1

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
        Ui.cards = prefs().getBoolean("cards", true)
        themeNow = effectiveTheme()
        C.theme(themeNow)
        window.statusBarColor = C.BG
        window.navigationBarColor = C.BG
        if (C.light && Build.VERSION.SDK_INT >= 26) {
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        Store.purgeOldTrash(this)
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
                dayFrom = 1
                showTab(2)
            }
        }
        refreshLive()
    }

    override fun onPause() {
        Recorder.onChange = null
        super.onPause()
    }

    /**
     * Die Zurueck-Taste geht eine Ebene hoch statt die App zu schliessen:
     * Tag zur Saison, Saison zur Uebersicht, Uebersicht zur Aufnahme. Erst
     * auf dem Aufnahmebildschirm verlaesst sie die App - die Aufzeichnung
     * laeuft dann im Hintergrund weiter.
     */
    override fun onBackPressed() {
        when (tab) {
            2 -> showTab(dayFrom)
            4 -> showTab(1)
            5 -> showTab(1)
            6 -> showTab(3)
            1, 3 -> showTab(0)
            else -> {
                if (Recorder.recording) toast("Aufnahme läuft im Hintergrund weiter.")
                @Suppress("DEPRECATION")
                super.onBackPressed()
            }
        }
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
        head.addView(if (Ui.cards) Ui.text(this, "SchneeTrack", 18f, C.TX, true) else Ui.num(this, "SchneeTrack", 20f, C.TX))
        val gap = View(this)
        head.addView(gap, LinearLayout.LayoutParams(0, 1, 1f))
        val gear = Ui.text(this, "Einstellungen", 12.5f, C.MU)
        gear.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 2), Ui.dp(this, 2))
        gear.isClickable = true
        gear.setOnClickListener { showTab(3) }
        head.addView(gear)
        root.addView(head)

        container = FrameLayout(this)
        root.addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val nav = LinearLayout(this)
        nav.orientation = LinearLayout.HORIZONTAL
        nav.setBackgroundColor(if (Ui.cards) C.CARD else C.BG)
        nav.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 12))
        navRec = navButton("Aufnahme") { showTab(0) }
        navSeason = navButton("Saison") { showTab(1) }
        navDay = navButton("Tag") {
            if (current == null) current = days.lastOrNull()
            if (current == null) toast("Noch kein Tag vorhanden.") else showTab(2)
        }
        for (b in listOf(navRec, navSeason, navDay)) {
            nav.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        if (!Ui.cards) root.addView(Ui.rule(this))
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
        navSeason.setTextColor(if (i == 1 || i == 4 || i == 5) C.AC else C.MU)
        navDay.setTextColor(if (i == 2) C.AC else C.MU)
        container.removeAllViews()
        val view = when (i) {
            0 -> recScreen()
            1 -> seasonScreen()
            3 -> settingsScreen()
            4 -> seasonDetailScreen()
            5 -> recordsScreen()
            6 -> trashScreen()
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

        val leadBox = LinearLayout(this)
        leadBox.orientation = LinearLayout.VERTICAL
        leadBox.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 10))
        val lead = Ui.lead(this, "0", "Tiefenmeter", C.DN)
        val leadValue = lead.getChildAt(0) as TextView
        leadValue.tag = "vert"
        if (Ui.cards) {
            lead.background = Ui.roundBg(this, C.CARD, 16, 1)
            lead.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10))
        }
        leadBox.addView(lead)
        col.addView(leadBox)
        if (Ui.cards) col.addView(Ui.spacer(this, 10)) else col.addView(Ui.rule(this))

        col.addView(
            Ui.grid(
                this, listOf(
                    Ui.bigTile(
                        this, "", "Höchste Geschwindigkeit", "km/h", "mx",
                        "Durchschnitt" to "avg", null, C.TX
                    ),
                    Ui.bigTile(
                        this, "", "Distanz in Abfahrten", "km", "skid",
                        "Aufstieg" to "updist", "Gesamt" to "totdist"
                    ),
                    Ui.bigTile(
                        this, "", "Aufstieg und Lift", "m", "asc",
                        "Auf und ab" to "verttot", null, C.UP
                    ),
                    Ui.bigTile(
                        this, "", "Höhe", "m", "ele",
                        "Höchster Punkt" to "elemax", "Tiefster Punkt" to "elemin"
                    )
                ), 2
            )
        )

        col.addView(
            Ui.grid(
                this, listOf(
                    Ui.smallTile(this, "Abfahrten", "runs"),
                    Ui.smallTile(this, "Neigung", "slope"),
                    Ui.smallTile(this, "Dauer", "dur")
                ), 3
            )
        )

        val lat = Ui.num(this, "–", 15f, C.TX)
        lat.tag = "lat"
        val lon = Ui.num(this, "–", 15f, C.TX)
        lon.tag = "lon"
        val bars = GpsBarsView(this)
        gpsBars = bars

        col.addView(
            Ui.grid(
                this, listOf(
                    Ui.miniTile(this, "Breite", lat),
                    Ui.miniTile(this, "Signal", bars),
                    Ui.miniTile(this, "Länge", lon)
                ), 3
            )
        )

        val chart = ChartView(this, C.AC, false, "m ü. M.")
        profileChart = chart
        col.addView(Ui.card(this, "Höhenverlauf", chart))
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
                map.interactive = true
                map.pistes = prefs().getBoolean("pistes", true)
                liveMap = map
                col.addView(Ui.card(this, "Gefahrene Spur, nach Geschwindigkeit eingefärbt", map))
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
            row.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12))

            val num = Ui.text(this, (i + 1).toString(), 20f, C.AC, true)
            num.gravity = Gravity.CENTER
            num.setPadding(0, 0, Ui.dp(this, 12), 0)
            row.addView(num)

            val mid = column()
            mid.addView(Ui.text(this, Fmt.m(r.drop.toDouble()) + " Tiefenmeter", 15f, C.DN, true))
            mid.addView(Ui.text(this,
                Fmt.km(r.dist, 2) + ", " + Fmt.dur(r.ms) + ", ab " + r.top + " m", 12.5f, C.MU))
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
            box.addView(ruled(row), lp)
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
        dialogBuilder()
            .setTitle("Aufnahme beenden?")
            .setMessage("Der Tag wird gespeichert.")
            .setPositiveButton("Beenden") { _, _ ->
                startService(Intent(this, TrackService::class.java).setAction(TrackService.ACTION_STOP))
            }
            .setNegativeButton("Abbrechen", null)
            .show()
    }

    // ---------- Saison: Uebersicht und eigener Screen je Saison ----------

    /**
     * Eine Skisaison laeuft von Juli bis Juni, ein Tag im Januar 2027 gehoert
     * also zur Saison 2026/27. Tage ohne brauchbares Datum - etwa aus GPX-
     * Dateien ohne Zeitstempel - bekommen eine eigene Gruppe.
     */
    private fun seasonLabel(t: Long): String {
        if (t < 946684800000L) return OHNE_DATUM
        val c = java.util.Calendar.getInstance()
        c.timeInMillis = t
        val y = c.get(java.util.Calendar.YEAR)
        val month = c.get(java.util.Calendar.MONTH) + 1
        val start = if (month >= 7) y else y - 1
        return start.toString() + "/" + (start + 1).toString()
    }

    private fun seasonDays(key: String): List<Day> =
        (if (key == ALLE) days else days.filter { seasonLabel(it.t) == key }).sortedBy { it.t }

    private fun seasonKeys(): List<String> {
        val set = LinkedHashSet<String>()
        for (d in days) set.add(seasonLabel(d.t))
        return set.sortedByDescending { if (it == OHNE_DATUM) "0000" else it }
    }

    /** Uebersicht: eine Karte je Saison, Antippen oeffnet den eigenen Screen. */
    private fun seasonScreen(): View {
        val col = column()
        if (days.isEmpty()) {
            val e = Ui.text(this, "Noch keine Schneesporttage.\n\nStarte eine Aufnahme – " +
                "nach dem Stoppen erscheint der Tag hier. Alte Tage kannst du über " +
                "das Zahnrad als GPX importieren.", 15f, C.MU)
            e.gravity = Gravity.CENTER
            e.setPadding(0, Ui.dp(this, 60), 0, 0)
            col.addView(e)
            return scroll(col)
        }

        col.addView(Ui.spacer(this, 4))
        col.addView(overviewCard(ALLE, days))
        col.addView(linkCard("Rekorde", "Bestwerte über alle Saisons") { showTab(5) })
        for (key in seasonKeys()) col.addView(overviewCard(key, seasonDays(key)))
        col.addView(Ui.spacer(this, 12))
        return scroll(col)
    }

    private fun overviewCard(key: String, list: List<Day>): View {
        var bestSp = 0.0
        var bestDist = 0.0
        var bestDesc = 0.0
        for (d in list) {
            val s = d.stats
            if (s.maxSp > bestSp) bestSp = s.maxSp
            if (s.dist > bestDist) bestDist = s.dist
            if (s.desc > bestDesc) bestDesc = s.desc
        }

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14))
        box.isClickable = true
        box.setOnClickListener {
            currentSeason = key
            showTab(4)
        }

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val title = if (key == ALLE || key == OHNE_DATUM) key else "Saison $key"
        head.addView(
            Ui.text(this, title, 17f, C.TX, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        head.addView(Ui.text(this,
            list.size.toString() + (if (list.size == 1) " Tag" else " Tage"), 13.5f, C.MU))
        val arrow = Ui.text(this, " ›", 19f, C.AC, true)
        arrow.setPadding(Ui.dp(this, 6), 0, 0, 0)
        head.addView(arrow)
        box.addView(head)

        val sep = View(this)
        sep.setBackgroundColor(C.LINE)
        val slp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 1))
        slp.topMargin = Ui.dp(this, 10)
        slp.bottomMargin = Ui.dp(this, 10)
        box.addView(sep, slp)

        box.addView(Ui.grid(this, listOf(
            Ui.tileSmall(this, Fmt.kmh(bestSp), "Bestes Tempo", C.AC),
            Ui.tileSmall(this, Fmt.km(bestDist), "Beste Distanz"),
            Ui.tileSmall(this, Fmt.m(bestDesc), "Beste Tiefenmeter", C.DN)
        ), 3))

        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.bottomMargin = 0
        box.layoutParams = lp
        return ruled(box)
    }

    /** Schmale Karte, die nur weiterfuehrt. */
    private fun linkCard(title: String, sub: String, onTap: () -> Unit): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, Ui.dp(this, 15), 0, Ui.dp(this, 15))
        row.isClickable = true
        row.setOnClickListener { onTap() }
        val mid = column()
        mid.addView(Ui.text(this, title, 16f, C.TX, true))
        mid.addView(Ui.text(this, sub, 12.5f, C.MU))
        row.addView(mid, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Ui.text(this, "›", 19f, C.AC, true))
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.bottomMargin = 0
        row.layoutParams = lp
        return ruled(row)
    }

    /** Bestwerte ueber alle gespeicherten Tage. */
    private fun recordsScreen(): View {
        val col = column()

        val back = LinearLayout(this)
        back.orientation = LinearLayout.HORIZONTAL
        back.gravity = Gravity.CENTER_VERTICAL
        back.isClickable = true
        back.setOnClickListener { showTab(1) }
        back.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 12))
        val chev = Ui.text(this, "‹", 24f, C.AC, true)
        chev.setPadding(0, 0, Ui.dp(this, 10), Ui.dp(this, 3))
        back.addView(chev)
        back.addView(Ui.text(this, "Rekorde", 19f, C.TX, true))
        col.addView(back)

        if (days.isEmpty()) {
            col.addView(Ui.text(this, "Noch keine Tage aufgezeichnet.", 15f, C.MU))
            return scroll(col)
        }

        var dSp: Day? = null; var vSp = 0.0
        var dVert: Day? = null; var vVert = 0.0
        var dDist: Day? = null; var vDist = 0.0
        var dRuns: Day? = null; var vRuns = 0
        var dTime: Day? = null; var vTime = 0L
        var dSteep: Day? = null; var vSteep = 0.0
        var dRun: Day? = null; var vRun = 0
        var dHigh: Day? = null; var vHigh = -10000.0

        for (d in days) {
            val s = d.stats
            if (s.maxSp > vSp) { vSp = s.maxSp; dSp = d }
            if (s.desc > vVert) { vVert = s.desc; dVert = d }
            if (s.dist > vDist) { vDist = s.dist; dDist = d }
            if (s.runs.size > vRuns) { vRuns = s.runs.size; dRuns = d }
            if (s.skiMs > vTime) { vTime = s.skiMs; dTime = d }
            if (s.maxSlope > vSteep) { vSteep = s.maxSlope; dSteep = d }
            for (r in s.runs) if (r.drop > vRun) { vRun = r.drop; dRun = d }
            val top = s.eleMax
            if (top != null && top > vHigh) { vHigh = top; dHigh = d }
        }

        col.addView(recordCard("Höchste Geschwindigkeit", Fmt.kmh(vSp), dSp, C.AC))
        col.addView(recordCard("Meiste Tiefenmeter an einem Tag", Fmt.m(vVert), dVert, C.DN))
        col.addView(recordCard("Grösste Abfahrt am Stück", Fmt.m(vRun.toDouble()), dRun, C.DN))
        col.addView(recordCard("Weiteste Distanz an einem Tag", Fmt.km(vDist), dDist))
        col.addView(recordCard("Meiste Abfahrten an einem Tag", vRuns.toString(), dRuns))
        col.addView(recordCard("Längste Fahrzeit", Fmt.dur(vTime), dTime))
        col.addView(recordCard("Steilste Passage", Fmt.grad(vSteep), dSteep))
        col.addView(recordCard("Höchster Punkt", Fmt.m(if (vHigh < -9000) null else vHigh), dHigh))
        col.addView(Ui.spacer(this, 14))
        return scroll(col)
    }

    private fun recordCard(label: String, value: String, d: Day?, color: Int = C.TX): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, Ui.dp(this, 13), 0, Ui.dp(this, 13))
        if (d != null) {
            row.isClickable = true
            row.setOnClickListener {
                current = d
                dayTab = 0
                dayFrom = 5
                showTab(2)
            }
        }
        val mid = column()
        mid.addView(Ui.text(this, label, 13.5f, C.MU))
        mid.addView(Ui.text(this, value, 20f, color, true))
        if (d != null) mid.addView(Ui.text(this, d.name + ", " + Fmt.datum(d.t), 12f, C.MU))
        row.addView(mid, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (d != null) row.addView(Ui.text(this, "›", 18f, C.AC, true))
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.bottomMargin = 0
        row.layoutParams = lp
        return ruled(row)
    }

    /** Eigener Screen fuer eine Saison: Summen, Balken und alle Tage. */
    private fun seasonDetailScreen(): View {
        val key = currentSeason ?: ALLE
        val list = seasonDays(key)
        val col = column()

        val back = LinearLayout(this)
        back.orientation = LinearLayout.HORIZONTAL
        back.gravity = Gravity.CENTER_VERTICAL
        back.isClickable = true
        back.setOnClickListener { showTab(1) }
        back.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 10))
        val chev = Ui.text(this, "‹", 24f, C.AC, true)
        chev.setPadding(0, 0, Ui.dp(this, 10), Ui.dp(this, 3))
        back.addView(chev)
        val title = if (key == ALLE || key == OHNE_DATUM) key else "Saison $key"
        back.addView(Ui.text(this, title, 19f, C.TX, true))
        col.addView(back)

        if (list.isEmpty()) {
            col.addView(Ui.text(this, "Keine Tage in dieser Saison.", 15f, C.MU))
            return scroll(col)
        }

        var desc = 0.0; var asc = 0.0; var dist = 0.0; var mov = 0L; var runs = 0; var mx = 0.0
        for (d in list) {
            val s = d.stats
            desc += s.desc; asc += s.asc; dist += s.dist; mov += s.movMs
            runs += s.runs.size; if (s.maxSp > mx) mx = s.maxSp
        }

        col.addView(Ui.tileRow(this,
            Ui.tile(this, list.size.toString(), if (list.size == 1) "Tag" else "Tage", C.AC),
            Ui.tile(this, Fmt.m(desc), "Tiefenmeter", C.DN)))
        col.addView(Ui.tileRow(this,
            Ui.tile(this, Fmt.km(dist), "Distanz"),
            Ui.tile(this, Fmt.kmh(mx), "Bestes Tempo", C.AC)))
        col.addView(Ui.tileRow(this,
            Ui.tile(this, runs.toString(), "Abfahrten"),
            Ui.tile(this, Fmt.dur(mov), "Fahrzeit")))
        col.addView(Ui.tileRow(this,
            Ui.tile(this, Fmt.m(desc / list.size), "Ø Tiefenmeter pro Tag"),
            Ui.tile(this, Fmt.m(asc), "Aufstieg", C.UP)))

        if (list.size > 1) {
            val bars = BarsView(this)
            bars.setDays(list.takeLast(10))
            col.addView(Ui.card(this, "Tiefenmeter pro Tag", bars))
        }

        val head = Ui.text(this, if (list.size == 1) "Der Tag" else "Alle Tage", 13f, C.MU, true)
        head.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 8))
        col.addView(head)
        for (d in list.reversed()) col.addView(dayRow(d))
        col.addView(Ui.spacer(this, 14))
        return scroll(col)
    }

    private fun dayRow(d: Day): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, Ui.dp(this, 13), 0, Ui.dp(this, 13))
        row.isClickable = true
        row.setOnClickListener {
            current = d
            dayTab = 0
            dayFrom = if (tab == 4) 4 else 1
            showTab(2)
        }

        val left = column()
        left.addView(Ui.text(this, d.name, 15.5f, C.TX, true))
        left.addView(Ui.text(this,
            Fmt.datum(d.t) + ", " + Fmt.km(d.stats.dist) + ", " + d.stats.runs.size + " Abf.",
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
        lp.bottomMargin = 0
        row.layoutParams = lp
        return ruled(row)
    }

    // ---------- Einzelner Tag, mit vier Reitern ----------

    private fun dayScreen(): View {
        val outer = column()
        val d = current ?: return scroll(outer)

        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(Ui.dp(this, 14), Ui.dp(this, 6), Ui.dp(this, 10), 0)

        val back = Ui.text(this, "‹", 24f, C.AC, true)
        back.setPadding(0, 0, Ui.dp(this, 10), Ui.dp(this, 3))
        back.isClickable = true
        back.setOnClickListener { showTab(dayFrom) }
        top.addView(back)

        val nameView = Ui.text(this, d.name, 19f, C.TX, true)
        nameView.maxLines = 1
        nameView.ellipsize = android.text.TextUtils.TruncateAt.END
        top.addView(nameView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val pencil = Ui.text(this, "✎", 19f, C.AC, true)
        pencil.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8))
        pencil.isClickable = true
        pencil.setOnClickListener { renameDialog(d) { nameView.text = d.name } }
        top.addView(pencil)
        outer.addView(top)

        val sub = Ui.text(this,
            Fmt.datum(d.t) + ", " + Fmt.uhr(d.t) + "–" + Fmt.uhr(d.tEnd), 12.5f, C.MU)
        sub.setPadding(Ui.dp(this, 38), 0, Ui.dp(this, 14), Ui.dp(this, 8))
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

                val noteCol = column()
                if (d.tags.isNotBlank()) {
                    val tg = Ui.text(this, d.tags, 13f, C.AC, true)
                    tg.setPadding(0, 0, 0, Ui.dp(this, 6))
                    noteCol.addView(tg)
                }
                if (d.note.isNotBlank()) {
                    val nt = Ui.text(this, d.note, 14f, C.TX)
                    nt.setPadding(0, 0, 0, Ui.dp(this, 10))
                    noteCol.addView(nt)
                }
                if (d.note.isBlank() && d.tags.isBlank()) {
                    val nt = Ui.text(this,
                        "Noch keine Notiz. Halte fest, wie der Schnee war und mit wem du " +
                            "unterwegs warst – in ein paar Jahren liest du genau das.", 13.5f, C.MU)
                    nt.setPadding(0, 0, 0, Ui.dp(this, 10))
                    noteCol.addView(nt)
                }
                val nb = Ui.button(this,
                    if (d.note.isBlank() && d.tags.isBlank()) "Notiz hinzufügen" else "Notiz bearbeiten",
                    false)
                nb.setOnClickListener { noteDialog(d) { showTab(2) } }
                noteCol.addView(nb)
                col.addView(Ui.card(this, "Notiz", noteCol))

                col.addView(exportRow(d))
            }
            1 -> {
                var usePistes = prefs().getBoolean("pistes", true)
                val map = TrackView(this)
                map.aspect = 1.15f
                map.interactive = true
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

                col.addView(Ui.card(this,
                    "Spur nach Geschwindigkeit eingefärbt, zwei Finger zum Zoomen", map))

                val info = Ui.text(this,
                    "Tippe ins Höhenprofil, um die Stelle auf der Karte zu sehen.", 12.5f, C.MU)
                info.setPadding(0, Ui.dp(this, 6), 0, 0)
                val prof = ChartView(this, C.AC, false, "m ü. M.")
                prof.setValues(s.ele)
                prof.onPick = { i ->
                    map.marker = i
                    val q = d.pts.getOrNull(i)
                    if (q != null) {
                        val hoehe = if (i < s.ele.size && !s.ele[i].isNaN()) s.ele[i] else null
                        val tempo = if (i < s.sp.size && !s.sp[i].isNaN()) s.sp[i] else 0.0
                        info.text = Fmt.uhr(q.t) + ", " + Fmt.m(hoehe) + ", " + Fmt.kmh(tempo)
                    }
                }
                val profBox = column()
                profBox.addView(prof)
                profBox.addView(info)
                col.addView(Ui.card(this, "Höhenprofil", profBox))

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

                val zeit = column()
                zeit.addView(Ui.grid(this, listOf(
                    Ui.tileSmall(this, Fmt.dur(s.skiMs), "Fahrzeit", C.DN),
                    Ui.tileSmall(this, Fmt.dur(s.liftMs), "Im Lift", C.UP),
                    Ui.tileSmall(this, Fmt.dur(s.restMs), "Pause")
                ), 3))
                zeit.addView(Ui.text(this,
                    s.lifts.toString() + (if (s.lifts == 1) " Aufstieg" else " Aufstiege") +
                        ", " + s.runs.size + (if (s.runs.size == 1) " Abfahrt" else " Abfahrten") +
                        ", " + Fmt.dur(s.durMs) + " insgesamt", 12.5f, C.MU))
                col.addView(Ui.card(this, "Zeitaufteilung", zeit))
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

    /** Titel eines Tages aendern - nur ueber den Stift, nicht aus Versehen. */
    private fun renameDialog(d: Day, after: () -> Unit) {
        val input = EditText(this)
        input.setText(d.name)
        input.setTextColor(C.TX)
        input.setHintTextColor(C.MU)
        input.hint = "Name des Tages"
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        input.setSingleLine(true)
        input.setSelection(input.text.length)

        val wrap = FrameLayout(this)
        wrap.setPadding(Ui.dp(this, 22), Ui.dp(this, 8), Ui.dp(this, 22), 0)
        wrap.addView(input)

        dialogBuilder()
            .setTitle("Tag umbenennen")
            .setView(wrap)
            .setPositiveButton("Speichern") { _, _ ->
                d.name = input.text.toString().trim().take(40).ifBlank { "Schneesporttag" }
                Store.save(this, d)
                after()
            }
            .setNegativeButton("Abbrechen", null)
            .show()
    }

    /** Notiz und Bedingungen eines Tages bearbeiten. */
    private fun noteDialog(d: Day, after: () -> Unit) {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(Ui.dp(this, 22), Ui.dp(this, 8), Ui.dp(this, 22), Ui.dp(this, 4))

        val input = EditText(this)
        input.setText(d.note)
        input.hint = "Wie war der Tag? Mit wem unterwegs?"
        input.setTextColor(C.TX)
        input.setHintTextColor(C.MU)
        input.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        input.minLines = 3
        input.gravity = Gravity.TOP
        col.addView(input)

        val alle = listOf("Pulver", "Neuschnee", "Hart", "Sulz", "Eis", "Sonne", "Nebel", "Sturm", "Kalt")
        val gewaehlt = d.tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toMutableSet()
        val lbl = Ui.text(this, "Bedingungen", 12f, C.MU, true)
        lbl.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 8))
        col.addView(lbl)

        val cells = ArrayList<View>()
        for (name in alle) {
            val c = chip(name)
            c.setPadding(Ui.dp(this, 6), Ui.dp(this, 7), Ui.dp(this, 6), Ui.dp(this, 7))
            paintChip(c, gewaehlt.contains(name))
            c.setOnClickListener {
                if (gewaehlt.contains(name)) gewaehlt.remove(name) else gewaehlt.add(name)
                paintChip(c, gewaehlt.contains(name))
            }
            cells.add(c)
        }
        col.addView(Ui.grid(this, cells, 3))

        val wrap = ScrollView(this)
        wrap.addView(col)

        dialogBuilder()
            .setTitle("Notiz zum Tag")
            .setView(wrap)
            .setPositiveButton("Speichern") { _, _ ->
                d.note = input.text.toString().trim().take(500)
                d.tags = alle.filter { gewaehlt.contains(it) }.joinToString(", ")
                Store.save(this, d)
                after()
            }
            .setNegativeButton("Abbrechen", null)
            .show()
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
            dialogBuilder()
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

    /** Zeile ohne Kasten, unten von einer Haarlinie geschlossen. */
    private fun ruled(inner: View): LinearLayout {
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL
        if (Ui.cards) {
            inner.setPadding(Ui.dp(this, 12), inner.paddingTop, Ui.dp(this, 12), inner.paddingBottom)
            inner.background = Ui.roundBg(this, C.CARD, 14, 1)
            wrap.addView(inner)
            wrap.addView(Ui.spacer(this, 9))
        } else {
            wrap.addView(inner)
            wrap.addView(Ui.rule(this))
        }
        wrap.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        return wrap
    }

    private fun prefs() = getSharedPreferences("schneetrack", MODE_PRIVATE)

    /** Gewaehlte Palette, bei Tagesautomatik tagsueber die helle. */
    private fun effectiveTheme(): Int {
        val base = prefs().getInt("theme", C.GRAPHIT)
        if (!prefs().getBoolean("autoLight", false)) return base
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        return if (h in 8..16) C.SCHNEE else base
    }

    /** Dialoge passen sich der Palette an, sonst wird Text unlesbar. */
    private fun dialogBuilder(): AlertDialog.Builder =
        if (C.light) AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
        else AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)

    // ---------- Einstellungen ----------

    private fun sectionTitle(s: String): TextView {
        val t = Ui.text(this, s.uppercase(), 11.5f, C.MU, true)
        t.setPadding(0, Ui.dp(this, 18), 0, Ui.dp(this, 8))
        return t
    }

    private fun chipRow(labels: List<String>, active: Int, onPick: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        for ((i, lab) in labels.withIndex()) {
            val t = chip(lab)
            paintChip(t, i == active)
            t.setOnClickListener { onPick(i) }
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            if (i > 0) lp.marginStart = Ui.dp(this, 7)
            row.addView(t, lp)
        }
        return row
    }

    private fun settingsScreen(): View {
        val col = column()
        val sp = prefs()

        col.addView(sectionTitle("Gestaltung"))
        col.addView(chipRow(listOf("Kacheln", "Linien"), if (Ui.cards) 0 else 1) { pick ->
            val wantCards = pick == 0
            if (wantCards != Ui.cards) {
                sp.edit().putBoolean("cards", wantCards).apply()
                recreate()
            }
        })
        col.addView(Ui.text(this,
            "Kacheln fassen jeden Wert in einen eigenen Rahmen. Linien stellen die " +
                "Zahlen frei und trennen sie nur durch feine Striche.", 12.5f, C.MU))

        col.addView(sectionTitle("Darstellung"))
        val theme = sp.getInt("theme", C.GRAPHIT)
        col.addView(chipRow(listOf("Graphit", "Tanne", "Ziegel", "Schnee", "Nachtblau"), theme) { pick ->
            if (pick != theme) {
                sp.edit().putInt("theme", pick).apply()
                recreate()
            }
        })

        val auto = Switch(this)
        auto.text = "Tagsüber Schnee (8 bis 17 Uhr)"
        auto.setTextColor(C.TX)
        auto.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 2))
        auto.isChecked = sp.getBoolean("autoLight", false)
        auto.setOnCheckedChangeListener { _, on ->
            sp.edit().putBoolean("autoLight", on).apply()
            recreate()
        }
        col.addView(auto)
        col.addView(Ui.text(this,
            "Schnee ist für Sonne und Blendung gemacht, die dunklen Paletten für " +
                "Abende und Gondelfahrten.", 12.5f, C.MU))

        col.addView(sectionTitle("Energiesparen"))
        val limitRow = LinearLayout(this)
        limitRow.orientation = LinearLayout.VERTICAL

        val sw = Switch(this)
        sw.text = "Sparmodus automatisch einschalten"
        sw.setTextColor(C.TX)
        sw.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4))
        sw.isChecked = sp.getBoolean("eco", false)
        sw.setOnCheckedChangeListener { _, on ->
            sp.edit().putBoolean("eco", on).apply()
            limitRow.visibility = if (on) View.VISIBLE else View.GONE
        }
        col.addView(sw)

        val limits = listOf(10, 20, 30, 40)
        val cur = limits.indexOf(sp.getInt("ecoLimit", 20)).let { if (it < 0) 1 else it }
        val lbl = Ui.text(this, "Einschalten ab Akkustand", 12.5f, C.MU)
        lbl.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 6))
        limitRow.addView(lbl)
        limitRow.addView(chipRow(limits.map { "$it %" }, cur) { pick ->
            sp.edit().putInt("ecoLimit", limits[pick]).apply()
            container.removeAllViews()
            container.addView(settingsScreen(), FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        })
        limitRow.visibility = if (sw.isChecked) View.VISIBLE else View.GONE
        col.addView(limitRow)

        val pause = Switch(this)
        pause.text = "Bei Stillstand automatisch pausieren"
        pause.setTextColor(C.TX)
        pause.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 2))
        pause.isChecked = sp.getBoolean("autoPause", true)
        pause.setOnCheckedChangeListener { _, on -> sp.edit().putBoolean("autoPause", on).apply() }
        col.addView(pause)
        col.addView(Ui.text(this,
            "Bewegt sich zehn Minuten lang nichts, hält die Aufnahme an und läuft bei " +
                "Bewegung von selbst weiter. Mittagspausen zählen dann nicht zur Fahrzeit.",
            12.5f, C.MU))

        val ecoInfo = Ui.text(this,
            "Im Sparmodus fragt die App die Position nur noch alle fünf Sekunden " +
                "statt jede Sekunde ab und erst ab acht Metern Bewegung, lädt keine " +
                "Kartenkacheln mehr und aktualisiert die Benachrichtigung seltener. " +
                "Die Aufzeichnung läuft weiter, wird aber etwas grober. Sie schaltet " +
                "sich selbst wieder ab, sobald du lädst.", 12.5f, C.MU)
        ecoInfo.setPadding(0, Ui.dp(this, 8), 0, 0)
        col.addView(ecoInfo)

        col.addView(sectionTitle("Alte Skitage importieren"))
        val imp = Ui.button(this, "GPX-Dateien auswählen", true)
        imp.setOnClickListener { pickGpx() }
        col.addView(imp)
        col.addView(Ui.text(this,
            "Mehrere Dateien auf einmal möglich. Funktioniert mit Exporten aus " +
                "Ski Tracks, Strava, Garmin Connect und Komoot.", 12.5f, C.MU))

        col.addView(sectionTitle("Sicherung"))
        val ex = Ui.button(this, "Alle Tage sichern", true)
        ex.setOnClickListener {
            val p = Backup.export(this)
            if (p != null) toast("Gesichert unter " + p)
            else toast("Es gibt noch nichts zu sichern.")
        }
        col.addView(ex)
        val im = Ui.button(this, "Sicherung einlesen", false)
        im.setOnClickListener { pickZip() }
        col.addView(im)
        col.addView(Ui.text(this,
            "Die Sicherung ist eine ZIP-Datei in den Downloads und enthält alle Tage " +
                "mit Namen, Notizen und GPS-Punkten. Kopiere sie gelegentlich vom Handy " +
                "weg – deinstallierst du die App, sind die Daten sonst verloren.",
            12.5f, C.MU))

        col.addView(sectionTitle("Speicher"))
        val trashCount = Store.trash(this).size
        col.addView(linkCard("Papierkorb",
            if (trashCount == 0) "Leer" else "$trashCount gelöschte Tage, 30 Tage aufbewahrt"
        ) { showTab(6) })
        val cache = cacheSize()
        val clr = Ui.button(this, "Karten-Zwischenspeicher leeren (" + cache + ")", false)
        clr.setOnClickListener {
            val dir = java.io.File(cacheDir, "tiles")
            dir.listFiles()?.forEach { it.delete() }
            toast("Zwischenspeicher geleert.")
            showTab(3)
        }
        col.addView(clr)
        col.addView(Ui.text(this,
            days.size.toString() + " gespeicherte Schneesporttage", 12.5f, C.MU))
        col.addView(Ui.spacer(this, 20))
        return scroll(col)
    }

    private fun trashScreen(): View {
        val col = column()

        val back = LinearLayout(this)
        back.orientation = LinearLayout.HORIZONTAL
        back.gravity = Gravity.CENTER_VERTICAL
        back.isClickable = true
        back.setOnClickListener { showTab(3) }
        back.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 12))
        val chev = Ui.text(this, "‹", 24f, C.AC, true)
        chev.setPadding(0, 0, Ui.dp(this, 10), Ui.dp(this, 3))
        back.addView(chev)
        back.addView(Ui.text(this, "Papierkorb", 19f, C.TX, true))
        col.addView(back)

        val list = Store.trash(this)
        if (list.isEmpty()) {
            col.addView(Ui.text(this,
                "Der Papierkorb ist leer. Gelöschte Tage landen hier und werden nach " +
                    "30 Tagen endgültig entfernt.", 14f, C.MU))
            return scroll(col)
        }

        col.addView(Ui.text(this,
            "Gelöschte Tage werden 30 Tage aufbewahrt.", 12.5f, C.MU))
        col.addView(Ui.spacer(this, 10))

        for ((d, when_) in list) {
            val box = column()
            box.setPadding(0, Ui.dp(this, 13), 0, Ui.dp(this, 13))
            box.addView(Ui.text(this, d.name, 15.5f, C.TX, true))
            box.addView(Ui.text(this,
                Fmt.datum(d.t) + ", " + Fmt.m(d.stats.desc) + " abwärts", 12.5f, C.MU))
            box.addView(Ui.text(this, "Gelöscht am " + Fmt.datum(when_), 12f, C.MU))

            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.setPadding(0, Ui.dp(this, 8), 0, 0)
            val back2 = Ui.button(this, "Wiederherstellen", false)
            back2.setOnClickListener {
                if (Store.untrash(this, d.id)) {
                    days = Store.load(this)
                    toast(d.name + " ist wieder da.")
                } else toast("Hat nicht geklappt.")
                showTab(6)
            }
            val away = Ui.button(this, "Endgültig", false, C.DN)
            away.setOnClickListener {
                dialogBuilder()
                    .setTitle("Endgültig löschen?")
                    .setMessage(d.name + " kann danach nicht mehr geholt werden.")
                    .setPositiveButton("Löschen") { _, _ ->
                        Store.purgeFromTrash(this, d.id)
                        showTab(6)
                    }
                    .setNegativeButton("Abbrechen", null)
                    .show()
            }
            val lpA = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            lpA.marginEnd = Ui.dp(this, 5)
            val lpB = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            lpB.marginStart = Ui.dp(this, 5)
            row.addView(back2, lpA)
            row.addView(away, lpB)
            box.addView(row)

            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.bottomMargin = Ui.dp(this, 9)
            box.layoutParams = lp
            col.addView(box)
        }

        val empty = Ui.button(this, "Papierkorb leeren", false, C.DN)
        empty.setOnClickListener {
            dialogBuilder()
                .setTitle("Papierkorb leeren?")
                .setMessage("Alle " + list.size + " Einträge werden endgültig gelöscht.")
                .setPositiveButton("Leeren") { _, _ ->
                    Store.emptyTrash(this)
                    showTab(6)
                }
                .setNegativeButton("Abbrechen", null)
                .show()
        }
        col.addView(empty)
        col.addView(Ui.spacer(this, 14))
        return scroll(col)
    }

    private fun cacheSize(): String {
        var bytes = 0L
        java.io.File(cacheDir, "tiles").listFiles()?.forEach { bytes += it.length() }
        return if (bytes < 1024 * 1024) (bytes / 1024).toString() + " KB"
        else Fmt.num(bytes / 1024.0 / 1024.0, 1) + " MB"
    }

    // ---------- GPX einlesen ----------

    private fun pickGpx() {
        try {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "*/*"
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            startActivityForResult(i, REQ_GPX)
        } catch (e: Exception) {
            toast("Dateiauswahl konnte nicht geöffnet werden.")
        }
    }

    private fun pickZip() {
        try {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "*/*"
            startActivityForResult(i, REQ_ZIP)
        } catch (e: Exception) {
            toast("Dateiauswahl konnte nicht geöffnet werden.")
        }
    }

    private fun displayName(uri: Uri): String {
        try {
            contentResolver.query(uri, null, null, null, null)?.use { cur ->
                val idx = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cur.moveToFirst()) {
                    return cur.getString(idx).substringBeforeLast(".").take(40)
                }
            }
        } catch (e: Exception) {
        }
        return "Importierter Tag"
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (res != RESULT_OK || data == null) return

        if (req == REQ_ZIP) {
            val uri = data.data
            if (uri == null) {
                toast("Keine Datei gewählt.")
                return
            }
            try {
                val n = contentResolver.openInputStream(uri)?.use { Backup.restore(this, it) } ?: 0
                days = Store.load(this)
                toast(if (n > 0) "$n Tage eingelesen." else "Keine Tage in dieser Datei gefunden.")
                showTab(1)
            } catch (e: Exception) {
                toast("Sicherung konnte nicht gelesen werden.")
            }
            return
        }

        if (req != REQ_GPX) return

        val uris = ArrayList<Uri>()
        data.clipData?.let { cd -> for (i in 0 until cd.itemCount) uris.add(cd.getItemAt(i).uri) }
        data.data?.let { uris.add(it) }
        if (uris.isEmpty()) return

        var ok = 0
        var ohneZeit = 0
        val fehler = ArrayList<String>()
        var last: Day? = null
        for (u in uris) {
            val name = displayName(u)
            try {
                val ins = contentResolver.openInputStream(u)
                    ?: throw IllegalArgumentException("nicht lesbar")
                val imported = ins.use { Gpx.parse(it) }
                if (imported.pts.size < 10) {
                    fehler.add("$name: zu wenig Punkte")
                    continue
                }
                if (!imported.hadTimes) ohneZeit++
                val gebiet = Resorts.nearest(imported.pts)
                val label = if (gebiet != null && imported.hadTimes)
                    gebiet + ", " + Fmt.tag(imported.pts[0].t) else name
                val d = Day(Store.newId(), label, imported.pts)
                Store.save(this, d)
                last = d
                ok++
            } catch (e: Exception) {
                fehler.add(name + ": " + (e.message ?: "nicht lesbar"))
            }
        }

        days = Store.load(this)
        val msg = StringBuilder()
        msg.append(if (ok == 1) "1 Tag importiert." else "$ok Tage importiert.")
        if (ohneZeit > 0) msg.append(" $ohneZeit davon ohne Zeitstempel – dort fehlen Geschwindigkeit und Dauer.")
        if (fehler.isNotEmpty()) msg.append("\n\nNicht gelesen:\n" + fehler.joinToString("\n"))

        if (fehler.isEmpty()) {
            toast(msg.toString())
        } else {
            dialogBuilder().setTitle("Import").setMessage(msg.toString())
                .setPositiveButton("Verstanden", null).show()
        }

        if (ok > 0 && last != null) {
            current = last
            dayTab = 0
            dayFrom = 1
            showTab(2)
        } else {
            showTab(1)
        }
    }

    /** Umschalter zwischen Basiskarte und Pistenebene. */
    private fun chip(label: String): TextView {
        val t = Ui.text(this, label, 13f, C.MU, true)
        t.gravity = Gravity.CENTER
        t.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8))
        t.isClickable = true
        return t
    }

    private fun paintChip(t: TextView, on: Boolean) {
        t.setTextColor(if (on) C.BG else C.MU)
        t.background = Ui.roundBg(this, if (on) C.AC else C.BG, if (Ui.cards) 20 else 3, if (on) 0 else 1)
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
        dialogBuilder()
            .setTitle("Unterbrochene Aufnahme")
            .setMessage("Es liegen ${live.size} GPS-Punkte vom ${Fmt.datum(live[0].t)} bereit. Als Tag speichern?")
            .setPositiveButton("Speichern") { _, _ ->
                val dd = Day(Store.newId(), "Wiederhergestellt " + Fmt.tag(live[0].t), live)
                Store.save(this, dd)
                Store.clearLive(this)
                days = Store.load(this)
                current = dd
                dayTab = 0
                dayFrom = 1
                showTab(2)
            }
            .setNegativeButton("Verwerfen") { _, _ -> Store.clearLive(this) }
            .show()
    }
}
