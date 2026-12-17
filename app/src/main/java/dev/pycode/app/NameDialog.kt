package dev.pycode.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import java.io.File

/**
 * File names always need a known extension (.py .html .css .js .sql ...), because the extension decides the language,
 * how the file runs and which suggestions appear. The new-file dialog shows every type as a row (scrolls on small screens).
 */
object NameDialog {
    private fun toast(a: Activity, s: String) = Toast.makeText(a, s, Toast.LENGTH_SHORT).show()

    /** Only the last code ending is kept: "a.py.html.js" becomes "a.js", "jquery.min.js" stays as it is. */
    private val extraEndings = Regex("(\\.(py|html|htm|css|js|sql|json|txt|md))+(?=\\.(py|html|htm|css|js|sql|json|txt|md)$)", RegexOption.IGNORE_CASE)
    private fun single(n: String) = n.trimStart('.').replace(extraEndings, "")

    fun field(a: Activity, text: String, hint: String) = EditText(a).apply {
        setText(text); this.hint = hint; setSingleLine(); setSelection(text.length)
        setTextColor(a.color(R.color.text)); setHintTextColor(a.color(R.color.text_secondary)); textSize = 16f
        setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12))
        background = GradientDrawable().apply { cornerRadius = a.dp(12).toFloat(); setColor(a.color(R.color.bg_editor)); setStroke(a.dp(1), a.color(R.color.border)) }
    }

    private fun roundDialog(a: Activity, dlg: AlertDialog) {
        dlg.window?.setBackgroundDrawable(GradientDrawable().apply { cornerRadius = a.dp(22).toFloat(); setColor(a.color(R.color.bg_secondary)) })
    }

    private fun heading(a: Activity, t: String) = TextView(a).apply {
        text = t; textSize = 19f; setTypeface(typeface, Typeface.BOLD); setTextColor(a.color(R.color.text)); setPadding(0, 0, 0, a.dp(14))
    }

    /** New file: a name box and a list of file types. Typing a known extension in the box also works. */
    fun newFile(a: Activity, startExt: String, startName: String = "", title: String = "New file", onOk: (String) -> Unit) {
        val et = field(a, startName, "File name")
        var selected = Lang.pickable.indexOf(startExt).coerceAtLeast(0)
        val rows = ArrayList<View>()
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.dp(22), a.dp(22), a.dp(22), a.dp(8)) }
        box.addView(heading(a, title))
        box.addView(et, LinearLayout.LayoutParams(MATCH, WRAP))
        box.addView(TextView(a).apply { text = "FILE TYPE"; textSize = 11f; letterSpacing = 0.12f; setTypeface(typeface, Typeface.BOLD); setTextColor(a.color(R.color.text_secondary)); setPadding(a.dp(4), a.dp(18), 0, a.dp(8)) })

        fun paint() = rows.forEachIndexed { i, r ->
            val sel = i == selected
            r.background = GradientDrawable().apply {
                cornerRadius = a.dp(12).toFloat()
                setColor(if (sel) Color.parseColor("#2235D6A0") else Color.TRANSPARENT)
                setStroke(a.dp(1), if (sel) a.color(R.color.accent) else Color.TRANSPARENT)
            }
            (r as LinearLayout).getChildAt(0).alpha = if (sel) 1f else 0.25f
        }
        Lang.choices.forEachIndexed { i, (ext, desc) ->
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(a.dp(12), a.dp(11), a.dp(12), a.dp(11)); isClickable = true }
            row.addView(View(a).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(a.color(R.color.accent)) } }, LinearLayout.LayoutParams(a.dp(10), a.dp(10)).apply { rightMargin = a.dp(12) })
            row.addView(TextView(a).apply { text = ext; textSize = 16f; typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD); setTextColor(a.color(R.color.accent)); minWidth = a.dp(66) })
            row.addView(TextView(a).apply { text = desc; textSize = 14f; setTextColor(a.color(R.color.text_secondary)) }, LinearLayout.LayoutParams(0, WRAP, 1f))
            row.setOnClickListener { selected = i; paint(); (a.currentFocus as? EditText)?.clearFocus() }
            rows.add(row); box.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = a.dp(4) })
        }
        paint()
        val dlg = AlertDialog.Builder(a).setView(ScrollView(a).apply { addView(box) }).setPositiveButton("Create", null).setNegativeButton("Cancel", null).create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val typed = et.text.toString().trim()
                if (typed.isEmpty() || typed == ".") { toast(a, "Type a file name"); return@setOnClickListener }
                val name = when {
                    Lang.hasKnownExt(typed) -> typed
                    typed.contains('.') && typed.substringAfterLast('.').let { it.isNotEmpty() && it.length <= 5 && it.all { c -> c.isLetterOrDigit() } } ->
                        { toast(a, "Unknown ending. Pick a file type from the list instead."); return@setOnClickListener }
                    else -> typed.trimEnd('.') + Lang.pickable[selected]
                }
                dlg.dismiss(); onOk(single(name))
            }
        }
        roundDialog(a, dlg)
        dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dlg.show()
    }

    /** Rename with extension: the whole name (including the ending) can be changed. */
    fun renameFull(a: Activity, f: File, onOk: (String) -> Unit) {
        val et = field(a, f.name, "File name")
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.dp(22), a.dp(22), a.dp(22), a.dp(8)) }
        box.addView(heading(a, "Rename file"))
        box.addView(et, LinearLayout.LayoutParams(MATCH, WRAP))
        box.addView(TextView(a).apply { text = "You can change the ending too, for example .py or .html. A file without a known ending opens as plain text."; textSize = 12f; setTextColor(a.color(R.color.text_secondary)); setPadding(a.dp(4), a.dp(10), 0, a.dp(6)) })
        val dlg = AlertDialog.Builder(a).setView(box).setPositiveButton("Rename", null).setNegativeButton("Cancel", null).create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n = et.text.toString().trim()
                if (n.isEmpty() || n == ".") { toast(a, "Type a file name"); return@setOnClickListener }
                dlg.dismiss(); onOk(single(n))
            }
        }
        roundDialog(a, dlg)
        dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dlg.show()
    }

    /** Rename: only the name part is editable; the extension is fixed. Folders can be renamed freely. */
    fun rename(a: Activity, f: File, onOk: (String) -> Unit) {
        if (f.isDirectory) { Dialogs.prompt(a, "Rename folder", f.name) { onOk(it) }; return }
        val ext = if (f.extension.isEmpty()) "" else "." + f.extension
        if (ext.isEmpty()) { newFile(a, ".py", f.name, "Rename file", onOk); return }   // old file without extension: it must get one now
        val et = field(a, f.nameWithoutExtension, "File name")
        val lock = TextView(a).apply { text = ext; textSize = 17f; setTypeface(typeface, Typeface.BOLD); setTextColor(a.color(R.color.accent)); setPadding(a.dp(8), 0, 0, 0) }
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.dp(22), a.dp(22), a.dp(22), a.dp(8)) }
        box.addView(heading(a, "Rename file"))
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(et, LinearLayout.LayoutParams(0, WRAP, 1f)); row.addView(lock, LinearLayout.LayoutParams(WRAP, WRAP))
        box.addView(row)
        box.addView(TextView(a).apply { text = "The ending $ext stays the same. To change it too, use “Rename with extension”."; textSize = 12f; setTextColor(a.color(R.color.text_secondary)); setPadding(a.dp(4), a.dp(10), 0, a.dp(6)) })
        val dlg = AlertDialog.Builder(a).setView(box).setPositiveButton("Rename", null).setNegativeButton("Cancel", null).create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val base = et.text.toString().trim().removeSuffix(ext).trimEnd('.')
                if (base.isEmpty()) { toast(a, "Type a file name"); return@setOnClickListener }
                dlg.dismiss(); onOk(single(base + ext))
            }
        }
        roundDialog(a, dlg)
        dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dlg.show()
    }
}
