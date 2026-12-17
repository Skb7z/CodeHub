import { EditorState, Compartment, StateField, StateEffect, RangeSet } from "@codemirror/state";
import { EditorView, keymap, lineNumbers, highlightActiveLine, highlightActiveLineGutter, drawSelection,
  rectangularSelection, crosshairCursor, dropCursor, Decoration, ViewPlugin, GutterMarker, gutter, WidgetType } from "@codemirror/view";
import { defaultKeymap, history, historyKeymap, indentWithTab, undo, redo, toggleComment, selectAll,
  deleteCharBackward, cursorCharLeft, cursorCharRight, cursorLineUp, cursorLineDown, indentMore, indentLess } from "@codemirror/commands";
import { python } from "@codemirror/lang-python";
import { html } from "@codemirror/lang-html";
import { css } from "@codemirror/lang-css";
import { javascript } from "@codemirror/lang-javascript";
import { sql, SQLite } from "@codemirror/lang-sql";
import { json } from "@codemirror/lang-json";
import { cpp } from "@codemirror/lang-cpp";
import { php } from "@codemirror/lang-php";
import { lua } from "@codemirror/legacy-modes/mode/lua";
import { StreamLanguage, syntaxHighlighting, HighlightStyle, indentOnInput, bracketMatching, foldGutter, foldKeymap,
  foldAll, unfoldAll, indentUnit, syntaxTree } from "@codemirror/language";
import { closeBrackets, closeBracketsKeymap, autocompletion, completionKeymap, completionStatus,
  acceptCompletion, startCompletion, closeCompletion } from "@codemirror/autocomplete";
import { searchKeymap, highlightSelectionMatches, openSearchPanel, closeSearchPanel, gotoLine,
  search, searchPanelOpen } from "@codemirror/search";
import { tags as t } from "@lezer/highlight";

const A = window.AndroidBridge || null;
const send = (fn, ...args) => { try { if (A && A[fn]) A[fn](...args); } catch (e) { /* ignore */ } };

/* ---------------------------------------------------------------- python vocabulary */
const KW_DETAIL = {
  for: "Loop statement", while: "Loop statement", if: "Conditional", elif: "Conditional", else: "Conditional",
  def: "Function definition", class: "Class definition", return: "Return value", import: "Import statement",
  from: "Import statement", try: "Exception handling", except: "Exception handling", finally: "Exception handling",
  with: "Context manager", lambda: "Anonymous function", yield: "Generator", pass: "No-op", break: "Loop control",
  continue: "Loop control", raise: "Raise exception", assert: "Assertion", global: "Scope", nonlocal: "Scope",
  async: "Async", await: "Async", True: "Boolean value", False: "Boolean value", None: "Null value",
  in: "Membership", is: "Identity", not: "Logical", and: "Logical", or: "Logical", as: "Alias", del: "Delete",
  match: "Pattern matching", case: "Pattern matching",
};
const KEYWORDS = Object.keys(KW_DETAIL);
const FUNCS = ("abs aiter all anext any ascii bin breakpoint callable chr compile delattr dir divmod enumerate eval exec " +
  "filter format getattr globals hasattr hash help hex id input isinstance issubclass iter len locals map max min next " +
  "oct open ord pow print repr reversed round setattr sorted sum vars zip __import__").split(" ");
const CLASSES = ("bool bytearray bytes classmethod complex dict float frozenset int list memoryview object property " +
  "range set slice staticmethod str super tuple type BaseException Exception ArithmeticError AssertionError AttributeError " +
  "EOFError FileNotFoundError ImportError IndexError KeyError KeyboardInterrupt LookupError ModuleNotFoundError NameError " +
  "NotImplementedError OSError OverflowError PermissionError RecursionError RuntimeError StopIteration SyntaxError " +
  "SystemExit TypeError UnicodeError ValueError ZeroDivisionError").split(" ");
const CONSTS = ["Ellipsis", "NotImplemented", "__name__", "__file__", "__doc__"];

const memberCache = new Map();
let moduleCache = null;
function members(mod) {
  if (memberCache.has(mod)) return memberCache.get(mod);
  let r = [];
  try { r = JSON.parse(A ? A.members(mod) : "[]"); } catch (e) { r = []; }
  memberCache.set(mod, r);
  return r;
}
function modules() {
  if (moduleCache) return moduleCache;
  try { moduleCache = JSON.parse(A ? A.modules() : "[]"); } catch (e) { moduleCache = []; }
  return moduleCache;
}

function importMap(text) {
  const map = {};
  let m;
  const reImp = /^\s*import\s+(.+)$/gm;
  while ((m = reImp.exec(text))) {
    for (const part of m[1].split(",")) {
      const mm = /^\s*([\w.]+)(?:\s+as\s+(\w+))?\s*$/.exec(part);
      if (mm) { map[mm[2] || mm[1].split(".")[0]] = mm[2] ? mm[1] : mm[1].split(".")[0]; }
    }
  }
  const reFrom = /^\s*from\s+([\w.]+)\s+import\s+([^#\n(]+)/gm;
  while ((m = reFrom.exec(text))) {
    for (const part of m[2].split(",")) {
      const mm = /^\s*(\w+)(?:\s+as\s+(\w+))?\s*$/.exec(part);
      if (mm) map[mm[2] || mm[1]] = m[1] + "." + mm[1];
    }
  }
  return map;
}

function userSymbols(text, skipWord) {
  const out = new Map();
  const add = (n, type, detail) => { if (n && n !== skipWord && !out.has(n)) out.set(n, { type, detail }); };
  let m;
  const body = text.length > 600000 ? text.slice(0, 600000) : text;
  const reDef = /\bdef\s+(\w+)\s*\(([^)]*)\)/g;
  while ((m = reDef.exec(body))) {
    add(m[1], "function", "function");
    for (const p of m[2].split(",")) { const pn = /^\s*\*{0,2}(\w+)/.exec(p); if (pn) add(pn[1], "variable", "parameter"); }
  }
  const reCls = /\bclass\s+(\w+)/g;
  while ((m = reCls.exec(body))) add(m[1], "class", "class");
  const reAsg = /^\s*([A-Za-z_]\w*(?:\s*,\s*[A-Za-z_]\w*)*)\s*(?::[^=\n]+)?=(?!=)/gm;
  while ((m = reAsg.exec(body))) for (const n of m[1].split(",")) add(n.trim(), "variable", "variable");
  const reFor = /\bfor\s+([A-Za-z_]\w*(?:\s*,\s*[A-Za-z_]\w*)*)\s+in\b/g;
  while ((m = reFor.exec(body))) for (const n of m[1].split(",")) add(n.trim(), "variable", "loop variable");
  const reAs = /\bas\s+(\w+)/g;
  while ((m = reAs.exec(body))) add(m[1], "variable", "alias");
  return out;
}

function pySource(ctx) {
  const { state, pos } = ctx;
  const node = syntaxTree(state).resolveInner(pos, -1).name;
  if (node === "Comment" || node === "String" || node === "FormatString") return null;
  const line = state.doc.lineAt(pos);
  const before = line.text.slice(0, pos - line.from);
  let m;
  const startsWith = (list, p) => list.filter(x => x.label.startsWith(p));

  if ((m = /^\s*from\s+([\w.]+)\s+import\s+(?:[\w\s,]*,\s*)?(\w*)$/.exec(before))) {
    const opts = members(m[1]).map(x => ({ label: x[0], type: x[1], detail: m[1] }));
    return { from: pos - m[2].length, options: startsWith(opts, m[2]), filter: false };
  }
  if ((m = /^\s*(?:import|from)\s+(?:[\w\s,]*,\s*)?([\w.]*)$/.exec(before)) && !/\bimport\b.*\bimport\b/.test(before)) {
    const opts = modules().map(n => ({ label: n, type: "module", detail: "module" }));
    return { from: pos - m[1].length, options: startsWith(opts, m[1]).slice(0, 80), filter: false };
  }
  if ((m = /([A-Za-z_]\w*(?:\.[A-Za-z_]\w*)*)\.(\w*)$/.exec(before))) {
    const chain = m[1].split(".");
    const map = importMap(state.doc.toString());
    const base = map[chain[0]];
    if (!base) return null;
    const mod = [base].concat(chain.slice(1)).join(".");
    const opts = members(mod).map(x => ({ label: x[0], type: x[1], detail: mod }));
    return { from: pos - m[2].length, options: startsWith(opts, m[2]).slice(0, 120), filter: false };
  }
  m = /[A-Za-z_]\w*$/.exec(before);
  if (!m && !ctx.explicit) return null;
  const word = m ? m[0] : "";
  if (/\.\s*$/.test(before.slice(0, before.length - word.length))) return null;
  if (!word && !ctx.explicit) return null;
  const opts = [];
  for (const [n, v] of userSymbols(state.doc.toString(), word)) opts.push({ label: n, type: v.type, detail: v.detail });
  for (const k of KEYWORDS) opts.push({ label: k, type: "keyword", detail: KW_DETAIL[k] });
  for (const f of FUNCS) opts.push({ label: f, type: "function", detail: "Built-in function" });
  for (const c of CLASSES) opts.push({ label: c, type: "class", detail: "Built-in class" });
  for (const c of CONSTS) opts.push({ label: c, type: "constant", detail: "Built-in constant" });
  for (const [alias] of Object.entries(importMap(state.doc.toString()))) opts.push({ label: alias, type: "module", detail: "imported" });
  const seen = new Set();
  const res = opts.filter(o => o.label.startsWith(word) && !(o.label === word && !ctx.explicit) && !seen.has(o.label) && seen.add(o.label));
  const rank = { variable: 0, function: 0, class: 0, module: 1, keyword: 2, constant: 3 };
  // user symbols first (they were pushed first), then keywords/builtins alphabetically
  const user = res.slice(0, Array.from(userSymbols(state.doc.toString(), word).keys()).filter(k => k.startsWith(word)).length);
  const rest = res.slice(user.length).sort((a, b) => (rank[a.type] ?? 4) - (rank[b.type] ?? 4) || a.label.localeCompare(b.label));
  return { from: pos - word.length, options: user.concat(rest).slice(0, 80), filter: false };
}

/* ---------------------------------------------------------------- state: breakpoints and highlighted lines */
const bpEffect = StateEffect.define();
class BpMarker extends GutterMarker { toDOM() { const d = document.createElement("div"); d.className = "bp-dot"; return d; } }
const bpMarker = new BpMarker();
const bpField = StateField.define({
  create: () => RangeSet.empty,
  update(set, tr) {
    set = set.map(tr.changes);
    for (const e of tr.effects) if (e.is(bpEffect)) {
      if (e.value.on) set = set.update({ add: [bpMarker.range(e.value.pos)] });
      else set = set.update({ filter: (from) => from !== e.value.pos });
    }
    return set;
  },
});
function hasBp(state, from) { let has = false; state.field(bpField).between(from, from, () => { has = true; }); return has; }
function toggleBpAt(view, from) { view.dispatch({ effects: bpEffect.of({ pos: from, on: !hasBp(view.state, from) }) }); }
function bpLines(state) {
  const out = []; const it = state.field(bpField).iter();
  while (it.value) { out.push(state.doc.lineAt(it.from).number); it.next(); }
  return out;
}

const setMarks = StateEffect.define();
const markField = StateField.define({
  create: () => ({ exec: 0, err: 0 }),
  update(v, tr) { for (const e of tr.effects) if (e.is(setMarks)) v = Object.assign({}, v, e.value); return v; },
  provide: (f) => EditorView.decorations.compute([f, "doc"], (state) => {
    const v = state.field(f); const ds = [];
    const push = (n, cls) => { if (n >= 1 && n <= state.doc.lines) ds.push(Decoration.line({ class: cls }).range(state.doc.line(n).from)); };
    if (v.exec === v.err) { push(v.err, "cm-err-line"); } else {
      if (v.exec < v.err || !v.err) { push(v.exec, "cm-exec-line"); push(v.err, "cm-err-line"); } else { push(v.err, "cm-err-line"); push(v.exec, "cm-exec-line"); }
    }
    return Decoration.set(ds, true);
  }),
});

/* indentation guides: line decoration using a repeating gradient measured in 'ch' */
function guidesFor(tab) {
  return ViewPlugin.fromClass(class {
    constructor(view) { this.decorations = this.build(view); }
    update(u) { if (u.docChanged || u.viewportChanged) this.decorations = this.build(u.view); }
    build(view) {
      const ds = [];
      for (const { from, to } of view.visibleRanges) {
        for (let pos = from; pos <= to;) {
          const line = view.state.doc.lineAt(pos);
          const m = /^[ \t]*/.exec(line.text)[0];
          const w = m.replace(/\t/g, " ".repeat(tab)).length;
          if (w >= tab) {
            ds.push(Decoration.line({ attributes: { style:
              `background-image:repeating-linear-gradient(to right,var(--guide) 0,var(--guide) 1px,transparent 1px,transparent ${tab}ch);` +
              `background-size:${Math.floor(w / tab) * tab}ch 100%;background-repeat:no-repeat` } }).range(line.from));
          }
          pos = line.to + 1;
        }
      }
      return Decoration.set(ds, true);
    }
  }, { decorations: (v) => v.decorations });
}

/* colour swatches: a small round dot with the colour in front of #hex, rgb()/rgba() and hsl()/hsla() values */
class SwatchWidget extends WidgetType {
  constructor(color) { super(); this.color = color; }
  eq(o) { return o.color === this.color; }
  toDOM() {
    const el = document.createElement("span");
    el.className = "cm-colorSwatch"; el.setAttribute("aria-hidden", "true"); el.contentEditable = "false";
    el.style.backgroundImage = `linear-gradient(${this.color},${this.color}),repeating-conic-gradient(#BFC5CC 0% 25%,#fff 0% 50%)`;
    el.style.backgroundSize = "100% 100%,6px 6px";
    return el;
  }
  ignoreEvent() { return true; }
}
const COLOR_RE = /(?<![\w#&-])#(?:[0-9a-fA-F]{8}|[0-9a-fA-F]{6}|[0-9a-fA-F]{3})(?![\w-])|(?<![\w-])(?:rgba?|hsla?)\(\s*[^()\n]*\)/g;
function colorSwatches() {
  const supports = (c) => { try { return typeof CSS !== "undefined" && CSS.supports("color", c); } catch (e) { return false; } };
  return ViewPlugin.fromClass(class {
    constructor(view) { this.decorations = this.build(view); }
    update(u) { if (u.docChanged || u.viewportChanged) this.decorations = this.build(u.view); }
    build(view) {
      const ds = [];
      for (const { from, to } of view.visibleRanges) {
        const text = view.state.doc.sliceString(from, to);
        COLOR_RE.lastIndex = 0;
        let m;
        while ((m = COLOR_RE.exec(text))) {
          const c = m[0];
          if (c[0] === "#" && /^\s*\{/.test(text.slice(m.index + c.length, m.index + c.length + 8))) continue;   // "#header {" is a selector, not a colour
          if (!supports(c)) continue;
          ds.push(Decoration.widget({ widget: new SwatchWidget(c), side: -1 }).range(from + m.index));
        }
      }
      return Decoration.set(ds, true);
    }
  }, { decorations: (v) => v.decorations });
}

/* ---------------------------------------------------------------- theme */
function themeExt(p) {
  const hl = HighlightStyle.define([
    { tag: [t.keyword, t.controlKeyword, t.operatorKeyword, t.definitionKeyword, t.moduleKeyword, t.modifier], color: p.keyword },
    { tag: [t.function(t.variableName), t.function(t.definition(t.variableName)), t.function(t.propertyName)], color: p.func },
    { tag: [t.string, t.special(t.string)], color: p.string },
    { tag: t.number, color: p.number },
    { tag: [t.comment, t.lineComment, t.blockComment], color: p.comment, fontStyle: "italic" },
    { tag: [t.className, t.definition(t.className), t.typeName], color: p.cls },
    { tag: [t.operator, t.arithmeticOperator, t.logicOperator, t.compareOperator, t.definitionOperator, t.punctuation], color: p.operator },
    { tag: [t.bool, t.null, t.atom, t.self, t.constant(t.variableName)], color: p.constant },
    { tag: [t.tagName, t.standard(t.tagName)], color: p.keyword },
    { tag: [t.attributeName, t.propertyName], color: p.cls },
    { tag: [t.attributeValue], color: p.string },
    { tag: [t.angleBracket, t.bracket, t.separator], color: p.operator },
    { tag: [t.heading, t.strong], color: p.func, fontWeight: "bold" },
    { tag: t.invalid, color: p.error },
  ]);
  return [
    EditorView.theme({
      "&": { color: p.fg, backgroundColor: p.bg },
      ".cm-content": { caretColor: p.cursor },
      ".cm-cursor, .cm-dropCursor": { borderLeftColor: p.cursor },
      "&.cm-focused .cm-selectionBackground, .cm-selectionBackground, .cm-content ::selection": { backgroundColor: p.selection + " !important" },
      ".cm-activeLine": { backgroundColor: p.dark ? "rgba(255,255,255,0.045)" : "rgba(0,0,0,0.05)" },   // translucent: an opaque colour here hides the selection on the cursor line
      ".cm-colorSwatch": { display: "inline-block", width: "0.85em", height: "0.85em", marginRight: "0.4em", borderRadius: "50%", verticalAlign: "-0.08em",
        boxSizing: "border-box", border: "1.5px solid rgba(255,255,255,0.6)", boxShadow: "0 0 0 1px rgba(0,0,0,0.45)" },
      ".cm-gutters": { backgroundColor: p.bg, color: p.gutterFg, border: "none" },
      ".cm-activeLineGutter": { backgroundColor: p.lineHl, color: p.fg },
      ".cm-tooltip": { backgroundColor: p.panel || p.lineHl, border: "1px solid " + (p.border || "#30363D"), color: p.fg },
      ".cm-tooltip.cm-tooltip-autocomplete": { borderRadius: "10px", overflow: "hidden", boxShadow: "0 6px 24px rgba(0,0,0,.55)", minWidth: "240px" },
      ".cm-tooltip-autocomplete ul li": { display: "flex", alignItems: "center", gap: "28px", padding: "7px 14px !important", lineHeight: "1.3" },
      ".cm-tooltip-autocomplete ul li + li": { borderTop: "1px solid rgba(139,148,158,.12)" },
      ".cm-tooltip-autocomplete ul li[aria-selected]": { backgroundColor: p.selection, color: p.fg },
      ".cm-completionIcon": { display: "none !important" },
      ".cm-completionLabel": { fontWeight: "600", color: p.fg },
      ".cm-completionMatchedText": { textDecoration: "none !important" },
      ".cm-completionDetail": { marginLeft: "auto !important", paddingLeft: "12px", fontStyle: "normal !important", fontFamily: "system-ui, sans-serif", fontSize: "0.82em", color: p.gutterFg || "#8B949E", whiteSpace: "nowrap" },
      ".cmo-keyword .cm-completionLabel, .cmo-tag .cm-completionLabel": { color: p.keyword },
      ".cmo-attribute .cm-completionLabel": { color: p.cls },
      ".cmo-value .cm-completionLabel": { color: p.string },
      ".cmo-function .cm-completionLabel, .cmo-method .cm-completionLabel": { color: p.func },
      ".cmo-class .cm-completionLabel, .cmo-type .cm-completionLabel": { color: p.cls },
      ".cmo-constant .cm-completionLabel": { color: p.constant },
      ".cmo-module .cm-completionLabel": { color: p.string },
      ".cmo-variable .cm-completionLabel, .cmo-property .cm-completionLabel": { color: p.number },
      ".cm-panels": { backgroundColor: p.panel || p.lineHl, color: p.fg },
      ".cm-panels input, .cm-panels button": { color: p.fg, backgroundColor: p.bg, border: "1px solid " + (p.border || "#30363D") },
      ".cm-searchMatch": { backgroundColor: "#E3B34155" },
      ".cm-searchMatch-selected": { backgroundColor: "#35D6A066" },
      "&.cm-focused .cm-matchingBracket": { backgroundColor: p.selection, outline: "1px solid " + p.cursor },
    }, { dark: !!p.dark }),
    syntaxHighlighting(hl),
  ];
}

/* ---------------------------------------------------------------- configuration */
let cfg = { lineNumbers: true, folding: true, wrap: false, autocomplete: true, autoBrackets: true, autoQuotes: true,
  autoIndent: true, guides: true, tabSize: 4, indentWidth: 4, activeLine: true, autosaveDelay: 1500, contextMenu: true };
const dyn = new Compartment(), themeC = new Compartment(), roC = new Compartment();
let palette = { dark: true, bg: "#0D1117", fg: "#E6EDF3", gutterFg: "#6E7681", selection: "#193B63", cursor: "#35D6A0", lineHl: "#161B22",
  keyword: "#D2A8FF", func: "#79C0FF", string: "#7EE787", number: "#A5D6A7", comment: "#8B949E", cls: "#56D4DD", operator: "#B1BAC4", constant: "#FFA657", error: "#FF5555" };

const tabs = new Map(); // id -> { state, large, dirty, timer }
let current = null, view = null;

/* ---------------------------------------------------------------- languages + online suggestions */
const langC = new Compartment();
function langExt(lang) {
  if (lang && lang.startsWith("auto:")) lang = lang.slice(5);   // ".hub" files: colours follow the code, suggestions are off
  switch (lang) {
    case "python": return python();
    case "html": return html();
    case "css": return css();
    case "javascript": return javascript();
    case "sql": return sql({ dialect: SQLite });
    case "json": return json();
    case "c": case "cpp": return cpp();
    case "typescript": return javascript({ typescript: true });
    case "php": return php();
    case "lua": return StreamLanguage.define(lua);
    default: return [];
  }
}

/* Tiny offline word lists: used only when the CodeHub server cannot be reached. */
const W = (list, type, detail) => list.map((w) => ({ label: w, type, detail }));
const FALLBACK = {
  html: W(["html", "head", "body", "div", "span", "p", "a", "img", "h1", "h2", "h3", "ul", "ol", "li", "button", "input", "form", "label", "table", "tr", "td", "th", "script", "style", "link", "meta", "title", "section", "header", "footer", "nav", "main", "textarea", "select", "option", "canvas", "video", "audio"], "tag", "tag"),
  css: W(["color", "background", "background-color", "margin", "padding", "border", "border-radius", "display", "flex", "grid", "position", "width", "height", "font-size", "font-family", "font-weight", "text-align", "justify-content", "align-items", "gap", "opacity", "transition", "transform", "overflow", "box-shadow", "z-index", "cursor", "line-height"], "property", "property"),
  javascript: W(["const", "let", "var", "function", "return", "if", "else", "for", "while", "switch", "case", "break", "continue", "class", "new", "this", "async", "await", "try", "catch", "throw", "import", "export", "true", "false", "null", "undefined"], "keyword", "keyword")
    .concat(W(["console", "document", "window", "Math", "JSON", "Array", "Object", "String", "Number", "Promise", "setTimeout", "setInterval", "fetch", "localStorage", "alert"], "variable", "global")),
  sql: W(["SELECT", "FROM", "WHERE", "INSERT INTO", "VALUES", "UPDATE", "SET", "DELETE", "CREATE TABLE", "DROP TABLE", "ALTER TABLE", "JOIN", "LEFT JOIN", "INNER JOIN", "GROUP BY", "ORDER BY", "LIMIT", "COUNT", "SUM", "AVG", "MIN", "MAX", "PRIMARY KEY", "INTEGER", "TEXT", "REAL", "NOT NULL", "DISTINCT", "AS", "AND", "OR", "LIKE", "IN", "BETWEEN"], "keyword", "SQL"),
};
/* C / C++ suggestions work offline, from these lists. */
const C_WORDS = W(["int", "char", "float", "double", "void", "long", "short", "unsigned", "signed", "const", "static", "struct", "union", "enum", "typedef", "sizeof", "if", "else", "for", "while", "do", "switch", "case", "default", "break", "continue", "return"], "keyword", "keyword")
  .concat(W(["printf", "scanf", "puts", "gets_s", "fgets", "getchar", "putchar", "strlen", "strcpy", "strcmp", "strcat", "malloc", "calloc", "realloc", "free", "sqrt", "pow", "abs", "main"], "function", "function"))
  .concat(W(["include <stdio.h>", "include <stdlib.h>", "include <string.h>", "include <math.h>", "define"], "keyword", "preprocessor"));
FALLBACK.c = C_WORDS;
FALLBACK.cpp = C_WORDS
  .concat(W(["class", "public", "private", "protected", "new", "delete", "this", "namespace", "using", "template", "auto", "bool", "true", "false", "nullptr", "try", "catch", "throw", "virtual"], "keyword", "C++ keyword"))
  .concat(W(["cout", "cin", "endl", "string", "vector", "map", "set", "pair", "sort", "getline", "push_back", "std"], "variable", "C++ library"))
  .concat(W(["include <iostream>", "include <vector>", "include <string>", "include <algorithm>", "using namespace std;"], "keyword", "C++"));
FALLBACK.typescript = FALLBACK.javascript.concat(W(["interface", "type", "enum", "string", "number", "boolean", "any", "unknown", "void", "never", "readonly", "implements", "extends"], "keyword", "TypeScript"));
FALLBACK.lua = W(["and", "break", "do", "else", "elseif", "end", "false", "for", "function", "if", "in", "local", "nil", "not", "or", "repeat", "return", "then", "true", "until", "while"], "keyword", "keyword")
  .concat(W(["print", "pairs", "ipairs", "tostring", "tonumber", "type", "require", "io.read", "io.write", "string", "table", "math"], "function", "Lua"));
FALLBACK.php = W(["<?php", "echo", "print", "if", "else", "elseif", "while", "for", "foreach", "function", "return", "class", "public", "private", "new", "array", "true", "false", "null"], "keyword", "keyword")
  .concat(W(["strlen", "count", "str_replace", "explode", "implode", "readline", "fgets", "var_dump", "json_encode"], "function", "PHP"));
function wordSource(lang) {
  return (ctx) => {
    const m = ctx.matchBefore(/[\w$\-]+/);
    if (!m && !ctx.explicit) return null;
    const word = m ? m.text.toLowerCase() : "";
    const opts = FALLBACK[lang].filter((o) => o.label.toLowerCase().startsWith(word) && o.label.toLowerCase() !== word);
    return opts.length ? { from: m ? m.from : ctx.pos, options: opts, validFor: /^[\w$\-]*$/ } : null;
  };
}

const waiting = new Map(); let reqSeq = 0;
function askServer(lang, code, pos) {
  return new Promise((resolve) => {
    const id = ++reqSeq;
    const timer = setTimeout(() => { waiting.delete(id); resolve(null); }, 3000);
    waiting.set(id, (r) => { clearTimeout(timer); resolve(r); });
    try { A.complete(id, lang, code, pos); } catch (e) { clearTimeout(timer); waiting.delete(id); resolve(null); }
  });
}

/* Suggestions come from the CodeHub server for the language of the open file; offline we use the small local lists. */
function remoteSource(lang, local) {
  return async (ctx) => {
    let online = false;
    try { online = !!(A && A.complete && A.online && A.online()); } catch (e) { /* ignore */ }
    if (!online) return local ? local(ctx) : null;
    const prev = ctx.pos > 0 ? ctx.state.sliceDoc(ctx.pos - 1, ctx.pos) : "";
    if (!ctx.explicit && !/[\w$.:<\/\-@#'"]/.test(prev)) return null;
    const doc = ctx.state.doc;
    const a = Math.max(0, ctx.pos - 12000), b = Math.min(doc.length, ctx.pos + 3000);
    const r = await askServer(lang, doc.sliceString(a, b), ctx.pos - a);
    if (ctx.aborted) return null;
    if (r === null) return local ? local(ctx) : null;          // server did not answer
    if (!r.items || !r.items.length) return null;
    return { from: a + r.from, options: r.items.map((i) => ({ label: i.label, type: i.type || "text", detail: i.detail || "", apply: i.apply })), validFor: /^[\w$\-]*$/ };
  };
}

/* After Backspace, bring the suggestions back when the cursor is again at the end of a word (CodeMirror only opens them while typing). */
const backspaceSuggest = EditorView.updateListener.of((u) => {
  if (!u.docChanged || completionStatus(u.state) !== null) return;
  if (!u.transactions.some((tr) => tr.isUserEvent("delete.backward"))) return;
  const pos = u.state.selection.main.head;
  if (pos === 0 || !/[\w$]/.test(u.state.sliceDoc(pos - 1, pos))) return;
  setTimeout(() => startCompletion(u.view), 0);
});

/* No list until something is typed (not after a space, "=", a number or on an empty line), while text is selected, or while the copy menu is open. */
function onlyWhenTyping(lang, src) {
  const after = lang === "python" ? /[\w$.]$/ : /[\w$.<\/\-@#:]$/;
  return (ctx) => {
    const before = ctx.state.sliceDoc(Math.max(0, ctx.pos - 80), ctx.pos);
    if (!ctx.state.selection.main.empty || menu.style.display === "flex") return null;
    if (!after.test(before) || /(^|[^\w$.])\d+\.?$/.test(before)) return null;
    return src(ctx);
  };
}
const closeOnSelect = EditorView.updateListener.of((u) => {
  if (u.selectionSet && !u.state.selection.main.empty && completionStatus(u.state) !== null) setTimeout(() => closeCompletion(u.view), 0);
});

function sourceFor(lang) {
  if (lang && lang.startsWith("auto")) return null;   // "any language" files never show suggestions
  if (lang === "python") return onlyWhenTyping(lang, remoteSource("python", pySource));
  if (["c", "cpp", "typescript", "lua", "php"].includes(lang)) return onlyWhenTyping(lang, wordSource(lang));
  if (FALLBACK[lang]) return onlyWhenTyping(lang, remoteSource(lang, wordSource(lang)));
  return null;   // json / markdown / text: no suggestions
}

function dynBundle(large, lang) {
  const e = [];
  if (cfg.lineNumbers) e.push(lineNumbers({ domEventHandlers: { mousedown: (v, line) => { toggleBpAt(v, line.from); return true; } } }));
  if (cfg.folding && !large) e.push(foldGutter());
  if (cfg.wrap && !large) e.push(EditorView.lineWrapping);
  if (cfg.activeLine) e.push(highlightActiveLine(), highlightActiveLineGutter());
  if (cfg.autoIndent) e.push(indentOnInput());
  if (!large) e.push(bracketMatching());
  const br = [];
  if (cfg.autoBrackets) br.push("(", "[", "{");
  if (cfg.autoQuotes) br.push("'", '"');
  if (br.length) e.push(closeBrackets({ brackets: br }));
  const src = sourceFor(lang);
  if (cfg.autocomplete && !large && src) e.push(autocompletion({ override: [src], activateOnTyping: true, maxRenderedOptions: 60, icons: false, optionClass: (c) => "cmo-" + (c.type || "text") }), backspaceSuggest, closeOnSelect);
  if (cfg.guides && !large) e.push(guidesFor(cfg.tabSize));
  if (!large) e.push(colorSwatches());
  e.push(EditorState.tabSize.of(cfg.tabSize), indentUnit.of(" ".repeat(cfg.indentWidth)));
  return e;
}

/* copy/cut straight from the document model, so native selection handles can never pull in line numbers or colour dots */
function clipFromDoc(e, v, cut) {
  const r = v.state.selection.ranges.filter((x) => !x.empty);
  if (!r.length || !e.clipboardData) return false;
  const text = r.map((x) => v.state.sliceDoc(x.from, x.to)).join(v.state.lineBreak);
  e.clipboardData.setData("text/plain", text); e.preventDefault();
  send("clipSet", text);
  if (cut && !v.state.readOnly) v.dispatch(v.state.replaceSelection(""), { userEvent: "delete.cut", scrollIntoView: true });
  return true;
}

function baseExtensions(id, large, lang) {
  return [
    bpField, markField,
    gutter({ class: "cm-bp-gutter", markers: (v) => v.state.field(bpField), initialSpacer: () => bpMarker,
      domEventHandlers: { mousedown: (v, line) => { toggleBpAt(v, line.from); return true; } } }),
    EditorView.domEventHandlers({
      copy(e, v) { return clipFromDoc(e, v, false); },
      cut(e, v) { return clipFromDoc(e, v, true); },
    }),
    history(), drawSelection(), dropCursor(), rectangularSelection(), crosshairCursor(),
    EditorState.allowMultipleSelections.of(true),
    highlightSelectionMatches(), search({ top: true }),
    langC.of(langExt(lang)),
    keymap.of([
      { key: "Tab", run: (v) => (completionStatus(v.state) === "active" ? acceptCompletion(v) : false) },
      indentWithTab, ...closeBracketsKeymap, ...completionKeymap, ...searchKeymap, ...foldKeymap, ...historyKeymap, ...defaultKeymap,
    ]),
    dyn.of(dynBundle(large, lang)), themeC.of(themeExt(palette)), roC.of(EditorState.readOnly.of(readOnly)),
    EditorView.updateListener.of((u) => {
      if (!current) return;
      const tab = tabs.get(current);
      if (u.docChanged) {
        if (u.view.state.field(markField).err) u.view.dispatch({ effects: setMarks.of({ err: 0 }) });
        if (!tab.dirty) { tab.dirty = true; send("onDirty", current, true); }
        clearTimeout(tab.timer);
        const id = current;
        tab.timer = setTimeout(() => send("onIdle", id), cfg.autosaveDelay);
      }
      if (u.selectionSet || u.docChanged) {
        const h = u.state.selection.main.head; const l = u.state.doc.lineAt(h);
        send("onCursor", current, l.number, h - l.from + 1);
      }
      if (u.transactions.some(tr => tr.effects.some(e => e.is(bpEffect))) || (u.docChanged && u.state.field(bpField).size)) {
        send("onBreakpoints", current, JSON.stringify(bpLines(u.state)));
      }
    }),
  ];
}
let readOnly = false;

function ensureView() {
  if (view) return;
  view = new EditorView({ parent: document.getElementById("editor"), state: EditorState.create({ doc: "" }) });
}
function applyDyn() {
  if (!view || !current) return;
  const tab = tabs.get(current);
  view.dispatch({ effects: [dyn.reconfigure(dynBundle(tab.large, tab.lang)), themeC.reconfigure(themeExt(palette)), roC.reconfigure(EditorState.readOnly.of(readOnly))] });
}
function applyCssVars(c) {
  const r = document.documentElement.style;
  if (c.fontSize) r.setProperty("--fs", c.fontSize + "px");
  if (c.lineSpacing) r.setProperty("--lh", String(c.lineSpacing));
  if (c.fontFamily) r.setProperty("--ff", c.fontFamily);
  if (c.acFontSize) r.setProperty("--ac-fs", c.acFontSize + "px");
  if (c.acRows) r.setProperty("--ac-rows", String(c.acRows));
  if (c.cursorStyle) r.setProperty("--cursorw", c.cursorStyle === "block" ? "0.6em" : c.cursorStyle === "thick" ? "4px" : "2px");
}

/* ---------------------------------------------------------------- public API (called from Kotlin) */
const cmds = {
  undo: () => undo(view), redo: () => redo(view), selectAll: () => selectAll(view),
  find: () => openSearchPanel(view), replace: () => openSearchPanel(view), goto: () => gotoLine(view),
  comment: () => toggleComment(view), foldAll: () => foldAll(view), unfoldAll: () => unfoldAll(view),
  toggleBp: () => { const l = view.state.doc.lineAt(view.state.selection.main.head); toggleBpAt(view, l.from); },
  left: () => cursorCharLeft(view), right: () => cursorCharRight(view), up: () => cursorLineUp(view), down: () => cursorLineDown(view),
  indent: () => indentMore(view), dedent: () => indentLess(view), deleteSel: () => deleteCharBackward(view),
};

window.PyCode = {
  setConfig(c) { cfg = Object.assign(cfg, c); applyCssVars(c); applyDyn(); },
  setTheme(p) {
    palette = p; const r = document.documentElement.style;
    r.setProperty("--exec", p.exec || "#173B55"); r.setProperty("--errbg", p.errBg || "rgba(255,85,85,.28)");
    document.body.style.background = p.bg; applyDyn();
  },
  setLang(id, lang) {
    const tab = tabs.get(id); if (!tab) return;
    tab.lang = lang;
    const effects = [langC.reconfigure(langExt(lang)), dyn.reconfigure(dynBundle(tab.large, lang))];
    if (id === current && view) view.dispatch({ effects }); else tab.state = tab.state.update({ effects }).state;
  },
  completeResult(id, text) {
    const f = waiting.get(id); if (!f) return; waiting.delete(id);
    let r = null; try { r = text ? JSON.parse(text) : null; } catch (e) { r = null; }
    f(r);
  },
  openTab(id, text, opts) {
    ensureView(); opts = opts || {};
    if (!tabs.has(id)) {
      const large = !!opts.large, lang = opts.lang || "text";
      const state = EditorState.create({ doc: text, extensions: baseExtensions(id, large, lang) });
      tabs.set(id, { state, large, lang, dirty: false, timer: null });
    }
    this.switchTab(id, opts.line, opts.col);
    if (opts.breakpoints && opts.breakpoints.length) this.setBreakpoints(id, opts.breakpoints);
  },
  switchTab(id, line, col) {
    ensureView(); const tab = tabs.get(id); if (!tab) return;
    if (current && tabs.has(current)) tabs.get(current).state = view.state;
    current = id; view.setState(tab.state); applyDyn();
    if (line) this.gotoLine(line, col); else view.focus();
  },
  closeTab(id) { const t0 = tabs.get(id); if (t0) clearTimeout(t0.timer); tabs.delete(id); if (current === id) current = null; },
  getText(id) { if (id === current) return view.state.doc.toString(); const t0 = tabs.get(id); return t0 ? t0.state.doc.toString() : ""; },
  setText(id, text) {
    const t0 = tabs.get(id); if (!t0) return;
    if (id === current) { view.dispatch({ changes: { from: 0, to: view.state.doc.length, insert: text } }); t0.dirty = false; }
    else t0.state = t0.state.update({ changes: { from: 0, to: t0.state.doc.length, insert: text } }).state;
  },
  markClean(id) { const t0 = tabs.get(id); if (t0) t0.dirty = false; },
  setReadOnly(v) { readOnly = !!v; applyDyn(); },
  setExecLine(n) { if (view) { view.dispatch({ effects: setMarks.of({ exec: n }) }); if (n > 0) this.gotoLine(n, 1, true); } },
  setErrorLine(n) { if (view) { view.dispatch({ effects: setMarks.of({ err: n }) }); if (n > 0) this.gotoLine(n, 1, true); } },
  clearMarks() {
    if (!view) return;
    for (const [id, t0] of tabs) if (id !== current) t0.state = t0.state.update({ effects: setMarks.of({ exec: 0, err: 0 }) }).state;
    view.dispatch({ effects: setMarks.of({ exec: 0, err: 0 }) });
  },
  gotoLine(n, col, keepFocus) {
    if (!view) return; n = Math.max(1, Math.min(n, view.state.doc.lines));
    const l = view.state.doc.line(n); const pos = Math.min(l.from + Math.max((col || 1) - 1, 0), l.to);
    view.dispatch({ selection: { anchor: pos }, effects: EditorView.scrollIntoView(pos, { y: "center" }) });
    if (!keepFocus) view.focus();
  },
  setBreakpoints(id, lines) {
    if (id !== current) return;
    for (const n of lines) if (n >= 1 && n <= view.state.doc.lines) { const f = view.state.doc.line(n).from; if (!hasBp(view.state, f)) view.dispatch({ effects: bpEffect.of({ pos: f, on: true }) }); }
  },
  breakpoints() { return view ? JSON.stringify(bpLines(view.state)) : "[]"; },
  cmd(name) { if (view && cmds[name]) { cmds[name](); return true; } return false; },
  insert(text) { if (view) view.dispatch(view.state.replaceSelection(text), { scrollIntoView: true, userEvent: "input.paste" }); },
  getSelection() { return view ? view.state.sliceDoc(view.state.selection.main.from, view.state.selection.main.to) : ""; },
  focus() { if (view) view.focus(); },
  escape() {
    if (!view) return false;
    if (completionStatus(view.state)) { view.dispatch({ effects: [] }); return false; } // let CM close the popup
    if (searchPanelOpen(view.state)) { closeSearchPanel(view); return true; }
    return false;
  },
};

/* ---------------------------------------------------------------- mouse context menu (right click) */
const menu = document.getElementById("ctxmenu");
function hideMenu() { menu.style.display = "none"; }

/* press feedback + a small confirmation toast, injected from here so no other file needs to change */
const fx = document.createElement("style");
fx.textContent = "#ctxmenu div{transition:background .08s}#ctxmenu div.hit{background:#35D6A0!important;color:#0D1117;font-weight:600}" +
  "#cmtoast{position:fixed;left:50%;bottom:18px;transform:translateX(-50%);z-index:120;pointer-events:none;background:#35D6A0;color:#0D1117;font:600 14px sans-serif;" +
  "padding:9px 18px;border-radius:20px;box-shadow:0 4px 14px rgba(0,0,0,.5);opacity:0;transition:opacity .15s;white-space:nowrap}#cmtoast.on{opacity:1}";
document.head.appendChild(fx);
const toastEl = document.createElement("div"); toastEl.id = "cmtoast"; document.body.appendChild(toastEl);
let toastTimer = 0;
function toast(msg) { toastEl.textContent = msg; toastEl.classList.add("on"); clearTimeout(toastTimer); toastTimer = setTimeout(() => toastEl.classList.remove("on"), 1500); }
const sizeOf = (t) => { const n = t.split("\n").length; return n > 1 ? n + " lines" : t.length + " chars"; };

function showMenu(x, y) {
  closeCompletion(view);
  const items = [
    ["Cut", () => { const s = PyCode.getSelection(); if (!s) return "Nothing selected"; send("clipSet", s); cmds.deleteSel(); return "Cut · " + sizeOf(s); }],
    ["Copy", () => { const s = PyCode.getSelection(); if (!s) return "Nothing selected"; send("clipSet", s); return "Copied · " + sizeOf(s); }],
    ["Paste", () => { const s = A ? A.clipGet() : ""; if (!s) return "Clipboard is empty"; PyCode.insert(s); return "Pasted · " + sizeOf(s); }],
    ["Select all", () => { cmds.selectAll(); return "Selected all"; }],
    ["Comment", () => { cmds.comment(); return null; }],
    ["Find", () => { cmds.find(); return null; }]];
  menu.innerHTML = "";
  for (const [label, fn] of items) {
    const d = document.createElement("div"); d.textContent = label;
    d.onclick = () => {
      d.classList.add("hit");                                   // visible press, then run the action
      setTimeout(() => { hideMenu(); const msg = fn(); view.focus(); if (msg) toast(msg); if (label === "Copy") startCompletion(view); }, 130);
    };
    menu.appendChild(d);
  }
  menu.style.visibility = "hidden"; menu.style.display = "flex";
  // one frame later (the long-press selection has reached the state) choose a spot that is outside the selected
  // text AND clear of the native selection handles, which hang ~48px under each end of the selection
  requestAnimationFrame(() => {
    const mw = menu.offsetWidth, mh = menu.offsetHeight, W = window.innerWidth, H = window.innerHeight, M = 8, HAND = 48;
    const sel = view.state.selection.main;
    const a = view.coordsAtPos(sel.from), b = view.coordsAtPos(sel.to);
    const vis = (c) => c && c.bottom > 0 && c.top < H;            // is this end of the selection on screen?
    const aV = vis(a), bV = vis(b);
    const zones = [];                                             // vertical bands occupied by the handles
    if (aV) zones.push([a.bottom - 4, a.bottom + HAND]);
    if (bV) zones.push([b.bottom - 4, b.bottom + HAND]);
    const free = (t) => t >= M && t + mh <= H - M && !zones.some(([z0, z1]) => t < z1 && t + mh > z0);
    const cands = [];
    if (aV) cands.push(a.top - mh - 10);                          // just above the selection
    if (bV) cands.push(b.bottom + HAND + 4);                      // just below it, under the handle
    cands.push(M, H - mh - M, (H - mh) / 2);                      // huge selection: top, bottom, or middle edge
    let top = cands.find(free);
    if (top === undefined) top = aV ? Math.max(M, Math.min(a.top - mh - 10, H - mh - M)) : M;
    const left = Math.max(M, Math.min(x - mw / 2, W - mw - M));
    menu.style.left = left + "px"; menu.style.top = top + "px"; menu.style.visibility = "visible";
  });
}
document.addEventListener("contextmenu", (e) => { if (!cfg.contextMenu) return; e.preventDefault(); showMenu(e.clientX, e.clientY); });
document.addEventListener("mousedown", (e) => { if (!menu.contains(e.target)) hideMenu(); });
document.addEventListener("touchstart", (e) => { if (!menu.contains(e.target)) hideMenu(); }, { passive: true });

document.addEventListener("keydown", (e) => { if (e.key === "Escape" && !e.defaultPrevented) send("onEscape"); });
ensureView();
send("onReady");
