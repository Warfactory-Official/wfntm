#!/usr/bin/env python3
"""Extends WFCore's title logo intro for WFNTM: the hazard sign slams on, then the green is sprayed over the logo.

WFCore draws the intro from data, so this only writes files that replace WFCore's (wfntm loads after it):
  title/intro.json, title/intro_chain.json, textures/gui/title/intro/ntm_*.png   (sound: title_sound.py)

title_intro.py <wfcore assets dir> <media kit dir>     write them into src/main/resources
title_intro.py <wfcore assets dir> --frames <dir> [first last step]     render frames as the game would, 1280x720
"""
import json
import math
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image

import title_goo as g

OUT = Path(__file__).resolve().parents[1] / "src/main/resources/assets/wfcore"

# Frames at 60 per second. WFCore's own intro ends at BASE.
BASE = 120
SIGN_IN, IMPACT = 120, 134
SPRAY, SPRAY_END = 158, 226        # nozzle open
FLIGHT = 13                        # of a drop
SETTLED = 262                      # the whole green has taken over from the patches
FRAMES = 286
CANVAS = (1610, 978)
NOZZLE = (-900, 1180)              # off the screen, lower left
SEED = 7
DROPS = 300


def hit_frame(x):
    """The spray sweeps left to right."""
    return SPRAY + FLIGHT + round((SPRAY_END - SPRAY - 8) * min(max((x - 100) / 1300, 0), 1))


def smooth(t):
    t = min(max(t, 0.), 1.)
    return t * t * (3 - 2 * t)


def jolt(f):
    """Canvas px the logo is knocked by the sign."""
    t = f - IMPACT
    return (0, 0) if t < 0 else (-4 * math.exp(-t / 5) * math.cos(t * 1.15), 11 * math.exp(-t / 5) * math.cos(t * 1.15))


# ---------------------------------------------------------------- textures

def crop(im, pad=6):
    """Image cut to what is visible, clear border kept for the mipmaps, and its place."""
    x0, y0, x1, y1 = im.getchannel("A").point(lambda a: 255 if a > 3 else 0).getbbox()
    out = Image.new("RGBA", (x1 - x0 + 2 * pad, y1 - y0 + 2 * pad))
    out.paste(im.crop((x0, y0, x1, y1)), (pad, pad))
    return out, (x0 - pad, y0 - pad)


STAGES = (.42, .74, 1.)


def green_of(name, surface, patches, seed, cell, word=None):
    """[(suffix, image, place)]: the whole green, then every patch in its growth stages."""
    random = g.fields(surface.shape[:2], seed, cell)

    def cut(which, grow, box):
        x0, y0, x1, y1 = box
        part = np.s_[y0:y1, x0:x1]
        film = g.on_surface(g.goo([r[part] for r in random], [(x - x0, y - y0, r, s) for x, y, r, s in which], grow),
                            surface[part])
        if word is not None:
            film[..., 3] *= 1 - .85 * word[part]          # the word stays black
        im = g.image(g.with_glow(film, surface[part]))
        if im.getchannel("A").getextrema()[1] <= 3:
            return None                                   # a weak patch has not come up yet
        im, (x, y) = crop(im)
        return im, (x + x0, y + y0)

    h, w = surface.shape[:2]
    out = [(name, *cut(patches, 1., (0, 0, w, h)))]
    for i, patch in enumerate(patches):
        x, y, r, _ = patch
        far = 1.7 * r + 45
        box = (max(0, int(x - far)), max(0, int(y - far)), min(w, int(x + far)), min(h, int(y + far)))
        for k, grow in enumerate(STAGES):
            stage = cut([patch], grow, box)
            if stage:
                out.append((f"{name}_{i}_{k}", *stage))
    return out


def sprites():
    """Drop (flying to the right), splash, spark and mist."""
    y, x = np.mgrid[:64, :128].astype(float)
    r = np.where(x > 92, np.hypot(x - 92, y - 32) / 17, np.abs(y - 32) / np.maximum(17 * (np.clip(x, 0, 92) / 92) ** .8, .5))
    body = np.clip((1 - r) * 5, 0, 1) * np.clip(x / 70, 0, 1)
    core = np.clip((1 - np.hypot((x - 90) / 1.6, y - 28) / 11) * 1.6, 0, 1)
    rgb = g.CORE * .86 + (np.array([246, 255, 205]) - g.CORE * .86) * core[..., None]
    drop = np.dstack([rgb / 255, body * .95])
    y, x = np.mgrid[:128, :128] - 63.5
    a, d = np.arctan2(y, x), np.hypot(x, y)
    rng = np.random.default_rng(3)
    reach = 27 + sum(rng.uniform(1, 2.6) * np.cos(n * a + rng.uniform(0, 7)) for n in (2, 3, 4, 7, 9))
    splat = np.clip((reach - d) / 4, 0, 1)
    for _ in range(16):
        t, away, size = rng.uniform(0, 2 * math.pi), rng.uniform(36, 56), rng.uniform(1.5, 4.5)
        splat = np.maximum(splat, np.clip((size - np.hypot(x - away * math.cos(t), y - away * math.sin(t))) / 1.5, 0, 1))
    hot = np.clip(1 - d / 26, 0, 1)[..., None]
    splash = np.dstack([(g.CORE + (np.array([250, 255, 220]) - g.CORE) * hot) / 255, splat])
    mist = np.dstack([np.broadcast_to(g.CORE * .9 / 255, (128, 128, 3)), np.clip(1 - d / 60, 0, 1) ** 2 * .5])
    y, x = np.mgrid[:16, :64].astype(float)
    heat = np.clip(1 - np.abs(y - 7.5) / (6.5 * (x / 64) ** .7 + .01), 0, 1) * np.clip(x / 40, 0, 1) * np.clip((62 - x) / 4, 0, 1)
    spark = np.dstack([np.broadcast_to(np.array([1, .86, .55]), (16, 64, 3)), heat])
    return {n: g.image(a) for n, a in (("ntm_drop", drop), ("ntm_splash", splash), ("ntm_mist", mist), ("ntm_spark", spark))}


# ---------------------------------------------------------------- movement

def track(frames, x, y, w, h, rot, alpha):
    """One flight: callables of 0..1 or constants. -> {frame: (x, y, w, h, rot, alpha)}, clear at both ends."""
    first, last = frames
    def at(v, t):
        return v(t) if callable(v) else v
    out = {}
    for f in range(first, last + 1):
        t = (f - first) / (last - first)
        out[f] = tuple(at(v, t) for v in (x, y, w, h, rot)) + (0. if f in (first, last) else at(alpha, t),)
    return out


def layer(name, tracks):
    """Layer of a centred sprite that plays several tracks one after the other."""
    keys = {}
    for t in tracks:
        keys.update(t)
    pos, scale, rot, alpha = [], [], [], []
    held = keys[min(keys)]
    for f in range(FRAMES):
        if f in keys:
            held = keys[f]
            now = held[5]
        else:
            now = 0.
        pos.append([round(held[0], 1), round(held[1], 1)])
        scale.append([round(held[2] / CANVAS[0], 4), round(held[3] / CANVAS[1], 4)])
        rot.append(round(held[4], 1))
        alpha.append(round(now, 3))
    return {"texture": name, "anchor": [CANVAS[0] / 2, CANVAS[1] / 2], "pos": pos, "scale": scale, "rot": rot,
            "opacity": alpha}


def packed(name, tracks):
    """As few layers as the tracks' overlaps allow."""
    rows = []
    for t in sorted(tracks, key=min):
        row = next((r for r in rows if max(r[-1]) + 1 < min(t)), None)
        if row is None:
            rows.append(row := [])
        row.append(t)
    return [layer(name, r) for r in rows]


def on_canvas(name, size, place, opacity, ride=None):
    """Layer of an image cut from the canvas; ride: the layer it is stuck to."""
    sx, sy = size[0] / CANVAS[0], size[1] / CANVAS[1]
    if ride:
        ax, ay = ride["anchor"]
        out = {k: ride[k] for k in ("turn", "orbit", "pos", "rot") if k in ride}
    else:
        ax, ay = place[0] + size[0] / 2, place[1] + size[1] / 2
        out = {"pos": [[ax, ay]] * FRAMES, "rot": [0] * FRAMES}
    return {"texture": name, **out, "anchor": [round((ax - place[0]) / sx, 3), round((ay - place[1]) / sy, 3)],
            "scale": [[round(sx, 5), round(sy, 5)]] * FRAMES, "opacity": [round(o, 3) for o in opacity]}


def extended(logo):
    """WFCore's layers held to the last frame, gears going on at their constant speed."""
    px, py = logo["pivot"]
    for l in logo["layers"]:
        x, y = l["pos"][-1]
        rot = l["rot"][-1]
        for f in range(BASE, FRAMES):
            turned = logo["carrier_deg_per_s"] * (f - BASE + 1) / logo["fps"]
            c, s = math.cos(math.radians(turned)), math.sin(math.radians(turned))
            dx, dy = x - px, y - py
            l["pos"].append([round(px + dx * c - dy * s, 2), round(py + dx * s + dy * c, 2)] if l.get("orbit") else [x, y])
            l["rot"].append(round(rot + turned * l.get("turn", 0), 3))
            l["scale"].append(l["scale"][-1])
            l["opacity"].append(l["opacity"][-1])
    return logo


def patch_opacity(hit, stage):
    out = []
    for f in range(FRAMES):
        t = f - hit
        rise = (t / 2, (t - 3) / 7, (t - 11) / 16)[stage]
        gone = (t > 10, t > 27, f > SETTLED)[stage]
        out.append(0. if gone else smooth(rise))
    return out


def spray(rng, targets):
    drops, mists, splashes = [], [], []
    nx, ny = NOZZLE
    for i in range(DROPS):
        start = SPRAY + (SPRAY_END - SPRAY) * i / DROPS
        t = (start - SPRAY) / (SPRAY_END - SPRAY)
        sweep = 100 + 1300 * t
        near = min(targets, key=lambda p: abs(p[0] - sweep) + rng.uniform(0, 260))
        tx, ty = near[0] + rng.normal(0, near[2] * .55), near[1] + rng.normal(0, near[2] * .55)
        first, fly = round(start), FLIGHT + int(rng.integers(-2, 3))
        lift, size = rng.uniform(120, 260), rng.uniform(.6, 1.9)
        x = lambda k, tx=tx: nx + (tx - nx) * k
        y = lambda k, ty=ty, lift=lift: ny + (ty - ny) * k - 4 * lift * k * (1 - k)
        def heading(k, x=x, y=y):
            return math.degrees(math.atan2(y(k + .02) - y(k), x(k + .02) - x(k)))
        drops.append(track((first, first + fly), x, y, 110 * size, 44 * size, heading, .95))
        if i % 3 == 0:
            s = rng.uniform(45, 105)
            splashes.append(track((first + fly - 1, first + fly + 9), tx, ty, lambda k, s=s: s * (.5 + .8 * k ** .5),
                                  lambda k, s=s: s * (.5 + .8 * k ** .5), rng.uniform(0, 360), lambda k: .9 * (1 - k)))
        if i % 4 == 0:
            s = rng.uniform(220, 420)
            mists.append(track((first, first + fly + 8), lambda k, x=x: x(min(k * 1.25, 1)), lambda k, y=y: y(min(k * 1.25, 1)),
                               lambda k, s=s: s * (.6 + .8 * k), lambda k, s=s: s * (.5 + .7 * k), 0, lambda k: .8 * math.sin(math.pi * k)))
    return drops, mists, splashes


def build(assets, kit):
    logo = extended(json.loads((assets / "title/intro.json").read_text()))
    base = {l["texture"]: l for l in logo["layers"]}
    sign_image, sign_surface, word, sign_patches, sign_at = g.ntm_sign(kit)
    images = sprites()
    # the sign lies on the canvas uncropped: it also has to come in larger
    images["ntm_sign"] = sign_image
    with ProcessPoolExecutor(4) as pool:
        jobs = [pool.submit(green_of, "ntm_" + n, s, g.PATCHES[n], 40 + 100 * i, 62)
                for i, (n, s) in enumerate(g.surfaces(assets).items())]
        jobs.append(pool.submit(green_of, "ntm_goo_sign", sign_surface, sign_patches, 340, 52, word))
        greens = [j.result() for j in jobs]

    layers = {n: [] for n in ("gear_ring", "war", "factory", "sign")}
    targets = []
    ring = base["gear_ring"]
    where = {"ntm_goo_tag": ("war", None, (0, 0), g.PATCHES["goo_tag"]),
             "ntm_goo_factory": ("factory", None, (0, 0), g.PATCHES["goo_factory"]),
             "ntm_goo_ring": ("gear_ring", ring, (0, 0), g.PATCHES["goo_ring"]),
             "ntm_goo_sign": ("sign", None, sign_at, sign_patches)}
    for surface in greens:
        whole = surface[0][0]
        after, ride, (ox, oy), patches = where[whole]
        hits = []
        for x, y, r, _ in patches:
            x, y = x + ox, y + oy
            if ride:                                   # where the turning ring has carried it by then
                a = math.radians(ride["rot"][hit_frame(x)])
                dx, dy = x - ride["anchor"][0], y - ride["anchor"][1]
                x, y = (ride["pos"][-1][0] + dx * math.cos(a) - dy * math.sin(a),
                        ride["pos"][-1][1] + dx * math.sin(a) + dy * math.cos(a))
            hits.append(hit_frame(x))
            targets.append((x, y, r))
        for name, im, (x, y) in surface[1:] + surface[:1]:
            images[name] = im
            if name == whole:
                opacity = [smooth((f - SETTLED + 20) / 18) for f in range(FRAMES)]
            else:
                i, k = map(int, name.removeprefix(whole + "_").split("_"))
                opacity = patch_opacity(hits[i], k)
            layers[after].append(on_canvas(name, im.size, (x + ox, y + oy), opacity, ride))

    size = sign_image.width
    cx, cy = sign_at[0] + size / 2, sign_at[1] + size / 2
    sign_layer = on_canvas("ntm_sign", (size, size), sign_at, [0.] * FRAMES)
    for f in range(FRAMES):
        t = min(max((f - SIGN_IN) / (IMPACT - SIGN_IN), 0), 1)
        fall = t ** 2.4
        grow = 1 + 2.1 * (1 - fall)
        if f > IMPACT:
            grow = 1 - .035 * math.exp(-(f - IMPACT) / 3) * math.cos((f - IMPACT) * 1.2)
        sign_layer["scale"][f] = [round(size / CANVAS[0] * grow, 5), round(size / CANVAS[1] * grow, 5)]
        sign_layer["rot"][f] = round(34 * (1 - fall), 2)
        sign_layer["pos"][f] = [round(cx + 260 * (1 - fall), 1), round(cy - 330 * (1 - fall), 1)]
        sign_layer["opacity"][f] = round(smooth((f - SIGN_IN) / 5), 3)

    rng = np.random.default_rng(SEED)
    sparks = []
    for i in range(26):
        a, v, s = rng.uniform(0, 2 * math.pi), rng.uniform(170, 420), rng.uniform(.6, 1.3)
        ex, ey = cx + 215 * math.cos(a), cy + 215 * math.sin(a)
        x = lambda k, ex=ex, a=a, v=v: ex + v * math.cos(a) * (1 - (1 - k) ** 2)
        y = lambda k, ey=ey, a=a, v=v: ey + v * math.sin(a) * (1 - (1 - k) ** 2) + 160 * k * k
        way = lambda k, x=x, y=y: math.degrees(math.atan2(y(k + .02) - y(k), x(k + .02) - x(k)))
        first = IMPACT - 1
        sparks.append(track((first, first + int(rng.integers(12, 24))), x, y, 62 * s, 9 * s, way, lambda k: 1 - k ** 2))
    drops, mists, splashes = spray(rng, targets)
    # a few drops run off the lowest edges once the green has spread
    for x, y, first in ((300, 838, 226), (548, 832, 238), (978, 838, 246), (1118, 578, 236), (1352, 905, 252), (150, 845, 230)):
        drops.append(track((first, first + 30), x, lambda k, y=y: y + 20 * k + 620 * k ** 3, lambda k: 44 + 50 * k, 24, 90,
                           lambda k: min(1, 5 * k) * (1 - k ** 4)))

    out = []
    for l in logo["layers"]:
        out += [l] + layers.get(l["texture"], [])
    out += [sign_layer] + layers["sign"] + packed("ntm_spark", sparks) + packed("ntm_mist", mists)
    out += packed("ntm_splash", splashes) + packed("ntm_drop", drops)
    moved = {}
    for l in out:                       # the sign's blow knocks everything it is attached to; sprites fly free
        if l["texture"] in ("ntm_drop", "ntm_mist", "ntm_splash", "ntm_spark"):
            continue
        key = id(l["pos"])
        if key not in moved:
            moved[key] = [[round(x + jolt(f)[0], 2), round(y + jolt(f)[1], 2)] for f, (x, y) in enumerate(l["pos"])]
        l["pos"] = moved[key]
    logo["layers"] = out
    logo["frames"] = FRAMES
    logo["end_carrier_deg"] = round(logo["end_carrier_deg"] + logo["carrier_deg_per_s"] * (FRAMES - BASE) / logo["fps"], 3)

    chain = json.loads((assets / "title/intro_chain.json").read_text())
    beads = chain["beads"]
    last = beads[-1]
    solid = np.asarray(sign_image)[..., 3] > 40
    def covered(b):
        x, y = round(b[0] - sign_at[0]), round(b[1] - sign_at[1])
        return any(0 <= y + v < size and 0 <= x + u < size and solid[y + v, x + u] for u in (-18, 0, 18) for v in (-18, 0, 18))
    chain["under"] = sorted(set(chain["under"]) | {i for i, b in enumerate(last) if covered(b)})
    for f in range(len(beads), IMPACT + 40):
        jx, jy = jolt(f)
        beads.append([[round(b[0] + jx, 2), round(b[1] + jy, 2), *b[2:]] for b in last])

    textures = OUT / "textures/gui/title/intro"
    textures.mkdir(parents=True, exist_ok=True)
    (OUT / "title").mkdir(parents=True, exist_ok=True)
    for old in textures.glob("ntm_*.png"):
        old.unlink()
    for name, im in images.items():
        im.save(textures / f"{name}.png", optimize=True)
    (OUT / "title/intro.json").write_text(json.dumps(logo, separators=(",", ":")))
    (OUT / "title/intro_chain.json").write_text(json.dumps(chain, separators=(",", ":")))
    check(logo, chain, assets)
    print(len(out), "layers,", len(images), "textures, under the sign:", chain["under"])


def check(logo, chain, assets):
    own = json.loads((assets / "title/intro.json").read_text())
    by = {l["texture"]: l for l in logo["layers"]}
    for l in logo["layers"]:
        assert all(len(l[k]) == logo["frames"] for k in ("pos", "scale", "rot", "opacity")), l["texture"]
    for l in own["layers"]:              # WFCore's part is untouched
        for k in ("pos", "scale", "rot", "opacity"):
            assert by[l["texture"]][k][:BASE] == l[k], (l["texture"], k)
    assert chain["beads"][:BASE] == json.loads((assets / "title/intro_chain.json").read_text())["beads"][:BASE]
    ends = {n for n, l in ((l["texture"], l) for l in logo["layers"]) if n.startswith("ntm") and l["opacity"][-1] > 0}
    assert ends == {"ntm_sign", "ntm_goo_tag", "ntm_goo_factory", "ntm_goo_ring", "ntm_goo_sign"}, ends


# ---------------------------------------------------------------- the game's drawing (TitleLogo.render), for looking at it

W, H = 1280, 720
SPRITE, LINK = 57.5, 34.5


class Player:
    def __init__(self, assets):
        def find(path):
            return OUT / path if (OUT / path).exists() else assets / path
        self.logo, self.chain = (json.loads(find(f"title/{n}.json").read_text()) for n in ("intro", "intro_chain"))
        self.scale = .56 * H / CANVAS[1]
        self.left, self.top = (W - CANVAS[0] * self.scale) / 2, .55 * H - CANVAS[1] * self.scale / 2
        self.tex = {}
        for n in {l["texture"] for l in self.logo["layers"]} | {"bead", "link", "shadow"}:
            im = Image.open(find(f"textures/gui/title/{'logo' if n.startswith('gear') else 'intro'}/{n}.png")).convert("RGBA")
            self.tex[n] = im.convert("RGBa")

    def quad(self, out, name, m, alpha=1., tint=1.):
        """m: canvas px of the unit square's corner and two sides."""
        im = self.tex[name]
        (ox, oy), (ux, uy), (vx, vy) = m
        k = self.scale
        ox, oy, ux, uy, vx, vy = ox * k + self.left, oy * k + self.top, ux * k, uy * k, vx * k, vy * k
        shrink = min(im.width / max(math.hypot(ux, uy), 1), im.height / max(math.hypot(vx, vy), 1))
        if shrink > 1.6:
            key = (name, int(shrink * 2))
            if key not in self.tex:
                self.tex[key] = im.resize((max(1, round(im.width / shrink)), max(1, round(im.height / shrink))), Image.BOX)
            im = self.tex[key]
        xs, ys = (ox, ox + ux, ox + vx, ox + ux + vx), (oy, oy + uy, oy + vy, oy + uy + vy)
        x0, y0, x1, y1 = max(0, math.floor(min(xs))), max(0, math.floor(min(ys))), min(W, math.ceil(max(xs))), min(H, math.ceil(max(ys)))
        det = ux * vy - uy * vx
        if x1 <= x0 or y1 <= y0 or abs(det) < 1e-6:
            return
        a, b, c, d = vy / det * im.width, -vx / det * im.width, -uy / det * im.height, ux / det * im.height
        part = im.transform((x1 - x0, y1 - y0), Image.AFFINE,
                            (a, b, a * (x0 - ox) + b * (y0 - oy), c, d, c * (x0 - ox) + d * (y0 - oy)), Image.BILINEAR)
        p = np.asarray(part).astype(np.float32) * alpha
        p[..., :3] *= tint
        spot = out[y0:y1, x0:x1]
        spot[:] = p[..., :3] + spot * (1 - p[..., 3:] / 255)

    def sprite(self, out, name, x, y, w, h, angle=0., tint=1., alpha=1.):
        c, s = math.cos(angle), math.sin(angle)
        u, v = (w * c, w * s), (-h * s, h * c)
        self.quad(out, name, ((x - (u[0] + v[0]) / 2, y - (u[1] + v[1]) / 2), u, v), alpha, tint)

    def frame(self, f):
        out = np.empty((H, W, 3), np.float32)
        out[:] = g.GROUND
        beads = self.chain["beads"][min(f, len(self.chain["beads"]) - 1)]
        cx, cy = self.chain["center"]
        zoom = [1 + max(0, b[2]) / self.chain["zoom_z"] for b in beads]
        view = [(cx + (b[0] - cx) * k, cy + (b[1] - cy) * k) for b, k in zip(beads, zoom)]
        under, hole, n = set(self.chain["under"]), self.chain["hole"], len(beads)

        def draw_chain(below):
            for i, b in enumerate(beads):
                if (i in under) == below and i != hole:
                    z = max(0, b[2])
                    r = 13 + .12 * z
                    self.sprite(out, "shadow", b[0] + 7 + .35 * z, b[1] + 7 + .35 * z, 4 * r, 4 * r, 0, 1, (13 / r) ** 1.5)
            for i in sorted(range(n), key=lambda i: int(max(0, beads[i][2]) / 20)):
                j = (i + 1) % n
                if (i in under or j in under) == below:
                    dx, dy = view[i][0] - view[j][0], view[i][1] - view[j][1]
                    self.sprite(out, "link", (view[i][0] + view[j][0]) / 2, (view[i][1] + view[j][1]) / 2,
                                SPRITE * math.hypot(dx, dy) / LINK, SPRITE * zoom[i], math.atan2(dy, dx))
                if (i in under) == below:
                    self.sprite(out, "bead", *view[i], SPRITE * zoom[i], SPRITE * zoom[i], 0, self.chain["hole_tint"] if i == hole else 1)
        for l in self.logo["layers"]:
            if l["texture"] == "tag":
                draw_chain(True)
            if l["opacity"][f] <= 0:
                continue
            t = math.radians(l["rot"][f])
            c, s = math.cos(t), math.sin(t)
            (px, py), (sx, sy), (ax, ay) = l["pos"][f], l["scale"][f], l["anchor"]
            u, v = (CANVAS[0] * sx * c, CANVAS[0] * sx * s), (-CANVAS[1] * sy * s, CANVAS[1] * sy * c)
            ox, oy = px - ax * sx * c + ay * sy * s, py - ax * sx * s - ay * sy * c
            self.quad(out, l["texture"], ((ox, oy), u, v), l["opacity"][f])
        draw_chain(False)
        return Image.fromarray(np.clip(out, 0, 255).astype("uint8"))


player = None


def start(assets):
    global player
    player = Player(assets)


def save(job):
    f, path = job
    player.frame(f).save(path)


def frames(assets, folder, first=0, last=FRAMES - 1, every=1):
    folder.mkdir(parents=True, exist_ok=True)
    with ProcessPoolExecutor(12, initializer=start, initargs=(assets,)) as pool:
        list(pool.map(save, [(f, folder / f"{f:03}.png") for f in range(first, last + 1, every)], chunksize=4))


if __name__ == "__main__":
    if len(sys.argv) >= 4 and sys.argv[2] == "--frames":
        frames(Path(sys.argv[1]), Path(sys.argv[3]), *map(int, sys.argv[4:7]))
    elif len(sys.argv) == 3:
        build(Path(sys.argv[1]), Path(sys.argv[2]))
    else:
        sys.exit(__doc__)
