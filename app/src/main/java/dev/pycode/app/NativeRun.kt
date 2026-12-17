package dev.pycode.app

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Compiles a C / C++ file with the installed pack and runs the result, streaming output and input like a normal run. */
object NativeRun {
    class Result(val code: Int, val reason: String = "")

    /** Implemented by ExecController; keeps this file free of UI details. */
    interface Hooks {
        fun out(kind: String, text: String)
        /** Shows the input box and waits. Returns the typed line (text == null means end of input), or null when the program ended. */
        fun askInput(alive: () -> Boolean): InputLine?
        fun stopRequested(): Boolean
        fun attach(p: Process?)
    }

    private const val UNBUF_H = "#include <stdio.h>\n__attribute__((constructor)) static void codehub_unbuf(void) { setvbuf(stdout, 0, _IONBF, 0); setvbuf(stderr, 0, _IONBF, 0); }\n"

    /**
     * Android 10+ does not let an app start a program from its own storage directly. The system loader can, so every
     * program (the compiler and the program it makes) is started through it.
     */
    private fun loader(): List<String> = if (File("/system/bin/linker64").exists()) listOf("/system/bin/linker64") else emptyList()

    /** The last command printed by "clang -###": every argument in "double quotes", with \\ and \" escaped. */
    private fun linkLine(txt: String): List<String>? {
        val line = txt.lineSequence().lastOrNull { it.trimStart().startsWith("\"") } ?: return null
        val rx = Regex("\"((?:[^\"\\\\]|\\\\.)*)\"")
        val toks = rx.findAll(line).map { it.groupValues[1].replace(Regex("\\\\(.)"), "\$1") }.toList()
        return toks.takeIf { it.isNotEmpty() && File(it[0]).isAbsolute }
    }

    private fun signalName(n: Int) = when (n) { 6 -> "Aborted"; 8 -> "Floating point exception"; 11 -> "Segmentation fault"; 9 -> "Killed"; 7 -> "Bus error"; else -> "signal $n" }

    fun run(ctx: Context, file: File, cwd: File, lang: Lang, outLimit: Long, timeLimitS: Int, h: Hooks): Result {
        val pack = NativePacks.compilerFor(ctx, lang)
        if (pack == null) { h.out("stderr", "No ${lang.label} package is installed. Open Packages and install one.\n"); return Result(127) }
        val work = File(ctx.cacheDir, "native").apply { mkdirs() }
        val exe = File(work, "prog-" + file.nameWithoutExtension.replace(Regex("[^A-Za-z0-9_.-]"), "_"))
        exe.delete()
        val unbuf = File(work, "codehub_unbuf.h").also { if (!it.isFile || it.length() != UNBUF_H.length.toLong()) it.writeText(UNBUF_H) }
        val plan = NativePacks.compileCommand(ctx, pack, lang, file, exe, unbuf)
        if (plan == null) { h.out("stderr", "The pack ${pack.title} cannot run ${lang.label}.\n"); return Result(127) }
        val env = plan.env

        // ---- 1. compile (interpreters skip this)
        if (!plan.interpret) {
        h.out("info", "[Compiling ${file.name} with ${pack.title}…]\n")
        /** Runs one step. [show]: stream its messages to the terminal; otherwise they are returned. */
        fun step(argv: List<String>, show: Boolean): Pair<Int, String> {
            val p = try { ProcessBuilder(loader() + argv).directory(cwd).redirectErrorStream(true).apply { environment().putAll(env) }.start() }
                catch (e: IOException) { h.out("stderr", "Cannot start ${File(argv[0]).name}: ${e.message}\n"); return -1 to "" }
            h.attach(p)
            val sb = StringBuilder()
            val t = Thread { try { p.inputStream.bufferedReader().use { r -> val b = CharArray(4096); while (true) { val n = r.read(b); if (n < 0) break; val s = String(b, 0, n); if (show) h.out("stderr", s) else sb.append(s) } } } catch (_: IOException) {} }
            t.start()
            val c = p.waitFor(); t.join(1000); h.attach(null)
            return c to sb.toString()
        }
        var cc: Int
        if (!plan.viaDriver) cc = step(plan.args, true).first
        else {
            val obj = File(work, exe.name + ".o"); obj.delete()
            val a1 = ArrayList(plan.args); for (i in a1.indices) if (a1[i] == exe.absolutePath) a1[i] = obj.absolutePath; a1.add(1, "-c")
            cc = step(a1, true).first
            if (cc == 0 && obj.isFile && !h.stopRequested()) {
                val a2 = ArrayList(plan.args); for (i in a2.indices) if (a2[i] == file.absolutePath) a2[i] = obj.absolutePath; a2.add(1, "-###")
                val (c2, txt) = step(a2, false)
                val ld = if (c2 == 0) linkLine(txt) else null
                if (ld == null) { h.out("stderr", txt + "\n[Cannot work out how to link]\n"); obj.delete(); return Result(1) }
                cc = step(ld, true).first
            }
            obj.delete()
        }
        if (h.stopRequested()) return Result(-15)
        if (cc != 0 || !exe.isFile) { h.out("stderr", "\n[Compilation failed]\n"); return Result(if (cc != 0) cc else 1) }

        }

        // ---- 2. run
        val command = if (plan.interpret) plan.args else listOf(exe.absolutePath)
        val pb = ProcessBuilder(loader() + command).directory(cwd).apply { environment().putAll(plan.runEnv) }
        val proc = try { pb.start() } catch (e: IOException) { h.out("stderr", "Cannot start the program: ${e.message}\n"); return Result(126) }
        h.attach(proc)
        val used = AtomicLong(0); val why = AtomicReference("")
        val lastOut = AtomicLong(System.currentTimeMillis())
        fun pump(ins: InputStream, kind: String) = Thread {
            try {
                ins.bufferedReader().use { r ->
                    val b = CharArray(4096)
                    while (true) {
                        val n = r.read(b); if (n < 0) break
                        lastOut.set(System.currentTimeMillis())
                        if (outLimit > 0 && used.addAndGet(n.toLong()) > outLimit) {
                            why.set("output limit"); h.out("info", "\n[CodeHub] Output limit reached - program stopped.\n"); proc.destroyForcibly(); break
                        }
                        h.out(kind, String(b, 0, n))
                    }
                }
            } catch (_: IOException) {}
        }.apply { start() }
        val t1 = pump(proc.inputStream, "stdout"); val t2 = pump(proc.errorStream, "stderr")
        val timer = if (timeLimitS > 0) java.util.Timer(true).also { t ->
            t.schedule(object : java.util.TimerTask() { override fun run() { if (proc.isAlive) { why.set("time limit"); h.out("info", "\n[CodeHub] Time limit reached - stopping program.\n"); proc.destroyForcibly() } } }, timeLimitS * 1000L)
        } else null

        // A program on a pipe cannot say "I am waiting for input". When it has been quiet for a moment, the input box is shown.
        val stdin = proc.outputStream.bufferedWriter()
        var eof = false
        while (proc.isAlive && !h.stopRequested()) {
            try { Thread.sleep(60) } catch (_: InterruptedException) { break }
            if (!eof && System.currentTimeMillis() - lastOut.get() > 350 && proc.isAlive) {
                val line = h.askInput { proc.isAlive && !h.stopRequested() } ?: break
                try { if (line.text == null) { stdin.close(); eof = true } else { stdin.write(line.text + "\n"); stdin.flush() } } catch (_: IOException) {}
                lastOut.set(System.currentTimeMillis())
            }
        }
        if (h.stopRequested()) proc.destroyForcibly()
        val code = proc.waitFor(); t1.join(1000); t2.join(1000); timer?.cancel(); h.attach(null)
        exe.delete()
        if (h.stopRequested()) return Result(-15, "user")
        if (why.get().isNotEmpty()) return Result(-15, why.get())
        if (code in 129..159) h.out("stderr", "\n[Crashed: ${signalName(code - 128)}]\n")
        return Result(code)
    }
}
