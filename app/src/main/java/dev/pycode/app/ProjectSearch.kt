package dev.pycode.app

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.widget.*
import java.io.File
import java.util.concurrent.Executors

/** Finds a word or phrase in every text file of the open project. */
object ProjectSearch {
    private class Hit(val file: File, val line: Int, val text: String)
    private val skipDirs = setOf(".git", "node_modules", "pypackages", "__pycache__", "build", ".gradle", ".idea")
    private val skipExt = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "ico", "zip", "gz", "7z", "pdf", "xlsx", "xls", "so", "jar", "apk", "db", "sqlite", "mp3", "mp4", "wav", "ttf", "otf", "woff", "woff2", "pyc")

    private fun search(root: File, q: String, limit: Int): List<Hit> {
        val out = ArrayList<Hit>()
        fun walk(d: File, depth: Int) {
            if (out.size >= limit || depth > 8) return
            val kids = d.listFiles()?.sortedBy { it.name } ?: return
            for (f in kids) {
                if (out.size >= limit) return
                if (f.isLink()) continue
                if (f.isDirectory) { if (f.name !in skipDirs) walk(f, depth + 1); continue }
                if (f.extension.lowercase() in skipExt || f.length() > 1_000_000 || f.name.startsWith(".hub-run-")) continue
                val bytes = try { f.readBytes() } catch (_: Exception) { continue }
                if (bytes.take(4096).any { it == 0.toByte() }) continue
                val lines = String(bytes, Charsets.UTF_8).lines()
                for ((i, l) in lines.withIndex()) {
                    if (l.contains(q, ignoreCase = true)) { out.add(Hit(f, i + 1, l.trim().take(120))); if (out.size >= limit) return }
                }
            }
        }
        walk(root, 0)
        return out
    }

    fun show(act: Activity, root: File, open: (File, Int) -> Unit) {
        val main = Handler(Looper.getMainLooper()); val pool = Executors.newSingleThreadExecutor()
        val et = EditText(act).apply { hint = "Find in all files of this project"; setSingleLine(); imeOptions = EditorInfo.IME_ACTION_SEARCH }
        val status = TextView(act).apply { textSize = 12f; setPadding(0, act.dp(6), 0, act.dp(6)) }
        val lv = ListView(act)
        val shown = ArrayList<Hit>()
        val names = ArrayList<String>()
        val ad = ArrayAdapter(act, android.R.layout.simple_list_item_1, names)
        lv.adapter = ad
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(act.dp(16), act.dp(8), act.dp(16), 0); addView(et); addView(status); addView(lv, LinearLayout.LayoutParams(MATCH, act.dp(340))) }
        val dlg = AlertDialog.Builder(act).setTitle("Search in project").setView(box).setNegativeButton("Close", null).create()
        var seq = 0
        fun run() {
            val q = et.text.toString().trim(); val my = ++seq
            if (q.length < 2) { shown.clear(); names.clear(); ad.notifyDataSetChanged(); status.text = "Type at least 2 letters"; return }
            status.text = "Searching…"
            pool.execute {
                val hits = search(root, q, 300)
                main.post {
                    if (my != seq) return@post
                    shown.clear(); shown.addAll(hits); names.clear()
                    names.addAll(hits.map { it.file.relativeTo(root).path + ":" + it.line + "   " + it.text })
                    ad.notifyDataSetChanged()
                    status.text = if (hits.isEmpty()) "Nothing found" else (if (hits.size >= 300) "300+ matches (showing the first 300)" else hits.size.toString() + " matches")
                }
            }
        }
        var pending: Runnable? = null
        et.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { pending?.let { main.removeCallbacks(it) }; pending = Runnable { run() }.also { main.postDelayed(it, 450) } }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        et.setOnEditorActionListener { _, _, _ -> run(); true }
        lv.setOnItemClickListener { _, _, pos, _ -> shown.getOrNull(pos)?.let { dlg.dismiss(); open(it.file, it.line) } }
        dlg.setOnDismissListener { seq++; pool.shutdownNow() }
        dlg.show()
        et.requestFocus()
    }
}
