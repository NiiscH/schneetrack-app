package ch.schneetrack

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.LruCache
import android.util.TypedValue
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sin

object C {

    const val GRAPHIT = 0
    const val TANNE = 1
    const val ZIEGEL = 2
    const val SCHNEE = 3
    const val NACHT = 4

    var BG = 0xFF17181A.toInt()
    var CARD = 0xFF1F2124.toInt()
    var CARD2 = 0xFF26282C.toInt()
    var LINE = 0xFF33373D.toInt()
    var TX = 0xFFECEEF0.toInt()
    var MU = 0xFF8C939B.toInt()

    /** Signalfarben nach dem Pistensystem: rot abwaerts, blau aufwaerts. */
    var AC = 0xFF2E7FD1.toInt()
    var DN = 0xFFD8402C.toInt()
    var UP = 0xFF2E7FD1.toInt()

    var light = false
        private set

    fun theme(which: Int) {
        light = which == SCHNEE
        when (which) {
            TANNE -> {
                BG = 0xFF141916.toInt(); CARD = 0xFF1C2320.toInt(); CARD2 = 0xFF232B27.toInt()
                LINE = 0xFF2F3A34.toInt(); TX = 0xFFE8EEEA.toInt(); MU = 0xFF8A968F.toInt()
                AC = 0xFF4E9E6A.toInt(); DN = 0xFFD8402C.toInt(); UP = 0xFF4E9E6A.toInt()
            }
            ZIEGEL -> {
                BG = 0xFF1A1514.toInt(); CARD = 0xFF241D1B.toInt(); CARD2 = 0xFF2C2321.toInt()
                LINE = 0xFF3D302C.toInt(); TX = 0xFFF0EAE8.toInt(); MU = 0xFF9A8D88.toInt()
                AC = 0xFFC9603F.toInt(); DN = 0xFFD8402C.toInt(); UP = 0xFFB08A5E.toInt()
            }
            SCHNEE -> {
                // Firn im Schatten: kuehles Papiergrau, dunkle Tinte, hoher Kontrast
                BG = 0xFFE6E9EC.toInt(); CARD = 0xFFF7F8FA.toInt(); CARD2 = 0xFFDCE1E6.toInt()
                LINE = 0xFFB5BDC6.toInt(); TX = 0xFF14181C.toInt(); MU = 0xFF5B646D.toInt()
                AC = 0xFF1A5FA8.toInt(); DN = 0xFFB92D1B.toInt(); UP = 0xFF1A5FA8.toInt()
            }
            NACHT -> {
                BG = 0xFF070C13.toInt(); CARD = 0xFF121B26.toInt(); CARD2 = 0xFF18222F.toInt()
                LINE = 0xFF27364A.toInt(); TX = 0xFFE9EFF7.toInt(); MU = 0xFF8EA0B8.toInt()
                AC = 0xFF38BDF8.toInt(); DN = 0xFFFB7185.toInt(); UP = 0xFF34D399.toInt()
            }
            else -> {
                BG = 0xFF17181A.toInt(); CARD = 0xFF1F2124.toInt(); CARD2 = 0xFF26282C.toInt()
                LINE = 0xFF33373D.toInt(); TX = 0xFFECEEF0.toInt(); MU = 0xFF8C939B.toInt()
                AC = 0xFF2E7FD1.toInt(); DN = 0xFFD8402C.toInt(); UP = 0xFF2E7FD1.toInt()
            }
        }
    }

    /** Farbverlauf langsam bis schnell auf der Karte, von der Palette unabhaengig. */
    private val STOPS = intArrayOf(
        0xFF2563EB.toInt(), 0xFF06B6D4.toInt(), 0xFF22C55E.toInt(),
        0xFFEAB308.toInt(), 0xFFF97316.toInt(), 0xFFEF4444.toInt()
    )

    fun speed(ratio: Double): Int {
        val r = ratio.coerceIn(0.0, 1.0)
        val x = r * (STOPS.size - 1)
        val i = floor(x).toInt().coerceAtMost(STOPS.size - 2)
        val f = (x - i).toFloat()
        val a = STOPS[i]
        val b = STOPS[i + 1]
        fun mix(sh: Int): Int {
            val av = (a shr sh) and 0xFF
            val bv = (b shr sh) and 0xFF
            return (av + (bv - av) * f).toInt()
        }
        return Color.rgb(mix(16), mix(8), mix(0))
    }
}

object Ui {

    private val CONDENSED = android.graphics.Typeface.create(
        "sans-serif-condensed", android.graphics.Typeface.BOLD
    )

    /** true: Werte sitzen in Kacheln. false: getrennt durch Haarlinien. */
    var cards = true

    /** Messwert in der jeweils gewaehlten Formensprache. */
    private fun value(c: Context, s: String, size: Float, color: Int): TextView =
        if (cards) text(c, s, size * 0.87f, color, true) else num(c, s, size, color)

    private fun surfaceBg(c: Context, surface: Int, radius: Int): android.graphics.drawable.GradientDrawable? =
        if (cards) roundBg(c, surface, radius, 1) else null

    fun dp(c: Context, v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), c.resources.displayMetrics
    ).toInt()

    fun text(c: Context, s: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val t = TextView(c)
        t.text = s
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        t.setTextColor(color)
        if (bold) t.setTypeface(t.typeface, android.graphics.Typeface.BOLD)
        return t
    }

    /** Messwert: Schmalschnitt, fett, eng gesetzt. Das Motiv der Oberflaeche. */
    fun num(c: Context, s: String, size: Float, color: Int): TextView {
        val t = TextView(c)
        t.text = s
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        t.setTextColor(color)
        t.typeface = CONDENSED
        t.letterSpacing = -0.025f
        t.includeFontPadding = false
        return t
    }

    /** Beschriftung: klein, grau, normale Schreibweise. */
    fun label(c: Context, s: String): TextView {
        val t = text(c, s, 12.5f, C.MU)
        t.setPadding(0, dp(c, 2), 0, 0)
        return t
    }

    /** Haarlinie als Trennung statt Rahmen. */
    fun rule(c: Context, top: Int = 0, bottom: Int = 0): View {
        val v = View(c)
        v.setBackgroundColor(C.LINE)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1) / 2))
        lp.topMargin = dp(c, top)
        lp.bottomMargin = dp(c, bottom)
        v.layoutParams = lp
        return v
    }

    fun roundBg(c: Context, color: Int, radius: Int, stroke: Int = 0): android.graphics.drawable.GradientDrawable {
        val g = android.graphics.drawable.GradientDrawable()
        g.cornerRadius = dp(c, radius).toFloat()
        g.setColor(color)
        if (stroke > 0) g.setStroke(Math.max(1, dp(c, 1) / 2), C.LINE)
        return g
    }

    /** Der fuehrende Wert eines Bildschirms, ueber die volle Breite. */
    fun lead(c: Context, v: String, lbl: String, color: Int): LinearLayout {
        val b = LinearLayout(c)
        b.orientation = LinearLayout.VERTICAL
        b.setPadding(0, dp(c, 10), 0, dp(c, 12))
        b.addView(value(c, v, 52f, color))
        b.addView(label(c, lbl))
        return b
    }

    /** Wert mit Beschriftung darunter, ohne Kasten. */
    fun tile(c: Context, v: String, lbl: String, color: Int = C.TX): LinearLayout {
        val b = LinearLayout(c)
        b.orientation = LinearLayout.VERTICAL
        if (cards) {
            b.background = surfaceBg(c, C.CARD2, 14)
            b.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10))
        } else {
            b.setPadding(0, dp(c, 11), 0, dp(c, 12))
        }
        b.addView(value(c, v, 26f, color))
        b.addView(label(c, lbl))
        return b
    }

    fun tileSmall(c: Context, v: String, lbl: String, color: Int = C.TX): LinearLayout {
        val b = LinearLayout(c)
        b.orientation = LinearLayout.VERTICAL
        if (cards) {
            b.gravity = Gravity.CENTER
            b.background = surfaceBg(c, C.CARD2, 12)
            b.setPadding(dp(c, 5), dp(c, 9), dp(c, 5), dp(c, 9))
        } else {
            b.setPadding(0, dp(c, 9), 0, dp(c, 10))
        }
        val t = value(c, v, 19f, color)
        t.maxLines = 1
        if (cards) t.gravity = Gravity.CENTER
        b.addView(t)
        val l = label(c, lbl)
        l.maxLines = 1
        l.ellipsize = android.text.TextUtils.TruncateAt.END
        if (cards) l.gravity = Gravity.CENTER
        b.addView(l)
        return b
    }

    /** Zwei Werte nebeneinander, darunter eine Haarlinie. */
    fun tileRow(c: Context, a: View, b: View?): LinearLayout {
        val wrap = LinearLayout(c)
        wrap.orientation = LinearLayout.VERTICAL
        val row = LinearLayout(c)
        row.orientation = LinearLayout.HORIZONTAL
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.marginEnd = dp(c, if (cards) 10 else 14)
        row.addView(a, lp)
        row.addView(b ?: View(c), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        wrap.addView(row)
        if (cards) wrap.addView(spacer(c, 10)) else wrap.addView(rule(c))
        val outer = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        wrap.layoutParams = outer
        return wrap
    }

    /** Abschnitt: Haarlinie, kleine Ueberschrift, Inhalt. Kein Kasten. */
    fun card(c: Context, title: String?, content: View): LinearLayout {
        val b = LinearLayout(c)
        b.orientation = LinearLayout.VERTICAL
        if (cards) {
            b.background = surfaceBg(c, C.CARD, 16)
            b.setPadding(dp(c, 12), dp(c, 12), dp(c, 12), dp(c, 12))
        } else {
            b.setPadding(0, dp(c, 18), 0, 0)
        }
        if (title != null) {
            val t = text(c, title, 12.5f, C.MU, cards)
            t.setPadding(0, 0, 0, dp(c, 9))
            b.addView(t)
        }
        b.addView(content)
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.bottomMargin = dp(c, if (cards) 12 else 4)
        b.layoutParams = lp
        return b
    }

    fun button(c: Context, label: String, filled: Boolean, color: Int = C.AC): TextView {
        val b = text(c, label, 15.5f, if (filled) C.BG else color, true)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(c, 14), dp(c, 14), dp(c, 14), dp(c, 14))
        val r = if (cards) 14 else 3
        b.background = if (filled) roundBg(c, color, r) else roundBg(c, C.BG, r, 1)
        b.isClickable = true
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.bottomMargin = dp(c, 9)
        b.layoutParams = lp
        return b
    }

    fun spacer(c: Context, h: Int): View {
        val v = View(c)
        v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, h))
        return v
    }

    /**
     * Grosse Kachel des Aufnahmebildschirms: Wert mit Einheit, darunter die
     * Beschriftung und bis zu zwei Nebenwerte. Die Werte tragen ein Tag,
     * damit sie einzeln aktualisiert werden koennen.
     */
    fun bigTile(
        c: Context, arrow: String, label: String, unit: String, valueTag: String,
        sub1: Pair<String, String>? = null, sub2: Pair<String, String>? = null,
        valueColor: Int = C.TX
    ): LinearLayout {
        val box = LinearLayout(c)
        box.orientation = LinearLayout.VERTICAL
        if (cards) {
            box.background = surfaceBg(c, C.CARD, 14)
            box.setPadding(dp(c, 10), dp(c, 9), dp(c, 10), dp(c, 10))
            val head = text(c, (if (arrow.isEmpty()) "" else "$arrow ") + label, 11.5f, C.MU, true)
            box.addView(head)
        } else {
            box.setPadding(0, dp(c, 10), 0, dp(c, 10))
        }

        val vrow = LinearLayout(c)
        vrow.orientation = LinearLayout.HORIZONTAL
        vrow.gravity = Gravity.BOTTOM
        val v = value(c, "0", 30f, valueColor)
        v.tag = valueTag
        vrow.addView(v)
        val u = text(c, unit, 12.5f, C.MU)
        u.setPadding(dp(c, 4), 0, 0, dp(c, 3))
        vrow.addView(u)
        box.addView(vrow)
        if (!cards) box.addView(label(c, label))

        for (sub in listOf(sub1, sub2)) {
            if (sub == null) continue
            val r = LinearLayout(c)
            r.orientation = LinearLayout.HORIZONTAL
            r.setPadding(0, dp(c, 5), 0, 0)
            r.addView(
                text(c, sub.first, 12f, C.MU),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            val rv = value(c, "0", 13f, C.TX)
            rv.tag = sub.second
            r.addView(rv)
            box.addView(r)
        }
        return box
    }

    fun smallTile(c: Context, lbl: String, valueTag: String, color: Int = C.TX): LinearLayout {
        val b = LinearLayout(c)
        b.orientation = LinearLayout.VERTICAL
        if (cards) {
            b.gravity = Gravity.CENTER
            b.background = surfaceBg(c, C.CARD, 14)
            b.setPadding(dp(c, 5), dp(c, 9), dp(c, 5), dp(c, 10))
            val l = text(c, lbl, 11f, C.MU, true)
            l.gravity = Gravity.CENTER
            b.addView(l)
            val v = value(c, "0", 23f, color)
            v.tag = valueTag
            v.gravity = Gravity.CENTER
            b.addView(v)
        } else {
            b.setPadding(0, dp(c, 10), 0, dp(c, 10))
            val v = value(c, "0", 23f, color)
            v.tag = valueTag
            b.addView(v)
            b.addView(label(c, lbl))
        }
        return b
    }

    fun miniTile(c: Context, lbl: String, content: View): LinearLayout {
        val b = LinearLayout(c)
        b.orientation = LinearLayout.VERTICAL
        if (cards) {
            b.gravity = Gravity.CENTER
            b.background = surfaceBg(c, C.CARD2, 12)
            b.setPadding(dp(c, 5), dp(c, 7), dp(c, 5), dp(c, 7))
            val l = text(c, lbl, 10f, C.MU, true)
            l.gravity = Gravity.CENTER
            b.addView(l)
            b.addView(content)
        } else {
            b.setPadding(0, dp(c, 8), 0, dp(c, 8))
            b.addView(content)
            b.addView(label(c, lbl))
        }
        return b
    }

    /** Werte in Spalten, jede Zeile unten von einer Haarlinie geschlossen. */
    fun grid(c: Context, cells: List<View>, columns: Int): LinearLayout {
        val col = LinearLayout(c)
        col.orientation = LinearLayout.VERTICAL
        var i = 0
        while (i < cells.size) {
            val row = LinearLayout(c)
            row.orientation = LinearLayout.HORIZONTAL
            for (k in 0 until columns) {
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                if (k < columns - 1) lp.marginEnd = dp(c, if (cards) 9 else 12)
                row.addView(if (i + k < cells.size) cells[i + k] else View(c), lp)
            }
            col.addView(row)
            if (cards) col.addView(spacer(c, 9)) else col.addView(rule(c))
            i += columns
        }
        return col
    }

    /** Runder Hintergrund, nur noch fuer den Aufnahmeknopf. */
    fun circle(c: Context, color: Int): android.graphics.drawable.GradientDrawable {
        val g = android.graphics.drawable.GradientDrawable()
        g.shape = android.graphics.drawable.GradientDrawable.OVAL
        g.setColor(color)
        return g
    }

    fun fab(c: Context, glyph: String, bg: Int): TextView {
        val b = text(c, glyph, 23f, C.BG, true)
        b.gravity = Gravity.CENTER
        b.background = circle(c, bg)
        b.elevation = dp(c, 5).toFloat()
        b.isClickable = true
        return b
    }
}

/** Vier Balken, die die GPS-Signalstaerke zeigen. */
class GpsBarsView(c: Context) : View(c) {

    var level = 0
        set(v) {
            field = v
            invalidate()
        }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(Ui.dp(context, 48), Ui.dp(context, 22))
    }

    override fun onDraw(cv: Canvas) {
        val bw = width / 7f
        val gap = bw * 1.7f
        for (i in 0 until 4) {
            val hh = height * (0.3f + i * 0.22f)
            p.color = if (i < level) C.AC else C.LINE
            cv.drawRect(i * gap, height - hh, i * gap + bw, height.toFloat(), p)
        }
    }
}

/**
 * Holt Kartenkacheln und legt sie in einen Zwischenspeicher: erst im
 * Arbeitsspeicher, dann auf der Platte. Ohne Netz bleibt es beim dunklen
 * Hintergrund. Die Pisten-Ebene von OpenSnowMap ist durchsichtig und wird
 * ueber die Basiskarte gelegt; ihre Adresse hat sich mehrfach geaendert,
 * darum werden die bekannten der Reihe nach probiert.
 */
object Tiles {

    const val SIZE = 256
    private const val AGENT = "SchneeTrack/1.0 (persoenlicher Schneesport-Tracker)"

    private val BASE = arrayOf("https://tile.openstreetmap.org/%d/%d/%d.png")
    private val PISTES = arrayOf(
        "https://tiles.opensnowmap.org/pistes/%d/%d/%d.png",
        "https://www.opensnowmap.org/tiles-pistes/%d/%d/%d.png",
        "https://www.opensnowmap.org/pistes/%d/%d/%d.png"
    )

    /** Welche Pisten-Adresse geantwortet hat; -1 heisst noch unbekannt. */
    @Volatile
    private var pisteUrl = -1

    /** Steht auf true, sobald keine der Pisten-Adressen erreichbar war. */
    @Volatile
    var pistesUnavailable = false
        private set

    private val mem = LruCache<String, Bitmap>(120)
    private val pending = java.util.Collections.synchronizedSet(HashSet<String>())
    private val pool = java.util.concurrent.Executors.newFixedThreadPool(3)

    private fun key(piste: Boolean, z: Int, x: Int, y: Int) =
        (if (piste) "p" else "b") + "_${z}_${x}_$y"

    /** Gibt die Kachel zurueck, sonst null und laedt sie im Hintergrund nach. */
    fun get(c: Context, z: Int, x: Int, y: Int, piste: Boolean, done: () -> Unit): Bitmap? {
        val k = key(piste, z, x, y)
        mem.get(k)?.let { return it }
        if (piste && pistesUnavailable) return null
        if (!pending.add(k)) return null
        val dir = java.io.File(c.cacheDir, "tiles")
        pool.execute {
            try {
                if (!dir.exists()) dir.mkdirs()
                val f = java.io.File(dir, "$k.png")
                var bytes: ByteArray? = if (f.exists()) f.readBytes() else null

                if (bytes == null) {
                    val templates = if (piste) PISTES else BASE
                    val order: IntArray =
                        if (piste && pisteUrl >= 0) intArrayOf(pisteUrl)
                        else IntArray(templates.size) { it }
                    for (idx in order) {
                        try {
                            val u = String.format(templates[idx], z, x, y)
                            val con = java.net.URL(u).openConnection() as java.net.HttpURLConnection
                            con.setRequestProperty("User-Agent", AGENT)
                            con.connectTimeout = 8000
                            con.readTimeout = 12000
                            val got = con.inputStream.use { ins -> ins.readBytes() }
                            con.disconnect()
                            if (got.size > 100) {
                                bytes = got
                                if (piste) pisteUrl = idx
                                break
                            }
                        } catch (e: Exception) {
                            // naechste Adresse versuchen
                        }
                    }
                    if (bytes == null && piste && pisteUrl < 0) pistesUnavailable = true
                    bytes?.let { b -> try { f.writeBytes(b) } catch (e: Exception) { } }
                }

                val bm = bytes?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size) }
                if (bm != null) {
                    mem.put(k, bm)
                    done()
                }
            } catch (e: Exception) {
                // kein Netz: stiller Rueckfall auf den dunklen Hintergrund
            } finally {
                pending.remove(k)
            }
        }
        return null
    }

    fun lonToX(lon: Double, z: Int): Double = (lon + 180.0) / 360.0 * (1 shl z) * SIZE
    fun latToY(lat: Double, z: Int): Double {
        val s = sin(Math.toRadians(lat)).coerceIn(-0.9999, 0.9999)
        return (0.5 - ln((1 + s) / (1 - s)) / (4 * Math.PI)) * (1 shl z) * SIZE
    }
}

/**
 * Zeichnet den Track von oben auf eine Karte, eingefaerbt nach
 * Geschwindigkeit. Mit zwei Fingern laesst sich zoomen, mit einem schieben,
 * Doppeltippen setzt zurueck.
 */
class TrackView(c: Context) : View(c) {

    private var pts: List<Pt> = emptyList()
    private var sp: DoubleArray = DoubleArray(0)
    private var maxSp = 1.0
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    var aspect = 0.72f
        set(v) {
            field = v
            requestLayout()
        }

    var withMap = true

    var pistes = true
        set(v) {
            field = v
            invalidate()
        }

    /** Zoomen und Schieben nur dort erlauben, wo es nicht beim Blaettern stoert. */
    var interactive = false

    /** Punkt, der hervorgehoben wird; -1 fuer keinen. */
    var marker = -1
        set(v) {
            field = v
            invalidate()
        }

    private var userScale = 1f
    private var panX = 0f
    private var panY = 0f
    private var lastX = 0f
    private var lastY = 0f

    private val scaleDet = ScaleGestureDetector(c,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                userScale = (userScale * d.scaleFactor).coerceIn(1f, 16f)
                if (userScale <= 1.01f) {
                    panX = 0f
                    panY = 0f
                }
                invalidate()
                return true
            }
        })

    private val tapDet = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            userScale = 1f
            panX = 0f
            panY = 0f
            invalidate()
            return true
        }
    })

    fun setTrack(points: List<Pt>, stats: Stats) {
        pts = points
        sp = stats.sp
        maxSp = if (stats.maxSp > 0.5) stats.maxSp else 1.0
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, (width * aspect).toInt())
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!interactive) return false
        scaleDet.onTouchEvent(e)
        tapDet.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                lastX = e.x
                lastY = e.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (!scaleDet.isInProgress && e.pointerCount == 1 && userScale > 1.01f) {
                    panX += e.x - lastX
                    panY += e.y - lastY
                    val limit = width * userScale
                    panX = panX.coerceIn(-limit, limit)
                    panY = panY.coerceIn(-limit, limit)
                    invalidate()
                }
                lastX = e.x
                lastY = e.y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    override fun onDraw(cv: Canvas) {
        val radius = Ui.dp(context, 2).toFloat()
        p.style = Paint.Style.FILL
        p.color = C.CARD
        cv.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), radius, radius, p)
        if (pts.size < 3 || width == 0) return

        val pad = Ui.dp(context, 10).toFloat()
        var laMin = Double.MAX_VALUE; var laMax = -Double.MAX_VALUE
        var loMin = Double.MAX_VALUE; var loMax = -Double.MAX_VALUE
        for (q in pts) {
            if (q.lat < laMin) laMin = q.lat
            if (q.lat > laMax) laMax = q.lat
            if (q.lon < loMin) loMin = q.lon
            if (q.lon > loMax) loMax = q.lon
        }

        // Zoomstufe, bei der die Spur gerade hineinpasst
        val availW = width - 2 * pad
        val availH = height - 2 * pad
        var z0 = 5
        for (cand in 17 downTo 5) {
            val bw = Tiles.lonToX(loMax, cand) - Tiles.lonToX(loMin, cand)
            val bh = Tiles.latToY(laMin, cand) - Tiles.latToY(laMax, cand)
            if (bw <= availW && bh <= availH) { z0 = cand; break }
        }

        // Benutzerzoom auf ganze Kachelstufen aufteilen, damit die Karte scharf bleibt
        var zAdd = 0
        while (zAdd < 4 && z0 + zAdd < 18 && userScale >= (1 shl (zAdd + 1)).toFloat()) zAdd++
        val z = z0 + zAdd
        val k = (userScale / (1 shl zAdd)).toDouble()

        val cx = (Tiles.lonToX(loMin, z) + Tiles.lonToX(loMax, z)) / 2
        val cy = (Tiles.latToY(laMax, z) + Tiles.latToY(laMin, z)) / 2
        val originX = cx - (width / 2.0 + panX) / k
        val originY = cy - (height / 2.0 + panY) / k

        fun sx(lon: Double) = ((Tiles.lonToX(lon, z) - originX) * k).toFloat()
        fun sy(lat: Double) = ((Tiles.latToY(lat, z) - originY) * k).toFloat()

        val tileSpan = Tiles.SIZE * k
        val maxTile = (1 shl z) - 1
        val tx0 = floor(originX / Tiles.SIZE).toInt()
        val ty0 = floor(originY / Tiles.SIZE).toInt()
        val tx1 = floor((originX + width / k) / Tiles.SIZE).toInt()
        val ty1 = floor((originY + height / k) / Tiles.SIZE).toInt()

        fun drawLayer(piste: Boolean): Boolean {
            var any = false
            var count = 0
            for (ty in ty0..ty1) {
                for (tx in tx0..tx1) {
                    if (tx < 0 || ty < 0 || tx > maxTile || ty > maxTile || count > 48) continue
                    count++
                    val bm = Tiles.get(context, z, tx, ty, piste) { post { invalidate() } } ?: continue
                    val left = ((tx * Tiles.SIZE - originX) * k).toFloat()
                    val top = ((ty * Tiles.SIZE - originY) * k).toFloat()
                    cv.drawBitmap(
                        bm, Rect(0, 0, bm.width, bm.height),
                        RectF(left, top, left + tileSpan.toFloat(), top + tileSpan.toFloat()), bmPaint
                    )
                    any = true
                }
            }
            return any
        }

        var drewMap = false
        var drewPistes = false
        if (withMap && !Recorder.eco) {
            cv.save()
            val clip = Path()
            clip.addRoundRect(
                RectF(0f, 0f, width.toFloat(), height.toFloat()), radius, radius, Path.Direction.CW
            )
            cv.clipPath(clip)
            drewMap = drawLayer(false)
            if (drewMap) {
                p.style = Paint.Style.FILL
                p.color = (C.BG and 0x00FFFFFF) or (if (C.light) 0x66000000 else 0x8C000000).toInt()
                cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
            }
            if (pistes) drewPistes = drawLayer(true)
            cv.restore()
        }

        cv.save()
        val clip2 = Path()
        clip2.addRoundRect(
            RectF(0f, 0f, width.toFloat(), height.toFloat()), radius, radius, Path.Direction.CW
        )
        cv.clipPath(clip2)

        p.style = Paint.Style.STROKE
        p.strokeWidth = Ui.dp(context, 3).toFloat()
        p.strokeCap = Paint.Cap.ROUND
        val step = maxOf(1, pts.size / 600)
        var i = step
        while (i < pts.size) {
            val j = maxOf(0, i - step)
            var sum = 0.0
            var cnt = 0
            var m = j
            while (m <= i) {
                val v = if (m < sp.size) sp[m] else Double.NaN
                if (!v.isNaN()) { sum += v; cnt++ }
                m++
            }
            p.color = C.speed(if (cnt > 0) sum / cnt / maxSp else 0.0)
            cv.drawLine(sx(pts[j].lon), sy(pts[j].lat), sx(pts[i].lon), sy(pts[i].lat), p)
            i += step
        }

        val ink = if (C.light) Color.BLACK else Color.WHITE
        p.style = Paint.Style.FILL
        p.color = ink
        cv.drawCircle(sx(pts[0].lon), sy(pts[0].lat), Ui.dp(context, 4).toFloat(), p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = Ui.dp(context, 2).toFloat()
        cv.drawCircle(sx(pts[pts.size - 1].lon), sy(pts[pts.size - 1].lat), Ui.dp(context, 4).toFloat(), p)

        if (marker in pts.indices) {
            val q = pts[marker]
            p.style = Paint.Style.FILL
            p.color = C.AC
            cv.drawCircle(sx(q.lon), sy(q.lat), Ui.dp(context, 6).toFloat(), p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = Ui.dp(context, 2).toFloat()
            p.color = ink
            cv.drawCircle(sx(q.lon), sy(q.lat), Ui.dp(context, 6).toFloat(), p)
        }
        cv.restore()

        // Massstab
        val la0 = (laMin + laMax) / 2
        val meters = Analyzer.dist(Pt(la0, loMin, null, 0L), Pt(la0, loMax, null, 0L))
        val bboxPx = Tiles.lonToX(loMax, z) - Tiles.lonToX(loMin, z)
        val mpp = meters / maxOf(1.0, bboxPx * k)
        var bar = 0
        for (cand in intArrayOf(50, 100, 200, 500, 1000, 2000, 5000)) {
            if (cand / mpp < width * 0.42) bar = cand
        }
        p.textSize = Ui.dp(context, 10).toFloat()
        if (bar > 0) {
            val bpx = (bar / mpp).toFloat()
            p.color = C.TX
            p.style = Paint.Style.STROKE
            p.strokeWidth = Ui.dp(context, 2).toFloat()
            val yy = height - Ui.dp(context, 14).toFloat()
            cv.drawLine(pad, yy, pad + bpx, yy, p)
            p.style = Paint.Style.FILL
            cv.drawText(
                if (bar >= 1000) "${bar / 1000} km" else "$bar m",
                pad, yy - Ui.dp(context, 4), p
            )
        }

        p.style = Paint.Style.FILL
        p.color = C.MU
        p.textSize = Ui.dp(context, 9).toFloat()
        p.textAlign = Paint.Align.RIGHT
        val credit = if (!drewMap) "" else if (drewPistes) "© OpenStreetMap, OpenSnowMap" else "© OpenStreetMap"
        val note = if (interactive && userScale > 1.01f) "Doppeltippen = zurücksetzen" else credit
        if (note.isNotEmpty()) {
            cv.drawText(note, width - pad, (height - Ui.dp(context, 6)).toFloat(), p)
        }
        p.textAlign = Paint.Align.LEFT
    }
}

/** Flaechendiagramm fuer Hoehe oder Geschwindigkeit, auf Wunsch antippbar. */
class ChartView(c: Context, private val color: Int, private val fromZero: Boolean, private val unit: String) : View(c) {

    private var vals: DoubleArray = DoubleArray(0)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    private var left = 0f
    private var span = 1f

    /** Wird gesetzt, wenn das Diagramm auf Beruehrung reagieren soll. */
    var onPick: ((Int) -> Unit)? = null

    var pick = -1
        set(v) {
            field = v
            invalidate()
        }

    fun setValues(v: DoubleArray) {
        vals = v
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, Ui.dp(context, 130))
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val cb = onPick ?: return false
        if (vals.size < 2) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val rel = ((e.x - left) / span).coerceIn(0f, 1f)
                pick = Math.round(rel * (vals.size - 1))
                cb(pick)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    override fun onDraw(cv: Canvas) {
        if (vals.size < 3) return
        var lo = Double.MAX_VALUE
        var hi = -Double.MAX_VALUE
        for (v in vals) {
            if (v.isNaN()) continue
            if (v < lo) lo = v
            if (v > hi) hi = v
        }
        if (lo == Double.MAX_VALUE) return
        if (fromZero) lo = 0.0
        if (hi - lo < 1) hi = lo + 1

        left = Ui.dp(context, 36).toFloat()
        span = width - left
        val bottom = height - Ui.dp(context, 14).toFloat()
        val top = Ui.dp(context, 6).toFloat()

        p.textSize = Ui.dp(context, 10).toFloat()
        p.strokeWidth = 1f
        for (f in doubleArrayOf(0.0, 0.5, 1.0)) {
            val yy = (top + f * (bottom - top)).toFloat()
            p.style = Paint.Style.STROKE
            p.color = C.LINE
            cv.drawLine(left, yy, width.toFloat(), yy, p)
            p.style = Paint.Style.FILL
            p.color = C.MU
            cv.drawText(Math.round(hi - f * (hi - lo)).toString(), 0f, yy + Ui.dp(context, 4), p)
        }

        val path = Path()
        var started = false
        var lastPx = left
        for (i in vals.indices) {
            val v = vals[i]
            if (v.isNaN()) continue
            val xx = left + i.toFloat() / (vals.size - 1) * span
            val yy = (top + (1 - (v - lo) / (hi - lo)) * (bottom - top)).toFloat()
            if (!started) { path.moveTo(xx, yy); started = true } else path.lineTo(xx, yy)
            lastPx = xx
        }
        if (!started) return

        val fill = Path(path)
        fill.lineTo(lastPx, bottom)
        fill.lineTo(left, bottom)
        fill.close()
        p.style = Paint.Style.FILL
        p.color = (color and 0x00FFFFFF) or 0x38000000
        cv.drawPath(fill, p)

        p.style = Paint.Style.STROKE
        p.strokeWidth = Ui.dp(context, 2).toFloat()
        p.color = color
        cv.drawPath(path, p)

        if (pick in vals.indices) {
            val xx = left + pick.toFloat() / (vals.size - 1) * span
            p.color = C.AC
            p.strokeWidth = Ui.dp(context, 1).toFloat()
            cv.drawLine(xx, top, xx, bottom, p)
            val v = vals[pick]
            if (!v.isNaN()) {
                val yy = (top + (1 - (v - lo) / (hi - lo)) * (bottom - top)).toFloat()
                p.style = Paint.Style.FILL
                cv.drawCircle(xx, yy, Ui.dp(context, 4).toFloat(), p)
            }
        }

        p.style = Paint.Style.FILL
        p.color = C.MU
        p.textSize = Ui.dp(context, 10).toFloat()
        p.textAlign = Paint.Align.RIGHT
        cv.drawText(unit, width.toFloat(), height.toFloat() - Ui.dp(context, 2), p)
        p.textAlign = Paint.Align.LEFT
    }
}

/** Balken: Tiefenmeter pro Tag. */
class BarsView(c: Context) : View(c) {

    private var days: List<Day> = emptyList()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setDays(d: List<Day>) {
        days = d
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(context, 140))
    }

    override fun onDraw(cv: Canvas) {
        if (days.isEmpty()) return
        var mx = 1.0
        for (d in days) if (d.stats.desc > mx) mx = d.stats.desc
        val slot = width.toFloat() / days.size
        val bw = minOf(Ui.dp(context, 34).toFloat(), slot - Ui.dp(context, 8))
        val base = height - Ui.dp(context, 20).toFloat()
        p.textSize = Ui.dp(context, 10).toFloat()
        p.textAlign = Paint.Align.CENTER
        for ((i, d) in days.withIndex()) {
            val cx = slot * i + slot / 2
            val bh = ((d.stats.desc / mx) * (base - Ui.dp(context, 22))).toFloat()
            p.style = Paint.Style.FILL
            p.color = C.DN
            cv.drawRoundRect(
                RectF(cx - bw / 2, base - bh, cx + bw / 2, base),
                Ui.dp(context, 4).toFloat(), Ui.dp(context, 4).toFloat(), p
            )
            p.color = C.TX
            cv.drawText(Math.round(d.stats.desc).toString(), cx, base - bh - Ui.dp(context, 5), p)
            p.color = C.MU
            cv.drawText(Fmt.kurz(d.t), cx, height - Ui.dp(context, 5).toFloat(), p)
        }
        p.textAlign = Paint.Align.LEFT
    }
}
