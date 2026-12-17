"""Run with:  python -m unittest discover -s tests/python   (pure CPython, no Android needed)."""
import json, os, queue, sys, threading, time, unittest
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "..", "app", "src", "main", "python"))
import pycode_runner as r
import pycode_pkg as pkg

HERE = os.path.dirname(os.path.abspath(__file__))


class CB:
    def __init__(s, inputs=None): s.ev, s.q, s.inputs = [], queue.Queue(), inputs
    def out(s, k, t): s.ev.append(("out", k, t))
    def requestInput(s, p): return "Bob" if s.inputs is None else (s.inputs.pop(0) if s.inputs else None)
    def paused(s, j): s.q.put(json.loads(j))
    def finished(s, c, e, reason=""): s.ev.append(("fin", c, json.loads(e) if e else None))


def start(path, debug=False, bps=None, inputs=None):
    cb = CB(inputs)
    th = threading.Thread(target=r.run, args=(path, HERE, debug, json.dumps(bps or {}), HERE, 0, 0, False, cb))
    th.start()
    return cb, th


class RunnerTests(unittest.TestCase):
    def test_error_has_line_number(self):
        cb, th = start(os.path.join(HERE, "sample_prog.py")); th.join(10)
        fin = [e for e in cb.ev if e[0] == "fin"][0]
        self.assertEqual(fin[1], 1); self.assertEqual(fin[2]["type"], "ZeroDivisionError"); self.assertEqual(fin[2]["line"], 8)

    def test_debugger_breakpoint_and_step(self):
        p = os.path.join(HERE, "sample_prog.py")
        cb, th = start(p, True, {p: [6]})
        self.assertEqual(cb.q.get(timeout=5)["line"], 6)
        r.dbg_command("into"); self.assertEqual(cb.q.get(timeout=5)["line"], 2)
        r.dbg_command("continue"); th.join(10); self.assertFalse(th.is_alive())

    def test_stop_infinite_loop(self):
        p = os.path.join(HERE, "loop_tmp.py"); open(p, "w").write("while True:\n    pass\n")
        cb, th = start(p); time.sleep(0.4); r.stop(); th.join(5)
        self.assertFalse(th.is_alive()); self.assertEqual([e for e in cb.ev if e[0] == "fin"][0][1], -15); os.remove(p)

    def _run_src(self, src, inputs=None, name="tmp_case.py"):
        p = os.path.join(HERE, name); open(p, "w", encoding="utf-8").write(src)
        try:
            cb, th = start(p, inputs=inputs); th.join(10)
        finally:
            os.remove(p)
        self.assertFalse(th.is_alive())
        return cb, "".join(e[2] for e in cb.ev if e[0] == "out"), [e for e in cb.ev if e[0] == "fin"][0]

    def test_eof_is_not_sticky(self):
        # first input() gets EOF, the second one must wait for (and get) a fresh line
        cb, out, fin = self._run_src("try:\n    input()\nexcept EOFError:\n    print('eof')\nprint('got', input())\n", inputs=[None, "hi"])
        self.assertEqual(fin[1], 0); self.assertIn("eof", out); self.assertIn("got hi", out)

    def test_stdin_has_encoding_and_buffer(self):
        src = ("import sys, io\nprint(sys.stdin.encoding, sys.stdin.isatty(), hasattr(sys.stdin, 'buffer'))\n"
               "print(sys.stdin.buffer.readline())\nprint(io.TextIOWrapper(sys.stdin.buffer, encoding='utf-8').readline().strip())\n")
        cb, out, fin = self._run_src(src, inputs=["abc", "বাংলা"])
        self.assertEqual(fin[1], 0, out); self.assertIn("utf-8 False True", out); self.assertIn("b'abc\\n'", out); self.assertIn("বাংলা", out)

    def test_stdin_read_until_eof(self):
        cb, out, fin = self._run_src("import sys\nprint(repr(sys.stdin.read()))\n", inputs=["a", "b"])
        self.assertIn("'a\\nb\\n'", out)

    def test_sleep_stops_quickly(self):
        p = os.path.join(HERE, "sleep_tmp.py"); open(p, "w").write("import time\ntime.sleep(30)\n")
        cb, th = start(p); time.sleep(0.4); t0 = time.time(); r.stop(); th.join(5)
        self.assertFalse(th.is_alive()); self.assertLess(time.time() - t0, 2)
        self.assertEqual([e for e in cb.ev if e[0] == "fin"][0][1], -15); os.remove(p)

    def test_sleep_still_sleeps_and_is_restored(self):
        real = time.sleep
        cb, out, fin = self._run_src("import time\nt=time.time()\ntime.sleep(0.2)\nprint(round(time.time()-t,1) >= 0.2)\n")
        self.assertIn("True", out); self.assertIs(time.sleep, real)

    def test_format_keeps_strings(self):
        self.assertEqual(r.format_code("x=1  \n\n\n\n\ndef f():\n\treturn 1"), "x=1\n\n\ndef f():\n    return 1\n")
        src = 's = """\n\tkeep tab  \n"""\n'
        self.assertIn("\tkeep tab  ", r.format_code(src))


class PkgTests(unittest.TestCase):
    def setUp(self): pkg._cfg.update(abi="arm64_v8a", api=34)
    def test_wheel_tags(self):
        self.assertEqual(pkg.wheel_kind("requests-2.32.0-py3-none-any.whl"), "pure")
        self.assertEqual(pkg.wheel_kind("numpy-2.2.0-cp313-cp313-android_24_arm64_v8a.whl"), "android")
        self.assertIsNone(pkg.wheel_kind("numpy-2.2.0-cp313-cp313-manylinux_2_17_x86_64.whl"))
        self.assertIsNone(pkg.wheel_kind("x-1-cp312-cp312-android_24_arm64_v8a.whl"))
    def test_specifiers(self):
        self.assertTrue(pkg.satisfies("2.1.0", ">=2.0,<3")); self.assertFalse(pkg.satisfies("3.1", ">=2.0,<3")); self.assertTrue(pkg.satisfies("1.4.2", "~=1.4"))


if __name__ == "__main__":
    unittest.main()
