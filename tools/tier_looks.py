"""How a damage or durability part looks on its gun: pieces of the gun's own model, hidden until the part is fitted.

damage: the receiver itself in the part's material, with thicker machined places on it (docs/attachment-guide.md).
durability: the working parts, their own texture recoloured in the material, a hair over the originals.
Measures are mm in the resting gun's frame: x right, y up, -z to the muzzle.
"""
from __future__ import annotations

import json
from pathlib import Path

import numpy as np
from PIL import Image

LIFT = .35  # mm a recoloured face lies over the one it covers
HEAVIER = .9  # mm the new receiver's walls stand over the old ones
RAMP = {'desh': ((34, 9, 9), (104, 24, 22), (186, 74, 66)), 'steel': ((58, 60, 66), (112, 115, 122), (196, 199, 206)),
        'wsteel': ((84, 84, 86), (146, 146, 148), (222, 222, 224)), 'bigmt': ((10, 34, 40), (28, 80, 92), (92, 160, 172)),
        'dura': ((16, 42, 32), (40, 98, 72), (126, 182, 150)), 'ferro': ((26, 27, 44), (58, 60, 92), (136, 138, 180)),
        'tcalloy': ((72, 76, 82), (134, 140, 148), (212, 216, 222)), 'iron': ((70, 66, 64), (138, 132, 128), (214, 208, 204)),
        'bronze': ((44, 26, 10), (112, 72, 34), (196, 146, 88))}


def ring(z0, z1, y, r, accent=False, n=8):
    p = [(r * np.cos(a), y + r * np.sin(a)) for a in (np.arange(n) + .5) * 2 * np.pi / n]
    for a, b in zip(p, p[1:] + p[:1]):
        yield [(*b, z0), (*b, z1), (*a, z1), (*a, z0)], accent
        yield [(0, y, z0), (*b, z0), (*a, z0)], accent
        yield [(0, y, z1), (*a, z1), (*b, z1)], accent


def box(lo, hi, accent=False):
    x0, y0, z0, x1, y1, z1 = *lo, *hi
    v = ((x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0), (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1))
    for f in ((3, 2, 1, 0), (4, 5, 6, 7), (0, 1, 5, 4), (2, 3, 7, 6), (1, 2, 6, 5), (3, 0, 4, 7)):
        yield [v[i] for i in f], accent


def brass(r, g, b):
    return (r - b > 51) & (b < .33 * r) | (r > 230) & (r > b)  # the wood is darker and has more blue


def gilt(r, g, b):
    return (r > 180) & (r - b > 100)  # the Lincoln's wood is redder than the Henry's


def grey(r, g, b):
    return (abs(r - b) < 31) & (abs(r - g) < 26)


def steel(r, g, b):
    """Grey metal, not black grips."""
    return grey(r, g, b) & (r > 62)


def fittings(r, g, b):
    return grey(r, g, b) | brass(r, g, b)


def olive(r, g, b):
    return (r - b > 18) & (r - g < 40)


def housing(r, g, b):
    """The tau cannon's green-grey cases, not their gauges."""
    return (abs(r - b) < 34) & (g - r > 8) & (g - r < 50) & (r > 40)


def bare(r, g, b):
    """All but the laser pistols' yellow cable."""
    return ~((r > 190) & (g > 140) & (b < 100))


def g3_receiver(k):
    """Trunnion with its two pins, ribs along both sides; {k}: size beside the G3."""
    pins = [f for z in (-24, -4) for x in (-21.5, 19) for f in box((x, -2.5, z - 2.5), (x + 2.5, 2.5, z + 2.5))]
    ribs = [f for y, x in ((-9, 18.6), (0, 21), (9, 18.6)) for f in box((-x, y - 1.6, 22), (-14, y + 1.6, 262), True)]
    right = [f for y, x in ((-9, 18.6), (0, 21)) for f in box((14, y - 1.6, 22), (x, y + 1.6, 262), True)]  # port above
    piece = [*ring(-34, 8, 0, 22, True), *ring(8, 14, 0, 20.9, True), *pins, *ribs, *right]
    return {'receiver': [('rifle', tuple(k * v for v in (-32, 270, -58, 40)), grey)],
            'piece': [([tuple(k * v for v in corner) for corner in face], accent) for face, accent in piece],
            'finish': [(n, None, None) for n in ('trigger', 'bolt', 'selector', 'charging handle')]}


def parts(*nodes):
    return [(n, None, None) for n in nodes]


# receiver: (node, z/y box, the pixels to recolour or None for all), cut out of the gun's own faces.
# raised: machined thicker places of it, (z0, z1, y0, y1, mm, side: -1 left, 1 right, 0 both), its own surface moved out.
# pins: (z, y, width, mm), dark heads. piece: added faces. finish: the working parts, (node, box, pixels); the first carries
# the attachment screen's mark.
LOOKS = {
    'gun_g3': g3_receiver(1),
    'gun_g3_zebra': g3_receiver(.9),
    'gun_uzi': {
        'receiver': [('gun', (-178, 178, -8, 58), steel)],
        'raised': [(-176, -150, 34, 46, 1.8, 0), (-30, 170, 7, 12, 1.4, 0), (158, 177, 2, 46, 1.8, 0)],
        'pins': [(167, 12, 5, 2.6), (167, 34, 5, 2.6)],
        'finish': parts('charging_handle_base')},
    'gun_greasegun': {
        'receiver': [('gun', (-98, 200, -27, 24), None), ('gun', (-98, 73, -88, -27), None), ('gun', (73, 112, -60, -27), None)],
        'raised': [(-98, -84, -20, 24, 1.8, 0), (0, 165, 9, 13, 1.4, 0), (0, 165, -5, -1, 1.4, 0), (174, 198, -20, 24, 1.8, 0)],
        'finish': parts('charging handle_base', 'flap')},
    'gun_stg77': {
        'receiver': [('gun', (-138, 14, -38, 16), grey)],
        'raised': [(-128, -10, -20, -15, 1.5, 0), (-8, 12, -26, 14, 1.6, 0)], 'pins': [(2, -16, 5, 2.4)],
        'finish': parts('bolt', 'charging handle', 'lever')},
    'gun_am180': {
        'receiver': [('gun', (-62, 203, 49, 92), grey)],
        'raised': [(-62, -44, 50, 72, 1.8, 0), (30, 184, 53, 57, 1.4, 0), (188, 203, 50, 86, 1.6, 0)], 'pins': [(-53, 61, 5, 2.6)],
        'finish': parts('bolt', 'trigger')},
    'gun_carbine': {
        'receiver': [('gun', (-82, 54, 14, 72), grey)],
        'raised': [(-78, -64, 16, 42, 1.8, 0), (-64, 28, 21, 26, 1.4, 0), (28, 41, 16, 42, 1.8, 0)],
        'pins': [(-71, 30, 5, 2.6), (34, 30, 5, 2.6)],
        'finish': parts('charging handle')},
    'gun_amat': {
        'receiver': [('gun', (30, 385, 2, 64), grey)],
        'raised': [(200, 375, 28, 35, 1.8, -1), (200, 375, 12, 19, 1.8, -1), (62, 140, 5, 12, 1.8, 1), (356, 384, 4, 50, 2.4, -1)],
        'finish': parts('bolt')},
    'gun_henry': {
        'receiver': [('gun', (44, 251, -8, 91), brass)],
        'raised': [(45, 64, 12, 90, 1.6, 0), (72, 186, 74, 79, 1.3, 0), (92, 150, 32, 54, 1.4, 1), (72, 190, 21, 25, 1.3, -1)],
        'pins': [(54, 30, 5, 2.4), (54, 66, 5, 2.4)],
        'finish': parts('hammer_base', 'charging handle_base')},
    'gun_maresleg': {
        'receiver': [('gun', (86, 180, -8, 56), grey)],
        'raised': [(87, 101, 16, 48, 1.6, 0), (108, 160, 12, 16, 1.2, 0)], 'pins': [(94, 26, 4, 2.4), (94, 44, 4, 2.4)],
        'finish': parts('charging handle')},
    'gun_spas12': {
        'receiver': [('mainbody', (-276, 62, 98, 183), grey)],
        'raised': [(-274, -250, 102, 176, 2.4, 0), (-244, 40, 108, 114, 2, 0), (-244, 40, 121, 127, 2, 0)],
        'pins': [(-262, 118, 8, 3.6), (-262, 146, 8, 3.6)],
        'finish': parts('bolt')},
    'gun_autoshotgun': {
        'receiver': [('gun', (80, 289, 0, 165), None)],
        'raised': [(82, 96, 22, 160, 2.4, 0), (152, 278, 8, 15, 2.2, 0), (152, 278, 99, 106, 2.2, 0)],
        'pins': [(89, 40, 8, 3.6), (89, 130, 8, 3.6)],
        'finish': [('gun', (286, 412, 14, 106), None), ('gun', (155, 215, -62, 2), None)]},
    'gun_autoshotgun_shredder': {
        'receiver': [('gun', (90, 321, 0, 183), None)],
        'raised': [(92, 107, 24, 176, 2.6, 0), (168, 308, 9, 17, 2.4, 0), (168, 308, 109, 117, 2.4, 0)],
        'pins': [(99, 45, 9, 4), (99, 145, 9, 4)],
        'finish': [('gun', (317, 458, 15, 118), None), ('gun', (172, 240, -68, 2), None)]},
    'gun_lasrifle': {
        'receiver': [('gun', (-138, 92, -48, 93), None)],
        'raised': [(64, 91, -44, 14, 2.4, 0), (-84, 56, 6, 12, 2, 0), (-84, 56, 24, 30, 2, 0), (-84, 56, 42, 48, 2, 0)],
        'pins': [(78, -30, 8, 3.6), (78, 0, 8, 3.6)],
        'finish': parts('battery', 'charging handle')},
    'gun_m2': {
        'receiver': [('gun', (-40, 548, 262, 402), grey)],
        'raised': [(-38, -14, 268, 396, 3, 0), (195, 520, 280, 288, 2.6, 0), (522, 546, 268, 396, 3, 0)],
        'pins': [(-26, 290, 10, 4.6), (-26, 370, 10, 4.6)],
        'finish': parts('bolt', 'cover', 'handle', 'butterfly')},
    'gun_mk108': {
        'receiver': [('gun', (-80, 408, -100, 29), grey)],
        'raised': [(-79, -52, -96, 26, 3, 0), (-46, 404, -86, -77, 2.6, 0), (228, 404, -26, -17, 2.6, 0)],
        'pins': [(-66, -36, 10, 4.6), (-66, 6, 10, 4.6)],
        'finish': [('cover', None, None), ('gun', (-16, 18, 20, 102), None)]},
    'gun_heavy_revolver': {
        'receiver': [('gun_finish_base', (-18, 108, -29, 66), grey)],
        'raised': [(-15, -2, 2, 50, 1.2, 1), (4, 56, -3, 3, 1.1, 0), (2, 48, 55, 61, 1, 0)],
        'finish': parts('cylinder_finish_base', 'hammer_finish_base')},
    'gun_light_revolver': {
        'receiver': [('grip_finish_base', (-12, 88, -20, 38), grey), ('chamber_finish_base', (12, 68, -5, 42), grey)],
        'raised': [(8, 72, -13, -8, 1.1, 0)], 'pins': [(66, 0, 4, 1.8)],
        'finish': parts('drum_finish_base', 'hammer_finish_base')},
    'gun_pepperbox': {
        'receiver': [('grip', (0, 68, -24, 27), fittings)],
        'raised': [(0, 12, -20, 24, 1.4, 0), (17, 40, 13, 17, 1, 0)], 'pins': [(6, -8, 4, 2.2), (6, 12, 4, 2.2)],
        'finish': parts('hammer', 'trigger')},
    'gun_flaregun': {
        'receiver': [('gun', (-37, 62, 4, 70), None)],
        'raised': [(-20, 36, 13, 17, 1.2, 0), (37, 46, 8, 58, 1.4, 0)], 'pins': [(41.5, 34, 4, 2.2)],
        'finish': [('hammer', None, None), ('gun', (12, 38, -24, 8), grey)]},
    'gun_liberator': {
        'receiver': [('gun', (-40, 99, -9, 53), None)],
        'raised': [(30, 80, 20, 25, 1.5, 0), (83, 98, -6, 33, 1.8, 0)], 'pins': [(90, 14, 6, 2.8)],
        'finish': [('charging handle', None, None), ('gun', (-14, 48, -84, -2), grey)]},
    'gun_star_f': {
        'receiver': [('gun', (-64, 101, -64, 36), grey)],
        'raised': [(-48, 24, 29.5, 32.5, .9, 0)],
        'finish': parts('charging handle', 'hammer')},
    'gun_lag': {
        'receiver': [('grip', (-91, 91, -89, 1), None)],
        'raised': [(-84, 80, -4, -1, .9, 0), (-32, -24, -36, -6, .9, 0)],
        'finish': parts('slide', 'hammer')},
    'gun_laser_pistol': {
        'receiver': [('gun_finish_base', (-93, 66, 34, 103), bare)],
        'raised': [(-86, -6, y, y + 5, 2, 0) for y in (42, 53, 64, 75)],
        'finish': parts('charging handle_finish_base', 'battery_finish_base')},
    'gun_minigun': {
        'receiver': [('gun_finish_base', (67, 200, -68, 60), None)],
        'raised': [(69, 84, -50, 50, 2.6, 0), (172, 188, -46, 46, 2.6, 0)],
        'finish': [('chamber_finish_base', (-120, -64, -60, 60), None)]},
    'gun_congolake': {
        'receiver': [('gun', (-122, 92, 96, 233), grey)],
        'raised': [(-108, 48, 108, 115, 2.2, 0), (-108, 48, 141, 148, 2.2, 0), (56, 72, 102, 226, 2.4, 0)],
        'pins': [(64, 130, 8, 3.8), (64, 190, 8, 3.8)],
        'finish': [('bolt', None, None), ('pomp', None, grey)]},
    'gun_panzerschreck': {
        'receiver': [('tube', (12, 236, -104, -61), None)],
        'raised': [(56, 224, -88, -80, 3, 0)], 'pins': [(70, -94, 9, 3.4), (210, -94, 9, 3.4)],
        'finish': [('tube', (188, 216, -150, -98), None), ('tube', (232, 545, -96, -62), None)]},
    'gun_quadro': {
        'receiver': [('launcher', (-114, 169, 134, 315), None)],
        'raised': [(-113, -92, 136, 313, 3.4, 0), (147, 168, 136, 313, 3.4, 0), (-10, 140, 158, 168, 3, 0), (-10, 140, 182, 192, 3, 0)],
        'finish': [('launcher', (-266, 6, 117, 143), None)]},
    'gun_missile_launcher': {
        'receiver': [('launcher_finish_base', (-68, 136, 8, 228), olive)],
        'raised': [(-60, -42, 14, 150, 3.4, 0), (108, 126, 14, 150, 3.4, 0)],
        'pins': [(-51, 30, 10, 5), (-51, 130, 10, 5), (117, 30, 10, 5), (117, 130, 10, 5)],
        'finish': [('launcher_finish_base', (-200, -60, 0, 160), None), ('front_finish_base', (-495, -260, -60, 70), None)]},
    'gun_fatman': {
        'receiver': [('launcher', (-535, -250, -118, -36), None)],
        'raised': [(-495, -262, -64, -56, 2.8, 0), (-495, -310, -112, -104, 2.8, 0)],
        'finish': parts('charging handle', 'piston')},
    'gun_flamer': {
        'receiver': [('gun_finish_base', (220, 506, -64, 64), None)],
        'raised': [(286, 304, -60, 60, 3.4, 0), (482, 500, -60, 60, 3.4, 0), (316, 470, -6, 4, 3, 0), (222, 280, -10, 10, 3, 0)],
        'pins': [(295, -30, 10, 5), (295, 30, 10, 5), (491, -30, 10, 5), (491, 30, 10, 5)]},
    'gun_tau': {
        'receiver': [('body', (-34, 276, -78, 96), housing)],
        'raised': [(212, 274, -70, -62, 3, 0), (212, 274, -48, -40, 3, 0), (212, 274, -26, -18, 3, 0)],
        'finish': parts('rotor')},
    'gun_tesla_cannon': {
        'receiver': [('gun', (-223, 151, -94, 56), None)],
        'raised': [(-221, -200, -88, 48, 4, 0), (-20, 124, -34, -24, 3.4, 0), (-20, 124, -62, -52, 3.4, 0), (128, 149, -88, 48, 4, 0)],
        'pins': [(-210, -50, 12, 6), (-210, 20, 12, 6), (138, -50, 12, 6), (138, 20, 12, 6)],
        'finish': parts('capacitor', 'cog')},
}
# the same shape under other part names
LOOKS['gun_henry_lincoln'] = {**LOOKS['gun_henry'], 'receiver': [('gun', (44, 251, -8, 91), gilt)],
                              'finish': parts('hammer', 'charging handle')}
LOOKS['gun_light_revolver_atlas'] = {
    **LOOKS['gun_light_revolver'], 'receiver': [(n.removesuffix('_finish_base'), *of) for n, *of in LOOKS['gun_light_revolver']['receiver']],
    'finish': parts('drum', 'hammer')}
LOOKS['gun_flamer_topaz'] = {**LOOKS['gun_flamer'], 'receiver': [('gun', *LOOKS['gun_flamer']['receiver'][0][1:])]}
LOOKS['gun_laser_pistol_pew_pew'] = {
    'receiver': [('gun', *LOOKS['gun_laser_pistol']['receiver'][0][1:])],
    'raised': [(-36, 30, y, y + 5, 2, 0) for y in (42, 53, 64, 75)],  # behind the tape
    'finish': parts('charging handle', 'battery')}


def lift(t, normal):
    """Each corner's way out: one off every face that meets there, so the raised faces still join at the edges."""
    out = np.repeat(normal[:, None], 3, 1)
    meets = {}
    for i, corner in enumerate(np.round(t.reshape(-1, 3), 4)):
        meets.setdefault(tuple(corner), []).append(i)
    for corners in meets.values():
        n = normal[np.array(corners) // 3]
        way = np.linalg.lstsq(n, np.ones(len(n)), rcond=None)[0]
        if (n @ way).min() > .5 and np.linalg.norm(way) < 3:  # else the two sides of a thin sheet: each its own way
            out.reshape(-1, 3)[corners] = way
    return out


def cut(t, uv, axis: int, at: float, above: bool):
    """The triangles' part on one side of a plane: a receiver ends where the gun's own long faces run on."""
    points, texels = [], []
    for a, b in zip(t, uv):
        d = (a[:, axis] - at) * (1 if above else -1)
        poly = []
        for i, j in ((0, 1), (1, 2), (2, 0)):
            if d[i] >= 0:
                poly.append((a[i], b[i]))
            if d[i] * d[j] < 0:
                k = d[i] / (d[i] - d[j])
                poly.append((a[i] + (a[j] - a[i]) * k, b[i] + (b[j] - b[i]) * k))
        for i in range(1, len(poly) - 1):
            points.append([poly[k][0] for k in (0, i, i + 1)])
            texels.append([poly[k][1] for k in (0, i, i + 1)])
    return np.array(points).reshape(-1, 3, 3), np.array(texels).reshape(-1, 3, 2)


def boxed(t, uv, region):
    """The triangles inside a z/y box, their normals; no slivers."""
    for axis, at, above in zip((2, 2, 1, 1), region, (True, False, True, False)):
        t, uv = cut(t, uv, axis, at, above)
    normal = np.cross(t[:, 1] - t[:, 0], t[:, 2] - t[:, 0])
    length = np.linalg.norm(normal, axis=1)
    keep = length > 1e-6
    return t[keep], uv[keep], normal[keep] / length[keep, None]


def raised(t, uv, region, height: float, side: int):
    """The surface inside {region} moved out by {height} mm, walled in along the cuts."""
    if side:
        t, uv = cut(t, uv, 0, 0, side > 0)
    t, uv, normal = boxed(t, uv, region)
    facing = normal[:, 0] * t[:, :, 0].mean(1) > -1e-6 if len(t) else []  # not a hollow's inner walls
    t, normal = t[facing], normal[facing]
    out = t + lift(t, normal) * height
    for low, high in zip(t, out):
        yield high.tolist()
        for i in range(3):
            j = (i + 1) % 3
            if any(abs(low[i][a] - at) < 1e-3 and abs(low[j][a] - at) < 1e-3 for a, at in zip((2, 2, 1, 1), region)):
                yield [low[i].tolist(), low[j].tolist(), high[j].tolist(), high[i].tolist()]


def flat(faces):
    """Triangles and texture coordinates of plain faces: 32 mm to a tile, the material's half when accented."""
    p, uv = [], []
    for corners, accent in faces:
        c = np.array(corners, float)
        a, b = sorted(range(3), key=lambda i: -np.ptp(c[:, i]))[:2]
        at = np.minimum((c[:, (a, b)] - c[:, (a, b)].min(0)) / 32, 1) * (.48, .96) + (.51 if accent else .01, .02)
        for i in range(1, len(c) - 1):
            p.extend(c[j] for j in (0, i, i + 1))
            uv.extend(at[j] for j in (0, i, i + 1))
    return p, uv


def shade(light, material):
    dark, mid, high = (np.array(c, float) for c in RAMP[material])
    light = np.clip(light, 0, 1)[..., None]
    return np.where(light < .5, dark + (mid - dark) * light * 2, mid + (high - mid) * (light * 2 - 1))


def finish_texture(base: Image.Image, material: str, pixels) -> Image.Image:
    a = np.asarray(base.convert('RGBA')).astype(float)
    light, solid = a[..., :3].mean(-1), a[..., 3] > 127
    if pixels:
        solid &= pixels(a[..., 0], a[..., 1], a[..., 2])
    low, high = np.percentile(light[solid], [3, 97])
    out = np.zeros(a.shape)
    out[..., :3] = shade(.15 + .7 * (light - low) / max(high - low, 13), material)
    out[..., 3] = solid * 255
    return Image.fromarray(out.round().astype(np.uint8), 'RGBA')


def piece_texture(material: str) -> Image.Image:
    """Dark metal on the left half, the material on the right."""
    noise = np.random.RandomState(3)
    brushed = .5 + noise.uniform(-.03, .03, (16, 16)) + noise.uniform(-.025, .025, (16, 1))
    out = np.full((16, 32, 4), 255.)
    out[:, :16, :3] = noise.uniform(28, 44, (16, 16))[..., None]
    out[:, 16:, :3] = shade(brushed, material)
    return Image.fromarray(out.round().astype(np.uint8), 'RGBA')


class Look:
    def __init__(self, target: Path, ns: str, gun_id: str, material: str):
        from malib.glbedit import Glb
        from malib.rig import metres_per_unit
        from sketchfab_prepare import Scene
        self.assets, self.ns, self.gun_id, self.material = target / f'assets/{ns}', ns, gun_id, material
        self.path = self.assets / f'models/{gun_id}.glb'
        self.definition = target / f'mineassault/{ns}/guns/{gun_id}.json'
        self.gun = json.loads(self.definition.read_text())
        self.mm = metres_per_unit(self.gun) * 1000
        self.glb, self.scene = Glb(self.path), Scene(self.path)
        self.covered = {n for s in self.gun['slots'].values() for p in s.get('placement', {}).values() for n in p['hide']}

    def texture(self, name: str, image: Image.Image) -> int:
        """A new material on {image}; its index."""
        import copy
        doc, file = self.glb.doc, f'textures/sketchfab/{name}.png'
        image.save(self.assets / file)
        doc['images'].append({'uri': f'../{file}', 'mimeType': 'image/png', 'extras': {'resourceLocation': f'{self.ns}:{file}'}})
        texture = copy.deepcopy(doc['textures'][0])
        texture['source'] = len(doc['images']) - 1
        doc['textures'].append(texture)
        material = copy.deepcopy(doc['materials'][0])
        material['pbrMetallicRoughness']['baseColorTexture']['index'] = len(doc['textures']) - 1
        doc['materials'].append(material)
        return len(doc['materials']) - 1

    def mesh(self, name: str, parent: int, local: dict, p, uv, material: int):
        p = np.asarray(p, float)
        normal = np.cross(p[1::3] - p[::3], p[2::3] - p[::3])
        normal = np.repeat(normal / np.maximum(np.linalg.norm(normal, axis=1, keepdims=True), 1e-12), 3, 0)
        attributes = {'POSITION': self.glb.accessor(p, 'VEC3', p.min(0), p.max(0)), 'NORMAL': self.glb.accessor(normal, 'VEC3'),
                      'TEXCOORD_0': self.glb.accessor(np.asarray(uv), 'VEC2')}
        self.glb.doc['meshes'].append({'name': name, 'primitives': [{'attributes': attributes, 'material': material}]})
        self.glb.nodes[parent].setdefault('children', []).append(len(self.glb.nodes))
        self.glb.nodes.append({'name': name, **local, 'mesh': len(self.glb.doc['meshes']) - 1})

    def receiver(self) -> list[str]:
        """The gun's own receiver faces in the material, a little heavier, with the machined places on them."""
        names, doc, look, machined, skins = [], self.glb.doc, LOOKS[self.gun_id], None, {}

        def put(parent: int, points, uv, material: int):
            into = np.linalg.inv(self.scene.world[parent])
            names.append('tier_damage' + (f'_{len(names)}' if names else ''))
            self.mesh(names[-1], parent, {}, np.reshape(points, (-1, 3)) / self.mm @ into[:3, :3].T + into[:3, 3],
                      np.reshape(uv, (-1, 2)), material)
        for node, region, pixels in look['receiver']:
            slot = self.glb.slot(node)
            world, source = self.scene.world[slot], self.glb.nodes[slot]
            t, uv = [], []
            for prim in self.scene.doc['meshes'][source['mesh']]['primitives']:
                p = np.asarray(self.scene.floats(prim['attributes']['POSITION']), float) @ world[:3, :3].T + world[:3, 3]
                tri = np.asarray(self.scene.triangles(prim)).reshape(-1, 3)
                t.append(p[tri] * self.mm)
                uv.append(np.asarray(self.scene.floats(prim['attributes']['TEXCOORD_0']), float)[tri])
            t, uv, normal = boxed(np.concatenate(t), np.concatenate(uv), region)
            assert len(t), (self.gun_id, node)
            own = doc['materials'][prim['material']]['pbrMetallicRoughness']['baseColorTexture']['index']
            skin = doc['textures'][own]['source'], pixels
            if skin not in skins:
                base = Image.open(self.assets / doc['images'][skin[0]]['uri'].removeprefix('../'))
                skins[skin] = self.texture(f'tier_{self.gun_id}_receiver' + (f'_{len(skins)}' if skins else ''),
                                           finish_texture(base, self.material, pixels))
            # a node some skin hides would take its children along
            parent = self.scene.parents[slot] if node in self.covered else slot
            put(parent, t + lift(t, normal) * HEAVIER, uv, skins[skin])
            faces = []
            for z0, z1, y0, y1, height, side in look.get('raised', ()):
                faces += [(f, True) for f in raised(t, uv, (z0, z1, y0, y1), height, side)]
            for z, y, width, height in look.get('pins', ()):
                half = width / 2
                faces += [(f, False) for f in raised(t, uv, (z - half, z + half, y - half, y + half), height, 0)]
            if len(names) == 1:
                faces += look.get('piece', ())
            if faces:
                if machined is None:
                    machined = self.texture(f'tier_{self.material}', piece_texture(self.material))
                put(parent, *flat(faces), machined)
        return names

    def finish(self) -> list[str]:
        doc = self.glb.doc
        materials, names = {}, []
        for node, region, pixels in LOOKS[self.gun_id]['finish']:
            slot = self.glb.slot(node)
            world, source = self.scene.world[slot], self.glb.nodes[slot]
            p, uv = [], []
            for prim in self.scene.doc['meshes'][source['mesh']]['primitives']:
                raw = np.asarray(self.scene.floats(prim['attributes']['POSITION']), float)
                tri = np.asarray(self.scene.triangles(prim)).reshape(-1, 3)
                if region:
                    at = (raw @ world[:3, :3].T + world[:3, 3]) * self.mm
                    z0, z1, y0, y1 = region
                    inside = (at[:, 2] > z0 - .6) & (at[:, 2] < z1 + .6) & (at[:, 1] > y0 - .6) & (at[:, 1] < y1 + .6)
                    tri = tri[inside[tri].all(1)]
                t = raw[tri]
                normal = np.cross(t[:, 1] - t[:, 0], t[:, 2] - t[:, 0])
                length = np.linalg.norm(normal, axis=1)
                t, normal, tri = t[length > 0], normal[length > 0] / length[length > 0, None], tri[length > 0]
                p.append((t + lift(t, normal) * LIFT / self.mm / np.cbrt(abs(np.linalg.det(world[:3, :3])))).reshape(-1, 3))
                uv.append(np.asarray(self.scene.floats(prim['attributes']['TEXCOORD_0']))[tri].reshape(-1, 2))
            p, uv = np.concatenate(p), np.concatenate(uv)
            assert len(p), (self.gun_id, node)
            own = doc['materials'][prim['material']]['pbrMetallicRoughness']['baseColorTexture']['index']
            skin = doc['textures'][own]['source'], pixels
            if skin not in materials:
                name = f'tier_{self.gun_id}' + (f'_{pixels.__name__}' if pixels else '')
                assert all(pixels != p for _, p in materials), (self.gun_id, 'two textures of one name')
                base = Image.open(self.assets / doc['images'][skin[0]]['uri'].removeprefix('../'))
                materials[skin] = self.texture(name, finish_texture(base, self.material, pixels))
            # a node some skin hides would take its children along
            beside = node in self.covered
            parent = self.scene.parents[slot] if beside else slot
            local = {k: source[k] for k in ('translation', 'rotation', 'scale', 'matrix') if k in source} if beside else {}
            names.append(f'tier_durability_{len(names)}')
            self.mesh(names[-1], parent, local, p, uv, materials[skin])
        return names

    def socket(self, slot: str, name: str):
        """The part's own model, NTM's flat picture, goes inside the piece, too small to see."""
        from sketchfab_prepare import Scene
        scene = Scene(self.path)
        i = self.glb.slot(name)
        points = np.concatenate([scene.positions(i, q) for q in self.glb.doc['meshes'][self.glb.nodes[i]['mesh']]['primitives']])
        at = np.eye(4)
        at[:3, 3] = (points.min(0) + points.max(0)) / 2
        node = self.glb.slot(f'ma_mount_socket_{slot}')
        at = np.linalg.inv(scene.world[self.scene.parents[node]]) @ at
        at[:3, :3] *= .01
        self.glb.set_local(node, at)

    def apply(self, slots: dict[str, str]):
        """{slots}: slot -> the part it takes."""
        if self.glb.find('tier_damage') is not None:
            return
        shown = {slot: {'damage': self.receiver, 'durability': self.finish}[slot]() for slot in slots}
        self.path.write_bytes(self.glb.encode())
        for slot, key in slots.items():
            self.socket(slot, shown[slot][0])
            self.gun['slots'][slot].setdefault('placement', {})[key] = {'hide': [], 'show': shown[slot]}
            self.gun.setdefault('hide', []).extend(shown[slot])
        self.path.write_bytes(self.glb.encode())
        self.definition.write_text(json.dumps(self.gun, indent=2) + '\n')
