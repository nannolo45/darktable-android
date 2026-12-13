# SPDX-License-Identifier: GPL-3.0-or-later
"""Brief P13b-3: candidate sample photos from raw.pixls.us, CC0 entries only.

    samples.py listing <out dir>
        Fetch raw.pixls.us's listing (the JSON its table is filled from) into
        <out dir>/listing.json, and write <out dir>/cc0.json: the entries whose
        own licence cell says CC0 and links to the CC0 dedication. Fail closed:
        an entry whose licence cell is anything else is left out.
    samples.py thumbs <out dir> <max entries>
        First look, without the engine: download up to <max entries> CC0 raws
        (one per camera model, spread over makes), take the JPEG preview the
        camera embedded (exiftool), scale it to 320 px and write contact
        sheets sheet-NN.jpg and thumbs.json to <out dir>. The raws are deleted.
    samples.py fetch <out dir> <request.json>
        For every "picks" URL of the request: check again in a fresh listing
        that the entry is CC0, download it to <out dir>/raw/, and write
        <out dir>/picks.json (source, URL, SHA-256, camera, licence as stated,
        date read). A pick that is not a CC0 entry stops the run.

Nothing here is given to the app; the raws are never committed.
"""
import datetime
import hashlib
import html
import json
import os
import re
import subprocess
import sys
import time
import urllib.parse
import urllib.request

SITE = "https://raw.pixls.us/"
LISTING = SITE + "json/getrepository.php?set=all"
CC0_HREF = "creativecommons.org/publicdomain/zero/1.0"
AGENT = "tone-samples/1 (python-urllib)"
EXTENSIONS = {"cr2", "cr3", "nef", "arw", "raf", "orf", "rw2", "dng", "pef", "srw", "nrw"}
MAX_BYTES = 45 * 1024 * 1024


def get(url, tries=3):
    for i in range(tries):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": AGENT})
            with urllib.request.urlopen(req, timeout=300) as r:
                return r.read()
        except Exception as e:  # noqa: BLE001
            if i == tries - 1:
                raise
            print(f"retry {url}: {e}", flush=True)
            time.sleep(10)
    return None


def text_of(cell):
    return re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]*>", " ", str(cell)))).strip()


def hrefs_of(cell):
    return [html.unescape(h) for h in re.findall(r"""href\s*=\s*["']([^"']+)["']""", str(cell))]


def size_bytes(text):
    m = re.search(r"([0-9.]+)\s*([KMG])i?B", text)
    if not m:
        return None
    return int(float(m.group(1)) * {"K": 1024, "M": 1024**2, "G": 1024**3}[m.group(2)])


def parse(listing):
    """Rows of the listing as dictionaries. Columns as on the site's table: make, model, mode, megapixels, remark,
    licence, date, raw (link, checksum, size), exif."""
    rows = []
    for row in listing["data"]:
        if len(row) < 9:
            continue
        lic_text, lic_hrefs = text_of(row[5]), hrefs_of(row[5])
        raw_hrefs = hrefs_of(row[7])
        if not raw_hrefs:
            continue
        url = urllib.parse.urljoin(SITE, urllib.parse.quote(raw_hrefs[0], safe="/:%?=&+,;@()!'*~$"))
        raw_text = text_of(row[7])
        sums = re.findall(r"\b[0-9a-fA-F]{40,64}\b", str(row[7]))
        exif = hrefs_of(row[8])
        rows.append({
            "make": text_of(row[0]), "model": text_of(row[1]), "mode": text_of(row[2]),
            "megapixels": text_of(row[3]), "remark": text_of(row[4]),
            "licence_as_stated": lic_text, "licence_link": lic_hrefs[0] if lic_hrefs else "",
            "date_added": text_of(row[6]), "url": url, "raw_cell": raw_text,
            "listed_checksum": sums[0].lower() if sums else "", "listed_size": size_bytes(raw_text),
            "exif_page": urllib.parse.urljoin(SITE, exif[0]) if exif else "",
            # CC0 only when the entry's own licence cell says exactly that and links to the dedication
            "cc0": lic_text == "CC0" and len(lic_hrefs) == 1 and CC0_HREF in lic_hrefs[0],
        })
    return rows


def cmd_listing(out):
    os.makedirs(out, exist_ok=True)
    body = get(LISTING)
    with open(os.path.join(out, "listing.json"), "wb") as f:
        f.write(body)
    listing = json.loads(body)
    rows = parse(listing)
    read = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    licences = {}
    for r in rows:
        k = f'{r["licence_as_stated"]} | {r["licence_link"]}'
        licences[k] = licences.get(k, 0) + 1
    cc0 = [r for r in rows if r["cc0"]]
    with open(os.path.join(out, "cc0.json"), "w") as f:
        json.dump({"source": LISTING, "read": read, "entries": cc0}, f, indent=1)
    with open(os.path.join(out, "listing-summary.txt"), "w") as f:
        f.write(f"source {LISTING}\nread {read}\nrows in the listing {len(listing['data'])}, parsed {len(rows)}, CC0 {len(cc0)}\n")
        f.write("licence cells (text | link): count\n")
        for k, n in sorted(licences.items(), key=lambda x: -x[1]):
            f.write(f"  {k}: {n}\n")
        f.write("first three rows as the site sends them:\n")
        for row in listing["data"][:3]:
            f.write("  " + json.dumps(row) + "\n")
    print(open(os.path.join(out, "listing-summary.txt")).read())
    return rows, read


def download(url, dest):
    subprocess.run(["curl", "-sfL", "--retry", "3", "--retry-delay", "5", "--max-time", "600", "-A", AGENT,
                    "--max-filesize", str(MAX_BYTES), "-o", dest, url], check=True)
    h = hashlib.sha256()
    with open(dest, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def choose(rows, limit):
    """One entry per camera model, newest models first within a make, makes in turn."""
    seen, by_make = set(), {}
    for r in sorted(rows, key=lambda r: r["date_added"], reverse=True):
        ext = r["url"].rsplit(".", 1)[-1].lower()
        if not r["cc0"] or ext not in EXTENSIONS:
            continue
        if r["listed_size"] is not None and r["listed_size"] > MAX_BYTES:
            continue
        if re.search(r"s-?raw|m-?raw|small|medium|crop|monochrom", r["mode"], re.I):
            continue
        key = (r["make"], r["model"])
        if key in seen:
            continue
        seen.add(key)
        by_make.setdefault(r["make"], []).append(r)
    picked = []
    while len(picked) < limit and any(by_make.values()):
        for make in sorted(by_make, key=lambda m: -len(by_make[m])):
            if by_make[make] and len(picked) < limit:
                picked.append(by_make[make].pop(0))
    return picked


def embedded_preview(raw, dest):
    """The largest JPEG the camera put into the raw, upright; False when there is none."""
    from PIL import Image, ImageOps
    import io
    best = None
    for tag in ("JpgFromRaw", "PreviewImage", "OtherImage", "ThumbnailImage"):
        p = subprocess.run(["exiftool", "-b", f"-{tag}", raw], capture_output=True)
        if p.returncode == 0 and len(p.stdout) > 2000 and (best is None or len(p.stdout) > len(best)):
            best = p.stdout
    if best is None:
        return False
    try:
        im = Image.open(io.BytesIO(best))
        im = ImageOps.exif_transpose(im).convert("RGB")
        o = subprocess.run(["exiftool", "-n", "-s3", "-Orientation", raw], capture_output=True, text=True).stdout.strip()
        if im.getexif().get(0x0112) is None and o in ("3", "6", "8"):
            im = im.rotate({"3": 180, "6": 270, "8": 90}[o], expand=True)
        im.thumbnail((320, 320))
        im.save(dest, quality=85)
        return True
    except Exception as e:  # noqa: BLE001
        print(f"preview of {raw}: {e}")
        return False


def cmd_thumbs(out, limit):
    from PIL import Image, ImageDraw, ImageFont
    rows, read = cmd_listing(out)
    picked = choose(rows, limit)
    print(f"{len(picked)} entries to look at", flush=True)
    done = []
    tmp = os.path.join(out, "tmp")
    os.makedirs(tmp, exist_ok=True)
    for i, r in enumerate(picked, 1):
        raw = os.path.join(tmp, "raw." + r["url"].rsplit(".", 1)[-1])
        thumb = os.path.join(out, f"thumb-{i:03d}.jpg")
        try:
            sha = download(r["url"], raw)
            ok = embedded_preview(raw, thumb)
        except Exception as e:  # noqa: BLE001
            print(f"{i:03d} {r['url']}: {e}", flush=True)
            ok, sha = False, ""
        if os.path.exists(raw):
            os.remove(raw)
        print(f"{i:03d} {'ok ' if ok else 'no preview'} {r['make']} {r['model']} {r['url']}", flush=True)
        if ok:
            done.append(dict(r, n=i, sha256=sha, thumb=os.path.basename(thumb)))
        time.sleep(1)
    with open(os.path.join(out, "thumbs.json"), "w") as f:
        json.dump({"source": LISTING, "read": read, "entries": done}, f, indent=1)
    font = ImageFont.load_default(size=22)
    cols, per, cell = 6, 30, 330
    for s in range(0, len(done), per):
        part = done[s:s + per]
        lines = (len(part) + cols - 1) // cols
        sheet = Image.new("RGB", (cols * cell, lines * cell), (40, 40, 40))
        d = ImageDraw.Draw(sheet)
        for k, e in enumerate(part):
            im = Image.open(os.path.join(out, e["thumb"]))
            x, y = (k % cols) * cell, (k // cols) * cell
            sheet.paste(im, (x + (cell - im.width) // 2, y + (cell - im.height) // 2))
            d.rectangle((x, y, x + 50, y + 26), fill=(0, 0, 0))
            d.text((x + 3, y), f"{e['n']:03d}", fill=(255, 255, 0), font=font)
        sheet.save(os.path.join(out, f"sheet-{s // per + 1:02d}.jpg"), quality=80)
    for e in done:
        os.remove(os.path.join(out, e["thumb"]))
    os.rmdir(tmp)


def cmd_fetch(out, request):
    rows, read = cmd_listing(out)
    by_url = {r["url"]: r for r in rows}
    picks = json.load(open(request))["picks"]
    os.makedirs(os.path.join(out, "raw"), exist_ok=True)
    result = []
    for i, p in enumerate(picks, 1):
        r = by_url.get(p["url"])
        if r is None or not r["cc0"]:
            sys.exit(f"not a CC0 entry of the listing, stopping: {p['url']}")
        name = f"c{i:02d}"
        raw = os.path.join(out, "raw", name + "." + r["url"].rsplit(".", 1)[-1].lower())
        sha = download(r["url"], raw)
        if p.get("sha256") and p["sha256"] != sha:
            sys.exit(f"{p['url']}: SHA-256 {sha}, the request says {p['sha256']}")
        exif = subprocess.run(["exiftool", "-s3", "-Make", "-Model", raw], capture_output=True, text=True).stdout.split("\n")
        result.append({
            "name": name, "file": os.path.basename(raw), "shows": p.get("shows", ""),
            "source_listing": SITE, "source_listing_json": LISTING, "exif_page": r["exif_page"], "url": r["url"],
            "sha256": sha, "bytes": os.path.getsize(raw), "listed_checksum": r["listed_checksum"],
            "make": r["make"], "model": r["model"], "mode": r["mode"],
            "exif_make_model": " ".join(x.strip() for x in exif if x.strip()),
            "licence_as_stated": r["licence_as_stated"], "licence_link": r["licence_link"],
            "date_added_to_site": r["date_added"], "licence_read": read,
        })
        print(f"{name} {sha} {r['make']} {r['model']} {r['url']}", flush=True)
    with open(os.path.join(out, "picks.json"), "w") as f:
        json.dump({"source": LISTING, "read": read, "entries": result}, f, indent=1)


if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[1] == "listing":
        cmd_listing(sys.argv[2])
    elif len(sys.argv) == 4 and sys.argv[1] == "thumbs":
        cmd_thumbs(sys.argv[2], int(sys.argv[3]))
    elif len(sys.argv) == 4 and sys.argv[1] == "fetch":
        cmd_fetch(sys.argv[2], sys.argv[3])
    else:
        sys.exit(__doc__)
