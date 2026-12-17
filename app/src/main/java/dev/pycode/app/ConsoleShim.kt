package dev.pycode.app

import android.content.Context

/**
 * Script (assets/console-shim.js) placed first in every page of the preview. The WebView turns console.log arguments
 * into text with plain String(x), so objects came out as "[object Object]". The script formats every argument first
 * (objects, arrays, Map and Set, Error, circular references) and hands ONE readable string to the real console.
 */
object ConsoleShim {
    @Volatile private var cached: String? = null

    /** The script element, ready to place inside the page. Empty if the asset cannot be read (the page then simply works as before). */
    fun tag(ctx: Context): String {
        var js = cached
        if (js == null) {
            js = try { ctx.assets.open("console-shim.js").bufferedReader(Charsets.UTF_8).use { it.readText() } } catch (e: Exception) { "" }
            cached = js
        }
        return if (js.isEmpty()) "" else "<script>" + js + "</script>"
    }

    /** Puts the script into an HTML page, right after the opening head tag so it runs before the page's own scripts. */
    fun inject(ctx: Context, html: String): String {
        val t = tag(ctx)
        if (t.isEmpty()) return html
        val patterns = listOf("<head[^>]*>", "<html[^>]*>", "<!doctype[^>]*>")
        for (pat in patterns) {
            val m = Regex(pat, RegexOption.IGNORE_CASE).find(html)
            if (m != null) {
                val at = m.range.last + 1
                return html.substring(0, at) + t + html.substring(at)
            }
        }
        return t + html
    }
}
