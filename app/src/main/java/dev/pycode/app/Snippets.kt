package dev.pycode.app

import android.app.AlertDialog
import android.content.Context

/** Ready-made pieces of code: pick one and it is typed at the cursor. */
object Snippets {
    class S(val title: String, val code: String)

    private val python = listOf(
        S("for loop", "for i in range(10):\n    print(i)\n"),
        S("while loop", "n = 0\nwhile n < 5:\n    print(n)\n    n += 1\n"),
        S("function (def)", "def name(a, b):\n    return a + b\n"),
        S("class", "class Name:\n    def __init__(self, value):\n        self.value = value\n\n    def show(self):\n        print(self.value)\n"),
        S("if / elif / else", "if x > 0:\n    print(\"positive\")\nelif x == 0:\n    print(\"zero\")\nelse:\n    print(\"negative\")\n"),
        S("try / except", "try:\n    x = int(input(\"Number: \"))\nexcept ValueError:\n    print(\"Not a number\")\n"),
        S("read a file", "with open(\"data.txt\", encoding=\"utf-8\") as f:\n    text = f.read()\nprint(text)\n"),
        S("write a file", "with open(\"out.txt\", \"w\", encoding=\"utf-8\") as f:\n    f.write(\"Hello\\n\")\n"),
        S("list comprehension", "squares = [n * n for n in range(10)]\nprint(squares)\n"),
        S("main guard", "def main():\n    pass\n\n\nif __name__ == \"__main__\":\n    main()\n"),
        S("JSON read / write", "import json\n\ndata = {\"name\": \"CodeHub\"}\nwith open(\"data.json\", \"w\") as f:\n    json.dump(data, f)\nwith open(\"data.json\") as f:\n    print(json.load(f))\n"),
        S("requests: GET", "import requests\n\nr = requests.get(\"https://example.com\")\nprint(r.status_code)\nprint(r.text[:200])\n"),
        S("Flask web page", "from flask import Flask\n\napp = Flask(__name__)\n\n@app.route(\"/\")\ndef home():\n    return \"<h1>Hello</h1>\"\n\napp.run(port=5000)\n"),
        S("http.server page", "from http.server import HTTPServer, BaseHTTPRequestHandler\n\nclass H(BaseHTTPRequestHandler):\n    def do_GET(self):\n        self.send_response(200)\n        self.send_header(\"Content-Type\", \"text/html\")\n        self.end_headers()\n        self.wfile.write(b\"<h1>Hello</h1>\")\n\nHTTPServer((\"127.0.0.1\", 8000), H).serve_forever()\n"),
        S("matplotlib plot", "import matplotlib.pyplot as plt\n\nplt.plot([1, 2, 3], [3, 1, 2])\nplt.title(\"My plot\")\nplt.show()\n"),
        S("Pillow picture", "from PIL import Image, ImageDraw\n\nimg = Image.new(\"RGB\", (300, 200), \"white\")\nImageDraw.Draw(img).rectangle((50, 50, 250, 150), fill=\"red\")\nimg.show()\n"),
    )
    private val html = listOf(
        S("HTML page", "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n  <meta charset=\"UTF-8\">\n  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n  <title>Document</title>\n</head>\n<body>\n  <h1>Hello</h1>\n</body>\n</html>\n"),
        S("button + script", "<button id=\"btn\">Click me</button>\n<p id=\"out\"></p>\n<script>\n  document.getElementById(\"btn\").addEventListener(\"click\", () => {\n    document.getElementById(\"out\").textContent = \"Clicked!\";\n  });\n</script>\n"),
        S("form", "<form>\n  <label>Name <input type=\"text\" name=\"name\"></label>\n  <button type=\"submit\">Send</button>\n</form>\n"),
        S("list", "<ul>\n  <li>One</li>\n  <li>Two</li>\n  <li>Three</li>\n</ul>\n"),
        S("table", "<table border=\"1\">\n  <tr><th>Name</th><th>Age</th></tr>\n  <tr><td>Sam</td><td>20</td></tr>\n</table>\n"),
        S("center with flexbox", "<style>\n  body { display: flex; justify-content: center; align-items: center; min-height: 100vh; margin: 0; }\n</style>\n"),
    )
    private val css = listOf(
        S("center with flexbox", "body {\n  display: flex;\n  justify-content: center;\n  align-items: center;\n  min-height: 100vh;\n  margin: 0;\n}\n"),
        S("button style", ".btn {\n  background: #1f6feb;\n  color: white;\n  border: 0;\n  border-radius: 8px;\n  padding: 10px 18px;\n}\n"),
        S("phone screens (media query)", "@media (max-width: 600px) {\n  body { font-size: 16px; }\n}\n"),
        S("grid of cards", ".grid {\n  display: grid;\n  grid-template-columns: repeat(auto-fill, minmax(140px, 1fr));\n  gap: 12px;\n}\n"),
    )
    private val js = listOf(
        S("function", "function add(a, b) {\n  return a + b;\n}\nconsole.log(add(2, 3));\n"),
        S("arrow function", "const add = (a, b) => a + b;\nconsole.log(add(2, 3));\n"),
        S("for loop", "for (let i = 0; i < 5; i++) {\n  console.log(i);\n}\n"),
        S("array map / filter", "const nums = [1, 2, 3, 4];\nconsole.log(nums.map(n => n * 2));\nconsole.log(nums.filter(n => n % 2 === 0));\n"),
        S("button on the page", "const btn = document.createElement(\"button\");\nbtn.textContent = \"Click me\";\nbtn.addEventListener(\"click\", () => alert(\"Clicked!\"));\ndocument.body.appendChild(btn);\n"),
        S("fetch JSON", "fetch(\"https://example.com/data.json\")\n  .then(r => r.json())\n  .then(data => console.log(data))\n  .catch(e => console.error(e));\n"),
        S("timer", "setTimeout(() => console.log(\"later\"), 1000);\n"),
        S("localStorage", "localStorage.setItem(\"name\", \"CodeHub\");\nconsole.log(localStorage.getItem(\"name\"));\n"),
    )
    private val jsx = listOf(
        S("React component", "function App() {\n  const [count, setCount] = React.useState(0);\n  return (\n    <div>\n      <h1>Count: {count}</h1>\n      <button onClick={() => setCount(count + 1)}>Add</button>\n    </div>\n  );\n}\n\nReactDOM.createRoot(document.getElementById(\"root\")).render(<App />);\n"),
        S("list from an array", "const items = [\"One\", \"Two\", \"Three\"];\nconst List = () => (\n  <ul>\n    {items.map(i => <li key={i}>{i}</li>)}\n  </ul>\n);\n"),
        S("input with state", "function Box() {\n  const [text, setText] = React.useState(\"\");\n  return <input value={text} onChange={e => setText(e.target.value)} />;\n}\n"),
    )
    private val sql = listOf(
        S("create table", "CREATE TABLE people (\n  id INTEGER PRIMARY KEY,\n  name TEXT NOT NULL,\n  age INTEGER\n);\n"),
        S("insert rows", "INSERT INTO people (name, age) VALUES ('Sam', 20), ('Ria', 25);\n"),
        S("select with where", "SELECT name, age FROM people WHERE age > 21 ORDER BY age DESC;\n"),
        S("update", "UPDATE people SET age = 21 WHERE name = 'Sam';\n"),
        S("delete", "DELETE FROM people WHERE id = 1;\n"),
        S("join", "SELECT a.name, b.title\nFROM people a\nJOIN books b ON b.person_id = a.id;\n"),
        S("count / group by", "SELECT age, COUNT(*) AS n FROM people GROUP BY age;\n"),
    )
    private val c = listOf(
        S("hello (C)", "#include <stdio.h>\n\nint main(void) {\n    printf(\"Hello\\n\");\n    return 0;\n}\n"),
        S("for loop (C)", "for (int i = 0; i < 5; i++) {\n    printf(\"%d\\n\", i);\n}\n"),
    )
    private val cpp = listOf(
        S("hello (C++)", "#include <iostream>\n\nint main() {\n    std::cout << \"Hello\" << std::endl;\n    return 0;\n}\n"),
        S("vector loop", "#include <iostream>\n#include <vector>\n\nint main() {\n    std::vector<int> v = {1, 2, 3};\n    for (int n : v) std::cout << n << \"\\n\";\n}\n"),
    )
    private val lua = listOf(S("for loop", "for i = 1, 5 do\n  print(i)\nend\n"), S("function", "local function add(a, b)\n  return a + b\nend\nprint(add(2, 3))\n"))

    fun forLang(l: Lang): List<S> = when (l) {
        Lang.PYTHON -> python; Lang.HTML -> html; Lang.CSS -> css; Lang.JS, Lang.TS -> js; Lang.JSX -> jsx + js; Lang.SQL -> sql
        Lang.C -> c; Lang.CPP -> cpp; Lang.LUA -> lua
        Lang.AUTO -> python + html + js + sql
        else -> emptyList()
    }

    fun show(ctx: Context, lang: Lang, insert: (String) -> Unit) {
        val list = forLang(lang)
        if (list.isEmpty()) { android.widget.Toast.makeText(ctx, "No snippets for " + lang.label + " files yet", android.widget.Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(ctx).setTitle("Snippets - " + lang.label)
            .setItems(list.map { it.title }.toTypedArray()) { _, i -> insert(list[i].code) }
            .setNegativeButton("Cancel", null).show()
    }
}
