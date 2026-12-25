#!/usr/bin/env python3
"""Radioactive green of the WF NTM dog tag, regenerated for the Warfactory 2 title logo.

title_goo.py <wfcore assets dir> <media kit dir> <out dir> [below|top]
    -> goo_tag/goo_factory/goo_ring.png (canvas size), ntm/goo_ntm.png (cropped), preview.png
title_goo.py    -> self-check
"""
import json
import math
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image
from scipy.ndimage import binary_closing, binary_opening, gaussian_filter, label, map_coordinates
from scipy.spatial import cKDTree

from title_text import FONT, lettering

# Measured on WF NTM.png.
CORE = np.array([200, 246, 108.])
THIN = np.array([112, 158, 58.])
CRACK = np.array([84, 142, 46.])
GROUND = (20, 22, 26)
HOLE = (224, 312, 26)       # of the tag: x, y, radius

# Patches in canvas px: x, y, radius, strength. Letter faces and the red 2 stay mostly clear.
PATCHES = {
    "goo_tag": [(285, 345, 105, 1.0), (215, 385, 60, .8), (790, 150, 85, 1.0), (840, 245, 75, .95), (520, 150, 42, .75),
                (560, 385, 55, .7), (345, 130, 34, .55)],
    "goo_factory": [(330, 740, 85, 1.0), (520, 755, 75, 1.0), (415, 530, 45, .8), (735, 625, 55, .85), (975, 745, 100, 1.0),
                    (1130, 750, 55, .85), (1345, 760, 100, 1.0), (1275, 625, 48, .8), (850, 600, 36, .65)],
    "goo_ring": [(150, 690, 90, 1.0), (240, 800, 55, .8), (690, 95, 60, .8), (110, 330, 45, .7)],
}

# "NTM": font px, left and top of the letters, face brightness, canvas height it needs.
NTM = {"below": (265, 800, 888, .74, 1160), "top": (262, 1130, 150, .85, 978)}
# Share of the word's box: x, y; radius at FONT px; strength.
NTM_PATCHES = [(.08, .84, 125, 1.15), (.30, .30, 80, .95), (.50, .74, 105, 1.1), (.72, .20, 80, .95), (.90, .74, 140, 1.15)]


def noise(shape, cell, seed, octaves=5, gain=.5):
    """Fractal value noise, mean 0, about -1..1."""
    rng = np.random.default_rng(seed)
    out, amp, total = np.zeros(shape), 1., 0.
    for _ in range(octaves):
        grid = rng.uniform(-1, 1, (int(shape[0] / cell) + 4, int(shape[1] / cell) + 4))
        y, x = np.mgrid[:shape[0], :shape[1]] / cell + 1
        out += amp * map_coordinates(grid, (y, x), order=3, mode="nearest")
        total += amp * amp
        amp *= gain
        cell = max(cell / 2, 1.5)
    return out / math.sqrt(total)


def step(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def cracks(shape, cell, seed):
    """0..1: jagged borders of random cells, thick in places and thinned out in others."""
    rng = np.random.default_rng(seed)
    y, x = np.mgrid[:shape[0], :shape[1]].astype(float)
    x += noise(shape, cell * .45, seed + 1, 4, .5) * cell * .15
    y += noise(shape, cell * .45, seed + 2, 4, .5) * cell * .15
    pad = 3 * cell
    count = int((shape[0] + 2 * pad) * (shape[1] + 2 * pad) / cell ** 2)
    points = rng.uniform((-pad, -pad), (shape[0] + pad, shape[1] + pad), (count, 2))
    dist, near = cKDTree(points).query(np.stack([y, x], -1).reshape(-1, 2), k=2, workers=-1)
    a, b = points[near[:, 0]], points[near[:, 1]]
    edge = ((dist[:, 1] ** 2 - dist[:, 0] ** 2) / (2 * np.linalg.norm(b - a, axis=1))).reshape(shape)
    width = cell * .038 * np.clip(1 + .9 * noise(shape, cell * 1.3, seed + 3, 2), .5, 2.3)
    return 1 - step(width * .45, width * 1.35, edge)


def goo(shape, patches, seed, cell=62):
    """RGBA float 0..1, not yet cut to a surface."""
    y, x = np.mgrid[:shape[0], :shape[1]].astype(float)
    field = np.full(shape, -1.)
    for px, py, radius, strength in patches:
        d = np.hypot(x - px, y - py) / radius
        field = np.maximum(field, strength * 1.15 - d ** 1.5)
    puff = np.abs(noise(shape, 40, seed + 10, 4, .5))          # round lobes with creases between them
    field += .30 * noise(shape, 75, seed + 11, 4) + .55 * puff - .26
    body = step(-.02, .17, field)
    core = step(.10, 1.12, field + .60 * noise(shape, 48, seed + 12, 4))
    crack = cracks(shape, cell, seed + 20) * step(.08, .30, field)
    rgb = THIN + (CORE - THIN) * core[..., None]
    rgb += (CRACK - rgb) * (crack * .8)[..., None]
    alpha = body * (.46 + .48 * core)
    alpha = np.maximum(alpha, crack * body * .8)
    return np.dstack([rgb / 255, alpha])


def faces(surface):
    """The silver letter faces alone, without their black outline and red sides."""
    r, g, b, a = np.moveaxis(surface, -1, 0)
    silver = (a > .8) & (surface[..., :3].max(-1) > .2) & (b > .6 * r)          # warm reflections count, red does not
    silver = binary_opening(binary_closing(silver, iterations=3), iterations=2)
    parts, count = label(silver)
    sizes = np.bincount(parts.ravel())
    sizes[0] = 0
    out = surface.copy()
    out[..., 3] = np.clip(gaussian_filter((sizes > 2000)[parts].astype(float), .8), 0, 1)
    return out


def on_surface(layer, surface):
    """Cut to the surface and shade by its relief, so letters and rims stay readable under the green."""
    rgb = surface[..., :3]
    cover = step(.80, 1, surface[..., 3])       # the layers' soft drop shadows are not surface
    light = gaussian_filter(rgb.max(-1) * cover, 1.2)
    shade = .60 + .40 * step(.06, .62, light)
    bright = step(.62, .92, light)          # polished faces: thinner film
    out = layer.copy()
    out[..., :3] *= shade[..., None]
    out[..., 3] *= cover * (1 - .38 * bright)
    return out


def with_glow(layer, surface):
    """Faint green light on the metal around a patch, none on the background."""
    glow = gaussian_filter(layer[..., 3] * layer[..., 1], 12) * .22 * step(.80, 1, surface[..., 3])
    a = layer[..., 3]
    alpha = a + glow * (1 - a)
    rgb = (layer[..., :3] * a[..., None] + CORE / 255 * .8 * (glow * (1 - a))[..., None]) / np.maximum(alpha, 1e-6)[..., None]
    return np.dstack([rgb, alpha])


def load(path):
    return np.asarray(Image.open(path).convert("RGBA")) / 255.


def image(a):
    return Image.fromarray((np.clip(a, 0, 1) * 255 + .5).astype("uint8"), "RGBA")


def preview(assets, layers, words=(), height=None):
    """Port of WFCore's TitleLogo.render at the last frame, with the goo layers in place."""
    title, tex = assets / "title", assets / "textures/gui/title"
    logo, chain = (json.loads((title / n).read_text()) for n in ("intro.json", "intro_chain.json"))
    size = tuple(logo["canvas"])
    size = (size[0], height or size[1])
    out = Image.new("RGBA", size, GROUND + (255,))
    beads = chain["beads"][-1]
    cx, cy = chain["center"]
    zooms = [1 + max(0, b[2]) / chain["zoom_z"] for b in beads]
    view = [(cx + (b[0] - cx) * k, cy + (b[1] - cy) * k) for b, k in zip(beads, zooms)]
    under = set(chain["under"])
    sprites = {n: Image.open(tex / "intro" / f"{n}.png").convert("RGBA") for n in ("bead", "link", "shadow")}

    def sprite(name, x, y, w, h, angle=0., tint=1., alpha=1.):
        im = sprites[name].resize((max(1, round(w)), max(1, round(h))), Image.LANCZOS)
        if tint != 1 or alpha != 1:
            im = image(np.asarray(im) / 255. * [tint, tint, tint, alpha])
        im = im.rotate(-math.degrees(angle), expand=True, resample=Image.BICUBIC)
        full = Image.new("RGBA", size)
        full.paste(im, (round(x - im.width / 2), round(y - im.height / 2)))
        out.alpha_composite(full)

    def draw_chain(below):
        n = len(beads)
        for i, b in enumerate(beads):
            if (i in under) == below and i != chain["hole"]:
                z = max(0, b[2])
                radius = 13 + .12 * z
                sprite("shadow", b[0] + 7 + .35 * z, b[1] + 7 + .35 * z, 4 * radius, 4 * radius, 0, 1, (13 / radius) ** 1.5)
        for i in sorted(range(n), key=lambda i: int(max(0, beads[i][2]) / 20)):
            j = (i + 1) % n
            if (i in under or j in under) == below:
                dx, dy = view[i][0] - view[j][0], view[i][1] - view[j][1]
                sprite("link", (view[i][0] + view[j][0]) / 2, (view[i][1] + view[j][1]) / 2,
                       57.5 * math.hypot(dx, dy) / 34.5, 57.5 * zooms[i], math.atan2(dy, dx))
            if (i in under) == below:
                sprite("bead", *view[i], 57.5 * zooms[i], 57.5 * zooms[i], 0, chain["hole_tint"] if i == chain["hole"] else 1)

    def draw(im, layer):
        (ax, ay), (px, py), t = layer["anchor"], layer["pos"][-1], math.radians(layer["rot"][-1])
        c, s = math.cos(t), math.sin(t)
        out.alpha_composite(im.transform(size, Image.AFFINE, (c, s, ax - c * px - s * py, -s, c, ay + s * px - c * py),
                                         Image.BICUBIC))

    after = {"gear_ring": "goo_ring", "war": "goo_tag", "factory": "goo_factory"}
    for layer in logo["layers"]:
        name = layer["texture"]
        if name == "tag":
            draw_chain(True)
        draw(Image.open(tex / ("logo" if name.startswith("gear") else "intro") / f"{name}.png").convert("RGBA"), layer)
        if name in after and layers:
            draw(layers[after[name]], layer)
    draw_chain(False)
    for im, at in words:
        out.alpha_composite(im, at)
    return out.convert("RGB")


def ntm(kit, place):
    size, x, y, light, _ = NTM[place]
    word, face, pad = lettering("NTM", kit / "4 Fonts/PirataOne-Regular.ttf",
                                kit / "5 Backgrounds/Brushed steel texture (tiles).png", size, noise, light)
    h, w = face.shape
    k = size / FONT
    patches = [(pad + u * (w - 2 * pad), pad + v * (h - 2 * pad), r * k, s) for u, v, r, s in NTM_PATCHES]
    surface = np.dstack([word[..., :3], face])
    green = with_glow(on_surface(goo(face.shape, patches, 340, 62 * max(k, .75)), surface), surface)
    return image(word), image(green), (round(x - pad), round(y - pad))


def build(assets, kit, out, place="below"):
    tex = assets / "textures/gui/title"
    tag, war = load(tex / "intro/tag.png"), load(tex / "intro/war.png")
    a = war[..., 3:]
    tag_war = np.dstack([war[..., :3] * a + tag[..., :3] * (1 - a), np.maximum(tag[..., 3:], a)])
    y, x = np.mgrid[:tag.shape[0], :tag.shape[1]]
    tag_war[..., 3] *= step(HOLE[2] - 1, HOLE[2] + 1, np.hypot(x - HOLE[0], y - HOLE[1]))
    surfaces = {"goo_tag": tag_war, "goo_factory": faces(load(tex / "intro/factory.png")), "goo_ring": load(tex / "logo/gear_ring.png")}
    out.mkdir(parents=True, exist_ok=True)

    def make(item):
        i, (name, surface) = item
        layer = image(with_glow(on_surface(goo(surface.shape[:2], PATCHES[name], 40 + 100 * i), surface), surface))
        layer.save(out / f"{name}.png")
        return name, layer

    with ThreadPoolExecutor() as pool:
        clean = pool.submit(preview, assets, None)
        text = pool.submit(ntm, kit, place)
        layers = dict(pool.map(make, enumerate(surfaces.items())))
        word, green, at = text.result()
        word.save(out / "ntm.png")
        green.save(out / "goo_ntm.png")
        preview(assets, layers, [(word, at), (green, at)], NTM[place][4]).save(out / "preview.png")
        clean.result().save(out / "preview_clean.png")


def check():
    g = goo((200, 200), [(100, 100, 60, 1.)], 1)
    assert g.min() >= 0 and g.max() <= 1
    assert g[80:120, 80:120, 3].mean() > .6 and g[:12, :12, 3].max() < .1, "patch is not where it was put"
    assert np.array_equal(g, goo((200, 200), [(100, 100, 60, 1.)], 1)), "not repeatable"
    metal = np.ones((200, 200, 4)) * .5
    metal[:, :100, 3], metal[:, 100:, 3] = 1, .5            # right half: drop shadow only
    assert with_glow(on_surface(g, metal), metal)[:, 100:, 3].max() == 0, "green spills off the metal"
    print("ok")


if __name__ == "__main__":
    if len(sys.argv) >= 4:
        build(*map(Path, sys.argv[1:4]), *sys.argv[4:])
    else:
        check()
