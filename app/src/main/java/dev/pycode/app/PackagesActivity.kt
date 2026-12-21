package dev.pycode.app

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Packages: Python packages (installed on the phone) and JavaScript libraries (installed once for the whole app). */
class PackagesActivity : AppCompatActivity() {
    private class RowViews(val sub: TextView, val btn: TextView) { var binder: () -> Unit = {}; var icon: View? = null }

    companion object {
        // Install state lives here (not in the activity) so installs keep running while you leave / rotate the screen.
        private val main = Handler(Looper.getMainLooper())
        val progress = HashMap<String, Int>()      // key -> percent; present = currently installing
        val status = HashMap<String, String>()     // key -> latest log line
        val failure = HashMap<String, String>()    // key -> error message of the last failed install
        var current: PackagesActivity? = null

        /** Python package. */
        fun startInstall(name: String) {
            if (name in progress) return
            failure.remove(name); progress[name] = 0; status[name] = "Starting…"
            current?.refreshRow(name)
            Thread {
                val cb = PkgCallback(
                    { s -> main.post { status[name] = s.trim().lineSequence().firstOrNull().orEmpty(); current?.refreshRow(name) } },
                    { p -> main.post { progress[name] = p.coerceIn(0, 100); current?.refreshRow(name) } })
                val res = try { Pkg.install(name, cb) } catch (t: Throwable) { JSONObject().put("ok", false).put("message", t.message ?: t.toString()) }
                main.post {
                    progress.remove(name); status.remove(name)
                    val ok = res.optBoolean("ok")
                    if (!ok) failure[name] = res.optString("message", "Failed")
                    current?.onInstallDone(name, ok)
                }
            }.start()
        }

        /** JavaScript library: downloaded into <project>/libs. */
        fun startJsInstall(project: File, lib: JsLib) {
            val key = "js:" + lib.id
            if (key in progress) return
            failure.remove(key); progress[key] = 0; status[key] = "Starting…"
            current?.refreshRow(key)
            Thread {
                var err: String? = null
                try {
                    JsLibs.install(project, lib,
                        { p -> main.post { progress[key] = p.coerceIn(0, 100); current?.refreshRow(key) } },
                        { s -> main.post { status[key] = s; current?.refreshRow(key) } })
                } catch (t: Throwable) {
                    err = (t.message ?: t.toString()) + (if (t is java.net.UnknownHostException || t is java.net.SocketTimeoutException) "\n\nCheck your internet connection and try again." else "")
                }
                main.post {
                    progress.remove(key); status.remove(key)
                    if (err != null) failure[key] = err
                    current?.onJsDone(lib, err == null)
                }
            }.start()
        }

        /** C / C++ pack: downloaded once into the app's cpacks folder. */
        fun startNativeInstall(ctx: Context, pack: NativePack) {
            val key = "c:" + pack.id
            if (key in progress) return
            failure.remove(key); progress[key] = 0; status[key] = "Starting…"
            current?.refreshRow(key)
            val app = ctx.applicationContext
            Thread {
                var err: String? = null
                try {
                    NativePacks.install(app, pack,
                        { p -> main.post { progress[key] = p.coerceIn(0, 100); current?.refreshRow(key) } },
                        { s -> main.post { status[key] = s; current?.refreshRow(key) } })
                } catch (t: Throwable) {
                    err = (t.message ?: t.toString()) + (if (t is java.net.UnknownHostException || t is java.net.SocketTimeoutException) "\n\nCheck your internet connection and try again." else "")
                }
                main.post {
                    progress.remove(key); status.remove(key)
                    if (err != null) failure[key] = err
                    current?.onNativeDone(pack, err == null)
                }
            }.start()
        }
    }

    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private val tabViews = HashMap<String, Pair<TextView, View>>()
    private var tab = "all"
    private var project: File? = null
    private val updates = ArrayList<JSONObject>()
    private val infoCache = HashMap<String, JSONObject>()
    private val failed = HashSet<String>()
    private val pending = HashSet<String>()
    private val installed = HashMap<String, String>()      // normalized name -> installed version
    private val rows = HashMap<String, RowViews>()
    private val extra = ArrayList<String>()                // typed in the search box, not in the Python catalog
    private val extraJs = ArrayList<JsLib>()               // typed in the search box, not in the JavaScript catalog
    private val pool = Executors.newFixedThreadPool(3)

    private fun norm(n: String) = n.lowercase().replace('_', '-').replace('.', '-')

    override fun onCreate(s: Bundle?) {
        super.onCreate(s); title = "Packages"; current = this
        project = JsLibs.systemDir(this)   // libraries are installed once for the whole app
        val root = linear(this).apply { setBackgroundColor(color(R.color.bg_main)) }

        val bar = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; pad(4, 0, 16, 0) }
        bar.addView(backButton { finish() }, lp(dp(52), dp(52)))
        bar.addView(label(this, "Packages", 19f).apply { setTypeface(typeface, Typeface.BOLD) }, lp(0, WRAP, 1f))
        root.addView(bar, lp(MATCH, dp(52)))

        search = EditText(this).apply {
            hint = "Search packages…"; setHintTextColor(color(R.color.text_secondary)); setTextColor(color(R.color.text)); textSize = 15f
            setSingleLine(); imeOptions = EditorInfo.IME_ACTION_SEARCH; pad(16, 12, 16, 12)
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0); compoundDrawablePadding = dp(10)
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(color(R.color.bg_secondary)); setStroke(dp(1), color(R.color.border)) }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun afterTextChanged(e: Editable?) { if (tab != "updates") render() }
            })
            setOnEditorActionListener { _, _, _ -> addFromSearch(); true }
        }
        root.addView(search, lp(MATCH, WRAP).apply { setMargins(dp(16), dp(6), dp(16), dp(8)) })

        val tabRow = linear(this, false)
        for ((k, t) in listOf("all" to "All", "installed" to "Installed", "updates" to "Updates")) {
            val tv = label(this, t, 15f).apply { gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD); pad(0, 12, 0, 12) }
            val ind = View(this)
            tabViews[k] = tv to ind
            tabRow.addView(linear(this).apply { addView(tv, lp(MATCH, WRAP)); addView(ind, lp(MATCH, dp(2))); setOnClickListener { setTab(k) } }, lp(0, WRAP, 1f))
        }
        root.addView(tabRow, lp(MATCH, WRAP))
        root.addView(View(this).apply { setBackgroundColor(color(R.color.border)) }, lp(MATCH, 1))

        list = linear(this).apply { pad(0, 4, 0, 12) }
        root.addView(ScrollView(this).apply { addView(list) }, lp(MATCH, 0, 1f))

        root.addView(label(this, "ⓘ   Install once. Then it works offline.", 12f, R.color.text_secondary).apply {
            pad(16, 12, 16, 12)
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(color(R.color.bg_secondary)) }
        }, lp(MATCH, WRAP).apply { setMargins(dp(16), dp(6), dp(16), dp(12)) })

        setContentView(root); fitSystemBars(root)
        styleTabs(); refreshInstalled(); render()
    }

    override fun onDestroy() { if (current === this) current = null; pool.shutdownNow(); super.onDestroy() }

    // ----------------------------------------------------------------------------------------- helpers
    private fun styleTabs() = tabViews.forEach { (k, v) ->
        v.first.setTextColor(color(if (k == tab) R.color.accent else R.color.text_secondary))
        v.second.setBackgroundColor(if (k == tab) color(R.color.accent) else Color.TRANSPARENT)
    }

    private fun setTab(k: String) { tab = k; styleTabs(); if (k == "updates") checkUpdates() else render() }

    private fun refreshInstalled() = Thread {
        val m = HashMap<String, String>()
        try { val a = Pkg.installed(); for (i in 0 until a.length()) { val o = a.getJSONObject(i); m[norm(o.getString("name"))] = o.getString("version") } } catch (_: Throwable) {}
        runOnUiThread { installed.clear(); installed.putAll(m); if (tab == "installed") render() else rows.keys.toList().forEach { refreshRow(it) } }
    }.start()

    fun refreshRow(key: String) { rows[key]?.binder?.invoke() }

    fun onInstallDone(name: String, ok: Boolean) {
        if (isFinishing) return
        toast(if (ok) "✓ $name installed" else "✗ $name failed - tap the red text for the reason")
        if (ok) updates.removeAll { it.getString("name") == name }
        refreshInstalled()
        if (tab == "updates") render() else refreshRow(name)
    }

    fun onJsDone(lib: JsLib, ok: Boolean) {
        if (isFinishing) return
        toast(if (ok) "✓ ${lib.title} installed" else "✗ ${lib.title} failed - tap the red text for the reason")
        if (tab == "installed") render() else refreshRow("js:" + lib.id)
    }

    fun onNativeDone(pack: NativePack, ok: Boolean) {
        if (isFinishing) return
        toast(if (ok) "✓ ${pack.title} installed" else "✗ ${pack.title} failed - tap the red text for the reason")
        if (tab == "installed") render() else refreshRow("c:" + pack.id)
    }

    /** The package's own logo when it can be had (downloaded once), otherwise the app's drawing. */
    private fun pkgIcon(resName: String, logoKey: String? = null): View {
        val id = resources.getIdentifier(resName, "drawable", packageName).let { if (it == 0) R.drawable.ic_pkg_default else it }
        return ImageView(this).apply {
            setImageResource(id); scaleType = ImageView.ScaleType.FIT_CENTER; pad(11, 11, 11, 11)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#161B22")); setStroke(dp(1), color(R.color.border)) }
            if (logoKey != null) PkgLogos.load(this@PackagesActivity, logoKey) { bmp ->
                if (isFinishing) return@load
                setImageBitmap(bmp); pad(9, 9, 9, 9)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE); setStroke(dp(1), color(R.color.border)) }   // logos are drawn for a light page
            }
        }
    }
    private fun pyIcon(name: String) = pkgIcon("ic_pkg_" + norm(name).replace('-', '_'), "py:" + norm(name).replace('-', '_'))

    private fun pill(tv: TextView, text: String, fg: Int, filled: Boolean, onClick: (() -> Unit)?) {
        tv.text = text; tv.setTextColor(fg)
        tv.background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(if (filled) (fg and 0x00FFFFFF) or 0x26000000 else Color.TRANSPARENT); setStroke(dp(1), fg) }
        tv.alpha = if (onClick != null) 1f else 0.6f
        tv.isClickable = onClick != null
        tv.setOnClickListener(if (onClick != null) View.OnClickListener { onClick() } else null)
    }

    /** Pill that fills from the left as the install progresses ("42%"). */
    private fun progressPill(tv: TextView, percent: Int) {
        val fg = color(R.color.accent); val r = dp(22).toFloat()
        val outline = GradientDrawable().apply { cornerRadius = r; setColor(Color.TRANSPARENT); setStroke(dp(1), fg) }
        val fill = ClipDrawable(GradientDrawable().apply { cornerRadius = r; setColor((fg and 0x00FFFFFF) or 0x55000000) }, Gravity.START, ClipDrawable.HORIZONTAL)
        fill.level = percent * 100
        tv.background = LayerDrawable(arrayOf(outline, fill))
        tv.text = "$percent%"; tv.setTextColor(fg); tv.alpha = 1f; tv.isClickable = false; tv.setOnClickListener(null)
    }

    /** Full error text with the choice to send it to support. */
    private fun showError(title: String, msg: String) {
        AlertDialog.Builder(this).setTitle("$title: it did not work").setMessage(msg)
            .setPositiveButton("Close", null)
            .setNeutralButton("Copy") { _, _ ->
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("error", msg)); toast("Copied")
            }
            .setNegativeButton("Report") { _, _ -> Report.send(this, "Package: $title\n$msg") }.show()
    }

    /** Shows installing progress / failure for [key] if there is any. Returns true when it handled the row. */
    private fun busy(key: String, title: String, rv: RowViews, retry: () -> Unit): Boolean {
        val p = progress[key]
        if (p != null) { progressPill(rv.btn, p); rv.sub.text = status[key] ?: "Installing…"; rv.sub.setTextColor(color(R.color.accent)); rv.sub.setOnClickListener(null); return true }
        val err = failure[key]
        if (err != null) {
            pill(rv.btn, "Retry", color(R.color.error), false) { failure.remove(key); retry() }
            rv.sub.text = "Failed: " + err.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().take(90) + "  (tap for details)"
            rv.sub.setTextColor(color(R.color.error)); rv.sub.maxLines = 2
            rv.sub.setOnClickListener { showError(title, err) }
            return true
        }
        rv.sub.setTextColor(color(R.color.text_secondary)); rv.sub.setOnClickListener(null); rv.sub.maxLines = 1
        return false
    }

    private fun card(icon: View, name: String, summary: String, sub: String, onTap: () -> Unit): Pair<View, RowViews> {
        val wrap = linear(this).apply { pad(12, 5, 12, 5) }
        val row = linear(this, false).apply { pad(14, 14, 14, 14); background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(color(R.color.bg_secondary)); setStroke(dp(1), color(R.color.border)) }; gravity = Gravity.CENTER_VERTICAL; setOnClickListener { onTap() } }
        row.addView(icon, lp(dp(50), dp(50)))
        val col = linear(this).apply { pad(14, 0, 10, 0) }
        col.addView(label(this, name, 16f).apply { setTypeface(typeface, Typeface.BOLD) })
        if (summary.isNotEmpty()) col.addView(label(this, summary, 13f, R.color.text_secondary).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        val subTv = label(this, sub, 12f, R.color.text_secondary).apply { pad(0, 2, 0, 0); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        col.addView(subTv)
        row.addView(col, lp(0, WRAP, 1f))
        val btn = TextView(this).apply { textSize = 13f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER; pad(14, 8, 14, 8); minWidth = dp(92) }
        row.addView(btn, lp(WRAP, WRAP))
        wrap.addView(row, lp(MATCH, WRAP))
        return wrap to RowViews(subTv, btn).also { it.icon = icon }
    }

    private fun header(text: String) {
        list.addView(label(this, text, 15f, R.color.accent).apply { setTypeface(typeface, Typeface.BOLD); pad(18, 18, 18, 6) })
    }

    private fun note(text: String) = list.addView(label(this, text, 13f, R.color.text_secondary).apply { pad(20, 12, 20, 12) })

    // ----------------------------------------------------------------------------------------- rendering
    private fun render() {
        list.removeAllViews(); rows.clear()
        val q = search.text.toString().trim().lowercase()
        when (tab) {
            "installed" -> renderInstalled(q)
            "updates" -> renderUpdates()
            else -> {
                header("Python")
                val py = Pkg.catalog + extra.filter { e -> Pkg.catalog.none { it.first == e } }.map { it to "Package from PyPI" }
                val shownPy = py.filter { q.isEmpty() || it.first.lowercase().contains(q) || it.second.lowercase().contains(q) }
                if (shownPy.isEmpty()) note("No Python package matches “$q”. Press search on the keyboard to look it up on PyPI.")
                shownPy.forEach { (n, d) ->
                    val (v, rv) = card(pyIcon(n), n, d, "") { details(n) }
                    // installed packages live in the Installed tab; a search still shows them
                    rv.binder = { bind(n); v.visibility = if (q.isEmpty() && norm(n) in installed) View.GONE else View.VISIBLE }
                    rows[n] = rv; list.addView(v); rv.binder(); load(n)
                }
                header("JavaScript")
                val js = JsLibs.catalog + extraJs.filter { e -> JsLibs.catalog.none { it.id == e.id } }
                val shownJs = js.filter { q.isEmpty() || it.title.lowercase().contains(q) || it.id.contains(q) || it.desc.lowercase().contains(q) }
                if (shownJs.isEmpty()) note("No JavaScript library matches “$q”. Press search on the keyboard to look it up on npm.")
                shownJs.forEach { addJsRow(it) }
                header("Languages")
                val shownC = NativePacks.catalog.filter { q.isEmpty() || it.title.lowercase().contains(q) || it.id.contains(q) || it.desc.lowercase().contains(q) || it.langText.lowercase().contains(q) }
                if (shownC.isEmpty()) note("No language package matches “$q”.")
                shownC.forEach { addNativeRow(it) }
            }
        }
    }

    // ----------------------------------------------------------------------------------------- C / C++ compiler packs
    private fun addNativeRow(pack: NativePack) {
        val key = "c:" + pack.id
        val (v, rv) = card(pkgIcon(pack.icon, "c:" + pack.id), pack.title, pack.desc, "") { nativeDetails(pack) }
        rv.binder = {
            bindNative(pack)
            val hide = tab != "installed" && search.text.isNullOrBlank() && NativePacks.installed(this, pack)
            v.visibility = if (hide) View.GONE else View.VISIBLE
        }
        rows[key] = rv; list.addView(v); rv.binder()
    }

    private fun bindNative(pack: NativePack) {
        val key = "c:" + pack.id
        val rv = rows[key] ?: return
        if (busy(key, pack.title, rv) { PackagesActivity.startNativeInstall(this, pack) }) return
        val accent = color(R.color.accent)
        if (NativePacks.installed(this, pack)) {
            val ver = NativePacks.versionOf(this, pack); val size = NativePacks.sizeOf(this, pack)
            rv.sub.text = listOfNotNull(if (ver.isNotEmpty()) "v$ver" else null, if (size > 0) fmtBytes(size) else null, pack.langText).joinToString(" • ")
            if (tab == "installed") pill(rv.btn, "Uninstall", color(R.color.error), false) { confirmRemoveNative(pack) }
            else pill(rv.btn, "✓ Installed", accent, true) { nativeDetails(pack) }
        } else {
            rv.sub.text = listOf(pack.download, pack.langText).filter { it.isNotEmpty() }.joinToString(" • ")
            pill(rv.btn, "Install", accent, false) { PackagesActivity.startNativeInstall(this, pack) }
        }
    }

    private fun confirmRemoveNative(pack: NativePack) {
        Dialogs.confirm(this, "Uninstall ${pack.title}?", "${pack.langText} files will not run until you install it again.", "Uninstall") {
            NativePacks.remove(this, pack); toast("${pack.title} removed"); render()
        }
    }

    private fun nativeDetails(pack: NativePack) {
        val here = NativePacks.installed(this, pack)
        val msg = StringBuilder(pack.desc).append("\n\nRuns: ${pack.langText} files\n")
        if (here) {
            val ver = NativePacks.versionOf(this, pack); val size = NativePacks.sizeOf(this, pack)
            if (ver.isNotEmpty()) msg.append("Version $ver\n")
            if (size > 0) msg.append("Uses ${fmtBytes(size)} on this phone\n")
            msg.append("\nCreate a file of this language and press Run.")
        } else msg.append("Download size: ${pack.download}\n").append("\nNot part of the app, to keep it small. Tap Install once (needs internet); after that it works offline.")
        val b = AlertDialog.Builder(this).setTitle(pack.title).setMessage(msg.toString()).setPositiveButton("Close", null)
        if (here) b.setNegativeButton("Uninstall") { _, _ -> confirmRemoveNative(pack) }
        else b.setNegativeButton("Install") { _, _ -> PackagesActivity.startNativeInstall(this, pack) }
        b.show()
    }

    private fun addJsRow(lib: JsLib) {
        val key = "js:" + lib.id
        val (v, rv) = card(pkgIcon(lib.icon, "js:" + lib.id), lib.title, lib.desc, "") { jsDetails(lib) }
        rv.binder = {
            bindJs(lib)
            val hide = tab != "installed" && search.text.isNullOrBlank() && project?.let { lib.installed(it) } == true
            v.visibility = if (hide) View.GONE else View.VISIBLE
        }
        rows[key] = rv; list.addView(v); rv.binder()
    }

    private fun bindJs(lib: JsLib) {
        val key = "js:" + lib.id
        val rv = rows[key] ?: return
        if (busy(key, lib.title, rv) { startJsLib(lib) }) return
        val p = project; val grey = color(R.color.text_secondary)
        if (p == null) { rv.sub.text = "Open Packages from the editor menu to add it to a project"; pill(rv.btn, "Install", grey, false, null); return }
        rv.sub.text = "v${lib.version} • works in every project"
        if (lib.installed(p)) {
            // Installed tab: a direct Uninstall button (like Python). Elsewhere (a search in All) it stays "✓ Installed".
            if (tab == "installed") pill(rv.btn, "Uninstall", color(R.color.error), false) { confirmRemoveJs(p, lib) }
            else pill(rv.btn, "✓ Installed", color(R.color.accent), true) { jsDetails(lib) }
        } else pill(rv.btn, "Install", color(R.color.accent), false) { startJsLib(lib) }
    }

    private fun confirmRemoveJs(p: File, lib: JsLib) {
        Dialogs.confirm(this, "Uninstall ${lib.title}?", "", "Uninstall") { JsLibs.remove(p, lib); toast("${lib.title} removed"); render() }
    }

    private fun startJsLib(lib: JsLib) {
        val p = project ?: run { toast("Open Packages from the editor menu so it knows which project to use"); return }
        PackagesActivity.startJsInstall(p, lib)
    }

    /** How to use an installed library, and a way to remove it. */
    private fun jsDetails(lib: JsLib) {
        val p = project
        val installedHere = p != null && lib.installed(p)
        val msg = StringBuilder(lib.desc).append("\n\nVersion ${lib.version}\n")
        if (installedHere) msg.append("\nAdd this to your HTML page (in <head>, or before </body>):\n\n").append(lib.snippet())
        else msg.append("\nTap Install once. Then you can use it in any .js file, without internet.")
        val b = AlertDialog.Builder(this).setTitle(lib.title).setMessage(msg.toString()).setPositiveButton("Close", null)
        if (installedHere) {
            b.setNeutralButton("Copy lines") { _, _ -> (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("html", lib.snippet())); toast("Copied") }
            b.setNegativeButton("Remove") { _, _ -> JsLibs.remove(p!!, lib); toast("${lib.title} removed"); if (tab == "installed") render() else refreshRow("js:" + lib.id) }
        } else if (p != null) b.setNegativeButton("Install") { _, _ -> startJsLib(lib) }
        b.show()
    }

    private fun renderInstalled(q: String) = Thread {
        val inst = try { Pkg.installed() } catch (_: Throwable) { org.json.JSONArray() }
        runOnUiThread {
            if (tab != "installed") return@runOnUiThread
            list.removeAllViews(); rows.clear()
            header("Python")
            var n = 0
            for (i in 0 until inst.length()) {
                val o = inst.getJSONObject(i); val name = o.getString("name"); val user = o.getBoolean("user")
                if (q.isNotEmpty() && !name.lowercase().contains(q)) continue
                n++
                val subText = "v${o.getString("version")} • ${if (user) "installed by you" else "comes with the app"}"
                val (v, rv) = card(pyIcon(name), name, "", subText) { details(name) }
                rv.binder = {
                    if (!busy(name, name, rv) { PackagesActivity.startInstall(name) }) {
                        rv.sub.text = subText
                        if (user) pill(rv.btn, "Uninstall", color(R.color.error), false) {
                            Dialogs.confirm(this, "Uninstall $name?", "", "Uninstall") { Thread { val r = Pkg.uninstall(name); runOnUiThread { toast(r.getString("message")); refreshInstalled(); render() } }.start() }
                        } else pill(rv.btn, "✓ Built in", color(R.color.text_secondary), false, null)
                    }
                }
                rows[name] = rv; rv.binder(); list.addView(v)
            }
            if (n == 0) note("No Python packages installed yet.")
            header("JavaScript")
            val p = project
            val have = if (p == null) emptyList() else (JsLibs.catalog + extraJs).filter { it.installed(p) && (q.isEmpty() || it.title.lowercase().contains(q)) }
            if (have.isEmpty()) note(if (p == null) "Open Packages from the editor menu to see the libraries of a project." else "No JavaScript libraries installed yet.")
            have.forEach { addJsRow(it) }
            header("Languages")
            val haveC = NativePacks.catalog.filter { NativePacks.installed(this, it) && (q.isEmpty() || it.title.lowercase().contains(q)) }
            if (haveC.isEmpty()) note("No C / C++ compilers installed yet.")
            haveC.forEach { addNativeRow(it) }
        }
    }.start()

    private fun renderUpdates() {
        header("Python")
        if (updates.isEmpty()) note("No updates found.\nTap the Updates tab again to check (uses the internet).")
        updates.forEach { u ->
            val name = u.getString("name")
            val subText = "v${u.getString("installed")}  →  v${u.getString("latest")}"
            val (v, rv) = card(pyIcon(name), name, "", subText) { details(name) }
            rv.binder = {
                if (!busy(name, name, rv) { PackagesActivity.startInstall(name) }) { rv.sub.text = subText; pill(rv.btn, "Update", color(R.color.accent), true) { PackagesActivity.startInstall(name) } }
            }
            rows[name] = rv; rv.binder(); list.addView(v)
        }
        header("JavaScript")
        note("JavaScript libraries and C / C++ compilers have no automatic updates. Uninstall one and install it again to get the newest version.")
    }

    /** Fills in the version/size line and the button of one Python catalog row from what we know so far. */
    private fun bind(name: String) {
        val rv = rows[name] ?: return
        if (busy(name, name, rv) { PackagesActivity.startInstall(name) }) return
        val info = infoCache[name]; val inst = installed[norm(name)]
        val accent = color(R.color.accent); val grey = color(R.color.text_secondary)
        val compat = info?.getString("compat") ?: ""
        val amber = Color.parseColor("#E3B341")
        val unavailable = inst == null && info != null && (!info.getBoolean("exists") || compat == "none")
        rv.sub.text = when {
            inst != null -> "v$inst • installed"
            info == null -> if (name in failed) "Could not check (offline?) • tap Retry" else "Checking if it works on this phone…"
            !info.getBoolean("exists") -> "Not available: not found on PyPI"
            compat == "none" -> "Not available on this phone: no Android build for this Python version yet"
            else -> "v${info.getString("version")}" + (if (info.getLong("size") > 0) " • ${fmtBytes(info.getLong("size"))}" else "")
        }
        rv.sub.setTextColor(if (unavailable) amber else grey); rv.sub.maxLines = if (unavailable) 2 else 1
        rv.icon?.alpha = if (unavailable) 0.35f else 1f   // a faded logo: this one cannot be installed here
        when {
            inst != null -> pill(rv.btn, "✓ Installed", accent, true) { details(name) }
            info == null && name in failed -> pill(rv.btn, "Retry", grey, false) { failed.remove(name); bind(name); load(name) }
            info == null -> pill(rv.btn, "Checking…", grey, false, null)
            unavailable -> { pill(rv.btn, "Unavailable", amber, false, null); rv.btn.alpha = 1f; rv.btn.setOnClickListener { details(name) }; rv.btn.isClickable = true }
            else -> pill(rv.btn, "Install", accent, false) { PackagesActivity.startInstall(name) }
        }
    }

    private fun load(name: String) {
        if (name in infoCache || name in pending) return
        pending.add(name)
        pool.execute {
            val r = try { Pkg.info(name) } catch (_: Throwable) { null }
            runOnUiThread {
                pending.remove(name)
                if (r != null) infoCache[name] = r else failed.add(name)
                refreshRow(name)
            }
        }
    }

    private fun addFromSearch() {
        val q = search.text.toString().trim(); if (q.isEmpty()) return
        if (Pkg.catalog.none { it.first.equals(q, true) } && extra.none { it.equals(q, true) }) extra.add(q)
        val js = JsLibs.custom(q)
        if (js != null && JsLibs.catalog.none { it.id == js.id } && extraJs.none { it.id == js.id }) extraJs.add(js)
        tab = "all"; styleTabs(); search.setText(q); render()
    }

    private fun checkUpdates() { updates.clear(); Dialogs.runWithLog(this, "Checking for updates (internet)", { cb ->
        val a = Pkg.updates(cb); for (i in 0 until a.length()) updates.add(a.getJSONObject(i)); "${updates.size} update(s) available" }) { render() } }

    private fun details(name: String) {
        toast("Checking $name…")
        Thread {
            val i = try { Pkg.info(name) } catch (e: Throwable) { runOnUiThread { Dialogs.message(this, name, "Could not check (offline?): ${e.message}") }; return@Thread }
            infoCache[name] = i
            runOnUiThread {
                val compat = i.getString("compat")
                val st = when { !i.getBoolean("exists") -> "Not found on PyPI"; compat == "pure" -> "✓ Compatible (pure Python wheel)"; compat == "android" -> "✓ Compatible (native Android wheel, ${i.getString("source")})"; else -> "✗ No Android build exists for this Python version yet" }
                val sb = StringBuilder().append(i.getString("summary")).append("\n\n").append(st).append("\n")
                if (compat != "none") sb.append("Version to install: ${i.getString("version")}").append(if (i.getLong("size") > 0) "  (${fmtBytes(i.getLong("size"))})" else "").append("\n")
                if (i.getString("latest").isNotEmpty()) sb.append("Latest release: ${i.getString("latest")}\n")
                if (i.getString("installed").isNotEmpty()) sb.append("Installed: ${i.getString("installed")}\n")
                if (i.getString("reason").isNotEmpty()) sb.append("\n").append(i.getString("reason")).append("\n")
                val b = AlertDialog.Builder(this).setTitle(i.getString("name")).setMessage(sb.toString()).setNegativeButton("Close", null)
                if (compat != "none") b.setPositiveButton(if (i.getString("installed").isNotEmpty()) "Reinstall / update" else "Install") { _, _ -> PackagesActivity.startInstall(name) }
                b.show()
                refreshRow(name)
            }
        }.start()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
