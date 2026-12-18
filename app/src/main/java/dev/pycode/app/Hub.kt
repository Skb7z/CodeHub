package dev.pycode.app

/**
 * ".hub" = one file, many languages. Each part sits in its own tag and the tags can be mixed freely:
 *
 *     <python> ... </python>   <sql> ... </sql>   <c> ... </c>   <cpp> ... </cpp>   <lua> ... </lua>   <php> ... </php>   <ts> ... </ts>
 *     <html> ... </html>   <css> ... </css>   <js> ... </js>
 *
 * Programs (Python, SQL, C, C++, Lua, PHP, TypeScript) run one after another in the order they first appear, and their output
 * goes to the output panel. HTML, CSS and JavaScript are joined into one web page that opens in the preview when the programs are done.
 * A ".hub" file without any tag keeps the old behaviour: CodeHub guesses the language of the whole file.
 */
object Hub {
    class Block(val lang: String, val text: String)
    class Step(val lang: String, val text: String)

    private val names = mapOf(
        "python" to "py", "py" to "py", "sql" to "sql", "html" to "html", "css" to "css", "style" to "css",
        "js" to "js", "javascript" to "js", "script" to "js", "ts" to "ts", "typescript" to "ts",
        "c" to "c", "cpp" to "cpp", "c++" to "cpp", "lua" to "lua", "php" to "php",
    )
    private val programs = setOf("py", "sql", "c", "cpp", "lua", "php", "ts")
    private val openTag = Regex("^\\s*<([A-Za-z+]+)>\\s*$")

    fun hasBlocks(text: String): Boolean = parse(text).isNotEmpty()

    fun parse(text: String): List<Block> {
        val out = ArrayList<Block>()
        val lines = text.replace("\r\n", "\n").split("\n")
        var i = 0
        while (i < lines.size) {
            val m = openTag.find(lines[i])
            val lang = m?.let { names[it.groupValues[1].lowercase()] }
            if (m == null || lang == null) { i++; continue }
            val close = Regex("^\\s*</" + Regex.escape(m.groupValues[1]) + ">\\s*$", RegexOption.IGNORE_CASE)
            val sb = StringBuilder()
            var j = i + 1
            while (j < lines.size && !close.matches(lines[j])) { sb.append(lines[j]).append('\n'); j++ }
            out += Block(lang, sb.toString())
            i = j + 1
        }
        return out
    }

    /** What to run, in order: every program language once (all its blocks joined), then the web page. */
    fun plan(blocks: List<Block>): List<Step> {
        val progs = LinkedHashMap<String, StringBuilder>()
        for (b in blocks) if (b.lang in programs) progs.getOrPut(b.lang) { StringBuilder() }.append(b.text).append('\n')
        val steps = progs.map { Step(it.key, it.value.toString()) }.toMutableList()
        val page = page(blocks)
        if (page != null) steps += Step("page", page)
        else {
            val js = blocks.filter { it.lang == "js" }.joinToString("\n") { it.text }
            if (js.isNotBlank()) steps += Step("js", js)
        }
        return steps
    }

    private fun page(blocks: List<Block>): String? {
        val html = blocks.filter { it.lang == "html" }.joinToString("\n") { it.text }
        val css = blocks.filter { it.lang == "css" }.joinToString("\n") { it.text }
        val js = blocks.filter { it.lang == "js" }.joinToString("\n") { it.text }
        if (html.isBlank() && css.isBlank()) return null
        val style = if (css.isBlank()) "" else "<style>\n$css</style>\n"
        val script = if (js.isBlank()) "" else "<script>\n$js</script>\n"
        val full = Regex("(?is)<html[\\s>]|<!doctype").containsMatchIn(html)
        if (!full) return "<!DOCTYPE html>\n<html>\n<head>\n<meta charset=\"utf-8\">\n<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n$style</head>\n<body>\n$html\n$script</body>\n</html>\n"
        var doc = html
        val head = Regex("(?i)</head>"); val body = Regex("(?i)</body>")
        doc = if (style.isEmpty()) doc else if (head.containsMatchIn(doc)) head.replaceFirst(doc, Regex.escapeReplacement(style + "</head>")) else style + doc
        doc = if (script.isEmpty()) doc else if (body.containsMatchIn(doc)) body.replaceFirst(doc, Regex.escapeReplacement(script + "</body>")) else doc + "\n" + script
        return doc
    }

    fun ext(lang: String): String = when (lang) { "page" -> "html"; else -> lang }
    fun label(lang: String): String = when (lang) {
        "py" -> "Python"; "sql" -> "SQL"; "c" -> "C"; "cpp" -> "C++"; "lua" -> "Lua"; "php" -> "PHP"; "ts" -> "TypeScript"
        "js" -> "JavaScript"; else -> "Web page"
    }
}
