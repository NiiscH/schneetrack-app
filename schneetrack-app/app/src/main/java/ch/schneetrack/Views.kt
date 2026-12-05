package ch.schneetrack

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.floor

object C {
    const val BG = 0xFF070C13.toInt()
    const val CARD = 0xFF121B26.toInt()
    const val CARD2 = 0xFF18222F.toInt()
    const val LINE = 0xFF27364A.toInt()
    const val TX = 0xFFE9EFF7.toInt()
    const val MU = 0xFF8EA0B8.toInt()
    const val AC = 0xFF38BDF8.toInt()
    const val DN = 0xFFFB7185.toInt()
    const val UP = 0xFF34D399.toInt()

    /** Farbverlauf langsam -> schnell. */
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

    fun roundBg(c: Context, color: Int, radius: Int, stroke: Int = 0): android.graphics.drawable.GradientDrawable {
        val g = android.graphics.drawable.GradientDrawable()
        g.cornerRadius = dp(c, radius).toFloat()
        g.setColor(color)
        if (stroke > 0) g.setStroke(dp(c, 1), C.LINE)
        return g
    }

    /** Eine Kachel mit grosser Zahl und Beschriftung. */
    fun tile(c: Context, value: String, label: String, color: Int = C.TX): LinearLayout {
        val box = LinearLayout(c)
        box.orientation = LinearLayout.VERTICAL
        box.background = roundBg(c, C.CARD2, 14, 1)
        box.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10))
        box.addView(text(c, value, 22f, color, true))
        box.addView(text(c, label, 12f, C.MU))
        return box
    }

    /** Zwei Kacheln nebeneinander. */
    fun tileRow(c: Context, a: View, b: View?): LinearLayout {
        val row = LinearLayout(c)
        row.orientation = LinearLayout.HORIZONTAL
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.marginEnd = dp(c, 5)
        val lp2 = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp2.marginStart = dp(c, 5)
        row.addView(a, lp)
        if (b != null) row.addView(b, lp2) else row.addView(View(c), lp2)
        val outer = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        outer.bottomMargin = dp(c, 10)
        row.layoutParams = outer
        return row
    }

    fun card(c: Context, title: String?, content: View): LinearLayout {
        val box = LinearLayout(c)
        box.orientation = LinearLayout.VERTICAL
        box.background = roundBg(c, C.CARD, 16, 1)
        box.setPadding(dp(c, 12), dp(c, 12), dp(c, 12), dp(c, 12))
        if (title != null) {
            val t = text(c, title, 13f, C.MU, true)
            t.setPadding(0, 0, 0, dp(c, 8))
            box.addView(t)
        }
        box.addView(content)
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.bottomMargin = dp(c, 12)
        box.layoutParams = lp
        return box
    }

    fun button(c: Context, label: String, filled: Boolean, color: Int = C.AC): TextView {
        val b = text(c, label, 16f, if (filled) 0xFF05121C.toInt() else color, true)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(c, 14), dp(c, 15), dp(c, 14), dp(c, 15))
        b.background = if (filled) roundBg(c, color, 14) else roundBg(c, C.BG, 14, 1)
        b.isClickable = true
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.bottomMargin = dp(c, 10)
        b.layoutParams = lp
        return b
    }

    fun spacer(c: Context, h: Int): View {
        val v = View(c)
        v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, h))
        return v
    }
}

/** Zeichnet den Track von oben, eingefaerbt nach Geschwindigkeit. */
class TrackView(c: Context) : View(c) {

    private var pts: List<Pt> = emptyList()
    private var sp: DoubleArray = DoubleArray(0)
    private var maxSp = 1.0
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setTrack(points: List<Pt>, stats: Stats) {
        pts = points
        sp = stats.sp
        maxSp = if (stats.maxSp > 0.5) stats.maxSp else 1.0
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, (width * 0.72f).toInt())
    }

    override fun onDraw(cv: Canvas) {
        p.style = Paint.Style.FILL
        p.color = 0xFF0C141E.toInt()
        cv.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()),
            Ui.dp(context, 10).toFloat(), Ui.dp(context, 10).toFloat(), p)
        if (pts.size < 3) return

        val pad = Ui.dp(context, 12).toFloat()
        var laMin = Double.MAX_VALUE; var laMax = -Double.MAX_VALUE
        var loMin = Double.MAX_VALUE; var loMax = -Double.MAX_VALUE
        for (q in pts) {
            if (q.lat < laMin) laMin = q.lat
            if (q.lat > laMax) laMax = q.lat
            if (q.lon < loMin) loMin = q.lon
            if (q.lon > loMax) loMax = q.lon
        }
        val la0 = (laMin + laMax) / 2
        val kx = cos(la0 * Math.PI / 180.0)
        val w = maxOf(1e-6, (loMax - loMin) * kx)
        val h = maxOf(1e-6, laMax - laMin)
        val s = minOf((width - 2 * pad) / w, (height - 2 * pad) / h)
        val ox = (width - w * s) / 2
        val oy = (height - h * s) / 2

        fun x(q: Pt) = (ox + (q.lon - loMin) * kx * s).toFloat()
        fun y(q: Pt) = (oy + (laMax - q.lat) * s).toFloat()

        p.style = Paint.Style.STROKE
        p.strokeWidth = Ui.dp(context, 3).toFloat()
        p.strokeCap = Paint.Cap.ROUND

        val step = maxOf(1, pts.size / 500)
        var i = step
        while (i < pts.size) {
            val j = maxOf(0, i - step)
            var sum = 0.0
            var cnt = 0
            var k = j
            while (k <= i) {
                val v = if (k < sp.size) sp[k] else Double.NaN
                if (!v.isNaN()) { sum += v; cnt++ }
                k++
            }
            p.color = C.speed(if (cnt > 0) sum / cnt / maxSp else 0.0)
            cv.drawLine(x(pts[j]), y(pts[j]), x(pts[i]), y(pts[i]), p)
            i += step
        }

        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        cv.drawCircle(x(pts[0]), y(pts[0]), Ui.dp(context, 4).toFloat(), p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = Ui.dp(context, 2).toFloat()
        cv.drawCircle(x(pts[pts.size - 1]), y(pts[pts.size - 1]), Ui.dp(context, 4).toFloat(), p)

        // Massstab
        val meters = Analyzer.dist(Pt(la0, loMin, null, 0L), Pt(la0, loMax, null, 0L))
        val mpp = meters / maxOf(1.0, w * s)
        var bar = 0
        for (cand in intArrayOf(100, 200, 500, 1000, 2000, 5000)) {
            if (cand / mpp < width * 0.42) bar = cand
        }
        if (bar > 0) {
            val bpx = (bar / mpp).toFloat()
            p.color = C.MU
            p.strokeWidth = Ui.dp(context, 2).toFloat()
            val yy = height - Ui.dp(context, 14).toFloat()
            cv.drawLine(pad, yy, pad + bpx, yy, p)
            p.style = Paint.Style.FILL
            p.textSize = Ui.dp(context, 10).toFloat()
            cv.drawText(
                if (bar >= 1000) "${bar / 1000} km" else "$bar m",
                pad, yy - Ui.dp(context, 5), p
            )
        }
    }
}

/** Flaechendiagramm fuer Hoehe oder Geschwindigkeit. */
class ChartView(c: Context, private val color: Int, private val fromZero: Boolean, private val unit: String) : View(c) {

    private var vals: DoubleArray = DoubleArray(0)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setValues(v: DoubleArray) {
        vals = v
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, Ui.dp(context, 130))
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

        val left = Ui.dp(context, 36).toFloat()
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
        var lastX = left
        for (i in vals.indices) {
            val v = vals[i]
            if (v.isNaN()) continue
            val xx = left + i.toFloat() / (vals.size - 1) * (width - left)
            val yy = (top + (1 - (v - lo) / (hi - lo)) * (bottom - top)).toFloat()
            if (!started) { path.moveTo(xx, yy); started = true } else path.lineTo(xx, yy)
            lastX = xx
        }
        if (!started) return

        val fill = Path(path)
        fill.lineTo(lastX, bottom)
        fill.lineTo(left, bottom)
        fill.close()
        p.style = Paint.Style.FILL
        p.color = (color and 0x00FFFFFF) or 0x38000000
        cv.drawPath(fill, p)

        p.style = Paint.Style.STROKE
        p.strokeWidth = Ui.dp(context, 2).toFloat()
        p.color = color
        cv.drawPath(path, p)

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
