#!/usr/bin/env python3
"""Radioactive green of the WF NTM dog tag, regenerated for the Warfactory 2 title logo.

Used by title_intro.py. Run on its own: self-check.
"""
import math

import numpy as np
from PIL import Image
from scipy.ndimage import binary_closing, binary_opening, gaussian_filter, label, map_coordinates
from scipy.spatial import cKDTree

from title_sign import sign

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

# Hazard sign: corner to corner, centre x and y, degrees clockwise.
SIGN_FONT = "/usr/share/fonts/OTF/OverpassNerdFont-Heavy.otf"      # Overpass = the open Highway Gothic of road signs
SIGN = (540, 1160, 322, 11)
# From the sign's centre in sign widths, along the picture's axes: x, y; radius; strength.
SIGN_PATCHES = [(-.36, -.06, .15, 1.1), (.24, .24, .16, 1.1), (.04, -.36, .11, 1.0), (-.12, .34, .09, .85)]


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


def fields(shape, seed, cell=62):
    """Everything random in a surface's green, so that every growth stage of a patch lines up with the last."""
    edge = .30 * noise(shape, 75, seed + 11, 4) + .55 * np.abs(noise(shape, 40, seed + 10, 4, .5)) - .26
    return edge, .60 * noise(shape, 48, seed + 12, 4), cracks(shape, cell, seed + 20)


def goo(random, patches, grow=1.):
    """RGBA float 0..1, not yet cut to a surface. grow: 0..1, how far the patches have spread."""
    edge, cloud, crack = random
    y, x = np.mgrid[:edge.shape[0], :edge.shape[1]].astype(float)
    field = np.full(edge.shape, -1.)
    for px, py, radius, strength in patches:
        d = np.hypot(x - px, y - py) / radius
        field = np.maximum(field, strength * 1.15 - d ** 1.5)
    field += edge - (1 - grow) * 1.1
    body = step(-.02, .17, field)
    core = step(.10, 1.12, field + cloud)
    crack = crack * step(.08, .30, field)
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


def ntm_sign(kit):
    """Sign image, its surface, the word's mask, the patches in it, and where its top left goes on the canvas."""
    width, x, y, angle = SIGN
    plate, front, word, c = sign("NTM", SIGN_FONT, kit / "5 Backgrounds/Brushed steel texture (tiles).png", width, angle,
                                 noise)
    patches = [(c + u * width, c + v * width, r * width, s) for u, v, r, s in SIGN_PATCHES]
    return image(plate), np.dstack([plate[..., :3], front]), word, patches, (round(x - c), round(y - c))


def surfaces(assets):
    """What the green of each layer may cover."""
    tex = assets / "textures/gui/title"
    tag, war = load(tex / "intro/tag.png"), load(tex / "intro/war.png")
    a = war[..., 3:]
    tag_war = np.dstack([war[..., :3] * a + tag[..., :3] * (1 - a), np.maximum(tag[..., 3:], a)])
    y, x = np.mgrid[:tag.shape[0], :tag.shape[1]]
    tag_war[..., 3] *= step(HOLE[2] - 1, HOLE[2] + 1, np.hypot(x - HOLE[0], y - HOLE[1]))
    return {"goo_tag": tag_war, "goo_factory": faces(load(tex / "intro/factory.png")),
            "goo_ring": load(tex / "logo/gear_ring.png")}


def check():
    g = goo(fields((200, 200), 1), [(100, 100, 60, 1.)])
    assert g.min() >= 0 and g.max() <= 1
    assert g[80:120, 80:120, 3].mean() > .6 and g[:12, :12, 3].max() < .1, "patch is not where it was put"
    assert np.array_equal(g, goo(fields((200, 200), 1), [(100, 100, 60, 1.)])), "not repeatable"
    metal = np.ones((200, 200, 4)) * .5
    metal[:, :100, 3], metal[:, 100:, 3] = 1, .5            # right half: drop shadow only
    assert with_glow(on_surface(g, metal), metal)[:, 100:, 3].max() == 0, "green spills off the metal"
    print("ok")


if __name__ == "__main__":
    check()
