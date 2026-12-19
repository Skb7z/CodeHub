#!/usr/bin/env python3
"""Builds the TypeScript (Node.js), Lua and PHP packs from Termux packages. Output: out/<id>-android-arm64.zip"""
import gzip, json, os, re, shutil, subprocess, urllib.request, sys
from pathlib import Path

REPO = "https://packages.termux.dev/apt/termux-main/"
PREFIX = "/data/data/com.termux/files/usr"
SKIP = {"dpkg", "apt", "bash", "termux-tools", "termux-exec", "termux-keyring", "termux-licenses", "command-not-found", "coreutils"}

# id, Termux package, possible program names, language, arguments, extra environment
PACKS = [
    ("node", "nodejs", ["node"], "typescript", ["--no-warnings", "{src}"], {"OPENSSL_CONF": "/dev/null"}),
    ("lua", "lua54", ["lua5.4", "lua54", "lua"], "lua", ["-e", "io.stdout:setvbuf('no')", "{src}"], {}),
    ("php", "php", ["php"], "php", ["-n", "{src}"], {}),
]


# Termux "Depends" names that the dependency walk does not find on its own (the Lua program needs libreadline.so.8 and libncursesw.so.6)
EXTRA = {"lua": ["readline", "ncurses"]}


def get(url):
    print("GET", url, flush=True)
    with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "CodeHub-pack-builder"}), timeout=120) as r:
        return r.read()


def index():
    base = REPO + "dists/stable/main/binary-aarch64/Packages"
    try:
        txt = get(base).decode("utf-8", "replace")
    except Exception:
        txt = gzip.decompress(get(base + ".gz")).decode("utf-8", "replace")
    pkgs = {}
    for block in txt.split("\n\n"):
        f = dict(re.findall(r"^([A-Za-z-]+):\s*(.*)$", block, re.M))
        if "Package" in f and "Filename" in f:
            pkgs[f["Package"]] = f
    return pkgs


def final_target(p, pack):
    for _ in range(12):
        if not p.is_symlink():
            return p
        link = os.readlink(p)
        p = (pack / link[len(PREFIX):].lstrip("/")) if link.startswith(PREFIX) else (p.parent / link)
    return None


def build(pid, want, names, lang, args, extra, pkgs):
    work = Path("work") / pid
    pack = work / "pack"
    shutil.rmtree(work, ignore_errors=True)
    pack.mkdir(parents=True)
    order, todo = [], [want] + EXTRA.get(pid, [])
    while todo:
        n = todo.pop(0)
        if n in order or n in SKIP or n not in pkgs:
            continue
        order.append(n)
        for alt in pkgs[n].get("Depends", "").split(","):
            found = [re.sub(r"\s*\(.*\)", "", a).strip() for a in alt.split("|")]
            pick = next((x for x in found if x in pkgs), None)
            if pick:
                todo.append(pick)
    if want not in order:
        sys.exit("Not in the Termux repository: " + want)
    for n in order:
        deb = work / (n + ".deb")
        deb.write_bytes(get(REPO + pkgs[n]["Filename"]))
        ex = work / "x" / n
        ex.mkdir(parents=True)
        subprocess.run(["dpkg-deb", "-x", str(deb), str(ex)], check=True)
        root = ex / PREFIX.lstrip("/")
        if root.is_dir():
            shutil.copytree(root, pack, symlinks=True, dirs_exist_ok=True)
        deb.unlink()
    for _ in range(3):
        for p in sorted(pack.rglob("*")):
            if p.is_symlink():
                t = final_target(p, pack)
                p.unlink()
                if t is not None and t.is_file():
                    shutil.copy2(t, p)
    prog = next((x for x in names if (pack / "bin" / x).is_file()), None)
    if prog is None:
        sys.exit("Program not found in the pack: " + pid)
    for junk in ("share/man", "share/doc", "share/info", "include", "var", "tmp"):
        shutil.rmtree(pack / junk, ignore_errors=True)
    env = {"LD_LIBRARY_PATH": "{pack}/lib", **extra}
    manifest = {"version": pkgs[want].get("Version", ""), "run": {lang: ["bin/" + prog] + args}, "env": env}
    (pack / "pack.json").write_text(json.dumps(manifest, indent=2))
    zp = Path("out") / (pid + "-android-arm64")
    shutil.make_archive(str(zp), "zip", pack)
    print(pid, "ZIP size: %.1f MB" % (Path(str(zp) + ".zip").stat().st_size / 1048576))


Path("out").mkdir(exist_ok=True)
all_packages = index()
for item in PACKS:
    build(*item, all_packages)
