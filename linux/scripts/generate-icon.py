#!/usr/bin/env python3
"""Generate the CyIME-linux icon set.

Design constraints that matter when you tweak this:

* Flat single colour, no gradient.
* 180-degree rotational symmetry: the lower arrow is literally the upper one
  rotated, so the mark maps onto itself. Verified by a pixel diff at the end.
* A safety margin around the tile. App icons are compared against icons that
  ship with transparent padding; a tile that bleeds to the canvas edge looks
  oversized in panels and task bars even at the same nominal size.

Run from anywhere; writes into linux/settings/icons/.
"""
from __future__ import annotations

import math
import pathlib
import sys

from PIL import Image, ImageChops, ImageDraw

SIZE = 2048                       # master canvas, downscaled per size
BG = (15, 122, 132)               # flat teal
FG = (255, 255, 255)
# Fraction of the canvas the tile occupies. 0.86 matches the padding of the
# other app icons on the panel; 1.0 is what made ours look too large.
TILE_SCALE = 0.70


def sc(value: float) -> int:
    return int(round(value * SIZE / 512))


def rounded_rect(draw: ImageDraw.ImageDraw, x0, y0, x1, y1, radius, fill) -> None:
    """Exclusive-end rounded rect so spans stay symmetric under a 180 rotation."""
    draw.rounded_rectangle([x0, y0, x1 - 1, y1 - 1], radius=radius, fill=fill)


def rounded_triangle(draw: ImageDraw.ImageDraw, tri, radius, fill) -> None:
    """Rounded triangle = erode by radius, then dilate by radius.

    The dilation has to stroke the eroded outline: filling only the vertices
    leaves the edge strips empty and the arrowhead collapses into a blob.
    """
    (ax, ay), (bx, by), (cx, cy) = tri
    a = math.hypot(bx - cx, by - cy)
    b = math.hypot(cx - ax, cy - ay)
    c = math.hypot(ax - bx, ay - by)
    per = a + b + c
    ix = (a * ax + b * bx + c * cx) / per
    iy = (a * ay + b * by + c * cy) / per
    area = abs((bx - ax) * (cy - ay) - (cx - ax) * (by - ay)) / 2.0
    r_in = 2.0 * area / per
    k = max(0.0, (r_in - radius) / r_in)
    inner = [(ix + (x - ix) * k, iy + (y - iy) * k) for (x, y) in tri]
    draw.polygon(inner, fill=fill)
    draw.line(inner + [inner[0]], fill=fill,
              width=int(round(2 * radius)), joint="curve")
    for (x, y) in inner:
        draw.ellipse([x - radius, y - radius, x + radius, y + radius], fill=fill)


def arrow(cx, cy, length, thick, head_len, head_half, radius):
    layer = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    x0, tip = cx - length // 2, cx + length // 2
    hx = tip - head_len
    rounded_rect(d, x0, cy - thick // 2, hx + thick // 2, cy + thick // 2,
                 thick // 2, FG + (255,))
    rounded_triangle(d, [(hx, cy - head_half), (tip, cy), (hx, cy + head_half)],
                     radius, FG + (255,))
    return layer


def build() -> Image.Image:
    img = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    inset = int(round(SIZE * (1 - TILE_SCALE) / 2))
    # Integer radius: a float here renders the four corners differently and
    # breaks the 180-degree symmetry check below.
    rounded_rect(d, inset, inset, SIZE - inset, SIZE - inset,
                 int(sc(115) * TILE_SCALE), BG + (255,))

    cx = cy = SIZE // 2
    # Everything below is expressed in the pre-padding coordinate system so the
    # mark keeps its proportions; the tile is the only thing that shrank.
    scale = TILE_SCALE
    top = arrow(cx, cy - sc(78) * scale, int(sc(300) * scale), int(sc(50) * scale),
                int(sc(118) * scale), int(sc(76) * scale), int(sc(19) * scale))
    img.alpha_composite(top)
    img.alpha_composite(top.rotate(180))
    return img


def main() -> int:
    root = pathlib.Path(__file__).resolve().parents[2]
    out = root / "linux" / "settings" / "icons"
    out.mkdir(parents=True, exist_ok=True)

    master = build()
    diff = ImageChops.difference(master.convert("RGB"),
                                 master.rotate(180).convert("RGB")).convert("L")
    worst = diff.getextrema()[1]
    if worst != 0:
        print(f"error: icon is not 180-degree rotationally symmetric "
              f"(max channel delta {worst})", file=sys.stderr)
        return 1

    master.save(out / "logo.png")
    for size in (512, 256, 128, 64, 48, 32, 24, 16):
        master.resize((size, size), Image.LANCZOS).save(out / f"logo-{size}.png")
    print(f"wrote logo.png + 8 sizes to {out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
