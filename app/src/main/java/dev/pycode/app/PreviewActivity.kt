package dev.pycode.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.*
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream

/**
 * Live preview for HTML / CSS / JavaScript projects. The page is a real web page: buttons can be tapped, forms work,
 * scripts run. Project files are served from the project folder, so <link> and <script src> work with relative paths.
 */
class PreviewActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private lateinit var consoleBox: TextView
    private lateinit var consoleScroll: ScrollView
    private lateinit var root: File
    private lateinit var rel: String
    private val host = "https://codehub.local/"
    private var scriptMode = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        root = File(intent.getStringExtra("root") ?: ""); rel = intent.getStringExtra("file") ?: "index.html"
        scriptMode = rel.substringAfterLast('.', "").lowercase() in setOf("js", "mjs", "cjs")
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(color(R.color.bg_main)) }

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(color(R.color.bg_secondary)); setPadding(dp(4), 0, dp(8), 0) }
        fun btn(t: String, click: () -> Unit) = TextView(this).apply { text = t; textSize = 20f; gravity = Gravity.CENTER; setTextColor(color(R.color.text)); isClickable = true; setOnClickListener { click() } }
        bar.addView(backButton { finish() }, LinearLayout.LayoutParams(dp(48), dp(52)))
        bar.addView(TextView(this).apply { text = rel; textSize = 15f; setTypeface(typeface, Typeface.BOLD); setTextColor(color(R.color.text)); maxLines = 1 }, LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(btn("⟳") { consoleBox.text = ""; web.reload() }, LinearLayout.LayoutParams(dp(48), dp(52)))
        bar.addView(btn(">_") { consoleScroll.visibility = if (consoleScroll.visibility == View.VISIBLE) View.GONE else View.VISIBLE }, LinearLayout.LayoutParams(dp(48), dp(52)))
        col.addView(bar, LinearLayout.LayoutParams(MATCH, dp(52)))

        web = WebView(this)
        web.setBackgroundColor(Color.WHITE)
        with(web.settings) {
            javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false; allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE; mediaPlaybackRequiresUserGesture = false
            builtInZoomControls = true; displayZoomControls = false; useWideViewPort = true; loadWithOverviewMode = true
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? = serve(r.url)
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) { if (r.isForMainFrame) log("error", "Could not load ${r.url}: ${e.description}") }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                val lvl = when (m.messageLevel()) { ConsoleMessage.MessageLevel.ERROR -> "error"; ConsoleMessage.MessageLevel.WARNING -> "warn"; else -> "log" }
                log(lvl, m.message() + (if (lvl == "error" && m.lineNumber() > 0) "   (line ${m.lineNumber()})" else "")); return true
            }
            override fun onJsAlert(v: WebView, url: String?, msg: String?, r: JsResult): Boolean { AlertDialog.Builder(this@PreviewActivity).setMessage(msg).setPositiveButton("OK") { _, _ -> r.confirm() }.setOnCancelListener { r.cancel() }.show(); return true }
            override fun onJsConfirm(v: WebView, url: String?, msg: String?, r: JsResult): Boolean { AlertDialog.Builder(this@PreviewActivity).setMessage(msg).setPositiveButton("OK") { _, _ -> r.confirm() }.setNegativeButton("Cancel") { _, _ -> r.cancel() }.setOnCancelListener { r.cancel() }.show(); return true }
            override fun onJsPrompt(v: WebView, url: String?, msg: String?, def: String?, r: JsPromptResult): Boolean {
                val et = EditText(this@PreviewActivity).apply { setText(def ?: ""); setSingleLine() }
                AlertDialog.Builder(this@PreviewActivity).setMessage(msg).setView(et).setPositiveButton("OK") { _, _ -> r.confirm(et.text.toString()) }.setNegativeButton("Cancel") { _, _ -> r.cancel() }.setOnCancelListener { r.cancel() }.show(); return true
            }
        }
        col.addView(web, LinearLayout.LayoutParams(MATCH, 0, 1f))

        consoleBox = TextView(this).apply { typeface = Typeface.MONOSPACE; textSize = 12f; setTextColor(color(R.color.text)); setPadding(dp(12), dp(8), dp(12), dp(8)) }
        consoleScroll = ScrollView(this).apply { visibility = if (scriptMode) View.VISIBLE else View.GONE; setBackgroundColor(Color.parseColor("#0D1117")); addView(consoleBox) }
        col.addView(consoleScroll, LinearLayout.LayoutParams(MATCH, dp(170)))
        setContentView(col)
        fitSystemBars(col)

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (web.canGoBack()) web.goBack() else finish() }
        })
        web.loadUrl(host + (if (scriptMode) "__script__.html" else Uri.encode(rel, "/")))
    }

    override fun onDestroy() { web.destroy(); super.onDestroy() }

    private fun log(level: String, text: String) {
        runOnUiThread {
            val c = when (level) { "error" -> "#FF7B72"; "warn" -> "#FFD43B"; else -> "#E6EDF3" }
            val sp = android.text.SpannableString(text + "\n"); sp.setSpan(android.text.style.ForegroundColorSpan(Color.parseColor(c)), 0, sp.length, 0)
            consoleBox.append(sp)
            if (level == "error" && consoleScroll.visibility != View.VISIBLE) consoleScroll.visibility = View.VISIBLE   // show errors right away
            consoleScroll.post { consoleScroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    /** Maps https://codehub.local/<path> to files of the project; everything else loads from the internet as usual. */
    private fun serve(u: Uri): WebResourceResponse? {
        if (u.host != "codehub.local") return null
        val path = Uri.decode(u.path ?: "/").trimStart('/').ifEmpty { rel }
        if (scriptMode && path == "__script__.html") {
            val src = File(root, rel).let { try { it.readText() } catch (_: Exception) { "" } }
            val module = rel.endsWith(".mjs") || Regex("(?m)^\\s*(import|export)\\s").containsMatchIn(src)
            val sys = JsLibs.systemDir(this)
            val libs = JsLibs.systemFiles(sys).joinToString("") { if (it.endsWith(".css")) "<link rel=\"stylesheet\" href=\"/libs/$it\">" else "<script src=\"/libs/$it\"></script>" }
            val page = "<!DOCTYPE html><html><head>" + ConsoleShim.tag(this) + "<meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><title>$rel</title></head>" +
                "<body style=\"font-family:sans-serif;padding:16px;color:#555\"><p><b>$rel</b> is running.<br>Open the console (&gt;_) to see <code>console.log</code> output.</p>" +
                libs + "<script ${if (module) "type=\"module\" " else ""}src=\"/${Uri.encode(rel, "/")}\"></script></body></html>"
            return WebResourceResponse("text/html", "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(page.toByteArray()))
        }
        // a file in the project wins; otherwise libs/... comes from the app-wide installed libraries
        val base = if (path.startsWith("libs/") && !File(root, path).isFile) JsLibs.systemDir(this) else root
        val f = File(base, path).let { try { it.canonicalFile } catch (_: Exception) { it } }
        val headers = mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-store")
        if (path == "favicon.ico" && !File(root, path).isFile) return WebResourceResponse("image/x-icon", null, 204, "No Content", headers, ByteArrayInputStream(ByteArray(0)))   // browsers ask for it by themselves
        if (!f.path.startsWith(base.canonicalPath + File.separator) || !f.isFile) {
            val msg = "File not found: /$path"; log("error", msg)
            return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", headers, ByteArrayInputStream(msg.toByteArray()))
        }
        if (f.extension.lowercase() in setOf("html", "htm")) {   // HTML pages get the console formatter first, so console.log(object) is readable
            val html = try { ConsoleShim.inject(this, f.readText()) } catch (_: Exception) { null }
            if (html != null) return WebResourceResponse("text/html", "utf-8", 200, "OK", headers, ByteArrayInputStream(html.toByteArray()))
        }
        return WebResourceResponse(mime(f), if (mime(f).startsWith("text/") || mime(f).contains("javascript") || mime(f).contains("json")) "utf-8" else null, 200, "OK", headers, FileInputStream(f))
    }

    private fun mime(f: File): String = when (f.extension.lowercase()) {
        "html", "htm" -> "text/html"; "css" -> "text/css"; "js", "mjs", "cjs" -> "text/javascript"; "json" -> "application/json"; "svg" -> "image/svg+xml"
        "txt", "md", "csv" -> "text/plain"; "wasm" -> "application/wasm"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"
    }
}
