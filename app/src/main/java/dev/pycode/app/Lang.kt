package dev.pycode.app

/** Languages CodeHub understands. The extension of a file decides its language. */
enum class Lang(val id: String, val label: String, val exts: List<String>) {
    PYTHON("python", "Python", listOf("py", "pyw")),
    HTML("html", "HTML", listOf("html", "htm")),
    CSS("css", "CSS", listOf("css")),
    JS("javascript", "JavaScript", listOf("js", "mjs", "cjs")),
    /** React pages: needs React and Babel from Packages (JavaScript). The editor treats it as JavaScript. */
    JSX("javascript", "JSX (React)", listOf("jsx")),
    SQL("sql", "SQL", listOf("sql")),
    /** C and C++ need a compiler pack from Packages (downloaded once, not part of the app). */
    C("c", "C", listOf("c", "h")),
    CPP("cpp", "C++", listOf("cpp", "cc", "cxx", "hpp", "hh")),
    TS("typescript", "TypeScript", listOf("ts")),
    LUA("lua", "Lua", listOf("lua")),
    PHP("php", "PHP", listOf("php")),
    JSON("json", "JSON", listOf("json")),
    MD("markdown", "Markdown", listOf("md")),
    TEXT("text", "Text", listOf("txt")),
    /** One file for anything: no suggestions, and Run works out from the code what it is (page, script, SQL, Python...). */
    AUTO("auto", "Any language", listOf("hub"));

    val runnable: Boolean get() = this == PYTHON || this == HTML || this == CSS || this == JS || this == JSX || this == SQL || this == C || this == CPP || this == TS || this == LUA || this == PHP || this == AUTO
    val isNative: Boolean get() = this == C || this == CPP || this == TS || this == LUA || this == PHP

    companion object {
        /** Extensions you can pick when creating a file, with a short description, in the order shown. */
        val choices = listOf(
            ".py" to "Python", ".html" to "HTML page", ".css" to "CSS styles", ".js" to "JavaScript", ".jsx" to "React JSX", ".sql" to "SQL (SQLite)",
            ".c" to "C", ".cpp" to "C++", ".ts" to "TypeScript", ".lua" to "Lua", ".php" to "PHP", ".json" to "JSON data", ".md" to "Markdown notes", ".txt" to "Plain text", ".hub" to "Any language (auto)")
        val pickable = choices.map { it.first }
        val allExts: Set<String> = values().flatMap { it.exts }.toSet()

        fun extOf(name: String): String? = if (name.contains('.')) name.substringAfterLast('.').lowercase().ifEmpty { null } else null
        fun of(name: String): Lang { val e = extOf(name) ?: return TEXT; return values().firstOrNull { e in it.exts } ?: TEXT }
        fun hasKnownExt(name: String): Boolean = extOf(name) in allExts
        /** .h / .hpp / .hh files are included by other files and cannot be run on their own. */
        fun isHeader(name: String): Boolean = extOf(name) in setOf("h", "hpp", "hh")

        private val rxHtml = Regex("""^\s*(<!doctype html|<html|<head|<body|<(div|p|h[1-6]|ul|ol|table|form|button|section|header|nav|main|span|a|img|input|script|style|label|canvas)\b)""", RegexOption.IGNORE_CASE)
        private val rxPython = Regex("""(?m)^\s*(def \w+|class \w+.*:|elif .*:|from \w+[\w.]* import |import [\w.]+\s*$|print\(|if .*:\s*$|for .* in .*:\s*$|while .*:\s*$)""")
        private val rxSql = Regex("""(?mi)^\s*(select\b|insert\s+into\b|create\s+(table|index|view)\b|update\s+\w+\s+set\b|delete\s+from\b|drop\s+table\b|alter\s+table\b|pragma\b|with\s+\w+\s+as\b)""")
        private val rxCss = Regex("""(?m)^[^\n{]+\{[^}]*:[^}]*\}""")
        private val rxNotCss = Regex("""\b(function|const|let|var|import|return|if|for)\b""")
        private val rxJs = Regex("""(?m)(console\.log|document\.|window\.|function\s*\w*\s*\(|=>|\b(const|let|var)\s+\w+|addEventListener|alert\(|\)\s*\{|;\s*$)""")

        /** Guesses what a piece of code is. Used by ".hub" (any language) files. */
        fun detect(text: String): Lang {
            val t = text.trim()
            return when {
                t.isEmpty() -> PYTHON
                rxHtml.containsMatchIn(t) -> HTML
                rxPython.containsMatchIn(t) -> PYTHON
                rxSql.containsMatchIn(t) -> SQL
                rxCss.containsMatchIn(t) && !rxNotCss.containsMatchIn(t) -> CSS
                rxJs.containsMatchIn(t) -> JS
                else -> PYTHON
            }
        }
    }
}
