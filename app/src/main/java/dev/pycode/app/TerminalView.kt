package dev.pycode.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.pycode.app.data.Prefs

/** Virtualised terminal: one RecyclerView row per output line, capped by the "output history" setting. */
class TerminalView(ctx: Context) : RecyclerView(ctx) {
    private val lines = ArrayList<SpannableStringBuilder>()
    private var openLine = false // last line has no trailing newline yet
    private var fontSize = 14f
    private val lm = LinearLayoutManager(ctx)
    private var cursor = 0          // write position inside the open (last) line: '\r' moves it back to 0 so the line is overwritten
    private var pendingEsc = ""     // an escape sequence that was cut in half at the end of the previous chunk
    private var sgrFg: Int? = null; private var sgrBg: Int? = null
    private var sgrBold = false; private var sgrUnder = false; private var sgrDim = false

    companion object {
        const val STDOUT = "stdout"; const val STDERR = "stderr"; const val INPUT = "input"; const val INFO = "info"
        fun colorFor(kind: String) = when (kind) {
            STDERR -> Color.parseColor("#FF5555"); INPUT -> Color.parseColor("#35D6A0")
            INFO -> Color.parseColor("#8B949E"); "warn" -> Color.parseColor("#E3B341"); else -> Color.parseColor("#E6EDF3")
        }
    }

    init {
        layoutManager = lm
        itemAnimator = null
        setBackgroundColor(Color.parseColor("#10151D"))
        adapter = object : Adapter<VH>() {
            override fun onCreateViewHolder(p: ViewGroup, t: Int) = VH(TextView(p.context).apply {
                typeface = Typeface.MONOSPACE; layoutParams = LayoutParams(MATCH, WRAP); setPadding(context.dp(14), context.dp(1), context.dp(14), context.dp(1)); setLineSpacing(context.dp(3).toFloat(), 1f)
                movementMethod = LinkMovementMethod.getInstance(); setTextColor(Color.parseColor("#E6EDF3"))
            })
            override fun getItemCount() = lines.size
            override fun onBindViewHolder(h: VH, i: Int) { (h.itemView as TextView).apply { textSize = fontSize; text = lines[i].ifEmpty { " " } } }
        }
        applyFont()
    }
    class VH(v: View) : ViewHolder(v)

    fun applyFont() { fontSize = Prefs.int("termFontSize", 14).toFloat(); adapter?.notifyDataSetChanged() }

    /** Length of the escape sequence that starts at [i], or -1 when the text ends in the middle of it. */
    private fun escLen(t: String, i: Int): Int {
        val n = t.length
        if (i + 1 >= n) return -1
        val nx = t[i + 1]
        if (nx == '[') {
            var j = i + 2
            while (j < n && t[j].code >= 0x30 && t[j].code <= 0x3F) j++
            while (j < n && t[j].code >= 0x20 && t[j].code <= 0x2F) j++
            return if (j >= n) -1 else j - i + 1
        }
        if (nx == ']') {
            var j = i + 2
            while (j < n) {
                if (t[j] == '\u0007') return j - i + 1
                if (t[j] == '\u001B' && j + 1 < n && t[j + 1] == '\\') return j + 2 - i
                j++
            }
            return -1
        }
        return 2
    }

    private fun newLineIfNeeded() {
        if (lines.isEmpty() || !openLine) { lines.add(SpannableStringBuilder()); openLine = true; cursor = 0 }
    }

    fun append(text0: String, kind: String = STDOUT) {
        val text = pendingEsc + text0
        pendingEsc = ""
        if (text.isEmpty()) return
        val atBottom = !canScrollVertically(1)
        val before = lines.size
        val changedFrom = maxOf(before - 1, 0)
        val plain = StringBuilder()
        var i = 0
        val n = text.length
        while (i < n) {
            val c = text[i]
            if (c == '\n' || c == '\r' || c == '\u001B' || c == '\u0008' || (c.code < 0x20 && c != '\t')) {
                if (plain.isNotEmpty()) { newLineIfNeeded(); writeAt(lines.last(), plain.toString(), kind); plain.setLength(0) }
                if (c == '\n') {
                    newLineIfNeeded(); openLine = false; cursor = 0
                } else if (c == '\r') {
                    if (i + 1 < n && text[i + 1] == '\n') { i++; newLineIfNeeded(); openLine = false; cursor = 0 }
                    else { newLineIfNeeded(); cursor = 0 }   // back to column 0 of the same line: what follows overwrites it
                } else if (c == '\u001B') {
                    val len = escLen(text, i)
                    if (len < 0) { pendingEsc = text.substring(i); i = n }
                    else {
                        if (text[i + 1] == '[') csi(text.substring(i + 2, i + len - 1), text[i + len - 1])
                        i += len - 1
                    }
                } else if (c == '\u0008') {
                    if (cursor > 0) cursor--
                }
                // any other control character is not printable and is dropped
            } else {
                plain.append(c)
            }
            i++
        }
        if (plain.isNotEmpty()) { newLineIfNeeded(); writeAt(lines.last(), plain.toString(), kind) }
        val cap = Prefs.int("termHistory", 5000)
        var removed = 0
        while (lines.size > cap) { lines.removeAt(0); removed++ }
        if (removed > 0) {
            adapter?.notifyDataSetChanged()
        } else {
            if (before > 0) adapter?.notifyItemRangeChanged(changedFrom, 1)
            if (lines.size > before) adapter?.notifyItemRangeInserted(before, lines.size - before)
        }
        if (atBottom) scrollToPosition(maxOf(lines.size - 1, 0))
    }

    /** Writes [s] at the cursor of [sb], overwriting what is there (this is what makes "\r" progress bars update in place). */
    private fun writeAt(sb: SpannableStringBuilder, s: String, kind: String) {
        if (cursor > sb.length) { sb.append(" ".repeat(cursor - sb.length)) }
        val end = minOf(cursor + s.length, sb.length)
        sb.replace(cursor, end, s)
        val st = cursor; val en = cursor + s.length
        val fixed = sgrFg
        var fg: Int = if (fixed != null) fixed else colorFor(kind)
        if (sgrDim && fixed == null) fg = (fg and 0x00FFFFFF) or 0x66000000 or 0x33000000
        sb.setSpan(ForegroundColorSpan(fg), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val bgc = sgrBg
        if (bgc != null) sb.setSpan(BackgroundColorSpan(bgc), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (sgrBold) sb.setSpan(StyleSpan(Typeface.BOLD), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (sgrUnder) sb.setSpan(UnderlineSpan(), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        cursor = en
    }

    /** Handles one "ESC [ params final" sequence: colours/styles (m) and erasing part of the line (K). Other cursor moves are ignored. */
    private fun csi(params: String, fin: Char) {
        if (fin == 'm') { sgr(params); return }
        if (fin == 'G') { cursor = maxOf((params.toIntOrNull() ?: 1) - 1, 0); return }
        if (fin == 'J') {
            val mode = if (params.isEmpty()) 0 else (params.toIntOrNull() ?: 0)
            if (mode >= 2) clear()
            return
        }
        if (fin == 'K') {
            if (lines.isEmpty() || !openLine) return
            val sb = lines.last()
            val mode = if (params.isEmpty()) 0 else (params.toIntOrNull() ?: 0)
            val upTo = minOf(cursor, sb.length)
            if (mode == 0) {
                if (cursor < sb.length) sb.delete(cursor, sb.length)
            } else if (mode == 1) {
                sb.replace(0, upTo, " ".repeat(upTo))
            } else if (mode == 2) {
                sb.clear(); cursor = 0
            }
        }
    }

    private val basic = intArrayOf(0x000000, 0xCD3131, 0x0DBC79, 0xE5E510, 0x2472C8, 0xBC3FBC, 0x11A8CD, 0xE5E5E5)
    private val bright = intArrayOf(0x666666, 0xF14C4C, 0x23D18B, 0xF5F543, 0x3B8EEA, 0xD670D6, 0x29B8DB, 0xFFFFFF)
    private val opaque = 0xFF shl 24

    private fun cubeLevel(x: Int): Int = if (x == 0) 0 else 55 + x * 40

    /** xterm 256-colour palette entry as an opaque ARGB colour, or null when out of range. */
    private fun pal(idx: Int): Int? {
        if (idx < 0 || idx > 255) return null
        if (idx < 8) return opaque or basic[idx]
        if (idx < 16) return opaque or bright[idx - 8]
        if (idx < 232) {
            val k = idx - 16
            return opaque or (cubeLevel(k / 36) shl 16) or (cubeLevel((k / 6) % 6) shl 8) or cubeLevel(k % 6)
        }
        val g = 8 + (idx - 232) * 10
        return opaque or (g shl 16) or (g shl 8) or g
    }

    private fun sgr(params: String) {
        val p: List<Int> = if (params.isEmpty()) listOf(0) else params.split(';', ':').map { it.toIntOrNull() ?: 0 }
        var k = 0
        while (k < p.size) {
            val c = p[k]
            if (c == 0) {
                sgrFg = null; sgrBg = null; sgrBold = false; sgrUnder = false; sgrDim = false
            } else if (c == 1) {
                sgrBold = true
            } else if (c == 2) {
                sgrDim = true
            } else if (c == 4) {
                sgrUnder = true
            } else if (c == 22) {
                sgrBold = false; sgrDim = false
            } else if (c == 24) {
                sgrUnder = false
            } else if (c >= 30 && c <= 37) {
                sgrFg = pal(c - 30)
            } else if (c == 39) {
                sgrFg = null
            } else if (c >= 40 && c <= 47) {
                sgrBg = pal(c - 40)
            } else if (c == 49) {
                sgrBg = null
            } else if (c >= 90 && c <= 97) {
                sgrFg = pal(c - 90 + 8)
            } else if (c >= 100 && c <= 107) {
                sgrBg = pal(c - 100 + 8)
            } else if (c == 38 || c == 48) {
                var col: Int? = null
                if (k + 2 < p.size && p[k + 1] == 5) {
                    col = pal(p[k + 2]); k += 2
                } else if (k + 4 < p.size && p[k + 1] == 2) {
                    col = opaque or ((p[k + 2] and 255) shl 16) or ((p[k + 3] and 255) shl 8) or (p[k + 4] and 255); k += 4
                }
                if (c == 38) { sgrFg = col } else { sgrBg = col }
            }
            k++
        }
    }

    /** How many monospace characters fit on one line (used so tables can be sized to the screen). */
    fun columns(): Int {
        val px = (if (width > 0) width else resources.displayMetrics.widthPixels) - 2 * context.dp(14)
        val paint = android.graphics.Paint().apply { typeface = Typeface.MONOSPACE; textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, fontSize, resources.displayMetrics) }
        val cw = paint.measureText("0")
        if (cw <= 0f) return 40
        return maxOf((px / cw).toInt() - 1, 20)
    }

    /** Appends a clickable line (used for traceback locations). */
    fun appendLink(text: String, kind: String, onClick: () -> Unit) {
        if (openLine) append("\n", kind)
        val sb = SpannableStringBuilder(text)
        sb.setSpan(ForegroundColorSpan(colorFor(kind)), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(object : ClickableSpan() {
            override fun onClick(w: View) = onClick()
            override fun updateDrawState(ds: TextPaint) { ds.color = Color.parseColor("#58A6FF"); ds.isUnderlineText = true }
        }, 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        lines.add(sb); openLine = false; cursor = 0
        adapter?.notifyItemInserted(lines.size - 1); scrollToPosition(lines.size - 1)
    }

    fun clear() { lines.clear(); openLine = false; cursor = 0; pendingEsc = ""; sgrFg = null; sgrBg = null; sgrBold = false; sgrUnder = false; sgrDim = false; adapter?.notifyDataSetChanged() }
    fun allText(): String = lines.joinToString("\n") { it.toString() }
}
