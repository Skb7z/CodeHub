"""Suggestion engine: Python (Jedi), JavaScript, HTML, CSS and SQL. Pure functions: (language, code, cursor) -> items."""
import builtins
import keyword
import re

from data import webdata as D

try:  # Jedi gives real Python completions (modules, members, your own code). Optional: without it a word list is used.
    import jedi
except Exception:  # noqa
    jedi = None

MAX_ITEMS = 80


def item(label, type_="text", detail=""):
    return {"label": label, "type": type_, "detail": detail}


def _prefix(before, rx=r"[\w$-]*$"):
    return re.search(rx, before).group(0)


def _filter(items, prefix):
    lp = prefix.lower()
    seen, out = set(), []
    for it in items:
        lab = it["label"]
        if lab == prefix or lab in seen or not lab.lower().startswith(lp):
            continue
        seen.add(lab)
        out.append(it)
    out.sort(key=lambda i: (not i["label"].startswith(prefix), i["label"].startswith("_"), len(i["label"]), i["label"].lower()))
    return out[:MAX_ITEMS]


def _result(pos, prefix, items):
    return {"from": pos - len(prefix), "items": _filter(items, prefix)}


def _empty(pos):
    return {"from": pos, "items": []}


# ================================================================================================ Python
_JEDI_TYPES = {"module": "module", "class": "class", "instance": "variable", "function": "function", "param": "variable",
               "path": "text", "keyword": "keyword", "property": "property", "statement": "variable"}


def py_complete(code, pos):
    line = code.count("\n", 0, pos) + 1
    col = pos - (code.rfind("\n", 0, pos) + 1)
    before_line = code[code.rfind("\n", 0, pos) + 1:pos]
    if re.match(r"^\s*#", before_line):
        return _empty(pos)
    if jedi is not None:
        try:
            comps = jedi.Script(code).complete(line, col)
        except Exception:  # noqa
            comps = []
        if not comps:
            return _empty(pos)
        plen = comps[0].get_completion_prefix_length()
        items = []
        for c in comps:
            mod = c.module_name if c.module_name and c.module_name != "__main__" else ("this file" if c.type != "keyword" else "keyword")
            items.append(item(c.name, _JEDI_TYPES.get(c.type, "text"), mod if c.type not in ("keyword",) else "keyword"))
        items.sort(key=lambda i: i["label"].startswith("_"))
        return {"from": pos - plen, "items": items[:MAX_ITEMS]}
    # no Jedi installed: keywords, built-ins and names defined in the file
    before = code[:pos]
    prefix = _prefix(before, r"[A-Za-z_]\w*$")
    if not prefix or re.search(r"[\w)\]]\.\w*$", before):   # member access needs Jedi
        return _empty(pos)
    items = [item(k, "keyword", "keyword") for k in keyword.kwlist]
    for n in dir(builtins):
        if not n.startswith("_"):
            obj = getattr(builtins, n)
            items.append(item(n, "class" if isinstance(obj, type) else "function" if callable(obj) else "constant", "built-in"))
    for m in re.finditer(r"^\s*(?:def|class)\s+([A-Za-z_]\w*)|^\s*([A-Za-z_]\w*)\s*=", code, re.M):
        items.append(item(m.group(1) or m.group(2), "function" if m.group(1) else "variable", "this file"))
    return _result(pos, prefix, items)


# ================================================================================================ CSS
def _css_state(before):
    s = re.sub(r"/\*.*?(\*/|$)", lambda m: " " * len(m.group(0)), before, flags=re.S)
    stack, start, instr = [], 0, None
    for i, ch in enumerate(s):
        if instr:
            if ch == instr:
                instr = None
            continue
        if ch in "\"'":
            instr = ch
        elif ch == "{":
            pre = s[start:i].strip().lower()
            if re.match(r"@(media|supports|layer|container|document)", pre):
                stack.append("group")
            elif "keyframes" in pre:
                stack.append("keyframes")
            else:
                stack.append("decl")
            start = i + 1
        elif ch == "}":
            if stack:
                stack.pop()
            start = i + 1
        elif ch == ";":
            start = i + 1
    return stack, s[start:]


def css_decl(cur, code):
    """cur = text of the current declaration, e.g. 'color: re'. Returns (prefix, items)."""
    if ":" in cur:
        prop = cur.split(":", 1)[0].strip().lower()
        value = cur.split(":", 1)[1]
        prefix = _prefix(value, r"[\w#.%-]*$")
        if re.search(r"var\(\s*[\w-]*$", value):
            names = sorted(set(re.findall(r"(--[\w-]+)\s*:", code)))
            p = _prefix(value, r"[\w-]*$")
            return p, [item(n, "variable", "custom property") for n in names]
        items = [item(v, "value", prop) for v in D.CSS_VALUES.get(prop, [])]
        items += [item(v, "value", "all properties") for v in D._GLOBAL_VALUES]
        if prop not in D.CSS_VALUES or prop in ("width", "height", "margin", "padding", "background", "transform", "transition", "box-shadow", "font-size"):
            items += [item(f, "function", "function") for f in D.CSS_FUNCS]
        return prefix, items
    prefix = _prefix(cur, r"[\w-]*$")
    items = [item(p, "property", "property") for p in D.CSS_PROPS]
    items += [item(n, "property", "custom property") for n in sorted(set(re.findall(r"(--[\w-]+)\s*:", code)))]
    return prefix, items


def css_complete(code, pos):
    before = code[:pos]
    stack, cur = _css_state(before)
    if stack and stack[-1] == "decl":
        prefix, items = css_decl(cur, code)
        return _result(pos, prefix, items)
    if stack and stack[-1] == "keyframes":
        return _result(pos, _prefix(cur, r"[\w%.-]*$"), [item("from", "keyword"), item("to", "keyword")] + [item(f"{n}%", "keyword") for n in (0, 25, 50, 75, 100)])
    # selector level
    m = re.search(r"@[\w-]*$", cur)
    if m:
        return _result(pos, m.group(0), [item(a, "keyword", "at-rule") for a in D.CSS_AT])
    m = re.search(r"::?([\w-]*)$", cur)
    if m:
        return _result(pos, m.group(1), [item(p, "keyword", "pseudo") for p in D.CSS_PSEUDO])
    m = re.search(r"\.([\w-]*)$", cur)
    if m:
        return _result(pos, m.group(1), [item(c, "class", "class") for c in sorted(set(re.findall(r"\.([A-Za-z_][\w-]*)\s*[{,:.\[> +~]", code)))])
    m = re.search(r"#([\w-]*)$", cur)
    if m:
        return _result(pos, m.group(1), [item(c, "variable", "id") for c in sorted(set(re.findall(r"#([A-Za-z_][\w-]*)\s*[{,:.\[> +~]", code)))])
    prefix = _prefix(cur, r"[\w-]*$")
    return _result(pos, prefix, [item(t, "tag", "element") for t in D.HTML_TAGS])


# ================================================================================================ JavaScript (browser)
_PROPS = set("""length size body head title cookie documentElement href hostname pathname search hash origin protocol userAgent language languages onLine
clipboard geolocation platform arch sep delimiter EOL argv env version versions pid promises innerWidth innerHeight location localStorage sessionStorage
document history navigator PI E MAX_SAFE_INTEGER MIN_SAFE_INTEGER EPSILON stdout stderr stdin classList className id innerHTML innerText textContent value
style children firstChild lastChild parentElement nextElementSibling previousElementSibling dataset checked disabled hidden src source flags global lastIndex
readyState forms images""".split())

_CALL_TYPES = {
    "getElementById": "element", "querySelector": "element", "createElement": "element", "closest": "element",
    "querySelectorAll": "nodelist", "getElementsByClassName": "nodelist", "getElementsByTagName": "nodelist",
    "fetch": "promise", "split": "array", "map": "array", "filter": "array", "slice": "array", "concat": "array", "sort": "array", "keys": "array",
    "values": "array", "entries": "array", "stringify": "string", "trim": "string", "toLowerCase": "string", "toUpperCase": "string",
    "toFixed": "string", "join": "string", "parseInt": "number", "parseFloat": "number", "Number": "number", "String": "string",
}


def _infer(expr):
    e = expr.strip()
    if not e:
        return "any"
    if e[0] in "'\"`":
        return "string"
    if e[0] == "[":
        return "array"
    if e[0].isdigit():
        return "number"
    if e[0] == "/":
        return "regexp"
    m = re.match(r"(?:await\s+)?new\s+(\w+)", e)
    if m:
        return {"Map": "map", "Set": "set", "Date": "date", "Promise": "promise", "RegExp": "regexp", "Array": "array"}.get(m.group(1), "any")
    m = re.match(r"[\w$.]*?\.?(\w+)\s*\(", e)
    if m and m.group(1) in _CALL_TYPES:
        return _CALL_TYPES[m.group(1)]
    return "any"


def _in_string_or_comment(line):
    q = None
    i = 0
    while i < len(line):
        ch = line[i]
        if q:
            if ch == "\\":
                i += 1
            elif ch == q:
                q = None
        elif ch in "\"'`":
            q = ch
        elif line.startswith("//", i):
            return True
        i += 1
    return q is not None


def _member_items(name, kind_hint=None):
    out = []
    for n in D.MEMBERS.get(name, []):
        t = "constant" if n.isupper() or n in ("PI", "E") else ("property" if n in _PROPS else "method")
        out.append(item(n, t, name))
    return out


def js_complete(code, pos):
    before = code[:pos]
    line_before = before[before.rfind("\n") + 1:]
    if _in_string_or_comment(line_before):
        return _empty(pos)
    m = re.search(r"([\w$)\]]+)\s*\??\.([\w$]*)$", before)
    if m:
        prefix = m.group(2)
        recv = before[:m.start(2)].rstrip("?. \t")
        items = []
        if recv.endswith(")"):
            mc = re.search(r"([\w$.]+)\s*\((?:[^()]|\([^()]*\))*\)\s*$", recv)
            t = _CALL_TYPES.get(mc.group(1).split(".")[-1], "any") if mc else "any"
            items = [item(n, "property" if n in _PROPS else "method", t) for n in D.INSTANCE_MEMBERS.get(t, D.INSTANCE_MEMBERS["any"])]
        elif recv.endswith("]"):
            items = [item(n, "property" if n in _PROPS else "method", "array") for n in D.INSTANCE_MEMBERS["array"]]
        else:
            nm = re.search(r"([A-Za-z_$][\w$]*)$", recv)
            name = nm.group(1) if nm else ""
            if name in D.MEMBERS:
                items = _member_items(name)
            else:
                dm = re.search(r"(?:const|let|var)\s+" + re.escape(name) + r"\s*=\s*([^\n;]*)", code) if name else None
                t = _infer(dm.group(1)) if dm else "any"
                items = [item(n, "property" if n in _PROPS else "method", t if t != "any" else "value") for n in D.INSTANCE_MEMBERS.get(t, D.INSTANCE_MEMBERS["any"])]
        return _result(pos, prefix, items)
    prefix = _prefix(before, r"[A-Za-z_$][\w$]*$")
    if not prefix:
        return _empty(pos)
    items = []
    for mm in re.finditer(r"\bfunction\s+([A-Za-z_$][\w$]*)|\bclass\s+([A-Za-z_$][\w$]*)|\b(?:const|let|var)\s+([A-Za-z_$][\w$]*)", code):
        nm = mm.group(1) or mm.group(2) or mm.group(3)
        items.append(item(nm, "function" if mm.group(1) else "class" if mm.group(2) else "variable", "this file"))
    items += [item(k, "keyword", "keyword") for k in D.JS_KEYWORDS]
    items += [item(g, "variable", "global") for g in D.JS_GLOBALS]
    return _result(pos, prefix, items)


# ================================================================================================ HTML
def _open_tags(before):
    stack = []
    for m in re.finditer(r"<(/?)([A-Za-z][\w-]*)([^<>]*?)(/?)>", before):
        closing, name, _, selfclose = m.group(1), m.group(2).lower(), m.group(3), m.group(4)
        if closing:
            while stack and stack[-1] != name:
                stack.pop()
            if stack:
                stack.pop()
        elif not selfclose and name not in D.HTML_VOID:
            stack.append(name)
    return stack


def html_complete(code, pos):
    before = code[:pos]
    for tag, fn in (("style", css_complete), ("script", js_complete)):
        opens = list(re.finditer(r"<%s\b[^>]*>" % tag, before, re.I))
        if opens and not re.search(r"</%s" % tag, before[opens[-1].end():], re.I):
            if tag == "script" and re.search(r"src\s*=", opens[-1].group(0), re.I):
                return _empty(pos)
            start = opens[-1].end()
            r = fn(code[start:], pos - start)
            r["from"] += start
            return r
    lt = before.rfind("<")
    if lt < 0 or ">" in before[lt:]:
        return _empty(pos)
    tag_text = before[lt + 1:]
    if tag_text.startswith("!") or tag_text.startswith("?"):
        return _empty(pos)
    if tag_text.startswith("/"):
        prefix = tag_text[1:]
        if not re.fullmatch(r"[\w-]*", prefix):
            return _empty(pos)
        names = list(reversed(_open_tags(before[:lt])))
        return _result(pos, prefix, [{**item(n, "tag", "close tag"), "apply": n + ">"} for n in names] or [item(t, "tag", "tag") for t in D.HTML_TAGS])
    if re.fullmatch(r"[\w-]*", tag_text):
        return _result(pos, tag_text, [item(t, "tag", "void tag" if t in D.HTML_VOID else "tag") for t in D.HTML_TAGS])
    tag = re.match(r"([\w-]+)", tag_text).group(1).lower()
    vm = re.search(r"([\w:-]+)\s*=\s*(\"([^\"]*)|'([^']*)|([^\s\"'>]*))$", tag_text)
    if vm:
        attr = vm.group(1).lower()
        val = vm.group(3) if vm.group(3) is not None else vm.group(4) if vm.group(4) is not None else vm.group(5) or ""
        if attr == "style":
            cur = val.split(";")[-1]
            prefix, items = css_decl(cur, code)
            return _result(pos, prefix, items)
        if attr == "class":
            prefix = _prefix(val, r"[\w-]*$")
            return _result(pos, prefix, [item(c, "class", "class") for c in sorted(set(re.findall(r"\.([A-Za-z_][\w-]*)", code)))])
        vals = D.HTML_VALUES.get((tag, attr)) or D.HTML_VALUES.get(("*", attr)) or []
        prefix = _prefix(val, r"[\w./:#-]*$") if attr not in ("content",) else val
        return _result(pos, prefix, [item(v, "value", attr) for v in vals])
    prefix = _prefix(tag_text, r"[\w:-]*$")
    used = set(re.findall(r"([\w:-]+)\s*=", tag_text))
    names = D.HTML_ATTRS.get(tag, []) + D.HTML_GLOBAL_ATTRS + D.HTML_EVENTS
    return _result(pos, prefix, [item(a, "attribute", tag if a in D.HTML_ATTRS.get(tag, []) else "attribute") for a in names if a not in used])


# ================================================================================================ SQL
_SQL_NOT_ALIAS = {"WHERE", "JOIN", "ON", "LEFT", "RIGHT", "INNER", "OUTER", "CROSS", "GROUP", "ORDER", "LIMIT", "HAVING", "UNION", "SET", "USING", "FULL", "NATURAL"}


def _split_top(s):
    out, depth, cur = [], 0, ""
    for ch in s:
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
        if ch == "," and depth == 0:
            out.append(cur)
            cur = ""
        else:
            cur += ch
    if cur.strip():
        out.append(cur)
    return out


def _sql_tables(code):
    tables = {}
    for m in re.finditer(r"CREATE\s+(?:TEMP\w*\s+)?TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?[`\"\[]?(\w+)[`\"\]]?\s*\((.*?)\)\s*;", code, re.I | re.S):
        cols = []
        for part in _split_top(m.group(2)):
            w = re.match(r"\s*[`\"\[]?(\w+)", part)
            if w and w.group(1).upper() not in ("PRIMARY", "FOREIGN", "UNIQUE", "CHECK", "CONSTRAINT"):
                cols.append(w.group(1))
        tables[m.group(1)] = cols
    return tables


def sql_complete(code, pos):
    before = code[:pos]
    line_before = before[before.rfind("\n") + 1:]
    if re.search(r"--", line_before) or line_before.count("'") % 2 == 1:
        return _empty(pos)
    tables = _sql_tables(code)
    aliases = {}
    for m in re.finditer(r"\b(?:FROM|JOIN)\s+(\w+)(?:\s+AS)?\s+(\w+)", code, re.I):
        if m.group(2).upper() not in _SQL_NOT_ALIAS:
            aliases[m.group(2).lower()] = m.group(1)
    q = re.search(r"([A-Za-z_]\w*)\.(\w*)$", before)
    if q:
        tname = aliases.get(q.group(1).lower(), q.group(1))
        tn = next((t for t in tables if t.lower() == tname.lower()), None)
        if tn:
            return _result(pos, q.group(2), [item(c, "property", tn) for c in tables[tn]])
        return _empty(pos)
    prefix = _prefix(before, r"\w*$")
    words = re.findall(r"[A-Za-z_]+", before[: len(before) - len(prefix)])
    prev = words[-1].upper() if words else ""
    low = bool(prefix) and prefix[0].islower()
    kw = lambda w: w.lower() if low else w
    tbl = [item(t, "class", "table") for t in tables]
    cols = [item(c, "property", t) for t, cs in tables.items() for c in cs]
    funcs = [item(kw(f), "function", "function") for f in D.SQL_FUNCS]
    kws = [item(kw(k), "keyword", "keyword") for k in D.SQL_KEYWORDS] + [item(kw(t), "type", "type") for t in D.SQL_TYPES]
    if prev in ("FROM", "JOIN", "INTO", "UPDATE", "TABLE"):
        items = tbl + kws
    elif prev in ("SELECT", "WHERE", "BY", "AND", "OR", "ON", "SET", "HAVING", "DISTINCT"):
        items = cols + funcs + tbl + kws
    else:
        items = kws + tbl + cols + funcs
    if not prefix and prev not in ("FROM", "JOIN", "SELECT", "WHERE", "BY", "AND", "OR", "ON", "SET"):
        return _empty(pos)
    return _result(pos, prefix, items)


# ================================================================================================ entry point
ENGINES = {"python": py_complete, "javascript": js_complete, "html": html_complete, "css": css_complete, "sql": sql_complete}


def complete(lang, code, pos):
    fn = ENGINES.get(lang)
    if fn is None:
        return _empty(pos if isinstance(pos, int) else 0)
    pos = max(0, min(int(pos), len(code)))
    try:
        return fn(code, pos)
    except Exception:  # never break typing because of a suggestion bug
        return _empty(pos)
