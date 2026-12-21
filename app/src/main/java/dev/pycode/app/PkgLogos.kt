package dev.pycode.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** The real logo of a package (its project's own icon), downloaded once and kept on the phone.
 *  While it is not there (offline, or the project has no usable icon) the app's own drawing is shown. */
object PkgLogos {
    private val domains = mapOf(
        // Python
        "py:numpy" to "numpy.org", "py:pandas" to "pandas.pydata.org", "py:matplotlib" to "matplotlib.org", "py:pillow" to "python-pillow.org",
        "py:sympy" to "sympy.org", "py:flask" to "flask.palletsprojects.com", "py:click" to "click.palletsprojects.com", "py:jinja2" to "jinja.palletsprojects.com",
        "py:nltk" to "nltk.org", "py:networkx" to "networkx.org", "py:pydantic" to "docs.pydantic.dev", "py:sqlalchemy" to "sqlalchemy.org",
        "py:lxml" to "lxml.de", "py:cryptography" to "cryptography.io", "py:statsmodels" to "statsmodels.org", "py:h5py" to "h5py.org",
        "py:pygments" to "pygments.org", "py:httpx" to "python-httpx.org", "py:scipy" to "scipy.org", "py:scikit_learn" to "scikit-learn.org",
        "py:opencv_python" to "opencv.org", "py:tqdm" to "tqdm.github.io", "py:attrs" to "attrs.org", "py:pyyaml" to "pyyaml.org",
        "py:requests" to "requests.readthedocs.io", "py:rich" to "rich.readthedocs.io", "py:faker" to "faker.readthedocs.io", "py:openpyxl" to "openpyxl.readthedocs.io",
        "py:fpdf2" to "py-pdf.github.io/fpdf2", "py:markdown" to "python-markdown.github.io", "py:python_dateutil" to "dateutil.readthedocs.io",
        // JavaScript
        "js:jquery" to "jquery.com", "js:react" to "react.dev", "js:vue" to "vuejs.org", "js:chartjs" to "chartjs.org", "js:threejs" to "threejs.org",
        "js:p5" to "p5js.org", "js:bootstrap" to "getbootstrap.com", "js:axios" to "axios-http.com", "js:lodash" to "lodash.com", "js:dayjs" to "day.js.org",
        "js:anime" to "animejs.com", "js:alpine" to "alpinejs.dev", "js:babel" to "babeljs.io",
        // Languages
        "c:clang" to "clang.llvm.org", "c:node" to "typescriptlang.org", "c:lua" to "lua.org", "c:php" to "php.net",
    )
    private val pool = Executors.newFixedThreadPool(3)
    private val ui = Handler(Looper.getMainLooper())

    private fun dir(ctx: Context) = File(ctx.filesDir, "logos").apply { mkdirs() }
    private fun fileName(key: String) = key.replace(Regex("[^A-Za-z0-9_.-]"), "_")

    /** Calls [onLogo] on the main thread when a real logo is available for [key] (e.g. "py:numpy", "js:react", "c:lua"). */
    fun load(ctx: Context, key: String, onLogo: (Bitmap) -> Unit) {
        val domain = domains[key] ?: return
        val app = ctx.applicationContext
        pool.execute {
            val d = dir(app); val png = File(d, fileName(key) + ".png"); val none = File(d, fileName(key) + ".none")
            var bmp: Bitmap? = if (png.isFile) BitmapFactory.decodeFile(png.absolutePath) else null
            if (bmp == null && !(none.isFile && System.currentTimeMillis() - none.lastModified() < 7L * 24 * 3600 * 1000)) {
                try {
                    val c = URL("https://t3.gstatic.com/faviconV2?client=SOCIAL&type=FAVICON&size=128&url=https://$domain").openConnection() as HttpURLConnection
                    c.connectTimeout = 6000; c.readTimeout = 8000
                    if (c.responseCode == 200) {
                        val bytes = c.inputStream.use { it.readBytes() }
                        val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (b != null && b.width >= 48) { png.writeBytes(bytes); bmp = b }   // a tiny icon (or the grey globe) looks bad: keep the app's own drawing
                        else none.writeText("x")
                    } else none.writeText("x")
                } catch (_: Exception) { /* offline: try again next time */ }
            }
            if (bmp != null) ui.post { onLogo(bmp) }
        }
    }
}
