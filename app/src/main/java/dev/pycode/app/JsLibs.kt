package dev.pycode.app

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A JavaScript library that can be saved into a project's libs/ folder, so a web page keeps working without internet. */
class JsLib(
    val id: String, val title: String, val desc: String, val version: String,
    val files: List<Pair<String, String>>,          // download address -> file name inside libs/
    val icon: String = "ic_pkg_js", val scriptAttrs: String = ""
) {
    /** The lines to paste into an HTML page. */
    fun snippet(): String = files.joinToString("\n") { (_, local) ->
        if (local.endsWith(".css")) "<link rel=\"stylesheet\" href=\"libs/$local\">" else "<script ${scriptAttrs}src=\"libs/$local\"></script>"
    }
    fun installed(project: File) = files.all { File(project, "libs/${it.second}").isFile }
}

object JsLibs {
    private fun cdn(path: String) = "https://cdn.jsdelivr.net/npm/$path"

    /** The libraries most people need. Anything else can be found with the search box. */
    val catalog = listOf(
        JsLib("jquery", "jQuery", "Page, events and AJAX helpers", "3.7.1", listOf(cdn("jquery@3.7.1/dist/jquery.min.js") to "jquery.min.js")),
        JsLib("react", "React", "Build user interfaces (includes ReactDOM)", "18.3.1",
            listOf(cdn("react@18.3.1/umd/react.production.min.js") to "react.production.min.js", cdn("react-dom@18.3.1/umd/react-dom.production.min.js") to "react-dom.production.min.js"), "ic_pkg_react"),
        JsLib("babel", "Babel", "Lets .jsx files (React) run in the app", "7.24.7", listOf(cdn("@babel/standalone@7.24.7/babel.min.js") to "babel.min.js")),
        JsLib("vue", "Vue", "Reactive web apps", "3.4.38", listOf(cdn("vue@3.4.38/dist/vue.global.prod.js") to "vue.global.prod.js"), "ic_pkg_vue"),
        JsLib("chartjs", "Chart.js", "Charts and graphs", "4.4.3", listOf(cdn("chart.js@4.4.3/dist/chart.umd.js") to "chart.umd.js"), "ic_pkg_chart"),
        JsLib("threejs", "Three.js", "3D graphics in the browser", "0.149.0", listOf(cdn("three@0.149.0/build/three.min.js") to "three.min.js")),
        JsLib("p5", "p5.js", "Creative coding and drawing", "1.9.4", listOf(cdn("p5@1.9.4/lib/p5.min.js") to "p5.min.js")),
        JsLib("bootstrap", "Bootstrap", "Ready-made styles and components", "5.3.3",
            listOf(cdn("bootstrap@5.3.3/dist/css/bootstrap.min.css") to "bootstrap.min.css", cdn("bootstrap@5.3.3/dist/js/bootstrap.bundle.min.js") to "bootstrap.bundle.min.js")),
        JsLib("axios", "Axios", "Send HTTP requests", "1.7.2", listOf(cdn("axios@1.7.2/dist/axios.min.js") to "axios.min.js")),
        JsLib("lodash", "Lodash", "Handy utility functions", "4.17.21", listOf(cdn("lodash@4.17.21/lodash.min.js") to "lodash.min.js")),
        JsLib("dayjs", "Day.js", "Dates and times", "1.11.11", listOf(cdn("dayjs@1.11.11/dayjs.min.js") to "dayjs.min.js")),
        JsLib("anime", "Anime.js", "Animations", "3.2.2", listOf(cdn("animejs@3.2.2/lib/anime.min.js") to "anime.min.js")),
        JsLib("alpine", "Alpine.js", "Light interactivity in HTML", "3.14.1", listOf(cdn("alpinejs@3.14.1/dist/cdn.min.js") to "alpine.min.js"), scriptAttrs = "defer "),
    )

    private val npmName = Regex("^(@[a-z0-9~][a-z0-9._~-]*/)?[a-z0-9~][a-z0-9._~-]*$")

    /** Any other npm package: jsDelivr serves its ready-to-use browser file. Not every package has one. */
    fun custom(name: String): JsLib? {
        val n = name.trim().lowercase()
        if (!npmName.matches(n) || n.length > 80) return null
        return JsLib(n, n, "From npm via jsDelivr (latest)", "latest", listOf(cdn(n) to n.replace("/", "-").removePrefix("@") + ".js"))
    }

    /** One shared place for installed libraries; its libs/ folder serves every project. */
    fun systemDir(c: android.content.Context) = File(c.filesDir, "jssystem").apply { mkdirs() }

    /** Installed files in load order: catalog first (React before ReactDOM), then other packages. */
    fun systemFiles(root: File): List<String> {
        val have = File(root, "libs").list()?.filter { it.endsWith(".js") || it.endsWith(".css") }.orEmpty()
        val known = catalog.flatMap { l -> l.files.map { it.second } }.filter { it in have }
        return known + (have - known.toSet()).sorted()
    }

    /** Downloads every file of [lib] into <project>/libs. Throws with a readable message on failure. */
    fun install(project: File, lib: JsLib, onProgress: (Int) -> Unit, onLog: (String) -> Unit) {
        val dir = File(project, "libs"); dir.mkdirs()
        val n = lib.files.size
        lib.files.forEachIndexed { i, (url, local) ->
            onLog("Downloading $local")
            val tmp = File(dir, "$local.part"); val dest = File(dir, local)
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000; c.readTimeout = 30_000; c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "CodeHub-Android")
            if (c.responseCode != 200) throw IOException("The download server answered ${c.responseCode} for $local")
            val total = c.contentLength.toLong()
            c.inputStream.use { ins ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(32 * 1024); var got = 0L
                    while (true) {
                        val r = ins.read(buf); if (r < 0) break
                        out.write(buf, 0, r); got += r
                        if (total > 0) onProgress(((i * 100L + got * 100 / total) / n).toInt().coerceAtMost(99))
                    }
                }
            }
            if (tmp.length() == 0L) { tmp.delete(); throw IOException("Empty download for $local") }
            dest.delete()
            if (!tmp.renameTo(dest)) { dest.writeBytes(tmp.readBytes()); tmp.delete() }
            onProgress(((i + 1) * 100 / n).coerceAtMost(99))
        }
        onProgress(100)
    }

    fun remove(project: File, lib: JsLib) { lib.files.forEach { File(project, "libs/${it.second}").delete() } }
}
