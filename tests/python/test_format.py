import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "..", "app", "src", "main", "python"))
import codehub_format as f  # noqa: E402


class FormatTests(unittest.TestCase):
    def test_js_indents_by_brackets_and_keeps_strings(self):
        src = "function a(x){\nif(x){\nreturn [1,\n2];\n}\nconst s = `a\n  b ${x}`;\nitems.map(i=>{\nreturn i;\n}).x();\n}\n"
        out = f.format_js(src)
        self.assertIn("  if(x){\n    return [1,\n      2];\n  }\n", out)
        self.assertIn("`a\n  b ${x}`;", out)           # the template string is untouched
        self.assertIn("  items.map(i=>{\n    return i;\n  }).x();", out)

    def test_js_regex_and_comments_do_not_count_as_brackets(self):
        out = f.format_js("if (1) {\n// {\nx = /[{]/.test(\"}\");\n}\n")
        self.assertIn("  // {\n  x = /[{]/.test(\"}\");\n}\n", out)

    def test_js_unbalanced_is_refused(self):
        with self.assertRaises(ValueError):
            f.format_js("function a() {")

    def test_css(self):
        out = f.format_css("a:hover,b{color:red;margin :0}@media (max-width:600px){p{x:url(data:a;b)}}")
        self.assertIn("a:hover,\nb {\n  color: red;\n  margin: 0\n}", out)
        self.assertIn("@media (max-width:600px) {\n  p {\n    x: url(data:a;b)\n  }\n}", out)

    def test_html_nesting_multiline_tag_and_optional_end_tags(self):
        out = f.format_html("<html>\n<body>\n<div a=1\nb=2>\n<ul>\n<li>One\n<li>Two\n</ul>\n</div>\n</body>\n</html>\n")
        self.assertIn("    <div a=1\n      b=2>\n      <ul>\n        <li>One\n        <li>Two\n      </ul>\n    </div>", out)

    def test_html_script_text_is_kept(self):
        src = "<body>\n<script>\nif (1) {\n  x();\n}\n</script>\n</body>\n"
        self.assertIn("<script>\nif (1) {\n  x();\n}\n  </script>", f.format_html(src))

    def test_json(self):
        self.assertEqual(f.format_json('{"a":[1]}'), '{\n  "a": [\n    1\n  ]\n}\n')
        with self.assertRaises(ValueError):
            f.format_json("{oops")

    def test_dispatch(self):
        with self.assertRaises(ValueError):
            f.format_web("sql", "select 1")


if __name__ == "__main__":
    unittest.main()
