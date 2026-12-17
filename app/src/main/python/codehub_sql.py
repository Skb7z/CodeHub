"""Runs a .sql file with SQLite (the sqlite3 module that ships with Python) and returns readable text."""
import json
import os
import re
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


def run(script, db_path="", max_width=0):
    """Executes every statement. Returns JSON: {"out": text, "code": 0 or 1}."""
    out, code = [], 0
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
    return json.dumps({"out": "\n".join(out), "code": code})
