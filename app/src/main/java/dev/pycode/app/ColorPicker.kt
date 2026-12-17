package dev.pycode.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import dev.pycode.app.data.Prefs
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/* ------------------------------------------------------------------------------------------------------------------
 *  Colour picker: spectrum, sliders (RGB / HSL / opacity), ready-made palette, recent colours,
 *  HEX / RGB / HSL output, copy and insert into the editor, and a readability (contrast) check.
 * ------------------------------------------------------------------------------------------------------------------ */

private fun Context.sp(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)
private fun Context.dpf(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

/** The colour being edited. Hue / saturation / value are the master values, so grays and black keep their hue. */
private class Model(var h: Float = 160f, var s: Float = 0.75f, var v: Float = 0.84f, var a: Float = 1f) {
    fun rgb(): Int = Color.HSVToColor(floatArrayOf(h, s, v))
    fun argb(): Int = (rgb() and 0x00FFFFFF) or ((a * 255f).roundToInt().coerceIn(0, 255) shl 24)

    /** Sets the colour but leaves opacity alone. */
    fun setRgb(c: Int) {
        val hsv = FloatArray(3); Color.colorToHSV(c, hsv)
        if (hsv[1] > 0f && hsv[2] > 0f) h = hsv[0]
        if (hsv[2] > 0f) s = hsv[1]
        v = hsv[2]
    }
    fun setArgb(c: Int) { setRgb(c); a = Color.alpha(c) / 255f }
}

private val chkLight = Paint().apply { color = Color.WHITE }
private val chkDark = Paint().apply { color = Color.parseColor("#BFC5CC") }

/** Light-gray checkerboard, so transparent colours can be seen. */
private fun drawChecker(c: Canvas, rect: RectF, radius: Float, cell: Float) {
    val path = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
    c.save(); c.clipPath(path)
    c.drawRect(rect, chkLight)
    var y = rect.top; var row = 0
    while (y < rect.bottom) {
        var x = rect.left + (if (row % 2 == 0) 0f else cell)
        while (x < rect.right) { c.drawRect(x, y, x + cell, y + cell, chkDark); x += cell * 2f }
        y += cell; row++
    }
    c.restore()
}

private fun drawThumb(ctx: Context, c: Canvas, x: Float, y: Float, fill: Int, radius: Float, fillP: Paint, ringP: Paint) {
    fillP.style = Paint.Style.FILL; fillP.color = fill; fillP.shader = null
    c.drawCircle(x, y, radius, fillP)
    ringP.style = Paint.Style.STROKE
    ringP.strokeWidth = ctx.dpf(3f); ringP.color = Color.WHITE
    c.drawCircle(x, y, radius, ringP)
    ringP.strokeWidth = ctx.dpf(1f); ringP.color = 0x66000000
    c.drawCircle(x, y, radius + ctx.dpf(2f), ringP)
}

/** Big square: saturation to the right, brightness upwards. */
private class SvView(ctx: Context, private val m: Model, private val changed: () -> Unit) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val radius = ctx.dpf(14f)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        rect.set(0f, 0f, w, h)
        val hue = Color.HSVToColor(floatArrayOf(m.h, 1f, 1f))
        p.shader = ComposeShader(
            LinearGradient(0f, 0f, w, 0f, Color.WHITE, hue, Shader.TileMode.CLAMP),
            LinearGradient(0f, 0f, 0f, h, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP),
            PorterDuff.Mode.SRC_OVER)
        c.drawRoundRect(rect, radius, radius, p)
        val x = (m.s * w).coerceIn(0f, w); val y = ((1f - m.v) * h).coerceIn(0f, h)
        drawThumb(context, c, x, y, m.rgb(), context.dpf(10f), fillP, ringP)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); move(e); return true }
            MotionEvent.ACTION_MOVE -> { move(e); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { parent?.requestDisallowInterceptTouchEvent(false); return true }
        }
        return super.onTouchEvent(e)
    }
    private fun move(e: MotionEvent) {
        if (width == 0 || height == 0) return
        m.s = (e.x / width).coerceIn(0f, 1f); m.v = 1f - (e.y / height).coerceIn(0f, 1f)
        changed(); invalidate()
    }
}

/** Hue bar (rainbow) or opacity bar (transparent to colour). */
private class BarView(ctx: Context, private val alphaMode: Boolean, private val m: Model, private val changed: () -> Unit) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val pad = ctx.dpf(13f)
    private val hueColors = IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f)) }

    private fun value(): Float = if (alphaMode) m.a else m.h / 360f

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val th = context.dpf(16f)
        rect.set(pad, (h - th) / 2f, w - pad, (h + th) / 2f)
        if (alphaMode) {
            drawChecker(c, rect, th / 2f, context.dpf(5f))
            val rgb = m.rgb() and 0x00FFFFFF
            p.shader = LinearGradient(rect.left, 0f, rect.right, 0f, rgb, rgb or (0xFF shl 24), Shader.TileMode.CLAMP)
        } else {
            p.shader = LinearGradient(rect.left, 0f, rect.right, 0f, hueColors, null, Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(rect, th / 2f, th / 2f, p)
        val x = rect.left + value().coerceIn(0f, 1f) * rect.width()
        val thumbFill = if (alphaMode) m.argb() else Color.HSVToColor(floatArrayOf(m.h, 1f, 1f))
        if (alphaMode) drawChecker(c, RectF(x - context.dpf(9f), h / 2f - context.dpf(9f), x + context.dpf(9f), h / 2f + context.dpf(9f)), context.dpf(9f), context.dpf(4.5f))
        drawThumb(context, c, x, h / 2f, thumbFill, context.dpf(9f), fillP, ringP)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); move(e); return true }
            MotionEvent.ACTION_MOVE -> { move(e); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { parent?.requestDisallowInterceptTouchEvent(false); return true }
        }
        return super.onTouchEvent(e)
    }
    private fun move(e: MotionEvent) {
        val span = width - pad * 2f
        if (span <= 0f) return
        val f = ((e.x - pad) / span).coerceIn(0f, 1f)
        if (alphaMode) m.a = f else m.h = (f * 360f).coerceIn(0f, 359.99f)
        changed(); invalidate()
    }
}

/** A rounded colour tile (with checkerboard behind it) that shows a small title and the colour's value. */
private class SwatchView(ctx: Context, private val title: String) : View(ctx) {
    var color: Int = Color.BLACK
    var valueText: String = ""
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val dark = Color.parseColor("#0D1117")

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = context.dpf(16f)
        rect.set(0f, 0f, w, h)
        drawChecker(c, rect, r, context.dpf(7f))
        p.style = Paint.Style.FILL; p.color = color
        c.drawRoundRect(rect, r, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dpf(1f); p.color = 0x33FFFFFF
        rect.inset(context.dpf(0.5f), context.dpf(0.5f))
        c.drawRoundRect(rect, r, r, p)
        val base = ColorUtils.compositeColors(color, Color.parseColor("#808080"))
        val ink = if (ColorPicker.luminance(base) > 0.35) dark else Color.WHITE
        p.style = Paint.Style.FILL; p.color = ink; p.alpha = 190; p.typeface = Typeface.DEFAULT_BOLD
        p.textSize = context.sp(10f); p.letterSpacing = 0.14f
        c.drawText(title, context.dpf(14f), context.dpf(24f), p)
        p.alpha = 255; p.typeface = Typeface.MONOSPACE; p.letterSpacing = 0f
        p.textSize = context.sp(if (w > context.dpf(200f)) 20f else 14f)
        p.isFakeBoldText = true
        c.drawText(valueText, context.dpf(14f), h - context.dpf(16f), p)
        p.isFakeBoldText = false
    }
}

object ColorPicker {
    // ------------------------------------------------------------------------------------------ colour maths
    internal fun luminance(c: Int): Double {
        fun f(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * f(Color.red(c)) + 0.7152 * f(Color.green(c)) + 0.0722 * f(Color.blue(c))
    }
    private fun contrast(a: Int, b: Int): Double {
        val l1 = luminance(a); val l2 = luminance(b)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    /** [h 0..360, s 0..100, l 0..100] */
    private fun toHsl(c: Int): FloatArray {
        val r = Color.red(c) / 255f; val g = Color.green(c) / 255f; val b = Color.blue(c) / 255f
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
        val l = (mx + mn) / 2f; val d = mx - mn
        var h = 0f; var s = 0f
        if (d > 0f) {
            s = d / (1f - abs(2f * l - 1f))
            val sector = when (mx) { r -> ((g - b) / d) % 6f; g -> (b - r) / d + 2f; else -> (r - g) / d + 4f }
            h = sector * 60f
            if (h < 0f) h += 360f
        }
        return floatArrayOf(h, s * 100f, l * 100f)
    }

    private fun fromHsl(h: Float, s: Float, l: Float): Int {
        val ss = (s / 100f).coerceIn(0f, 1f); val ll = (l / 100f).coerceIn(0f, 1f)
        val hh = ((h % 360f) + 360f) % 360f
        val c = (1f - abs(2f * ll - 1f)) * ss
        val x = c * (1f - abs((hh / 60f) % 2f - 1f))
        val m = ll - c / 2f
        val t = when ((hh / 60f).toInt() % 6) {
            0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
        }
        fun ch(v: Float) = ((v + m) * 255f).roundToInt().coerceIn(0, 255)
        return Color.rgb(ch(t.first), ch(t.second), ch(t.third))
    }

    private fun alphaStr(f: Float): String =
        String.format(Locale.US, "%.2f", f.coerceIn(0f, 1f)).trimEnd('0').trimEnd('.').ifEmpty { "0" }

    fun hex(c: Int): String {
        val base = String.format(Locale.US, "#%02X%02X%02X", Color.red(c), Color.green(c), Color.blue(c))
        val a = Color.alpha(c)
        return if (a < 255) base + String.format(Locale.US, "%02X", a) else base
    }
    fun rgbText(c: Int): String {
        val a = Color.alpha(c)
        return if (a < 255) "rgba(${Color.red(c)}, ${Color.green(c)}, ${Color.blue(c)}, ${alphaStr(a / 255f)})"
        else "rgb(${Color.red(c)}, ${Color.green(c)}, ${Color.blue(c)})"
    }
    fun hslText(c: Int): String {
        val h = toHsl(c); val a = Color.alpha(c)
        val hh = h[0].roundToInt() % 360; val ss = h[1].roundToInt(); val ll = h[2].roundToInt()
        return if (a < 255) "hsla($hh, $ss%, $ll%, ${alphaStr(a / 255f)})" else "hsl($hh, $ss%, $ll%)"
    }

    private val rxHex = Regex("#?([0-9a-f]+)")
    private val rxFn = Regex("(rgba?|hsla?)\\(\\s*([^)]*)\\)")

    /**
     * Reads #RGB, #RGBA, #RRGGBB, #RRGGBBAA, rgb()/rgba() and hsl()/hsla().
     * With [strict] a hex colour must start with "#" (used for text selected in the editor).
     */
    fun parse(src: String, strict: Boolean = false): Int? {
        val s = src.trim().lowercase(Locale.US)
        if (s.isEmpty()) return null
        rxHex.matchEntire(s)?.let { m ->
            if (strict && !s.startsWith("#")) return null
            var h = m.groupValues[1]
            if (h.length != 3 && h.length != 4 && h.length != 6 && h.length != 8) return null
            if (h.length <= 4) h = h.map { "$it$it" }.joinToString("")
            val r = h.substring(0, 2).toInt(16); val g = h.substring(2, 4).toInt(16); val b = h.substring(4, 6).toInt(16)
            val a = if (h.length == 8) h.substring(6, 8).toInt(16) else 255
            return Color.argb(a, r, g, b)
        }
        rxFn.matchEntire(s)?.let { m ->
            val parts = m.groupValues[2].split(Regex("[\\s,/]+")).filter { it.isNotEmpty() }
            if (parts.size !in 3..4) return null
            fun alpha(): Float? = if (parts.size == 4) {
                val t = parts[3]
                (if (t.endsWith("%")) t.dropLast(1).toFloatOrNull()?.div(100f) else t.toFloatOrNull())?.coerceIn(0f, 1f)
            } else 1f
            val al = alpha() ?: return null
            if (m.groupValues[1].startsWith("rgb")) {
                fun ch(t: String): Int? = (if (t.endsWith("%")) t.dropLast(1).toFloatOrNull()?.times(2.55f) else t.toFloatOrNull())?.roundToInt()?.coerceIn(0, 255)
                val r = ch(parts[0]) ?: return null; val g = ch(parts[1]) ?: return null; val b = ch(parts[2]) ?: return null
                return Color.argb((al * 255f).roundToInt(), r, g, b)
            } else {
                val h = parts[0].removeSuffix("deg").toFloatOrNull() ?: return null
                val sat = parts[1].removeSuffix("%").toFloatOrNull() ?: return null
                val lig = parts[2].removeSuffix("%").toFloatOrNull() ?: return null
                val rgb = fromHsl(h, sat, lig)
                return (rgb and 0x00FFFFFF) or ((al * 255f).roundToInt() shl 24)
            }
        }
        return null
    }

    // ------------------------------------------------------------------------------------------ saved state
    private fun recents(): List<Int> = Prefs.str("recentColors", "").split(",").mapNotNull { it.trim().toIntOrNull() }
    private fun remember(c: Int) {
        Prefs.set("recentColors", (listOf(c) + recents()).distinct().take(12).joinToString(","))
        Prefs.set("colorLast", c)
    }

    private val palette: List<List<String>> = listOf(
        listOf("#000000", "#212121", "#424242", "#616161", "#9E9E9E", "#BDBDBD", "#E0E0E0", "#FFFFFF"),
        listOf("#FFCDD2", "#EF9A9A", "#E57373", "#EF5350", "#F44336", "#E53935", "#D32F2F", "#B71C1C"),
        listOf("#FFE0B2", "#FFCC80", "#FFB74D", "#FFA726", "#FF9800", "#FB8C00", "#F57C00", "#E65100"),
        listOf("#FFF9C4", "#FFF59D", "#FFF176", "#FFEE58", "#FFEB3B", "#FDD835", "#FBC02D", "#F57F17"),
        listOf("#C8E6C9", "#A5D6A7", "#81C784", "#66BB6A", "#4CAF50", "#43A047", "#388E3C", "#1B5E20"),
        listOf("#B2DFDB", "#80CBC4", "#4DB6AC", "#26A69A", "#009688", "#00897B", "#00796B", "#004D40"),
        listOf("#BBDEFB", "#90CAF9", "#64B5F6", "#42A5F5", "#2196F3", "#1E88E5", "#1976D2", "#0D47A1"),
        listOf("#E1BEE7", "#CE93D8", "#BA68C8", "#AB47BC", "#9C27B0", "#8E24AA", "#7B1FA2", "#4A148C"),
        listOf("#F8BBD0", "#F48FB1", "#F06292", "#EC407A", "#E91E63", "#D81B60", "#C2185B", "#880E4F"),
    )

    // ------------------------------------------------------------------------------------------ small UI helpers
    private fun caption(a: Activity, t: String, top: Int = 18) = TextView(a).apply {
        text = t; textSize = 11f; letterSpacing = 0.12f; setTypeface(typeface, Typeface.BOLD)
        setTextColor(a.color(R.color.text_secondary)); setPadding(a.dp(4), a.dp(top), 0, a.dp(8))
    }

    private fun round(a: Activity, fill: Int, stroke: Int = 0, radius: Int = 12, strokeDp: Int = 1) = GradientDrawable().apply {
        cornerRadius = a.dp(radius).toFloat(); setColor(fill)
        if (stroke != 0) setStroke(a.dp(strokeDp), stroke)
    }

    private fun chip(a: Activity, text: String, onClick: () -> Unit) = TextView(a).apply {
        this.text = text; textSize = 13f; setTypeface(typeface, Typeface.BOLD); setTextColor(a.color(R.color.accent)); gravity = Gravity.CENTER
        setPadding(a.dp(14), a.dp(11), a.dp(14), a.dp(11)); isClickable = true
        background = round(a, Color.parseColor("#2235D6A0"), a.color(R.color.accent))
        setOnClickListener { onClick() }
    }

    private class SRow(val root: View, val bar: SeekBar, val value: TextView)

    private fun sliderRow(a: Activity, name: String, max: Int, tint: Int, suffix: String, onUser: (Int) -> Unit): SRow {
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(TextView(a).apply { text = name; textSize = 14f; setTypeface(typeface, Typeface.BOLD); setTextColor(tint); gravity = Gravity.CENTER }, LinearLayout.LayoutParams(a.dp(22), WRAP))
        val bar = SeekBar(a).apply {
            this.max = max
            progressTintList = ColorStateList.valueOf(tint); thumbTintList = ColorStateList.valueOf(tint)
            progressBackgroundTintList = ColorStateList.valueOf(0x33FFFFFF)
            setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(10))
        }
        val value = TextView(a).apply { textSize = 13f; typeface = Typeface.MONOSPACE; setTextColor(a.color(R.color.text)); gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        row.addView(bar, LinearLayout.LayoutParams(0, a.dp(40), 1f))
        row.addView(value, LinearLayout.LayoutParams(a.dp(52), WRAP))
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) { value.text = "$p$suffix"; if (fromUser) onUser(p) }
            override fun onStartTrackingTouch(s: SeekBar) { s.parent?.requestDisallowInterceptTouchEvent(true) }
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        return SRow(row, bar, value)
    }

    // ------------------------------------------------------------------------------------------ the dialog
    /**
     * @param initial a colour taken from the editor selection (shown as "Current"), or null
     * @param replacing true when the selected text is that colour, so Insert replaces it
     * @param onInsert receives the text to put into the code
     */
    fun show(a: Activity, initial: Int?, replacing: Boolean, onInsert: (String) -> Unit) {
        val m = Model()
        val start = initial ?: Prefs.int("colorLast", Color.parseColor("#35D6A0"))
        m.setArgb(start)
        var fmt = Prefs.int("colorFmt", 0).coerceIn(0, 2)
        var mode = 0
        var busy = false

        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.dp(20), a.dp(22), a.dp(20), a.dp(8)) }
        box.addView(TextView(a).apply { text = "Color picker"; textSize = 20f; setTypeface(typeface, Typeface.BOLD); setTextColor(a.color(R.color.text)) })
        box.addView(TextView(a).apply {
            text = if (replacing) "The selected color will be replaced." else "Pick a color, then insert it into your code."
            textSize = 13f; setTextColor(a.color(R.color.text_secondary)); setPadding(0, a.dp(3), 0, a.dp(14))
        })

        // ---- preview
        val newSwatch = SwatchView(a, "NEW")
        var oldSwatch: SwatchView? = null
        val previewRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        if (initial != null) {
            val old = SwatchView(a, "CURRENT").apply { color = initial; valueText = hex(initial); isClickable = true }
            oldSwatch = old
            previewRow.addView(old, LinearLayout.LayoutParams(0, a.dp(92), 1f).apply { rightMargin = a.dp(8) })
            previewRow.addView(newSwatch, LinearLayout.LayoutParams(0, a.dp(92), 1.5f))
        } else {
            previewRow.addView(newSwatch, LinearLayout.LayoutParams(MATCH, a.dp(92)))
        }
        box.addView(previewRow, LinearLayout.LayoutParams(MATCH, WRAP))

        // ---- mode tabs
        val tabs = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; background = round(a, a.color(R.color.bg_editor), a.color(R.color.border), 12); setPadding(a.dp(3), a.dp(3), a.dp(3), a.dp(3)) }
        val tabViews = ArrayList<TextView>()
        val spectrum = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val sliders = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val paletteBox = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val panels = listOf<View>(spectrum, sliders, paletteBox)
        fun paintTabs() {
            tabViews.forEachIndexed { i, t ->
                val sel = i == mode
                t.background = if (sel) round(a, a.color(R.color.accent), 0, 10) else null
                t.setTextColor(if (sel) Color.BLACK else a.color(R.color.text_secondary))
            }
            panels.forEachIndexed { i, p -> p.visibility = if (i == mode) View.VISIBLE else View.GONE }
        }
        listOf("Spectrum", "Sliders", "Palette").forEachIndexed { i, name ->
            val t = TextView(a).apply {
                text = name; textSize = 14f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER; isClickable = true
                setPadding(0, a.dp(10), 0, a.dp(10)); setOnClickListener { mode = i; paintTabs() }
            }
            tabViews.add(t); tabs.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        box.addView(tabs, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(14); bottomMargin = a.dp(12) })

        // forward declaration: everything that has to follow the colour is refreshed here
        var syncAll: (View?) -> Unit = {}
        val userChanged = { syncAll(null) }

        // ---- spectrum
        val sv = SvView(a, m, userChanged)
        val hueBar = BarView(a, false, m, userChanged)
        val alphaBar = BarView(a, true, m, userChanged)
        val alphaTitle = caption(a, "OPACITY", 6)
        spectrum.addView(sv, LinearLayout.LayoutParams(MATCH, a.dp(190)))
        spectrum.addView(caption(a, "HUE", 10))
        spectrum.addView(hueBar, LinearLayout.LayoutParams(MATCH, a.dp(30)))
        spectrum.addView(alphaTitle, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.dp(6) })
        spectrum.addView(alphaBar, LinearLayout.LayoutParams(MATCH, a.dp(30)))

        // ---- sliders
        fun fromRgbSliders(r: SRow, g: SRow, b: SRow) { m.setRgb(Color.rgb(r.bar.progress, g.bar.progress, b.bar.progress)) }
        lateinit var rS: SRow; lateinit var gS: SRow; lateinit var bS: SRow
        lateinit var hS: SRow; lateinit var sS: SRow; lateinit var lS: SRow; lateinit var aS: SRow
        fun fromHslSliders(src: View) {
            m.setRgb(fromHsl(hS.bar.progress.toFloat(), sS.bar.progress.toFloat(), lS.bar.progress.toFloat()))
            if (src === hS.bar && m.s > 0f && m.v > 0f) m.h = hS.bar.progress.toFloat().coerceIn(0f, 359.99f)
        }
        rS = sliderRow(a, "R", 255, Color.parseColor("#FF6B6B"), "") { fromRgbSliders(rS, gS, bS); syncAll(rS.bar) }
        gS = sliderRow(a, "G", 255, Color.parseColor("#4ADE80"), "") { fromRgbSliders(rS, gS, bS); syncAll(gS.bar) }
        bS = sliderRow(a, "B", 255, Color.parseColor("#60A5FA"), "") { fromRgbSliders(rS, gS, bS); syncAll(bS.bar) }
        hS = sliderRow(a, "H", 360, Color.parseColor("#FFB347"), "°") { fromHslSliders(hS.bar); syncAll(hS.bar) }
        sS = sliderRow(a, "S", 100, Color.parseColor("#FF7AC6"), "%") { fromHslSliders(sS.bar); syncAll(sS.bar) }
        lS = sliderRow(a, "L", 100, Color.parseColor("#E6EDF3"), "%") { fromHslSliders(lS.bar); syncAll(lS.bar) }
        aS = sliderRow(a, "A", 100, Color.parseColor("#7DD3FC"), "%") { m.a = it / 100f; syncAll(aS.bar) }
        sliders.addView(caption(a, "RGB", 0)); listOf(rS, gS, bS).forEach { sliders.addView(it.root, LinearLayout.LayoutParams(MATCH, WRAP)) }
        sliders.addView(caption(a, "HSL", 8)); listOf(hS, sS, lS).forEach { sliders.addView(it.root, LinearLayout.LayoutParams(MATCH, WRAP)) }
        sliders.addView(caption(a, "OPACITY", 8)); sliders.addView(aS.root, LinearLayout.LayoutParams(MATCH, WRAP))

        // ---- palette
        val palViews = ArrayList<Pair<View, Int>>()
        palette.forEach { rowColors ->
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            rowColors.forEach { hexStr ->
                val col = Color.parseColor(hexStr)
                val v = View(a).apply { isClickable = true; setOnClickListener { m.setRgb(col); syncAll(null) } }
                palViews.add(v to col)
                row.addView(v, LinearLayout.LayoutParams(0, a.dp(34), 1f).apply { setMargins(a.dp(2), a.dp(2), a.dp(2), a.dp(2)) })
            }
            paletteBox.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }

        box.addView(spectrum, LinearLayout.LayoutParams(MATCH, WRAP))
        box.addView(sliders, LinearLayout.LayoutParams(MATCH, WRAP))
        box.addView(paletteBox, LinearLayout.LayoutParams(MATCH, WRAP))

        // ---- recent colours
        val recent = recents()
        if (recent.isNotEmpty()) {
            box.addView(caption(a, "RECENT"))
            val hs = HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false }
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            recent.forEach { c ->
                val dot = View(a).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c); setStroke(a.dp(1), 0x55FFFFFF) }
                    isClickable = true; setOnClickListener { m.setArgb(c); syncAll(null) }
                }
                row.addView(dot, LinearLayout.LayoutParams(a.dp(34), a.dp(34)).apply { rightMargin = a.dp(10) })
            }
            hs.addView(row); box.addView(hs, LinearLayout.LayoutParams(MATCH, WRAP))
        }

        // ---- type / paste a colour
        box.addView(caption(a, "TYPE OR PASTE A COLOR"))
        val et: EditText = NameDialog.field(a, "", "#35D6A0  or  rgb()  or  hsl()").apply {
            typeface = Typeface.MONOSPACE; textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE; setSingleLine()
        }
        val err = TextView(a).apply { text = "This is not a valid color"; textSize = 12f; setTextColor(a.color(R.color.error)); setPadding(a.dp(4), a.dp(6), 0, 0); visibility = View.GONE }
        val inputRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        inputRow.addView(et, LinearLayout.LayoutParams(0, WRAP, 1f))
        inputRow.addView(chip(a, "Paste") {
            val cm = a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val t = try { cm.primaryClip?.getItemAt(0)?.coerceToText(a)?.toString() ?: "" } catch (_: Exception) { "" }
            if (t.isNotBlank()) et.setText(t.trim())
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = a.dp(8) })
        box.addView(inputRow, LinearLayout.LayoutParams(MATCH, WRAP))
        box.addView(err, LinearLayout.LayoutParams(MATCH, WRAP))
        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (busy) return
                val t = s?.toString() ?: ""
                val c = parse(t)
                err.visibility = if (t.isNotBlank() && c == null) View.VISIBLE else View.GONE
                if (c != null) { m.setArgb(c); syncAll(et) }
            }
        })
        et.setOnEditorActionListener { v, id, _ ->
            if (id == EditorInfo.IME_ACTION_DONE) { (a.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0); v.clearFocus(); true } else false
        }

        // ---- output formats
        box.addView(caption(a, "OUTPUT FORMAT"))
        val fmtRows = ArrayList<LinearLayout>()
        val fmtValues = ArrayList<TextView>()
        val fmtDots = ArrayList<View>()
        listOf("HEX", "RGB", "HSL").forEachIndexed { i, name ->
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(a.dp(14), a.dp(13), a.dp(14), a.dp(13)); isClickable = true }
            row.addView(TextView(a).apply { text = name; textSize = 13f; setTypeface(Typeface.MONOSPACE, Typeface.BOLD); setTextColor(a.color(R.color.accent)); minWidth = a.dp(44) })
            val v = TextView(a).apply { textSize = 14f; typeface = Typeface.MONOSPACE; setTextColor(a.color(R.color.text)); maxLines = 2 }
            fmtValues.add(v); row.addView(v, LinearLayout.LayoutParams(0, WRAP, 1f))
            val dot = View(a); fmtDots.add(dot); row.addView(dot, LinearLayout.LayoutParams(a.dp(18), a.dp(18)))
            row.setOnClickListener { fmt = i; Prefs.set("colorFmt", i); syncAll(null) }
            fmtRows.add(row); box.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = a.dp(6) })
        }
        box.addView(TextView(a).apply { text = "Tap a format to choose what Insert and Copy will use."; textSize = 12f; setTextColor(a.color(R.color.text_secondary)); setPadding(a.dp(4), a.dp(2), 0, 0) })

        // ---- readability
        box.addView(caption(a, "READABILITY"))
        class Card(val bg: Int, val title: String) {
            val sample = TextView(a).apply { text = "Aa"; textSize = 24f; setTypeface(typeface, Typeface.BOLD) }
            val ratio = TextView(a).apply { textSize = 13f; typeface = Typeface.MONOSPACE; setTextColor(if (luminance(bg) > 0.5) Color.parseColor("#0D1117") else Color.WHITE) }
            val grade = TextView(a).apply { textSize = 12f; setTypeface(typeface, Typeface.BOLD) }
            val root = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL; setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12))
                background = round(a, bg, a.color(R.color.border), 14)
                addView(TextView(a).apply { text = title; textSize = 10f; letterSpacing = 0.12f; setTypeface(typeface, Typeface.BOLD); setTextColor(if (luminance(bg) > 0.5) Color.parseColor("#57606A") else Color.parseColor("#8B949E")) })
                val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                r.addView(sample, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = a.dp(12) })
                val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
                col.addView(ratio); col.addView(grade); r.addView(col)
                addView(r)
            }
        }
        val onWhite = Card(Color.WHITE, "ON WHITE"); val onDark = Card(Color.parseColor("#0D1117"), "ON DARK")
        val cards = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        cards.addView(onWhite.root, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = a.dp(6) })
        cards.addView(onDark.root, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = a.dp(6) })
        box.addView(cards, LinearLayout.LayoutParams(MATCH, WRAP))
        box.addView(TextView(a).apply { text = "AAA and AA mean the text is easy to read. Fail means it is hard to read."; textSize = 12f; setTextColor(a.color(R.color.text_secondary)); setPadding(a.dp(4), a.dp(8), 0, a.dp(8)) })

        fun gradeOf(r: Double): Pair<String, Int> = when {
            r >= 7.0 -> "AAA" to Color.parseColor("#2EA043")
            r >= 4.5 -> "AA" to Color.parseColor("#2EA043")
            r >= 3.0 -> "AA Large only" to Color.parseColor("#D29922")
            else -> "Fail" to Color.parseColor("#E5534B")
        }

        fun outputs(c: Int) = listOf(hex(c), rgbText(c), hslText(c))

        // ---- refresh everything from the model
        syncAll = fun(except: View?) {
            val c = m.argb(); val rgb = m.rgb()
            newSwatch.color = c; newSwatch.valueText = hex(c); newSwatch.invalidate()
            sv.invalidate(); hueBar.invalidate(); alphaBar.invalidate()
            alphaTitle.text = "OPACITY  ${(m.a * 100f).roundToInt()}%"
            val hsl = toHsl(rgb)
            fun put(row: SRow, v: Int) { if (row.bar !== except) row.bar.progress = v }
            put(rS, Color.red(rgb)); put(gS, Color.green(rgb)); put(bS, Color.blue(rgb))
            put(hS, hsl[0].roundToInt() % 360); put(sS, hsl[1].roundToInt()); put(lS, hsl[2].roundToInt()); put(aS, (m.a * 100f).roundToInt())
            if (except !== et) {
                // the keyboard must let go of the old text first, otherwise it can write it back
                if (et.hasFocus()) {
                    et.clearFocus()
                    (a.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(et.windowToken, 0)
                }
                busy = true
                val t = hex(c)
                if (et.text.toString() != t) et.text.replace(0, et.text.length, t)
                err.visibility = View.GONE
                busy = false
            }
            val out = outputs(c)
            for (i in 0..2) {
                fmtValues[i].text = out[i]
                val sel = i == fmt
                fmtRows[i].background = round(a, if (sel) Color.parseColor("#2235D6A0") else a.color(R.color.bg_editor), if (sel) a.color(R.color.accent) else a.color(R.color.border), 12)
                fmtDots[i].background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    if (sel) { setColor(a.color(R.color.accent)); setStroke(a.dp(4), Color.parseColor("#2235D6A0")) } else { setColor(Color.TRANSPARENT); setStroke(a.dp(2), a.color(R.color.text_secondary)) }
                }
            }
            for (card in listOf(onWhite, onDark)) {
                val bgc = if (card === onWhite) Color.WHITE else Color.parseColor("#0D1117")
                val shown = ColorUtils.compositeColors(c, bgc)
                card.sample.setTextColor(shown)
                val r = contrast(shown, bgc)
                val (g, gc) = gradeOf(r)
                card.ratio.text = String.format(Locale.US, "%.2f : 1", r)
                card.grade.text = g; card.grade.setTextColor(gc)
            }
            palViews.forEach { (v, col) ->
                val sel = (col and 0x00FFFFFF) == (rgb and 0x00FFFFFF)
                v.background = GradientDrawable().apply { cornerRadius = a.dp(8).toFloat(); setColor(col); setStroke(a.dp(if (sel) 3 else 1), if (sel) Color.WHITE else 0x33FFFFFF) }
            }
        }
        oldSwatch?.setOnClickListener { m.setArgb(start); syncAll(null) }

        box.isFocusable = true; box.isFocusableInTouchMode = true
        paintTabs()
        syncAll(null)

        val dlg = AlertDialog.Builder(a).setView(ScrollView(a).apply { addView(box) })
            .setPositiveButton(if (replacing) "Replace" else "Insert", null)
            .setNeutralButton("Copy", null)
            .setNegativeButton("Cancel", null).create()
        dlg.window?.setBackgroundDrawable(GradientDrawable().apply { cornerRadius = a.dp(22).toFloat(); setColor(a.color(R.color.bg_secondary)) })
        dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        dlg.setOnShowListener {
            box.requestFocus()
            // clear, readable buttons (the default ones are dark gray on dark)
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).apply { setTextColor(a.color(R.color.accent)); setTypeface(typeface, Typeface.BOLD); textSize = 15f }
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL).apply { setTextColor(a.color(R.color.text)); textSize = 15f }
            dlg.getButton(AlertDialog.BUTTON_NEGATIVE).apply { setTextColor(a.color(R.color.text_secondary)); textSize = 15f }
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val c = m.argb(); remember(c); dlg.dismiss(); onInsert(outputs(c)[fmt])
            }
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val c = m.argb(); remember(c)
                val text = outputs(c)[fmt]
                (a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("CodeHub", text))
                Toast.makeText(a, "Copied  $text", Toast.LENGTH_SHORT).show()
            }
        }
        dlg.show()
    }
}
