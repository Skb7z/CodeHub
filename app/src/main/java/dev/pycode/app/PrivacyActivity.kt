package dev.pycode.app

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

class PrivacyActivity : AppCompatActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val root = linear(this).apply { setBackgroundColor(color(R.color.bg_main)) }

        // top bar with a back button
        val bar = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(color(R.color.bg_secondary)); pad(6, 0, 16, 0) }
        bar.addView(backButton { finish() }, lp(dp(52), dp(52)))
        bar.addView(label(this, "Privacy Policy", 18f).apply { setTypeface(typeface, Typeface.BOLD) })
        root.addView(bar, lp(MATCH, dp(52)))

        val col = linear(this).apply { pad(20, 18, 20, 32) }
        fun head(t: String) = col.addView(label(this, t, 16f, R.color.accent).apply { setTypeface(typeface, Typeface.BOLD); pad(0, 20, 0, 6) })
        fun body(t: String) = col.addView(label(this, t, 14f, R.color.text_secondary).apply { setLineSpacing(dp(3).toFloat(), 1f) })

        col.addView(label(this, "This page explains in plain words what CodeHub does with your data and why it needs its one permission.", 14f, R.color.text).apply { setLineSpacing(dp(3).toFloat(), 1f) })

        head("1. In short")
        body("• CodeHub works offline: writing, saving, running Python and SQL, and previewing web pages need no internet.\n• The internet is used only for code suggestions, for installing packages and libraries, and for web pages that load things from the internet.\n• No account, no advertising, no tracking. Your files stay on your phone.")

        head("2. What stays on your phone")
        body("Your projects, files and settings are stored inside the app on your phone. Python programs and SQL scripts run on your phone.")

        head("3. What uses the internet")
        body("• Code suggestions: while you type, the language and the code around your cursor (at most about 15,000 characters) are sent to the CodeHub suggestion server so it can answer with suggestions. The server does not store or log your code. You can turn this off in Settings → Online. Without internet, a small built-in list is used.")
        body("\n• Packages: the Package Manager contacts PyPI and Chaquopy to show and download Python packages, and jsDelivr to download JavaScript libraries into the app. Like any website, they can see your internet address.")
        body("\n• Web preview: an HTML page runs inside the app. If the page loads something from the internet (for example a library from a CDN), that request goes to that website.")
        body("\n• Your own programs may use the internet if your code asks for it.")

        head("4. Permission")
        body("Internet (INTERNET) is the only permission CodeHub requests, for the items above. It is never used in the background.")
        body("\nCodeHub does NOT request storage, photos, contacts, camera, microphone, location or notification permissions.")

        head("5. How files are handled")
        body("Projects are kept inside the app's private storage. If you open a file from somewhere else, or save or back up a file outside the app, it happens only through the Android file picker, and only for the files you choose.")

        head("6. Your own server")
        body("Settings → Online lets you enter the address of a different suggestion server, for example one you run yourself. If you do, your code suggestions go to that server and its owner's rules apply.")

        head("7. Removing your data")
        body("Nothing is kept on the server, so there is nothing to delete there. Clearing the app's data or uninstalling CodeHub removes all projects and settings from your phone. Back up your projects first (Settings → Files).")

        head("8. Contact and changes")
        body("Questions or problems: wavoflo@gmail.com (or Settings → About → Report a problem). If this policy changes, the new version appears here in the app.")

        root.addView(ScrollView(this).apply { addView(col) }, lp(MATCH, 0, 1f))
        setContentView(root); fitSystemBars(root)
    }
}
