#!/usr/bin/env python3
"""SunExtract launcher icon renderer.

Design: same retro solar disc family as SunFlasher (deep-space
background, amber-to-magenta gradient sun), but the sun rises out
of an open box at the bottom — unpacking. Drawn only, no emoji.

Renders legacy mipmap PNGs (square + round) at all densities and
the xxxhdpi adaptive foreground PNG (transparent, art in the safe
zone). Supersampled 4x then downscaled for clean edges.
"""
import os

from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.expanduser("~/workspace/sunextract-app")
BG = (11, 6, 20, 255)            # #0B0614
CORE = (255, 226, 154)           # #FFE29A
MID = (255, 158, 44)             # #FF9E2C
EDGE = (255, 78, 122)            # #FF4E7A
BOX = (38, 24, 64, 255)          # box body
BOX_EDGE = (255, 158, 44, 255)   # box rim/flaps accent

SS = 4  # supersample factor


def lerp(a, b, t):
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3))


def sun_color(t):
    """t: 0 at center-top, 1 at rim."""
    if t < 0.55:
        return lerp(CORE, MID, t / 0.55)
    return lerp(MID, EDGE, (t - 0.55) / 0.45)


def draw_icon(size, transparent_bg=False, scale=1.0):
    s = size * SS
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0) if transparent_bg else BG)
    cx = s / 2
    sun_cy = s * 0.40
    r = s * 0.26 * scale

    # glow behind the sun
    glow = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gr = r * 1.5
    gd.ellipse([cx - gr, sun_cy - gr, cx + gr, sun_cy + gr], fill=EDGE + (110,))
    glow = glow.filter(ImageFilter.GaussianBlur(s * 0.05))
    img.alpha_composite(glow)

    # sun disc: concentric rings from rim to center (gradient)
    d = ImageDraw.Draw(img)
    steps = 60
    for i in range(steps, 0, -1):
        t = i / steps
        rr = r * t
        ox = -r * 0.18 * (1 - t)
        oy = -r * 0.18 * (1 - t)
        col = sun_color(t) + (255,)
        d.ellipse([cx + ox - rr, sun_cy + oy - rr, cx + ox + rr, sun_cy + oy + rr], fill=col)

    # open box at the bottom: trapezoid body + two flaps angled up
    box_top = s * 0.62
    box_bot = s * 0.86
    half_top = s * 0.30 * scale
    half_bot = s * 0.24 * scale
    body = [
        (cx - half_top, box_top),
        (cx + half_top, box_top),
        (cx + half_bot, box_bot),
        (cx - half_bot, box_bot),
    ]
    d.polygon(body, fill=BOX)
    # rim
    d.line([(cx - half_top, box_top), (cx + half_top, box_top)], fill=BOX_EDGE, width=max(2, int(s * 0.012)))
    # flaps
    flap = s * 0.10 * scale
    d.polygon(
        [(cx - half_top, box_top), (cx - half_top - flap, box_top - flap * 0.7),
         (cx - half_top - flap * 0.25, box_top - flap * 0.15)],
        fill=BOX_EDGE,
    )
    d.polygon(
        [(cx + half_top, box_top), (cx + half_top + flap, box_top - flap * 0.7),
         (cx + half_top + flap * 0.25, box_top - flap * 0.15)],
        fill=BOX_EDGE,
    )
    # down arrow into the box (extract)
    ax = cx
    ay0 = s * 0.50
    ay1 = s * 0.60
    aw = s * 0.035
    d.rectangle([ax - aw / 2, ay0, ax + aw / 2, ay1 - aw], fill=(255, 255, 255, 230))
    d.polygon([(ax - aw * 1.4, ay1 - aw), (ax + aw * 1.4, ay1 - aw), (ax, ay1 + aw * 0.6)],
              fill=(255, 255, 255, 230))

    return img.resize((size, size), Image.LANCZOS)


def round_crop(img):
    size = img.size[0]
    mask = Image.new("L", (size, size), 0)
    d = ImageDraw.Draw(mask)
    d.ellipse([0, 0, size, size], fill=255)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(img, (0, 0), mask)
    return out


DENSITIES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}


def main():
    for name, size in DENSITIES.items():
        folder = os.path.join(ROOT, "res", f"mipmap-{name}")
        os.makedirs(folder, exist_ok=True)
        square = draw_icon(size)
        square.save(os.path.join(folder, "ic_launcher.png"))
        round_crop(square).save(os.path.join(folder, "ic_launcher_round.png"))
        print(f"{name}: {size}px")
    # adaptive foreground (xxxhdpi, 432px, art in safe zone)
    folder = os.path.join(ROOT, "res", "mipmap-xxxhdpi")
    fg = draw_icon(432, transparent_bg=True, scale=0.78)
    fg.save(os.path.join(folder, "ic_launcher_foreground.png"))
    print("foreground: 432px")


if __name__ == "__main__":
    main()
