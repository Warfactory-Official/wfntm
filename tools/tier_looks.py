"""How a damage or durability part looks on its gun: pieces of the gun's own model, hidden until the part is fitted.

damage: a piece of dark metal with a line of the part's material. durability: the working parts, their own texture recoloured
in the material, a hair over the originals. Measures are mm in the resting gun's frame: x right, y up, -z to the muzzle.
"""
from __future__ import annotations

import json
from pathlib import Path

import numpy as np
from PIL import Image

LIFT = .35  # mm a recoloured face lies over the one it covers
RAMP = {'desh': ((34, 9, 9), (104, 24, 22), (186, 74, 66)), 'steel': ((58, 60, 66), (112, 115, 122), (196, 199, 206)),
        'wsteel': ((84, 84, 86), (146, 146, 148), (222, 222, 224)), 'bigmt': ((10, 34, 40), (28, 80, 92), (92, 160, 172)),
        'dura': ((16, 42, 32), (40, 98, 72), (126, 182, 150)), 'ferro': ((26, 27, 44), (58, 60, 92), (136, 138, 180)),
        'tcalloy': ((72, 76, 82), (134, 140, 148), (212, 216, 222)), 'iron': ((70, 66, 64), (138, 132, 128), (214, 208, 204)),
        'bronze': ((44, 26, 10), (112, 72, 34), (196, 146, 88))}


def ring(z0, z1, y, r, accent=False, n=8, hole=0):
    """{hole}: radius left open, where the gun's inside shows."""
    p = [(r * np.cos(a), y + r * np.sin(a)) for a in (np.arange(n) + .5) * 2 * np.pi / n]
    for a, b in zip(p, p[1:] + p[:1]):
        yield [(*b, z0), (*b, z1), (*a, z1), (*a, z0)], accent
        c, d = ((q[0] * hole / r, y + (q[1] - y) * hole / r) for q in (a, b))
        inner = (c, d) if hole else (c,)
        yield [*((*q, z0) for q in inner), (*b, z0), (*a, z0)], accent
        yield [(*c, z1), (*a, z1), *((*q, z1) for q in (b, d)[:1 + bool(hole)])], accent
        if hole:
            yield [(*c, z0), (*c, z1), (*d, z1), (*d, z0)], accent


def box(lo, hi, accent=False):
    x0, y0, z0, x1, y1, z1 = *lo, *hi
    v = ((x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0), (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1))
    for f in ((3, 2, 1, 0), (4, 5, 6, 7), (0, 1, 5, 4), (2, 3, 7, 6), (1, 2, 6, 5), (3, 0, 4, 7)):
        yield [v[i] for i in f], accent


def frame(z0, z1, x, y0, y1, side, below, above, accent=False):
    """A square band, {side}, {below} and {above} thick, open inside."""
    yield from box((-x, y0, z0), (side - x, y1, z1), accent)
    yield from box((x - side, y0, z0), (x, y1, z1), accent)
    yield from box((side - x, y0, z0), (x - side, y0 + below, z1), accent)
    yield from box((side - x, y1 - above, z0), (x - side, y1, z1), accent)


def brass(r, g, b):
    return (r - b > 51) & (b < .33 * r) | (r > 230) & (r > b)  # the wood is darker and has more blue


def gilt(r, g, b):
    return (r > 180) & (r - b > 100)  # the Lincoln's wood is redder than the Henry's


def grey(r, g, b):
    return (abs(r - b) < 31) & (abs(r - g) < 26)


# piece: the added faces. on: the moving part they are fixed to. finish: (node, z/y box or None, the pixels to recolour or
# None for all).
LOOKS = {
    'gun_uzi': {
        'piece': [*ring(-262, -212, 25, 13), *ring(-258, -255.5, 25, 13.6, True), *ring(-220, -217.5, 25, 13.6, True)],
        'finish': [('charging_handle_base', None, None)]},
    'gun_henry': {
        'piece': [f for z in (-300, -60) for f in (*box((-15, 33, z), (15, 89, z + 16)),
                                                  *box((-15.6, 32.4, z + 6), (15.6, 89.6, z + 10), True))],
        'finish': [('gun', None, brass), ('hammer_base', None, None), ('charging handle_base', None, None)]},
    'gun_g3': {
        'piece': [*ring(-452, -396, 0, 12.5), *(f for z in (-448, -438, -404) for f in ring(z, z + 4, 0, 13.2, True))],
        'finish': [('rifle', (-30, 280, -60, 40), grey), ('bolt', None, None), ('selector', None, None),
                   ('charging handle', None, None)]},
    'gun_heavy_revolver': {
        'piece': [*box((-6.5, 27, -150), (6.5, 39, -76)), *box((-6.9, 31, -146), (6.9, 33.5, -80), True)],
        'finish': [('cylinder_finish_base', None, None), ('hammer_finish_base', None, None)]},
    'gun_panzerschreck': {
        'piece': [f for z in (-600, -420, 430) for f in (*ring(z, z + 34, 0, 66, n=12), *ring(z + 12, z + 22, 0, 67.5, True, 12))],
        'finish': [('tube', (-150, 290, -215, -95), None)]},
    'gun_laser_pistol': {
        'piece': [*box((-46, 54, -62), (46, 82, -4), True),
                  *(f for z in range(-64, -8, 11) for f in box((-49, 51, z), (49, 85, z + 5)))],
        'finish': [('charging handle_finish_base', None, None), ('battery_finish_base', None, None)]},
    'gun_pepperbox': {
        'on': 'cylinder',
        'piece': [f for z in (-144, -62) for f in (*ring(z, z + 22, 0, 23.6, n=12), *ring(z + 8, z + 14, 0, 24.1, True, 12))],
        'finish': [('hammer', None, None), ('trigger', None, None), ('grip', (-172, 14, -35, 35), None)]},
    'gun_light_revolver': {
        'on': 'chamber',
        'piece': [*box((-6.5, 3, -138), (6.5, 17, -58)), *box((-6.9, 8, -134), (6.9, 10.5, -62), True)],
        'finish': [('drum_finish_base', None, None), ('hammer_finish_base', None, None)]},
    'gun_greasegun': {
        'piece': [*ring(-232, -166, 0, 14), *(f for z in (-226, -216, -178) for f in ring(z, z + 4, 0, 14.8, True))],
        'finish': [('charging handle_base', None, None), ('flap', None, None)]},
    'gun_maresleg': {
        'piece': [f for z in (-128, -104) for f in (*box((-10.5, 14.5, z), (10.5, 47.5, z + 13)),
                                                   *box((-11, 14, z + 4.5), (11, 48, z + 8.5), True))],
        'finish': [('charging handle', None, None), ('gun', (90, 192, -25, 60), grey)]},
    'gun_flaregun': {
        'on': 'chamber',
        'piece': [*ring(-110, -84, 52.5, 17.4, n=12, hole=13), *(f for z in (-107, -90) for f in ring(z, z + 3, 52.5, 18, True, 12, 13))],
        'finish': [('hammer', None, None), ('gun', (28, 44, 36, 70), None)]},
    'gun_congolake': {
        'piece': [*ring(-232, -190, 198, 29.3, n=12), *(f for z in (-226, -202) for f in ring(z, z + 6, 198, 30, True, 12))],
        'finish': [('bolt', None, None), ('loop mesh', None, None), ('pomp', None, grey)]},
    'gun_flamer': {
        'piece': [*ring(-248, -170, 0, 40, n=12),
                  *(f for i, z in enumerate(range(-244, -174, 14)) for f in ring(z, z + 7, 0, 45, i % 2 == 0, 12))]},
    'gun_carbine': {
        'piece': [*box((-13, 42, -400), (13, 70, -362)), *box((-13.6, 41.4, -388), (13.6, 70.6, -374), True)],
        'finish': [('charging handle', None, None)]},
    'gun_star_f': {
        'piece': [*box((-7.5, 33, -101), (7.5, 45, -64.5)), *box((-7.9, 37, -98), (7.9, 39.5, -67), True)],
        'finish': [('hammer', None, None), ('charging handle', None, None)]},
    'gun_g3_zebra': {
        'piece': [*ring(-406, -352, 0, 12.5), *(f for z in (-402, -392, -360) for f in ring(z, z + 4, 0, 13.2, True))],
        'finish': [('rifle', (-30, 280, -60, 40), grey), ('bolt', None, None), ('selector', None, None),
                   ('charging handle', None, None)]},
    'gun_amat': {
        'piece': [*ring(-548, -484, 37, 19), *(f for z in (-540, -500) for f in ring(z, z + 8, 37, 20, True))],
        'finish': [('bolt', None, None), ('gun', (-36, 32, 5, 85), None)]},
    'gun_quadro': {
        'piece': [*frame(-160, -122, 82, 144, 305, 12, 12, 12), *frame(-147, -135, 84, 142, 307, 12, 12, 12, True)],
        'finish': [('launcher', (-265, 20, -20, 142), None)]},
    'gun_missile_launcher': {
        'on': 'front',
        'piece': [f for z in (-330, -262) for f in (*frame(z, z + 30, 71, 20, 139, 25, 25, 4),
                                                   *frame(z + 10, z + 20, 72.5, 18.5, 140.5, 25, 25, 4, True))],
        'finish': [('launcher_finish_base', (470, 606, -70, 230), None), ('launcher_finish_base', (-200, -60, 0, 160), None)]},
    'gun_tesla_cannon': {
        'on': 'extension',
        'piece': [*ring(-462, -422, 0, 74, n=12, hole=58), *(f for z in (-455, -437) for f in ring(z, z + 8, 0, 77, True, 12, 58))],
        'finish': [('cog', None, None), ('capacitor', None, None)]},
    'gun_laser_pistol_pew_pew': {
        'piece': [*box((-46, 54, -36), (46, 82, -1), True), *(f for z in range(-38, 0, 11) for f in box((-49, 51, z), (49, 85, z + 5)))],
        'finish': [('charging handle', None, None), ('battery', None, None)]},
    'gun_stg77': {
        'on': 'barrel',
        'piece': [*ring(-268, -206, 0, 14), *(f for z in (-262, -252, -216) for f in ring(z, z + 4, 0, 14.8, True))],
        'finish': [('charging handle', None, None), ('lever', None, None), ('bolt', None, None), ('gun', (-140, 14, -38, 22), grey)]},
    'gun_fatman': {
        'piece': [f for z in (246, 336) for f in (*frame(z, z + 30, 91, -4, 109, 6, 6, 6),
                                                 *frame(z + 10, z + 20, 92.5, -5.5, 110.5, 6, 6, 6, True))],
        'finish': [('piston', None, None), ('charging handle', None, None)]},
    'gun_tau': {
        'piece': [*ring(-262, -222, 0, 72, n=12, hole=58), *(f for z in (-256, -236) for f in ring(z, z + 8, 0, 74, True, 12, 58))],
        'finish': [('rotor', None, None)]},
    'gun_lasrifle': {
        'piece': [f for z in (-456, -370) for f in (*ring(z, z + 28, 63, 25.4), *ring(z + 10, z + 18, 63, 26, True))],
        'finish': [('charging handle', None, None), ('battery', None, None)]},
    'gun_autoshotgun': {
        'piece': [*ring(-428, -380, 59.5, 34), *(f for z in (-422, -391) for f in ring(z, z + 5, 59.5, 35, True))],
        'finish': [('gun', (90, 400, -8, 170), None)]},
    'gun_autoshotgun_shredder': {
        'piece': [*ring(-472, -418, 66, 37.4), *(f for z in (-465, -430) for f in ring(z, z + 5, 66, 38.5, True))],
        'finish': [('gun', (100, 440, -8, 188), None)]},
    'gun_spas12': {
        'piece': [f for z in (-862, -800) for f in (*box((-20, 88, z), (20, 168, z + 20)), *box((-20.7, 87.3, z + 7), (20.7, 168.7, z + 13), True))],
        'finish': [('bolt', None, None), ('pomp', None, None)]},
    'gun_liberator': {
        'on': 'chamber',
        'piece': [f for z in (-264, -160) for f in (*box((-23, -3, z), (23, 43, z + 24)), *box((-23.7, -3.7, z + 9), (23.7, 43.7, z + 15), True))],
        'finish': [('charging handle', None, None), ('chamber', (-60, 4, -30, 66), None)]},
    'gun_am180': {
        'piece': [*ring(-376, -296, 69, 9.5), *(f for i, z in enumerate(range(-372, -298, 9)) for f in ring(z, z + 4, 69, 14, i % 3 == 1))],
        'finish': [('bolt', None, None), ('trigger', None, None)]},
    'gun_mk108': {
        'on': 'chamber',
        'piece': [*ring(-444, -336, 0, 27.5), *(f for i, z in enumerate(range(-440, -340, 14)) for f in ring(z, z + 6, 0, 34, i % 3 == 0))],
        'finish': [('cover', None, None), ('chamber', None, None)]},
    'gun_m2': {
        'on': 'barrel',
        'piece': [*ring(-540, -462, 336.5, 32), *(f for z in (-530, -480) for f in ring(z, z + 8, 336.5, 33.5, True))],
        'finish': [('cover', None, None), ('bolt', None, None), ('handle', None, None), ('butterfly', None, None)]},
    'gun_minigun': {
        'on': 'chamber',
        'piece': [f for z in (-236, -176) for f in (*ring(z, z + 24, 0, 55, n=12), *ring(z + 8, z + 16, 0, 56.5, True, 12))],
        'finish': [('chamber_finish_base', (-120, 70, -60, 60), None)]},
    'gun_lag': {
        'on': 'slide',
        'piece': [*box((-8, -20, -256), (8, -5.5, -150)), *box((-8.6, -15.5, -250), (8.6, -12, -156), True)],
        'finish': [('slide', None, None), ('hammer', None, None)]},
}
# the same shape under other part names
LOOKS['gun_henry_lincoln'] = {'piece': LOOKS['gun_henry']['piece'],
                              'finish': [('gun', None, gilt), ('hammer', None, None), ('charging handle', None, None)]}
LOOKS['gun_light_revolver_atlas'] = {**LOOKS['gun_light_revolver'], 'finish': [('drum', None, None), ('hammer', None, None)]}
LOOKS['gun_flamer_topaz'] = LOOKS['gun_flamer']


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
    brushed = .5 + noise.uniform(-.12, .12, (16, 16)) + noise.uniform(-.1, .1, (16, 1))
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

    def piece(self) -> list[str]:
        on = LOOKS[self.gun_id].get('on')
        root = self.glb.slot(on) if on else next(i for i, n in enumerate(self.glb.nodes)
                                                 if n.get('extras', {}).get('mineassaultRole') == 'root')
        into = np.linalg.inv(self.scene.world[root])
        p, uv = [], []
        for corners, accent in LOOKS[self.gun_id]['piece']:
            c = np.array(corners, float)
            a, b = sorted(range(3), key=lambda i: -np.ptp(c[:, i]))[:2]
            flat = np.minimum((c[:, (a, b)] - c[:, (a, b)].min(0)) / 32, 1) * (.48, .96) + (.51 if accent else .01, .02)
            for i in range(1, len(c) - 1):
                p.extend(c[j] / self.mm for j in (0, i, i + 1))
                uv.extend(flat[j] for j in (0, i, i + 1))
        p = np.asarray(p) @ into[:3, :3].T + into[:3, 3]
        self.mesh('tier_damage', root, {}, p, uv, self.texture(f'tier_{self.material}', piece_texture(self.material)))
        return ['tier_damage']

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
        shown = {slot: {'damage': self.piece, 'durability': self.finish}[slot]() for slot in slots}
        self.path.write_bytes(self.glb.encode())
        for slot, key in slots.items():
            self.socket(slot, shown[slot][0])
            self.gun['slots'][slot].setdefault('placement', {})[key] = {'hide': [], 'show': shown[slot]}
            self.gun.setdefault('hide', []).extend(shown[slot])
        self.path.write_bytes(self.glb.encode())
        self.definition.write_text(json.dumps(self.gun, indent=2) + '\n')
