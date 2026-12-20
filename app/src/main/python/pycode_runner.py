"""PyCode execution engine: runs a script, captures I/O, supports real debugging via sys.settrace."""
import builtins
import ctypes
import importlib
import importlib.machinery
import inspect
import io
import json
import os
import signal
import sys
import shutil
import socket
import tempfile
import threading
import time
import traceback
import ast

HERE = os.path.abspath(__file__)


class PyCodeStop(BaseException):
    """Injected into the running thread to stop a program (BaseException so user code does not swallow it)."""


_state = {"running": False, "tid": None, "stopping": False, "reason": None, "dbg": None}
_lock = threading.Lock()


class _Limit:
    def __init__(self, n):
        self.left = n
        self.hit = False


class _Out(io.TextIOBase):
    def __init__(self, cb, kind, limit):
        self.cb, self.kind, self.limit = cb, kind, limit

    def writable(self):
        return True

    def isatty(self):
        return False

    @property
    def encoding(self):
        return "utf-8"

    def write(self, s):
        if not isinstance(s, str):
            s = str(s)
        if not s:
            return 0
        lim = self.limit
        if lim.left is not None:
            if lim.hit:
                raise PyCodeStop()
            lim.left -= len(s)
            if lim.left < 0:
                lim.hit = True
                _state["reason"] = "output limit"
                self.cb.out("info", "\n[PyCode] Output limit reached - program stopped.\n")
                raise PyCodeStop()
        self.cb.out(self.kind, s)
        return len(s)

    def flush(self):
        pass


class _InBytes(io.RawIOBase):
    """Binary side of stdin (sys.stdin.buffer): serves the same lines as the text wrapper, encoded as UTF-8."""

    def __init__(self, text_in):
        self._t = text_in
        self._pending = b""

    def readable(self):
        return True

    def isatty(self):
        return False

    def readinto(self, b):
        if not self._pending:
            ln = self._t.readline()
            if not ln:
                return 0
            self._pending = ln.encode("utf-8")
        n = min(len(b), len(self._pending))
        b[:n] = self._pending[:n]
        self._pending = self._pending[n:]
        return n


class _In(io.TextIOBase):
    """sys.stdin. Every readline() asks the UI for one line; EOF is reported once per request (it is never sticky)."""

    def __init__(self, cb):
        self.cb = cb
        self.buffer = io.BufferedReader(_InBytes(self))

    @property
    def encoding(self):
        return "utf-8"

    @property
    def errors(self):
        return "strict"

    @property
    def name(self):
        return "<stdin>"

    @property
    def line_buffering(self):
        return True

    def readable(self):
        return True

    def isatty(self):
        return False

    def fileno(self):
        raise io.UnsupportedOperation("fileno")

    def readline(self, size=-1):
        line = self.cb.requestInput("")
        if line is None:
            if _state["stopping"]:
                raise PyCodeStop()
            return ""
        return line + "\n"

    def read(self, size=-1):
        parts = []
        while True:
            ln = self.readline()
            if not ln:
                break
            parts.append(ln)
            if size is not None and size >= 0 and sum(map(len, parts)) >= size:
                break
        txt = "".join(parts)
        if size is not None and size >= 0:
            txt = txt[:size]  # NB: any surplus of the last line is dropped, as this stream is line based
        return txt


_real_sleep = time.sleep


def _cancel_sleep(secs):
    """time.sleep() that notices Stop within ~50 ms (the stop request cannot interrupt a blocking C call)."""
    if threading.get_ident() != _state.get("tid"):
        return _real_sleep(secs)
    try:
        secs = float(secs)
    except (TypeError, ValueError):
        return _real_sleep(secs)  # let the real function raise the proper error
    if secs < 0:
        return _real_sleep(secs)
    end = time.monotonic() + secs
    while True:
        if _state["stopping"]:
            raise PyCodeStop()
        left = end - time.monotonic()
        if left <= 0:
            return None
        _real_sleep(min(left, 0.05))


def _srepr(v, n=200):
    try:
        r = repr(v)
    except Exception as e:  # noqa
        r = "<repr failed: %s>" % type(e).__name__
    return r if len(r) <= n else r[:n] + "..."


def _is_user_file(fn, root):
    return bool(root) and fn.startswith(root) and "site-packages" not in fn


class Debugger:
    """Real line tracer. Pauses on breakpoints / steps; exposes variables, call stack and watches."""

    def __init__(self, cb, root, bps, stop_on_entry):
        self.cb, self.root = cb, root
        self.bps = set()
        self.set_breakpoints(bps)
        self.cv = threading.Condition()
        self.cmd = None
        self.mode = "into" if stop_on_entry else "continue"
        self.stopframe = None
        self.watches = []
        self.cur = None
        self.paused = False

    def set_breakpoints(self, bps):
        self.bps = {(f, int(n)) for f, lines in bps.items() for n in lines}

    # --- trace functions
    def trace(self, frame, event, arg):
        if event == "call" and _is_user_file(frame.f_code.co_filename, self.root):
            return self._local
        return None

    def _is_descendant(self, frame, anc):
        f = frame
        while f is not None:
            if f is anc:
                return True
            f = f.f_back
        return False

    def _should_stop(self, frame):
        if (frame.f_code.co_filename, frame.f_lineno) in self.bps:
            return True
        m = self.mode
        if m == "into":
            return True
        if m in ("over", "out"):
            if self.stopframe is None:
                return False
            return frame is self.stopframe or not self._is_descendant(frame, self.stopframe)
        return False

    def _local(self, frame, event, arg):
        if event == "line" and self._should_stop(frame):
            self._pause(frame)
        return self._local

    def _pause(self, frame):
        self.cur = frame
        self.paused = True
        try:
            self.cb.paused(json.dumps(self.snapshot(frame)))
            with self.cv:
                self.cmd = None
                while self.cmd is None:
                    self.cv.wait(0.2)
                cmd = self.cmd
        finally:
            self.paused = False
            self.cur = None
        if cmd == "stop":
            raise PyCodeStop()
        self.mode = cmd
        if cmd == "over":
            self.stopframe = frame
        elif cmd == "out":
            self.stopframe = frame.f_back
            if self.stopframe is None:
                self.mode = "continue"
        else:
            self.stopframe = None

    # --- commands from the UI thread
    def command(self, cmd):
        with self.cv:
            if cmd == "pause" and not self.paused:
                self.mode, self.stopframe = "into", None
                return
            self.cmd = cmd
            self.cv.notify_all()

    # --- inspection (only real values)
    def variables(self, frame):
        out = []
        try:
            items = list(frame.f_locals.items())
        except Exception:
            items = []
        for k, v in items:
            if k.startswith("__") and k.endswith("__"):
                continue
            if inspect.ismodule(v) and frame.f_code.co_name == "<module>":
                continue
            out.append({"name": k, "type": type(v).__name__, "value": _srepr(v)})
        return out

    def stack(self, frame):
        out, f = [], frame
        while f is not None:
            if _is_user_file(f.f_code.co_filename, self.root):
                out.append({"name": f.f_code.co_name, "file": f.f_code.co_filename, "line": f.f_lineno})
            f = f.f_back
        return out

    def eval_watches(self, frame):
        res = []
        for expr in self.watches:
            try:
                val = eval(expr, frame.f_globals, frame.f_locals)  # user-requested expression
                res.append({"expr": expr, "value": _srepr(val), "type": type(val).__name__})
            except Exception as e:  # noqa
                res.append({"expr": expr, "value": "<%s: %s>" % (type(e).__name__, e), "type": "error"})
        return res

    def snapshot(self, frame):
        return {"file": frame.f_code.co_filename, "line": frame.f_lineno, "vars": self.variables(frame),
                "stack": self.stack(frame), "watch": self.eval_watches(frame)}


def _error_info(e, root):
    te = traceback.TracebackException.from_exception(e)
    frames = []
    for fs in te.stack:
        if fs.filename == HERE or "pycode_runner" in fs.filename:
            continue
        frames.append({"file": fs.filename, "line": fs.lineno, "name": fs.name, "text": fs.line or ""})
    if isinstance(e, SyntaxError) and e.filename and e.lineno:
        frames.append({"file": e.filename, "line": e.lineno, "name": "<syntax>", "text": (e.text or "").rstrip("\n")})
    user = [f for f in frames if _is_user_file(f["file"], root)]
    last = (user or frames or [None])[-1]
    return {"type": type(e).__name__, "message": str(e), "frames": frames,
            "file": last["file"] if last else "", "line": last["line"] if last else 0}




# ---- tkinter / turtle: no desktop window system on Android
_NO_GUI_MSG = ("%s needs a desktop window system, which Android does not have, so it cannot run in CodeHub and no package can add it. "
               "For something visual, write an HTML page (HTML + CSS + JavaScript, with Script view) or use libraries that make pictures, such as matplotlib or Pillow.")


class _NoDesktopGui:
    names = {"tkinter", "_tkinter", "Tkinter", "turtle"}

    @classmethod
    def find_spec(cls, name, path=None, target=None):
        top = name.split(".")[0]
        if top in cls.names:
            raise ModuleNotFoundError(_NO_GUI_MSG % ("'" + top + "'"), name=name)
        return None


if _NoDesktopGui not in sys.meta_path:
    sys.meta_path.insert(0, _NoDesktopGui)


# ---- Preview of what a program makes: web servers (Flask, http.server ...), matplotlib figures, Pillow images.
# The app is told through cb.server(host, port) and cb.image(path) and shows them in the preview.
_cur = {"cb": None}
_img = {"dir": None, "n": 0}


def _next_image_path():
    _img["n"] += 1
    os.makedirs(_img["dir"], exist_ok=True)
    return os.path.join(_img["dir"], "%03d.png" % _img["n"])


def _patch_pyplot(mod):
    if getattr(mod, "_codehub_patched", False):
        return
    orig_show = mod.show

    def show(*args, **kwargs):
        cb = _cur["cb"]
        if cb is None or _img["dir"] is None:
            return orig_show(*args, **kwargs)
        for num in list(mod.get_fignums()):
            fig = mod.figure(num)
            path = _next_image_path()
            fig.savefig(path, format="png", dpi=150, bbox_inches="tight", facecolor=fig.get_facecolor())
            cb.image(path)
        mod.close("all")

    mod.show = show
    mod._codehub_patched = True


def _patch_pil(mod):
    if getattr(mod, "_codehub_patched", False):
        return
    orig_show = mod.Image.show

    def show(self, title=None, command=None):
        cb = _cur["cb"]
        if cb is None or _img["dir"] is None:
            return orig_show(self, title, command)
        path = _next_image_path()
        try:
            self.save(path, "PNG")
        except Exception:  # noqa  (a mode PNG cannot hold, for example CMYK)
            self.convert("RGB").save(path, "PNG")
        cb.image(path)

    mod.Image.show = show
    mod._codehub_patched = True




def _patch_cv2(module):
    """cv2.imshow() has no window to draw in on Android: save the frame as a picture and show that instead."""
    targets = [m for m in (sys.modules.get("cv2"), module) if m is not None]
    if not targets or getattr(targets[0], "_codehub_patched", False):
        return
    cv2 = targets[0]
    wins = {}
    last = {}
    orig_waitkey = getattr(cv2, "waitKey", None)

    def imshow(winname, mat):
        cb = _cur["cb"]
        if cb is None or _img["dir"] is None:
            raise RuntimeError("cv2.imshow is not available here")
        name = str(winname)
        if name not in wins:
            wins[name] = _next_image_path()   # one picture per window: later frames replace it
        path = wins[name]
        if not cv2.imwrite(path, mat):
            raise ValueError("cv2.imshow could not save this image")
        now = time.time()
        if now - last.get(name, 0) >= 0.3:   # a video loop must not flood the screen
            last[name] = now
            cb.image(path)

    def waitkey(delay=0):
        if delay and delay > 0:
            time.sleep(delay / 1000.0)
        return -1   # no keyboard in a window that does not exist; never block forever

    def noop(*a, **k):
        return None

    cv2.imshow = imshow
    cv2.waitKey = waitkey
    for fn in ("namedWindow", "destroyAllWindows", "destroyWindow", "moveWindow", "resizeWindow", "setWindowTitle", "startWindowThread"):
        setattr(cv2, fn, noop)
    for m in targets:
        try:
            m._codehub_patched = True
        except Exception:  # noqa
            pass


_POST_IMPORT = {"matplotlib.pyplot": _patch_pyplot, "PIL.Image": _patch_pil, "cv2": _patch_cv2}


class _PostImport:
    """Runs a patch right after matplotlib.pyplot / PIL.Image are imported (they are found by the normal import system)."""
    @classmethod
    def find_spec(cls, name, path=None, target=None):
        fn = _POST_IMPORT.get(name)
        if fn is None:
            return None
        try:
            spec = importlib.machinery.PathFinder.find_spec(name, path)
            loader = spec.loader if spec else None
            if loader is None or not hasattr(loader, "exec_module"):
                return None
            orig = loader.exec_module

            def exec_module(module):
                orig(module)
                try:
                    fn(module)
                except Exception:  # noqa
                    pass

            loader.exec_module = exec_module
            return spec
        except Exception:  # noqa
            return None


if _PostImport not in sys.meta_path:
    sys.meta_path.insert(0, _PostImport)


def _begin_preview(cb):
    """Called when a run starts: fresh image folder, headless matplotlib, and a socket hook that reports the first server."""
    _cur["cb"] = cb
    base = os.path.join(tempfile.gettempdir(), "codehub_img")
    shutil.rmtree(base, ignore_errors=True)
    _img["dir"] = os.path.join(base, "run"); _img["n"] = 0
    os.environ["MPLBACKEND"] = "Agg"
    for name, fn in _POST_IMPORT.items():   # already imported in an earlier run of this app session
        m = sys.modules.get(name)
        if m is not None:
            try:
                fn(m)
            except Exception:  # noqa
                pass
    import warnings
    orig_warn = warnings.showwarning

    def showwarning(message, category, filename, lineno, file=None, line=None):
        if file is not None:
            return orig_warn(message, category, filename, lineno, file, line)
        try:
            cb.out("warn", warnings.formatwarning(message, category, filename, lineno, line))
        except Exception:  # noqa
            orig_warn(message, category, filename, lineno, file, line)

    warnings.showwarning = showwarning
    had = "listen" in socket.socket.__dict__
    orig = socket.socket.listen
    socks = []
    reported = [False]

    def listen(self, *a):
        r = orig(self, *a)
        try:
            if self.family in (socket.AF_INET, socket.AF_INET6) and self.type == socket.SOCK_STREAM:
                addr = self.getsockname()
                socks.append(self)
                if not reported[0] and int(addr[1]) > 0:
                    reported[0] = True
                    cb.server(str(addr[0]), int(addr[1]))
        except Exception:  # noqa
            pass
        return r

    socket.socket.listen = listen
    return had, orig, socks, orig_warn


def _end_preview(state):
    _cur["cb"] = None
    had, orig, socks, orig_warn = state
    try:
        import warnings
        warnings.showwarning = orig_warn
    except Exception:  # noqa
        pass
    try:
        if had:
            socket.socket.listen = orig
        else:
            del socket.socket.listen
    except Exception:  # noqa
        pass
    for sk in socks:   # a server that was not shut down would keep its port busy for the next run
        try:
            sk.close()
        except Exception:  # noqa
            pass



# ---- keeping CodeHub alive: memory guard and leftover child processes
def _rss_bytes():
    try:
        with open("/proc/self/statm") as f:
            return int(f.read().split()[1]) * os.sysconf("SC_PAGE_SIZE")
    except Exception:  # noqa
        return 0


def _mem_available():
    try:
        with open("/proc/meminfo") as f:
            for line in f:
                if line.startswith("MemAvailable:"):
                    return int(line.split()[1]) * 1024
    except Exception:  # noqa
        pass
    return 0


def _start_memory_guard(cb):
    """Android closes the whole app when it runs out of memory. Stop the program first, with a clear message."""
    avail = _mem_available()
    if avail <= 0:
        return None
    base = _rss_bytes()
    allowed = max(256 * 1024 * 1024, int(avail * 0.6))
    done = threading.Event()

    def watch():
        while not done.wait(0.15):
            if _rss_bytes() - base > allowed:
                _state["reason"] = "memory limit"
                cb.out("info", "\n[PyCode] Memory limit reached (%d MB) - program stopped to keep CodeHub running.\n" % (allowed // 1048576))
                stop("memory limit")
                return

    threading.Thread(target=watch, daemon=True).start()
    return done


def _descendants(pid):
    kids = {}
    try:
        for name in os.listdir("/proc"):
            if name.isdigit():
                try:
                    with open("/proc/%s/stat" % name) as f:
                        st = f.read()
                    kids.setdefault(int(st[st.rindex(")") + 2:].split()[1]), []).append(int(name))
                except Exception:  # noqa
                    pass
    except Exception:  # noqa
        return []
    out, todo = [], [pid]
    while todo:
        for c in kids.get(todo.pop(), []):
            out.append(c)
            todo.append(c)
    return out


def _kill_children(cb):
    """When the script is over, programs it started (subprocess.Popen, os.fork ...) must not keep running unseen."""
    left = _descendants(os.getpid())
    for p in left:
        try:
            os.kill(p, signal.SIGKILL)
        except Exception:  # noqa
            pass
    if left:
        cb.out("info", "\n[PyCode] %d background process(es) started by the program were stopped.\n" % len(left))


def run(path, cwd, debug, bps_json, root, out_limit_bytes, time_limit_s, stop_on_entry, cb):
    with _lock:
        if _state["running"]:
            cb.finished(-1, json.dumps({"type": "RuntimeError", "message": "A program is already running", "frames": [], "file": "", "line": 0}), "")
            return
        _state.update(running=True, tid=threading.get_ident(), stopping=False, reason=None, dbg=None, cleaning=False, gen=_state.get("gen", 0) + 1)
    old = (sys.stdout, sys.stderr, sys.stdin, builtins.input, list(sys.argv), os.getcwd(), list(sys.path))
    lim = _Limit(out_limit_bytes if out_limit_bytes and out_limit_bytes > 0 else None)
    sys.stdout, sys.stderr, sys.stdin = _Out(cb, "stdout", lim), _Out(cb, "stderr", lim), _In(cb)

    def _input(prompt=""):
        sys.stdout.write(str(prompt))
        line = cb.requestInput(str(prompt))
        if line is None:
            if _state["stopping"]:
                raise PyCodeStop()
            raise EOFError("EOF when reading a line")
        return line

    builtins.input = _input
    time.sleep = _cancel_sleep
    code_, err, timer, memguard = 0, None, None, None
    pv = None
    try:
        pv = _begin_preview(cb)
        os.chdir(cwd)
        sys.path.insert(0, os.path.dirname(path))
        sys.argv = [path]
        with open(path, "rb") as f:
            data = f.read()
        if b"\x00" in data[:8192]:
            raise ValueError("This file looks binary, not Python source code")
        compiled = compile(data.decode("utf-8"), path, "exec")
        g = {"__name__": "__main__", "__file__": path, "__builtins__": builtins, "__doc__": None}
        if time_limit_s and time_limit_s > 0:
            def _tl():
                _state["reason"] = "time limit"
                cb.out("info", "\n[PyCode] Time limit reached - stopping program.\n")
                stop("time limit")
            timer = threading.Timer(time_limit_s, _tl)
            timer.daemon = True
            timer.start()
        memguard = _start_memory_guard(cb)
        if debug:
            dbg = Debugger(cb, root, json.loads(bps_json or "{}"), stop_on_entry)
            _state["dbg"] = dbg
            sys.settrace(dbg.trace)
        exec(compiled, g)
    except SystemExit as e:
        c = e.code
        if c is None:
            code_ = 0
        elif isinstance(c, int):
            code_ = c
        else:
            sys.stderr.write(str(c) + "\n")
            code_ = 1
    except PyCodeStop:
        code_ = -15
    except BaseException as e:  # noqa
        code_ = 1
        err = _error_info(e, root)
    finally:
        # Stop keeps injecting PyCodeStop every 0.5 s until the run is over; a late one must not abort this clean-up
        # (a program that was not cleaned up would stay "running" and block every next run).
        _state["cleaning"] = True
        reason = None
        for _attempt in range(20):
            try:
                sys.settrace(None)
                if pv is not None:
                    _end_preview(pv)
                if timer:
                    timer.cancel()
                if memguard:
                    memguard.set()
                try:
                    _kill_children(cb)
                except Exception:  # noqa
                    pass
                sys.stdout, sys.stderr, sys.stdin, builtins.input = old[0], old[1], old[2], old[3]
                time.sleep = _real_sleep
                sys.argv = old[4]
                try:
                    os.chdir(old[5])
                except Exception:  # noqa
                    pass
                sys.path[:] = old[6]
                with _lock:
                    reason = _state["reason"]
                    _state.update(running=False, tid=None, stopping=False, dbg=None, cleaning=False)
                break
            except PyCodeStop:
                continue

    cb.finished(code_, json.dumps(err) if err else "", reason or "")


def stop(reason="user"):
    with _lock:
        if not _state["running"]:
            return False
        _state["stopping"] = True
        if reason:
            _state["reason"] = _state["reason"] or reason
        dbg, tid, gen = _state["dbg"], _state["tid"], _state["gen"]   # gen: a later run may get the same thread id
    if dbg:
        dbg.command("stop")

    def injector():
        while True:
            with _lock:
                if not _state["running"] or _state["tid"] != tid or _state["gen"] != gen or _state.get("cleaning"):
                    return
                ctypes.pythonapi.PyThreadState_SetAsyncExc(ctypes.c_ulong(tid), ctypes.py_object(PyCodeStop))
            time.sleep(0.5)

    threading.Thread(target=injector, daemon=True).start()
    return True


def is_running():
    return _state["running"]


def dbg_command(cmd):
    d = _state.get("dbg")
    if d:
        d.command(cmd)
        return True
    return False


def set_breakpoints(bps_json):
    d = _state.get("dbg")
    if d:
        d.set_breakpoints(json.loads(bps_json))


def set_watches(watch_json):
    """Store watch expressions; if paused, return freshly evaluated results (JSON)."""
    d = _state.get("dbg")
    if not d:
        return "[]"
    d.watches = json.loads(watch_json)
    fr = d.cur
    return json.dumps(d.eval_watches(fr) if fr is not None else [])


# ------------------------------------------------------------------ editor helpers
_DENY = {"antigravity", "this", "idlelib", "tkinter", "turtle", "turtledemo", "__main__", "pydoc_data", "lib2to3",
         "test", "_pyrepl", "ensurepip", "venv", "pip", "setuptools"}


def module_names():
    names = {n for n in sys.stdlib_module_names if not n.startswith("_") and n not in _DENY}
    try:
        import pkgutil
        for m in pkgutil.iter_modules():
            if not m.name.startswith("_") and m.name not in _DENY:
                names.add(m.name)
    except Exception:  # noqa
        pass
    return json.dumps(sorted(names))


def module_members(mod):
    if mod.split(".")[0] in _DENY:
        return "[]"
    try:
        m = importlib.import_module(mod)
    except BaseException:  # noqa
        return "[]"
    out = []
    for n in dir(m):
        if n.startswith("_"):
            continue
        try:
            v = getattr(m, n)
        except Exception:  # noqa
            continue
        kind = "class" if inspect.isclass(v) else "module" if inspect.ismodule(v) else "function" if callable(v) else "variable"
        out.append([n, kind])
    return json.dumps(out[:400])


def format_code(text):
    """Conservative formatter: trailing whitespace, tab indents -> 4 spaces, <=2 blank lines, final newline.
    Only applied if the resulting code has an identical AST (so strings are never altered)."""
    def light(t):
        return "\n".join(l.rstrip() for l in t.replace("\r\n", "\n").split("\n")).rstrip("\n") + "\n"

    def full(t):
        out, blank = [], 0
        for l in t.replace("\r\n", "\n").split("\n"):
            s = l.lstrip("\t ")
            l = (l[: len(l) - len(s)].replace("\t", "    ") + s).rstrip()
            if not l:
                blank += 1
                if blank > 2:
                    continue
            else:
                blank = 0
            out.append(l)
        while out and out[-1] == "":
            out.pop()
        return "\n".join(out) + "\n"

    try:
        ref = ast.dump(ast.parse(text))
    except SyntaxError:
        return light(text)  # cannot verify strings; only trim trailing whitespace
    for cand in (full(text), light(text)):
        try:
            if ast.dump(ast.parse(cand)) == ref:
                return cand
        except SyntaxError:
            pass
    return text


def python_info():
    import platform
    return json.dumps({"version": sys.version.split()[0], "impl": platform.python_implementation(), "machine": platform.machine(),
                       "prefix": sys.prefix})
