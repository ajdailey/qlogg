#!/bin/sh
# Renders the icon set from qlogg-dist/src/icons/qlogg.svg and
# qlogg-light.svg. Needs icotool (icoutils) and Python 3 with Pillow,
# PyGObject and the SVG loader of librsvg; the build uses the committed outputs
# and needs none of them.
set -eu

root=$(cd "$(dirname "$0")/.." && pwd)
icons="$root/qlogg-dist/src/icons"
png="$root/qlogg-ui-swt/src/main/resources/io/github/ajdailey/qlogg/ui/swt/icons"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

python3 -I - "$icons" "$png" "$work" <<'PY'
import io
import struct
import sys

import gi

gi.require_version("GdkPixbuf", "2.0")
from gi.repository import GdkPixbuf
from PIL import Image

icons, png, work = sys.argv[1:]


def render(name, size):
    """Pixels only: no date and no tool name gets into a file."""
    pixels = GdkPixbuf.Pixbuf.new_from_file_at_size(f"{icons}/{name}.svg", size, size)
    image = Image.frombytes(
        "RGBA", (size, size), pixels.get_pixels(), "raw", "RGBA", pixels.get_rowstride()
    )
    # Some renderers leave out strokes without an error. The ring is one;
    # it is amber, and neither tile is.
    red, _, blue, _ = image.getpixel((size * 53 // 256, size * 118 // 256))
    if red - blue < 100:
        sys.exit(f"icons.sh: {name} at {size} pixels has no ring")
    return image


for size in (16, 24, 32, 48, 64, 128, 256):
    for name in ("qlogg", "qlogg-light"):
        render(name, size).save(f"{png}/{name}-{size}.png", optimize=True)
for size in (16, 20, 24, 32, 40, 48, 64, 128, 256):
    render("qlogg", size).save(f"{work}/{size:03}.png")
# No icp4, icp5 or icp6: macOS draws their PNG data as noise, and scales the
# others down for 16, 32 and 64 pixels.
entries = b""
for kind, size in (
    ("ic07", 128), ("ic08", 256), ("ic09", 512), ("ic10", 1024), ("ic11", 32),
    ("ic12", 64), ("ic13", 256), ("ic14", 512),
):
    data = io.BytesIO()
    render("qlogg", size).save(data, "PNG", optimize=True)
    entries += struct.pack(">4sI", kind.encode(), 8 + data.tell()) + data.getvalue()
with open(f"{icons}/QLogg.icns", "wb") as file:
    file.write(struct.pack(">4sI", b"icns", 8 + len(entries)) + entries)
PY

mv "$work/256.png" "$work/large"
icotool -c -o "$icons/qlogg.ico" "$work"/*.png --raw="$work/large"
