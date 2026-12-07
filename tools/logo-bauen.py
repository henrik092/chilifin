#!/usr/bin/env python3
"""Builds the ChiliFin logo: SVG sources in docs/images/logo/ and the Android launcher assets
(adaptive icon foreground, legacy icon, TV banner) in app/src/main/res/.

Usage (from the repo root):  python3 tools/logo-bauen.py
Needs Chromium (renders the SVGs) and Pillow (writes WebP).

The chili follows Henrik's reference from 2026-12-06: lying diagonally, stem top left, the pod
runs in a flat arc to the right and the tip curls up. Its centre line is a circular arc with extra
curl towards the tip, the width tapers steadily from the shoulder. The outline is sampled, smoothed
(tip kept sharp) and written as one smooth path. The gap between green cap and red pod is cut out
with a mask, so no hairline of the pod edge remains at its ends.
"""
import math
import pathlib
import shutil
import subprocess
import tempfile

from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parent.parent
SVG_DIR = ROOT / "docs/images/logo"
RES = ROOT / "app/src/main/res"

INK = "#0F1419"          # background, same as @color/ic_chilifin_background
RED_TEXT = "#F0433A"

# Shape parameters, chosen together with Henrik (draft 07, coloured version).
SHAPE = dict(R=200, a0=22, sweep=82, curl=30, W=56, taper=1.7, sharp=0.7, dome=0.9, cut=0.6,
             sag=0.28)
ROT = -14                # degrees, before mirroring
MIRROR = True            # stem top left, tip to the right


def _catmull(pts):
    n = len(pts)
    d = f"M{pts[0][0]:.2f} {pts[0][1]:.2f}"
    for i in range(n):
        p0, p1, p2, p3 = pts[(i - 1) % n], pts[i], pts[(i + 1) % n], pts[(i + 2) % n]
        c1 = (p1[0] + (p2[0] - p0[0]) / 6, p1[1] + (p2[1] - p0[1]) / 6)
        c2 = (p2[0] - (p3[0] - p1[0]) / 6, p2[1] - (p3[1] - p1[1]) / 6)
        d += f" C{c1[0]:.2f} {c1[1]:.2f} {c2[0]:.2f} {c2[1]:.2f} {p2[0]:.2f} {p2[1]:.2f}"
    return d + " Z"


def geometry(R, a0, sweep, curl, W, taper, sharp, dome, cut, sag):
    """Chili in its own coordinate system (before rotation and mirroring)."""
    def c(t):
        a = math.radians(a0 + sweep * t + curl * t ** 4)
        return (R * math.cos(a), R * math.sin(a))

    def tan(t):
        e = 1e-4
        p, q = c(max(t - e, 0)), c(min(t + e, 1))
        length = math.hypot(q[0] - p[0], q[1] - p[1])
        return ((q[0] - p[0]) / length, (q[1] - p[1]) / length)

    def width(t):
        return W * max(1 - t ** taper, 0) ** sharp

    n_samples = 160
    upper, lower = [], []        # upper = concave edge, lower = convex edge
    for i in range(n_samples):
        t = i / n_samples
        (x, y), (tx, ty) = c(t), tan(t)
        nx, ny = ty, -tx
        p1 = (x + nx * width(t), y + ny * width(t))
        p2 = (x - nx * width(t), y - ny * width(t))
        upper.append(p1 if p1[1] < p2[1] else p2)
        lower.append(p2 if p1[1] < p2[1] else p1)
    tip = c(1)

    # local frame at the shoulder: u points out of the pod, v across it
    x0, y0 = c(0)
    ux, uy = tan(0)
    ux, uy = -ux, -uy
    vx, vy = -uy, ux

    def world(u, v):
        return (x0 + ux * u + vx * v, y0 + uy * u + vy * v)

    sgn = 1 if (upper[0][0] - x0) * vx + (upper[0][1] - y0) * vy > 0 else -1
    H = W * dome
    dome_pts = [world(H * math.sin(a), sgn * W * math.cos(a))
                for a in [math.pi - math.pi * k / 24 for k in range(1, 24)]]
    pts = upper[::2] + [tip] + lower[::2][::-1] + dome_pts
    tip_index = len(upper[::2])
    for _ in range(14):          # closed smoothing, the tip stays sharp
        n = len(pts)
        pts = [pts[i] if i == tip_index else
               ((pts[i - 1][0] + 2 * pts[i][0] + pts[(i + 1) % n][0]) / 4,
                (pts[i - 1][1] + 2 * pts[i][1] + pts[(i + 1) % n][1]) / 4) for i in range(n)]

    cu = H * (1 - cut)
    q0, q2 = world(cu + 6, -W * 1.6), world(cu + 6, W * 1.6)
    q1 = world(cu - W * sag * 2, 0)
    f0, f2 = world(H * 4, -W * 1.6), world(H * 4, W * 1.6)
    cut_path = f"M{q0[0]:.2f} {q0[1]:.2f} Q{q1[0]:.2f} {q1[1]:.2f} {q2[0]:.2f} {q2[1]:.2f}"
    cap_region = cut_path + f" L{f2[0]:.2f} {f2[1]:.2f} L{f0[0]:.2f} {f0[1]:.2f} Z"

    L = W * 1.9
    s = [world(H - 6, 0), world(H + L * 0.45, -sgn * W * 0.1), world(H + L * 0.8, -sgn * W * 0.05),
         world(H + L, -sgn * W * 0.55)]
    stem = (f"M{s[0][0]:.2f} {s[0][1]:.2f} C{s[1][0]:.2f} {s[1][1]:.2f} {s[2][0]:.2f} {s[2][1]:.2f} "
            f"{s[3][0]:.2f} {s[3][1]:.2f}")

    a, b = int(n_samples * 0.10), int(n_samples * 0.60)
    shine = [(upper[i][0] + (lower[i][0] - upper[i][0]) * 0.22,
              upper[i][1] + (lower[i][1] - upper[i][1]) * 0.22) for i in range(a, b, 3)]
    shine_path = "M" + " L".join(f"{x:.2f} {y:.2f}" for x, y in shine)
    return dict(pod=_catmull(pts), cut=cut_path, cap=cap_region, stem=stem, shine=shine_path,
                outline=pts + s[1:], W=W)


def chili(cx, cy, size=None, radius=None, prefix="c"):
    """Returns (defs, body) of the chili centred at cx/cy.

    size: longest side of the bounding box; radius: farthest point from the centre (adaptive
    icon safe zone). Stroke widths scale with the drawing (reference: 330 px in the 512 icon).
    """
    g = geometry(**SHAPE)
    r = math.radians(ROT)
    m = -1 if MIRROR else 1
    pts = [(m * (x * math.cos(r) - y * math.sin(r)), x * math.sin(r) + y * math.cos(r))
           for x, y in g["outline"]]
    x0, x1 = min(p[0] for p in pts), max(p[0] for p in pts)
    y0, y1 = min(p[1] for p in pts), max(p[1] for p in pts)
    mx, my = (x0 + x1) / 2, (y0 + y1) / 2
    if size is not None:
        s = size / max(x1 - x0, y1 - y0)
    else:
        s = radius / max(math.hypot(x - mx, y - my) for x, y in pts)
    box = s * max(x1 - x0, y1 - y0)
    stem_w, gap = box * 20 / 330, box * 10 / 330
    tr = (f'translate({cx - s * mx:.3f} {cy - s * my:.3f}) scale({m * s:.5f} {s:.5f}) '
          f'rotate({ROT})')
    p = prefix
    defs = (f'<linearGradient id="{p}pod" x1="0" y1="0" x2="0" y2="1">'
            '<stop offset="0" stop-color="#F0433A"/><stop offset="1" stop-color="#B3151F"/></linearGradient>'
            f'<linearGradient id="{p}green" x1="0" y1="0" x2="1" y2="1">'
            '<stop offset="0" stop-color="#5BD27F"/><stop offset="1" stop-color="#23924A"/></linearGradient>'
            f'<clipPath id="{p}cap"><path d="{g["cap"]}"/></clipPath>'
            f'<mask id="{p}cut" maskUnits="userSpaceOnUse" x="-3000" y="-3000" width="6000" height="6000">'
            '<rect x="-3000" y="-3000" width="6000" height="6000" fill="#fff"/>'
            f'<path d="{g["cut"]}" fill="none" stroke="#000" stroke-width="{gap / s:.3f}"/></mask>')
    body = (f'<g transform="{tr}"><g mask="url(#{p}cut)"><path d="{g["pod"]}" fill="url(#{p}pod)"/>'
            f'<path d="{g["shine"]}" fill="none" stroke="#FF8A7A" stroke-opacity=".55" '
            f'stroke-width="{g["W"] * 0.16:.2f}" stroke-linecap="round"/>'
            f'<path d="{g["pod"]}" fill="url(#{p}green)" clip-path="url(#{p}cap)"/></g>'
            f'<path d="{g["stem"]}" fill="none" stroke="url(#{p}green)" stroke-width="{stem_w / s:.3f}" '
            'stroke-linecap="round"/></g>')
    return defs, body


def svg(w, h, defs, body):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" width="{w}" height="{h}">'
            f'<defs>{defs}</defs>{body}</svg>\n')


def build_svgs():
    SVG_DIR.mkdir(parents=True, exist_ok=True)
    d, b = chili(256, 256, size=330)
    icon = svg(512, 512, d, f'<rect width="512" height="512" rx="112" fill="{INK}"/>' + b)
    # adaptive icon: 108 dp canvas, everything inside the 66 dp safe circle (radius 33)
    d, b = chili(54, 54, radius=31)
    fg = svg(108, 108, d, b)
    # TV banner 320x180 dp; text drawn with Ubuntu Sans (rendered to PNG, so only needed here)
    d, b = chili(86, 90, size=108)
    banner = svg(320, 180, d,
                 f'<rect width="320" height="180" fill="{INK}"/>' + b +
                 '<text x="154" y="105" font-family="Ubuntu Sans, Ubuntu, sans-serif" font-weight="700" '
                 f'font-size="40" letter-spacing="-0.5" fill="#F5F1EA">Chili<tspan fill="{RED_TEXT}">Fin</tspan></text>')
    # overview for the docs: icon and banner side by side in one image, so that Markdown viewers
    # without size control (T3 Code) show both at a sensible size
    di, bi = chili(90, 90, size=116, prefix="i")
    db, bb = chili(290, 90, size=108, prefix="b")
    overview = svg(524, 180, di + db,
                   f'<rect width="180" height="180" rx="39" fill="{INK}"/>' + bi +
                   f'<rect x="204" width="320" height="180" rx="12" fill="{INK}"/>' + bb +
                   '<text x="358" y="105" font-family="Ubuntu Sans, Ubuntu, sans-serif" font-weight="700" '
                   f'font-size="40" letter-spacing="-0.5" fill="#F5F1EA">Chili<tspan fill="{RED_TEXT}">Fin</tspan></text>')
    files = {"chilifin-icon.svg": icon, "chilifin-foreground.svg": fg, "chilifin-banner.svg": banner,
             "chilifin-overview.svg": overview}
    for name, content in files.items():
        (SVG_DIR / name).write_text(content)
    return files


def render(svg_text, w, h, out_png, tmp):
    """Renders an SVG to a PNG of exactly w x h pixels with Chromium (transparent background)."""
    work = pathlib.Path(tmp)
    (work / "a.svg").write_text(svg_text)
    (work / "a.html").write_text(
        f'<html><body style="margin:0;background:transparent"><img src="a.svg" width="{w}" height="{h}" '
        'style="display:block"></body></html>')
    subprocess.run(["chromium-browser", "--headless", "--disable-gpu", "--no-sandbox", "--hide-scrollbars",
                    "--default-background-color=00000000", f"--window-size={w},{h}",
                    f"--screenshot={work / 'a.png'}", f"file://{work / 'a.html'}"],
                   check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=120)
    img = Image.open(work / "a.png").convert("RGBA")
    assert img.size == (w, h), img.size
    img.save(out_png)


def build_rasters(files):
    # Snap Chromium only reads files below ~/snap/chromium/common; own folder per run
    base = pathlib.Path.home() / "snap/chromium/common"
    base.mkdir(parents=True, exist_ok=True)
    tmp = pathlib.Path(tempfile.mkdtemp(prefix="chilifin-logo-", dir=base))
    try:
        dens = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
        for name, f in dens.items():
            folder = RES / f"mipmap-{name}"
            for svg_name, dp, target in (("chilifin-icon.svg", 48, "ic_chilifin.webp"),
                                         ("chilifin-foreground.svg", 108, "ic_chilifin_foreground.webp")):
                px = round(dp * f)
                png = tmp / f"{target}-{name}.png"
                render(files[svg_name], px, px, png, tmp)
                Image.open(png).save(folder / target, "WEBP", lossless=True, quality=100)
        for name, f in (("xhdpi", 2), ("xxxhdpi", 4)):
            render(files["chilifin-banner.svg"], 160 * f, 90 * f,
                   RES / f"mipmap-{name}/ic_chilifin_banner.png", tmp)
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


if __name__ == "__main__":
    build_rasters(build_svgs())
    print("ok")
