package dev.pycode.app

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.WindowManager
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

object Dialogs {
    fun prompt(a: Activity, title: String, initial: String = "", hint: String = "", ok: String = "OK", onOk: (String) -> Unit) {
        val et = NameDialog.field(a, initial, hint).apply { inputType = InputType.TYPE_CLASS_TEXT; selectAll() }
        val box = linear(a).apply { pad(20, 10, 20, 0); addView(et, lp(MATCH, WRAP)) }
        val d = AlertDialog.Builder(a).setTitle(title).setView(box).setPositiveButton(ok) { _, _ -> onOk(et.text.toString()) }.setNegativeButton("Cancel", null).create()
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        d.show()
    }

    fun confirm(a: Activity, title: String, msg: String, ok: String = "OK", onOk: () -> Unit) {
        AlertDialog.Builder(a).setTitle(title).setMessage(msg).setPositiveButton(ok) { _, _ -> onOk() }.setNegativeButton("Cancel", null).show()
    }

    /** Bottom sheet with one card per option: an icon, then the label. */
    fun choose(a: Activity, title: String, items: List<String>, onPick: (Int) -> Unit) {
        val sheet = com.google.android.material.bottomsheet.BottomSheetDialog(a)
        fun box(color: Int, r: Float) = android.graphics.drawable.GradientDrawable().apply { setColor(color); cornerRadius = r }
        val col = linear(a).apply {
            pad(14, 10, 14, 18)
            val top = a.dp(26).toFloat()
            background = box(a.color(R.color.bg_secondary), 0f).apply { cornerRadii = floatArrayOf(top, top, top, top, 0f, 0f, 0f, 0f) }
        }
        col.addView(android.view.View(a).apply { background = box(a.color(R.color.border), 20f) }, lp(a.dp(42), a.dp(4)).apply { gravity = android.view.Gravity.CENTER_HORIZONTAL })
        col.addView(label(a, title, 18f).apply { setTypeface(typeface, android.graphics.Typeface.BOLD); pad(6, 14, 6, 8) })
        items.forEachIndexed { i, text ->
            val (icon, tint) = look(a, text)
            val row = linear(a, false).apply {
                gravity = android.view.Gravity.CENTER_VERTICAL; pad(14, 13, 14, 13); isClickable = true
                background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x3335D6A0),
                    box(a.color(R.color.bg_editor), a.dp(14).toFloat()).apply { setStroke(a.dp(1), a.color(R.color.border)) }, null)
                setOnClickListener { sheet.dismiss(); onPick(i) }
            }
            row.addView(android.widget.ImageView(a).apply { setImageResource(icon); setColorFilter(tint) }, lp(a.dp(22), a.dp(22)))
            row.addView(label(a, text, 15f).apply { pad(14, 0, 0, 0) }, lp(0, WRAP, 1f))
            row.focusRing()
            if (i == 0) row.post { row.requestFocus() }
            col.addView(row, lp(MATCH, WRAP).apply { topMargin = a.dp(7) })
        }
        sheet.setContentView(ScrollView(a).apply { addView(col) })
        (col.parent.parent as? android.view.View)?.setBackgroundColor(0)
        sheet.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        sheet.show()
    }

    private fun look(a: Activity, text: String): Pair<Int, Int> {
        val t = text.lowercase()
        val (icon, hex) = when {
            "delete" in t -> R.drawable.ic_close to "#FF6B6B"
            "rename" in t -> R.drawable.ic_m_replace to "#FF7AC6"
            "duplicate" in t || "save" in t -> R.drawable.ic_m_saveas to "#2FB8E6"
            "export" in t -> R.drawable.ic_save to "#35D6A0"
            "install" in t -> R.drawable.ic_m_pkg to "#FF9F43"
            "switch" in t -> R.drawable.ic_m_swap to "#9B7BFF"
            "folder" in t || "project" in t || "zip" in t -> R.drawable.ic_folder to "#FFB347"
            else -> R.drawable.ic_m_file to "#4D8DF7"
        }
        return icon to android.graphics.Color.parseColor(hex)
    }

    fun message(a: Activity, title: String, msg: String) {
        AlertDialog.Builder(a).setTitle(title).setMessage(msg).setPositiveButton("OK", null).show()
    }

    /** Runs [work] on a background thread, streaming its log lines into a dialog. Result text is appended at the end. */
    fun runWithLog(a: Activity, title: String, work: (PkgCallback) -> String, onDone: () -> Unit = {}) {
        val log = TextView(a).apply { typeface = android.graphics.Typeface.MONOSPACE; textSize = 12f; setTextColor(a.color(R.color.text)); pad(12, 8, 12, 8) }
        val bar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val sv = ScrollView(a).apply { addView(log) }
        val box = linear(a).apply { addView(bar, lp(MATCH, WRAP)); addView(sv, lp(MATCH, a.dp(260))) }
        val d = AlertDialog.Builder(a).setTitle(title).setView(box).setCancelable(false).setPositiveButton("Close", null).create()
        d.show(); d.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
        val cb = PkgCallback({ s -> a.runOnUiThread { log.append(s + "\n"); sv.post { sv.fullScroll(ScrollView.FOCUS_DOWN) } } }, { p -> a.runOnUiThread { bar.progress = p } })
        Thread {
            val res = try { work(cb) } catch (t: Throwable) { "Failed: " + (t.message ?: t.toString()) }
            a.runOnUiThread { log.append("\n$res\n"); d.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true; onDone() }
        }.start()
    }
}
