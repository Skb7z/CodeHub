"""CodeHub server: online code suggestions (POST /complete). Standard library only (+ optional Jedi for Python).
It never runs anyone's code: it only reads the text it is sent and answers with a list of words."""
import hmac
import json
import os
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import engine

VERSION = "1.1.0"
KEY = os.environ.get("CODEHUB_KEY", "")                       # optional access key; the app sends it as X-CodeHub-Key
PORT = int(os.environ.get("PORT", "8080"))
MAX_BODY = 200_000
TRUST_PROXY = os.environ.get("CODEHUB_TRUST_PROXY", "1") == "1"
BURST, REFILL = 40, 20.0                                      # per visitor: 40 quick requests, then 20 per second

_buckets, _blk = {}, threading.Lock()


def allow(who):
    now = time.time()
    with _blk:
        tokens, last = _buckets.get(who, (BURST, now))
        tokens = min(BURST, tokens + (now - last) * REFILL)
        ok = tokens >= 1
        _buckets[who] = (tokens - 1 if ok else tokens, now)
        if len(_buckets) > 5000:
            _buckets.clear()
    return ok


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "CodeHub"

    def log_message(self, *a):   # never log request bodies or code
        pass

    def _who(self):
        if TRUST_PROXY:
            xf = self.headers.get("X-Forwarded-For")
            if xf:
                return xf.split(",")[0].strip()
        return self.client_address[0]

    def _send(self, code, obj=None, text=None):
        body = (text.encode() if text is not None else json.dumps(obj).encode())
        self.send_response(code)
        self.send_header("Content-Type", "text/plain" if text is not None else "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path == "/health":
            self._send(200, {"ok": True, "name": "CodeHub Server", "version": VERSION, "jedi": engine.jedi is not None,
                             "languages": list(engine.ENGINES.keys())})
        elif self.path == "/":
            self._send(200, text="CodeHub server is running.")
        else:
            self._send(404, {"error": "not found"})

    def do_POST(self):
        if self.path != "/complete":
            self._send(404, {"error": "not found"}); return
        if KEY and not hmac.compare_digest(self.headers.get("X-CodeHub-Key", ""), KEY):
            self._send(401, {"error": "bad key"}); return
        if not allow(self._who()):
            self._send(429, {"error": "slow down"}); return
        try:
            n = int(self.headers.get("Content-Length") or 0)
            if n <= 0 or n > MAX_BODY:
                raise ValueError
            data = json.loads(self.rfile.read(n).decode("utf-8"))
            code = data["code"]
            if not isinstance(code, str) or len(code) > 100_000:
                raise ValueError
            lang, pos = str(data.get("lang", "")), data.get("pos", 0)
        except Exception:  # noqa
            self._send(400, {"error": "bad request"}); return
        self._send(200, engine.complete(lang, code, pos))


def main():
    if engine.jedi is not None:   # warm Jedi up so the first suggestion is fast
        threading.Thread(target=lambda: engine.complete("python", "import os\nos.", 14), daemon=True).start()
    srv = ThreadingHTTPServer(("0.0.0.0", PORT), Handler)
    srv.daemon_threads = True
    print("CodeHub server %s on port %d (key %s, jedi %s)" % (VERSION, PORT, "required" if KEY else "off", engine.jedi is not None), flush=True)
    srv.serve_forever()


if __name__ == "__main__":
    main()
