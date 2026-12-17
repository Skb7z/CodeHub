package dev.pycode.app

import android.app.Application
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import dev.pycode.app.data.Prefs
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.Date

class PyCodeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        recordCrashes()
        if (!Python.isStarted()) Python.start(AndroidPlatform(this))
        Prefs.init(this)
        Pkg.init(this)
    }

    /** Keeps the stack trace of a crash in a small file. Nothing is sent: on the next start the person is asked. */
    private fun recordCrashes() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = StringWriter(); e.printStackTrace(PrintWriter(sw))
                File(filesDir, "last_crash.txt").writeText("Time: ${Date()}\nThread: ${t.name}\n\n" + sw.toString().take(8000))
            } catch (_: Throwable) { }
            previous?.uncaughtException(t, e)
        }
    }
}
