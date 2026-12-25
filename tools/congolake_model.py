#!/usr/bin/env python3
"""The Congo Lake's own mesh and sheet, on NTM's part names, pivots and outline: congolake_model.py [out dir]

Run before `hand_load.py congolake`. Sockets, held round and clips stay as they are."""
import sys
from pathlib import Path

import numpy as np

from hand_load import PACK
from ntm_mesh import BLACK, BLUED, PX, RUBBER, STEEL, WOOD, Part, Sheet, install, lit, pick, screw, smooth, wood

BORE, TUBE = 1.75, 1.21  # y of the barrel and of the magazine under it
PORT = (-0.86, 1.56, 0.04, 1.89)  # ejection port, left: z, y, z, y
JOINT, BUTT = 0.8, 4.04  # z where receiver, wood and pad meet
DARK = [(10, 10, 12), (16, 16, 18), (20, 20, 23), (28, 28, 32), (40, 40, 44)]


def near(a, b):
    return np.abs(a - b) < 0.5 / PX


def receiver(at, n):
    x, y, z = at.T
    side = np.abs(n[:, 0]) > 0.75
    level = lit(n)
    level[(np.abs(n[:, 1] - 0.45) < 0.12) & (z > -0.95) & (z < 0.5)] = 3.5  # worn edge
    level[near(z, -0.96) | near(z, 0.5)] = 0.5
    level[near(z, -0.96 + 1 / PX) | near(z, 0.5 + 1 / PX)] = 3
    inner = side & (z > -0.9) & (z < 0.44)
    level[inner & near(y, 1.4)], level[inner & near(y, 1.4 - 1 / PX)] = 0, 3
    left, right = side & (x < 0), side & (x > 0)
    panel = right & (z > -0.72) & (z < 0.1) & (y > 1.56) & (y < 1.76)
    level[panel] = 1
    text = panel & (np.abs(y - 1.66) < 0.05) & (z > -0.66) & (z < 0.04)
    level[text & (np.floor(z * PX).astype(int) % 2 == 0) & (np.floor(z * PX).astype(int) % 7 != 0)] = 4
    for sz, sy in ((-0.82, 1.06), (0.1, 1.06), (0.36, 1.56)):
        for face in (left, right):
            if face.any():
                c = np.argmin(np.where(face, np.hypot(z - sz, y - sy), 9))
                d = np.maximum(np.abs(z - z[c]), np.abs(y - y[c])) * PX
                level[face & (d < 1.4)] = 0.5
                level[face & (d < 0.5)] = 4
    out = pick(BLUED, level)
    z0, y0, z1, y1 = PORT
    rim = (x < 0) & (z > z0 - 0.06) & (z < z1 + 0.06) & (y > y0 - 0.06) & (y < y1 + 0.05)
    out[rim] = [*BLUED[0], 255]
    out[(x < 0) & (z > z0) & (z < z1) & (y > y0) & (y < y1)] = 0
    return out


def stock(at, n):
    z = at[:, 2]
    out = pick(WOOD, wood(at, n))
    out[near(z, BUTT - 1 / PX) | near(z, JOINT + 0.5 / PX)] = [*WOOD[0], 255]
    pad = z > BUTT - 0.5 / PX
    out[pad] = pick(RUBBER, np.where(np.floor(at[:, 1] * PX).astype(int) % 4 == 0, 0.5, lit(n)))[pad]
    return out


def ribs(img, d, side):
    for u in range(3, img.width - 3, 4):
        d.line([u, 0, u, img.height], fill=WOOD[0])
        d.line([u + 1, 0, u + 1, img.height], fill=WOOD[1])
        d.line([u + 2, 0, u + 2, img.height], fill=WOOD[3])


def parts(sheet):
    made = {name: Part(sheet) for name in ('gun', 'pomp', 'loop mesh', 'sight', 'guardouter', 'guardinner', 'bolt')}
    gun = made['gun']
    gun.tube(0, BORE, [(-4.21, 0.245), (-4.05, 0.245), (-4.05, 0.225), (-1.0, 0.225)], BLUED, bands=(-1.5,), caps=(0.17, False))
    gun.tube(0, TUBE, [(-4.12, 0.2), (-4.04, 0.25), (-3.72, 0.25), (-3.72, 0.215), (-1.0, 0.215)], BLUED, bands=(-3.94, -3.86))
    gun.slab([(-3.66, 0.97), (-3.48, 0.97), (-3.48, 1.98), (-3.66, 1.98)],
             0.262, 0.07, BLUED, lambda d, at, side: screw(d, at, -3.57, 1.48, STEEL))  # barrel band
    gun.loft([(z, top, low, w, (min(w, 0.25), 0.25), (0.13, 0.13)) for z, top, low, w in (
        (-1.12, 1.97, 0.99, 0.235), (-1.08, 2.005, 0.92, 0.27), (-0.98, 2.02, 0.875, 0.295), (-0.9, 2.02, 0.87, 0.3), (0.3, 2.02, 0.87, 0.3),
        (0.5, 2.018, 0.88, 0.298), (0.66, 2.005, 0.92, 0.287), (JOINT, 1.985, 0.975, 0.268))], receiver)
    gun.box([-0.262, PORT[1] - 0.02, PORT[0] - 0.02], [0.05, PORT[3] + 0.02, PORT[2] + 0.02], DARK, inside=True, faces='XyYzZ')
    gun.slab([(-1.44, 1.46), (-1.02, 1.46), (-1.02, 1.55), (-1.44, 1.55)], 0.1, 0.02, BLUED)
    top = [(0.7, 1.985), (JOINT, 1.968), (1.1, 1.88), (1.45, 1.73), (1.8, 1.6), (2.1, 1.555), (2.5, 1.59), (3.1, 1.62), (4.2, 1.64)]
    low = [(0.7, 0.96), (JOINT, 0.99), (1.05, 1.08), (1.28, 1.1), (1.55, 1.0), (1.85, 0.87), (2.15, 0.83), (2.6, 0.81), (4.2, 0.4)]
    wide = [(0.7, 0.262), (JOINT, 0.254), (1.2, 0.222), (1.7, 0.19), (2.3, 0.198), (3.4, 0.215), (4.2, 0.215)]
    rings = []
    for z in (0.74, JOINT, 0.95, 1.1, 1.25, 1.4, 1.55, 1.7, 1.86, 2.05, 2.3, 2.65, 3.1, 3.7, 4.1, 4.17, 4.2):
        cut = {4.17: 0.015, 4.2: 0.05}.get(z, 0)
        t, b, w = smooth(top, z) - cut, smooth(low, z) + cut, smooth(wide, z) - cut
        oval, flat = np.clip((z - JOINT) / 0.75, 0, 1), np.clip((z - 2.05) / 0.6, 0, 1)
        over = np.array([min(w, 0.25), 0.25]) * (1 - oval) + np.array([w * 0.92, (t - b) * 0.36]) * oval
        under = np.array([0.13, 0.13]) * (1 - oval) + np.array([w * 0.92, (t - b) * 0.36]) * oval
        rings.append((z, t, b, w, over, under * (1 - flat) + np.array([w * 0.8, 0.2]) * flat))
    gun.loft(rings, stock)
    spine = [(z, smooth(top, z) + up, smooth(top, z) - 0.05, w, (0.02, 0.015), (0.01, 0.01)) for z, up, w in (
        (0.7, 0.02, 0.1), (JOINT, 0.02, 0.1), (0.95, 0.018, 0.092), (1.1, 0.018, 0.085), (1.25, 0.018, 0.08), (1.4, 0.016, 0.07), (1.46, 0.008, 0.045))]
    strap = [(z, smooth(low, z) + 0.05, smooth(low, z) - down, w, (0.01, 0.01), (0.02, 0.015)) for z, down, w in (
        (0.7, 0.02, 0.13), (JOINT, 0.02, 0.13), (0.95, 0.018, 0.125), (1.1, 0.018, 0.115), (1.25, 0.018, 0.105), (1.4, 0.016, 0.08), (1.46, 0.008, 0.05))]
    for tang, screw_at in ((spine, 1.28), (strap, 1.36)):
        gun.loft(tang, lambda at, n: pick(BLUED, np.where(np.hypot(at[:, 0], at[:, 2] - screw_at) < 0.04, 4, np.where(
            np.hypot(at[:, 0], at[:, 2] - screw_at) < 0.075, 0.5, lit(n)))), corner=1)
    for outline in ([(0.55, 0.92), (0.66, 0.9), (0.82, 0.72), (0.78, 0.68)], [(0.78, 0.68), (0.82, 0.72), (1.2, 0.72), (1.24, 0.68)],
                    [(1.24, 0.68), (1.2, 0.72), (1.31, 0.95), (1.27, 1.32), (1.32, 1.3), (1.37, 0.94)]):
        gun.slab(outline, 0.07, 0.006, STEEL)  # trigger guard
    gun.slab([(0.96, 1.3), (1.04, 1.3), (1.05, 1.0), (1.0, 0.85), (0.94, 0.83), (0.97, 1.0)], 0.035, 0.008, STEEL)
    gun.slab([(-4.02, 1.96), (-3.78, 1.96), (-3.84, 2.05), (-3.88, 2.14), (-3.95, 2.14), (-3.96, 2.05)], 0.045, 0.012, STEEL)  # front sight
    gun.slab([(-3.46, 1.94), (-2.16, 1.94), (-2.22, 2.05), (-3.4, 2.05)], 0.16, 0.03, BLUED)  # the ladder's base, ears about its hinge
    for s in (-1, 1):
        gun.slab([(-2.5, 2.03), (-2.24, 2.03), (-2.28, 2.13), (-2.35, 2.17), (-2.42, 2.13)], 0.018, 0.006, BLUED, x=s * 0.148)
    for s in (-1, 1):  # matted strip along the top
        gun.box([s * 0.09 - 0.012, 2.02, -0.9], [s * 0.09 + 0.012, 2.035, 0.44], BLACK)

    forend = made['pomp']
    forend.tube(0, TUBE, [(-3.35, 0.27), (-3.31, 0.3), (-3.24, 0.3), (-3.2, 0.275), (-2.26, 0.275), (-2.22, 0.3), (-2.14, 0.3), (-2.1, 0.27)],
                WOOD, paint=ribs)
    for s in (-1, 1):  # action bars into the receiver
        forend.box([s * 0.232 - 0.012, 1.26, -2.14], [s * 0.232 + 0.012, 1.36, -0.95], STEEL)

    ring = made['loop mesh']  # hangs from its pin
    c, turn = np.array([-0.17, 0.0]), [np.pi / 8 + k * np.pi / 4 for k in range(9)]
    for a, b in zip(turn, turn[1:]):
        q = [(r * np.cos(t), c[0] + r * np.sin(t)) for r, t in ((0.21, a), (0.21, b), (0.155, b), (0.155, a))]
        ring.slab(q, 0.03, 0.008, STEEL, x=-0.01)
    ring.box([-0.045, -0.04, -0.05], [0.06, 0.04, 0.05], STEEL)

    leaf = made['sight']  # range ladder, folded forward
    for s in (-1, 1):
        leaf.box([s * 0.105 - 0.022, 2.06, -3.4], [s * 0.105 + 0.022, 2.115, -2.32], STEEL)
    for k in range(7):
        leaf.box([-0.083, 2.064, -3.4 + k * 0.165], [0.083, 2.108, -3.36 + k * 0.165], STEEL)
    leaf.box([-0.138, 2.054, -2.74], [0.138, 2.13, -2.66], BLUED)  # slider

    made['guardouter'].box([-0.2, 0.845, -0.9], [0.2, 0.872, 0.07], BLACK)
    made['guardinner'].box([-0.15, 0.83, -0.84], [0.15, 0.847, 0.02], STEEL)
    made['bolt'].box([-0.24, 1.57, -0.85], [0.0, 1.875, 0.03], STEEL)
    made['bolt'].box([-0.262, 1.68, -0.8], [-0.24, 1.78, -0.64], BLACK)  # extractor
    return made


def build(out):
    sheet = Sheet()
    made = parts(sheet)
    install(out, 'gun_congolake', sheet, made)


if __name__ == '__main__':
    build(Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else PACK)
