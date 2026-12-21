"""Runs a .sql file with SQLite (the sqlite3 module that ships with Python) and returns readable text."""
import csv
import html
import json
import os
import re
import shutil
import sqlite3
import unicodedata

_MAX_ROWS = 500
_MAX_W = 40


def _cell(v):
    if v is None:
        return "NULL"
    if isinstance(v, (bytes, bytearray)):
        return "<blob %d bytes>" % len(v)
    s = str(v).replace("\n", "\\n")
    return s if len(s) <= _MAX_W else s[: _MAX_W - 1] + "…"


def _cw(ch):
    """Terminal cells one character takes: 0 for combining marks / vowel signs / joiners, 2 for wide (CJK, emoji), else 1."""
    cat = unicodedata.category(ch)
    if cat in ("Mn", "Me", "Mc", "Cf"):
        return 0
    if cat in ("Cc", "Cs"):
        return 0
    return 2 if unicodedata.east_asian_width(ch) in ("W", "F") else 1


def _width(s):
    """Visible width of text. A consonant that follows a virama (hasanta) joins the previous one into one conjunct."""
    w, joined = 0, False
    for ch in str(s):
        if joined and unicodedata.category(ch) == "Lo":
            joined = False
            continue
        joined = unicodedata.combining(ch) == 9   # virama (e.g. U+09CD in Bengali)
        w += _cw(ch)
    return w


def _pad(s, w):
    return s + " " * max(0, w - _width(s))


def _clip(s, w):
    """Cuts text to at most w cells (adds an ellipsis when it had to cut)."""
    if _width(s) <= w:
        return s
    out = ""
    for ch in s:
        if _width(out + ch) > max(w - 1, 0):
            break
        out += ch
    return out + "…"


def _vertical(cols, data):
    """Fallback for very wide tables: one block per row, 'column | value' (like psql's expanded mode)."""
    kw = max([_width(c) for c in cols] + [1])
    out = []
    for n, r in enumerate(data, 1):
        out.append("-[ row %d ]" % n)
        for i, c in enumerate(cols):
            out.append("%s | %s" % (_pad(str(c), kw), r[i]))
    return "\n".join(out)


def _table(cols, rows, max_width=0):
    data = [[_cell(c) for c in r] for r in rows]
    w = [max([_width(c)] + [_width(r[i]) for r in data]) for i, c in enumerate(cols)]
    total = lambda ws: sum(ws) + 3 * len(ws) + 1   # '| ' + ' | ' ... + ' |'
    if max_width and max_width > 0 and total(w) > max_width:
        floor = 6
        while total(w) > max_width and max(w) > floor:   # shrink the widest column first
            w[w.index(max(w))] -= 1
        if total(w) > max_width:
            return _vertical(cols, data)
    cols_s = [_clip(str(c), w[i]) for i, c in enumerate(cols)]
    data = [[_clip(r[i], w[i]) for i in range(len(cols))] for r in data]
    line = "+" + "+".join("-" * (x + 2) for x in w) + "+"
    out = [line, "| " + " | ".join(_pad(cols_s[i], w[i]) for i in range(len(cols))) + " |", line]
    for r in data:
        out.append("| " + " | ".join(_pad(r[i], w[i]) for i in range(len(cols))) + " |")
    out.append(line)
    return "\n".join(out)


def _strip_comments(stmt):
    s = re.sub(r"/\*.*?\*/", "", stmt, flags=re.S)
    return re.sub(r"--[^\n]*", "", s)


def _only_comments(stmt):
    return not _strip_comments(stmt).strip().strip(";").strip()


def _split(script):
    """Splits at every ';' that really ends a statement (quotes, comments and trigger bodies are respected)."""
    stmts, buf = [], ""
    for seg in re.split(r"(;)", script):
        buf += seg
        if seg == ";" and sqlite3.complete_statement(buf):
            stmts.append(buf)
            buf = ""
    if buf.strip():
        stmts.append(buf)
    return [x for x in stmts if not _only_comments(x)]


def _write_results(out_dir, results):
    """Writes result.html (a real table for every SELECT) and result.csv into out_dir. Returns the html path."""
    shutil.rmtree(out_dir, ignore_errors=True)
    os.makedirs(out_dir, exist_ok=True)
    parts = []
    for n, (cols, rows, more) in enumerate(results, 1):
        head = "".join("<th>%s</th>" % html.escape(str(c)) for c in cols)
        body = "".join("<tr>" + "".join(_td(v) for v in r) + "</tr>" for r in rows)
        note = "%d row%s%s" % (len(rows), "" if len(rows) == 1 else "s", " (more not shown)" if more else "")
        parts.append("<h3>Result %d <small>%s</small></h3><div class=w><table><tr>%s</tr>%s</table></div>" % (n, note, head, body))
    page = ("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><title>SQL result</title>"
            "<style>body{font-family:sans-serif;margin:10px;color:#1f2328}h3{margin:16px 0 6px}small{font-weight:normal;color:#656d76}.w{overflow-x:auto}"
            "table{border-collapse:collapse;font-size:14px}th,td{border:1px solid #d0d7de;padding:5px 10px;text-align:left;white-space:nowrap}"
            "th{background:#eef1f4}tr:nth-child(even) td{background:#f8f9fa}.n{color:#8c959f;font-style:italic}</style></head><body>%s</body></html>") % "".join(parts)
    path = os.path.join(out_dir, "result.html")
    with open(path, "w", encoding="utf-8") as f:
        f.write(page)
    with open(os.path.join(out_dir, "result.csv"), "w", encoding="utf-8", newline="") as f:
        w = csv.writer(f)
        for k, (cols, rows, _more) in enumerate(results):
            if k:
                w.writerow([])
            w.writerow(cols)
            for r in rows:
                w.writerow(["" if v is None else (v.hex() if isinstance(v, (bytes, bytearray)) else v) for v in r])
    return path


def _td(v):
    if v is None:
        return "<td class=n>NULL</td>"
    if isinstance(v, (bytes, bytearray)):
        return "<td class=n>&lt;blob %d bytes&gt;</td>" % len(v)
    return "<td>%s</td>" % html.escape(str(v))


def run(script, db_path="", max_width=0, out_dir=""):
    """Executes every statement. Returns JSON: {"out": text, "code": 0 or 1, "page": path of result.html when there were result tables}."""
    out, code = [], 0
    results = []
    try:
        conn = sqlite3.connect(db_path or ":memory:")
    except sqlite3.Error as e:
        return json.dumps({"out": "Cannot open database: %s\n" % e, "code": 1})
    try:
        stmts = _split(script)
        if not stmts:
            return json.dumps({"out": "Nothing to run: the file has no SQL statements.\n", "code": 0})
        for n, st in enumerate(stmts, 1):
            try:
                cur = conn.execute(st)
                if cur.description:
                    cols = [d[0] for d in cur.description]
                    rows = cur.fetchmany(_MAX_ROWS + 1)
                    more = len(rows) > _MAX_ROWS
                    rows = rows[:_MAX_ROWS]
                    results.append((cols, rows, more))
                    out.append(_table(cols, rows, int(max_width or 0)))
                    out.append("(%d row%s%s)\n" % (len(rows), "" if len(rows) == 1 else "s", ", more not shown" if more else ""))
                else:
                    clean = _strip_comments(st).strip()
                    kind = clean.split(None, 1)[0].upper().rstrip(";") if clean else "SQL"
                    msg = "OK  %s" % kind
                    if kind in ("INSERT", "UPDATE", "DELETE", "REPLACE") and cur.rowcount >= 0:
                        msg += "  (%d row%s affected)" % (cur.rowcount, "" if cur.rowcount == 1 else "s")
                    out.append(msg + "\n")
            except sqlite3.Error as e:
                out.append("Error in statement %d: %s\n    %s\n" % (n, e, " ".join(st.split())[:200]))
                code = 1
                break
        conn.commit()
    finally:
        conn.close()
    page = ""
    if out_dir and results:
        try:
            page = _write_results(out_dir, results)
        except Exception:  # noqa  (the text result is still there)
            page = ""
    return json.dumps({"out": "\n".join(out), "code": code, "page": page})
