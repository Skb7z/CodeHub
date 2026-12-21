package dev.pycode.app

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

/** Welcome page shown from the first screen: what CodeHub offers, who made it, how it treats your data, and its license. */
class PrivacyActivity : AppCompatActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val root = linear(this).apply { setBackgroundColor(color(R.color.bg_main)) }

        // top bar with a back button
        val bar = linear(this, false).apply { gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(color(R.color.bg_secondary)); pad(6, 0, 16, 0) }
        bar.addView(backButton { finish() }, lp(dp(52), dp(52)))
        bar.addView(label(this, "Privacy Policy", 18f).apply { setTypeface(typeface, Typeface.BOLD) })
        root.addView(bar, lp(MATCH, dp(52)))

        val col = linear(this).apply { pad(18, 18, 18, 36) }

        fun card(): LinearLayout = linear(this).apply {
            pad(16, 14, 16, 14)
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(color(R.color.bg_secondary)); setStroke(dp(1), color(R.color.border)) }
        }
        fun gap(h: Int = 12) = col.addView(View(this), lp(MATCH, dp(h)))
        fun head(t: String, hex: String = "#35D6A0") = col.addView(label(this, t.uppercase(), 12.5f, R.color.accent).apply {
            setTypeface(typeface, Typeface.BOLD); letterSpacing = 0.14f; setTextColor(Color.parseColor(hex)); pad(4, 22, 4, 8)
        })
        fun para(parent: LinearLayout, t: String, c: Int = R.color.text_secondary, size: Float = 14f) =
            parent.addView(label(this, t, size, c).apply { setLineSpacing(dp(3).toFloat(), 1f) })
        fun feature(parent: LinearLayout, title: String, desc: String) {
            val r = linear(this, false).apply { pad(0, 6, 0, 6) }
            r.addView(label(this, "✦", 13f, R.color.accent).apply { pad(0, 1, 10, 0) })
            val c = linear(this)
            c.addView(label(this, title, 14.5f).apply { setTypeface(typeface, Typeface.BOLD) })
            c.addView(label(this, desc, 13f, R.color.text_secondary).apply { setLineSpacing(dp(2).toFloat(), 1f) })
            r.addView(c, lp(0, WRAP, 1f)); parent.addView(r)
        }

        fun openUrl(u: String) { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (_: Exception) { Toast.makeText(this, "No app found to open this link", Toast.LENGTH_SHORT).show() } }
        fun member(parent: LinearLayout, name: String, user: String) {
            val r = linear(this, false).apply {
                gravity = Gravity.CENTER_VERTICAL; pad(14, 12, 14, 12); isClickable = true
                background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(color(R.color.bg_panel)); setStroke(dp(1), color(R.color.border)) }
                setOnClickListener { openUrl("https://github.com/$user") }
            }
            val c = linear(this)
            c.addView(label(this, name, 15f).apply { setTypeface(typeface, Typeface.BOLD) })
            c.addView(label(this, "github.com/$user", 12.5f, R.color.text_secondary))
            r.addView(c, lp(0, WRAP, 1f))
            r.addView(label(this, "GitHub  ↗", 13f, R.color.accent).apply { setTypeface(typeface, Typeface.BOLD) })
            parent.addView(r, lp(MATCH, WRAP).apply { topMargin = dp(10) })
        }
        fun button(parent: LinearLayout, text: String, url: String) {
            parent.addView(label(this, text, 14f, R.color.accent).apply {
                setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER; pad(14, 12, 14, 12); isClickable = true
                background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(Color.parseColor("#1435D6A0")); setStroke(dp(1), Color.parseColor("#5535D6A0")) }
                setOnClickListener { openUrl(url) }
            }, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        }

        // ---- hero
        val hero = linear(this).apply {
            pad(20, 22, 20, 22)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.parseColor("#12352C"), Color.parseColor("#0F2A3D"))).apply { cornerRadius = dp(20).toFloat(); setStroke(dp(1), Color.parseColor("#2A5A52")) }
        }
        hero.addView(label(this, "CodeHub", 26f).apply { setTypeface(typeface, Typeface.BOLD) })
        hero.addView(label(this, "A complete code studio in your pocket.", 14.5f, R.color.accent).apply { pad(0, 2, 0, 10) })
        para(hero, "Write, run and preview code anywhere — beautifully, privately and with no account. This page introduces everything CodeHub offers and explains, in plain words, how it treats your data.", R.color.text, 13.5f)
        col.addView(hero)

        // ---- 1. features
        head("1 · Everything CodeHub gives you")
        val f1 = card()
        feature(f1, "Write & run in many languages", "Python, SQL (SQLite), HTML, CSS and JavaScript run right on your phone. C, C++, TypeScript, Lua and PHP are one tap away through add-on packs.")
        feature(f1, "One file, many languages (.hub)", "Write Python, SQL, HTML, CSS, JavaScript, C, C++, Lua, PHP and TypeScript together in a single file. Press Run and every part runs in its own language.")
        feature(f1, "Premium code editor", "Syntax highlighting, line numbers, code folding, indentation guides, current-line highlight, bracket and quote auto-close, auto indent, find & replace, go to line and format code.")
        feature(f1, "Smart suggestions", "Fast, context-aware autocomplete for your language, with a built-in word list that keeps working offline.")
        feature(f1, "Live web preview", "See your HTML, CSS and JavaScript come alive instantly inside the app.")
        feature(f1, "Script view", "See your code and its result at the same time: output above in portrait, side by side in landscape. Web designs are shrunk to fit so the whole page is visible.")
        feature(f1, "Live preview, your way", "Switch the preview between Default (Device) and Desktop Mode to see how a page looks on a phone or a computer.")
        feature(f1, "Built-in debugger", "Run & Debug from the ⋮ menu — breakpoints, step through code, variables, call stack and watch expressions.")
        feature(f1, "Package Manager", "Browse and install Python packages such as NumPy, Pandas, Matplotlib, Requests, Flask and more, plus popular JavaScript libraries like React, Vue, Chart.js, Three.js and Bootstrap — with search for anything else.")
        feature(f1, "Projects & files", "Multiple projects, folders, tabs, recent files, project search, rename, duplicate, export, entry-point selection and ready-made project templates.")
        feature(f1, "Safe by design", "Auto save, crash recovery, a safety copy before overwrite or delete, and one-tap ZIP backup and restore for all your projects.")
        feature(f1, "Color Picker", "Pick and copy color codes without leaving your code.")
        feature(f1, "Command Palette & shortcuts", "Full external-keyboard support with Ctrl+S, F5, Ctrl+Shift+P and many more — every shortcut can be customized. An extra-keys bar helps on the on-screen keyboard.")
        feature(f1, "Personalize everything", "Beautiful dark themes (CodeHub Dark, GitHub Dark, Monokai), editor fonts, font size, line spacing, tab size and many more options.")
        feature(f1, "Offline first", "Writing, saving, running Python and SQL and previewing pages need no internet at all.")
        col.addView(f1)

        // ---- 2. privacy
        head("2 · Your privacy", "#2FB8E6")
        val p = card()
        feature(p, "No account, no ads, no tracking", "CodeHub never asks you to sign up, never shows advertising and never tracks you.")
        feature(p, "Your files stay on your phone", "Projects, files and settings live inside the app on your device. Python programs and SQL scripts run on your phone.")
        feature(p, "Code suggestions (optional)", "While you type, the language and the code around your cursor (at most about 15,000 characters) are sent to the CodeHub suggestion server to answer with suggestions. The server does not store or log your code. Turn this off any time in Settings → Online; without internet a small built-in list is used.")
        feature(p, "Packages & libraries", "The Package Manager contacts PyPI and Chaquopy for Python packages, and jsDelivr for JavaScript libraries. Like any website, they can see your internet address.")
        feature(p, "Package logos", "The Package Manager shows each package's own logo. It is downloaded once from Google's icon service (the address of the package's website is sent) and kept on your phone. Without internet the app's own drawings are shown.")
        feature(p, "Web preview & your own programs", "If your web page or program loads something from the internet (for example a CDN library), that request goes to that website.")
        feature(p, "Your own server", "In Settings → Online you can enter a different suggestion server. If you do, suggestions go there and its owner's rules apply.")
        col.addView(p)

        // ---- 3. permission
        head("3 · Permission", "#FFB347")
        val pm = card()
        para(pm, "Internet is the only permission CodeHub requests, and it is never used in the background.")
        para(pm, "\nCodeHub does NOT ask for storage, photos, contacts, camera, microphone, location or notifications. Files outside the app are opened or saved only through the Android file picker, and only the ones you choose.")
        para(pm, "\nGood to know: programs you run (Python, C, C++, PHP and the others) work with the same access as CodeHub itself, including its own files. Run only code you trust.")
        col.addView(pm)

        // ---- 4. your data
        head("4 · Control over your data", "#A78BFA")
        val d = card()
        para(d, "Nothing about you is kept on any server, so there is nothing to delete there. Clearing the app's data or uninstalling CodeHub removes every project and setting from your phone — back up first from Settings → Files.")
        col.addView(d)

        // ---- 5. team
        head("5 · The team", "#FF7AC6")
        val t = card()
        para(t, "CodeHub is built with care by the team wavoflo.", R.color.text, 14.5f)
        member(t, "Sakib Ahammed", "skb7z")
        member(t, "Akhil Rashed", "akhil-rashed")
        col.addView(t)

        // ---- 6. license
        head("6 · License", "#35D6A0")
        val l = card()
        para(l, "CodeHub is developed by Sakib Ahammed and Akhil Rashed under wavoflo.", R.color.text)
        para(l, "\nThis project is licensed under the GNU General Public License v3.0 (GPLv3). See the LICENSE file for the full license text.")
        para(l, "\nFor questions or licensing inquiries, contact: wavoflo@gmail.com")
        button(l, "Email  wavoflo@gmail.com", "mailto:wavoflo@gmail.com")
        col.addView(l)

        head("7 · Contact & changes", "#94A3B8")
        val c = card()
        para(c, "Questions or problems: wavoflo@gmail.com (or Settings → About → Report a problem). If this policy changes, the new version appears here in the app.")
        col.addView(c)

        root.addView(ScrollView(this).apply { addView(col) }, lp(MATCH, 0, 1f))
        setContentView(root); fitSystemBars(root)
    }
}
