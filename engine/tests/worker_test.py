# SPDX-License-Identifier: GPL-3.0-or-later
"""Brief P10f, test C65: dtb_worker (engine/tests/dtb_worker.c) from outside, as a server runs it.

  python3 -I worker_test.py <dtb_worker> <engine root> <work dir> <raw> <xmp> <cli.png> <class> [<models dir>]

Prints one "PASS <what>: <detail>" or "FAIL <what>: <detail>" line per check and "NUMBERS <json>"; exit 1 on a FAIL.
Checks: the export of the phone (dtb_export_ex) through the worker, full size PNG, against darktable-cli of the same
build (compare.py, the default tolerance of the bridge tests); a JPEG at a long edge of 1024 px; progress lines whose
fraction never goes back; a bad request (exit 2); with models: installed through the worker; raw denoise -> DNG that the
worker and darktable-cli open again (Bayer: CFA DNG; X-Trans: linear DNG); denoise and 2x upscale (input 512 / 256 px)
-> TIFF of the expected size; desktop's names with out_dir (_raw-denoise.dng, then _1); a denoise stopped with SIGTERM
-> exit 3, no file, no partial file.
"""
import json
import os
import signal
import struct
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
worker, root, work, raw, xmp, cli_png, klass = sys.argv[1:8]
models = sys.argv[8] if len(sys.argv) > 8 else ""
os.makedirs(work, exist_ok=True)
failed = False
numbers = {}


def report(ok, what, detail):
    global failed
    print(("PASS" if ok else "FAIL"), what + ":", detail, flush=True)
    failed |= not ok


def run(req, timeout=3600, extra=()):
    args = [worker, "--root", root, "--work", os.path.join(work, "w")] + list(extra)
    if models:
        args += ["--models", os.path.join(work, "ai-models")]
    p = subprocess.run(args + ["-"], input=json.dumps(req), capture_output=True, text=True, timeout=timeout)
    events = []
    for line in p.stdout.splitlines():
        try:
            events.append(json.loads(line))
        except ValueError:
            report(False, "json", "not a JSON line: " + line[:200])
    with open(os.path.join(work, "worker-stderr.log"), "a") as f:
        f.write(p.stderr)
    return p.returncode, events


def ev(events, name):
    return [e for e in events if e.get("event") == name]


def tiff_size(path):
    with open(path, "rb") as f:
        d = f.read(1 << 16)
    le = d[:2] == b"II"
    e = "<" if le else ">"
    off = struct.unpack(e + "I", d[4:8])[0]
    n = struct.unpack(e + "H", d[off:off + 2])[0]
    w = h = None
    for i in range(n):
        tag, typ, cnt, val = struct.unpack(e + "HHII", d[off + 2 + 12 * i: off + 14 + 12 * i])
        if typ == 3:
            val = struct.unpack(e + "H", d[off + 2 + 12 * i + 8: off + 2 + 12 * i + 10])[0]
        if tag == 256:
            w = val
        if tag == 257:
            h = val
    return w, h


def png_size(path):
    with open(path, "rb") as f:
        d = f.read(32)
    return struct.unpack(">II", d[16:24])


def jpeg_size(path):
    with open(path, "rb") as f:
        d = f.read()
    i = 2
    while i < len(d):
        if d[i] != 0xFF:
            i += 1
            continue
        m = d[i + 1]
        if m in (0xC0, 0xC1, 0xC2):
            h, w = struct.unpack(">HH", d[i + 5:i + 9])
            return w, h
        i += 2 + struct.unpack(">H", d[i + 2:i + 4])[0]
    return None


def monotonic(events):
    last = -1.0
    for e in ev(events, "progress"):
        if e["overall"] < last - 1e-9:
            return False
        last = e["overall"]
    return True


# 1. export, full size PNG, against darktable-cli
out = os.path.join(work, "export.png")
if os.path.exists(out):
    os.unlink(out)
t0 = time.time()
rc, events = run({"task": "export", "options": {"format": "png"}, "items": [{"id": 1, "raw": raw, "xmp": xmp, "out": out}]})
numbers["export_full_png_s"] = round(time.time() - t0, 2)
report(rc == 0 and os.path.exists(out), "export", f"exit {rc}, {len(ev(events, 'progress'))} progress lines, end {ev(events, 'end')[-1:]}")
report(len(ev(events, "progress")) >= 3 and monotonic(events), "progress", "export progress lines in order")
if os.path.exists(out):
    c = subprocess.run([sys.executable, "-I", os.path.join(HERE, "compare.py"), out, cli_png], capture_output=True, text=True)
    report(c.returncode == 0, "export vs darktable-cli", (c.stdout + c.stderr).strip()[-300:])

# 2. JPEG at 1024 px, twice in one request (the second keeps the first: _1)
outdir = os.path.join(work, "jpeg")
os.makedirs(outdir, exist_ok=True)
for f in os.listdir(outdir):
    os.unlink(os.path.join(outdir, f))
t0 = time.time()
rc, events = run({"task": "export", "options": {"format": "jpeg", "quality": 90, "max_width": 1024, "max_height": 1024},
                  "items": [{"id": "a", "raw": raw, "xmp": xmp, "out_dir": outdir}, {"id": "b", "raw": raw, "xmp": xmp, "out_dir": outdir}]})
numbers["export_two_1024_jpeg_s"] = round(time.time() - t0, 2)
done = ev(events, "done")
names = sorted(os.path.basename(d["out"]) for d in done)
stem = os.path.splitext(os.path.basename(raw))[0]
sizes = [jpeg_size(d["out"]) for d in done]
report(rc == 0 and names == [stem + ".jpg", stem + "_1.jpg"] and all(s and max(s) == 1024 for s in sizes),
       "export jpeg 1024", f"exit {rc}, files {names}, sizes {sizes}, ids {[d['id'] for d in done]}")

# 3. a bad request
rc, events = run({"task": "nothing"})
report(rc == 2 and ev(events, "end") and ev(events, "end")[0]["state"] == "failed", "bad request", f"exit {rc}")
rc, events = run({"task": "export", "items": [{"id": 9, "raw": raw + ".missing", "out": os.path.join(work, "x.jpg")}]})
f = ev(events, "failed")
report(rc == 1 and f and f[0]["id"] == 9 and f[0]["error"], "missing file", f"exit {rc}, {f[:1]}")

if models:
    # 4. models through the worker
    files = sorted(os.path.join(models, f) for f in os.listdir(models) if f.endswith(".dtmodel"))
    rc, events = run({"task": "install", "files": files})
    ai = (ev(events, "models") or [{}])[0].get("ai") or {}
    inst = sorted(m["id"] for m in ai.get("models", []) if m.get("installed"))
    report(rc == 0 and len(ev(events, "done")) == len(files), "install", f"exit {rc}, installed {inst}")

    # 5. raw denoise -> DNG next to a copy of the raw (desktop's name), then again (_1)
    rdir = os.path.join(work, "rawdn")
    os.makedirs(rdir, exist_ok=True)
    for f in os.listdir(rdir):
        os.unlink(os.path.join(rdir, f))
    t0 = time.time()
    rc, events = run({"task": "rawdenoise", "items": [{"id": 5, "raw": raw, "xmp": xmp, "out_dir": rdir},
                                                      {"id": 6, "raw": raw, "xmp": xmp, "out_dir": rdir}]})
    done = ev(events, "done")
    numbers["rawdenoise_two_s"] = round(time.time() - t0, 2)
    names = sorted(os.path.basename(d["out"]) for d in done)
    res = done[0]["result"] if done else {}
    numbers["rawdenoise"] = res
    want_sensor = "bayer" if klass == "bayer" else "x-trans"
    report(rc == 0 and names == [stem + "_raw-denoise.dng", stem + "_raw-denoise_1.dng"] and res.get("sensor") == want_sensor
           and not [f for f in os.listdir(rdir) if ".dtb-part-" in f],
           "rawdenoise", f"exit {rc}, files {names}, result {res}, model progress lines "
           f"{len([e for e in ev(events, 'progress') if e['phase'] == 'model'])}, errors {ev(events, 'failed')}")
    if done:
        dng = done[0]["out"]
        back = os.path.join(work, "dng-back.png")
        rc2, ev2 = run({"task": "export", "options": {"format": "png", "max_width": 800, "max_height": 800},
                        "items": [{"id": 7, "raw": dng, "out": back}]})
        report(rc2 == 0 and os.path.exists(back), "DNG opens in the engine", f"exit {rc2}, {ev(ev2, 'failed')}")
        cli = os.path.join(os.path.dirname(os.path.dirname(worker)), "..", "bin", "darktable-cli")
        cli = os.environ.get("DTB_CLI", cli)
        cpng = os.path.join(work, "dng-cli.png")
        c = subprocess.run([cli, dng, cpng, "--width", "800", "--height", "800", "--core", "--disable-opencl",
                            "--configdir", os.path.join(work, "cli-config")], capture_output=True, text=True)
        report(c.returncode == 0 and os.path.exists(cpng), "DNG opens in darktable-cli", f"exit {c.returncode} {c.stderr[-200:]}")

    # 6. denoise and upscale on a reduced export (CI time), sizes
    for task, size, scale in (("denoise", 512, 1), ("upscale", 256, 2)):
        o = os.path.join(work, f"{task}.tif")
        if os.path.exists(o):
            os.unlink(o)
        t0 = time.time()
        rc, events = run({"task": task, "options": {"input_max": size},
                          "items": [{"id": task, "raw": raw, "xmp": xmp, "out": o}]})
        done = ev(events, "done")
        res = done[0]["result"] if done else {}
        numbers[task] = res
        ok = rc == 0 and os.path.exists(o)
        wh = tiff_size(o) if ok else None
        ok = ok and max(res.get("input_width", 0), res.get("input_height", 0)) == size \
            and wh == (res["input_width"] * scale, res["input_height"] * scale) and monotonic(events)
        report(ok, task, f"exit {rc}, tiff {wh}, result {res}, {len(ev(events, 'progress'))} progress lines, "
               f"errors {ev(events, 'failed')}, {round(time.time() - t0, 1)} s")

    # 7. stop: SIGTERM once the model runs on a full-size denoise
    o = os.path.join(work, "stopped.tif")
    if os.path.exists(o):
        os.unlink(o)
    args = [worker, "--root", root, "--work", os.path.join(work, "w"), "--models", os.path.join(work, "ai-models"), "-"]
    p = subprocess.Popen(args, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True)
    p.stdin.write(json.dumps({"task": "denoise", "items": [{"id": "s", "raw": raw, "xmp": xmp, "out": o}]}))
    p.stdin.close()
    t_sig = None
    lines = []
    for line in p.stdout:
        lines.append(line)
        e = json.loads(line)
        if t_sig is None and e.get("event") == "progress" and e.get("phase") == "model":
            p.send_signal(signal.SIGTERM)
            t_sig = time.time()
    rc = p.wait(timeout=120)
    stop_s = round(time.time() - t_sig, 1) if t_sig else None
    numbers["stop_seconds"] = stop_s
    end = json.loads(lines[-1]) if lines else {}
    parts = [f for f in os.listdir(work) if ".dtb-part-" in f]
    canc = [json.loads(x) for x in lines if '"cancelled"' in x and '"stop_seconds"' in x]
    numbers["stop_engine_seconds"] = canc[0]["stop_seconds"] if canc else None
    # the engine itself gave up the photo (darktable checks between tiles), not the worker's 20 s watchdog
    report(t_sig is not None and rc == 3 and end.get("state") == "cancelled" and not end.get("forced") and canc
           and not os.path.exists(o) and not parts,
           "stop", f"exit {rc}, end {end}, engine stopped {numbers['stop_engine_seconds']} s and the process "
           f"{stop_s} s after the signal, partial files {parts}")

print("NUMBERS", json.dumps(numbers), flush=True)
sys.exit(1 if failed else 0)
