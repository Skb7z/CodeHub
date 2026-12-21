package dev.pycode.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Bundle
import android.view.*
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.GravityCompat
import androidx.documentfile.provider.DocumentFile
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.chaquo.python.Python
import com.google.android.material.appbar.MaterialToolbar
import dev.pycode.app.data.Prefs
import dev.pycode.app.data.RecentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class Tab(val id: String, var name: String, var file: File?, var uri: Uri?) {
    var dirty = false; var stamp = 0L; var large = false; var line = 1; var col = 1; var conflict = false
    var bps: List<Int> = emptyList()
    val key: String get() = file?.absolutePath ?: uri?.toString() ?: id
}

class MainActivity : AppCompatActivity(), EditorHost.Callbacks, ExecController.Listener, InputManager.InputDeviceListener {
    private companion object {
        const val M_NEW = 1; const val M_OPEN = 2; const val M_PROJECT = 3; const val M_RUN = 4; const val M_SAVE = 5; const val M_SAVEAS = 6
        const val M_SPLIT = 7; const val M_TERM = 8; const val M_DEBUG = 9; const val M_FIND = 10; const val M_REPLACE = 11; const val M_GOTO = 12
        const val M_FORMAT = 13; const val M_PALETTE = 14; const val M_PKGS = 15; const val M_SETTINGS = 16; const val M_RECENT = 17
        const val M_ENTRY = 18; const val M_EXPORT_FILE = 19; const val M_SHORTCUTS = 20; const val M_FOLD = 21; const val M_UNDO = 22; const val M_REDO = 23; const val M_REPORT = 24; const val M_COLOR = 25; const val M_MORE = 26; const val M_SNIPPET = 27; const val M_PSEARCH = 28
    }

    private lateinit var ws: Workspace
    private lateinit var editor: EditorHost
    private lateinit var exec: ExecController
    private val tabs = ArrayList<Tab>()
    private var current: Tab? = null
    private val closedStack = ArrayList<String>()
    private var curProject = ""
    private val lastBackup = HashMap<String, Long>()

    private lateinit var drawer: DrawerLayout
    private lateinit var toolbar: MaterialToolbar
    private lateinit var tabsRow: LinearLayout
    private lateinit var tabScroll: HorizontalScrollView
    private lateinit var titleText: TextView
    private lateinit var emptyView: View
    private var imeShown = false
    private lateinit var titleLogo: ImageView
    private lateinit var status: TextView
    private lateinit var body: LinearLayout
    private lateinit var webView: WebView
    private lateinit var divider: View
    private lateinit var termPanel: LinearLayout
    private lateinit var terminal: TerminalView
    private lateinit var debugPanel: DebugPanel
    private lateinit var termHeader: LinearLayout
    private lateinit var debugBar: View
    private lateinit var inputRow: LinearLayout
    private lateinit var inputField: EditText
    private lateinit var explorerList: RecyclerView
    private lateinit var projectTitle: TextView
    private lateinit var backBtn: TextView
    private val panelTabs = HashMap<String, TextView>()
    private var panelMode = "term"
    private var termVisible = false
    private lateinit var previewPane: PreviewPane
    private lateinit var headerScroll: HorizontalScrollView
    private lateinit var webHeader: LinearLayout
    private lateinit var webTitle: TextView
    private lateinit var webSub: TextView
    private lateinit var webConsoleBtn: TextView
    private var previewActive = false  // Script view is showing a web page: the header has refresh / console / more instead of Run again / Stop
    private var webShown = false      // Script view: the page is shown in the output panel instead of the text output
    private var paneLoaded = false
    private var runRoot: File? = null; private var runStart = 0L   // where the last run worked and when it began: to find the PDF / Excel files it made
    private var lastErrKind = TerminalView.STDERR
    private var refreshTask: Runnable? = null
    private var serverShown = false   // this Python run started a web server and its page was opened in the preview
    private var jsHasPage = false     // the .js file in Script view drew something on its page: then the preview is available
    private var outputTabKey: String? = null   // the tab whose run produced the output panel; Script view shows that output only while this tab is open
    private var bodyMode = ""         // "std" | "col" (output above, code below) | "row" (code left, output right)
    private val hubQueue = java.util.ArrayDeque<() -> Unit>()
    private val hubTemps = ArrayList<File>()   // program parts written for a .hub run; removed when the run is over
    private var hubContinue = false   // a later part of a .hub run: keep the output of the earlier parts
    private var runStatus = ""
    @Volatile private var remoteRunning = false
    private val busy: Boolean get() = exec.running || remoteRunning
    private val inputHistory = ArrayList<String>(); private var histPos = 0
    private var lastRun: (() -> Unit)? = null
    private var runAlias: Pair<String, Tab>? = null
    private var firstPause = true

    private var pendingCreate: ((Uri) -> Unit)? = null
    private var pendingOpen: ((Uri) -> Unit)? = null
    private val createDoc = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { u -> u?.let { pendingCreate?.invoke(it) }; pendingCreate = null }
    private val openDoc = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { pendingOpen?.invoke(it) }; pendingOpen = null }
    private val openTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u -> u?.let { importTree(it) } }

    private data class Node(val f: File, val depth: Int)
    private var nodes = listOf<Node>()
    private val expanded = HashSet<String>()

    // ------------------------------------------------------------------------------------------ lifecycle
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        if (!Prefs.bool("onboarded", false)) { startActivity(Intent(this, OnboardingActivity::class.java)); finish(); return }
        ws = Workspace(this)
        exec = ExecController(this)
        buildUi()
        editor = EditorHost(this, webView, this)
        editor.applyTheme(); editor.applyConfig()
        if (ws.projectNames().isEmpty()) ws.createProject("MyProject", "empty")
        curProject = Prefs.str("curProject", "").takeIf { it.isNotEmpty() && ws.project(it).exists() } ?: ws.projectNames().first()
        projectTitle.text = curProject; rebuildExplorer()
        restoreSession()
        if (tabs.isEmpty()) { val f = File(ws.project(curProject), ws.entryOf(curProject)); if (f.isFile) openFileTab(f) }
        handleIntent(intent)
        window.decorView.post { checkLastCrash() }
        (getSystemService(Context.INPUT_SERVICE) as InputManager).registerInputDeviceListener(this, null)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    drawer.isDrawerOpen(GravityCompat.START) -> drawer.closeDrawers()
                    termVisible && !(Prefs.bool("splitDefault", false) || debugRun) -> showTerminal(false)
                    tabs.any { it.dirty } && !Prefs.bool("autosave", true) -> confirmExit()
                    else -> finish()
                }
            }
        })
        applyLayout(); updateStatus()
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); if (::ws.isInitialized) handleIntent(intent) }
    override fun onResume() {
        super.onResume()
        if (!::editor.isInitialized) return
        editor.applyTheme(); editor.applyConfig(); terminal.applyFont(); applyLayout(); buildMenu(); checkExternalChanges(); updateStatus(); markJsError()
        buildExtraKeysVisibility()
    }
    override fun onPause() { super.onPause(); if (::editor.isInitialized) { saveSession(); tabs.filter { it.dirty }.forEach { t -> editor.getText(t.id) { writeRecovery(t, it) } } } }
    override fun onDestroy() {
        super.onDestroy()
        if (::previewPane.isInitialized) previewPane.destroy()
        if (::editor.isInitialized) (getSystemService(Context.INPUT_SERVICE) as InputManager).unregisterInputDeviceListener(this)
    }

    // ------------------------------------------------------------------------------------------ UI construction
    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        drawer = DrawerLayout(this)
        drawer.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerStateChanged(st: Int) { if (st != DrawerLayout.STATE_IDLE) dropEditorFocus() }
            override fun onDrawerOpened(v: View) { dropEditorFocus() }
        })
        val content = linear(this)

        toolbar = MaterialToolbar(this).apply {
            setBackgroundColor(color(R.color.bg_secondary))
            navigationIcon = getDrawable(R.drawable.ic_menu)
            setNavigationOnClickListener { drawer.openDrawer(GravityCompat.START) }
            setOnMenuItemClickListener { onMenu(it.itemId) }
        }
        content.addView(toolbar, lp(MATCH, dp(52)))
        // centred wordmark: small logo + "CodeHub" in a premium font
        val tFont = androidx.core.content.res.ResourcesCompat.getFont(this, R.font.poppins_medium)
        titleLogo = ImageView(this).apply { setImageResource(R.drawable.pycode_mark); scaleType = ImageView.ScaleType.FIT_CENTER }
        titleText = TextView(this).apply { textSize = 18f; letterSpacing = 0.03f; includeFontPadding = false; if (tFont != null) typeface = tFont }
        val titleBox = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL }
        titleBox.addView(titleLogo, lp(dp(22), dp(22)).apply { rightMargin = dp(8) })
        titleBox.addView(titleText, lp(WRAP, WRAP))
        toolbar.addView(titleBox, androidx.appcompat.widget.Toolbar.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        setTitleMode(false)
        buildMenu()

        tabScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; setBackgroundColor(color(R.color.bg_main)) }
        tabsRow = linear(this, false); tabScroll.addView(tabsRow)
        content.addView(tabScroll, lp(MATCH, dp(38)))

        status = label(this, "", 11f, R.color.text_secondary).apply { pad(10, 3, 10, 3); setBackgroundColor(color(R.color.bg_secondary)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        content.addView(status, lp(MATCH, WRAP))

        body = linear(this).apply { weightSumCompat(1f) }
        webView = WebView(this)
        body.addView(webView, lp(MATCH, 0, 1f))

        divider = View(this).apply {
            setBackgroundColor(color(R.color.border)); visibility = View.GONE
            pointerIcon = PointerIcon.getSystemIcon(context, PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW)
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> true
                    MotionEvent.ACTION_MOVE -> {
                        val loc = IntArray(2); body.getLocationOnScreen(loc)
                        // share of the code editor: code is on the left (side by side) or at the bottom (output above)
                        val r = if (bodyMode == "row") (e.rawX - loc[0]) / body.width else 1f - (e.rawY - loc[1]) / body.height
                        setRatio(r.coerceIn(0.15f, 0.85f)); true
                    }
                    MotionEvent.ACTION_UP -> { Prefs.set("splitRatio2", (currentRatio() * 100).toInt()); true }
                    else -> false
                }
            }
        }
        body.addView(divider, lp(MATCH, dp(12)))

        termPanel = linear(this).apply { setBackgroundColor(color(R.color.bg_panel)); visibility = View.GONE }
        buildTerminalPanel()
        body.addView(termPanel, lp(MATCH, 0, 0.4f))
        emptyView = buildEmptyView()
        val bodyFrame = FrameLayout(this)
        bodyFrame.addView(body, FrameLayout.LayoutParams(MATCH, MATCH))
        bodyFrame.addView(emptyView, FrameLayout.LayoutParams(MATCH, MATCH))
        content.addView(bodyFrame, lp(MATCH, 0, 1f))
        content.addView(buildExtraKeys(), lp(MATCH, WRAP))

        drawer.addView(content, DrawerLayout.LayoutParams(MATCH, MATCH))
        drawer.addView(buildDrawer(), DrawerLayout.LayoutParams(dp(300), MATCH).apply { gravity = Gravity.START })
        setContentView(drawer)
        fitSystemBars(drawer)
        drawer.viewTreeObserver.addOnGlobalLayoutListener {
            val r = android.graphics.Rect(); drawer.getWindowVisibleDisplayFrame(r)
            val h = drawer.rootView.height
            val shown = h > 0 && (h - r.bottom) > h * 0.15
            if (shown != imeShown) { imeShown = shown; applyLayout() }
        }
    }

    private fun LinearLayout.weightSumCompat(w: Float) { weightSum = w }

    private fun chip(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 13f; setTextColor(color(R.color.text)); isClickable = true; setTypeface(typeface, Typeface.BOLD)
        background = android.graphics.drawable.InsetDrawable(GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(color(R.color.bg_editor)); setStroke(dp(1), color(R.color.border)) }, dp(3), dp(4), dp(3), dp(4))
        pad(15, 11, 15, 11)
        setOnClickListener { onClick() }
    }

    private fun buildTerminalPanel() {
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; setBackgroundColor(color(R.color.bg_secondary)) }
        termHeader = linear(this, false)
        backBtn = chip("←  Editor") { showTerminal(false) }.apply { setTextColor(color(R.color.accent)) }
        termHeader.addView(backBtn)
        for ((k, t) in listOf("term" to "Output", "vars" to "Variables", "stack" to "Call Stack", "watch" to "Watch")) {
            val c = chip(t) { setPanelMode(k) }; panelTabs[k] = c; c.visibility = View.GONE; termHeader.addView(c)   // shown only while debugging
        }
        termHeader.addView(chip("Run again") { hubQueue.clear(); hubContinue = false; lastRun?.invoke() ?: toast("Nothing to run yet") }.apply { setTextColor(color(R.color.accent)) })
        termHeader.addView(chip("Stop") { stopRun() }.apply { setTextColor(color(R.color.error)) })
        termHeader.addView(chip("Clear") { terminal.clear() })
        hs.addView(termHeader); termPanel.addView(hs, lp(MATCH, WRAP))
        headerScroll = hs

        // header while a web page is shown: file name, then refresh, console and more (screen resolution)
        webHeader = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(color(R.color.bg_secondary)); pad(14, 0, 6, 0); visibility = View.GONE }
        val wt = linear(this)
        webTitle = label(this, "", 14f).apply { setTypeface(typeface, Typeface.BOLD); maxLines = 1 }
        webSub = label(this, "", 11.5f, R.color.text_secondary).apply { maxLines = 1 }
        wt.addView(webTitle); wt.addView(webSub)
        webHeader.addView(wt, lp(0, WRAP, 1f))
        fun icon(t: String, click: (View) -> Unit) = TextView(this).apply {
            text = t; textSize = 20f; gravity = Gravity.CENTER; setTextColor(color(R.color.text)); isClickable = true; setOnClickListener { click(it) }
        }
        webHeader.addView(icon("⟳") { if (Prefs.bool("clearOnRun", true)) terminal.clear(); previewPane.reload() }, lp(dp(46), dp(50)))
        webConsoleBtn = icon(">_") { webShown = !webShown; updateHeader(); setPanelMode("term") }
        webHeader.addView(webConsoleBtn, lp(dp(46), dp(50)))
        webHeader.addView(icon("⋮") { v ->
            PopupMenu(this, v).apply { PreviewMenu.fill(menu, previewPane); setOnMenuItemClickListener { PreviewMenu.run(this@MainActivity, it.title.toString(), previewPane) { updateHeader() }; true } }.show()
        }, lp(dp(40), dp(50)))
        termPanel.addView(webHeader, lp(MATCH, dp(50)))

        val dbgScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; visibility = View.GONE; setBackgroundColor(color(R.color.bg_main)) }
        val dbg = linear(this, false)
        for ((t, c) in listOf("▶ Continue" to "continue", "⏸ Pause" to "pause", "⤼ Step Over" to "over", "↓ Step Into" to "into", "↑ Step Out" to "out"))
            dbg.addView(chip(t) { exec.dbg(c) }.apply { setTextColor(color(R.color.accent)) })
        dbg.addView(chip("■ Stop") { stopRun() }.apply { setTextColor(color(R.color.error)) })
        dbgScroll.addView(dbg); debugBar = dbgScroll; termPanel.addView(dbgScroll, lp(MATCH, WRAP))

        val frame = FrameLayout(this)
        terminal = TerminalView(this)
        debugPanel = DebugPanel(this, { f, l -> showLocation(f, l, 0) }, { addWatchDialog() }, { removeWatch(it) })
        debugPanel.visibility = View.GONE
        previewPane = PreviewPane(this, true) { lvl, text ->
            runOnUiThread { terminal.append(text + "\n", when (lvl) { "error" -> TerminalView.STDERR; "warn" -> "warn"; else -> TerminalView.STDOUT }) }
        }.apply { visibility = View.GONE; onImageAction = { a, f -> if (a == "menu") ImageActions.chooseOne(this@MainActivity, f) }; onJsError = { f, line -> JsErrors.report(f, line) }; onPage = { jsHasPage = true; webShown = true; updateHeader(); setPanelMode("term") } }
        frame.addView(terminal, FrameLayout.LayoutParams(MATCH, MATCH)); frame.addView(debugPanel, FrameLayout.LayoutParams(MATCH, MATCH))
        frame.addView(previewPane, FrameLayout.LayoutParams(MATCH, MATCH))
        JsErrors.listener = { runOnUiThread { markJsError() } }
        termPanel.addView(frame, lp(MATCH, 0, 1f))

        inputRow = linear(this, false).apply { visibility = View.GONE; setBackgroundColor(color(R.color.bg_secondary)); pad(6, 4, 6, 4) }
        inputField = EditText(this).apply {
            setSingleLine(); typeface = android.graphics.Typeface.MONOSPACE; setTextColor(color(R.color.accent)); imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, a, ev -> if (a == EditorInfo.IME_ACTION_SEND || (ev?.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)) { submitInput(); true } else false }
            setOnKeyListener { _, code, ev ->
                if (ev.action != KeyEvent.ACTION_DOWN) false
                else if (code == KeyEvent.KEYCODE_DPAD_UP && inputHistory.isNotEmpty()) { histPos = maxOf(histPos - 1, 0); setText(inputHistory[histPos]); setSelection(text.length); true }
                else if (code == KeyEvent.KEYCODE_DPAD_DOWN && inputHistory.isNotEmpty()) { histPos = minOf(histPos + 1, inputHistory.size); setText(inputHistory.getOrNull(histPos) ?: ""); setSelection(text.length); true }
                else if (code == KeyEvent.KEYCODE_D && ev.isCtrlPressed) { sendEof(); true } else false
            }
        }
        inputRow.addView(inputField, lp(0, WRAP, 1f))
        inputRow.addView(chip("Send") { submitInput() }); inputRow.addView(chip("EOF") { sendEof() })
        termPanel.addView(inputRow, lp(MATCH, WRAP))
        setPanelMode("term")
    }

    private fun buildExtraKeys(): View {
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; setBackgroundColor(color(R.color.bg_secondary)); tag = "extrakeys" }
        val row = linear(this, false)
        val keys = listOf("Tab" to "\u0000tab", "(" to "(", ")" to ")", "[" to "[", "]" to "]", "{" to "{", "}" to "}", ":" to ":", "\"" to "\"", "'" to "'", "=" to "=", "#" to "#",
            "←" to "\u0000left", "→" to "\u0000right", "↑" to "\u0000up", "↓" to "\u0000down")
        for ((lbl, v) in keys) row.addView(chip(lbl) {
            when (v) {
                "\u0000tab" -> editor.insert(" ".repeat(Prefs.int("indentWidth", 4)))
                "\u0000left" -> editor.cmd("left"); "\u0000right" -> editor.cmd("right"); "\u0000up" -> editor.cmd("up"); "\u0000down" -> editor.cmd("down")
                else -> editor.insert(v)
            }
        }.apply { minWidth = dp(44); gravity = Gravity.CENTER })
        hs.addView(row)
        return hs
    }
    private fun buildExtraKeysVisibility() {
        val page = ::termPanel.isInitialized && termVisible && !(Prefs.bool("splitDefault", false) || debugRun)
        val land = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        (findViewById<ViewGroup>(android.R.id.content)).findViewWithTag<View>("extrakeys")?.visibility = if (Prefs.bool("extraKeys", true) && !page && (!land || imeShown)) View.VISIBLE else View.GONE
    }

    private fun buildDrawer(): View {
        val col = linear(this).apply { setBackgroundColor(color(R.color.bg_secondary)); isClickable = true }
        projectTitle = label(this, "", 18f, R.color.accent).apply { setTypeface(typeface, Typeface.BOLD); pad(16, 14, 16, 8); setOnClickListener { projectMenu() } }
        col.addView(projectTitle)
        val files = linear(this)
        val menuPane = buildDrawerMenu().apply { visibility = View.GONE }
        val tabRow = linear(this, false)
        val tabViews = HashMap<String, Pair<TextView, View>>()
        fun showTab(k: String) {
            files.visibility = if (k == "files") View.VISIBLE else View.GONE
            menuPane.visibility = if (k == "menu") View.VISIBLE else View.GONE
            tabViews.forEach { (n, v) -> v.first.setTextColor(color(if (n == k) R.color.accent else R.color.text_secondary)); v.second.setBackgroundColor(if (n == k) color(R.color.accent) else Color.TRANSPARENT) }
        }
        for ((k, t) in listOf("files" to "Files", "menu" to "Menu")) {
            val tv = label(this, t, 15f).apply { gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD); pad(0, 11, 0, 11) }
            val bar = View(this)
            tabViews[k] = tv to bar
            tabRow.addView(linear(this).apply { addView(tv, lp(MATCH, WRAP)); addView(bar, lp(MATCH, dp(2))); setOnClickListener { showTab(k) } }, lp(0, WRAP, 1f))
        }
        col.addView(tabRow, lp(MATCH, WRAP))
        col.addView(View(this).apply { setBackgroundColor(color(R.color.border)) }, lp(MATCH, 1))
        showTab("files")
        fun actBox(icon: Int, t: String, hex: String, onClick: () -> Unit): View {
            val cl = Color.parseColor(hex)
            return linear(this).apply {
                gravity = Gravity.CENTER_HORIZONTAL; pad(1, 12, 1, 11); isClickable = true
                val bg = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(color(R.color.bg_editor)); setStroke(dp(1), (cl and 0x00FFFFFF) or 0x40000000) }
                background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf((cl and 0x00FFFFFF) or 0x33000000), bg, null)
                addView(ImageView(context).apply { setImageResource(icon); setColorFilter(cl) }, lp(dp(22), dp(22)))
                addView(label(context, t, 11f).apply { setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER; pad(0, 7, 0, 0); maxLines = 1 }, lp(MATCH, WRAP))
                setOnClickListener { onClick() }
                focusRing()
            }
        }
        val actions = linear(this, false).apply { pad(8, 10, 8, 6) }
        listOf(
            actBox(R.drawable.ic_m_file, "New file", "#4D8DF7") { newFileIn(ws.project(curProject)) },
            actBox(R.drawable.ic_folder, "New folder", "#FFB347") { newFolderIn(ws.project(curProject)) },
            actBox(R.drawable.ic_search, "Search", "#2FB8E6") { searchProjectDialog() },
            actBox(R.drawable.ic_m_swap, "Projects", "#9B7BFF") { projectMenu() },
        ).forEachIndexed { i, v -> actions.addView(v, lp(0, WRAP, 1f).apply { if (i > 0) leftMargin = dp(6) }) }
        files.addView(actions)
        explorerList = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = object : RecyclerView.Adapter<TerminalView.VH>() {
                override fun onCreateViewHolder(p: ViewGroup, t: Int) = TerminalView.VH(ExplorerRow(p.context))
                override fun getItemCount() = nodes.size
                override fun onBindViewHolder(h: TerminalView.VH, i: Int) {
                    val n = nodes[i]; val r = h.itemView as ExplorerRow; val isDir = n.f.isDirectory
                    (r.indent.layoutParams as LinearLayout.LayoutParams).width = dp(n.depth * 18); r.indent.requestLayout()
                    r.arrow.text = if (isDir) (if (n.f.absolutePath in expanded) "▾" else "▸") else ""
                    r.icon.setImageResource(if (isDir) R.drawable.ic_folder else R.drawable.ic_m_file)
                    r.icon.setColorFilter(if (isDir) Color.parseColor("#FFB347") else fileColor(n.f.name))
                    r.name.text = n.f.name
                    val isEntry = !isDir && n.f.relativeTo(ws.project(curProject)).path == ws.entryOf(curProject)
                    r.star.visibility = if (isEntry) View.VISIBLE else View.GONE
                    val isCur = !isDir && current?.file?.absolutePath == n.f.absolutePath
                    r.background = android.graphics.drawable.InsetDrawable(GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(if (isCur) 0x3335D6A0 else color(R.color.bg_editor)); setStroke(dp(1), if (isCur) color(R.color.accent) else color(R.color.border)) }, dp(10), dp(3), dp(10), dp(3))
                    r.pad(20, 14, 18, 14)
                    r.focusRing()
                    r.setOnClickListener { if (isDir) { toggleDir(n.f) } else { openFileTab(n.f); drawer.closeDrawers() } }
                    r.setOnLongClickListener { nodeMenu(r, n.f); true }
                }
            }
        }
        files.addView(explorerList, lp(MATCH, 0, 1f))
        col.addView(files, lp(MATCH, 0, 1f)); col.addView(menuPane, lp(MATCH, 0, 1f))
        return col
    }

    /** Shown instead of the editor while no file is open. */
    private fun buildEmptyView(): View = linear(this).apply {
        setBackgroundColor(color(R.color.bg_editor)); gravity = Gravity.CENTER; pad(32, 0, 32, 0); isClickable = true
        addView(label(context, "Create a file to start", 17f).apply { setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER }, lp(MATCH, WRAP))
        addView(TextView(context).apply {
            text = "New file"; textSize = 15f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor("#04120D")); gravity = Gravity.CENTER; pad(28, 12, 28, 12); isClickable = true
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(color(R.color.accent)) }
            setOnClickListener { newFileIn(ws.project(curProject)) }
        }, lp(WRAP, WRAP).apply { topMargin = dp(22) })
    }

    /** If the app crashed last time, offer to email the stack trace (the person can read it before sending). */
    private fun checkLastCrash() {
        val f = File(filesDir, "last_crash.txt"); if (!f.isFile) return
        val text = try { f.readText() } catch (_: Exception) { f.delete(); return }
        AlertDialog.Builder(this).setTitle("CodeHub closed unexpectedly")
            .setMessage("Sorry about that. Do you want to send a short report so it can be fixed? You can read it in the email before you send it.")
            .setPositiveButton("Send report") { _, _ -> f.delete(); Report.send(this, text) }
            .setNegativeButton("Not now") { _, _ -> f.delete() }
            .setOnCancelListener { f.delete() }.show()
    }

    private fun setTitleMode(page: Boolean) {
        titleLogo.visibility = if (page) View.GONE else View.VISIBLE
        if (page) { titleText.text = "Output"; titleText.setTextColor(color(R.color.text)); return }
        val sp = android.text.SpannableString("CodeHub")
        sp.setSpan(android.text.style.ForegroundColorSpan(color(R.color.text)), 0, 4, 0)
        sp.setSpan(android.text.style.ForegroundColorSpan(color(R.color.accent)), 4, 7, 0)
        titleText.text = sp
    }

    /** Hides the keyboard and the text-selection handle that would otherwise float above the drawer / menus. */
    private fun dropEditorFocus() {
        if (!::webView.isInitialized) return
        webView.clearFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(drawer.windowToken, 0)
    }

    private fun fileColor(name: String) = Color.parseColor(when (name.substringAfterLast('.', "").lowercase()) {
        "py" -> "#4D8DF7"; "md", "txt" -> "#9AA7B4"; "json", "js" -> "#FFD43B"; "yml", "yaml" -> "#FF6B6B"; "html", "css" -> "#FF9F43"; else -> "#9AA7B4" })

    private data class MI(val id: Int, val icon: Int, val label: String, val hex: String)

    private fun buildDrawerMenu(): View {
        val col = linear(this).apply { pad(12, 2, 12, 24) }
        // one rounded card per section, one row per action, most used first
        fun section(title: String, vararg items: Pair<MI, String>) {
            col.addView(label(this, title, 12f, R.color.text_secondary).apply { setTypeface(typeface, Typeface.BOLD); letterSpacing = 0.12f; pad(8, 16, 0, 8) })
            val card = linear(this).apply {
                pad(4, 4, 4, 4)
                background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(color(R.color.bg_editor)); setStroke(dp(1), 0x1AFFFFFF) }
            }
            items.forEach { (m, hint) ->
                val cl = Color.parseColor(m.hex)
                val row = linear(this, false).apply {
                    gravity = Gravity.CENTER_VERTICAL; pad(10, 10, 12, 10); isClickable = true
                    val mask = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(Color.WHITE) }
                    background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf((cl and 0x00FFFFFF) or 0x33000000), null, mask)
                    setOnClickListener { drawer.closeDrawers(); onMenu(m.id) }
                    focusRing(16)
                }
                val tile = FrameLayout(this).apply {
                    background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf((cl and 0x00FFFFFF) or 0x4D000000, (cl and 0x00FFFFFF) or 0x14000000)).apply { cornerRadius = dp(12).toFloat() }
                }
                tile.addView(ImageView(this).apply { setImageResource(m.icon); setColorFilter(cl) }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
                row.addView(tile, lp(dp(40), dp(40)))
                val texts = linear(this).apply { pad(12, 0, 8, 0) }
                texts.addView(label(this, m.label, 14.5f).apply { setTypeface(typeface, Typeface.BOLD) })
                texts.addView(label(this, hint, 11.5f, R.color.text_secondary))
                row.addView(texts, lp(0, WRAP, 1f))
                row.addView(label(this, "\u203A", 20f, R.color.text_secondary))
                card.addView(row, lp(MATCH, WRAP))
            }
            col.addView(card, lp(MATCH, WRAP))
        }
        section("FILES",
            MI(M_SAVE, R.drawable.ic_save, "Save", "#35D6A0") to "Keep your changes",
            MI(M_OPEN, R.drawable.ic_m_file, "Open File", "#4D8DF7") to "From your phone",
            MI(M_PROJECT, R.drawable.ic_folder, "Open Project", "#FFB347") to "Switch or add a project",
            MI(M_RECENT, R.drawable.ic_m_recent, "Recent Files", "#9B7BFF") to "Continue where you left",
            MI(M_SAVEAS, R.drawable.ic_m_saveas, "Save As", "#2FB8E6") to "Save a copy")
        section("EDIT",
            MI(M_FORMAT, R.drawable.ic_m_format, "Format Code", "#7DD3FC") to "Tidy up your code",
            MI(M_REPLACE, R.drawable.ic_m_replace, "Replace", "#FF7AC6") to "Find and replace text",
            MI(M_COLOR, R.drawable.ic_m_color, "Color Picker", "#FF8A5B") to "Pick a color code")
        section("APP",
            MI(M_PKGS, R.drawable.ic_m_pkg, "Packages", "#FF9F43") to "Install libraries",
            MI(M_SHORTCUTS, R.drawable.ic_m_keys, "Shortcuts", "#A78BFA") to "Customize the key row",
            MI(M_SETTINGS, R.drawable.ic_m_settings, "Settings", "#9AA7B4") to "Theme, editor, privacy",
            MI(M_REPORT, R.drawable.ic_m_mail, "Report a problem", "#FF6B6B") to "Email us")
        return ScrollView(this).apply { addView(col) }
    }

    // ------------------------------------------------------------------------------------------ menu / actions
    private fun buildMenu() {
        val m = toolbar.menu; m.clear()
        fun add(id: Int, t: String, icon: Int? = null, show: Int = MenuItem.SHOW_AS_ACTION_NEVER): MenuItem =
            m.add(0, id, id, t).also { if (icon != null) it.setIcon(icon); it.setShowAsAction(show) }
        add(M_RUN, if (busy) "Stop" else "Run", if (busy) R.drawable.ic_stop else R.drawable.ic_play, MenuItem.SHOW_AS_ACTION_ALWAYS)
        add(M_NEW, "New File", R.drawable.ic_add, MenuItem.SHOW_AS_ACTION_IF_ROOM)
        add(M_MORE, "More", R.drawable.ic_more_vert, MenuItem.SHOW_AS_ACTION_ALWAYS)   // opens the scrollable menu (showMoreMenu)
        // show the icons next to the overflow items
        (m as? androidx.appcompat.view.menu.MenuBuilder)?.setOptionalIconsVisible(true)
    }

    private fun onMenu(id: Int): Boolean {
        when (id) {
            M_RUN -> if (busy) stopRun() else perform(Act.RUN)
            M_SAVE -> perform(Act.SAVE); M_SAVEAS -> perform(Act.SAVE_AS); M_NEW -> perform(Act.NEW); M_OPEN -> perform(Act.OPEN)
            M_PROJECT -> projectMenu(); M_RECENT -> recentDialog()
            M_MORE -> showMoreMenu()
            M_SPLIT -> {
                val on = !Prefs.bool("splitDefault", false); Prefs.set("splitDefault", on)
                if (!on && !busy) closeWebOutput()   // a page / JS console of Script view must not stay behind on the full output page
                buildMenu(); applyLayout()
                toast(if (on) "Script view on - press Run to see the output above your code" else "Script view off")
            }
            M_TERM -> showTerminal(!termVisible); M_DEBUG -> perform(Act.DEBUG); M_ENTRY -> runEntry()
            M_FIND -> perform(Act.FIND); M_REPLACE -> perform(Act.REPLACE); M_GOTO -> perform(Act.GOTO); M_FORMAT -> perform(Act.FORMAT)
            M_REPORT -> Report.send(this); M_FOLD -> editor.cmd("foldAll"); M_UNDO -> perform(Act.UNDO); M_REDO -> perform(Act.REDO)
            M_EXPORT_FILE -> exportCurrent(); M_PALETTE -> perform(Act.PALETTE); M_COLOR -> colorPickerDialog()
            M_PKGS -> startActivity(Intent(this, PackagesActivity::class.java).putExtra("project", ws.project(curProject).absolutePath))
            M_PSEARCH -> ProjectSearch.show(this, ws.project(curProject)) { f, line -> openFileTab(f, line) }
            M_SNIPPET -> current?.let { t -> Snippets.show(this, Lang.of(t.name)) { editor.insert(it); editor.focus() } } ?: toast("Open a file first")
            M_SHORTCUTS -> startActivity(Intent(this, ShortcutsActivity::class.java))
            M_SETTINGS -> startActivity(Intent(this, SettingsActivity::class.java))
        }
        return true
    }

    /** The 3-dot menu: a rounded list without an outline that scrolls when it is taller than about five rows. */
    private fun showMoreMenu() {
        val rows = listOf(
            Triple(R.drawable.ic_search, "Search", M_FIND), Triple(R.drawable.ic_goto, "Go to line", M_GOTO),
            Triple(R.drawable.ic_undo, "Undo", M_UNDO), Triple(R.drawable.ic_redo, "Redo", M_REDO),
            Triple(R.drawable.ic_m_color, "Color Picker", M_COLOR), Triple(R.drawable.ic_search, "Search in project", M_PSEARCH), Triple(R.drawable.ic_m_file, "Snippets", M_SNIPPET),
            Triple(R.drawable.ic_m_bug, "Run & Debug", M_DEBUG), Triple(R.drawable.ic_terminal, "Script view", M_SPLIT))
        val holder = arrayOfNulls<PopupWindow>(1)
        val col = linear(this)
        for ((icon, title, id) in rows) {
            val row = linear(this, false).apply {
                gravity = Gravity.CENTER_VERTICAL; pad(16, 0, 18, 0); isClickable = true
                setOnClickListener { holder[0]?.dismiss(); onMenu(id) }
            }
            row.addView(ImageView(this).apply { setImageResource(icon) }, lp(dp(22), dp(22)))
            row.addView(label(this, title, 15f).apply { pad(16, 0, 0, 0) }, lp(0, WRAP, 1f))
            if (id == M_SPLIT) row.addView(label(this, if (Prefs.bool("splitDefault", false)) "On" else "Off", 13f, R.color.accent).apply { setTypeface(typeface, Typeface.BOLD) })
            col.addView(row, lp(MATCH, dp(50)))
        }
        val sv = ScrollView(this).apply { isVerticalScrollBarEnabled = false; setPadding(0, dp(6), 0, dp(6)); clipToPadding = false; addView(col) }
        val h = minOf(dp(50) * rows.size, dp(235)) + dp(12)
        // arrows at the top / bottom edge tell you that there is more to scroll to
        val box = FrameLayout(this)
        box.addView(sv, FrameLayout.LayoutParams(MATCH, MATCH))
        fun hint(top: Boolean) = TextView(this).apply {
            text = if (top) "▲" else "▼"; textSize = 9f; gravity = if (top) Gravity.TOP or Gravity.CENTER_HORIZONTAL else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            setTextColor(color(R.color.accent)); visibility = View.GONE
            background = GradientDrawable(if (top) GradientDrawable.Orientation.TOP_BOTTOM else GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(color(R.color.bg_secondary), Color.TRANSPARENT))
        }
        val up = hint(true); val down = hint(false)
        box.addView(up, FrameLayout.LayoutParams(MATCH, dp(24), Gravity.TOP)); box.addView(down, FrameLayout.LayoutParams(MATCH, dp(24), Gravity.BOTTOM))
        fun refreshHints() {
            val c = sv.getChildAt(0) ?: return
            up.visibility = if (sv.scrollY > 2) View.VISIBLE else View.GONE
            down.visibility = if (sv.scrollY + sv.height < c.height + sv.paddingTop + sv.paddingBottom - 2) View.VISIBLE else View.GONE
        }
        sv.setOnScrollChangeListener { _, _, _, _, _ -> refreshHints() }
        sv.post { refreshHints() }
        val pw = PopupWindow(box, dp(230), h, true).apply {
            setBackgroundDrawable(GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(color(R.color.bg_secondary)) })
            elevation = dp(10).toFloat()
        }
        holder[0] = pw
        pw.showAsDropDown(toolbar, -dp(8), -dp(8), Gravity.END)
    }

    private fun perform(a: Act): Boolean {
        when (a) {
            Act.RUN -> if (busy) toast("Already running - stop it first") else runCurrent(false)
            Act.DEBUG -> if (busy) toast("Already running - stop it first") else runCurrent(true)
            Act.SAVE -> current?.let { saveTab(it, manual = true) } ?: toast("No file open")
            Act.SAVE_AS -> current?.let { saveAs(it) }
            Act.NEW -> newFileIn(ws.project(curProject))
            Act.OPEN -> { pendingOpen = { openUri(it) }; openDoc.launch(arrayOf("*/*")) }
            Act.CLOSE_TAB -> current?.let { closeTab(it) }
            Act.REOPEN -> reopenClosed()
            Act.UNDO -> editor.cmd("undo"); Act.REDO -> editor.cmd("redo"); Act.SELECT_ALL -> editor.cmd("selectAll")
            Act.COPY -> editor.selection { if (it.isNotEmpty()) copyToClip(it) }
            Act.CUT -> editor.selection { if (it.isNotEmpty()) { copyToClip(it); editor.cmd("deleteSel") } }
            Act.PASTE -> pasteFromClip()
            Act.FIND -> editor.cmd("find"); Act.REPLACE -> editor.cmd("replace"); Act.GOTO -> editor.cmd("goto"); Act.COMMENT -> editor.cmd("comment")
            Act.FONT_INC -> { Prefs.set("fontSize", minOf(Prefs.int("fontSize", 14) + 1, 40)); editor.applyConfig() }
            Act.FONT_DEC -> { Prefs.set("fontSize", maxOf(Prefs.int("fontSize", 14) - 1, 6)); editor.applyConfig() }
            Act.PALETTE -> showPalette(); Act.BREAKPOINT -> editor.cmd("toggleBp"); Act.CLOSE_POPUP -> closePanel()
            Act.FORMAT -> formatCurrent()
            Act.COLOR -> colorPickerDialog()
        }
        return true
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN && (e.keyCode == KeyEvent.KEYCODE_DPAD_UP || e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) && drawer.isDrawerOpen(GravityCompat.START)) {
            val pane = drawer.getChildAt(1)
            if (!pane.hasFocus()) {
                dropEditorFocus()
                pane.getFocusables(View.FOCUS_DOWN).firstOrNull { it.isShown && it !== pane }?.let { it.requestFocus(); return true }
            }
        }
        if (::editor.isInitialized && e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0 && Prefs.bool("hwShortcuts", true)) {
            val combo = Shortcuts.fromEvent(e)
            val act = combo?.let { Shortcuts.find(it) }
            if (act != null) {
                val inText = currentFocus is EditText
                val editing = act in listOf(Act.UNDO, Act.REDO, Act.COPY, Act.CUT, Act.PASTE, Act.SELECT_ALL, Act.COMMENT, Act.FIND, Act.REPLACE, Act.GOTO, Act.BREAKPOINT, Act.FORMAT, Act.COLOR)
                if (act == Act.CLOSE_POPUP) { if (currentFocus === webView) return super.dispatchKeyEvent(e); closePanel(); return true }
                if (!(inText && editing)) { perform(act); return true }
            }
        }
        return super.dispatchKeyEvent(e)
    }

    override fun onEscape() = closePanel()
    private fun closePanel() {
        when {
            drawer.isDrawerOpen(GravityCompat.START) -> drawer.closeDrawers()
            termVisible && !busy -> showTerminal(false)
            else -> editor.focus()
        }
    }

    // ------------------------------------------------------------------------------------------ hardware keyboard status
    private fun hwKeyboard(): Boolean = InputDevice.getDeviceIds().any {
        val d = InputDevice.getDevice(it)
        d != null && !d.isVirtual && (d.sources and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD && d.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
    }
    override fun onInputDeviceAdded(id: Int) = updateStatus()
    override fun onInputDeviceRemoved(id: Int) = updateStatus()
    override fun onInputDeviceChanged(id: Int) = updateStatus()

    private fun updateStatus() {
        if (!::status.isInitialized) return
        val t = current
        val sb = android.text.SpannableStringBuilder()
        val grey = color(R.color.text_secondary)
        fun sep() { if (sb.isNotEmpty()) { val st = sb.length; sb.append("   ·   "); sb.setSpan(android.text.style.ForegroundColorSpan(color(R.color.border)), st, sb.length, 0) } }
        fun add(text: String, c: Int, bold: Boolean = false) {
            val st = sb.length; sb.append(text); sb.setSpan(android.text.style.ForegroundColorSpan(c), st, sb.length, 0)
            if (bold) sb.setSpan(android.text.style.StyleSpan(Typeface.BOLD), st, sb.length, 0)
        }
        if (t != null) {
            add(Lang.of(t.name).label, color(R.color.accent), true)
            sep(); add("Line ${t.line}, Col ${t.col}", grey); sep()
            when {
                t.conflict -> add("⚠ Changed on disk", Color.parseColor("#FF7B72"))
                t.dirty -> add("● Unsaved", Color.parseColor("#FFB347"))
                else -> add("✓ Saved", Color.parseColor("#3DDC84"))
            }
        }
        if (runStatus.isNotEmpty()) {
            sep()
            val ok = runStatus == "Exit code 0"; val failed = runStatus.startsWith("Exit code") && !ok
            add(if (ok) "Last run: OK" else if (failed) "Last run failed (code " + runStatus.removePrefix("Exit code").trim() + ") - see the output" else runStatus,
                Color.parseColor(if (ok) "#3DDC84" else if (failed) "#FF7B72" else "#FFB347"))
        }
        if (hwKeyboard()) { sep(); add("⌨ External keyboard", grey) }
        status.text = sb
    }

    // ------------------------------------------------------------------------------------------ layout / split view
    private fun currentRatio(): Float = (webView.layoutParams as LinearLayout.LayoutParams).weight
    private fun setRatio(r: Float) {
        (webView.layoutParams as LinearLayout.LayoutParams).weight = r
        (termPanel.layoutParams as LinearLayout.LayoutParams).weight = 1f - r
        body.requestLayout()
    }
    private fun showTerminal(v: Boolean) { termVisible = v; applyLayout() }
    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); applyLayout() }

    private fun applyLayout() {
        if (!::body.isInitialized) return
        val land = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        toolbar.layoutParams.height = dp(if (land) 44 else 52); tabScroll.layoutParams.height = dp(if (land) 32 else 38)
        toolbar.requestLayout(); tabScroll.requestLayout()
        if (::emptyView.isInitialized) emptyView.visibility = if (tabs.isEmpty() && !termVisible) View.VISIBLE else View.GONE
        val split = Prefs.bool("splitDefault", false) || debugRun
        val foreign = split && !busy && outputTabKey != null && current?.key != outputTabKey   // output belongs to another file
        val shown = termVisible && !foreign
        val page = termVisible && !split
        tabScroll.visibility = if (page) View.GONE else View.VISIBLE
        status.visibility = if (page) View.GONE else View.VISIBLE
        status.textSize = if (land) 10.5f else 11f; status.setPadding(dp(10), dp(if (land) 1 else 3), dp(10), dp(if (land) 1 else 3))
        if (::titleText.isInitialized) setTitleMode(page)
        buildExtraKeysVisibility()
        configureBody(if (shown && split) (if (land) "row" else "col") else "std")
        val r = Prefs.int("splitRatio2", 50) / 100f
        when {
            !shown -> { termPanel.visibility = View.GONE; divider.visibility = View.GONE; webView.visibility = View.VISIBLE; setRatio(1f) }
            split -> { termPanel.visibility = View.VISIBLE; divider.visibility = View.VISIBLE; webView.visibility = View.VISIBLE; setRatio(r) }
            else -> { webView.visibility = View.GONE; divider.visibility = View.GONE; termPanel.visibility = View.VISIBLE; (termPanel.layoutParams as LinearLayout.LayoutParams).weight = 1f }
        }
        body.requestLayout()
    }

    /** Script view: output above and code below (portrait), or code on the left and output on the right (landscape). */
    private fun configureBody(mode: String) {
        if (mode == bodyMode) return
        bodyMode = mode
        body.removeView(webView); body.removeView(divider); body.removeView(termPanel)
        val r = Prefs.int("splitRatio2", 50) / 100f
        when (mode) {
            "row" -> {
                body.orientation = LinearLayout.HORIZONTAL
                body.addView(webView, lp(0, MATCH, r)); body.addView(divider, lp(dp(12), MATCH)); body.addView(termPanel, lp(0, MATCH, 1f - r))
            }
            "col" -> {
                body.orientation = LinearLayout.VERTICAL
                body.addView(termPanel, lp(MATCH, 0, 1f - r)); body.addView(divider, lp(MATCH, dp(12))); body.addView(webView, lp(MATCH, 0, r))
            }
            else -> {
                body.orientation = LinearLayout.VERTICAL
                body.addView(webView, lp(MATCH, 0, 1f)); body.addView(divider, lp(MATCH, dp(12))); body.addView(termPanel, lp(MATCH, 0, 0.4f))
            }
        }
    }
    private fun updateHeader() {
        if (!::webHeader.isInitialized) return
        headerScroll.visibility = if (previewActive) View.GONE else View.VISIBLE
        webHeader.visibility = if (previewActive) View.VISIBLE else View.GONE
        webTitle.text = File(previewPane.fileName).name
        webSub.text = (if (webShown) "Preview · " else "Console · ") + (if (previewPane.desktop) "Desktop Mode" else "Default (Device)")
        webConsoleBtn.setTextColor(color(if (webShown) R.color.text else R.color.accent))
        webConsoleBtn.visibility = if (previewPane.isScript && !jsHasPage) View.GONE else View.VISIBLE   // a .js file has a page to switch to only if it drew something
    }
    private fun showOutputText() { webShown = false; previewActive = false; updateHeader() }
    /** Closes the page / JS console that Script view kept in the output panel (used when Script view is turned off). */
    private fun closeWebOutput() {
        if (!previewActive) return
        previewPane.stop(); paneLoaded = false
        showOutputText(); terminal.clear(); runStatus = ""
        showTerminal(false); setPanelMode("term")
    }
    private fun setPanelMode(m: String) {
        panelMode = m
        terminal.visibility = if (m == "term" && !webShown) View.VISIBLE else View.GONE
        previewPane.visibility = if (m == "term" && webShown) View.VISIBLE else if (m == "term" && previewActive) View.INVISIBLE else View.GONE   // hidden but alive, so a .js file keeps running behind its console
        debugPanel.visibility = if (m == "term") View.GONE else View.VISIBLE
        if (m != "term") debugPanel.setMode(m)
        panelTabs.forEach { (k, v) -> v.setTextColor(color(if (k == m) R.color.accent else R.color.text)) }
    }

    // ------------------------------------------------------------------------------------------ tabs
    private fun refreshTabs() {
        if (::explorerList.isInitialized) explorerList.adapter?.notifyDataSetChanged()
        tabsRow.removeAllViews()
        for (t in tabs) {
            val sel = t === current
            val box = linear(this, false).apply {
                gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(color(if (sel) R.color.bg_editor else R.color.bg_main)); pad(10, 0, 4, 0)
                setOnClickListener { switchTo(t) }
                setOnLongClickListener { PopupMenu(context, this).apply { menu.add("Close"); menu.add("Close others"); setOnMenuItemClickListener { mi -> if (mi.title == "Close") closeTab(t) else tabs.filter { it !== t }.forEach { closeTab(it) }; true } }.show(); true }
            }
            box.addView(label(this, (if (t.dirty) "● " else "") + t.name, 13f, if (sel) R.color.accent else R.color.text_secondary).apply { maxLines = 1; maxWidth = dp(170); ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
            box.addView(ImageView(this).apply { setImageResource(R.drawable.ic_close); scaleType = ImageView.ScaleType.CENTER; setColorFilter(color(R.color.text_secondary)); pad(6, 0, 6, 0); setOnClickListener { closeTab(t) } }, lp(dp(32), MATCH))
            tabsRow.addView(box, lp(WRAP, MATCH))
        }
        applyLayout()
    }

    private fun switchTo(t: Tab) {
        current = t; editor.switchTab(t.id); refreshTabs()
        markJsError()
        if (Prefs.bool("splitDefault", false) && !busy && outputTabKey != null) {   // Script view: do not show the output of another file
            if (outputTabKey != t.key) runStatus = ""
            applyLayout()
        }
        updateStatus()
        if (Prefs.bool("rememberBps", true)) editor.setBpsFor(t)
    }
    private fun EditorHost.setBpsFor(t: Tab) { /* breakpoints are restored when the tab is opened */ }

    private fun addTab(t: Tab, text: String) {
        tabs.add(t); current = t
        editor.openTab(t.id, text, t.line, t.col, t.large, t.bps, editorLang(t.name, text))
        refreshTabs(); updateStatus()
    }

    private fun bpKey(key: String) = "bp:$key"
    private fun loadBps(key: String): List<Int> = if (!Prefs.bool("rememberBps", true)) emptyList() else
        try { val a = JSONArray(Prefs.str(bpKey(key), "[]")); (0 until a.length()).map { a.getInt(it) } } catch (_: Exception) { emptyList() }

    private fun recoveryFile(key: String) = File(ws.recoveryDir, (key.hashCode().toLong() and 0xffffffffL).toString() + ".txt")
    private fun writeRecovery(t: Tab, text: String) { try { ws.atomicWrite(recoveryFile(t.key), text) } catch (_: Exception) { } }

    /** A script of the preview failed at a line of an open file: mark that line in the editor. */
    private fun markJsError() {
        val (f, line) = JsErrors.pending ?: return
        val t = tabs.firstOrNull { it.file?.absolutePath == f.absolutePath } ?: return
        if (current !== t) return    // marked when that file comes to the front
        editor.setErrorLine(line); JsErrors.pending = null
    }

    private fun openDoc(f: File) = startActivity(Intent(this, DocViewerActivity::class.java).putExtra("path", f.absolutePath))

    fun openFileTab(f: File, line: Int = 1, col: Int = 1): Tab? {
        if (f.isFile && f.extension.lowercase() in setOf("pdf", "xlsx", "db", "sqlite", "sqlite3")) { openDoc(f); return null }   // not text: show it in the viewer
        tabs.firstOrNull { it.file?.absolutePath == f.absolutePath }?.let { switchTo(it); if (line > 1) editor.gotoLine(line, col); return it }
        if (f.name.startsWith(".hub-run-")) { toast("This is a temporary file CodeHub makes to run a .hub file - open the .hub file instead"); return null }
        if (!f.isFile) return null
        if (f.length() > 50_000_000) { toast("File is larger than 50 MB - not opened"); return null }
        val bytes = try { f.readBytes() } catch (e: Exception) { toast("Cannot open: ${e.message}"); return null }
        if (bytes.take(8192).any { it == 0.toByte() }) { toast("${f.name} looks like a binary file"); return null }
        var text = try { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString() }
            catch (_: java.nio.charset.CharacterCodingException) { toast("${f.name} is not UTF-8 text - not opened, so it cannot be damaged"); return null }
        val t = Tab("t" + System.nanoTime(), f.name, f, null)
        t.stamp = f.lastModified(); t.large = f.length() > 1_000_000; t.line = line; t.col = col; t.bps = loadBps(t.key)
        val rec = recoveryFile(t.key)
        if (rec.exists()) { val r = rec.readText(); if (r != text) { text = r; t.dirty = true; toast("Recovered unsaved changes in ${f.name}") } else rec.delete() }
        if (t.large) toast("Large file: lightweight editor mode")
        addTab(t, text)
        recordRecent(t)
        return t
    }

    /** A file sent to CodeHub from another app (Telegram, WhatsApp, Files ...) cannot be saved back to that app.
     *  So it is copied into the project "Imported" and opened from there: a normal file that auto-saves and stays. */
    private fun importShared(u: Uri) {
        try {
            val size = FileIo.size(this, null, u)
            if (size > 50_000_000) { toast("File is larger than 50 MB - not opened"); return }
            val bytes = contentResolver.openInputStream(u)?.use { it.readBytes() } ?: run { toast("Cannot read the shared file"); return }
            if (bytes.take(8192).any { it == 0.toByte() }) { toast("This looks like a binary file"); return }
            var name = ws.safeName(FileIo.name(this, u))
            if (!name.contains('.')) {
                val ext = when (contentResolver.getType(u)) { "text/html" -> "html"; "text/css" -> "css"; "text/javascript", "application/javascript" -> "js"; "application/json" -> "json"; "text/x-python", "text/x-script.python" -> "py"; "text/markdown" -> "md"; else -> "txt" }
                name = "$name.$ext"
            }
            val dir = ws.project("Imported").apply { mkdirs() }
            var f = File(dir, name); var n = 2
            val base = name.substringBeforeLast('.', name); val ext = name.substringAfterLast('.', "")
            while (f.exists() && !f.readBytes().contentEquals(bytes)) { f = File(dir, base + " (" + n + ")" + (if (ext.isNotEmpty()) ".$ext" else "")); n++ }
            if (!f.exists()) f.writeBytes(bytes)
            if (curProject != "Imported") openProject("Imported")
            rebuildExplorer()
            openFileTab(f)
            toast("Saved in the project \"Imported\" - it saves automatically now")
        } catch (e: Exception) { toast("Cannot open shared content: ${e.message}") }
    }

    private fun openUri(u: Uri) {
        try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_: Exception) { }
        tabs.firstOrNull { it.uri == u }?.let { switchTo(it); return }
        try {
            val size = FileIo.size(this, null, u)
            if (size > 50_000_000) { toast("File is larger than 50 MB - not opened"); return }
            var text = FileIo.read(this, null, u)
            if (text.indexOf('\u0000') >= 0) { toast("This looks like a binary file"); return }
            val t = Tab("t" + System.nanoTime(), FileIo.name(this, u), null, u)
            t.stamp = FileIo.stamp(this, null, u); t.large = text.length > 1_000_000; t.bps = loadBps(t.key)
            val rec = recoveryFile(t.key)
            if (rec.exists()) { val r = rec.readText(); if (r != text) { text = r; t.dirty = true; toast("Recovered unsaved changes in ${t.name}") } else rec.delete() }
            addTab(t, text); recordRecent(t)
        } catch (e: Exception) { toast("Cannot open file: ${e.message}") }
    }

    private fun recordRecent(t: Tab) { Prefs.db().recent().put(RecentFile(t.key, t.name, System.currentTimeMillis())) }
    private fun recentDialog() {
        val list = Prefs.db().recent().list()
        if (list.isEmpty()) { toast("No recent files"); return }
        Dialogs.choose(this, "Recent files", list.map { it.name + "  —  " + (if (it.ref.startsWith("content:")) "device storage" else it.ref.substringAfter("/files/")) }) { i ->
            val r = list[i].ref
            if (r.startsWith("content:")) openUri(Uri.parse(r)) else { val f = File(r); if (f.exists()) openFileTab(f) else { toast("File no longer exists"); Prefs.db().recent().remove(r) } }
        }
    }

    private fun closeTab(t: Tab, force: Boolean = false) {
        if (t.dirty && !force) {
            AlertDialog.Builder(this).setTitle("Unsaved changes").setMessage("Save changes to ${t.name}?")
                .setPositiveButton("Save") { _, _ -> saveTab(t, manual = true) { ok -> if (ok) closeTab(t, true) } }
                .setNegativeButton("Discard") { _, _ -> recoveryFile(t.key).delete(); closeTab(t, true) }
                .setNeutralButton("Cancel", null).show(); return
        }
        val i = tabs.indexOf(t); tabs.remove(t); editor.closeTab(t.id); closedStack.add(t.key)
        if (current === t) { current = tabs.getOrNull(minOf(i, tabs.size - 1)); current?.let { editor.switchTab(it.id) } }
        refreshTabs(); updateStatus()
    }
    private fun reopenClosed() {
        val k = closedStack.removeLastOrNull() ?: run { toast("No closed tabs"); return }
        if (k.startsWith("content:")) openUri(Uri.parse(k)) else openFileTab(File(k))
    }

    // ------------------------------------------------------------------------------------------ saving / safety
    private fun saveTab(t: Tab, force: Boolean = false, manual: Boolean = false, done: (Boolean) -> Unit = {}) {
        if (t.file == null && t.uri == null) { saveAs(t); done(false); return }
        editor.getText(t.id) { text0 ->
            var text = text0
            if (Prefs.bool("formatOnSave", false) && t.name.endsWith(".py") && text.length < 300_000) {
                try {
                    val f = Python.getInstance().getModule("pycode_runner").callAttr("format_code", text).toString()
                    if (f != text) { text = f; editor.setText(t.id, f) }
                } catch (_: Throwable) { }
            }
            val st = FileIo.stamp(this, t.file, t.uri)
            if (!force && t.stamp != 0L && st != 0L && st != t.stamp) {
                AlertDialog.Builder(this).setTitle("File changed on disk").setMessage("${t.name} was modified outside CodeHub since you opened it. Overwrite it with your version?")
                    .setPositiveButton("Overwrite") { _, _ -> saveTab(t, true, manual, done) }
                    .setNegativeButton("Reload from disk") { _, _ -> reloadTab(t); done(false) }
                    .setNeutralButton("Cancel") { _, _ -> done(false) }.show()
                return@getText
            }
            try { writeTab(t, text, manual); if (Lang.of(t.name) == Lang.AUTO) editor.setLang(t.id, editorLang(t.name, text)); autoRefreshPreview(t); done(true) } catch (e: Exception) { toast("Save failed: ${e.message}"); done(false) }
        }
    }

    private fun writeTab(t: Tab, text: String, manual: Boolean) {
        val now = System.currentTimeMillis()
        val doBackup = manual && now - (lastBackup[t.key] ?: 0L) > 300_000
        val f = t.file; val u = t.uri
        if (f != null) { if (doBackup) ws.backup(f); ws.atomicWrite(f, text) }
        else if (u != null) {
            if (doBackup && Prefs.bool("backupOnOverwrite", true)) try { File(ws.backupDir, "$now-${t.name}").writeText(FileIo.read(this, null, u)) } catch (_: Exception) { }
            FileIo.writeUri(this, u, text)
        }
        if (doBackup) lastBackup[t.key] = now
        t.stamp = FileIo.stamp(this, t.file, t.uri); t.dirty = false; t.conflict = false
        editor.markClean(t.id); recoveryFile(t.key).delete(); refreshTabs(); updateStatus()
    }

    private fun reloadTab(t: Tab) {
        try { val text = FileIo.read(this, t.file, t.uri); editor.setText(t.id, text); t.stamp = FileIo.stamp(this, t.file, t.uri); t.dirty = false; t.conflict = false; recoveryFile(t.key).delete(); refreshTabs(); updateStatus() }
        catch (e: Exception) { toast("Reload failed: ${e.message}") }
    }

    private fun checkExternalChanges() {
        for (t in tabs) {
            val st = FileIo.stamp(this, t.file, t.uri)
            if (t.stamp != 0L && st != 0L && st != t.stamp) {
                if (!t.dirty) { reloadTab(t); toast("${t.name} changed on disk - reloaded") }
                else { t.conflict = true }
            }
        }
        refreshTabs()
    }

    private fun saveAs(t: Tab) {
        Dialogs.choose(this, "Save as", listOf("In current project ($curProject)", "Device storage (file picker)")) { i ->
            if (i == 0) NameDialog.newFile(this, "." + (Lang.extOf(t.name) ?: "py"), t.name.substringBeforeLast('.', t.name), "Save as") { n ->
                val f = File(ws.project(curProject), ws.safeName(n))
                if (f.exists()) Dialogs.confirm(this, "Replace file?", "${f.name} already exists. Existing content is backed up first.", "Replace") { finishSaveAs(t, f, null) } else finishSaveAs(t, f, null)
            } else { pendingCreate = { u -> finishSaveAs(t, null, u) }; createDoc.launch(t.name) }
        }
    }
    private fun finishSaveAs(t: Tab, f: File?, u: Uri?) {
        editor.getText(t.id) { text ->
            try {
                val old = t.file
                if (f != null) { if (f.exists()) ws.backup(f); ws.atomicWrite(f, text); t.file = f; t.uri = null; t.name = f.name }
                else if (u != null) { FileIo.writeUri(this, u, text); t.uri = u; t.file = null; t.name = FileIo.name(this, u) }
                if (old != null && old.parentFile?.absolutePath == ws.scratchDir.absolutePath && old != t.file) old.delete()
                editor.setLang(t.id, Lang.of(t.name).id)
                t.stamp = FileIo.stamp(this, t.file, t.uri); t.dirty = false; editor.markClean(t.id); recordRecent(t)
                rebuildExplorer(); refreshTabs(); updateStatus(); toast("Saved ${t.name}")
            } catch (e: Exception) { toast("Save failed: ${e.message}") }
        }
    }

    override fun onDirty(id: String, dirty: Boolean) { tabs.firstOrNull { it.id == id }?.let { it.dirty = dirty; refreshTabs(); updateStatus() } }
    override fun onCursor(id: String, line: Int, col: Int) { tabs.firstOrNull { it.id == id }?.let { it.line = line; it.col = col; if (it === current) updateStatus() } }
    override fun onReady() { }
    override fun onBreakpoints(id: String, lines: List<Int>) {
        val t = tabs.firstOrNull { it.id == id } ?: return
        t.bps = lines
        if (Prefs.bool("rememberBps", true)) Prefs.set(bpKey(t.key), JSONArray(lines).toString())
        if (exec.debugging) exec.setBreakpoints(allBps())
    }
    private fun allBps(): Map<String, List<Int>> = tabs.filter { it.file != null }.associate { it.file!!.absolutePath to it.bps }
    override fun onIdle(id: String) {
        val t = tabs.firstOrNull { it.id == id } ?: return
        editor.getText(id) { text ->
            writeRecovery(t, text)
            if (Prefs.bool("autosave", true) && !exec.running) {
                val st = FileIo.stamp(this, t.file, t.uri)
                if (t.stamp != 0L && st != 0L && st != t.stamp) { t.conflict = true; updateStatus(); return@getText }
                try { writeTab(t, text, false); autoRefreshPreview(t) } catch (_: Exception) { }
            }
        }
    }

    private fun confirmExit() {
        AlertDialog.Builder(this).setTitle("Unsaved changes").setMessage("Some files have unsaved changes (recovery copies are kept).")
            .setPositiveButton("Save all & exit") { _, _ -> saveAllDirty { finish() } }
            .setNegativeButton("Exit") { _, _ -> finish() }.setNeutralButton("Cancel", null).show()
    }
    private fun saveAllDirty(done: () -> Unit) {
        val list = tabs.filter { it.dirty && (it.file != null || it.uri != null) }
        fun step(i: Int) { if (i >= list.size) done() else saveTab(list[i], manual = false) { step(i + 1) } }
        step(0)
    }

    // ------------------------------------------------------------------------------------------ session
    private fun saveSession() {
        val a = JSONArray()
        tabs.forEach { t -> a.put(JSONObject().put("t", if (t.file != null) "f" else "u").put("p", t.key).put("line", t.line).put("col", t.col)) }
        Prefs.set("session", a.toString()); Prefs.set("sessionCur", current?.key ?: ""); Prefs.set("curProject", curProject)
    }
    private fun restoreSession() {
        val a = try { JSONArray(Prefs.str("session", "[]")) } catch (_: Exception) { JSONArray() }
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            if (o.getString("t") == "f") { val f = File(o.getString("p")); if (f.exists()) openFileTab(f, o.optInt("line", 1), o.optInt("col", 1)) }
            else try { openUri(Uri.parse(o.getString("p"))) } catch (_: Exception) { }
        }
        val cur = Prefs.str("sessionCur", "")
        tabs.firstOrNull { it.key == cur }?.let { switchTo(it) }
    }

    private fun handleIntent(i: Intent?) {
        i ?: return
        try {
            when (i.action) {
                Intent.ACTION_VIEW -> i.data?.let { importShared(it) }
                Intent.ACTION_SEND -> {
                    val stream: Uri? = if (android.os.Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
                    if (stream != null) importShared(stream)
                    else i.getStringExtra(Intent.EXTRA_TEXT)?.let { txt -> val f = ws.newScratch(); f.writeText(txt); openFileTab(f) }
                }
            }
        } catch (e: Exception) { toast("Cannot open shared content: ${e.message}") }
    }

    // ------------------------------------------------------------------------------------------ files / projects
    private val HTML_STARTER = listOf(
        "<!DOCTYPE html>", "<html lang=\"en\">", "<head>", "  <meta charset=\"UTF-8\">",
        "  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">", "  <title>Document</title>",
        "  <style>", "    ", "  </style>", "</head>", "<body>", "  ", "  <script>", "    ", "  </script>", "</body>", "</html>", "").joinToString("\n")

    private fun newFileIn(dir: File) {
        NameDialog.newFile(this, Prefs.str("lastExt", ".py")) { n ->
            val f = File(dir, ws.safeName(n))
            if (f.exists()) toast("${f.name} already exists") else try {
                val html = f.extension.lowercase() in setOf("html", "htm")
                f.parentFile?.mkdirs(); f.writeText(if (html) HTML_STARTER else ""); Prefs.set("lastExt", "." + f.extension.lowercase())
                rebuildExplorer(); if (html) openFileTab(f, 12, 3) else openFileTab(f)
            } catch (e: Exception) { toast("Cannot create: ${e.message}") }
        }
    }
    private fun newFolderIn(dir: File) = Dialogs.prompt(this, "New folder", "") { n -> File(dir, ws.safeName(n)).mkdirs(); expanded.add(dir.absolutePath); rebuildExplorer() }

    private fun rebuildExplorer() {
        val root = ws.project(curProject); val out = ArrayList<Node>()
        fun walk(d: File, depth: Int) {
            val kids = d.listFiles()?.filter { !it.name.endsWith(".pycode-tmp") && it.name != ".codehub" && !it.name.startsWith(".hub-run-") && !it.isLink() }?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: return
            for (k in kids) { out += Node(k, depth); if (k.isDirectory && k.absolutePath in expanded) walk(k, depth + 1) }
        }
        if (root.exists()) walk(root, 0)
        nodes = out; explorerList.adapter?.notifyDataSetChanged()
    }
    private fun toggleDir(d: File) { if (!expanded.remove(d.absolutePath)) expanded.add(d.absolutePath); rebuildExplorer() }

    private fun nodeMenu(anchor: View, f: File) {
        val menu = ArrayList<String>()
        if (f.isDirectory) { menu.add("New file here"); menu.add("New folder here") } else {
            val isEntry = f.relativeTo(ws.project(curProject)).path == ws.entryOf(curProject)
            menu.add(if (isEntry) "Remove project entry point" else "Set as project entry point")
        }
        menu.add("Rename"); if (f.isFile) menu.add("Rename with extension"); menu.add("Duplicate"); menu.add("Export"); menu.add("Delete")
        Dialogs.choose(this, f.name, menu) { k ->
            when (menu[k]) {
                "New file here" -> newFileIn(f); "New folder here" -> newFolderIn(f)
                "Set as project entry point" -> { ws.setEntry(curProject, f.relativeTo(ws.project(curProject)).path); rebuildExplorer(); toast("Entry point: ${f.name}") }
                "Remove project entry point" -> { ws.setEntry(curProject, ""); rebuildExplorer(); toast("Entry point removed") }
                "Rename" -> NameDialog.rename(this, f) { n -> renameNode(f, n) }
                "Rename with extension" -> NameDialog.renameFull(this, f) { n -> renameNode(f, n) }
                "Duplicate" -> try { val c = ws.uniqueSibling(f); f.copyNoLinks(c); rebuildExplorer() } catch (e: Exception) { toast("Duplicate failed: ${e.message}") }
                "Export" -> exportNode(f)
                "Delete" -> Dialogs.confirm(this, "Delete ${f.name}?", "A backup copy is kept in CodeHub's backup folder.", "Delete") { deleteNode(f) }
            }
        }
    }
    private fun renameNode(f: File, n: String) {
        val dst = File(f.parentFile, ws.safeName(n))
        if (dst.exists()) { toast("Name already exists"); return }
        val isDir = f.isDirectory                       // must be read before the rename
        val moved = tabs.filter { isInside(it.file, f) }
        if (f.renameTo(dst)) {
            moved.forEach { t ->
                val old = recoveryFile(t.key)
                val nf = if (isDir) File(dst, t.file!!.relativeTo(f).path) else dst
                t.file = nf; t.name = nf.name; editor.setLang(t.id, Lang.of(t.name).id)
                if (old.exists()) old.renameTo(recoveryFile(t.key))
            }
            refreshTabs(); rebuildExplorer()
        } else toast("Rename failed")
    }
    /** The file itself or something inside the folder - "a.js" must not match "a.json". */
    private fun isInside(x: File?, root: File) = x != null && (x.absolutePath == root.absolutePath || x.absolutePath.startsWith(root.absolutePath + File.separator))

    private fun deleteNode(f: File) {
        ws.backup(f); tabs.filter { isInside(it.file, f) }.forEach { recoveryFile(it.key).delete(); closeTab(it, true) }
        f.deleteNoLinks(); rebuildExplorer()
    }
    private fun exportNode(f: File) {
        pendingCreate = { u ->
            try {
                contentResolver.openOutputStream(u, "wt")?.use { o -> if (f.isDirectory) ws.zipDir(f, o) else f.inputStream().use { it.copyTo(o) } }
                toast("Exported ${f.name}")
            } catch (e: Exception) { toast("Export failed: ${e.message}") }
        }
        createDoc.launch(if (f.isDirectory) f.name + ".zip" else f.name)
    }
    private fun exportCurrent() {
        val t = current ?: return
        editor.getText(t.id) { text -> pendingCreate = { u -> try { FileIo.writeUri(this, u, text); toast("Exported ${t.name}") } catch (e: Exception) { toast("Export failed: ${e.message}") } }; createDoc.launch(t.name) }
    }

    private fun projectMenu() {
        val items = listOf("Switch project…", "New project…", "Rename project…", "Delete project…", "Set entry point…", "Install requirements.txt",
            "Open folder (import copy)…", "Import project ZIP…", "Export project as ZIP")
        Dialogs.choose(this, "Project: $curProject", items) { i ->
            when (i) {
                0 -> { val n = ws.projectNames(); Dialogs.choose(this, "Open project", n) { k -> openProject(n[k]) } }
                1 -> Dialogs.choose(this, "Project type", listOf("Python", "Web (HTML + CSS + JavaScript)", "SQL (SQLite)")) { k ->
                    val tpl = listOf("python", "web", "sql")[k]
                    Dialogs.prompt(this, "New project", "MyProject") { n -> openProject(ws.createProject(n, tpl).name) }
                }
                2 -> Dialogs.prompt(this, "Rename project", curProject) { n -> saveAllDirty { if (ws.renameProject(curProject, n)) { tabs.toList().forEach { closeTab(it, true) }; openProject(ws.safeName(n)) } else toast("Rename failed") } }
                3 -> Dialogs.confirm(this, "Delete project $curProject?", "All files are removed; a ZIP backup is kept.", "Delete") {
                    tabs.toList().forEach { recoveryFile(it.key).delete(); closeTab(it, true) }; ws.deleteProject(curProject)
                    if (ws.projectNames().isEmpty()) ws.createProject("MyProject", "empty"); openProject(ws.projectNames().first())
                }
                4 -> { val files = ws.project(curProject).walkNoLinks().filter { it.isFile && !it.name.startsWith(".hub-run-") && Lang.of(it.name).let { l -> (l == Lang.PYTHON || l == Lang.HTML || l == Lang.JS || l == Lang.SQL || l.isNative) && !Lang.isHeader(it.name) } }.map { it.relativeTo(ws.project(curProject)).path }.toList()
                    if (files.isEmpty()) toast("No runnable files (.py, .html, .js, .sql, .c, .cpp)") else Dialogs.choose(this, "Entry point", files) { k -> ws.setEntry(curProject, files[k]); rebuildExplorer() } }
                5 -> installRequirements()
                6 -> openTree.launch(null)
                7 -> { pendingOpen = { u -> try { val d = contentResolver.openInputStream(u)!!.use { ws.importZip(it, FileIo.name(this, u)) }; openProject(d.name)
                    if (ws.lastImportWritten == 0) toast("This ZIP had no usable files, so the new project is empty" + (if (ws.lastImportSkipped > 0) " (${ws.lastImportSkipped} entries with unsafe paths were skipped)" else ""))
                    else if (ws.lastImportSkipped > 0) toast("${ws.lastImportSkipped} entries with unsafe paths were skipped") } catch (e: Exception) { toast("Import failed: ${e.message}") } }; openDoc.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }
                8 -> { pendingCreate = { u -> try { saveAllDirty { }; contentResolver.openOutputStream(u, "wt")?.use { ws.zipDir(ws.project(curProject), it) }; toast("Project exported") } catch (e: Exception) { toast("Export failed: ${e.message}") } }; createDoc.launch("$curProject.zip") }
            }
        }
    }
    private fun openProject(name: String) {
        curProject = name; Prefs.set("curProject", name); ws.touchProject(name); projectTitle.text = name; expanded.clear(); rebuildExplorer()
        val f = File(ws.project(name), ws.entryOf(name)); if (f.isFile) openFileTab(f)
    }
    private fun importTree(tree: Uri) {
        val root = DocumentFile.fromTreeUri(this, tree) ?: return
        Thread {
            try {
                val d = ws.createProject(root.name ?: "ImportedFolder"); d.deleteRecursively(); d.mkdirs()
                fun copy(src: DocumentFile, dst: File) {
                    for (c in src.listFiles()) {
                        val n = ws.safeName(c.name ?: continue)
                        if (c.isDirectory) copy(c, File(dst, n).apply { mkdirs() })
                        else contentResolver.openInputStream(c.uri)?.use { i -> File(dst, n).outputStream().use { o -> i.copyTo(o) } }
                    }
                }
                copy(root, d)
                runOnUiThread { openProject(d.name); toast("Folder copied into project ${d.name}") }
            } catch (e: Exception) { runOnUiThread { toast("Import failed: ${e.message}") } }
        }.start()
    }
    private fun installRequirements() {
        val f = File(ws.project(curProject), "requirements.txt")
        val reqs = if (f.exists()) f.readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() && !it.startsWith("-") } else emptyList()
        if (reqs.isEmpty()) { toast("requirements.txt is empty or missing"); return }
        Dialogs.runWithLog(this, "Installing requirements", { cb ->
            val sb = StringBuilder()
            for (r in reqs) { cb.log("== $r"); val res = Pkg.install(r, cb); sb.append("${if (res.getBoolean("ok")) "OK" else "FAILED"}: $r - ${res.getString("message")}\n") }
            sb.toString()
        })
    }
    private fun searchProjectDialog() = Dialogs.prompt(this, "Search in project", "", "text") { q ->
        if (q.isBlank()) return@prompt
        val root = ws.project(curProject)
        val hits = ws.searchProject(root, q)
        if (hits.isEmpty()) toast("No matches") else Dialogs.choose(this, "${hits.size} matches", hits.map { "${it.first.relativeTo(root).path}:${it.second}  ${it.third}" }) { i ->
            drawer.closeDrawers(); showLocation(hits[i].first.absolutePath, hits[i].second, 0)
        }
    }

    // ------------------------------------------------------------------------------------------ colour picker
    /** Opens the colour picker. If a colour (#hex, rgb(), hsl()) is selected in the code, it is loaded and replaced; otherwise the new colour is inserted at the cursor. */
    private fun colorPickerDialog() {
        editor.selection { sel ->
            val t = sel.trim()
            val c = if (t.isNotEmpty()) ColorPicker.parse(t, strict = true) else null
            ColorPicker.show(this, c, c != null) { text ->
                if (c == null && sel.isNotEmpty()) editor.cmd("right")   // selected code that is not a colour is kept: the colour goes after it
                editor.insert(text); editor.focus()
            }
        }
    }

    // ------------------------------------------------------------------------------------------ clipboard / formatting / palette
    private fun copyToClip(s: String) { (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("CodeHub", s)) }
    private fun pasteFromClip() {
        val s = (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
        if (s.isNotEmpty()) editor.insert(s)
    }
    private fun formatCurrent() {
        val t = current ?: return
        val lang = Lang.of(t.name)
        if (lang != Lang.PYTHON) {   // HTML, CSS, JavaScript, JSX, TypeScript and JSON: re-indent safely, or change nothing
            if (lang !in setOf(Lang.HTML, Lang.CSS, Lang.JS, Lang.JSX, Lang.TS, Lang.JSON)) { toast("Format works for Python, HTML, CSS, JavaScript and JSON files"); return }
            editor.getText(t.id) { text ->
                try {
                    val id = if (lang == Lang.JSX) "jsx" else lang.id
                    val f = Python.getInstance().getModule("codehub_format").callAttr("format_web", id, text).toString()
                    if (f != text) editor.setText(t.id, f); toast("Formatted")
                } catch (e: Throwable) { toast((e.message ?: "Format failed").lineSequence().last { it.isNotBlank() }.removePrefix("ValueError: ")) }
            }
            return
        }
        editor.getText(t.id) { text ->
            try { val f = Python.getInstance().getModule("pycode_runner").callAttr("format_code", text).toString(); if (f != text) editor.setText(t.id, f); toast("Formatted") }
            catch (e: Throwable) { toast("Format failed: ${e.message}") }
        }
    }
    private fun showPalette() {
        data class Cmd(val title: String, val hint: String, val run: () -> Unit)
        val cmds = ArrayList<Cmd>()
        Act.values().forEach { a -> if (a != Act.PALETTE) cmds += Cmd(a.title, Shortcuts.combo(a), { perform(a) }) }
        cmds += Cmd("Toggle Script View", "", { onMenu(M_SPLIT) }); cmds += Cmd("Toggle Terminal", "", { showTerminal(!termVisible) })
        cmds += Cmd("Run project entry point", "", { runEntry() }); cmds += Cmd("Clear Terminal", "", { terminal.clear() })
        cmds += Cmd("Stop execution", "", { stopRun() }); cmds += Cmd("Package Manager", "", { onMenu(M_PKGS) }); cmds += Cmd("Settings", "", { onMenu(M_SETTINGS) })
        cmds += Cmd("Snippets", "", { onMenu(M_SNIPPET) }); cmds += Cmd("Search in project", "", { onMenu(M_PSEARCH) })
        cmds += Cmd("Keyboard shortcuts", "", { onMenu(M_SHORTCUTS) }); cmds += Cmd("Recent files", "", { recentDialog() })
        val shown = ArrayList(cmds)
        val lv = ListView(this)
        val ad = ArrayAdapter(this, android.R.layout.simple_list_item_1, shown.map { it.title + (if (it.hint.isNotEmpty()) "   [${it.hint}]" else "") }.toMutableList())
        lv.adapter = ad
        val et = EditText(this).apply { hint = "Type a command…"; setSingleLine() }
        val box = linear(this).apply { pad(12, 8, 12, 0); addView(et); addView(lv, lp(MATCH, dp(320))) }
        val dlg = AlertDialog.Builder(this).setTitle("Command Palette").setView(box).create()
        et.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                shown.clear(); shown.addAll(cmds.filter { it.title.contains(s.toString(), true) })
                ad.clear(); ad.addAll(shown.map { it.title + (if (it.hint.isNotEmpty()) "   [${it.hint}]" else "") }); ad.notifyDataSetChanged()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        et.setOnEditorActionListener { _, _, _ -> if (shown.isNotEmpty()) { dlg.dismiss(); shown[0].run() }; true }
        lv.setOnItemClickListener { _, _, i, _ -> dlg.dismiss(); shown[i].run() }
        dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dlg.show()
    }

    // ------------------------------------------------------------------------------------------ run / debug
    private fun runEntry() {
        val f = File(ws.project(curProject), ws.entryOf(curProject))
        if (!f.isFile) { toast("Entry file not found - set one from the project menu"); return }
        saveAllDirty { dispatchRun(f, ws.project(curProject), ws.project(curProject), false, null) }
    }

    private fun runCurrent(debug: Boolean) {
        hubQueue.clear(); hubContinue = false
        val t = current ?: run { toast("Open a file first"); return }
        val lang = Lang.of(t.name)
        if (!lang.runnable) { toast("A ${lang.label} file cannot be run. Open a .py, .html, .js, .sql, .c or .cpp file."); return }
        if (debug && lang != Lang.PYTHON) { toast("Debugging works for Python files only"); return }
        if (lang.isNative && Lang.isHeader(t.name)) { toast("A header file cannot be run. Run the .c or .cpp file that includes it."); return }
        saveAllDirty {
            val f = t.file
            if (f != null) {
                val proj = ws.projectOf(f)
                val root = if (proj != null) ws.project(proj) else f.parentFile ?: ws.runDir
                val cwd = if (Prefs.str("cwdMode", "file") == "project") root else (f.parentFile ?: root)
                dispatchRun(f, cwd, root, debug, t)
            } else {
                val u = t.uri ?: return@saveAllDirty
                try {
                    val copy = File(ws.runDir, t.name); copy.writeText(FileIo.read(this, null, u))
                    runAlias = copy.absolutePath to t
                    dispatchRun(copy, ws.runDir, ws.runDir, debug, t)
                } catch (e: Exception) { toast("Cannot prepare file: ${e.message}") }
            }
        }
    }

    /** The file type decides how it runs: Python on the phone, web pages in a preview, SQL on the phone, JavaScript in a console page. */
    private fun dispatchRun(file: File, cwd: File, root: File, debug: Boolean, tab: Tab?) {
        outputTabKey = tab?.key
        JsErrors.pending = null; if (Lang.of(file.name) != Lang.PYTHON) editor.clearMarks()
        runRoot = root; runStart = System.currentTimeMillis()
        when (Lang.of(file.name)) {
            Lang.PYTHON -> launchRun(file, cwd, root, debug, tab)
            Lang.HTML -> openPreview(root, file)
            Lang.CSS -> { val h = pageUsing(root, file) ?: indexHtml(root); if (h == null) toast("Create an HTML page that links this stylesheet, then run the page") else openPreview(root, h) }
            Lang.JS -> openPreview(root, pageUsing(root, file) ?: file)   // a page that loads it, or a blank page with a console
            Lang.JSX -> openPreview(root, file)
            Lang.SQL -> runSql(file, root)
            Lang.AUTO -> runAuto(file, cwd, root, debug, tab)
            Lang.C, Lang.CPP, Lang.TS, Lang.LUA, Lang.PHP -> launchNative(file, cwd, Lang.of(file.name), tab)
            else -> toast("Nothing to run")
        }
    }

    /** Language name for the editor. ".hub" files get the colours of what they contain, but never suggestions. */
    private fun editorLang(name: String, text: String): String {
        val l = Lang.of(name)
        return if (l == Lang.AUTO) (if (Hub.hasBlocks(text)) "auto:html" else "auto:" + Lang.detect(text).id) else l.id
    }

    /** ".hub" (any language): find out what the code is, then run it that way (page, script, SQL or Python). */
    private fun runAuto(file: File, cwd: File, root: File, debug: Boolean, tab: Tab?) {
        if (debug) { toast("Debugging works for .py files only"); return }
        val text = try { file.readText() } catch (e: Exception) { toast("Cannot read the file: ${e.message}"); return }
        val blocks = Hub.parse(text)
        if (blocks.isNotEmpty()) { runHub(file, cwd, root, tab, blocks); return }
        val lang = Lang.detect(text)
        if (lang == Lang.CSS) { toast("This is only CSS. Write some HTML too, then run again."); return }
        val ext = when (lang) { Lang.HTML -> "html"; Lang.JS -> "js"; Lang.SQL -> "sql"; else -> "py" }
        val tmp = File(file.parentFile, ".hub-run-" + file.nameWithoutExtension + "." + ext)
        try { tmp.writeText(text) } catch (e: Exception) { toast("Cannot prepare the run: ${e.message}"); return }
        toast("Running as ${lang.label}")
        dispatchRun(tmp, cwd, root, false, tab)
    }

    /** ".hub" with tags: every part runs in its own language, one after the other; the web parts become one page at the end. */
    private fun runHub(file: File, cwd: File, root: File, tab: Tab?, blocks: List<Hub.Block>) {
        val steps = Hub.plan(blocks)
        if (steps.isEmpty()) { toast("Nothing to run - put code inside a tag, for example <python> ... </python>"); return }
        hubQueue.clear(); hubContinue = false
        val dir = file.parentFile ?: root
        val base = ".hub-run-" + file.nameWithoutExtension
        steps.forEach { st ->
            hubQueue.add {
                val tmp = File(dir, "$base-${st.lang}.${Hub.ext(st.lang)}")
                if (st.lang != "page" && st.lang != "js") hubTemps += tmp
                try { tmp.writeText(st.text) } catch (e: Exception) { toast("Cannot prepare the run: ${e.message}"); hubQueue.clear(); return@add }
                val head = if (steps.size > 1 && st.lang != "page") "── ${Hub.label(st.lang)} ──\n" else ""
                val first = !hubContinue
                if (!first && head.isNotEmpty()) terminal.append("\n$head", TerminalView.INFO)
                dispatchRun(tmp, cwd, root, false, tab)
                if (first && head.isNotEmpty()) terminal.append(head, TerminalView.INFO)
            }
        }
        hubNext()
    }
    private fun hubFail() { hubQueue.clear(); hubContinue = false; hubTemps.forEach { it.delete() }; hubTemps.clear() }
    private fun hubNext() {
        val n = hubQueue.pollFirst() ?: run { hubContinue = false; hubTemps.forEach { it.delete() }; hubTemps.clear(); return }
        n(); hubContinue = true
    }

    private fun openPreview(root: File, page: File) {
        val rel = page.relativeTo(root).path.replace(File.separatorChar, '/')
        if (!Prefs.bool("splitDefault", false)) {   // normal run: the page opens on its own screen
            startActivity(Intent(this, PreviewActivity::class.java).putExtra("root", root.absolutePath).putExtra("file", rel))
            return
        }
        // Script view: the page lives in the output panel, shrunk so the whole design is visible
        lastRun = { openPreview(root, page) }
        debugRun = false
        listOf("term", "vars", "stack", "watch").forEach { panelTabs[it]?.visibility = View.GONE }
        val isScript = rel.substringAfterLast('.', "").lowercase() in setOf("js", "mjs", "cjs")
        if (Prefs.bool("clearOnRun", true) && !hubContinue) terminal.clear()
        jsHasPage = false
        paneLoaded = true; previewActive = true; webShown = !isScript   // a .js file has no page of its own: show its console first
        previewPane.load(root, rel)
        updateHeader()
        showTerminal(true); setPanelMode("term")
        runStatus = if (isScript) "Console" else "Preview"; updateStatus()
    }
    private fun indexHtml(root: File): File? = File(root, "index.html").takeIf { it.isFile }
        ?: root.walkTopDown().onEnter { it.name != "node_modules" && it.name != ".codehub" && !it.isLink() }.firstOrNull { it.isFile && Lang.of(it.name) == Lang.HTML }

    /** An HTML page of the project that links/loads [target] with <script src> or <link href>. */
    private fun pageUsing(root: File, target: File): File? {
        val re = Regex("""(?:src|href)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val tc = try { target.canonicalPath } catch (_: Exception) { target.absolutePath }
        return root.walkTopDown().onEnter { it.name != "node_modules" && it.name != ".codehub" && !it.isLink() }
            .filter { it.isFile && Lang.of(it.name) == Lang.HTML }.take(200).firstOrNull { h ->
                val txt = try { h.readText() } catch (_: Exception) { return@firstOrNull false }
                re.findAll(txt).any { m ->
                    val ref = m.groupValues[1].substringBefore('?').substringBefore('#')
                    !ref.startsWith("http") && !ref.startsWith("//") && (try { File(h.parentFile, ref).canonicalPath } catch (_: Exception) { "" }) == tc
                }
            }
    }

    private fun runSql(file: File, root: File) {
        launchRemote({ runSql(file, root) }) { emit, cols ->
            val db = if (Prefs.bool("sqlPersist", false)) File(root, ".codehub/database.db").also { it.parentFile?.mkdirs() }.absolutePath else ""
            val outDir = File(cacheDir, "sqlres").absolutePath
            val res = org.json.JSONObject(com.chaquo.python.Python.getInstance().getModule("codehub_sql").callAttr("run", file.readText(), db, cols, outDir).toString())
            emit(if (res.getInt("code") == 0) TerminalView.STDOUT else TerminalView.STDERR, res.getString("out"))
            val page = res.optString("page")
            if (page.isNotEmpty() && Prefs.bool("sqlTable", true)) runOnUiThread { showSqlTable(File(page).parentFile!!) }
            res.getInt("code")
        }
    }

    /** The result of a SELECT as a real table (with Share as CSV in the three-dot menu). */
    private fun showSqlTable(dir: File) {
        if (!Prefs.bool("splitDefault", false)) { startActivity(Intent(this, PreviewActivity::class.java).putExtra("result", dir.absolutePath)); return }
        previewPane.visibility = View.VISIBLE
        previewPane.loadResult(dir)
        paneLoaded = true; previewActive = true; webShown = true; jsHasPage = false
        showTerminal(true); setPanelMode("term"); updateHeader()
    }

    /** Runs [work] on a background thread and shows its output on the run page (used for SQL). */
    private fun launchRemote(rerun: () -> Unit, work: (emit: (String, String) -> Unit, cols: Int) -> Int) {
        lastRun = { if (!busy) rerun() }
        debugRun = false
        listOf("term", "vars", "stack", "watch").forEach { panelTabs[it]?.visibility = View.GONE }
        showOutputText(); showTerminal(true); setPanelMode("term")
        if (Prefs.bool("clearOnRun", true) && !hubContinue) terminal.clear()
        editor.clearMarks(); debugBar.visibility = View.GONE
        remoteRunning = true; runStatus = "Running…"; buildMenu(); updateStatus()
        val started = System.currentTimeMillis()
        val cols = terminal.columns()   // how many monospace characters fit on one terminal line
        Thread {
            var code = 1
            try { code = work({ kind, text -> runOnUiThread { terminal.append(text, kind) } }, cols) }
            catch (t: Throwable) { runOnUiThread { terminal.append((t.message ?: t.toString()) + "\n", TerminalView.STDERR) } }
            runOnUiThread {
                remoteRunning = false
                val secs = "%.2f".format((System.currentTimeMillis() - started) / 1000.0)
                terminal.append("\n[Process finished with exit code $code in $secs s]\n", if (code == 0) TerminalView.INFO else TerminalView.STDERR)
                runStatus = "Exit code $code"; buildMenu(); updateStatus()
                if (code == 0) hubNext() else hubFail()
            }
        }.start()
    }

    private fun launchRun(file: File, cwd: File, root: File, debug: Boolean, tab: Tab?) {
        lastRun = { if (!busy) launchRun(file, cwd, root, debug, tab) }
        debugRun = debug
        listOf("term", "vars", "stack", "watch").forEach { panelTabs[it]?.visibility = if (debug) View.VISIBLE else View.GONE }
        serverShown = false
        showOutputText(); showTerminal(true); setPanelMode("term"); firstPause = true
        if (Prefs.bool("clearOnRun", true) && !hubContinue) terminal.clear()
        if (debug) terminal.append("[debug mode - tracing enabled, may be slower]\n", TerminalView.INFO)
        editor.clearMarks(); editor.setReadOnly(true)
        debugPanel.clear(); debugBar.visibility = if (debug) View.VISIBLE else View.GONE
        runStatus = if (debug) "Debugging…" else "Running…"; buildMenu(); updateStatus()
        tab?.let { runStampMap[it.key] = FileIo.stamp(this, it.file, it.uri) }
        exec.start(file, cwd, root, debug, if (debug) allBps() else emptyMap())
    }
    private val runStampMap = HashMap<String, Long>()
    private var debugRun = false

    /** C / C++: needs a compiler pack from Packages. Without one, offer to open Packages. */
    private fun launchNative(file: File, cwd: File, lang: Lang, tab: Tab?) {
        if (Lang.isHeader(file.name)) { toast("A header file cannot be run. Run the .c or .cpp file that includes it."); return }
        if (NativePacks.compilerFor(this, lang) == null) {
            Dialogs.confirm(this, "${lang.label} is not installed", "It is not part of the app, to keep the app small. Download it once from Packages (Languages), then run again.", "Open Packages") {
                startActivity(Intent(this, PackagesActivity::class.java).putExtra("project", ws.project(curProject).absolutePath))
            }
            return
        }
        lastRun = { if (!busy) launchNative(file, cwd, lang, tab) }
        debugRun = false
        listOf("term", "vars", "stack", "watch").forEach { panelTabs[it]?.visibility = View.GONE }
        showOutputText(); showTerminal(true); setPanelMode("term"); firstPause = true
        if (Prefs.bool("clearOnRun", true) && !hubContinue) terminal.clear()
        editor.clearMarks(); editor.setReadOnly(true)
        debugPanel.clear(); debugBar.visibility = View.GONE
        runStatus = "Running…"; buildMenu(); updateStatus()
        tab?.let { runStampMap[it.key] = FileIo.stamp(this, it.file, it.uri) }
        exec.startNative(applicationContext, file, cwd, lang)
    }

    private fun stopRun() {
        hubQueue.clear()
        if (remoteRunning) { toast("Finishing…"); return }
        if (!exec.running) { toast("Nothing is running"); return }
        runStatus = "Stopping…"; updateStatus(); exec.stop()
    }
    override fun onStopStuck() {
        AlertDialog.Builder(this).setTitle("Program is not stopping").setMessage("It may be blocked in native code. Force stop restarts CodeHub (unsaved text is recovered next launch).")
            .setPositiveButton("Force stop") { _, _ ->
                saveSession()
                packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)) }
                android.os.Process.killProcess(android.os.Process.myPid())
            }.setNegativeButton("Keep waiting", null).show()
    }

    private val rxAccessLog = Regex("""^\S+ - - \[[^\]]*\] ".*""")
    private val rxInfoLine = Regex("""^(INFO|DEBUG)[: ]""")
    private val rxWarnLine = Regex("""^(WARNING|WARN)[: ]|^\w*Warning: """)
    /** stderr is not always an error: server logs are grey and warnings yellow, only the rest stays red. */
    private fun errKind(line: String): String = when {
        rxAccessLog.containsMatchIn(line) || line.startsWith(" * ") || line.startsWith("Press CTRL+C") || rxInfoLine.containsMatchIn(line) -> TerminalView.INFO
        line.startsWith("WARNING: This is a development server") || rxWarnLine.containsMatchIn(line) -> "warn"
        else -> TerminalView.STDERR
    }

    override fun onOut(kind: String, text: String) {
        if (kind != TerminalView.STDERR) terminal.append(text, kind)
        else {
            var i = 0
            while (i < text.length) {
                val nl = text.indexOf('\n', i); val j = if (nl < 0) text.length else nl + 1
                val line = text.substring(i, j); i = j
                val k = when {
                    line.isBlank() -> lastErrKind
                    line[0].isWhitespace() && lastErrKind != TerminalView.STDERR -> lastErrKind   // the indented code line under a warning
                    else -> errKind(line)
                }
                terminal.append(line, k)
                if (!line.isBlank()) lastErrKind = k
            }
        }
        PreviewActivity.current?.get()?.appendServerLog(kind, text)
    }

    /** A run made PDF or Excel files: show them (one opens at once, several are offered in a list). */
    private fun offerCreatedDocs() {
        if (!Prefs.bool("openDocs", true)) return
        val root = runRoot ?: return
        val skip = setOf("pypackages", "node_modules", "__pycache__", "build")
        val found = ArrayList<File>()
        fun walk(d: File, depth: Int) {
            d.listFiles()?.forEach { c ->
                if (c.isLink()) return@forEach
                if (c.isDirectory) { if (depth < 2 && c.name !in skip && !c.name.startsWith(".")) walk(c, depth + 1) }
                else if (c.extension.lowercase() in setOf("pdf", "xlsx") && c.length() > 0 && c.lastModified() >= runStart - 1000) found.add(c)
            }
        }
        walk(root, 0)
        when {
            found.isEmpty() -> {}
            found.size == 1 -> openDoc(found[0])
            else -> AlertDialog.Builder(this).setTitle("Files made by this run")
                .setItems(found.map { it.relativeTo(root).path }.toTypedArray()) { _, i -> openDoc(found[i]) }.setNegativeButton("Close", null).show()
        }
    }

    /** Script view: when a web file of the shown page is saved, the preview reloads by itself. */
    private fun autoRefreshPreview(t: Tab) {
        if (!Prefs.bool("autoRefresh", true) || !previewActive || !previewPane.showsFile) return
        val f = t.file ?: return
        if (f.extension.lowercase() !in setOf("html", "htm", "css", "js", "mjs", "cjs", "json", "svg")) return
        if (!f.absolutePath.startsWith(previewPane.rootDir.absolutePath)) return
        refreshTask?.let { terminal.removeCallbacks(it) }
        val task = Runnable { if (previewActive && previewPane.showsFile) { if (Prefs.bool("clearOnRun", true)) terminal.clear(); previewPane.reload() } }
        refreshTask = task
        terminal.postDelayed(task, 500)
    }

    /** The program started a web server (Flask, http.server ...): open it, like an HTML file. */
    override fun onServer(host: String, port: Int) {
        if (serverShown) return
        serverShown = true
        val url = "http://" + (if (host == "::1") "[::1]" else "127.0.0.1") + ":" + port + "/"
        if (!Prefs.bool("splitDefault", false)) { startActivity(android.content.Intent(this, PreviewActivity::class.java).putExtra("url", url)); return }
        previewPane.visibility = View.VISIBLE
        previewPane.loadUrl(url, "127.0.0.1:$port")
        paneLoaded = true; previewActive = true; webShown = true; jsHasPage = false
        showTerminal(true); setPanelMode("term"); updateHeader(); updateStatus()
    }

    /** The program showed a picture (plt.show(), Image.show()): open it in the preview. */
    override fun onImage(path: String) {
        val dir = File(path).parentFile ?: return
        if (!Prefs.bool("splitDefault", false)) {
            val open = PreviewActivity.current?.get()
            if (open != null && !open.isFinishing && open.isImages) open.showImages(dir)
            else startActivity(android.content.Intent(this, PreviewActivity::class.java).putExtra("images", dir.absolutePath))
            return
        }
        previewPane.visibility = View.VISIBLE
        previewPane.loadImages(dir)
        paneLoaded = true; previewActive = true; webShown = true; jsHasPage = false
        showTerminal(true); setPanelMode("term"); updateHeader(); updateStatus()
    }
    override fun onInputRequest(prompt: String) {
        inputRow.visibility = View.VISIBLE; inputField.hint = "Input…"; inputField.setText(""); inputField.requestFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(inputField, InputMethodManager.SHOW_IMPLICIT)
        runStatus = "Waiting for input"; updateStatus()
    }
    private fun submitInput() {
        if (inputRow.visibility != View.VISIBLE) return
        val s = inputField.text.toString()
        terminal.append(s + "\n", TerminalView.INPUT)
        if (s.isNotEmpty()) { inputHistory.add(s); histPos = inputHistory.size }
        inputRow.visibility = View.GONE; inputField.setText(""); exec.sendInput(s)
        runStatus = if (exec.debugging) "Debugging…" else "Running…"; updateStatus()
    }
    private fun sendEof() { if (inputRow.visibility != View.VISIBLE) return; inputRow.visibility = View.GONE; exec.sendInput(null) }

    override fun onPaused(json: String) {
        val o = JSONObject(json); val file = o.getString("file"); val line = o.getInt("line")
        showLocation(file, line, 1)
        debugPanel.update(o.getJSONArray("vars"), o.getJSONArray("stack"), o.getJSONArray("watch"))
        if (firstPause) { firstPause = false; setPanelMode("vars") }
        runStatus = "Paused at ${File(file).name}:$line"; updateStatus()
    }

    override fun onFinished(code: Int, err: JSONObject?, reason: String, millis: Long) {
        if (code == 0 && err == null) offerCreatedDocs()
        if (serverShown) {   // the server is gone with the program: go back from its page to the output
            serverShown = false
            if (previewActive) { previewPane.stop(); paneLoaded = false; showOutputText() }
        }
        inputRow.visibility = View.GONE; debugBar.visibility = View.GONE; debugPanel.clear()
        editor.setReadOnly(false); editor.clearMarks()
        val secs = "%.2f".format(millis / 1000.0)
        if (panelMode != "term") setPanelMode("term")
        if (err != null) {
            terminal.append("Traceback (most recent call last):\n", TerminalView.STDERR)
            val frames = err.getJSONArray("frames")
            for (i in 0 until frames.length()) {
                val fr = frames.getJSONObject(i); val file = fr.getString("file"); val line = fr.getInt("line")
                terminal.appendLink("  File \"${shortPath(file)}\", line $line, in ${fr.getString("name")}", TerminalView.STDERR) { showLocation(file, line, 0) }
                val tx = fr.optString("text"); if (tx.isNotEmpty()) terminal.append("    $tx\n", TerminalView.STDERR)
            }
            terminal.append("${err.getString("type")}: ${err.getString("message")}\n", TerminalView.STDERR)
            val ef = err.optString("file"); val el = err.optInt("line")
            if (el > 0 && ef.isNotEmpty()) showLocation(ef, el, 2)
        }
        val msg = when {
            code == -15 -> "[Stopped${if (reason.isNotEmpty() && reason != "user") " ($reason)" else ""} after $secs s - process confirmed finished]"
            else -> "[Process finished with exit code $code in $secs s]"
        }
        terminal.append("\n$msg\n", if (code == 0) TerminalView.INFO else if (code == -15) "warn" else TerminalView.STDERR)
        runStatus = "Exit code $code"; buildMenu(); updateStatus()
        if (debugRun) { debugRun = false; listOf("term", "vars", "stack", "watch").forEach { panelTabs[it]?.visibility = View.GONE }; applyLayout() }
        // detect files changed on disk while the program ran
        tabs.forEach { t -> val old = runStampMap[t.key]; if (old != null && !t.dirty) { val now = FileIo.stamp(this, t.file, t.uri); if (now != old && now != 0L) { reloadTab(t); toast("${t.name} was modified by the program - reloaded") } } }
        runStampMap.clear(); runAlias = null
        if (code == 0) hubNext() else hubFail()
    }

    private fun shortPath(p: String): String = try { File(p).relativeToOrNull(ws.project(curProject))?.path?.takeIf { !it.startsWith("..") } ?: File(p).name } catch (_: Exception) { p }

    /** kind: 0 = just navigate, 1 = current execution line, 2 = failing line. */
    private fun showLocation(path: String, line: Int, kind: Int) {
        val alias = runAlias
        var t = if (alias != null && alias.first == path) alias.second else tabs.firstOrNull { it.file?.absolutePath == path }
        if (t == null) { val f = File(path); t = if (f.isFile && !path.startsWith(ws.runDir.absolutePath)) openFileTab(f, line) else null }
        if (t == null) return
        if (current !== t) switchTo(t)
        when (kind) { 1 -> { editor.clearMarks(); editor.setExecLine(line) }; 2 -> editor.setErrorLine(line); else -> editor.gotoLine(line) }
    }

    private fun addWatchDialog() = Dialogs.prompt(this, "Add watch expression", "", "e.g. len(items)") { e ->
        if (e.isNotBlank()) { debugPanel.watches.add(e.trim()); pushWatches() }
    }
    private fun removeWatch(e: String) { debugPanel.watches.remove(e); pushWatches() }
    private fun pushWatches() = exec.setWatches(debugPanel.watches.toList()) { s -> try { debugPanel.updateWatch(JSONArray(s)) } catch (_: Exception) { } }

    private fun exportTerminal() {
        val text = terminal.allText()
        pendingCreate = { u -> try { FileIo.writeUri(this, u, text); toast("Output exported") } catch (e: Exception) { toast("Export failed: ${e.message}") } }
        createDoc.launch("pycode-output.txt")
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}


/** One row of the file explorer: indent, arrow, coloured icon, name, entry-file star. */
private class ExplorerRow(ctx: Context) : LinearLayout(ctx) {
    val indent = View(ctx); val arrow = TextView(ctx); val icon = ImageView(ctx); val name = TextView(ctx); val star = TextView(ctx)
    init {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
        setPadding(ctx.dp(10), ctx.dp(10), ctx.dp(8), ctx.dp(10))
        addView(indent, LayoutParams(0, 1))
        arrow.apply { textSize = 11f; gravity = Gravity.CENTER; setTextColor(0xFF8B949E.toInt()) }
        addView(arrow, LayoutParams(ctx.dp(16), WRAP))
        addView(icon, LayoutParams(ctx.dp(20), ctx.dp(20)).apply { rightMargin = ctx.dp(10) })
        name.apply { textSize = 15f; setTextColor(0xFFE6EDF3.toInt()); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        addView(name, LayoutParams(0, WRAP, 1f))
        star.apply { text = "★"; textSize = 14f; setTextColor(0xFFFFB347.toInt()) }
        addView(star, LayoutParams(WRAP, WRAP).apply { rightMargin = ctx.dp(8) })
    }
}
