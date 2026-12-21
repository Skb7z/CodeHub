"""Formatter for web files (HTML, CSS, JavaScript, JSON). Safe by design: the result must have the same text as the input
when all white space is removed (for JSON: the same data), otherwise nothing is changed and an error is raised."""
import json
import re

_INDENT = "  "
_VOID = {"area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr", "!doctype"}
_RAW = {"script", "style", "textarea", "pre"}
_AUTO_CLOSE = {"li", "p", "dt", "dd", "tr", "td", "th", "option"}
_STR_SPLIT = re.compile(r"""("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*')""")


def _squash(s):
    """Collapses runs of white space to one space, but never inside quotes."""
    parts = _STR_SPLIT.split(s)
    for i in range(0, len(parts), 2):
        parts[i] = re.sub(r"\s+", " ", parts[i])
    return "".join(parts)


def _same(a, b):
    if "".join(a.split()) != "".join(b.split()):
        raise ValueError("Could not format this file safely")


def _tidy(lines):
    out, blank = [], 0
    for l in lines:
        if l.strip():
            blank = 0
            out.append(l.rstrip())
        else:
            blank += 1
            if blank <= 1 and out:
                out.append("")
    while out and not out[-1]:
        out.pop()
    return "\n".join(out) + "\n"


# ------------------------------------------------------------------------------------------------ JavaScript
_REGEX_AFTER_WORD = {"return", "typeof", "case", "in", "of", "delete", "void", "throw", "new", "else", "do", "instanceof", "yield", "await"}


def _js_line_levels(text):
    """For every line: (level, keep). level = bracket depth at its start (minus leading closers); keep = leave the line exactly as it is
    (it starts inside a comment or a template string)."""
    lines = text.split("\n")
    starts, pos = [], 0
    for l in lines:
        starts.append(pos)
        pos += len(l) + 1
    n = len(text)
    depth_at = {}            # line index -> (lines on which the still open brackets were opened, inside text)
    stack = []               # entries: [bracket, line index it was opened on]
    i, line_idx = 0, 0
    mode = "code"            # code | tpl | block
    last_sig = ""            # last significant char / word, to tell a regex from a division
    last_word = ""

    def mark(upto):
        nonlocal line_idx
        while line_idx < len(starts) and starts[line_idx] <= upto:
            depth_at[line_idx] = ([e[1] for e in stack], mode != "code")
            line_idx += 1

    while i < n:
        mark(i)
        c = text[i]
        if mode == "block":
            if text.startswith("*/", i):
                mode = "code"; i += 2
            else:
                i += 1
            continue
        if mode == "tpl":
            if c == "\\":
                i += 2; continue
            if c == "`":
                mode = "code"; last_sig = "`"; i += 1; continue
            if text.startswith("${", i):
                stack.append(["T", line_idx - 1]); mode = "code"; last_sig = "{"; i += 2; continue
            i += 1
            continue
        # code
        if c in " \t\r\n":
            i += 1; continue
        if text.startswith("//", i):
            j = text.find("\n", i)
            i = n if j < 0 else j; continue
        if text.startswith("/*", i):
            mode = "block"; i += 2; continue
        if c in "\"'":
            j = i + 1
            while j < n and text[j] != c:
                if text[j] == "\\":
                    j += 1
                if j < n and text[j] == "\n" and text[j - 1] != "\\":
                    break
                j += 1
            i = j + 1; last_sig = '"'; last_word = ""; continue
        if c == "`":
            mode = "tpl"; i += 1; continue
        if c == "/":
            if last_sig == "" or last_sig in "(,=:[!&|?{};+-*%<>~^" or last_word in _REGEX_AFTER_WORD:
                j = i + 1; in_class = False
                while j < n and text[j] != "\n":
                    if text[j] == "\\":
                        j += 2; continue
                    if text[j] == "[":
                        in_class = True
                    elif text[j] == "]":
                        in_class = False
                    elif text[j] == "/" and not in_class:
                        break
                    j += 1
                i = j + 1
                while i < n and text[i].isalpha():
                    i += 1
                last_sig = "/"; last_word = ""; continue
            last_sig = "/"; last_word = ""; i += 1; continue
        if c in "([{":
            stack.append([c, line_idx - 1]); last_sig = c; last_word = ""; i += 1; continue
        if c in ")]}":
            want = {")": "(", "]": "[", "}": "{"}[c]
            if not stack or (stack[-1][0] != want and not (c == "}" and stack[-1][0] == "T")):
                raise ValueError("Brackets do not match, nothing was changed")
            top = stack.pop()[0]
            if top == "T":
                mode = "tpl"
            last_sig = c; last_word = ""; i += 1; continue
        if c.isalnum() or c in "_$":
            j = i
            while j < n and (text[j].isalnum() or text[j] in "_$"):
                j += 1
            last_word = text[i:j]; last_sig = "a"; i = j; continue
        last_sig = c; last_word = ""; i += 1
    mark(n)
    if stack or mode != "code":
        raise ValueError("Brackets do not match, nothing was changed")
    return lines, depth_at


def format_js(text):
    text = text.replace("\r\n", "\n").replace("\t", _INDENT)
    lines, depth_at = _js_line_levels(text)
    out = []
    for idx, l in enumerate(lines):
        opened, inside = depth_at.get(idx, ([], False))
        s = l.strip()
        if inside or not s:
            out.append(l if inside else "")
            continue
        lead = 0
        for ch in s:
            if ch in ")]}":
                lead += 1
            else:
                break
        keep = opened[:len(opened) - lead] if lead <= len(opened) else []
        out.append(_INDENT * len(set(keep)) + s)
    res = _tidy_keep(out)
    _same(text, res)
    return res


def _tidy_keep(lines):
    """Like _tidy, but lines inside template strings keep their trailing spaces (they are part of the string)."""
    out, blank = [], 0
    for l in lines:
        if l.strip():
            blank = 0; out.append(l)
        else:
            blank += 1
            if blank <= 1 and out:
                out.append("")
    while out and not out[-1].strip():
        out.pop()
    return "\n".join(x if x.strip() else "" for x in out) + "\n"


# ------------------------------------------------------------------------------------------------ CSS
def _split_top(sel):
    parts, depth, cur, q = [], 0, "", ""
    for ch in sel:
        if q:
            cur += ch
            if ch == q:
                q = ""
            continue
        if ch in "\"'":
            q = ch; cur += ch; continue
        if ch in "([":
            depth += 1
        elif ch in ")]":
            depth -= 1
        if ch == "," and depth == 0:
            parts.append(cur.strip()); cur = ""
        else:
            cur += ch
    parts.append(cur.strip())
    return [p for p in parts if p]


def _decl(seg):
    seg = _squash(seg).strip()
    if seg.startswith("@") or ":" not in seg:
        return seg
    name, val = seg.split(":", 1)
    return name.strip() + ": " + val.strip()


def format_css(text):
    text = text.replace("\r\n", "\n")
    out, indent = [], 0
    cur, depth, q = "", 0, ""
    i, n = 0, len(text)

    def emit(s):
        out.append(_INDENT * indent + s)

    while i < n:
        c = text[i]
        if q:
            cur += c
            if c == "\\" and i + 1 < n:
                cur += text[i + 1]; i += 2; continue
            if c == q:
                q = ""
            i += 1; continue
        if c in "\"'":
            q = c; cur += c; i += 1; continue
        if text.startswith("/*", i):
            j = text.find("*/", i + 2)
            j = n if j < 0 else j + 2
            if cur.strip():
                cur += text[i:j]          # a comment in the middle of a declaration stays where it is
            else:
                for k, cl in enumerate(text[i:j].split("\n")):
                    out.append(_INDENT * indent + cl.strip() if k == 0 else _INDENT * indent + " " + cl.strip() if cl.strip().startswith("*") else _INDENT * indent + cl.strip())
            i = j; continue
        if c == "(":
            depth += 1
        elif c == ")":
            depth -= 1
        if depth > 0 or c not in "{};":
            cur += c; i += 1; continue
        if c == "{":
            sels = _split_top(_squash(cur))
            if len(sels) > 1 and not cur.strip().startswith("@"):
                for k, s in enumerate(sels):
                    emit(s + ("," if k < len(sels) - 1 else " {"))
            else:
                emit((sels[0] if sels else "") + " {")
            indent += 1
        elif c == ";":
            if cur.strip():
                emit(_decl(cur) + ";")
        else:  # }
            if cur.strip():
                emit(_decl(cur))
            indent = max(0, indent - 1)
            emit("}")
            if indent == 0:
                out.append("")
        cur = ""; i += 1
    if cur.strip():
        emit(_decl(cur))
    res = _tidy(out)
    _same(text, res)
    return res


# ------------------------------------------------------------------------------------------------ HTML
_TAG = re.compile(r"""<!--.*?-->|<!\[CDATA\[.*?\]\]>|<(/?)([A-Za-z][\w:.-]*|!DOCTYPE|!doctype)((?:"[^"]*"|'[^']*'|[^'">])*)>""", re.S)


def format_html(text):
    text = text.replace("\r\n", "\n").replace("\t", _INDENT)
    lines = text.split("\n")
    starts, pos = [], 0
    for l in lines:
        starts.append(pos); pos += len(l) + 1
    events = []              # (start, end, kind, name)  kind: open / close / void / raw (an element whose content is left alone)
    i, n = 0, len(text)
    while i < n:
        m = _TAG.search(text, i)
        if not m:
            break
        s, e = m.start(), m.end()
        if m.group(2) is None:                         # comment / CDATA: never touches the depth
            events.append((s, e, "text", ""))
            i = e; continue
        closing, name, attrs = m.group(1) == "/", m.group(2).lower(), m.group(3)
        if closing:
            events.append((s, e, "close", name)); i = e; continue
        if name in _VOID or attrs.rstrip().endswith("/"):
            events.append((s, e, "void", name)); i = e; continue
        if name in _RAW:
            end_m = re.compile(r"</" + name + r"\s*>", re.I).search(text, e)
            if end_m:
                events.append((s, e, "open", name))
                events.append((e, end_m.start(), "rawtext", ""))
                events.append((end_m.start(), end_m.end(), "close", name))
                i = end_m.end(); continue
        events.append((s, e, "open", name)); i = e
    out = []
    stack = []
    line_level = {}
    ev = 0
    for idx, l in enumerate(lines):
        ls = starts[idx]
        # events that finished before this line begins
        while ev < len(events) and events[ev][1] <= ls:
            _, _, kind, name = events[ev]
            if kind == "open":
                if name in _AUTO_CLOSE and stack and stack[-1] == name:
                    stack.pop()                                   # <li>One <li>Two: the first one ended at the second
                stack.append(name)
            elif kind == "close" and name in stack:
                while stack and stack.pop() != name:
                    pass
            ev += 1
        cur = events[ev] if ev < len(events) and events[ev][0] < ls < events[ev][1] else None   # the tag, comment or script / style / pre text this line starts inside
        s = l.strip()
        if not s:
            out.append(""); continue
        if cur is not None:
            if cur[2] in ("open", "void", "close"):             # the next line of a tag with many attributes: one step in from the tag
                tag_line = max(k for k in range(len(starts)) if starts[k] <= cur[0])
                lvl = line_level.get(tag_line, 0) + 1
                line_level[idx] = lvl
                out.append(_INDENT * lvl + s)
            else:
                out.append(l)
            continue
        level = len(stack)
        mm = re.match(r"</([A-Za-z][\w:.-]*)", s)
        if mm and mm.group(1).lower() in stack:
            level = len(stack) - 1 - stack[::-1].index(mm.group(1).lower())
        mo = re.match(r"<([A-Za-z][\w:.-]*)", s)
        if mo and mo.group(1).lower() in _AUTO_CLOSE and stack and stack[-1] == mo.group(1).lower():
            level -= 1                                          # <li>One <li>Two: the second one is a sibling
        level = max(0, level)
        line_level[idx] = level
        out.append(_INDENT * level + s)
    res = _tidy_keep(out)
    _same(text, res)
    return res


# ------------------------------------------------------------------------------------------------ JSON
def format_json(text):
    data = json.loads(text)
    return json.dumps(data, indent=2, ensure_ascii=False) + "\n"


def format_web(lang, text):
    """lang: html, css, javascript (also jsx / typescript), json. Returns the formatted text."""
    if lang == "html":
        return format_html(text)
    if lang == "css":
        return format_css(text)
    if lang in ("javascript", "jsx", "typescript"):
        return format_js(text)
    if lang == "json":
        return format_json(text)
    raise ValueError("Formatting is not available for this language")
