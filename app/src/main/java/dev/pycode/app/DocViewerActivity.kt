package dev.pycode.app

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Xml
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.ZipFile

/** Shows a PDF or an Excel (.xlsx) file made by a program, inside the app. */
class DocViewerActivity : AppCompatActivity() {
    private var database: android.database.sqlite.SQLiteDatabase? = null
    private var renderer: PdfRenderer? = null
    private var pfd: ParcelFileDescriptor? = null
    private val pool = Executors.newSingleThreadExecutor()

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val f = File(intent.getStringExtra("path") ?: ""); val ext = f.extension.lowercase()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(color(R.color.bg_main)) }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(color(R.color.bg_secondary)); setPadding(dp(4), 0, dp(8), 0) }
        bar.addView(backButton { finish() }, LinearLayout.LayoutParams(dp(48), dp(52)))
        bar.addView(TextView(this).apply { text = f.name; textSize = 15f; setTypeface(typeface, Typeface.BOLD); setTextColor(color(R.color.text)); maxLines = 1 }, LinearLayout.LayoutParams(0, WRAP, 1f))
        val mime = when (ext) { "pdf" -> "application/pdf"; "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"; else -> "application/octet-stream" }
        bar.addView(TextView(this).apply { text = "Share"; textSize = 14f; gravity = Gravity.CENTER; setTextColor(color(R.color.accent)); setPadding(dp(12), 0, dp(12), 0); setOnClickListener { ImageActions.shareFile(this@DocViewerActivity, f, mime) } }, LinearLayout.LayoutParams(WRAP, dp(52)))
        col.addView(bar, LinearLayout.LayoutParams(MATCH, dp(52)))
        fun message(t: String) = col.addView(TextView(this).apply { text = t; textSize = 15f; setTextColor(color(R.color.text_secondary)); setPadding(dp(20), dp(24), dp(20), 0) })
        when {
            !f.isFile -> message("The file is gone.")
            ext == "pdf" -> showPdf(f, col, ::message)
            ext == "xlsx" -> showXlsx(f, col, ::message)
            ext in setOf("db", "sqlite", "sqlite3") -> showDb(f, col, ::message)
            else -> message("This file type cannot be shown here.")
        }
        setContentView(col); fitSystemBars(col)
    }

    private fun showPdf(f: File, col: LinearLayout, message: (String) -> Unit) {
        val r = try {
            val d = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY); pfd = d; PdfRenderer(d)
        } catch (e: Exception) { message("Cannot open this PDF: " + (e.message ?: e.javaClass.simpleName)); return }
        renderer = r
        if (r.pageCount == 0) { message("This PDF has no pages."); return }
        val width = resources.displayMetrics.widthPixels
        val ui = Handler(Looper.getMainLooper())
        class VH(val img: ImageView) : RecyclerView.ViewHolder(img)
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@DocViewerActivity); setBackgroundColor(Color.parseColor("#3A3F47")); setPadding(0, dp(6), 0, dp(6)); clipToPadding = false
            adapter = object : RecyclerView.Adapter<VH>() {
                override fun getItemCount() = r.pageCount
                override fun onCreateViewHolder(p: ViewGroup, t: Int) = VH(ImageView(p.context).apply {
                    adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(Color.WHITE)
                    layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(3), 0, dp(3)) }
                })
                override fun onBindViewHolder(h: VH, pos: Int) {
                    h.img.setImageDrawable(null); h.img.minimumHeight = (width * 1.4).toInt()
                    pool.execute {
                        val bmp = try {
                            synchronized(r) {
                                val pg = r.openPage(pos)
                                val b = Bitmap.createBitmap(width, maxOf(1, width * pg.height / pg.width), Bitmap.Config.ARGB_8888)
                                b.eraseColor(Color.WHITE); pg.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); pg.close(); b
                            }
                        } catch (_: Throwable) { null }
                        ui.post { if (bmp != null && h.bindingAdapterPosition == pos) { h.img.minimumHeight = 0; h.img.setImageBitmap(bmp) } }
                    }
                }
                override fun onViewRecycled(h: VH) { h.img.setImageDrawable(null) }
            }
        }
        col.addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    private fun showXlsx(f: File, col: LinearLayout, message: (String) -> Unit) {
        val html = try { xlsxToHtml(f) } catch (e: Exception) { message("Cannot read this Excel file: " + (e.message ?: e.javaClass.simpleName)); return }
        val web = WebView(this).apply { setBackgroundColor(Color.WHITE); settings.javaScriptEnabled = false; settings.setSupportZoom(true); settings.builtInZoomControls = true; settings.displayZoomControls = false }
        web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
        col.addView(web, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    /** A SQLite database file: pick a table, see its columns and the first rows. Read only, so nothing can be damaged. */
    private fun showDb(f: File, col: LinearLayout, message: (String) -> Unit) {
        val db = try { android.database.sqlite.SQLiteDatabase.openDatabase(f.absolutePath, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY) }
            catch (e: Exception) { message("This is not a database CodeHub can read: " + (e.message ?: "")); return }
        database = db
        val tables = ArrayList<String>()
        db.rawQuery("SELECT name FROM sqlite_master WHERE type IN ('table','view') AND name NOT LIKE 'sqlite_%' ORDER BY name", null).use { c -> while (c.moveToNext()) tables.add(c.getString(0)) }
        if (tables.isEmpty()) { message("This database has no tables."); return }
        val spin = android.widget.Spinner(this)
        spin.adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, tables)
        col.addView(spin, LinearLayout.LayoutParams(MATCH, dp(48)))
        val web = WebView(this).apply { setBackgroundColor(Color.WHITE); settings.javaScriptEnabled = false; settings.builtInZoomControls = true; settings.displayZoomControls = false }
        col.addView(web, LinearLayout.LayoutParams(MATCH, 0, 1f))
        fun show(table: String) {
            val q = "\"" + table.replace("\"", "\"\"") + "\""
            val sb = StringBuilder("<html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>body{font-family:sans-serif;margin:8px}table{border-collapse:collapse;font-size:14px}td,th{border:1px solid #c8ccd0;padding:4px 8px;white-space:nowrap}th{background:#eef1f4}.n{color:#8c959f;font-style:italic}p{color:#555}</style></head><body>")
            try {
                var total = 0L
                db.rawQuery("SELECT COUNT(*) FROM $q", null).use { if (it.moveToFirst()) total = it.getLong(0) }
                sb.append("<p>").append(esc(table)).append(": ").append(total).append(" row").append(if (total == 1L) "" else "s").append(if (total > 500) " (the first 500 are shown)" else "").append("</p><div style=\"overflow-x:auto\"><table>")
                db.rawQuery("SELECT * FROM $q LIMIT 500", null).use { c ->
                    sb.append("<tr>"); for (i in 0 until c.columnCount) sb.append("<th>").append(esc(c.getColumnName(i))).append("</th>"); sb.append("</tr>")
                    while (c.moveToNext()) {
                        sb.append("<tr>")
                        for (i in 0 until c.columnCount) when (c.getType(i)) {
                            android.database.Cursor.FIELD_TYPE_NULL -> sb.append("<td class=n>NULL</td>")
                            android.database.Cursor.FIELD_TYPE_BLOB -> sb.append("<td class=n>&lt;blob ").append(c.getBlob(i).size).append(" bytes&gt;</td>")
                            else -> sb.append("<td>").append(esc(c.getString(i) ?: "")).append("</td>")
                        }
                        sb.append("</tr>")
                    }
                }
                sb.append("</table></div>")
            } catch (e: Exception) { sb.append("<p>Cannot read this table: ").append(esc(e.message ?: "")).append("</p>") }
            web.loadDataWithBaseURL(null, sb.append("</body></html>").toString(), "text/html", "utf-8", null)
        }
        spin.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) = show(tables[pos])
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun colIndex(ref: String): Int { var n = 0; for (ch in ref) { if (ch in 'A'..'Z') n = n * 26 + (ch - 'A' + 1) else break }; return maxOf(0, n - 1) }

    /** A small reader for .xlsx (a zip of XML files): every sheet becomes a table. Formulas show their last saved result. */
    private fun xlsxToHtml(f: File): String {
        ZipFile(f).use { z ->
            fun open(name: String) = z.getEntry(name)?.let { z.getInputStream(it) }
            val shared = ArrayList<String>()
            open("xl/sharedStrings.xml")?.use { ins ->
                val p = Xml.newPullParser(); p.setInput(ins, "UTF-8")
                val sb = StringBuilder(); var inT = false; var inSi = false
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    when (ev) {
                        XmlPullParser.START_TAG -> when (p.name) { "si" -> { sb.setLength(0); inSi = true }; "t" -> inT = true }
                        XmlPullParser.TEXT -> if (inT && inSi) sb.append(p.text)
                        XmlPullParser.END_TAG -> when (p.name) { "t" -> inT = false; "si" -> { shared.add(sb.toString()); inSi = false } }
                    }
                    ev = p.next()
                }
            }
            val names = ArrayList<String>()
            open("xl/workbook.xml")?.use { ins ->
                val p = Xml.newPullParser(); p.setInput(ins, "UTF-8")
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) { if (ev == XmlPullParser.START_TAG && p.name == "sheet") names.add(p.getAttributeValue(null, "name") ?: ""); ev = p.next() }
            }
            val sheetFiles = z.entries().asSequence().map { it.name }.filter { Regex("xl/worksheets/sheet\\d+\\.xml").matches(it) }.sortedBy { Regex("\\d+").find(it.substringAfterLast('/'))!!.value.toInt() }.toList()
            val out = StringBuilder("<html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>body{font-family:sans-serif;margin:8px}h3{margin:14px 0 6px}table{border-collapse:collapse;font-size:14px}td,th{border:1px solid #c8ccd0;padding:4px 8px;white-space:nowrap}tr:first-child td{background:#eef1f4;font-weight:bold}</style></head><body>")
            if (sheetFiles.isEmpty()) out.append("<p>This file has no sheets.</p>")
            for ((idx, name) in sheetFiles.withIndex()) {
                out.append("<h3>").append(esc(names.getOrNull(idx) ?: ("Sheet " + (idx + 1)))).append("</h3><div style=\"overflow-x:auto\"><table>")
                open(name)?.use { ins ->
                    val p = Xml.newPullParser(); p.setInput(ins, "UTF-8")
                    var rows = 0; var cells = 0; var cur = 0
                    var ref = ""; var type = ""; var v = ""; var inV = false; var inIs = false; var inT = false; val isb = StringBuilder()
                    var ev = p.eventType
                    while (ev != XmlPullParser.END_DOCUMENT && rows <= 3000) {
                        when (ev) {
                            XmlPullParser.START_TAG -> when (p.name) {
                                "row" -> { out.append("<tr>"); cur = 0; rows++ }
                                "c" -> { ref = p.getAttributeValue(null, "r") ?: ""; type = p.getAttributeValue(null, "t") ?: ""; v = ""; isb.setLength(0) }
                                "v" -> inV = true
                                "is" -> inIs = true
                                "t" -> if (inIs) inT = true
                            }
                            XmlPullParser.TEXT -> { if (inV) v += p.text; if (inT) isb.append(p.text) }
                            XmlPullParser.END_TAG -> when (p.name) {
                                "v" -> inV = false
                                "t" -> inT = false
                                "is" -> inIs = false
                                "c" -> {
                                    val at = if (ref.isNotEmpty()) colIndex(ref) else cur
                                    if (at < 100) {
                                        while (cur < at) { out.append("<td></td>"); cur++ }
                                        val text = when (type) {
                                            "s" -> v.trim().toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                                            "inlineStr" -> isb.toString()
                                            "b" -> if (v.trim() == "1") "TRUE" else "FALSE"
                                            else -> v
                                        }
                                        out.append("<td>").append(esc(text)).append("</td>"); cur++; cells++
                                    }
                                }
                                "row" -> out.append("</tr>")
                            }
                        }
                        ev = p.next()
                    }
                    if (rows > 3000) out.append("<tr><td>… only the first 3000 rows are shown</td></tr>")
                }
                out.append("</table></div>")
            }
            return out.append("</body></html>").toString()
        }
    }

    override fun onDestroy() {
        pool.shutdownNow()
        try { renderer?.close(); pfd?.close(); database?.close() } catch (_: Exception) { }
        super.onDestroy()
    }
}
