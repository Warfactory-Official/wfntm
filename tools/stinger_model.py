#!/usr/bin/env python3
"""The Stinger's own model on NTM's nodes: a launch tube open to the missile, gripstock with a pistol grip where the trigger hand is,
battery unit, shoulder pad, a cage antenna of real bars and clamped arms for the sight (NTM's were two flat triangles).

stinger_model.py [OUT PACK]; then `hand_load.py stinger`. Model units 0.1 m, x right, y up, +z back.
"""
import sys
from pathlib import Path

import numpy as np

from ntm_mesh import PACK, PX, RUBBER, BLACK, STEEL, Part, Sheet, install, screw, tones

OLIVE, DARKER, YELLOW = tones((72, 98, 56), 15), tones((58, 78, 46), 13), (214, 170, 48)
TUBE = 3.5  # the tube's axis; the missile's too
FRONT, REAR = -10.38, 6.4


def down(turned=0.0):
    """Along z -> along -y, then tipped about x by `turned` degrees."""
    c, s = np.cos(np.radians(turned)), np.sin(np.radians(turned))
    return np.array([[1, 0, 0], [0, c, -s], [0, s, c]]) @ np.array([[1, 0, 0], [0, 0, -1], [0, 1, 0]])


def bars(part, a, b, size, tone):
    lo, hi = np.minimum(a, b) - size, np.maximum(a, b) + size
    part.box(lo, hi, tone)


def tube(gun):
    def bands(img, d, side):
        for z in (-9.0, -2.3, 4.6):  # live round: yellow bands
            u = round((z - FRONT) * PX)
            d.rectangle([u, 0, u + 5, img.height], fill=YELLOW)
        u, top = round((-1.2 - FRONT) * PX), 9 * side  # stencilled lines on the left side
        for row, words in enumerate(((9, 5, 12), (6, 14), (11, 4, 7))):
            x = u
            for w in words:
                d.rectangle([x, top + 2 + row * 4, x + w, top + 3 + row * 4], fill=(206, 206, 188))
                x += w + 3
    ring = lambda z, w, r: [(z, 0.62), (z, r), (z + w, r), (z + w, 0.62)]  # noqa: E731
    gun.tube(0, TUBE, [(FRONT, 0.5), (FRONT, 0.72), (-10.3, 0.77), (-9.78, 0.77), (-9.7, 0.62), *ring(-7.95, 0.4, 0.72), *ring(-6.25, 0.4, 0.72), *ring(-3.1, 0.18, 0.68),
                       *ring(0.35, 0.18, 0.68), *ring(3.6, 0.18, 0.68), (5.1, 0.62), (5.2, 0.72), (5.85, 0.72), (6.3, 0.86), (REAR, 0.86)],
             OLIVE, sides=16, bands=(-9.78, 5.2), caps=(False, 0.55), paint=bands)
    i, img, d = gun.sheet.tile(40, 12)  # the bore, seen from the front
    d.rectangle([0, 0, 40, 12], fill=(30, 32, 28))
    d.rectangle([0, 0, 6, 12], fill=(52, 56, 46))
    turn = np.linspace(0, 2 * np.pi, 17)
    for a, b in zip(turn, turn[1:]):
        m = (a + b) / 2
        p = [(0.5 * np.cos(t), TUBE + 0.5 * np.sin(t), z) for z, t in ((FRONT, a), (-6.0, a), (-6.0, b), (FRONT, b))]
        gun.face(p, [(0, 0), (40, 0), (40, 12), (0, 12)], i, (-np.cos(m), -np.sin(m), 0))
    gun.disc(0, TUBE, -6.0, 0.5, BLACK, -1, 16)


def gripstock(gun):
    def plate(d, at, side):
        for z, y in ((-6.05, 2.75), (-6.05, 2.2), (-3.75, 2.2), (-1.35, 2.72), (-3.3, 2.78)):
            screw(d, at, z, y, DARKER)
        a, b = at(-5.7, 2.68), at(-4.2, 2.28)
        d.rectangle([*a, *b], fill=DARKER[1], outline=DARKER[0])
        for row in range(2):
            d.line([a[0] + 3, a[1] + 2 + row * 3, a[0] + (22, 15)[row], a[1] + 2 + row * 3], fill=(206, 206, 188))
        a = at(-2.9, 2.75)
        d.rectangle([a[0], a[1], a[0] + 5, a[1] + 5], fill=(150, 40, 34), outline=DARKER[0])  # safety and actuator
    gun.slab([(-6.35, 3.0), (-1.0, 3.0), (-0.95, 2.6), (-1.25, 2.42), (-2.7, 2.42), (-3.2, 1.98), (-6.0, 1.98), (-6.35, 2.3)], 0.42, 0.09, OLIVE, plate)
    gun.slab([(-6.0, 3.05), (-1.3, 3.05), (-1.3, 2.9), (-6.0, 2.9)], 0.5, 0.05, DARKER)  # saddle under the tube
    # pistol grip, raked back, rubber with a steel butt
    gun.slab([(-1.28, 2.5), (-0.55, 2.5), (-0.5, 2.2), (-0.2, 1.1), (-0.27, 0.98), (-0.83, 0.98), (-0.92, 1.1), (-1.15, 2.1)], 0.23, 0.08, RUBBER,
             lambda d, at, side: [d.line([*at(-1.05 + 0.055 * k, 2.05 - 0.2 * k), *at(-0.55 + 0.055 * k, 2.05 - 0.2 * k)], fill=RUBBER[0]) for k in range(5)])
    for a, b in (((-2.3, 2.45), (-2.2, 1.95)), ((-2.2, 1.95), (-1.1, 1.86)), ((-2.3, 2.45), (-2.3, 2.45))):  # guard
        if a != b:
            n = np.array([b[1] - a[1], a[0] - b[0]]) / np.hypot(b[0] - a[0], b[1] - a[1]) * 0.05
            gun.slab([(a[0] - n[0], a[1] - n[1]), (b[0] - n[0], b[1] - n[1]), (b[0] + n[0], b[1] + n[1]), (a[0] + n[0], a[1] + n[1])], 0.11, 0.02, BLACK)
    gun.slab([(-1.85, 2.48), (-1.68, 2.48), (-1.66, 2.25), (-1.74, 2.05), (-1.82, 2.03), (-1.78, 2.25)], 0.06, 0.015, STEEL)
    # battery and coolant unit, screwed in from below
    start = len(gun.faces)
    gun.tube(0, 0, [(0, 0.3), (0.12, 0.34), (0.3, 0.34), (0.34, 0.28), (1.0, 0.28), (1.06, 0.33), (1.22, 0.33), (1.3, 0.24)], BLACK, bands=(0.5, 0.75))
    gun.move(start, down(12), (0, 2.02, -5.5))
    # shoulder pad on its bracket, and where the sling clips on
    gun.slab([(0.55, 3.0), (1.45, 3.0), (1.35, 2.7), (0.65, 2.7)], 0.2, 0.04, DARKER)
    gun.slab([(0.2, 2.74), (1.8, 2.74), (1.95, 2.35), (1.75, 2.3), (1.4, 2.5), (0.6, 2.5), (0.25, 2.3), (0.05, 2.35)], 0.5, 0.1, RUBBER)
    for z in (-6.95, 4.1):
        gun.box([-0.08, 2.72, z - 0.05], [0.08, 2.92, z + 0.05], STEEL)
        gun.box([-0.2, 2.64, z - 0.05], [0.2, 2.74, z + 0.05], STEEL)


def cage(gun):
    """The friend-or-foe antenna: two barred leaves and a front one on a hinged tray."""
    t = 0.045
    gun.box([-0.74, 4.12, -9.5], [0.74, 4.24, -6.75], DARKER)
    for z in (-9.1, -7.15):
        gun.slab([(z - 0.16, 4.0), (z + 0.16, 4.0), (z + 0.12, 4.15), (z - 0.12, 4.15)], 0.3, 0.04, DARKER)
    for s in (-1, 1):
        x = s * 0.72
        top = lambda z: 5.4 if z > -8.7 else 5.4 - (-8.7 - z) * 0.75  # noqa: E731  sloped to the front
        zs = np.linspace(-9.42, -6.83, 9)
        for z in zs:
            w = 0.07 if z in (zs[0], zs[-1]) else t
            gun.box([x - 0.04, 4.22, z - w / 2], [x + 0.04, top(z) + 0.02, z + w / 2], OLIVE)
        gun.box([x - 0.05, 5.36, -8.72], [x + 0.05, 5.46, -6.79], OLIVE)
        gun.slab([(-9.47, 4.81), (-8.68, 5.4), (-8.68, 5.47), (-9.47, 4.89)], 0.05, 0.01, OLIVE, x=x)
        gun.box([x - 0.045, 4.76, -9.44], [x + 0.045, 4.84, -6.81], OLIVE)
    for x in np.linspace(-0.54, 0.54, 5):
        gun.box([x - t / 2, 4.22, -9.45], [x + t / 2, 4.86, -9.39], OLIVE)
    gun.box([-0.76, 4.82, -9.46], [0.76, 4.9, -9.38], OLIVE)
    gun.box([-0.76, 5.37, -6.87], [0.76, 5.46, -6.79], OLIVE)


def sight(gun):
    """Two arms from clamps round the tube to the rail the scope sits on."""
    for z in (-7.75, -6.05):
        gun.slab([(z - 0.2, 3.3), (z + 0.2, 3.3), (z + 0.2, 3.82), (z - 0.2, 3.82)], 0.09, 0.03, DARKER, x=-0.74)
        gun.box([-1.42, 3.56, z - 0.12], [-0.7, 3.72, z + 0.12], DARKER)
        gun.box([-0.88, 3.52, z - 0.07], [-0.83, 3.76, z + 0.07], STEEL)  # the hinge pin it folds on
    gun.box([-1.56, 3.68, -8.1], [-1.24, 3.82, -5.7], DARKER)
    for z in (-7.9, -7.35, -6.45, -5.9):
        gun.box([-1.6, 3.7, z - 0.05], [-1.2, 3.79, z + 0.05], STEEL)


def build(out):
    sheet = Sheet(512)
    gun = Part(sheet)
    for part in (tube, gripstock, cage, sight):
        part(gun)
    install(out, 'gun_stinger', sheet, {'stinger': gun})


if __name__ == '__main__':
    build(Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else PACK)
