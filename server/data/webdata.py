"""Static word lists for HTML, CSS, JavaScript and SQL suggestions (kept on the server, not in the app)."""


def _w(s):
    return s.split()


# ------------------------------------------------------------------------------------------------ CSS
CSS_PROPS = _w("""
align-content align-items align-self all animation animation-delay animation-direction animation-duration animation-fill-mode
animation-iteration-count animation-name animation-play-state animation-timing-function aspect-ratio backdrop-filter
backface-visibility background background-attachment background-blend-mode background-clip background-color background-image
background-origin background-position background-repeat background-size border border-bottom border-bottom-color
border-bottom-left-radius border-bottom-right-radius border-bottom-style border-bottom-width border-collapse border-color
border-image border-left border-left-color border-left-style border-left-width border-radius border-right border-right-color
border-right-style border-right-width border-spacing border-style border-top border-top-color border-top-left-radius
border-top-right-radius border-top-style border-top-width border-width bottom box-shadow box-sizing caret-color clear clip-path
color column-count column-gap columns content counter-increment counter-reset cursor direction display empty-cells filter flex
flex-basis flex-direction flex-flow flex-grow flex-shrink flex-wrap float font font-family font-feature-settings font-size
font-style font-variant font-weight gap grid grid-area grid-auto-columns grid-auto-flow grid-auto-rows grid-column
grid-column-end grid-column-start grid-gap grid-row grid-row-end grid-row-start grid-template grid-template-areas
grid-template-columns grid-template-rows height hyphens inset isolation justify-content justify-items justify-self left
letter-spacing line-height list-style list-style-position list-style-type margin margin-bottom margin-left margin-right
margin-top max-height max-width min-height min-width mix-blend-mode object-fit object-position opacity order outline
outline-color outline-offset outline-style outline-width overflow overflow-wrap overflow-x overflow-y padding padding-bottom
padding-left padding-right padding-top perspective place-content place-items place-self pointer-events position quotes resize
right row-gap scroll-behavior scroll-snap-align scroll-snap-type table-layout text-align text-decoration text-decoration-color
text-decoration-line text-decoration-style text-indent text-overflow text-shadow text-transform top transform transform-origin
transform-style transition transition-delay transition-duration transition-property transition-timing-function
unicode-bidi user-select vertical-align visibility white-space width word-break word-spacing word-wrap writing-mode z-index
""")

_COLORS = _w("""black white red green blue yellow orange purple pink gray grey silver gold brown cyan magenta lime navy teal maroon olive
aqua coral crimson indigo violet turquoise tomato salmon khaki lavender beige ivory transparent currentColor""")
_GLOBAL_VALUES = ["inherit", "initial", "unset", "revert"]

CSS_VALUES = {
    "display": _w("block inline inline-block flex inline-flex grid inline-grid none contents table table-row table-cell list-item flow-root"),
    "position": _w("static relative absolute fixed sticky"),
    "flex-direction": _w("row row-reverse column column-reverse"),
    "flex-wrap": _w("nowrap wrap wrap-reverse"),
    "justify-content": _w("flex-start flex-end center space-between space-around space-evenly start end stretch"),
    "align-items": _w("stretch flex-start flex-end center baseline start end"),
    "align-self": _w("auto stretch flex-start flex-end center baseline"),
    "align-content": _w("stretch flex-start flex-end center space-between space-around space-evenly"),
    "text-align": _w("left right center justify start end"),
    "text-decoration": _w("none underline overline line-through"),
    "text-transform": _w("none uppercase lowercase capitalize"),
    "font-weight": _w("normal bold bolder lighter 100 200 300 400 500 600 700 800 900"),
    "font-style": _w("normal italic oblique"),
    "font-family": ["sans-serif", "serif", "monospace", "system-ui", "Arial", "Helvetica", "Georgia", "'Times New Roman'", "'Courier New'", "Verdana", "cursive"],
    "overflow": _w("visible hidden scroll auto clip"),
    "overflow-x": _w("visible hidden scroll auto clip"),
    "overflow-y": _w("visible hidden scroll auto clip"),
    "cursor": _w("auto default pointer text move not-allowed wait grab grabbing crosshair help zoom-in zoom-out"),
    "visibility": _w("visible hidden collapse"),
    "box-sizing": _w("border-box content-box"),
    "white-space": _w("normal nowrap pre pre-wrap pre-line"),
    "word-break": _w("normal break-all keep-all break-word"),
    "float": _w("none left right"),
    "clear": _w("none left right both"),
    "border-style": _w("none solid dashed dotted double groove ridge inset outset"),
    "border": ["none", "1px solid", "1px dashed", "2px solid", "1px solid #ccc"],
    "background-repeat": _w("repeat no-repeat repeat-x repeat-y space round"),
    "background-size": _w("auto cover contain"),
    "background-position": _w("center top bottom left right"),
    "object-fit": _w("fill contain cover none scale-down"),
    "list-style-type": _w("disc circle square decimal lower-alpha upper-alpha lower-roman upper-roman none"),
    "pointer-events": _w("auto none"),
    "user-select": _w("auto none text all"),
    "transition-timing-function": _w("ease ease-in ease-out ease-in-out linear"),
    "animation-direction": _w("normal reverse alternate alternate-reverse"),
    "animation-fill-mode": _w("none forwards backwards both"),
    "animation-iteration-count": ["infinite", "1", "2", "3"],
    "resize": _w("none both horizontal vertical"),
    "text-overflow": _w("clip ellipsis"),
    "vertical-align": _w("baseline top middle bottom text-top text-bottom"),
    "flex": ["1", "auto", "none", "1 1 0", "0 0 auto"],
    "width": ["auto", "100%", "100vw", "fit-content", "max-content", "min-content"],
    "height": ["auto", "100%", "100vh", "fit-content", "max-content", "min-content"],
    "margin": ["0", "auto", "0 auto"],
    "padding": ["0"],
    "z-index": ["auto", "0", "1", "10", "100"],
    "opacity": ["0", "0.5", "1"],
    "scroll-behavior": _w("auto smooth"),
}
for _p in ("color", "background-color", "border-color", "outline-color", "text-decoration-color", "caret-color", "background", "fill", "stroke"):
    CSS_VALUES.setdefault(_p, [])
    CSS_VALUES[_p] = CSS_VALUES[_p] + _COLORS + ["rgb()", "rgba()", "hsl()", "hsla()", "var()", "linear-gradient()", "radial-gradient()"]
CSS_VALUES["background"] += ["url()", "none", "no-repeat", "center / cover"]
CSS_VALUES["background-image"] = ["url()", "none", "linear-gradient()", "radial-gradient()"]
CSS_VALUES["transform"] = _w("none translate() translateX() translateY() rotate() scale() scaleX() scaleY() skew() matrix()")
CSS_VALUES["transition"] = ["all 0.3s ease", "opacity 0.3s ease", "transform 0.3s ease", "none"]
CSS_VALUES["box-shadow"] = ["none", "0 2px 6px rgba(0, 0, 0, 0.2)", "0 4px 12px rgba(0, 0, 0, 0.25)"]
CSS_VALUES["grid-template-columns"] = ["repeat(3, 1fr)", "repeat(auto-fit, minmax(200px, 1fr))", "1fr 1fr", "auto 1fr"]
CSS_VALUES["font-size"] = _w("small medium large x-large xx-large smaller larger")
CSS_FUNCS = _w("rgb() rgba() hsl() hsla() var() calc() clamp() min() max() url() linear-gradient() radial-gradient() translate() rotate() scale() minmax() repeat() attr() env()")
CSS_PSEUDO = _w("hover active focus focus-within focus-visible visited first-child last-child nth-child() nth-of-type() only-child not() is() where() checked disabled enabled required optional empty root target before after first-line first-letter placeholder selection")
CSS_AT = _w("@media @keyframes @import @font-face @supports @layer @charset @container")

# ------------------------------------------------------------------------------------------------ HTML
HTML_TAGS = _w("""a abbr address article aside audio b base blockquote body br button canvas caption cite code col colgroup data datalist dd del
details dfn dialog div dl dt em embed fieldset figcaption figure footer form h1 h2 h3 h4 h5 h6 head header hr html i iframe img input ins kbd
label legend li link main map mark meta meter nav noscript object ol optgroup option output p picture pre progress q s samp script section
select small source span strong style sub summary sup svg table tbody td template textarea tfoot th thead time title tr track u ul var video wbr""")
HTML_VOID = set(_w("area base br col embed hr img input link meta source track wbr"))
HTML_GLOBAL_ATTRS = _w("class id style title lang dir hidden tabindex draggable contenteditable spellcheck translate role accesskey data- aria-label aria-hidden aria-describedby")
HTML_EVENTS = _w("onclick ondblclick onchange oninput onsubmit onload onerror onfocus onblur onkeydown onkeyup onkeypress onmouseover onmouseout onmousedown onmouseup onmousemove onscroll onresize ontouchstart ontouchend oncontextmenu")
HTML_ATTRS = {
    "a": _w("href target rel download hreflang type"),
    "img": _w("src alt width height loading srcset sizes decoding"),
    "input": _w("type name value placeholder required disabled checked min max step pattern maxlength minlength readonly autofocus autocomplete multiple accept size list"),
    "button": _w("type name value disabled autofocus form"),
    "form": _w("action method enctype target novalidate autocomplete"),
    "label": _w("for"),
    "link": _w("rel href type media sizes crossorigin"),
    "script": _w("src defer async type crossorigin integrity nomodule"),
    "meta": _w("charset name content http-equiv property"),
    "select": _w("name multiple size required disabled"),
    "option": _w("value selected disabled label"),
    "textarea": _w("name rows cols placeholder required disabled readonly maxlength wrap"),
    "video": _w("src controls autoplay loop muted poster preload width height playsinline"),
    "audio": _w("src controls autoplay loop muted preload"),
    "iframe": _w("src width height allow allowfullscreen loading sandbox name"),
    "td": _w("colspan rowspan headers"), "th": _w("colspan rowspan scope headers"),
    "ol": _w("start type reversed"), "canvas": _w("width height"), "source": _w("src type media srcset"),
    "svg": _w("width height viewBox xmlns fill stroke"), "details": _w("open"), "dialog": _w("open"),
    "progress": _w("value max"), "meter": _w("value min max low high optimum"), "time": _w("datetime"),
    "base": _w("href target"), "style": _w("media type"), "html": _w("lang"), "fieldset": _w("disabled name"), "optgroup": _w("label disabled"),
}
HTML_VALUES = {
    ("input", "type"): _w("text password email number tel url search date time datetime-local month week color range file checkbox radio hidden submit reset button image"),
    ("button", "type"): _w("button submit reset"),
    ("a", "target"): _w("_blank _self _parent _top"),
    ("form", "method"): _w("get post dialog"),
    ("link", "rel"): _w("stylesheet icon preload preconnect canonical manifest"),
    ("a", "rel"): _w("noopener noreferrer nofollow external"),
    ("img", "loading"): _w("lazy eager"), ("iframe", "loading"): _w("lazy eager"),
    ("script", "type"): ["module", "text/javascript", "application/json"],
    ("meta", "name"): _w("viewport description keywords author robots theme-color"),
    ("meta", "content"): ["width=device-width, initial-scale=1"],
    ("textarea", "wrap"): _w("soft hard off"),
    ("video", "preload"): _w("auto metadata none"),
    ("*", "dir"): _w("ltr rtl auto"),
    ("*", "contenteditable"): _w("true false"),
    ("*", "draggable"): _w("true false auto"),
    ("input", "autocomplete"): _w("on off name email username current-password new-password"),
}

# ------------------------------------------------------------------------------------------------ JavaScript (browser)
JS_KEYWORDS = _w("""async await break case catch class const continue debugger default delete do else export extends finally for from function if import in
instanceof let new of return static super switch this throw try typeof var void while with yield true false null undefined NaN Infinity""")
JS_GLOBALS = _w("""console document window Math JSON Object Array String Number Boolean Date RegExp Map Set WeakMap WeakSet Promise Symbol BigInt Error TypeError
RangeError parseInt parseFloat isNaN isFinite setTimeout setInterval clearTimeout clearInterval requestAnimationFrame fetch alert confirm prompt
localStorage sessionStorage location history navigator URL URLSearchParams FormData Blob File FileReader AbortController Intl structuredClone
queueMicrotask encodeURIComponent decodeURIComponent encodeURI decodeURI atob btoa globalThis""")
_FN = lambda s: s  # members listed as plain names; methods and properties are mixed on purpose (suggestions only)
MEMBERS = {
    "console": _w("log error warn info debug table dir time timeEnd group groupEnd assert clear count trace"),
    "Math": _w("abs ceil floor round max min pow sqrt random sign trunc cbrt hypot log log2 log10 exp sin cos tan atan atan2 PI E"),
    "JSON": _w("parse stringify"),
    "Object": _w("keys values entries assign freeze create defineProperty fromEntries getPrototypeOf hasOwn is"),
    "Array": _w("isArray from of"),
    "Number": _w("isInteger isFinite isNaN parseFloat parseInt MAX_SAFE_INTEGER MIN_SAFE_INTEGER EPSILON"),
    "String": _w("fromCharCode fromCodePoint raw"),
    "Date": _w("now parse UTC"),
    "Promise": _w("all allSettled any race resolve reject"),
    "document": _w("getElementById querySelector querySelectorAll createElement createTextNode addEventListener body head title cookie documentElement forms images getElementsByClassName getElementsByTagName readyState"),
    "window": _w("addEventListener alert confirm prompt innerWidth innerHeight location localStorage sessionStorage setTimeout setInterval fetch scrollTo open close document history navigator"),
    "localStorage": _w("getItem setItem removeItem clear key length"),
    "sessionStorage": _w("getItem setItem removeItem clear key length"),
    "location": _w("href reload assign replace hostname pathname search hash origin protocol"),
    "history": _w("back forward go pushState replaceState length"),
    "navigator": _w("userAgent language languages onLine clipboard geolocation share"),
}
INSTANCE_MEMBERS = {
    "string": _w("length charAt charCodeAt codePointAt concat endsWith includes indexOf lastIndexOf localeCompare match matchAll normalize padEnd padStart repeat replace replaceAll search slice split startsWith substring toLowerCase toUpperCase toString trim trimEnd trimStart at"),
    "array": _w("length at concat copyWithin entries every fill filter find findIndex findLast flat flatMap forEach includes indexOf join keys lastIndexOf map pop push reduce reduceRight reverse shift slice some sort splice toString unshift values"),
    "number": _w("toFixed toString toPrecision toLocaleString valueOf"),
    "element": _w("addEventListener removeEventListener appendChild append prepend remove removeChild replaceWith classList className id innerHTML innerText textContent value style setAttribute getAttribute removeAttribute hasAttribute querySelector querySelectorAll parentElement children firstChild lastChild nextElementSibling previousElementSibling focus blur click scrollIntoView getBoundingClientRect dataset checked disabled hidden src href"),
    "nodelist": _w("length item forEach entries keys values"),
    "map": _w("size get set has delete clear forEach keys values entries"),
    "set": _w("size add has delete clear forEach keys values entries"),
    "promise": _w("then catch finally"),
    "date": _w("getFullYear getMonth getDate getDay getHours getMinutes getSeconds getMilliseconds getTime toISOString toLocaleDateString toLocaleTimeString toLocaleString toString setFullYear setMonth setDate setHours setMinutes setSeconds"),
    "regexp": _w("test exec source flags global lastIndex"),
    "any": _w("length toString valueOf hasOwnProperty map filter forEach push split join includes indexOf slice then catch"),
}

# ------------------------------------------------------------------------------------------------ SQL
SQL_KEYWORDS = _w("""SELECT FROM WHERE INSERT INTO VALUES UPDATE SET DELETE CREATE TABLE DROP ALTER ADD COLUMN INDEX VIEW TRIGGER JOIN INNER LEFT RIGHT OUTER FULL CROSS ON
USING GROUP BY ORDER HAVING LIMIT OFFSET DISTINCT AS AND OR NOT NULL IS IN BETWEEN LIKE GLOB EXISTS CASE WHEN THEN ELSE END UNION ALL INTERSECT EXCEPT
PRIMARY KEY FOREIGN REFERENCES UNIQUE CHECK DEFAULT AUTOINCREMENT IF CONSTRAINT BEGIN COMMIT ROLLBACK TRANSACTION PRAGMA EXPLAIN WITH RECURSIVE ASC DESC
REPLACE RENAME TO TEMP TEMPORARY VIRTUAL RETURNING""")
SQL_TYPES = _w("INTEGER TEXT REAL BLOB NUMERIC BOOLEAN DATE DATETIME VARCHAR CHAR FLOAT DOUBLE DECIMAL")
SQL_FUNCS = _w("""COUNT SUM AVG MIN MAX ABS ROUND LENGTH LOWER UPPER TRIM LTRIM RTRIM SUBSTR REPLACE INSTR COALESCE IFNULL NULLIF IIF CAST DATE TIME DATETIME
STRFTIME JULIANDAY RANDOM TYPEOF GROUP_CONCAT JSON_EXTRACT JSON_OBJECT JSON_ARRAY ROW_NUMBER RANK DENSE_RANK LAG LEAD OVER PARTITION""")
