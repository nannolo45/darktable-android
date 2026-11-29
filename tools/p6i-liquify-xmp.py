#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Brief P6i, test C57: a liquify history written without the bridge.

  p6i-liquify-xmp.py write <base.xmp> <out.xmp>
      appends one liquify history item (a point, a line of three nodes, a curve of
      three nodes; NODES below) to a darktable XMP written by desktop darktable
      (the test edit) and moves history_end past it. The parameters are packed
      here from liquify.c's structures (dt_iop_liquify_params_t, version 1:
      100 nodes of 76 bytes), written as hex as darktable reads them.
  p6i-liquify-xmp.py compare <a.xmp> <b.xmp>
      liquify's last parameters in both files, decoded (hex or darktable's
      "gz" form): exit 0 when the bytes are identical.

Coordinates are pixels of the full image (desktop's RAW space); every test
image is larger than 1000 x 800 pixels.
"""
import base64
import re
import struct
import sys
import zlib

MAX_NODES = 100
MOVE, LINE, CURVE = 1, 2, 3
CUSP, SMOOTH, SYMMETRICAL, AUTOSMOOTH = 0, 1, 2, 3
LINEAR, GROW, SHRINK = 0, 1, 2

# (type, node_type, prev, next, point, strength, radius, control1, control2, warp type, ctrl1, ctrl2)
NODES = [
    (MOVE, AUTOSMOOTH, -1, -1, (600, 500), (720, 540), (750, 500), 0.5, 0.75, GROW, None, None),
    (MOVE, AUTOSMOOTH, -1, 2, (200, 300), (200, 380), (300, 300), 0.5, 0.75, LINEAR, None, None),
    (LINE, AUTOSMOOTH, 1, 3, (350, 330), (350, 410), (450, 330), 0.5, 0.75, LINEAR, None, None),
    (LINE, AUTOSMOOTH, 2, -1, (480, 260), (480, 340), (580, 260), 0.5, 0.75, LINEAR, None, None),
    (MOVE, AUTOSMOOTH, -1, 5, (650, 700), (710, 700), (730, 700), 0.4, 0.9, SHRINK, None, None),
    (CURVE, CUSP, 4, 6, (760, 620), (820, 620), (840, 620), 0.4, 0.9, LINEAR, (690, 640), (730, 610)),
    (CURVE, AUTOSMOOTH, 5, -1, (880, 720), (940, 720), (960, 720), 0.4, 0.9, LINEAR, (800, 630), (850, 700)),
]

NODE_FMT = "<iiiibbbx" + "ff" * 3 + "ff" + "ii" + "ff" * 2  # header 20, warp 40, node 16 = 76 bytes


def pack():
    assert struct.calcsize(NODE_FMT) == 76
    out = b""
    for k in range(MAX_NODES):
        if k < len(NODES):
            t, nt, prev, nxt, pt, st, rd, c1, c2, wt, k1, k2 = NODES[k]
            k1 = k1 or (0, 0)
            k2 = k2 or (0, 0)
            out += struct.pack(NODE_FMT, t, nt, 0, 0, prev, k, nxt, *pt, *st, *rd, c1, c2, wt, 0, *k1, *k2)
        else:
            out += struct.pack(NODE_FMT, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
    return out


ITEM = """     <rdf:li
      darktable:num="{num}"
      darktable:operation="liquify"
      darktable:enabled="1"
      darktable:modversion="1"
      darktable:params="{params}"
      darktable:multi_name=""
      darktable:multi_priority="0"
      darktable:blendop_version="{bv}"
      darktable:blendop_params="{bp}"/>
"""


def write(base, out):
    x = open(base, encoding="utf-8").read()
    m = re.search(r'darktable:history_end="(\d+)"', x)
    if not m:
        sys.exit("no history_end in " + base)
    end = int(m.group(1))
    nums = [int(n) for n in re.findall(r'darktable:num="(\d+)"', x)]
    if nums and max(nums) + 1 != end:
        sys.exit("history_end %d is not after the last item %d (an edit with redo steps)" % (end, max(nums)))
    # the blending of the file's own last item (desktop's default blend for every module of the test edits)
    bv = re.findall(r'darktable:blendop_version="(\d+)"', x)[-1]
    bp = re.findall(r'darktable:blendop_params="([^"]+)"', x)[-1]
    item = ITEM.format(num=end, params=pack().hex(), bv=bv, bp=bp)
    i = x.rindex("</rdf:Seq>\n   </darktable:history>")
    x = x[:i] + item + "    " + x[i:].lstrip(" ")
    x = x.replace(m.group(0), 'darktable:history_end="%d"' % (end + 1), 1)
    open(out, "w", encoding="utf-8").write(x)
    print("wrote %s: liquify as item %d, %d nodes" % (out, end, len(NODES)))


def decode(v):
    if v.startswith("gz"):
        return zlib.decompress(base64.b64decode(v[4:]))
    return bytes.fromhex(v)


def last_liquify(path):
    x = open(path, encoding="utf-8").read()
    items = re.findall(r"<rdf:li\s+([^>]*?)/>", x, re.S)
    found = None
    for it in items:
        if 'darktable:operation="liquify"' in it:
            found = re.search(r'darktable:params="([^"]+)"', it).group(1)
    if found is None:
        sys.exit("no liquify item in " + path)
    return decode(found)


def compare(a, b):
    pa, pb = last_liquify(a), last_liquify(b)
    diff = sum(1 for i in range(min(len(pa), len(pb))) if pa[i] != pb[i])
    print("liquify parameters: %d and %d bytes, %d bytes differ" % (len(pa), len(pb), diff + abs(len(pa) - len(pb))))
    return 0 if pa == pb else 1


if __name__ == "__main__":
    if len(sys.argv) == 4 and sys.argv[1] == "write":
        write(sys.argv[2], sys.argv[3])
    elif len(sys.argv) == 4 and sys.argv[1] == "compare":
        sys.exit(compare(sys.argv[2], sys.argv[3]))
    else:
        sys.exit(__doc__)
