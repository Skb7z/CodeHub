"""Run with:  python -m unittest discover -s tests/python   (pure CPython, no Android needed)."""
import json
import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "..", "app", "src", "main", "python"))
import codehub_sql as sql  # noqa: E402


def run(script, db="", width=0):
    r = json.loads(sql.run(script, db, width))
    return r["out"], r["code"]


class SqlRunnerTest(unittest.TestCase):
    def test_create_insert_select(self):
        out, code = run("CREATE TABLE t(id INTEGER, name TEXT);\nINSERT INTO t VALUES (1,'a'),(2,'b');\nSELECT * FROM t;")
        self.assertEqual(code, 0)
        self.assertIn("OK  CREATE", out)
        self.assertIn("(2 rows affected)", out)
        self.assertIn("| 1  | a    |", out)
        self.assertIn("(2 rows)", out)

    def test_comment_before_statement(self):
        out, code = run("-- hello\nCREATE TABLE t(a);\n/* x */ INSERT INTO t VALUES (1);")
        self.assertEqual(code, 0)
        self.assertNotIn("OK  --", out)

    def test_error_stops_and_reports_statement_number(self):
        out, code = run("SELECT 1;\nSELEC oops;\nSELECT 2;")
        self.assertEqual(code, 1)
        self.assertIn("Error in statement 2", out)
        self.assertNotIn("| 2 |", out)

    def test_only_comments(self):
        out, code = run("-- nothing here\n")
        self.assertEqual(code, 0)
        self.assertIn("Nothing to run", out)

    def test_null_and_blob(self):
        out, _ = run("SELECT NULL AS n, x'0102' AS b;")
        self.assertIn("NULL", out)
        self.assertIn("<blob 2 bytes>", out)

    def test_several_statements_on_one_line_and_semicolon_in_text(self):
        out, code = run("CREATE TABLE a(x); INSERT INTO a VALUES ('p;q'); -- c; d\nSELECT x FROM a;")
        self.assertEqual(code, 0)
        self.assertIn("| p;q |", out)

    def test_trigger_body_is_one_statement(self):
        out, code = run("CREATE TABLE l(m); CREATE TABLE t(a);\nCREATE TRIGGER g AFTER INSERT ON t BEGIN INSERT INTO l VALUES ('x'); END;\nINSERT INTO t VALUES (1);\nSELECT * FROM l;")
        self.assertEqual(code, 0)
        self.assertIn("| x |", out)

    def test_persistent_database(self):
        import tempfile
        path = os.path.join(tempfile.mkdtemp(), "d.db")
        run("CREATE TABLE k(v); INSERT INTO k VALUES (7);", path)
        out, code = run("SELECT v FROM k;", path)
        self.assertEqual(code, 0)
        self.assertIn("| 7 |", out)


    def test_bengali_width_counts_visible_cells(self):
        self.assertEqual(sql._width("বাংলা"), 2)      # ব া ং ল া -> two cells
        self.assertEqual(sql._width("ক্ষ"), 1)          # a conjunct is one cell
        self.assertEqual(sql._width("abc"), 3)

    def test_table_fits_narrow_screen(self):
        out, code = run("CREATE TABLE t(id, num, empty_col, raw_bytes); INSERT INTO t VALUES (1, 2.5, NULL, 'hello; world; বাংলা বাংলা বাংলা');\nSELECT * FROM t;", width=32)
        self.assertEqual(code, 0)
        lines = [l for l in out.splitlines() if l.startswith(("+", "|"))]
        self.assertTrue(lines)
        self.assertTrue(all(sql._width(l) <= 32 for l in lines), lines)
        self.assertEqual(len({sql._width(l) for l in lines}), 1)   # every row exactly as wide as the border

    def test_very_wide_table_falls_back_to_vertical(self):
        out, _ = run("SELECT 1 AS a_really_long_column_name, 2 AS another_long_column_name, 3 AS third_long_column_name;", width=20)
        self.assertIn("-[ row 1 ]", out)
        self.assertIn("a_really_long_column_name | 1", out)


if __name__ == "__main__":
    unittest.main()
