"""Run with:  python -m unittest discover -s tests   (from the server folder)"""
import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from engine import complete  # noqa: E402


def labels(lang, code):
    pos = code.index("|")
    r = complete(lang, code.replace("|", "", 1), pos)
    return [i["label"] for i in r["items"]]


class EngineTest(unittest.TestCase):
    def test_css_property(self):
        self.assertIn("color", labels("css", "body {\n  col|\n}"))

    def test_css_value(self):
        self.assertIn("flex", labels("css", "div { display: fl| }"))

    def test_html_tag_and_attr(self):
        self.assertIn("div", labels("html", "<di|"))
        self.assertIn("type", labels("html", "<input ty|"))

    def test_html_embedded_css(self):
        self.assertIn("color", labels("html", "<style>p { col| }</style>"))

    def test_js_members(self):
        self.assertIn("log", labels("javascript", "console.l|"))
        self.assertIn("document", labels("javascript", "doc|"))
        self.assertIn("getElementById", labels("javascript", "document.getE|"))

    def test_sql_columns(self):
        self.assertIn("name", labels("sql", "CREATE TABLE u (id INTEGER, name TEXT);\nSELECT na| FROM u;"))

    def test_unknown_language(self):
        self.assertEqual(labels("ruby", "x|"), [])


if __name__ == "__main__":
    unittest.main()
