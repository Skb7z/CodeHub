package dev.pycode.app

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.InputDevice
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.pm.PackageInfoCompat
import com.chaquo.python.Python
import dev.pycode.app.data.Prefs
import org.json.JSONObject

/** Settings: every row reads/writes Prefs, so everything persists. */
class SettingsActivity : AppCompatActivity() {
    private lateinit var box: LinearLayout
    private var section: String? = null
    private var card: LinearLayout? = null

    private val createBackup = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")) { uri -> if (uri != null) doBackup(uri) }
    private val pickRestore = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) doRestore(uri) }

    private class Sec(val key: String, val desc: String, val icon: Int, val hex: String)
    private val sections = listOf(
        Sec("Appearance", "Theme, font and size", R.drawable.ic_s_palette, "#A78BFA"),
        Sec("Editor", "Suggestions, indentation, brackets", R.drawable.ic_s_code, "#4D8DF7"),
        Sec("Online", "Server and code suggestions", R.drawable.ic_s_cloud, "#38BDF8"),
        Sec("Keyboard", "Shortcuts and extra keys", R.drawable.ic_m_keys, "#FFB347"),
        Sec("Output", "Run output and split view", R.drawable.ic_terminal, "#FFD43B"),
        Sec("Files", "Autosave and backups", R.drawable.ic_folder, "#35D6A0"),
        Sec("Run & Debug", "Working folder, time limit", R.drawable.ic_m_bug, "#FF6B6B"),
        Sec("Packages", "Python packages and JavaScript libraries", R.drawable.ic_m_pkg, "#FF9F43"),
        Sec("Privacy", "Your data, policy, reset", R.drawable.ic_s_lock, "#2FB8E6"),
        Sec("About", "Version, help, licenses", R.drawable.ic_s_info, "#94A3B8"),
    )

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        section = intent.getStringExtra("section")
        val root = linear(this).apply { setBackgroundColor(color(R.color.bg_main)) }
        val bar = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; pad(4, 0, 16, 0) }
        bar.addView(backButton { finish() }, lp(dp(52), dp(52)))
        bar.addView(label(this, section ?: "Settings", 19f).apply { setTypeface(typeface, Typeface.BOLD) }, lp(0, WRAP, 1f))
        root.addView(bar, lp(MATCH, dp(52)))
        box = linear(this).apply { pad(16, 4, 16, 28) }
        root.addView(ScrollView(this).apply { addView(box) }, lp(MATCH, 0, 1f))
        setContentView(root); fitSystemBars(root); build()
    }

    // ---------------------------------------------------------------------------------------------- pages
    private fun build() {
        box.removeAllViews(); card = null
        val sec = section
        if (sec == null) { mainPage(); return }
        when (sec) {
            "Appearance" -> {
                group("Theme")
                Themes.names.forEach { themeRow(it) }
                group("Text")
                choiceL("Editor font", "Font used for code", "fontFamily", "monospace",
                    listOf("Monospace (default)" to "monospace", "Droid Sans Mono" to "'Droid Sans Mono', monospace", "Courier New" to "'Courier New', monospace"))
                stepper("Font size", "Size of the code text", "fontSize", 14, 6, 40, 1, { "$it px" })
                stepper("Line spacing", "Space between lines", "lineSpacing", 140, 100, 250, 10, { "$it%" })
                toggle("Wrap long lines", "Continue long lines on the next row", "wrap", false)
            }
            "Editor" -> {
                group("Suggestions")
                toggle("Autocomplete", "Show suggestions while you type", "autocomplete", true)
                group("Typing")
                toggle("Auto indentation", "Keep the indent on a new line", "autoIndent", true)
                toggle("Auto-close brackets", "Type ( and get ( ) automatically", "autoBrackets", true)
                toggle("Auto-close quotes", "Type \" and get \" \" automatically", "autoQuotes", true)
                stepper("Tab size", "Spaces for one indent", "tabSize", 4, 1, 8, 1, { "$it" }, listOf("indentWidth"))
                toggle("Format on save", "Tidy .py files when saving", "formatOnSave", false)
                group("Display")
                toggle("Line numbers", "", "lineNumbers", true)
                toggle("Code folding", "Collapse blocks with the arrows", "folding", true)
                toggle("Indentation guides", "Thin lines that show the indent", "guides", true)
                toggle("Highlight current line", "", "activeLine", true)
            }
            "Online" -> {
                group("Your CodeHub server")
                val url = Server.baseUrl()
                link("Server address", if (url.isEmpty()) "Not set - tap to enter" else url) {
                    Dialogs.prompt(this, "Server address", Prefs.str("serverUrl", ""), "https://your-server.example.com") { v -> Prefs.set("serverUrl", v.trim()); Server.resetBackoff(); build() }
                }
                link("Access key", if (Server.key().isEmpty()) "Not set (only needed if your server asks for one)" else "Set") {
                    Dialogs.prompt(this, "Access key", Prefs.str("serverKey", ""), "") { v -> Prefs.set("serverKey", v.trim()); Server.resetBackoff(); build() }
                }
                action("Test connection", "") { testServer() }
                group("What uses the internet")
                toggle("Online suggestions", "Suggestions for the language of the open file come from the server", "onlineSuggest", true)
                info("Works offline", "Running Python, SQL and HTML/CSS/JavaScript, plus a small built-in suggestion list")
            }
            "Keyboard" -> {
                group("External keyboard")
                toggle("Use keyboard shortcuts", "Ctrl+S, F5 and more with a Bluetooth / USB keyboard", "hwShortcuts", true)
                link("Keyboard shortcuts", "See and change every shortcut") { startActivity(Intent(this, ShortcutsActivity::class.java)) }
                info("Keyboard status", if (InputDevice.getDeviceIds().any { id -> InputDevice.getDevice(id)?.let { !it.isVirtual && it.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC } == true }) "External keyboard connected" else "No external keyboard")
                group("On screen")
                toggle("Extra keys bar", "Tab ( ) [ ] { } … above the keyboard", "extraKeys", true)
            }
            "Output" -> {
                group("Run output")
                stepper("Font size", "Size of the output text", "termFontSize", 14, 8, 28, 1, { "$it px" })
                toggle("Clear before each run", "Start with an empty output every time", "clearOnRun", true)
                toggle("Script view", "Show the output above your code (side by side when the phone is turned), so you see both at once", "splitDefault", false)
                toggle("Auto-refresh preview", "In Script view, reload the page by itself when you save an HTML, CSS or JS file", "autoRefresh", true)
                toggle("SQL results as a table", "Show the rows of a SELECT in a real table, as well as the text in the output", "sqlTable", true)
                toggle("Open PDF and Excel files", "When a program makes a .pdf or .xlsx file, show it right away", "openDocs", true)
            }
            "Files" -> {
                group("Saving")
                toggle("Auto save", "Save automatically while you type", "autosave", true)
                stepper("Auto save delay", "Wait this long after you stop typing", "autosaveDelay", 1500, 500, 10000, 500, { "${it / 1000.0} s" })
                toggle("Backup before overwrite", "Keep a copy before replacing or deleting a file", "backupOnOverwrite", true)
                group("Backup")
                action("Back up all projects", "ZIP") { createBackup.launch("CodeHub-backup-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".zip") }
                action("Restore from backup", "ZIP") { pickRestore.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
                info("Tip", "Back up before you uninstall the app or change phones.")
                group("Storage")
                val ws = Workspace(this)
                info("Used by CodeHub", fmtBytes(dirSize(filesDir)))
                action("Clear recent files", "") { Prefs.db().recent().clear(); toast("Cleared") }
                action("Delete backups", "${ws.backupDir.list()?.size ?: 0} saved") { Dialogs.confirm(this, "Delete all backups?", "The safety copies CodeHub made before overwriting or deleting files will be removed. This cannot be undone.", "Delete") { ws.backupDir.listFiles()?.forEach { it.deleteRecursively() }; build() } }
            }
            "Run & Debug" -> {
                group("Running")
                choiceL("Run from", "Folder the program starts in", "cwdMode", "file", listOf("The script's folder" to "file", "The project folder" to "project"))
                stepper("Time limit", "Stop a program that runs too long", "timeLimit", 0, 0, 86400, 30, { if (it == 0) "Off" else "$it s" })
                toggle("Keep SQL data between runs", "Save the SQLite database inside the project instead of starting empty", "sqlPersist", false)
                group("Debugger")
                toggle("Stop on the first line", "Pause at the start when debugging", "debugStopOnEntry", false)
                info("How to debug", "Open the ⋮ menu and choose Run & Debug, or press Ctrl+F5 on a keyboard. Normal Run does not trace lines.")
            }
            "Packages" -> {
                val pi = try { JSONObject(Python.getInstance().getModule("pycode_runner").callAttr("python_info").toString()) } catch (_: Throwable) { JSONObject() }
                group("Runtime")
                info("Python", pi.optString("version")); info("Device", Pkg.abi)
                group("Packages")
                info("Installed packages use", fmtBytes(Pkg.storage()))
                link("Package Manager", "Install Python packages and JavaScript libraries") {
                    val proj = Prefs.str("curProject", "").takeIf { it.isNotEmpty() }?.let { Workspace(this).project(it) }?.takeIf { it.isDirectory }
                    startActivity(Intent(this, PackagesActivity::class.java).apply { if (proj != null) putExtra("project", proj.absolutePath) })
                }
            }
            "Privacy" -> {
                group("Your data")
                info("Your files stay on your phone", "Projects and files are stored only on this phone. No account, no ads, no tracking.")
                info("What uses the internet", "Code suggestions send the text around your cursor to the suggestion server (turn off in Settings → Online). Installing packages and libraries, and web pages in the preview, also use the internet.")
                info("Run only trusted code", "Python programs run on your phone with the app's own permissions.")
                link("Privacy Policy", "What the app does and which permissions it uses") { startActivity(Intent(this, PrivacyActivity::class.java)) }
                group("Clean up")
                action("Clear app cache", "") {
                    Dialogs.confirm(this, "Clear the cache?", "Temporary files made by the app will be deleted. Your projects, files and settings are not touched.", "Clear") { cacheDir.deleteRecursively(); toast("Cache cleared") }
                }
                action("Reset all settings", "Your files are kept") { Dialogs.confirm(this, "Reset all settings?", "Theme, font size, shortcuts and every other option go back to how they were when you first installed the app.\n\nYour projects and files are NOT deleted.", "Reset") { Prefs.clearAll(); Prefs.set("onboarded", true); build() } }
            }
            "About" -> {
                val pi = try { packageManager.getPackageInfo(packageName, 0) } catch (_: Exception) { null }
                group("CodeHub")
                info("Version", (pi?.versionName ?: "?") + "  (build " + (pi?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0) + ")")
                info("Python", Python.getInstance().getModule("sys").get("version").toString().substringBefore(' '))
                info("Android", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")")
                group("Help")
                link("Report a problem", "Send us an email with your device info") { Report.send(this) }
                group("Team")
                info("wavoflo", "CodeHub is developed by Sakib Ahammed and Akhil Rashed under wavoflo.")
                link("Sakib Ahammed", "github.com/skb7z") { openLink("https://github.com/skb7z") }
                link("Akhil Rashed", "github.com/akhil-rashed") { openLink("https://github.com/akhil-rashed") }
                group("License")
                info("GNU GPL v3.0", "This project is licensed under the GNU General Public License v3.0 (GPLv3). See the LICENSE file for the full license text.")
                link("Contact", "For questions or licensing inquiries: wavoflo@gmail.com") { openLink("mailto:wavoflo@gmail.com") }
                group("Third-party notices")
                info("Open-source components", "CodeMirror 6: MIT. Chaquopy: MIT (Python: PSF License). AndroidX, Material Components, Room: Apache 2.0. Poppins font: SIL Open Font License.")
            }
        }
    }

    private fun mainPage() {
        group("")
        sections.forEach { sc ->
            val cl = Color.parseColor(sc.hex)
            val tile = FrameLayout(this).apply { background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor((cl and 0x00FFFFFF) or 0x26000000) } }
            tile.addView(ImageView(this).apply { setImageResource(sc.icon); setColorFilter(cl) }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            val r = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; pad(14, 12, 14, 12); isClickable = true; background = ripple() }
            r.addView(tile, lp(dp(42), dp(42)).apply { rightMargin = dp(14) })
            val col = linear(this); col.addView(label(this, sc.key, 16f).apply { setTypeface(typeface, Typeface.BOLD) }); col.addView(label(this, sc.desc, 12.5f, R.color.text_secondary))
            r.addView(col, lp(0, WRAP, 1f)); r.addView(label(this, "›", 22f, R.color.text_secondary))
            r.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java).putExtra("section", sc.key)) }
            addRow(r)
        }
    }

    // ---------------------------------------------------------------------------------------------- building blocks
    private fun ripple() = RippleDrawable(ColorStateList.valueOf(0x2235D6A0), null, android.graphics.drawable.ColorDrawable(Color.WHITE))

    private fun group(title: String) {
        if (title.isNotEmpty()) box.addView(label(this, title.uppercase(), 12f, R.color.text_secondary).apply { setTypeface(typeface, Typeface.BOLD); letterSpacing = 0.12f; pad(6, 18, 6, 8) })
        else box.addView(View(this), lp(MATCH, dp(8)))
        card = linear(this)
        box.addView(card)
    }

    private fun addRow(v: View) {
        val c = card ?: return
        val cell = FrameLayout(this).apply { background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(color(R.color.bg_secondary)); setStroke(dp(1), color(R.color.border)) } }
        cell.addView(v)
        c.addView(cell, lp(MATCH, WRAP).apply { bottomMargin = dp(9) })
    }

    private fun line(t: String, sub: String, right: View?, click: (() -> Unit)?): View {
        val r = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; pad(16, 13, 14, 13) }
        val col = linear(this); col.addView(label(this, t, 16f).apply { setTypeface(typeface, Typeface.BOLD) })
        if (sub.isNotEmpty()) col.addView(label(this, sub, 13f, R.color.text_secondary).apply { pad(0, 3, 0, 0) })
        r.addView(col, lp(0, WRAP, 1f))
        if (right != null) r.addView(right, lp(WRAP, WRAP).apply { leftMargin = dp(12) })
        if (click != null) { r.isClickable = true; r.background = ripple(); r.setOnClickListener { click() } }
        return r
    }

    private fun toggle(t: String, sub: String, key: String, def: Boolean) {
        val sw = Switch(this).apply { isChecked = Prefs.bool(key, def); setOnCheckedChangeListener { _, c -> Prefs.set(key, c) } }
        addRow(line(t, sub, sw) { sw.toggle() })
    }

    private fun stepper(t: String, sub: String, key: String, def: Int, min: Int, max: Int, step: Int, fmt: (Int) -> String, also: List<String> = emptyList()) {
        val value = label(this, fmt(Prefs.int(key, def)), 14f, R.color.accent).apply { gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD); minWidth = dp(58) }
        fun btn(sym: String, d: Int) = TextView(this).apply {
            text = sym; textSize = 18f; gravity = Gravity.CENTER; setTextColor(color(R.color.text)); isClickable = true
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(color(R.color.bg_editor)); setStroke(dp(1), color(R.color.border)) }
            setOnClickListener { val v = (Prefs.int(key, def) + d).coerceIn(min, max); Prefs.set(key, v); also.forEach { Prefs.set(it, v) }; value.text = fmt(v) }
        }
        val r = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; addView(btn("−", -step), lp(dp(42), dp(42))); addView(value); addView(btn("+", step), lp(dp(42), dp(42))) }
        addRow(line(t, sub, r, null))
    }

    /** Pick one value from a list; shows a readable label. */
    private fun choiceL(t: String, sub: String, key: String, def: String, opts: List<Pair<String, String>>) {
        val cur = opts.firstOrNull { it.second == Prefs.str(key, def) }?.first ?: opts.first().first
        val v = label(this, "$cur  ›", 14f, R.color.accent)
        addRow(line(t, sub, v) { Dialogs.choose(this, t, opts.map { it.first }) { i -> Prefs.set(key, opts[i].second); build() } })
    }

    private fun link(t: String, sub: String, click: () -> Unit) = addRow(line(t, sub, label(this, "›", 22f, R.color.text_secondary), click))
    private fun action(t: String, value: String, click: () -> Unit) = addRow(line(t, "", if (value.isEmpty()) label(this, "›", 22f, R.color.text_secondary) else label(this, value, 13f, R.color.text_secondary), click))
    private fun info(t: String, v: String) = addRow(line(t, v, null, null))
    private fun openLink(u: String) { try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u))) } catch (_: Exception) { toast("No app found to open this link") } }

    private fun themeRow(name: String) {
        val c = Themes.colors(name)
        fun col(k: String) = Color.parseColor(c[k] as String)
        val prev = FrameLayout(this).apply { background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(col("bg")); setStroke(dp(1), color(R.color.border)) } }
        val bars = linear(this).apply { pad(9, 8, 9, 8) }
        listOf("keyword" to 26, "func" to 36, "string" to 20).forEach { (k, w) -> bars.addView(View(this).apply { background = GradientDrawable().apply { cornerRadius = dp(3).toFloat(); setColor(col(k)) } }, lp(dp(w), dp(5)).apply { bottomMargin = dp(5) }) }
        prev.addView(bars)
        val selected = Themes.currentName() == name
        val mark = label(this, if (selected) "✓" else "", 18f, R.color.accent).apply { setTypeface(typeface, Typeface.BOLD) }
        val r = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; pad(14, 12, 16, 12); isClickable = true; background = ripple() }
        r.addView(prev, lp(dp(64), dp(46)).apply { rightMargin = dp(14) })
        r.addView(label(this, name, 15f).apply { if (selected) setTypeface(typeface, Typeface.BOLD) }, lp(0, WRAP, 1f))
        r.addView(mark)
        r.setOnClickListener { Prefs.set("theme", name); build() }
        addRow(r)
    }

    private fun doBackup(uri: android.net.Uri) {
        toast("Saving backup…")
        Thread {
            val r = try { contentResolver.openOutputStream(uri)?.use { Backup.export(Workspace(this), it) } ?: -1 } catch (e: Exception) { -1 }
            runOnUiThread { toast(if (r >= 0) "Backup saved ($r files)" else "Could not save the backup") }
        }.start()
    }

    private fun doRestore(uri: android.net.Uri) {
        toast("Restoring…")
        Thread {
            val r = try { contentResolver.openInputStream(uri)?.use { Backup.restore(Workspace(this), it) } ?: -1 } catch (e: Exception) { -1 }
            runOnUiThread { toast(if (r >= 0) "Restored $r project(s). Open them from the project menu." else "That file is not a CodeHub backup"); if (r >= 0) build() }
        }.start()
    }

    private fun testServer() {
        toast("Connecting…")
        Thread {
            val h = Server.health()
            runOnUiThread {
                if (h == null) Dialogs.message(this, "Cannot connect", if (Server.configured) "The server did not answer. It may be asleep (wait a minute and try again), the address may be wrong, or the access key may not match." else "Enter your server address first.")
                else Dialogs.message(this, "Connected", "Server: ${h.optString("name", "CodeHub")} ${h.optString("version")}\nPython suggestions (Jedi): ${if (h.optBoolean("jedi")) "on" else "off"}")
            }
        }.start()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
