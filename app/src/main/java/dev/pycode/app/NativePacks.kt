package dev.pycode.app

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** A compiler pack for C / C++ that is downloaded on demand, so the app itself stays small. */
class NativePack(
    val id: String, val title: String, val desc: String, val langs: List<Lang>,
    val file: String,                 // zip file name, below NativePacks.BASE_URL
    val sha256: String = "",          // optional: checked after the download
    val icon: String = "ic_pkg_cpp",
    val download: String = ""         // download size shown in Packages; update it when the zip is built again
) {
    val langText: String get() = langs.joinToString(", ") { it.label }
}

/**
 * Where the packs live on the phone and how they are downloaded.
 *
 * A pack is a .zip with a pack.json at its top (see PACKS.md):
 *   { "version": "18.1", "unbuffer": true, "link_via_driver": true,
 *     "compile": { "c": ["bin/clang", "{src}", "-o", "{out}"], "cpp": ["bin/clang", "--driver-mode=g++", "{src}", "-o", "{out}"] },
 *     "env": { "LD_LIBRARY_PATH": "{pack}/lib" }, "run_env": { "LD_LIBRARY_PATH": "{pack}/runlib" } }
 * Placeholders: {pack} = pack folder, {src} = the file being run, {out} = the program to create, {dir} = folder of {src}.
 */
object NativePacks {
    /** Folder (URL) that holds the pack zips, e.g. a GitHub release. CHANGE THIS to your own address, with a slash at the end. */
    const val BASE_URL = "https://github.com/skb7z/CodeHub/releases/download/packs/"

    val catalog = listOf(
        NativePack("clang", "Clang", "C and C++ compiler", listOf(Lang.C, Lang.CPP), "clang-android-arm64.zip",
            sha256 = "220b843c297ecf05e56c86c33c8c7f8966a8a02911f9102299275f05bfd94e9f", download = "202 MB"),
        // if a pack is built again, its sha256 here must be updated too
        NativePack("node", "TypeScript", "Run .ts files (Node.js)", listOf(Lang.TS), "node-android-arm64.zip",
            sha256 = "70845fe6d18fe40e99f01f84c0bbb8f3e4edfdd2891a2ef42d4664e6a63866d3", download = "72 MB"),
        NativePack("lua", "Lua", "Lua interpreter", listOf(Lang.LUA), "lua-android-arm64.zip",
            sha256 = "0dcab3def2e0f5e8a7d31664732884bab4bea3bede4938ee5519c4cfbeaba92c", download = "836 KB"),
        NativePack("php", "PHP", "PHP interpreter", listOf(Lang.PHP), "php-android-arm64.zip",
            sha256 = "fbdae46f227c1b780a519dc101c4456e6666791d0da8d97dad93f563abfa7318", download = "85 MB"),
    )

    fun root(c: Context) = File(c.filesDir, "cpacks").apply { mkdirs() }
    fun dir(c: Context, p: NativePack) = File(root(c), p.id)
    fun installed(c: Context, p: NativePack) = File(dir(c, p), "pack.json").isFile
    fun manifest(c: Context, p: NativePack): JSONObject? = try { JSONObject(File(dir(c, p), "pack.json").readText()) } catch (_: Exception) { null }
    fun versionOf(c: Context, p: NativePack): String = manifest(c, p)?.optString("version").orEmpty()
    fun sizeOf(c: Context, p: NativePack): Long = try { File(dir(c, p), ".size").readText().trim().toLong() } catch (_: Exception) { 0L }

    /** The first installed pack that can compile [lang]. */
    fun compilerFor(c: Context, lang: Lang): NativePack? =
        catalog.firstOrNull { lang in it.langs && installed(c, it) && manifest(c, it)?.let { m -> m.optJSONObject("compile")?.has(lang.id) == true || m.optJSONObject("run")?.has(lang.id) == true } == true }

    fun remove(c: Context, p: NativePack) { dir(c, p).deleteRecursively() }

    /** Downloads and unpacks [p]. Throws with a readable message on failure. */
    fun install(c: Context, p: NativePack, onProgress: (Int) -> Unit, onLog: (String) -> Unit) {
        if (BASE_URL.contains("YOUR-NAME")) throw IOException("The download address for packs is not set yet.\n\nOpen NativePacks.kt and put your own release link in BASE_URL.")
        val root = root(c)
        val zip = File(root, "${p.id}.zip.part"); val tmp = File(root, "${p.id}.tmp"); val dest = dir(c, p)
        onLog("Downloading ${p.file}")
        val conn = URL(BASE_URL + p.file).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000; conn.readTimeout = 30_000; conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "CodeHub-Android")
        if (conn.responseCode != 200) throw IOException("The download server answered ${conn.responseCode} for ${p.file}")
        val total = conn.contentLengthLong
        val md = MessageDigest.getInstance("SHA-256")
        try {
            conn.inputStream.use { ins ->
                zip.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024); var got = 0L
                    while (true) {
                        val r = ins.read(buf); if (r < 0) break
                        out.write(buf, 0, r); md.update(buf, 0, r); got += r
                        if (total > 0) onProgress((got * 90 / total).toInt().coerceAtMost(90))
                    }
                }
            }
            if (zip.length() == 0L) throw IOException("Empty download for ${p.file}")
            val hex = md.digest().joinToString("") { "%02x".format(it) }
            if (p.sha256.isNotBlank() && !hex.equals(p.sha256, true)) throw IOException("The downloaded file is damaged (checksum differs). Try again.")
            onLog("Unpacking")
            tmp.deleteRecursively(); tmp.mkdirs()
            unzip(zip, tmp)
            onProgress(96)
            // the zip may keep everything inside one folder
            val top = if (File(tmp, "pack.json").isFile) tmp else tmp.listFiles()?.singleOrNull { it.isDirectory && File(it, "pack.json").isFile }
            if (top == null) throw IOException("This file is not a CodeHub pack (pack.json is missing).")
            dest.deleteRecursively()
            if (!top.renameTo(dest)) { top.copyRecursively(dest, true) }
            File(dest, ".size").writeText(dirSize(dest).toString())
            if (manifest(c, p) == null) { dest.deleteRecursively(); throw IOException("pack.json of this pack cannot be read.") }
            onProgress(100)
        } finally {
            zip.delete(); tmp.deleteRecursively()
        }
    }

    private fun unzip(zip: File, outDir: File) {
        val base = outDir.canonicalPath + File.separator
        ZipInputStream(zip.inputStream().buffered()).use { zin ->
            var e = zin.nextEntry
            while (e != null) {
                val f = File(outDir, e.name)
                if (!f.canonicalPath.startsWith(base)) throw IOException("Unsafe path inside the pack: ${e.name}")
                if (e.isDirectory) f.mkdirs() else { f.parentFile?.mkdirs(); f.outputStream().use { zin.copyTo(it) }; f.setExecutable(true, false) }
                zin.closeEntry(); e = zin.nextEntry
            }
        }
    }

    /** [viaDriver]: the compiler driver cannot start the linker itself on Android 10+, so CodeHub compiles to an object file, asks the driver (-###) which link command it would run, and starts that one. */
    class Plan(val args: List<String>, val env: Map<String, String>, val runEnv: Map<String, String>, val viaDriver: Boolean, val interpret: Boolean = false)

    /** The compiler command line and environments for one file, or null when the pack cannot compile [lang]. */
    fun compileCommand(c: Context, p: NativePack, lang: Lang, src: File, out: File, unbuf: File?): Plan? {
        val m = manifest(c, p) ?: return null
        val script = m.optJSONObject("run")?.optJSONArray(lang.id)   // an interpreter: nothing to compile
        val arr = script ?: m.optJSONObject("compile")?.optJSONArray(lang.id) ?: return null
        val pd = dir(c, p)
        fun sub(s: String) = s.replace("{pack}", pd.absolutePath).replace("{src}", src.absolutePath).replace("{out}", out.absolutePath).replace("{dir}", src.parentFile?.absolutePath ?: "")
        val args = ArrayList<String>()
        for (i in 0 until arr.length()) args.add(sub(arr.getString(i)))
        if (args.isEmpty()) return null
        if (!File(args[0]).isAbsolute) args[0] = File(pd, args[0]).absolutePath
        // makes printf / cout show up at once, so a prompt appears before the program waits for input
        if (script == null && unbuf != null && m.optBoolean("unbuffer", true)) args.addAll(1, listOf("-include", unbuf.absolutePath))
        val env = HashMap<String, String>()
        m.optJSONObject("env")?.let { o -> o.keys().forEach { k -> env[k] = sub(o.getString(k)) } }
        val runEnv = HashMap<String, String>()
        val ro = m.optJSONObject("run_env")
        if (ro != null) ro.keys().forEach { k -> runEnv[k] = sub(ro.getString(k)) } else runEnv.putAll(env)
        return Plan(args, env, runEnv, m.optBoolean("link_via_driver", false), script != null)
    }
}
