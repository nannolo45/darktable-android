# SPDX-License-Identifier: GPL-3.0-or-later
"""Brief P8c (test C58): fixtures with an EXIF orientation, and checks of the results.

  p8c-orient-fixtures.py jpeg <out.jpg> <orientation>
      a landscape JPEG (600 x 400 stored pixels, red block in the stored top-left corner, blue in the
      bottom-right) tagged with the given EXIF orientation
  p8c-orient-fixtures.py raw <public test CR2/TIFF raw> <out> <orientation>
      a copy of the RAW with its IFD0 orientation tag (274, SHORT) set; the source is only read
  p8c-orient-fixtures.py noflip <xmp> <out.xmp>
      a desktop XMP without its flip history entry (history renumbered, history_end one less)
  p8c-orient-fixtures.py check <image> <portrait|landscape> [<corner of red: tl tr bl br>]
      prints size and EXIF orientation tag; exits 1 if the image is not as said, carries an orientation
      tag other than 1, or (given) the red block is not in that corner
"""
import re
import struct
import sys

from PIL import Image, ImageDraw


def make_jpeg(out, o):
    im = Image.new("RGB", (600, 400), (128, 128, 128))
    d = ImageDraw.Draw(im)
    d.rectangle([0, 0, 149, 99], fill=(230, 20, 20))
    d.rectangle([450, 300, 599, 399], fill=(20, 20, 230))
    ex = Image.Exif()
    ex[271] = "P8C test"
    ex[274] = int(o)
    im.save(out, "JPEG", quality=95, exif=ex.tobytes())


def make_raw(src, out, o):
    b = bytearray(open(src, "rb").read())
    bo = "<" if b[:2] == b"II" else ">"
    ifd0 = struct.unpack(bo + "I", b[4:8])[0]
    n = struct.unpack(bo + "H", b[ifd0:ifd0 + 2])[0]
    for i in range(n):
        e = ifd0 + 2 + 12 * i
        tag, typ = struct.unpack(bo + "HH", b[e:e + 4])
        if tag == 274:
            if typ != 3:
                sys.exit("orientation tag is not a SHORT")
            b[e + 8:e + 10] = struct.pack(bo + "H", int(o))
            open(out, "wb").write(b)
            return
    sys.exit("no IFD0 orientation tag in " + src)


def noflip(src, out):
    t = open(src, encoding="utf-8").read()
    items = re.findall(r"<rdf:li\b[^>]*?darktable:operation=\"[^\"]*\"[^>]*?/>", t, re.S)
    flip = [i for i in items if 'darktable:operation="flip"' in i]
    if len(flip) != 1:
        sys.exit("expected one flip entry, found %d" % len(flip))
    t = t.replace(flip[0], "", 1)
    t = re.sub(r"\n\s*\n", "\n", t)
    k = [0]

    def renum(m):
        v = k[0]
        k[0] += 1
        return 'darktable:num="%d"' % v
    t = re.sub(r'darktable:num="\d+"', renum, t)
    t = re.sub(r'darktable:history_end="(\d+)"', lambda m: 'darktable:history_end="%d"' % (int(m.group(1)) - 1), t)
    open(out, "w", encoding="utf-8").write(t)


def check(path, shape, corner=None):
    im = Image.open(path)
    tag = im.getexif().get(274) if hasattr(im, "getexif") else None
    w, h = im.size
    msg = "%dx%d tag %s" % (w, h, tag)
    ok = (h > w) == (shape == "portrait") and tag in (None, 1)
    if corner:
        rgb = im.convert("RGB")
        fx = 0.95 if corner[1] == "r" else 0.05
        fy = 0.95 if corner[0] == "b" else 0.05
        r, g, bl = rgb.getpixel((int(fx * (w - 1)), int(fy * (h - 1))))
        msg += " red-corner %s: %d,%d,%d" % (corner, r, g, bl)
        ok = ok and r > 150 and g < 100 and bl < 100
    print(msg)
    return 0 if ok else 1


def main(a):
    if a[1] == "jpeg":
        make_jpeg(a[2], a[3])
    elif a[1] == "raw":
        make_raw(a[2], a[3], a[4])
    elif a[1] == "noflip":
        noflip(a[2], a[3])
    elif a[1] == "check":
        return check(a[2], a[3], a[4] if len(a) > 4 else None)
    else:
        sys.exit(__doc__)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
