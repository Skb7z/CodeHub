package dev.pycode.app

import android.os.Handler
import android.os.Looper
import com.chaquo.python.Python
import dev.pycode.app.data.Prefs
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class InputLine(val text: String?)

/** Public, named class: Python calls these methods through Chaquopy. Python invokes them from the runner thread. */
class RunnerCallback(private val ctl: ExecController) {
    fun out(kind: String, text: String) = ctl.onOut(kind, text)
    fun requestInput(prompt: String): String? = ctl.onRequestInput(prompt)
    fun paused(json: String) = ctl.onPaused(json)
    fun finished(code: Int, err: String, reason: String) = ctl.onFinished(code, err, reason)
    /** The program started listening on a port (Flask, http.server ...): the app opens it in the preview. */
    fun server(host: String, port: Int) = ctl.onServer(host, port)
    /** The program showed a picture (plt.show(), Image.show()): [path] is a PNG file. */
    fun image(path: String) = ctl.onImage(path)
}

/** Runs Python on a background thread (never on the UI thread) and relays output/input/debug events to the UI. */
class ExecController(private val listener: Listener) {
    interface Listener {
        fun onOut(kind: String, text: String); fun onInputRequest(prompt: String); fun onPaused(json: String)
        fun onFinished(code: Int, err: JSONObject?, reason: String, millis: Long); fun onStopStuck()
        fun onServer(host: String, port: Int) {}
        fun onImage(path: String) {}
    }

    private val ui = Handler(Looper.getMainLooper())
    private val inputQ = LinkedBlockingQueue<InputLine>()
    private val exec = Executors.newSingleThreadExecutor()
    private val ctl = Executors.newCachedThreadPool()
    @Volatile var running = false; private set
    @Volatile var debugging = false; private set
    @Volatile private var waitingInput = false   // true only while the program is blocked in input()/stdin
    @Volatile private var stopRequested = false
    private var startedAt = 0L
    private val cb = RunnerCallback(this)

    // Output is collected and handed to the screen about 25 times a second. A program that prints in a tight loop used to queue
    // millions of tiny messages, and Stop only worked after the screen had caught up (over a minute).
    private class Chunk(val kind: String, val sb: StringBuilder)
    private val outLock = Any()
    private val outPending = ArrayList<Chunk>()
    @Volatile private var outPendingSize = 0
    private var flushPosted = false
    private val flushRunnable = Runnable { flushOut() }
    private fun flushOut() {
        val items: List<Chunk>
        synchronized(outLock) { items = ArrayList(outPending); outPending.clear(); outPendingSize = 0; flushPosted = false }
        for (c in items) listener.onOut(c.kind, c.sb.toString())
    }
    private fun dropPendingOut() { synchronized(outLock) { outPending.clear(); outPendingSize = 0 } }
    private val runner get() = Python.getInstance().getModule("pycode_runner")

    fun start(file: File, cwd: File, root: File, debug: Boolean, bps: Map<String, List<Int>>) {
        if (running) return
        running = true; debugging = debug; inputQ.clear(); waitingInput = false; stopRequested = false; startedAt = System.currentTimeMillis()
        val bj = JSONObject().also { o -> bps.forEach { (k, v) -> o.put(k, org.json.JSONArray(v)) } }.toString()
        val outLimit = Prefs.int("outLimitKb", 2048).toLong() * 1024
        val timeLimit = Prefs.int("timeLimit", 0)
        exec.execute {
            try {
                runner.callAttr("run", file.absolutePath, cwd.absolutePath, debug, bj, root.absolutePath + File.separator, outLimit, timeLimit,
                    Prefs.bool("debugStopOnEntry", false), cb)
            } catch (t: Throwable) {
                ui.post { finish(-1, JSONObject().put("type", "InternalError").put("message", t.message ?: t.toString()).put("frames", org.json.JSONArray()).put("line", 0).put("file", ""), "") }
            }
        }
    }

    @Volatile private var nativeProc: Process? = null

    private val nativeHooks = object : NativeRun.Hooks {
        override fun out(kind: String, text: String) { onOut(kind, text) }
        override fun askInput(alive: () -> Boolean): InputLine? {
            inputQ.clear(); waitingInput = true
            ui.post { listener.onInputRequest("") }
            try {
                while (alive()) { val l = inputQ.poll(100, TimeUnit.MILLISECONDS); if (l != null) return l }
                return null
            } finally { waitingInput = false }
        }
        override fun stopRequested() = stopRequested
        override fun attach(p: Process?) { nativeProc = p }
    }

    /** C / C++: compile with the installed pack, then run. Output, input and Stop work like for a Python run. */
    fun startNative(ctx: android.content.Context, file: File, cwd: File, lang: Lang) {
        if (running) return
        running = true; debugging = false; inputQ.clear(); waitingInput = false; stopRequested = false; startedAt = System.currentTimeMillis()
        val outLimit = Prefs.int("outLimitKb", 2048).toLong() * 1024
        val timeLimit = Prefs.int("timeLimit", 0)
        exec.execute {
            var res = NativeRun.Result(-1)
            try { res = NativeRun.run(ctx, file, cwd, lang, outLimit, timeLimit, nativeHooks) }
            catch (t: Throwable) { ui.post { listener.onOut("stderr", "\n" + (t.message ?: t.toString()) + "\n") } }
            nativeProc = null
            ui.post { finish(res.code, null, res.reason) }
        }
    }

    /** Request a stop. The caller must wait for onFinished before saying the program stopped. */
    fun stop() {
        if (!running) return
        stopRequested = true
        dropPendingOut()   // what the program printed but the screen has not shown yet is not worth waiting for
        inputQ.offer(InputLine(null))   // wakes a program that waits for input
        ctl.execute { nativeProc?.destroyForcibly(); try { runner.callAttr("stop", "user") } catch (_: Throwable) { } }
        ui.postDelayed({ if (running) listener.onStopStuck() }, 5000)
    }

    /** A line, or null for EOF. Ignored unless the program is really waiting for input, so a double tap on EOF can never leave a stale EOF behind. */
    fun sendInput(line: String?) { if (waitingInput) inputQ.offer(InputLine(line)) }
    fun dbg(cmd: String) { ctl.execute { try { runner.callAttr("dbg_command", cmd) } catch (_: Throwable) { } } }
    fun setBreakpoints(bps: Map<String, List<Int>>) {
        val bj = JSONObject().also { o -> bps.forEach { (k, v) -> o.put(k, org.json.JSONArray(v)) } }.toString()
        ctl.execute { try { runner.callAttr("set_breakpoints", bj) } catch (_: Throwable) { } }
    }
    fun setWatches(list: List<String>, r: (String) -> Unit) {
        ctl.execute { val s = try { runner.callAttr("set_watches", org.json.JSONArray(list).toString()).toString() } catch (_: Throwable) { "[]" }; ui.post { r(s) } }
    }

    // ---- called from the Python thread
    internal fun onOut(kind: String, text: String) {
        // if the screen cannot keep up, slow the program down a little instead of piling up output
        while (outPendingSize > 400_000 && !stopRequested) { try { Thread.sleep(3) } catch (_: InterruptedException) { break } }
        if (stopRequested) return
        synchronized(outLock) {
            val last = outPending.lastOrNull()
            if (last != null && last.kind == kind) last.sb.append(text) else outPending.add(Chunk(kind, StringBuilder(text)))
            outPendingSize += text.length
            if (!flushPosted) { flushPosted = true; ui.postDelayed(flushRunnable, 40) }
        }
    }
    internal fun onRequestInput(prompt: String): String? {
        if (!stopRequested) inputQ.clear()   // anything left over from an earlier request is stale: EOF must not stick
        waitingInput = true
        ui.post { listener.onInputRequest(prompt) }
        val line = inputQ.take().text
        waitingInput = false
        return line
    }
    internal fun onPaused(json: String) { ui.post { listener.onPaused(json) } }
    internal fun onServer(host: String, port: Int) { ui.post { listener.onServer(host, port) } }
    internal fun onImage(path: String) { ui.post { listener.onImage(path) } }
    internal fun onFinished(code: Int, err: String, reason: String) {
        val e = if (err.isNotEmpty()) JSONObject(err) else null
        ui.post { finish(code, e, reason) }
    }
    private fun finish(code: Int, err: JSONObject?, reason: String) {
        flushOut()   // show what is still waiting, in the right order, before "finished"
        running = false; debugging = false
        listener.onFinished(code, err, reason, System.currentTimeMillis() - startedAt)
    }
}
