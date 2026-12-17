#!/usr/bin/env python3
"""Builds the CodeHub "clang" compiler pack (Android arm64) from Termux's official packages.

Run by .github/workflows/build-packs.yml. Output: out/clang-android-arm64.zip (pack.json at its top).
It downloads clang, lld, libc++, the Android headers/libs and everything they depend on, flattens symbolic links
(zip files from the app cannot keep them) and writes pack.json with the right paths for this layout.
"""
import gzip, json, os, re, shutil, subprocess, sys, urllib.request
from pathlib import Path

REPO = "https://packages.termux.dev/apt/termux-main/"
PREFIX = "/data/data/com.termux/files/usr"
WANT = ["clang", "lld", "libc++", "ndk-sysroot"]
SKIP = {"dpkg", "apt", "bash", "termux-tools", "termux-exec", "termux-keyring", "termux-licenses", "command-not-found", "coreutils"}

work = Path("work"); pack = work / "pack"; out = Path("out")
shutil.rmtree(work, ignore_errors=True); pack.mkdir(parents=True); out.mkdir(exist_ok=True)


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


pkgs = index()
order, todo = [], list(WANT)
while todo:
    n = todo.pop(0)
    if n in order or n in SKIP:
        continue
    if n not in pkgs:
        print("  (not in repo, skipped):", n); continue
    order.append(n)
    for alt in pkgs[n].get("Depends", "").split(","):
        names = [re.sub(r"\s*\(.*\)", "", a).strip() for a in alt.split("|")]
        pick = next((x for x in names if x in pkgs), None)
        if pick:
            todo.append(pick)
print("PACKAGES:", ", ".join(order), flush=True)

dl = work / "debs"; dl.mkdir()
for n in order:
    deb = dl / (n + ".deb")
    deb.write_bytes(get(REPO + pkgs[n]["Filename"]))
    ex = work / "x" / n
    ex.mkdir(parents=True)
    subprocess.run(["dpkg-deb", "-x", str(deb), str(ex)], check=True)
    root = ex / PREFIX.lstrip("/")
    if root.is_dir():
        shutil.copytree(root, pack, symlinks=True, dirs_exist_ok=True)
    deb.unlink()
shutil.rmtree(work / "x", ignore_errors=True)


def final_target(p):
    for _ in range(12):
        if not p.is_symlink():
            return p
        link = os.readlink(p)
        p = (pack / link[len(PREFIX):].lstrip("/")) if link.startswith(PREFIX) else (p.parent / link)
    return None


# a zip made on the phone cannot hold symbolic links: replace each one with a copy of its target
for _ in range(3):
    for p in sorted(pack.rglob("*")):
        if p.is_symlink():
            t = final_target(p)
            p.unlink()
            if t is not None and t.is_file():
                shutil.copy2(t, p)

lib = pack / "lib"
# system library stubs must not hide the phone's real ones when the compiler itself starts
(pack / "syslib").mkdir(exist_ok=True)
for n in ("libc.so", "libm.so", "libdl.so", "liblog.so"):
    if (lib / n).exists():
        shutil.move(str(lib / n), str(pack / "syslib" / n))
(pack / "runlib").mkdir(exist_ok=True)
for n in ("libc++_shared.so",):
    if (lib / n).exists():
        shutil.copy2(lib / n, pack / "runlib" / n)

clang_dirs = sorted(p for p in (lib / "clang").glob("*") if p.is_dir()) if (lib / "clang").is_dir() else []
res = "{pack}/lib/clang/" + clang_dirs[-1].name if clang_dirs else None
ver = clang_dirs[-1].name if clang_dirs else "unknown"

common = ["--target=aarch64-linux-android24", "--ld-path={pack}/bin/ld.lld", "-fuse-ld=lld", "-w", "-I{dir}",
          "-L{pack}/lib", "-B{pack}/lib", "-L{pack}/syslib", "-L/system/lib64"]
if res:
    common += ["-resource-dir", res]
inc = []
if (pack / "include/aarch64-linux-android").is_dir():
    inc += ["-isystem", "{pack}/include/aarch64-linux-android"]
inc += ["-isystem", "{pack}/include"]
inc_cpp = (["-isystem", "{pack}/include/c++/v1"] if (pack / "include/c++/v1").is_dir() else []) + inc

manifest = {
    "version": ver,
    "unbuffer": True,
    "link_via_driver": True,
    "compile": {
        "c": ["bin/clang"] + common + inc + ["{src}", "-o", "{out}"],
        "cpp": ["bin/clang", "--driver-mode=g++", "-std=c++17", "-stdlib=libc++"] + common + inc_cpp + ["{src}", "-o", "{out}"],
    },
    "env": {"LD_LIBRARY_PATH": "{pack}/lib"},
    "run_env": {"LD_LIBRARY_PATH": "{pack}/runlib"},
}
(pack / "pack.json").write_text(json.dumps(manifest, indent=2))
print(json.dumps(manifest, indent=2))
for need in ("bin/clang", "bin/ld.lld"):
    if not (pack / need).is_file():
        sys.exit("MISSING in pack: " + need)

for junk in ("share/man", "share/doc", "share/info", "var", "etc/apt", "tmp"):
    shutil.rmtree(pack / junk, ignore_errors=True)

zp = out / "clang-android-arm64"
shutil.make_archive(str(zp), "zip", pack)
print("ZIP size: %.1f MB" % (Path(str(zp) + ".zip").stat().st_size / 1048576))
