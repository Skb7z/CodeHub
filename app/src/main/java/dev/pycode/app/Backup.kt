package dev.pycode.app

import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Back up every project into one ZIP (and bring them back on another phone). Only files you made are included. */
object Backup {
    private val skip = setOf(".codehub", "node_modules", ".git")
    private const val META = "codehub-backup.json"

    /** Returns the number of files written. */
    fun export(ws: Workspace, out: OutputStream): Int {
        var n = 0
        ZipOutputStream(out.buffered()).use { z ->
            val entries = JSONObject(); ws.projectNames().forEach { entries.put(it, ws.entryOf(it)) }
            z.putNextEntry(ZipEntry(META)); z.write(JSONObject().put("version", 1).put("entries", entries).toString().toByteArray()); z.closeEntry()
            for (name in ws.projectNames()) {
                val root = ws.project(name)
                root.walkTopDown().onEnter { it.name !in skip && !it.isLink() }.forEach { f ->
                    if (f.isFile && !f.isLink() && !f.name.startsWith(".hub-run-") && f.length() < 50_000_000) {
                        z.putNextEntry(ZipEntry("projects/$name/" + f.relativeTo(root).path.replace(File.separatorChar, '/')))
                        f.inputStream().use { it.copyTo(z) }; z.closeEntry(); n++
                    }
                }
            }
        }
        return n
    }

    private fun uniqueName(ws: Workspace, base: String): String {
        val b = ws.safeName(base)
        if (!ws.project(b).exists()) return b
        var i = 1; var cand = b + "_restored"
        while (ws.project(cand).exists()) cand = b + "_restored" + (++i)
        return cand
    }

    /** Returns the number of projects restored. Existing projects are never overwritten: a copy gets a new name. */
    fun restore(ws: Workspace, input: InputStream): Int {
        val zin = ZipInputStream(input.buffered())
        val mapped = LinkedHashMap<String, String>()      // name in the zip -> name on this phone
        var entries = JSONObject(); var total = 0L
        while (true) {
            val e = zin.nextEntry ?: break
            if (e.isDirectory) continue
            if (e.name == META) { entries = try { JSONObject(zin.readBytes().toString(Charsets.UTF_8)).optJSONObject("entries") ?: JSONObject() } catch (_: Exception) { JSONObject() }; continue }
            val parts = e.name.split('/')
            if (parts.size < 3 || parts[0] != "projects" || parts[1].isBlank() || parts[1].startsWith(".")) continue
            val target = mapped.getOrPut(parts[1]) { uniqueName(ws, parts[1]) }
            val base = ws.project(target)
            val dest = File(base, parts.drop(2).joinToString("/"))
            if (!dest.canonicalPath.startsWith(base.canonicalPath + File.separator)) continue        // zip-slip protection
            dest.parentFile?.mkdirs()
            FileOutputStream(dest).use { o -> total += zin.copyTo(o) }
            if (total > 500_000_000L) throw java.io.IOException("Backup is too large")
        }
        mapped.forEach { (zipName, name) -> ws.adopt(name, entries.optString(zipName).ifEmpty { null }) }
        return mapped.size
    }
}
