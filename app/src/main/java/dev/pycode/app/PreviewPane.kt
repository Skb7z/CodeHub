package dev.pycode.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.graphics.Color
import android.net.Uri
import android.view.Gravity
import android.webkit.*
import android.widget.EditText
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import dev.pycode.app.data.Prefs
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream

/**
 * A live web page (HTML / CSS / JavaScript) that can sit inside any screen. Project files are served from the project folder,
 * so <link> and <script src> work with relative paths.
 *
 * [miniature] = true (Script view): the page is drawn on a virtual full-size screen and shrunk to fit the panel, so the whole design
 * is visible without scrolling. There is no pinch zoom in that mode.
 * "Desktop Mode" does the same with a 1024 px wide screen, like a desktop browser.
 */
@SuppressLint("SetJavaScriptEnabled")
class PreviewPane(private val act: AppCompatActivity, private val miniature: Boolean, private val log: (String, String) -> Unit) : FrameLayout(act) {
    val web = WebView(act)
    private var root = File("")
    private var rel = "index.html"
    private var scriptMode = false
    private val host = "https://codehub.local/"
    private val mobileUa: String = web.settings.userAgentString
    var desktop: Boolean = Prefs.bool("previewDesktop", false); private set
    /** A .js file ran and drew something on its page (not only console output): called once per run, on the UI thread. */
    var onPage: (() -> Unit)? = null
    private var runId = 0
    private var urlMode = false        // the pane shows a web server of a running program (Flask, http.server ...)
    /** Save / Share was tapped under a picture: ("save" or "share", the PNG file). */
    var onImageAction: ((String, File) -> Unit)? = null
    /** True while the pane shows a file of the project (HTML, JS ...), as opposed to a server or pictures. */
    val showsFile: Boolean get() = !urlMode && imgDir == null && resDir == null
    val rootDir: File get() = root
    private val emptyJs = "(function(){var b=document.body,has=false;if(b){for(var n=b.firstChild;n;n=n.nextSibling){if(n.nodeType==1){var t=n.tagName;" +
        "if(t=='SCRIPT'||t=='STYLE'||t=='LINK'||t=='TEMPLATE'||t=='NOSCRIPT'||n.id=='__ch_empty')continue;has=true;break}if(n.nodeType==3&&n.nodeValue.trim()){has=true;break}}}" +
        "var e=document.getElementById('__ch_empty');if(!has&&!e){e=document.createElement('div');e.id='__ch_empty';e.textContent='This page is empty - nothing to show yet';" +
        "e.setAttribute('style','position:fixed;left:0;right:0;top:40%;text-align:center;color:#8b949e;font:15px sans-serif;pointer-events:none');document.documentElement.appendChild(e)}" +
        "if(has&&e)e.remove();return has})()"
    private var resDir: File? = null   // set while the pane shows the result tables of a SQL run (result.html, result.csv)
    private var jsx = false            // the pane runs a .jsx file (React + Babel)
    /** An error of the page's own script: (file inside the project, line). Used to mark the line in the editor. */
    var onJsError: ((File, Int) -> Unit)? = null
    /** What the pane shows: "file", "url" (web server), "images" or "result" (SQL tables). */
    val mode: String get() = when { resDir != null -> "result"; imgDir != null -> "images"; urlMode -> "url"; else -> "file" }
    fun imageFiles(): List<File> = imgDir?.listFiles { f -> f.extension == "png" }?.sortedBy { it.name } ?: emptyList()
    fun resultCsv(): File? = resDir?.let { File(it, "result.csv") }?.takeIf { it.isFile }
    private var imgDir: File? = null   // set while the pane shows pictures made by a Python program (plt.show(), Image.show())
    private val checkJs = "(function(){var b=document.body;if(!b)return false;if(b.getAttribute('style')||b.className)return true;" +
        "for(var n=b.firstChild;n;n=n.nextSibling){if(n.nodeType==1){var t=n.tagName;if(t=='SCRIPT'||t=='STYLE'||t=='LINK'||n.id=='__ch_note')continue;return true}" +
        "if(n.nodeType==3&&n.nodeValue.trim())return true}return false})()"

    init {
        setBackgroundColor(ContextCompat.getColor(act, R.color.bg_main))
        web.setBackgroundColor(Color.WHITE)
        with(web.settings) {
            javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false; allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE; mediaPlaybackRequiresUserGesture = false
            useWideViewPort = false; loadWithOverviewMode = false   // the page gets the real width of the view: Default (Device) = device width
            builtInZoomControls = !miniature; displayZoomControls = false; setSupportZoom(!miniature)
        }
        applyAgent()
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? = serve(r.url)
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                if (r.url.scheme == "codehub-action") {   // the Save / Share links under a picture
                    val dir = imgDir; val name = r.url.lastPathSegment
                    if (dir != null && name != null) onImageAction?.invoke(r.url.host ?: "", File(dir, name))
                    return true
                }
                return false
            }
            override fun onPageFinished(v: WebView, url: String?) {
                if (scriptMode && url?.endsWith("__script__.html") == true) watchForPage()
                else if (showsFile && !scriptMode && url?.startsWith(host) == true) watchEmpty()
            }
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) { if (r.isForMainFrame) log("error", "Could not load ${r.url}: ${e.description}") }
        }
        web.setOnLongClickListener {   // press and hold a picture: save or share just that one
            val h = web.hitTestResult; val dir = imgDir; val name = h.extra?.substringAfter("__img__/", "")?.substringBefore('?')
            if (dir != null && (h.type == WebView.HitTestResult.IMAGE_TYPE || h.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) && !name.isNullOrEmpty()) { onImageAction?.invoke("menu", File(dir, name)); true } else false
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                val lvl = when (m.messageLevel()) { ConsoleMessage.MessageLevel.ERROR -> "error"; ConsoleMessage.MessageLevel.WARNING -> "warn"; else -> "log" }
                log(lvl, m.message() + (if (lvl == "error" && m.lineNumber() > 0) "   (line ${m.lineNumber()})" else ""))
                if (lvl == "error" && m.lineNumber() > 0) {   // an error in one of the project's own files: tell where, so the editor can mark the line
                    val path = Uri.decode(Uri.parse(m.sourceId() ?: "").takeIf { it.host == "codehub.local" }?.path ?: "").trimStart('/')
                    val f = if (path.isEmpty() || path.startsWith("__")) null else File(root, path)
                    if (f != null && f.isFile) onJsError?.invoke(f, m.lineNumber())
                }
                return true
            }
            override fun onJsAlert(v: WebView, url: String?, msg: String?, r: JsResult): Boolean { AlertDialog.Builder(act).setMessage(msg).setPositiveButton("OK") { _, _ -> r.confirm() }.setOnCancelListener { r.cancel() }.show(); return true }
            override fun onJsConfirm(v: WebView, url: String?, msg: String?, r: JsResult): Boolean { AlertDialog.Builder(act).setMessage(msg).setPositiveButton("OK") { _, _ -> r.confirm() }.setNegativeButton("Cancel") { _, _ -> r.cancel() }.setOnCancelListener { r.cancel() }.show(); return true }
            override fun onJsPrompt(v: WebView, url: String?, msg: String?, def: String?, r: JsPromptResult): Boolean {
                val et = EditText(act).apply { setText(def ?: ""); setSingleLine() }
                AlertDialog.Builder(act).setMessage(msg).setView(et).setPositiveButton("OK") { _, _ -> r.confirm(et.text.toString()) }.setNegativeButton("Cancel") { _, _ -> r.cancel() }.setOnCancelListener { r.cancel() }.show(); return true
            }
        }
        addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    /** A web server the program started (Flask, http.server ...) on this phone. [label] is the title shown. */
    fun loadUrl(url: String, label: String) { runId++; scriptMode = false; imgDir = null; resDir = null; jsx = false; urlMode = true; rel = label; web.loadUrl(url) }
    /** The PNG pictures a Python program showed, in [dir], one under the other. Call again to show newer ones. */
    /** The result tables of a SQL run: [dir] holds result.html and result.csv. */
    fun loadResult(dir: File) { runId++; scriptMode = false; imgDir = null; resDir = dir; jsx = false; urlMode = false; rel = "Result"; web.loadUrl(host + "__result__.html?t=" + System.nanoTime()) }
    fun loadImages(dir: File) { runId++; scriptMode = false; imgDir = dir; resDir = null; jsx = false; urlMode = false; rel = "Image"; web.loadUrl(host + "__images__.html?t=" + System.nanoTime()) }

    fun load(projectRoot: File, file: String) {
        imgDir = null; resDir = null; urlMode = false; jsx = file.lowercase().endsWith(".jsx")
        root = projectRoot; rel = file
        scriptMode = rel.substringAfterLast('.', "").lowercase() in setOf("js", "mjs", "cjs")
        web.loadUrl(host + (if (scriptMode) "__script__.html" else if (jsx) "__jsx__.html" else Uri.encode(rel, "/")))
    }
    /** After a .js run: look a few times (the script may draw later, e.g. after a timer) whether it put anything on the page. */
    private fun watchForPage() {
        val id = ++runId
        for (delay in longArrayOf(150, 700, 2000, 5000)) web.postDelayed({
            if (id == runId && scriptMode) web.evaluateJavascript(checkJs) { r -> if (r == "true" && id == runId) { runId++; onPage?.invoke() } }
        }, delay)
    }
    /** An HTML page with nothing in <body>: say so, instead of leaving a blank white screen. The note goes away when the page fills up. */
    private fun watchEmpty() {
        val id = ++runId
        for (delay in longArrayOf(500, 2500, 6000)) web.postDelayed({ if (id == runId && showsFile) web.evaluateJavascript(emptyJs, null) }, delay)
    }
    fun reload() = web.reload()
    /** Stops whatever the page is doing and empties it. */
    fun stop() { runId++; web.stopLoading(); web.loadUrl("about:blank"); scriptMode = false; imgDir = null; resDir = null; jsx = false; urlMode = false }
    fun destroy() = web.destroy()
    val isScript: Boolean get() = scriptMode
    val fileName: String get() = rel

    fun setDesktop(on: Boolean) {
        if (on == desktop) return
        desktop = on; Prefs.set("previewDesktop", on)
        applyAgent(); applyScale(width, height); web.reload()
    }

    private fun applyAgent() {
        web.settings.userAgentString = if (desktop) mobileUa.replace(Regex("\\(Linux; Android[^)]*\\)"), "(X11; Linux x86_64)").replace(" Mobile", "") else mobileUa
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); applyScale(w, h) }

    /** Shows the page on a virtual screen (device-sized or 1024 px wide) and shrinks it to fit this panel. */
    private fun applyScale(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val d = resources.displayMetrics
        val vw: Int; val vh: Int; val s: Float
        when {
            desktop -> { vw = (1024 * d.density).toInt(); vh = (vw.toLong() * h / w).toInt(); s = w.toFloat() / vw }
            miniature -> { vw = d.widthPixels; vh = d.heightPixels; s = minOf(w.toFloat() / vw, h.toFloat() / vh) }
            else -> { vw = w; vh = h; s = 1f }
        }
        val lp = FrameLayout.LayoutParams(vw, vh, Gravity.TOP or Gravity.START)
        post {
            web.layoutParams = lp
            web.pivotX = 0f; web.pivotY = 0f; web.scaleX = s; web.scaleY = s
            web.translationX = (w - vw * s) / 2f; web.translationY = (h - vh * s) / 2f
        }
    }

    /** "Screen Resolution": Default (Device) or Desktop Mode. */
    fun resolutionDialog(onDone: () -> Unit = {}) {
        val items = arrayOf("Default (Device)", "Desktop Mode")
        AlertDialog.Builder(act).setTitle("Screen Resolution")
            .setSingleChoiceItems(items, if (desktop) 1 else 0) { d, which -> setDesktop(which == 1); d.dismiss(); onDone() }
            .setNegativeButton("Cancel", null).show()
    }

    /** Maps https://codehub.local/<path> to files of the project; everything else loads from the internet as usual. */
    private fun serve(u: Uri): WebResourceResponse? {
        if (u.host != "codehub.local") return null
        val path = Uri.decode(u.path ?: "/").trimStart('/').ifEmpty { rel }
        imgDir?.let { dir ->
            val h = mapOf("Cache-Control" to "no-store")
            if (path == "__images__.html") {
                val imgs = (dir.listFiles { f -> f.extension == "png" }?.sortedBy { it.name } ?: emptyList()).joinToString("") { "<img src=\"/__img__/${it.name}\">" }
                val page = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><title>Image</title>" +
                    "<style>body{margin:0;background:#fff}img{display:block;max-width:100%;height:auto;margin:8px auto 14px}</style></head><body>$imgs</body></html>"
                return WebResourceResponse("text/html", "utf-8", 200, "OK", h, ByteArrayInputStream(page.toByteArray()))
            }
            if (path.startsWith("__img__/")) {
                val f = File(dir, path.removePrefix("__img__/").substringAfterLast('/'))
                if (f.isFile) return WebResourceResponse("image/png", null, 200, "OK", h, FileInputStream(f))
            }
        }
        resDir?.let { dir ->
            if (path == "__result__.html") {
                val f = File(dir, "result.html")
                if (f.isFile) return WebResourceResponse("text/html", "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), FileInputStream(f))
            }
        }
        if (jsx && path == "__jsx__.html") {
            val sys = JsLibs.systemDir(act)
            val haveBabel = File(sys, "libs/babel.min.js").isFile && File(sys, "libs/react.production.min.js").isFile && File(sys, "libs/react-dom.production.min.js").isFile
            val libs = JsLibs.systemFiles(sys).joinToString("") { if (it.endsWith(".css")) "<link rel=\"stylesheet\" href=\"/libs/$it\">" else "<script src=\"/libs/$it\"></script>" }
            val body = if (haveBabel) "<div id=\"root\"></div>" + libs + "<script type=\"text/babel\" data-presets=\"react\" src=\"/${Uri.encode(rel, "/")}\"></script>"
                else "<div style=\"font:16px sans-serif;padding:24px;color:#444\"><b>.jsx needs React and Babel.</b><br><br>Open Packages, then JavaScript, and install <b>React</b> and <b>Babel</b> (once, with internet). After that .jsx files run without internet.</div>"
            if (!haveBabel) log("error", "Install React and Babel from Packages > JavaScript to run .jsx files")
            val page = "<!DOCTYPE html><html><head>" + ConsoleShim.tag(act) + "<meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><title>$rel</title></head><body>$body</body></html>"
            return WebResourceResponse("text/html", "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(page.toByteArray()))
        }
        if (scriptMode && path == "__script__.html") {
            val src = File(root, rel).let { try { it.readText() } catch (_: Exception) { "" } }
            val module = rel.endsWith(".mjs") || Regex("(?m)^\\s*(import|export)\\s").containsMatchIn(src)
            val sys = JsLibs.systemDir(act)
            val libs = JsLibs.systemFiles(sys).joinToString("") { if (it.endsWith(".css")) "<link rel=\"stylesheet\" href=\"/libs/$it\">" else "<script src=\"/libs/$it\"></script>" }
            val page = "<!DOCTYPE html><html><head>" + ConsoleShim.tag(act) + "<meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><title>$rel</title></head>" +
                "<body><div id=\"__ch_note\" style=\"display:none\"><p><b>$rel</b> is running.</p></div>" +
                libs + "<script ${if (module) "type=\"module\" " else ""}src=\"/${Uri.encode(rel, "/")}\"></script></body></html>"
            return WebResourceResponse("text/html", "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(page.toByteArray()))
        }
        // a file in the project wins; otherwise libs/... comes from the app-wide installed libraries
        val base = if (path.startsWith("libs/") && !File(root, path).isFile) JsLibs.systemDir(act) else root
        val f = File(base, path).let { try { it.canonicalFile } catch (_: Exception) { it } }
        val headers = mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-store")
        if (path == "favicon.ico" && !File(root, path).isFile) return WebResourceResponse("image/x-icon", null, 204, "No Content", headers, ByteArrayInputStream(ByteArray(0)))
        if (!f.path.startsWith(base.canonicalPath + File.separator) || !f.isFile) {
            val msg = "File not found: /$path"; log("error", msg)
            return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", headers, ByteArrayInputStream(msg.toByteArray()))
        }
        if (f.extension.lowercase() in setOf("html", "htm")) {   // HTML pages get the console formatter first, so console.log(object) is readable
            val html = try { ConsoleShim.inject(act, f.readText()) } catch (_: Exception) { null }
            if (html != null) return WebResourceResponse("text/html", "utf-8", 200, "OK", headers, ByteArrayInputStream(html.toByteArray()))
        }
        val mt = mime(f)
        return WebResourceResponse(mt, if (mt.startsWith("text/") || mt.contains("javascript") || mt.contains("json")) "utf-8" else null, 200, "OK", headers, FileInputStream(f))
    }

    private fun mime(f: File): String = when (f.extension.lowercase()) {
        "html", "htm" -> "text/html"; "css" -> "text/css"; "js", "mjs", "cjs" -> "text/javascript"; "json" -> "application/json"; "svg" -> "image/svg+xml"
        "txt", "md", "csv" -> "text/plain"; "wasm" -> "application/wasm"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"
    }
}
