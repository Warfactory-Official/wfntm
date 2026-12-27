"""Models and paints the Aircraft Assembly Hall: aircraft_hall.obj + .png.

usage: python3 tools/aircraft_hall_model.py

In blocks, 16 texels each; floor's top at 0, its middle at 0, z the way the aircraft leaves. HallTower and HallBoom are the ones
at x+, about their crane's z; the others stand turned round. Tools, turret, trolley, magnet and bins are the ground plant's.
Lengths here and in AircraftHallRenderer belong together: HALL_LINK, RAIL, RAILS, HINGE, GLOW; walls and roofs and
VehiclePlant's solid cells: BED, SIDE, SIDE_TOP, STORE, ROOF.
"""
import math

import numpy as np
from PIL import Image

import vehicle_plant_model as plant
from vehicle_plant_model import ASSETS, BLACK, DARK, GOLD, GREY, STEEL, WHITE, box, centred

HALL_LINK = 44.8  # 1/16 block, as all of the parts below that go through box() and centred()
RAIL, RAILS, HINGE = 12, 8.5, (15.5, 9.5)
BED, FRONT, BACK = .25, 12.5, -16.5
SIDE, SIDE_BACK, SIDE_TOP = (13.5, 18.5), -13.5, 2 - BED
STORE, ROOF = (-24.5, BACK), 6 - BED

MAIN, DARKER, RIM, FRAME, INK = (108, 109, 108), (84, 85, 86), (164, 164, 160), (62, 62, 62), (34, 34, 34)
LIGHT, TAN, BROWN, ORANGE, YELLOW = (172, 172, 172), (176, 168, 118), (92, 80, 74), (250, 106, 8), (236, 198, 10)
STRIPES = np.array((244, 212, 12.)), np.array((38, 38, 38.))
CRANE = {WHITE: MAIN, GREY: FRAME, DARK: FRAME, STEEL: (150, 150, 150), GOLD: TAN}
CART = {WHITE: DARKER, GREY: DARKER, DARK: FRAME, STEEL: LIGHT, GOLD: TAN}

centred("HallUpper", GREY, 6.4, -3.2, 3.2, 6.4)
centred("HallUpper", WHITE, 6.2, 3.2, 36, 6.6, "slots")
centred("HallUpper", DARK, 3, 2, 38, 1.4, z=3.9)
centred("HallUpper", WHITE, 7.2, 36, 40.5, 7.6, "hazard")
centred("HallUpper", WHITE, 5, 40.5, HALL_LINK - 3, 5)
centred("HallFore", GREY, 8, -4, 4, 8, "ring")
centred("HallFore", DARK, 4.5, -2.8, 2.8, 5.6, "ring", x=6.2)
centred("HallFore", WHITE, 5, 4, 37, 5.4, "slots")
centred("HallFore", BLACK, 3, 3, 37, 1.6, z=3.4)
centred("HallFore", WHITE, 6, 37, 40.5, 6.4, "hazard")
centred("HallFore", WHITE, 3.4, 40.5, HALL_LINK - 2, 4)
# underside 3 over the rails; mast and ram one block long
centred("Carriage", WHITE, 17, 3, 6, 13, "hazard")
for z in (-5, 5):
    centred("Carriage", GREY, 13, 6, 12, 3, "ring", z=z)
centred("Mast", WHITE, 8, 0, 16, 8, "ribs")
centred("Ram", DARK, 5, 0, 16, 5)
# parts cart under a bin, floor at 0
centred("Cart", WHITE, 27, 4, 8, 27, "hazard")
for x in (-8, 8):
    for z in (-9, 9):
        centred("Cart", BLACK, 5, 1.2, 4.2, 5, "ring", x=z, z=x)
# crate the hoist takes its loads out of, beside the left cart (x+) and drawn by it; its hook goes in at x = 0
box("Wagon", WHITE, -16, 3, -24, 8, 6, 24, "hazard")
box("Wagon", DARK, -15, 6, -23, 7, 7, 23)
for a, b in ((-15, -13.5), (5.5, 7)):
    box("Wagon", GREY, a, 6, -23, b, 17, 23, "ribs")
for a, b in ((-23, -21.5), (21.5, 23)):
    box("Wagon", GREY, -13.5, 6, a, 5.5, 17, b, "ribs")
    box("Wagon", GREY, -15.3, 17, min(a, b) - .3, 7.3, 19, max(a, b) + .3, "hazard")
for a, b in ((-15.3, -13.2), (5.2, 7.3)):
    box("Wagon", GREY, a, 17, -21.2, b, 19, 21.2, "hazard")
for x in (-11, 3):
    for z in (-17, 17):
        centred("Wagon", BLACK, 3, 0, 4, 5, "ring", x=x, z=z)
box("Wagon", STEEL, 8, 3.5, -2, 12, 5.5, 2)



def V(*a):
    return np.array(a, float)


def unit(v):
    return v / (np.linalg.norm(v) or 1)


def basis(y):
    """Turns +y to {y}."""
    y = unit(y)
    s = V(1, 0, 0) - y * y[0]
    s = unit(s if np.linalg.norm(s) > 1e-3 else V(0, 0, 1) - y * y[2])
    return np.stack([s, y, np.cross(s, y)], 1)


def paint(w, h, col, mark, side):
    """One face, NTM's way: flat colour, a light rim, a dark seam in it, then its mark."""
    base = np.array(col[:3], float); Y, X = np.mgrid[:h, :w]; f = np.ones((h, w)); c = np.ones((h, w, 3)) * base; m = min(w, h)
    e = np.minimum(np.minimum(X, w - 1 - X), np.minimum(Y, h - 1 - Y))
    def rim(a=1.2, b=.78, inner=True):
        nonlocal f
        if m < 3: return
        f = np.where(e == 0, a, f); f[-1, :] = b; f[:, -1] = b
        if inner and m > 7: f = np.where(e == 1, .86, f)
    if mark == 'glow': return Image.fromarray(np.dstack([c, np.full((h, w), 255)]).astype('uint8'))
    if mark == 'hazard':
        if side or m > 6:
            s = 4 if m < 12 else 6; c = np.where((((X + Y) // s) % 2 == 0)[..., None], np.array((244, 212, 12.)), np.array((38, 38, 38.))); rim(1.0, .85, False)
    elif mark == 'zig':  # NTM's drum bands: small steps
        k = ((X + (Y // 2) * 2) // 2) % 4 < 2; c = np.where(k[..., None], base, base * .33)
    elif mark == 'louvre':
        f = np.choose(Y % 5, [.42, .55, .8, 1.0, .72]); f = np.where(e < 2, 1.28, f); f = np.where(e == 2, .7, f)
    elif mark == 'ribs': f = np.choose(X % 4, [.62, .84, 1.08, .9]); rim(1.12, .8, False)
    elif mark == 'corrugated': f = np.choose(X % 8, [.72, .82, .94, 1.04, 1.12, 1.04, .94, .82]); f = np.where((Y % 40 == 0) | (Y % 40 == 1), .62, f)
    elif mark == 'grid':  # dark lattice of square wells
        q = np.minimum(X % 8, Y % 8); f = np.where(q == 0, 1.35, np.where(q == 1, .8, .55)); f = np.where((X % 8 > 3) & (Y % 8 > 3), .46, f)
    elif mark == 'ring':
        rim(); i = max(3, m // 4); c = np.where((e >= i)[..., None], np.array((20, 20, 20.)), c); f = np.where(e == i - 1, 1.35, f)
    elif mark == 'tube':  # round bar along its long side
        a, n = (Y, h) if w >= h else (X, w); t = (a + .5) / n; f = np.interp(t, [0, .25, .5, .75, 1], [1.1, 1.22, 1.0, .82, .66])
    elif mark == 'cast':  # bevelled block, sunk middle
        rim(1.25, .7); 
        if m > 9: f = np.where(e == 2, .74, f); f = np.where((e == 3) & ((X > w / 2) | (Y > h / 2)), 1.14, f); f = np.where(e > 3, .94, f)
    elif mark == 'slots':
        rim(); a, b, n = (X, Y, h) if w > h else (Y, X, w)
        if n > 4: f = np.where((a % 12 > 4) & (b >= 2) & (b < n - 2), np.where(b == 2, .45, .58), f)
    elif mark in ('plate', 'tank', 'panel'):
        rim(1.22, .76); P = 24 if mark == 'plate' else 28
        if w > P + 8: g = w / round(w / P); k = X % g; f = np.where((k < 1) & (X > 2), .68, np.where((k >= 1) & (k < 2) & (X > 2), 1.18, f))
        if h > P + 8: g = h / round(h / P); k = Y % g; f = np.where((k < 1) & (Y > 2), .68, np.where((k >= 1) & (k < 2) & (Y > 2), 1.18, f))
        if m > 11:
            r = ((e == 3) & ((X % 6 == 3) | (Y % 6 == 3))) if mark == 'plate' else (np.minimum(X, w - 1 - X) == 4) & (np.minimum(Y, h - 1 - Y) == 4) | (mark == 'tank') & (Y % 14 == 7) & (X % 8 == 4)
            f = np.where(r, 1.5 if mark == 'tank' else .6, f)
    elif mark == 'flat': pass
    else: rim(1.16, .8, m > 9)
    return Image.fromarray(np.dstack([np.clip(c * f[..., None], 0, 255), np.full((h, w), 255)]).astype('uint8'))


quads, images, current = [], {}, None  # (part, texels, colour, mark, upright, corners)


def quad(corners, colour, mark=None, upright=True, inside=None):
    """corners: texture's top left, bottom left, bottom right, top right. inside: a point behind it, turns it to face away from."""
    c = [V(*p) for p in corners]
    if inside is not None and np.dot(np.cross(c[1] - c[0], c[2] - c[1]), sum(c) / 4 - V(*inside)) < 0:
        c = [c[3], c[2], c[1], c[0]]
    w, h = np.linalg.norm(c[3] - c[0]), np.linalg.norm(c[1] - c[0])
    quads.append((current, (max(1, round(w * 16)), max(1, round(h * 16))), colour, mark, upright, c))


def block(a, b, colour, mark=None, faces="nsewud", turn=None, at=(0, 0, 0)):
    a, b = [min(p) for p in zip(a, b)], [max(p) for p in zip(a, b)]
    for f in faces:
        quad([p if turn is None else turn @ V(*p) + V(*at) for p in plant.FACES[f][3](a, b)], colour, mark, f in "nsew")


def cblock(c, s, colour, mark=None, faces="nsewud"):
    c, s = V(*c), V(*s) / 2
    block(c - s, c + s, colour, mark, faces)


def tube(p, q, r, colour, mark=None, n=12, r2=None, bands=(), caps=True, cap=None):
    """bands: (from, to, colour, mark) in shares of its length, drawn slightly proud"""
    p, q, r2 = V(*p), V(*q), r if r2 is None else r2
    turn, long = basis(q - p), np.linalg.norm(q - p)

    def ring(y, r):
        return [p + turn @ V(r * math.cos((i + .5) * 2 * math.pi / n), y, r * math.sin((i + .5) * 2 * math.pi / n)) for i in range(n)]

    def skin(a, b, ra, rb, colour, mark):
        lo, hi, middle = ring(a, ra), ring(b, rb), p + turn @ V(0, (a + b) / 2, 0)
        for i in range(n):
            j = (i + 1) % n
            quad((hi[j], lo[j], lo[i], hi[i]), colour, mark, inside=middle)

    skin(0, long, r, r2, colour, mark)
    for a, b, c, m in bands:
        skin(a * long, b * long, r + (r2 - r) * a + .05, r + (r2 - r) * b + .05, c, m)
    for y, radius in ((0, r), (long, r2)) if caps else ():
        edge, middle = ring(y, radius), p + turn @ V(0, y, 0)
        for i in range(0, n, 2):
            quad((edge[i], edge[i + 1], edge[(i + 2) % n], middle), cap or colour, "flat", False, p + turn @ V(0, long / 2, 0))


def hose(points, r, a, b, n=6, cuts=16):
    """Ribbed, along the curve of four points."""
    p = [V(*q) for q in points]

    def at(t):
        return (1 - t) ** 3 * p[0] + 3 * t * (1 - t) ** 2 * p[1] + 3 * t * t * (1 - t) * p[2] + t ** 3 * p[3]

    for i in range(cuts):
        tube(at(i / cuts), at((i + 1) / cuts), r if i % 2 else r * .84, a if i % 2 else b, None, n, caps=False)


def octagon(x0, x1, z0, z1, y0, y1, cut, colour, lean=0.0, top=True):
    """Plated block with cut corners whose top leans in."""
    def ring(d, y):
        a, b, e, f, c = x0 + d, x1 - d, z0 + d, z1 - d, cut
        return [(a + c, y, e), (b - c, y, e), (b, y, e + c), (b, y, f - c), (b - c, y, f), (a + c, y, f), (a, y, f - c), (a, y, e + c)]

    lo, hi, middle = ring(0, y0), ring(lean, y1), ((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2)
    for i in range(8):
        j = (i + 1) % 8
        quad((hi[j], lo[j], lo[i], hi[i]), colour, "plate", inside=middle)
    if top:
        a, b, e, f = x0 + lean, x1 - lean, z0 + lean, z1 - lean
        quad(((a, y1, e + cut), (a, y1, f - cut), (b, y1, f - cut), (b, y1, e + cut)), MAIN, "plate", False, middle)
        for edge, in_ in ((e, e + cut), (f, f - cut)):
            quad(((a + cut, y1, edge), (a, y1, in_), (b, y1, in_), (b - cut, y1, edge)), MAIN, "flat", False, middle)


def drum(x, y, z, r, h, colour):
    tube((x, y, z), (x, y + h, z), r, (92, 92, 92), "tank", 8, bands=((0, .06, FRAME, None), (.3, .42, colour, "zig"), (.62, .74, colour, "zig")))
    tube((x, y + h, z), (x, y + h + .25, z), r, (92, 92, 92), None, 8, r2=r * .55)


def socket(x, z):
    cblock((x, .27, z), (.08, .9, .9), RIM, "ring")


def bed():
    """Plates round a pad in hazard stripes, trenches either side; one picture."""
    w, long = 27, round(FRONT - BACK)
    z, x = np.mgrid[:long * 16, :w * 16]
    x, z = (x + .5) / 16 - w / 2, (z + .5) / 16 + BACK

    def tiles(colour, mark, size):
        out = np.zeros((long * 16, w * 16, 3))
        for v in range(0, long * 16, size):
            for u in range(0, w * 16, size):
                h_, w_ = min(size, long * 16 - v), min(size, w * 16 - u)
                out[v:v + h_, u:u + w_] = np.array(paint(w_, h_, colour, mark, False))[..., :3]
        return out

    out, pad = tiles(MAIN, "plate", 72), tiles((88, 88, 87), "cast", 64)
    ax, az = abs(x), abs(z)
    d = np.maximum(np.maximum(ax - 8, az - 11), (ax + az - 17.4) * .7071)
    out[d < 0] = pad[d < 0]
    border = (d > -.45) & (d < 0)
    out[border] = np.where((((x + z) // .55) % 2 == 0)[border][:, None], *STRIPES)
    out[(d > 0) & (d < .1)] = (50, 52, 54)
    for z0 in np.arange(-10, 9, 5):
        for x0 in (-10.3, 8.9):
            u, v = np.flatnonzero((x[0] > x0) & (x[0] < x0 + 1.4)), np.flatnonzero((z[:, 0] > z0 + .1) & (z[:, 0] < z0 + 4.9))
            out[np.ix_(v, u)] = np.array(paint(len(u), len(v), LIGHT, "louvre", False))[..., :3]
    key = "bed"
    images[key] = Image.fromarray(np.dstack([np.clip(out, 0, 255), np.full(out.shape[:2], 255)]).astype("uint8"))
    quads.append((current, images[key].size, key, None, False, [V(*p) for p in ((-13.5, 0, BACK), (-13.5, 0, FRONT), (13.5, 0, FRONT), (13.5, 0, BACK))]))


def base():
    block((-13.5, -BED, BACK), (13.5, 0, FRONT), DARKER, "plate", "nsew")
    bed()
    for s in (-1, 1):
        for x in (-.5, .5):  # carts' rails
            block((s * RAIL + x - .06, 0, BACK), (s * RAIL + x + .06, .09, FRONT), LIGHT, "flat", "ewus")
        x0, x1 = sorted((s * SIDE[0], s * SIDE[1]))
        octagon(x0, x1, SIDE_BACK, FRONT, -BED, .25, 2, DARKER)
        octagon(x0 + .1, x1 - .1, SIDE_BACK + .1, FRONT - .1, .25, SIDE_TOP, 2, MAIN, .25)
        # rail the towers travel on, sunk between two lips
        for x in (14.2, 16.75):
            block((s * x, SIDE_TOP, -12.9), (s * (x + .25), SIDE_TOP + .2, 11.9), DARKER, "plate", "nsewu")
        block((s * 14.45, SIDE_TOP, -12.9), (s * 16.75, SIDE_TOP + .04, 11.9), FRAME, "slots", "nsu")
        block((s * 15.35, SIDE_TOP + .04, -12.8), (s * 15.85, SIDE_TOP + .2, 11.8), LIGHT, "tube", "nsewu")
        tube((s * 17.5, SIDE_TOP + .15, -10.4), (s * 17.5, SIDE_TOP + .15, 9.6), .26, ORANGE, None, 8,
             bands=[(i / 7 + .05, i / 7 + .09, RIM, None) for i in range(7)])
        # vents, the pipes' sockets flush among them
        for z in range(-10, 11, 2):
            if z % 6 == 0:
                cblock((s * 18.26, .98, z), (.12, .9, .9), RIM, "ring")
            else:
                cblock((s * 18.26, .98, z), (.12, .86, 1.5), INK, "louvre")
        block((s * 13.42, 0, -12.4), (s * 13.52, SIDE_TOP - .3, 11.4), FRAME, "grid")


def store():
    """Workshop at the back: a roller door for each side's carts, racks of parts in an open bay between them."""
    back, front = STORE
    under, wall, z = ROOF - .45, front - .35, front - .35
    octagon(-14.5, 14.5, back, front, -BED, .65, 1, DARKER)
    block((-13.9, .65, back + .5), (13.9, under, front - 4.4), MAIN, "corrugated", "nsew")
    for s in (-1, 1):
        block((s * 8.6, 0, front - 4.4), (s * 13.9, under, wall), MAIN, "corrugated", "sew")
        block((s * 10.55, 0, z), (s * 12.65, 2.85, z + .12), (92, 92, 92), "louvre")
        for x in (8.5, 10.1, 12.7, 13.65):
            block((s * x, 0, z - .1), (s * (x + .4), under, z + .25), FRAME, "cast")
        block((s * 10.1, 2.85, z), (s * 13.1, 3.35, z + .33), YELLOW, "hazard")
        cblock((s * 11.6, 4.1, z + .15), (.9, .4, .3), FRAME)
        for at in (back + .6, front - 4, front - .7):
            block((s * 13.85, .5, at - .25), (s * 14.15, under, at + .25), FRAME, "cast")
        for at in (front - 5.7, front - 2.4):
            block((s * 13.85, 2.4, at - .9), (s * 14.02, 4, at + .9), INK, "louvre")
        cblock((s * 14.5, .2, front - 4), (.08, .8, .9), RIM, "ring")
    block((-14.2, under, back + .2), (14.2, ROOF, front - .05), DARKER, "slots")
    for x in (-8.4, -4.2, 0, 4.2, 8.4):
        block((x - .15, .65, z - 1.1), (x + .15, under, z - .8), ORANGE, "slots")
    block((-8.6, .65, front - 4.4), (8.6, .8, z - .3), FRAME, "plate", "nsewu")
    bay = z - 2.2
    for shelf in (.8, 2.95):
        if shelf > 2:
            block((-8.5, shelf - .15, front - 4.4), (8.5, shelf, z - .85), FRAME, "slots")
        for i, x in enumerate(np.arange(-7.5, 7.6, 2.1)):
            kind = (i + (shelf > 2) * 2) % 4
            if kind == 0:
                cblock((x, shelf + .75, bay), (1.6, 1.5, 1.6), BROWN, "cast", "nsewu")
            elif kind == 1:
                drum(x, shelf, bay, .72, 1.35, YELLOW if shelf < 2 else ORANGE)
            elif kind == 2:
                cblock((x, shelf + .5, bay), (1.7, 1, 1.7), TAN, "plate", "nsewu")
                cblock((x, shelf + 1.25, bay), (1.2, .5, 1.2), (92, 92, 92), "cast", "nsewu")
            else:
                tube((x - .75, shelf + .6, bay), (x + .75, shelf + .6, bay), .58, LIGHT, "ribs", 8, cap=FRAME)
    # roof: vent boxes, a fuel tank, exhausts and the pipes that join them
    r, m = ROOF, front - 4
    for x in (-10.6, 10.6):
        block((x - 2, r, m - 1.8), (x + 2, r + 1.2, m + 2.2), (92, 92, 92), "cast", "nsewu")
        block((x - 1.6, r + .2, m + 2.2), (x + 1.6, r + 1, m + 2.32), INK, "louvre")
        block((x - 1.6, r + 1.2, m - 1.4), (x + 1.6, r + 1.26, m + 1.8), LIGHT, "louvre", "nsewu")
    tube((-4.6, r + 1.55, m), (3.2, r + 1.55, m), 1.25, TAN, "tank", 12,
         bands=((0, .04, FRAME, None), (.3, .34, BROWN, None), (.66, .7, BROWN, None), (.96, 1, FRAME, None)))
    for x in (-3.2, 1.8):
        cblock((x, r + .35, m), (.8, .7, 2.4), FRAME, "cast", "nsew")
    for x, colour in ((5.2, YELLOW), (7, ORANGE)):
        tube((x, r, m - 1.4), (x, r + 3.4, m - 1.4), .55, (92, 92, 92), "plate", 8, cap=INK,
             bands=((0, .1, FRAME, None), (.62, .74, colour, "zig"), (.92, 1, BROWN, None)))
    hose(((3.2, r + 1.6, m), (4.6, r + 1.6, m), (5.2, r + 1.4, m + .2), (5.2, r, m + .4)), .32, LIGHT, FRAME)
    hose(((-4.6, r + 1.6, m), (-6.2, r + 1.6, m), (-7.2, r + .8, m), (-8.6, r + .7, m)), .32, LIGHT, FRAME)
    for y, colour in ((r + .3, ORANGE), (r + .8, LIGHT)):
        tube((-8.6, y, m + 1.8), (8.6, y, m + 1.8), .2, colour, None, 8, bands=[(q, q + .02, FRAME, None) for q in (.1, .3, .5, .7, .9)])


def tower():
    """Rides the side's rail; its fork holds the boom's hinge."""
    y = SIDE_TOP + .2
    block((14.5, y, -1.5), (16.7, y + .8, 1.5), FRAME, "cast", "nsew")
    block((14.44, y + .62, -1.56), (16.76, y + .85, 1.56), YELLOW, "zig")
    y += .85
    for y0, y1, w0, w1 in ((y, 4.9, 2.9, 2.5), (5.2, 7.1, 2.45, 2.2)):
        d0, d1 = 16.6, 16.6 - (w0 - w1) / 2
        lo = (14.6, -w0 / 2), (14.6, w0 / 2), (d0, w0 / 2), (d0, -w0 / 2)
        hi = (14.6, -w1 / 2), (14.6, w1 / 2), (d1, w1 / 2), (d1, -w1 / 2)
        for i in range(4):
            j = (i + 1) % 4
            quad(((hi[i][0], y1, hi[i][1]), (lo[i][0], y0, lo[i][1]), (lo[j][0], y0, lo[j][1]), (hi[j][0], y1, hi[j][1])), MAIN, "plate",
                 inside=(15.6, (y0 + y1) / 2, 0))
    block((14.5, 4.9, -1.36), (16.55, 5.2, 1.36), FRAME, "plate")
    block((16.3, 3.1, -.7), (16.62, 4.5, .7), INK, "louvre", "nseud")
    block((14.5, 7.1, -1.6), (16.5, 7.4, 1.6), FRAME, "plate")
    hx, hy = HINGE
    for d in (-1, 1):
        block((14.6, 7.4, d), (16.4, 10.4, d * 1.5), MAIN, "plate", "nsewu")
        tube((hx, hy, d * 1.5), (hx, hy, d * 1.7), .85, DARKER, None, 8, cap=RIM)
        tube((hx, hy, d * 1.7), (hx, hy, d * 1.8), .5, INK, None, 8, cap=INK)


def boom():
    """Half a bridge, about HINGE; its counterweight goes down through the tower's fork."""
    first = len(quads)
    block((.12, 8.95, -.72), (15.6, 9.33, .72), FRAME, "slots")
    block((.14, 9.33, -.6), (15.6, 10, .6), MAIN, "plate", "nsewu")
    block((6.5, 10, -.48), (15.6, 10.5, .48), DARKER, "plate", "nsewu")
    block((.1, 8.9, -.8), (.8, 10.08, .8), YELLOW, "hazard")
    tube((1.2, 10.16, 0), (6.3, 10.16, 0), .16, ORANGE, None, 8, bands=((.2, .28, RIM, None), (.7, .78, RIM, None)))
    block((15.6, 8.7, -.8), (17.6, 10.5, .8), FRAME, "cast")
    block((17.55, 9, -.5), (17.68, 10.2, .5), INK, "louvre")
    for *_, corners in quads[first:]:
        for c in corners:
            c -= V(*HINGE, 0)


def glow():
    for s in (-1, 1):
        cblock((s * 11.6, 4.05, STORE[1] - .03), (.7, .24, .05), (250, 180, 80), "glow")


def shared(name, tint):
    for colour, a, b, mark, faces in plant.parts[name]:
        block([v / 16 for v in a], [v / 16 for v in b], tint.get(colour, colour), mark, faces)


def main():
    global current
    for current, build in (("HallBase", lambda: (base(), store())), ("HallTower", tower), ("HallBoom", boom), ("HallGlow", glow)):
        build()
    for current in ("HallUpper", "HallFore", "Carriage", "Mast", "Ram", "Turret", "Hub", "Torch", "Grip", "Spray", "Trolley", "Magnet", "Cable", "Pad", "Post"):
        shared(current, CRANE)
    for current in ("Cart", "Wagon", "Bin", "Stock"):
        shared(current, CART)
    patches = {}
    for _, size, colour, mark, upright, _ in quads:
        if (size, colour, mark, upright) not in patches:
            patches[size, colour, mark, upright] = images[colour] if colour in images else paint(*size, colour, mark, upright)
    # shelves, tallest first; one texel of bleed round each patch
    width, x, y, shelf, places = 1024, 0, 0, 0, {}
    for key, patch in sorted(patches.items(), key=lambda p: (-p[1].height, -p[1].width, str(p[0]))):
        if x + patch.width + 2 > width:
            x, y, shelf = 0, y + shelf, 0
        shelf = max(shelf, patch.height + 2)
        places[key] = x + 1, y + 1, patch.width, patch.height
        x += patch.width + 2
    height = y + shelf
    sheet = Image.new("RGBA", (width, height))
    for key, patch in patches.items():
        u, v, w, h = places[key]
        sheet.paste(patch.resize((w + 2, h + 2), Image.NEAREST), (u - 1, v - 1))
        sheet.paste(patch, (u, v))
    lines, name = ["# tools/aircraft_hall_model.py"], None
    for n, (part, size, colour, mark, upright, c) in enumerate(quads):
        if part != name:
            lines.append(f"o {part}")
            name = part
        u, v, w, h = places[size, colour, mark, upright]
        for corner, (a, b) in zip(c, ((u, v), (u, v + h), (u + w, v + h), (u + w, v))):
            lines.append("v {:.4f} {:.4f} {:.4f}".format(*corner))
            lines.append(f"vt {a / width:.6f} {1 - b / height:.6f}")
        lines.append("vn {:.4f} {:.4f} {:.4f}".format(*unit(np.cross(c[2] - c[0], c[3] - c[1]))))
        lines.append("f " + " ".join(f"{4 * n + i}/{4 * n + i}/{n + 1}" for i in (1, 2, 3, 4)))
    (ASSETS / "models/machine/aircraft_hall.obj").write_text("\n".join(lines) + "\n")
    sheet.save(ASSETS / "textures/machine/aircraft_hall.png", optimize=True)
    print(len(quads), "faces,", len(patches), "patches,", width, "x", height)


if __name__ == "__main__":
    main()
