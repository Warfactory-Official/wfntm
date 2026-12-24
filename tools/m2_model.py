#!/usr/bin/env python3
"""The M2's own mesh and sheets, on NTM's outline, with parts that move: m2_model.py [out dir]"""
import json
import sys
from pathlib import Path

import numpy as np
from PIL import Image

from hand_load import PACK, turn_z
from ntm_mesh import BLACK, BLUED, PX, STEEL, WOOD, Part, Sheet, install, lit, pick, separate, tones

BORE = 1.66
HINGE = [0, 1.96, 0.08]
SIGHT, FRONT, LEAF = 2.235, -0.13, 1.96  # y of the line, z of blade and peep
OLIVE, BRASS, COPPER = tones((82, 90, 62), 14), tones((206, 156, 58), 24), tones((168, 98, 52), 18)
SLOT = (0.03, 1.55, 0.77, 1.83)  # belt's way in, left: z, y, z, y
CHUTE = (0.2, 1.58, 0.6, 1.76)  # links' way out, right
TRACK = (1.2, 1.6, 2.44, 1.7)  # charging handle's slot, right
TURN_X = [[0, 0, 1], [0, 1, 0], [-1, 0, 0]]  # +z -> +x
TURN_Y = [[1, 0, 0], [0, 0, 1], [0, -1, 0]]  # +z -> +y
CAN = [-0.8, 0.94, 0.4]  # centre
METRES = 0.09375 * 2.160994057266343  # a unit, at the gun's drawn size
PITCH = 0.135
GUIDES = [[-0.34, 1.66, 0.4], [-0.6, 1.6, 0.4]]
YELLOW = tones((196, 160, 52), 14)


def rivets(level, at, face, places):
    y, z = at[:, 1], at[:, 2]
    for sz, sy in places:
        if face.any():
            c = np.argmin(np.where(face, np.hypot(z - sz, y - sy), 9))
            d = np.maximum(np.abs(z - z[c]), np.abs(y - y[c])) * PX
            level[face & (d < 0.5)] = 4
            level[face & (np.abs(z - z[c]) * PX < 0.5) & (np.abs(y - y[c] + 1 / PX) * PX < 0.5)] = 0.5


def inside(at, box, grow=0.0):
    z0, y0, z1, y1 = box
    return (at[:, 2] > z0 - grow) & (at[:, 2] < z1 + grow) & (at[:, 1] > y0 - grow) & (at[:, 1] < y1 + grow)


def line(v, at):
    return np.abs(v - at) < 0.5 / PX


def receiver(at, n):
    x, y, z = at.T
    side = np.abs(n[:, 0]) > 0.75
    level = lit(n)
    level[(np.abs(n[:, 1] - 0.5) < 0.3)] = 3.2
    level[line(z, -0.04) | line(z, 2.6)] = 0.5
    flat = side & (z > 0.9) & (z < 2.56)
    level[side & line(y, 1.42) & (z < 2.56)], level[side & line(y, 1.37) & (z < 2.56)] = 0.3, 3
    level[flat & line(z, 0.92)], level[flat & line(z, 0.97)] = 0.5, 3
    for s in (x < 0, x > 0):
        rivets(level, at, side & s, [(z0, 1.34) for z0 in np.arange(0.1, 2.6, 0.3)] + [(z0, 1.9) for z0 in (1.05, 1.35, 1.65, 1.95, 2.25, 2.5)])
    plate = side & (x < 0) & inside(at, (1.25, 1.52, 2.1, 1.78))
    level[plate] = 1.2
    level[plate & (line(y, 1.76) | line(z, 1.27))] = 0.3
    word = plate & (np.abs(y - 1.65) < 0.06) & (z > 1.36) & (z < 2.0)
    level[word & (np.floor(z * PX).astype(int) % 2 == 0) & (np.floor(z * PX).astype(int) % 7 != 0)] = 4
    out = pick(BLUED, level)
    for wall, hole in ((x < -0.2, SLOT), (x > 0.2, CHUTE)):
        out[wall & inside(at, hole, 0.05)] = [*BLUED[0], 255]
        out[wall & inside(at, hole)] = 0
    right = side & (x > 0)
    out[right & inside(at, TRACK, 0.05)] = [*BLUED[0], 255]
    out[right & inside(at, TRACK)] = 0
    out[(n[:, 1] > 0.7) & (np.abs(x) < 0.215) & (z > 0.1) & (z < 1.56)] = 0  # under the cover
    return out


def plain(tone, down=0.0):
    return lambda at, n: pick(tone, lit(n) - down)


def cover(at, n):
    x, y, z = at.T
    level = lit(n)
    top = n[:, 1] > 0.8
    level[top & (np.abs(np.abs(x) - 0.13) < 0.02) & (z > 0.25) & (z < 1.3)] = 0.8
    level[top & (np.abs(np.abs(x) - 0.13 + 1 / PX) < 0.02) & (z > 0.25) & (z < 1.3)] = 3.6
    level[line(z, 0.2) | line(z, 1.36)] = 0.6
    level[line(z, 0.25) | line(z, 1.41)] = 3.4
    for sx in (-0.18, 0.18):
        for sz in (0.14, 1.5):
            level[top & (np.hypot(x - sx, z - sz) < 0.035)] = 4
    return pick(STEEL, level)


def shroud(part, z0, z1, r, columns=6, around=8, depth=0.036):
    """Cooling jacket: staggered holes cut through a wall with depth, over a dark core that closes it."""
    fine, step, turn = 1.6 * PX, (z1 - z0) / columns, 2 * np.pi / around
    hole, span = 0.34 * step, 2 * np.pi + turn / 2  # unrolled from half a cell before the top
    half = hole / r  # as an angle
    i, img, _ = part.sheet.tile((z1 - z0) * fine, span * r * fine)
    w, h = img.size
    u, v = np.meshgrid((np.arange(w) + 0.5) / fine, (np.arange(h) + 0.5) / h * span - turn / 2)  # v: from the top, to the right
    level = 2.0 + 0.9 * np.cos(v) + 0.5 * (np.cos(v) > 0.93)
    level -= 0.9 * np.exp(-u / 0.05) + 0.9 * np.exp(-(z1 - z0 - u) / 0.05)  # under the collars
    for c in range(columns):
        for k in range(around):
            dv = (v - (k + 0.5 * (c % 2)) * turn + np.pi) % (2 * np.pi) - np.pi
            du = u - (c + 0.5) * step
            d = np.hypot(du, dv * r) - hole
            below = np.where(np.sin(v) >= 0, dv, -dv) * r > 0.55 * hole
            level[(d > -0.02) & (d < 0.8 / fine) & below & (np.abs(np.sin(v)) > 0.3)] += 1.0
    out = pick(BLUED, (np.round(np.clip(level, 0.2, 3.9) * 2) / 2).ravel())
    img.paste(Image.fromarray(np.asarray(out, np.uint8).reshape(h, w, 4)))
    j, dark, d = part.sheet.tile(4, 4)
    for row, tone in enumerate(((22, 22, 25), (34, 34, 38), (52, 53, 58), (84, 86, 92))):
        d.line([0, row, 4, row], fill=tone)

    def at(z, a, radius):
        return (radius * np.sin(a), BORE + radius * np.cos(a), z)

    ring = np.linspace(0, 2 * np.pi, 9)[:8] + np.pi / 8
    for c in range(columns):
        for k in range(around):
            zc, ac = z0 + (c + 0.5) * step, (k + 0.5 * (c % 2)) * turn
            cut = [(np.cos(t), np.sin(t)) for t in ring]  # (z, angle) of the hole's corners
            inner = [(zc + a * hole, ac + b * half) for a, b in cut]
            frame = [(zc + a * step / 2, ac + b * turn / 2) for a, b in ((1, 1), (0, 1), (-1, 1), (-1, 0), (-1, -1), (0, -1), (1, -1), (1, 0))]
            faces = []
            for m in range(8):  # corner m of the hole looks at frame points m-1 and m
                faces.append((inner[m], frame[m - 1], frame[m]))
                faces.append((inner[m], frame[m], inner[(m + 1) % 8]))
            for tri in faces:
                part.face([at(z, a, r) for z, a in tri], [((z - z0) * fine, (a + turn / 2) / span * h) for z, a in tri], i,
                          at(0, np.mean([a for _, a in tri]), 1) - np.array([0, BORE, 0]), [at(0, a, 1) - np.array([0, BORE, 0]) for _, a in tri])
            for m in range(8):
                a, b = inner[m], inner[(m + 1) % 8]
                q = [at(*a, r), at(*b, r), at(*b, r - depth), at(*a, r - depth)]
                facing = np.array(at(zc, ac, r - depth / 2)) - np.mean(q, 0)
                row = 0 if facing[1] < -0.02 else 3 if facing[1] > 0.02 else 1
                part.face(q, [(1, row + 0.2), (3, row + 0.2), (3, row + 0.8), (1, row + 0.8)], j, facing)
    core = tones((30, 30, 34), 9)
    part.tube(0, BORE, [(z0, r - depth + 0.003), (z1, r - depth + 0.003)], core, sides=16, caps=(False, False))


def ring(part, y, z0, z1, outer, inner, tone, sides=12):
    """A round eye along z."""
    i, _, d = part.sheet.tile(4, 5)
    for row in range(5):
        d.line([0, row, 4, row], fill=tone[row])
    turns = np.linspace(0, 2 * np.pi, sides + 1) + np.pi / sides
    at = lambda a, radius, z: (radius * np.cos(a), y + radius * np.sin(a), z)  # noqa: E731
    for a, b in zip(turns, turns[1:]):
        m = np.array([np.cos((a + b) / 2), np.sin((a + b) / 2), 0])
        lit_row = 3 if m[1] > 0.6 else 2 if m[1] > -0.5 else 1
        for radius, way, row in ((outer, 1, lit_row), (inner, -1, 0 if m[1] > 0 else 2)):
            part.face([at(a, radius, z0), at(b, radius, z0), at(b, radius, z1), at(a, radius, z1)],
                      [(1, row + 0.2), (3, row + 0.2), (3, row + 0.8), (1, row + 0.8)], i, m * way)
        for z, out in ((z0, -1), (z1, 1)):
            part.face([at(a, outer, z), at(b, outer, z), at(b, inner, z), at(a, inner, z)],
                      [(1, lit_row + 0.2), (3, lit_row + 0.2), (3, lit_row + 0.8), (1, lit_row + 0.8)], i, (0, 0, out))


def knob(part, x0, x1, y, z, r):
    """Knurled, along x."""
    def knurl(img, d, side):
        for k in range(0, img.height, 2):
            d.line([1, k, img.width - 2, k], fill=BLACK[4])
    at = len(part.faces)
    part.tube(0, 0, [(x0, r * 0.85), (x0 + 0.012, r), (x1 - 0.012, r), (x1, r * 0.85)], BLACK, sides=10, paint=knurl)
    part.move(at, TURN_X, (0, y, z))


def sights(part):
    # front: blade on a ramp, inside a hood
    part.slab([(FRONT - 0.1, 1.94), (FRONT + 0.06, 1.94), (FRONT + 0.05, 2.02), (FRONT + 0.035, 2.13), (FRONT - 0.035, 2.13), (FRONT - 0.08, 2.0)], 0.055, 0.014, BLUED)
    part.slab([(FRONT - 0.03, 2.1), (FRONT + 0.03, 2.1), (FRONT + 0.012, SIGHT + 0.004), (FRONT - 0.016, SIGHT + 0.004)], 0.013, 0.003, STEEL)
    ring(part, SIGHT, FRONT - 0.05, FRONT + 0.05, 0.135, 0.112, BLUED)
    # rear: bed, leaf standing in its ears, peep on a slide, elevation screw and windage knob
    part.slab([(1.7, 1.95), (2.26, 1.95), (2.24, 2.0), (2.14, 2.045), (1.82, 2.045), (1.72, 2.0)], 0.17, 0.02, BLUED)
    for s in (-1, 1):
        part.slab([(LEAF - 0.075, 2.03), (LEAF + 0.075, 2.03), (LEAF + 0.05, 2.12), (LEAF, 2.145), (LEAF - 0.05, 2.12)], 0.014, 0.004, BLUED, x=s * 0.156)
        part.slab([(LEAF - 0.02, 2.035), (LEAF + 0.02, 2.035), (LEAF + 0.02, 2.46), (LEAF - 0.02, 2.46)], 0.018, 0.004, STEEL, x=s * 0.118)
        for k in range(8):  # range marks
            part.box([s * 0.118 - (0.014 if k % 2 else 0.018), 2.16 + k * 0.034, LEAF + 0.019], [s * 0.118 + 0.006, 2.168 + k * 0.034, LEAF + 0.0215], [YELLOW[4]] * 5, faces='Z')
    part.box([-0.1, 2.04, LEAF - 0.018], [0.1, 2.075, LEAF + 0.018], STEEL)
    part.box([-0.14, 2.445, LEAF - 0.024], [0.14, 2.48, LEAF + 0.024], STEEL)
    ring(part, SIGHT, LEAF - 0.014, LEAF + 0.014, 0.088, 0.058, BLUED)
    for s in (-1, 1):
        part.box([s * 0.112 - 0.034, SIGHT - 0.022, LEAF - 0.026], [s * 0.112 + 0.034, SIGHT + 0.022, LEAF + 0.026], BLUED)
    at = len(part.faces)
    part.tube(0, 0, [(SIGHT + 0.08, 0.011), (2.45, 0.011)], STEEL, sides=6, caps=(False, False))
    part.tube(0, 0, [(2.48, 0.036), (2.49, 0.042), (2.525, 0.042), (2.535, 0.034)], BLACK, sides=10)
    part.move(at, TURN_Y, (0, 0, LEAF))
    knob(part, 0.17, 0.25, 2.085, LEAF, 0.052)
    part.box([-0.12, 1.99, 2.238], [0.12, 2.0, 2.262], STEEL)


def slits(img, d, side):
    for k in range(0, 12, 3):
        d.rectangle([2, k * side, img.width - 3, k * side], fill=BLACK[0])


def turned_wood(img, d, side):
    for u in (3, img.width - 5):
        d.line([u, 0, u, img.height], fill=WOOD[0])
        d.line([u + 1, 0, u + 1, img.height], fill=WOOD[3])


def grip(part, x, z, low, high):
    """Upright wooden spade grip between two steel arms off the back plate."""
    at = len(part.faces)
    part.tube(0, 0, [(low, 0.075), (low + 0.06, 0.09), (high - 0.06, 0.09), (high, 0.075)], WOOD, paint=turned_wood)
    part.move(at, TURN_Y, (x, 0, z))
    for y in (low, high):
        for a, b, thick in (((x * 0.42, 2.66), (x * 0.8, 2.78), 0.03), ((x * 0.8, 2.78), (x, z), 0.026)):
            run = np.array([b[0] - a[0], b[1] - a[1]])
            long = np.linalg.norm(run)
            c, s = run[1] / long, run[0] / long
            at = len(part.faces)
            part.box([-0.065, -thick, -0.02], [0.065, thick, long + 0.05], BLUED)
            part.move(at, [[c, 0, s], [0, 1, 0], [-s, 0, c]], (a[0], y, a[1]))


def parts(sheet):
    made = {name: Part(sheet) for name in ('gun', 'barrel', 'cover', 'bolt', 'handle', 'butterfly', 'tray')}
    gun, barrel = made['gun'], made['barrel']
    corner, foot = (0.05, 0.05), (0.04, 0.04)
    gun.loft([(z, top, low, w, corner, foot) for z, top, low, w in (
        (-0.1, 1.94, 1.36, 0.26), (-0.05, 1.97, 1.31, 0.29), (0.1, 1.97, 1.3, 0.29), (2.58, 1.97, 1.3, 0.29), (2.62, 1.99, 1.27, 0.31), (2.7, 1.99, 1.27, 0.31))],
        receiver, corner=2)
    dark = [(12, 12, 14), (18, 18, 20), (24, 24, 27), (32, 32, 36), (46, 46, 50)]
    gun.box([-0.27, 1.36, 0.0], [0.27, 1.95, 2.56], dark, inside=True, faces='xXyzZ')
    for box in ([-0.3, 1.3, -0.14, 0.3, 1.52, 0.02],):  # trunnion block
        gun.loft([(z, top, 1.3, w, (0.12, 0.1), (0.06, 0.06)) for z, top, w in ((-0.2, 1.92, 0.24), (-0.16, 1.96, 0.28), (-0.06, 1.97, 0.295))], plain(BLUED), corner=2)
    gun.tube(0, BORE, [(-1.38, 0.18), (-1.34, 0.225), (-1.24, 0.235), (-1.2, 0.235), (-1.2, 0.2)], BLUED, sides=16, caps=(0.16, False))
    shroud(gun, -1.2, -0.28, 0.215)
    gun.tube(0, BORE, [(-0.28, 0.2), (-0.28, 0.235), (-0.18, 0.235)], BLUED, sides=16, caps=(False, False))
    gun.tube(0, BORE, [(2.7, 0.13), (2.86, 0.13), (2.9, 0.1)], BLACK, caps=(False, True))  # buffer
    for s in (-1, 1):
        grip(gun, s * 0.33, 2.98, 1.34, 1.94)
        gun.box([s * 0.15 - 0.03, 1.94, -0.06], [s * 0.15 + 0.03, 2.06, 0.1], BLUED)  # cover hinge
    sights(gun)
    gun.slab([(0.12, 1.24), (0.66, 1.24), (0.62, 1.32), (0.16, 1.32)], 0.2, 0.03, BLUED, x=-0.2)  # the can's bracket
    gun.box([-0.44, 1.27, 0.14], [-0.28, 1.3, 0.66], BLUED)

    barrel.tube(0, BORE, [(-4.74, 0.1), (-3.2, 0.108), (-1.9, 0.12), (-1.72, 0.15), (-1.3, 0.16), (-0.02, 0.16)], BLUED, bands=(-1.72, -1.5), caps=(False, False))
    barrel.tube(0, BORE, [(-5.06, 0.135), (-5.0, 0.15), (-4.76, 0.15), (-4.7, 0.11)], STEEL, caps=(0.075, False), paint=slits)
    barrel.box([-0.02, 1.76, -1.72], [0.27, 1.8, -1.62], BLUED)  # carrying handle
    barrel.box([0.27, 1.76, -2.2], [0.31, 1.8, -1.62], BLUED)
    barrel.tube(0.29, 1.78, [(-2.2, 0.05), (-2.16, 0.065), (-1.8, 0.065), (-1.76, 0.05)], WOOD, sides=8, paint=turned_wood)

    lid = made['cover']
    lid.loft([(z, top, 1.88, w, (0.06, 0.05), (0.02, 0.02)) for z, top, w in (
        (0.04, 2.02, 0.2), (0.12, 2.06, 0.25), (1.4, 2.06, 0.25), (1.52, 2.04, 0.25), (1.6, 1.98, 0.24))], cover, corner=2)
    at = len(lid.faces)
    lid.tube(0, 0, [(-0.33, 0.045), (-0.3, 0.06), (0.3, 0.06), (0.33, 0.045)], BLUED, sides=8)
    lid.move(at, TURN_X, (0, 1.96, 1.48))  # latch
    lid.box([0.3, 1.94, 1.48], [0.34, 1.98, 1.72], BLUED)
    for s in (-1, 1):  # under it: side rails, slide and its two pawls, the lever that drives them
        lid.box([s * 0.21 - 0.02, 1.83, 0.14], [s * 0.21 + 0.02, 1.882, 1.42], BLUED)
    lid.box([-0.188, 1.826, 0.3], [0.188, 1.878, 0.56], STEEL)
    for z in (0.33, 0.47):
        at = len(lid.faces)
        lid.box([-0.06, -0.012, 0], [0.06, 0.012, 0.06], BRASS)
        lid.move(at, [[0.92, 0.39, 0], [-0.39, 0.92, 0], [0, 0, 1]], (-0.1, 1.815, z))
    at = len(lid.faces)
    lid.box([-0.035, -0.02, 0], [0.035, 0.02, 0.86], STEEL)
    lid.move(at, [[0.99, 0, 0.13], [0, 1, 0], [-0.13, 0, 0.99]], (-0.06, 1.85, 0.52))
    at = len(lid.faces)
    lid.tube(0, 0, [(0, 0.06), (0.05, 0.06)], BRASS, sides=8)
    lid.move(at, TURN_Y, (0, 1.815, 0.96))  # its pivot

    tray = made['tray']
    z0, y0, z1, y1 = SLOT
    tray.box([-0.268, 1.46, 0.03], [0.268, 1.53, 0.8], BLUED)  # floor, two rails the cases slide on
    for z in (0.3, 0.6):
        tray.box([-0.42, 1.53, z], [0.2, 1.555, z + 0.05], STEEL, faces='xXYzZ')
    tray.box([-0.05, 1.53, 0.05], [0.05, 1.57, 0.2], STEEL, faces='xXYzZ')  # link stripper
    for z in (0.12, 0.66):  # cartridge stops
        tray.box([0.16, 1.53, z], [0.21, 1.74, z + 0.07], STEEL, faces='xXYzZ')
    tray.slab([(z0 - 0.07, y0 - 0.06), (z1 + 0.07, y0 - 0.06), (z1 + 0.07, y0 - 0.005), (z0 - 0.07, y0 - 0.005)], 0.075, 0.014, STEEL, x=-0.355)  # lip under the belt
    for z in (z0 - 0.07, z1 + 0.012):  # cheeks beside it
        tray.slab([(z, y0 - 0.006), (z + 0.058, y0 - 0.006), (z + 0.058, y1 + 0.03), (z, y1 + 0.03)], 0.05, 0.012, BLUED, x=-0.33)
    at = len(tray.faces)
    tray.tube(0, 0, [(z0 - 0.05, 0.03), (z1 + 0.05, 0.03)], STEEL, sides=8)  # roller at its edge
    tray.move(at, np.eye(3), (-0.44, y0 - 0.03, 0))
    for z in (0.22, 0.5):  # holding pawls
        at = len(tray.faces)
        tray.box([-0.07, -0.012, 0], [0.07, 0.012, 0.09], BRASS)
        tray.move(at, [[0.94, -0.34, 0], [0.34, 0.94, 0], [0, 0, 1]], (-0.19, 1.555, z))
    z0, y0, z1, y1 = CHUTE
    for y in (y0 - 0.045, y1 + 0.01):  # link chute
        tray.box([0.28, y, z0 - 0.04], [0.38, y + 0.035, z1 + 0.04], BLUED)
    for z in (z0 - 0.04, z1 + 0.005):
        tray.box([0.28, y0 - 0.01, z], [0.37, y1 + 0.01, z + 0.035], BLUED, faces='xXzZ')

    bolt = made['bolt']
    bolt.loft([(z, 1.8, 1.5, w, (0.04, 0.04), (0.04, 0.04)) for z, w in ((0.86, 0.15), (0.9, 0.17), (2.2, 0.17))], plain(STEEL), corner=1)
    bolt.box([-0.05, 1.8, 0.95], [0.05, 1.83, 1.9], BLUED)
    handle = made['handle']
    handle.box([0.16, 1.615, 1.24], [0.38, 1.685, 1.36], STEEL)
    at = len(handle.faces)
    handle.tube(0, 0, [(0.36, 0.05), (0.4, 0.07), (0.7, 0.07), (0.74, 0.05)], BLACK, sides=8, bands=(0.44, 0.66))
    handle.move(at, TURN_X, (0, 1.65, 1.3))

    paddle = made['butterfly']
    for s in (-1, 1):
        at = len(paddle.faces)
        paddle.box([-0.02, -0.034 - s * 0.002, -0.015], [0.2, 0.034 + s * 0.002, 0.015], STEEL)
        paddle.move(at, [[s * 0.93, 0, 0.36], [0, 1, 0], [-0.36, 0, s * 0.93]], (0, 1.5, 2.94))
    paddle.box([-0.03, 1.46, 2.7], [0.03, 1.54, 2.95], STEEL)
    return made


def can(sheet):
    """About its centre; lid thrown open to the left, belt out of the top."""
    part = Part(sheet)

    def side(d, at, s):
        for y in (0.24, -0.26):
            d.line([*at(-0.38, y), *at(0.38, y)], fill=OLIVE[1])
            d.line([at(0, y)[0] - 40, at(0, y)[1] + 1, at(0, y)[0] + 40, at(0, y)[1] + 1], fill=OLIVE[3])
        a, b = at(-0.22, 0.12), at(0.22, -0.12)
        d.rectangle([*a, *b], outline=YELLOW[2])
        d.rectangle([a[0] + 2, a[1] + 2, b[0] - 2, b[1] - 2], fill=YELLOW[1])

    part.slab([(-0.39, -0.42), (0.39, -0.42), (0.39, 0.36), (-0.39, 0.36)], 0.34, 0.035, OLIVE, side)
    part.box([-0.355, 0.33, -0.405], [0.355, 0.385, 0.405], OLIVE)
    part.box([-0.3, 0.386, -0.36], [0.3, 0.388, 0.36], [(10, 10, 11)] * 5, faces='Y')
    at = len(part.faces)
    part.box([-0.03, -0.36, -0.405], [0.03, 0.36, 0.405], OLIVE)
    part.box([-0.06, -0.12, -0.03], [-0.03, 0.12, 0.03], STEEL)
    part.move(at, [[0.94, 0.34, 0], [-0.34, 0.94, 0], [0, 0, 1]], (-0.5, 0.08, 0))
    for z in (-0.42, 0.39):  # clasps
        part.box([-0.05, 0.12, z], [0.05, 0.34, z + 0.03], STEEL)
    return part


def rounds(sheet):
    """(belted round, the bare link it leaves): metres, X down the belt, nose -Z"""
    full, bare = Part(sheet), Part(sheet)
    full.tube(0, 0, [(-0.34, 0.006), (-0.27, 0.026), (-0.19, 0.034), (-0.13, 0.034)], COPPER, sides=8, caps=(False, False))
    full.tube(0, 0, [(-0.14, 0.036), (-0.09, 0.037), (-0.04, 0.053), (0.31, 0.055), (0.31, 0.046), (0.325, 0.046), (0.325, 0.055), (0.34, 0.055)], BRASS, sides=8, caps=(False, True))
    for part in (full, bare):
        for z in (0.0, 0.17):
            part.tube(0, 0, [(z, 0.062), (z + 0.055, 0.062)], BLACK, sides=8)
            part.box([0.03, -0.03, z + 0.004], [PITCH - 0.03, 0.03, z + 0.051], BLACK)
        part.move(0, np.eye(3) * METRES)
    return full, bare


def add_nodes(doc):
    """The one fused mesh -> a node a part; the cover hangs from its hinge."""
    slot = {n.get('name'): n for n in doc['nodes']}
    slot['ma_sight_front']['translation'] = [0.0, SIGHT, FRONT]
    if 'cover' in slot:
        return
    root = slot['ntm_gun_m2']
    fused = slot['m2_browning']
    fused['name'] = 'gun'

    def add(under, **node):
        doc['nodes'].append(node)
        under.setdefault('children', []).append(len(doc['nodes']) - 1)
        return node

    role = lambda name, at, r, **k: add(root, name=name, translation=at, extras={'mineassaultRole': r, **k})  # noqa: E731
    add(root, name='barrel')
    add(root, name='tray')
    add(role('ma_feed_cover', HINGE, 'feed_cover'), name='cover', translation=[-v for v in HINGE])
    add(role('ma_charging_handle', [0, 0, 0], 'charging_handle'), name='handle')
    add(role('ma_bolt', [0, 0, 0], 'bolt'), name='bolt')
    push = slot['trigger']
    push['translation'] = [0.0, 1.5, 2.94]
    add(push, name='butterfly', translation=[-v for v in push['translation']])
    for name, at in (('ma_breech', [0, BORE, -0.05]), ('ma_eject', [0, 1.28, 0.3]), ('ma_belt_box_socket', CAN),
                     ('ma_belt_feed', [0, 1.64, 0.4])):
        slot[name]['translation'] = [float(v) for v in at]
    slot['ma_belt_feed']['rotation'] = turn_z(180)
    for i, at in enumerate(GUIDES, 1):
        role(f'ma_belt_guide_{i}', at, 'belt_guide', mineassaultInterface=f'belt_guide_{i}')
    role('ma_charging_grab', [0.6, 1.65, 1.3], 'charging_grab')
    role('ma_mag_socket', CAN, 'mag_socket')
    role('ma_mag_drop', CAN, 'mag_drop')


def build(out):
    sheet = Sheet()
    install(out, 'gun_m2', sheet, parts(sheet), add_nodes)
    file = out / 'mineassault/wfntm/magazines/mag/m2_box.json'
    if out == PACK:
        scale = [METRES / 0.09375] * 3
        file.write_text(json.dumps({**json.loads(file.read_text()), 'model': 'wfntm:models/mag_m2_box.glb', 'display': {
            'thirdPerson': {'translate': [-0.0625, 0.625, 0.0], 'rotate': [-90, 0, 180], 'scale': scale},
            'gui': {'rotate': [-90.0, -45.0, -90.0], 'scale': [0.837] * 3}}}, indent=2) + '\n')
    sheet = Sheet(128)
    full, bare = rounds(sheet)
    role = lambda name, at, r: {'name': name, 'translation': at, 'extras': {'mineassaultRole': r}}  # noqa: E731
    separate(out, sheet, 'mag_m2_box', {
        'mag_m2_box': (can(sheet), [role('ma_mount', [0, 0, 0], 'mount'), role('ma_belt_mouth', [0.05, 0.36, 0], 'belt_mouth')],
                       {'name': 'magazine', 'extras': {'mineassaultRole': 'root'}}),
        'mag_m2_box_link': (full, [], {'name': 'belt_link'}), 'mag_m2_box_empty': (bare, [], {'name': 'belt_link'})})


if __name__ == '__main__':
    build(Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else PACK)
