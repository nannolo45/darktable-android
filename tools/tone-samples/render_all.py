# SPDX-License-Identifier: GPL-3.0-or-later
"""Brief P13b-3: render the fetched picks (samples.py fetch) with every workflow of the request.

    render_all.py <darktable prefix> <out dir> <request.json>

Writes <out dir>/<name>-<workflow>.jpg through tools/tone-samples/render.sh, index.json and index.md.
"""
import json
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
SLUG = {
    "scene-referred (sigmoid)": "sigmoid", "scene-referred (filmic)": "filmic", "scene-referred (AgX)": "agx",
    "scene-referred (spektrafilm)": "spektrafilm", "display-referred (legacy)": "display", "none": "none",
}


def main():
    prefix, out, request = sys.argv[1], sys.argv[2], json.load(open(sys.argv[3]))
    picks = json.load(open(os.path.join(out, "picks.json")))
    log = open(os.path.join(out, "render.log"), "w")
    failed = 0
    for e in picks["entries"]:
        e["renders"] = []
        for w in request["workflows"]:
            name = f'{e["name"]}-{SLUG[w]}.jpg'
            dest = os.path.join(out, name)
            p = subprocess.run([os.path.join(HERE, "render.sh"), prefix, os.path.join(out, "raw", e["file"]), w,
                                str(request["long_edge"]), dest, str(request["quality"])],
                               capture_output=True, text=True)
            log.write(f"== {name}\n{p.stdout}{p.stderr}\n")
            if os.path.exists(dest + ".log"):
                log.write(open(dest + ".log").read()[-4000:] + "\n")
                os.remove(dest + ".log")
            if p.returncode != 0 or not os.path.exists(dest):
                failed += 1
                print(f"FAILED {name}", flush=True)
                continue
            e["renders"].append({"file": name, "workflow": w, "bytes": os.path.getsize(dest)})
            print(f"{name} {os.path.getsize(dest)} bytes", flush=True)
    picks["long_edge"], picks["quality"] = request["long_edge"], request["quality"]
    picks["commit"] = os.environ.get("GITHUB_SHA", "")
    json.dump(picks, open(os.path.join(out, "index.json"), "w"), indent=1)
    with open(os.path.join(out, "index.md"), "w") as f:
        f.write("# Tone mapper sample candidates (brief P13b-3)\n\n")
        f.write(f'Licence read from {picks["source"]} on {picks["read"]}. Renders: sRGB JPEG, long edge '
                f'{request["long_edge"]} px, quality {request["quality"]}, new photo without an edit.\n\n')
        f.write("| name | shows | camera | raw (direct URL) | SHA-256 | licence as stated | author fields in the file | EXIF page | renders |\n|---|---|---|---|---|---|---|---|---|\n")
        for e in picks["entries"]:
            f.write(f'| {e["name"]} | {e["shows"]} | {e["make"]} {e["model"]} ({e["mode"]}) | {e["url"]} | `{e["sha256"]}` | '
                    f'{e["licence_as_stated"]} ({e["licence_link"]}) | {e.get("exif_artist_copyright") or "none"} | {e["exif_page"]} | '
                    f'{", ".join(r["file"] for r in e["renders"])} |\n')
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
