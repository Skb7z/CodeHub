package dev.pycode.app

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.io.File

/** Full-screen live preview for HTML / CSS / JavaScript. The page itself lives in [PreviewPane] (shared with Script view). */
class PreviewActivity : AppCompatActivity() {
    private lateinit var pane: PreviewPane
    private lateinit var consoleBox: TextView
    private lateinit var consoleScroll: ScrollView
    private lateinit var modeText: TextView
    private lateinit var consoleBtn: TextView
    private lateinit var moreBtn: TextView
    private var pageFound = false
    /** True when this screen shows pictures of a Python program (plt.show(), Image.show()). */
    var isImages = false; private set
    /** True when this screen shows the web page of a program that is running (Flask, http.server ...). */
    var isServer = false; private set

    companion object { var current: java.lang.ref.WeakReference<PreviewActivity>? = null }

    /** Output of the running Python program (the server log): shown in this screen's console, next to the page's own console messages. */
    fun appendServerLog(kind: String, text: String) {
        if (!isServer) return
        runOnUiThread {
            val c = when (kind) { "stderr" -> "#FF7B72"; "warn" -> "#FFD43B"; "info" -> "#8B949E"; else -> "#E6EDF3" }
            val sp = android.text.SpannableString(text); sp.setSpan(android.text.style.ForegroundColorSpan(Color.parseColor(c)), 0, sp.length, 0)
            consoleBox.append(sp)
            consoleScroll.post { consoleScroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    /** Python made more pictures while this screen is open: show them all. */
    fun showImages(dir: File) = pane.loadImages(dir)

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        current = java.lang.ref.WeakReference(this)
        val url = intent.getStringExtra("url"); val imgDir = intent.getStringExtra("images"); val resDir = intent.getStringExtra("result")
        isImages = imgDir != null; isServer = url != null
        val root = File(intent.getStringExtra("root") ?: ""); val rel = intent.getStringExtra("file") ?: "index.html"
        val title = when { url != null -> url.removePrefix("http://").trimEnd('/'); isImages -> "Image"; resDir != null -> "SQL result"; else -> rel }
        val scriptMode = url == null && imgDir == null && resDir == null && rel.substringAfterLast('.', "").lowercase() in setOf("js", "mjs", "cjs")
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(color(R.color.bg_main)) }

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(color(R.color.bg_secondary)); setPadding(dp(4), 0, dp(8), 0) }
        fun btn(t: String, click: () -> Unit) = TextView(this).apply { text = t; textSize = 20f; gravity = Gravity.CENTER; setTextColor(color(R.color.text)); isClickable = true; setOnClickListener { click() } }
        bar.addView(backButton { finish() }, LinearLayout.LayoutParams(dp(48), dp(52)))
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(this).apply { text = title; textSize = 15f; setTypeface(typeface, Typeface.BOLD); setTextColor(color(R.color.text)); maxLines = 1 })
        modeText = TextView(this).apply { textSize = 11.5f; setTextColor(color(R.color.text_secondary)); maxLines = 1 }
        titles.addView(modeText)
        bar.addView(titles, LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(btn("⟳") { consoleBox.text = ""; pane.reload() }, LinearLayout.LayoutParams(dp(48), dp(52)))
        consoleBtn = btn(">_") { consoleScroll.visibility = if (consoleScroll.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        moreBtn = btn("⋮") { }
        moreBtn.setOnClickListener { moreMenu(moreBtn) }
        bar.addView(consoleBtn, LinearLayout.LayoutParams(dp(48), dp(52)))
        bar.addView(moreBtn, LinearLayout.LayoutParams(dp(40), dp(52)))
        if (scriptMode) { consoleBtn.visibility = View.GONE; moreBtn.visibility = View.GONE }   // a plain .js file is only a console until it draws something
        col.addView(bar, LinearLayout.LayoutParams(MATCH, dp(52)))

        pane = PreviewPane(this, false) { level, text -> log(level, text) }
        if (scriptMode) col.addView(pane, LinearLayout.LayoutParams(MATCH, dp(1)))   // the page runs the script, but only its console is shown
        else col.addView(pane, LinearLayout.LayoutParams(MATCH, 0, 1f))

        consoleBox = TextView(this).apply { typeface = Typeface.MONOSPACE; textSize = 12f; setTextColor(color(R.color.text)); setPadding(dp(12), dp(8), dp(12), dp(8)) }
        consoleScroll = ScrollView(this).apply { visibility = if (scriptMode || url != null) View.VISIBLE else View.GONE; setBackgroundColor(Color.parseColor("#0D1117")); addView(consoleBox) }
        if (scriptMode) col.addView(consoleScroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        else col.addView(consoleScroll, LinearLayout.LayoutParams(MATCH, dp(170)))
        setContentView(col)
        fitSystemBars(col)
        showMode()

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (pane.web.canGoBack()) pane.web.goBack() else finish() }
        })
        if (scriptMode) pane.onPage = { showPage(col) }
        pane.onImageAction = { action, f -> if (action == "menu") ImageActions.chooseOne(this, f) }
        pane.onJsError = { f, line -> JsErrors.report(f, line) }
        when {
            resDir != null -> pane.loadResult(File(resDir))
            url != null -> pane.loadUrl(url, title)
            imgDir != null -> pane.loadImages(File(imgDir))
            else -> pane.load(root, rel)
        }
    }

    /** The .js file drew something: show its page above the console, like an HTML file. */
    private fun showPage(col: LinearLayout) {
        if (pageFound) return
        pageFound = true
        pane.layoutParams = LinearLayout.LayoutParams(MATCH, 0, 1f)
        consoleScroll.layoutParams = LinearLayout.LayoutParams(MATCH, dp(170))
        consoleBtn.visibility = View.VISIBLE; moreBtn.visibility = View.VISIBLE
        col.requestLayout(); showMode()
    }

    private fun showMode() { modeText.text = if (!pageFound && (intent.getStringExtra("file") ?: "").substringAfterLast('.', "").lowercase() in setOf("js", "mjs", "cjs")) "Console" else "Preview · " + if (pane.desktop) "Desktop Mode" else "Default (Device)" }

    private fun moreMenu(anchor: View) {
        val m = androidx.appcompat.widget.PopupMenu(this, anchor)
        PreviewMenu.fill(m.menu, pane)
        m.setOnMenuItemClickListener { PreviewMenu.run(this, it.title.toString(), pane) { showMode() }; true }
        m.show()
    }

    override fun onDestroy() { if (current?.get() === this) current = null; pane.destroy(); super.onDestroy() }

    private fun log(level: String, text: String) {
        runOnUiThread {
            val c = when (level) { "error" -> "#FF7B72"; "warn" -> "#FFD43B"; else -> "#E6EDF3" }
            val sp = android.text.SpannableString(text + "\n"); sp.setSpan(android.text.style.ForegroundColorSpan(Color.parseColor(c)), 0, sp.length, 0)
            consoleBox.append(sp)
            if (level == "error" && consoleScroll.visibility != View.VISIBLE) consoleScroll.visibility = View.VISIBLE   // show errors right away
            consoleScroll.post { consoleScroll.fullScroll(View.FOCUS_DOWN) }
        }
    }
}
