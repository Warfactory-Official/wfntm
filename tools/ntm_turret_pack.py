#!/usr/bin/env python3
"""NTM turrets -> CombinedAssault emplacement pack `wfntm_turrets` (glb + controller script per model).

  ntm_turret_pack.py <NTM-Continuum>/src/main/resources

Geometry: NTM OBJ groups in renderer units (1 = 1 block), turned so the gun points +Z (CA frame): pad turrets
(gun +X) by -90 deg about Y, Arty / HIMARS (gun -Z) by 180 deg. Pivots / spin axes / recoil / rocket slots = the
NTM RenderTurret* emitters. Colliders: base = octagonal prism `main` here (apothem = base half-width; CoACD pieces
of a round base => off-centre support polygon); upper part = CA `tools/gen_hulls.py --pack --nodes <all but base>`.
Vehicle + weapon defs are hand-kept JSON beside the models; this writes models, textures, scripts, controllers.
"""
import json
import math
import shutil
import struct
import sys
from pathlib import Path

import numpy as np

WFNTM = Path(__file__).resolve().parents[1]
PACK = WFNTM / 'src/main/resources/combinedassault_packs/wfntm_turrets'
NS = 'wfntm'
PART = 'turret'
TEX = 'textures/models/turrets/'

ROT_PAD = -90.0
ROT_ARTY = 180.0

# Richard: rack slot k -> k+1 offset in the launcher frame (renderer chain); 17 rounds
RICHARD_FIRST = (0.0, 0.375, 0.1875)
RICHARD_ROW_BREAK = {2, 6, 9, 13}


def rot_y(deg):
    a = math.radians(deg)
    c, s = math.cos(a), math.sin(a)
    return np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]])


def richard_slots():
    at, out = np.array(RICHARD_FIRST), []
    for i in range(17):
        if i > 0:
            last = i - 1
            at = at + (np.array([0, -0.1875, 0.1875 * 2 + 0.09375]) if last in RICHARD_ROW_BREAK
                       else np.array([0, 0, -0.1875]))
        out.append(at.copy())
    return out


# node: (name, obj, group, texture, children); frame kinds: body / part / pitch / spin / slide
# pivot = NTM frame point the node turns about; geometry below it is offset by -pivot
PAD_BASE = ('base', 'turret_chekhov', 'Base', 'base')


def pad(obj, carriage, carriage_tex, pivot, gun, gun_tex, spins=(), extra=(), base=PAD_BASE):
    return {'rot': ROT_PAD, 'base': base,
            'carriage': (carriage[0], carriage[1], carriage_tex),
            'pivot': (0.0, pivot, 0.0),
            'gun': [(g, obj, g, gun_tex) for g in gun],
            'spins': spins, 'extra': extra}


TURRETS = {
    'chekhov': pad('turret_chekhov', ('turret_chekhov', 'Carriage'), 'carriage', 1.5, ['Body'], 'chekhov',
                   spins=[('barrels', 'turret_chekhov', 'Barrels', 'chekhov_barrels', (0.0, 1.5, 0.0), 1)]),
    'jeremy': pad('turret_jeremy', ('turret_chekhov', 'Carriage'), 'carriage', 1.5, ['Gun'], 'jeremy'),
    'tauon': pad('turret_tauon', ('turret_chekhov', 'Carriage'), 'carriage', 1.5, ['Cannon'], 'tauon',
                 spins=[('rotor', 'turret_tauon', 'Rotor', 'tauon', (0.0, 1.375, 0.0), 1)]),
    'richard': pad('turret_richard', ('turret_chekhov', 'Carriage'), 'carriage', 1.5, ['Launcher'], 'richard',
                   extra=[('missile_%d' % i, 'turret_richard', 'MissileLoaded', 'richard', tuple(o))
                          for i, o in enumerate(richard_slots())]),
    'howard': pad('turret_howard', ('turret_howard', 'Carriage'), 'carriage_ciws', 2.25, ['Body'], 'howard',
                  spins=[('barrels_top', 'turret_howard', 'BarrelsTop', 'howard_barrels', (0.0, 2.5, 0.0), 1),
                         ('barrels_bottom', 'turret_howard', 'BarrelsBottom', 'howard_barrels', (0.0, 2.0, 0.0), -1)]),
    'howard_damaged': pad('turret_howard_damaged', ('turret_howard_damaged', 'Carriage'), 'rusted/carriage_ciws',
                          2.25, ['Body'], 'rusted/howard',
                          spins=[('barrels_top', 'turret_howard_damaged', 'BarrelsTop', 'rusted/howard_barrels',
                                  (0.0, 2.5, 0.0), 1),
                                 ('barrels_bottom', 'turret_howard_damaged', 'BarrelsBottom', 'rusted/howard_barrels',
                                  (0.0, 2.0, 0.0), -1)],
                          base=('base', 'turret_chekhov', 'Base', 'rusted/base')),
    'maxwell': pad('turret_microwave', ('turret_howard', 'Carriage'), 'carriage_ciws', 1.5, ['Microwave'], 'maxwell'),
    'fritz': pad('turret_fritz', ('turret_chekhov', 'Carriage'), 'carriage', 1.5, ['Gun'], 'fritz'),
}

# Sentry: gun +Z already; pivot (0, 1.25, 0); barrels recoil along -Z
SENTRY = {'rot': 0.0, 'base': ('base', 'turret_sentry', 'Base', 'sentry'),
          'carriage': ('turret_sentry', 'Pivot', 'sentry'), 'pivot': (0.0, 1.25, 0.0),
          'gun': [('Body', 'turret_sentry', 'Body', 'sentry'), ('Drum', 'turret_sentry', 'Drum', 'sentry')],
          'slides': [('barrel_l', 'turret_sentry', 'BarrelL', 'sentry'), ('barrel_r', 'turret_sentry', 'BarrelR', 'sentry')],
          'spins': (), 'extra': ()}
TURRETS['sentry'] = SENTRY

TURRETS['arty'] = {'rot': ROT_ARTY, 'base': ('base', 'turret_arty', 'Base', 'arty'),
                   'carriage': ('turret_arty', 'Carriage', 'arty'), 'pivot': (0.0, 3.0, 0.0),
                   'gun': [('Cannon', 'turret_arty', 'Cannon', 'arty')],
                   'slides': [('barrel', 'turret_arty', 'Barrel', 'arty')], 'spins': (), 'extra': ()}

TURRETS['himars'] = {'rot': ROT_ARTY, 'base': ('base', 'turret_arty', 'Base', 'arty'),
                     'carriage': ('turret_himars', 'Carriage', 'himars'), 'pivot': (0.0, 2.25, 2.0),
                     'gun': [('Launcher', 'turret_himars', 'Launcher', 'himars')],
                     # crane carries the pod: one tube + caps set per rocket type
                     'slides': [('crane', 'turret_himars', 'Crane', 'himars')],
                     'spins': (), 'extra': ()}
# NTM ItemAmmoHIMARS.HIMARSRocketType: enum name -> (texture, modelType 0 = 6 tubes, 1 = single)
HIMARS_TYPES = {'small': ('himars_standard', 0), 'small_he': ('himars_standard_he', 0),
                'small_wp': ('himars_standard_wp', 0), 'small_tb': ('himars_standard_tb', 0),
                'small_lava': ('himars_standard_lava', 0), 'small_mini_nuke': ('himars_standard_mini_nuke', 0),
                'large': ('himars_single', 1), 'large_tb': ('himars_single_tb', 1)}

# bolt sockets: (x, y, z) NTM turret frame before the turn, relative to the pivot; muzzle = barrel length along gun
BOLTS = {
    'chekhov': [(3.5, 0, 0)], 'jeremy': [(4.25, 0, 0)], 'tauon': [(1.9375, 0, 0)], 'richard': [(1.25, 0, 0)],
    'howard': [(3.25, 0.25, 0), (3.25, -0.25, 0)], 'howard_damaged': [(3.25, 0.25, 0), (3.25, -0.25, 0)],
    'maxwell': [(2.125, 0.5, 0)], 'fritz': [(2.25, 0, 0)],
    # sentry / arty / himars: frames already gun-forward (sentry +Z, arty / himars -Z before the turn)
    'sentry': [(0.125, 0.25, 1.25), (-0.125, 0.25, 1.25)],
    'arty': [(0, 0, -9.0)], 'himars': [(0, 0.75, -2.5)],
}
# weak-point parts carried by the gun (CA part frames under `head`, pitch with it): part id -> {OBJ group: components}
# components = Obj.components order; None = whole group. Sight sits on the sensor's front face.
CHEKHOV_WEAK = {'sensor': {'Body': [10, 11, 12, 13, 22]}, 'magazine': {'Body': [1, 2, 8, 9] + list(range(14, 22))}}
HOWARD_WEAK = {'sensor': {'Body': [7, 8, 9, 10, 11, 12]}, 'magazine': {'Body': [4, 13]}}
WEAK = {
    'chekhov': CHEKHOV_WEAK,
    'jeremy': {'sensor': {'Gun': [5]}, 'magazine': {'Gun': [1, 7]}},
    'tauon': {'sensor': {'Cannon': [9]}, 'electrical': {'Cannon': [5, 6, 23, 24]}},
    'richard': {'sensor': {'Launcher': [0]}},
    'howard': HOWARD_WEAK, 'howard_damaged': HOWARD_WEAK,
    'maxwell': {'sensor': {'Microwave': [19, 20]}, 'electrical': {'Microwave': [9, 15, 18, 22]}},
    'fritz': {'sensor': {'Gun': [19, 20]}, 'magazine': {'Gun': [2, 5, 6, 8, 14, 34, 35, 36, 37, 38]}},
    'sentry': {'sensor': {'Body': [4, 5]}, 'magazine': {'Drum': None}},
}
# HIMARS: pods ride a `magazine` frame under the crane

# sight: operator / remote camera, relative to the pivot, same frame as BOLTS; WEAK sensor wins
SIGHTS = {'sentry': (0, 0.5, 0.5), 'arty': (0, 1.2, -1.0), 'himars': (0, 2.0, 1.0)}
DEFAULT_SIGHT = (0.4, 0.9, 0)

SPIN_DEG_PER_TICK = 45.0


class Obj:
    def __init__(self, path):
        self.v, self.vt, self.vn, self.groups = [], [], [], {}
        cur = None
        for line in path.open():
            p = line.split()
            if not p:
                continue
            if p[0] == 'v':
                self.v.append([float(x) for x in p[1:4]])
            elif p[0] == 'vt':
                self.vt.append([float(x) for x in p[1:3]])
            elif p[0] == 'vn':
                self.vn.append([float(x) for x in p[1:4]])
            elif p[0] in ('o', 'g'):
                cur = p[1]
                self.groups.setdefault(cur, [])
            elif p[0] == 'f':
                corners = [tuple(int(i) - 1 if i else -1 for i in (t.split('/') + ['', ''])[:3]) for t in p[1:]]
                for k in range(1, len(corners) - 1):
                    self.groups[cur].append((corners[0], corners[k], corners[k + 1]))

    def components(self, group):
        """Vertex-position-connected triangle index lists, in order of each set's first triangle."""
        tris = self.groups[group]
        parent = {}

        def find(a):
            while parent.setdefault(a, a) != a:
                parent[a] = parent[parent[a]]
                a = parent[a]
            return a

        key = lambda i: tuple(np.round(self.v[i], 4))
        for t in tris:
            ks = [key(c[0]) for c in t]
            for k in ks[1:]:
                parent[find(k)] = find(ks[0])
        out = {}
        for i, t in enumerate(tris):
            out.setdefault(find(key(t[0][0])), []).append(i)
        return list(out.values())

    def mesh(self, group, rot, offset, tris=None):
        """(positions, normals, uvs) flat arrays: turned by rot, moved by -offset (turned); tris = index subset."""
        tris = self.groups[group] if tris is None else [self.groups[group][i] for i in tris]
        pos, nor, uv = [], [], []
        off = rot @ np.array(offset)
        for tri in tris:
            for vi, ti, ni in tri:
                pos.append(rot @ np.array(self.v[vi]) - off)
                nor.append(rot @ np.array(self.vn[ni]) if ni >= 0 else [0, 1, 0])
                u, v = self.vt[ti] if ti >= 0 else (0, 0)
                uv.append([u, 1 - v])
        return np.array(pos, np.float32), np.array(nor, np.float32), np.array(uv, np.float32)


class Gltf:
    def __init__(self):
        self.doc = {'asset': {'version': '2.0', 'extras': {'staged_by': 'wfntm tools/ntm_turret_pack.py'}},
                    'scene': 0, 'scenes': [{'nodes': []}], 'nodes': [], 'meshes': [], 'accessors': [],
                    'bufferViews': [], 'buffers': [{}], 'materials': [], 'textures': [], 'images': [],
                    'samplers': [{'magFilter': 9728, 'minFilter': 9728}]}
        self.blob = bytearray()
        self.materials = {}

    def view(self, data, target):
        self.blob += b'\0' * (-len(self.blob) % 4)
        self.doc['bufferViews'].append({'buffer': 0, 'byteOffset': len(self.blob), 'byteLength': len(data),
                                        'target': target})
        self.blob += data
        return len(self.doc['bufferViews']) - 1

    def accessor(self, arr, kind, minmax=False):
        a = {'bufferView': self.view(arr.tobytes(), 34962), 'componentType': 5126, 'count': len(arr), 'type': kind}
        if minmax:
            a['min'] = arr.min(axis=0).tolist()
            a['max'] = arr.max(axis=0).tolist()
        self.doc['accessors'].append(a)
        return len(self.doc['accessors']) - 1

    def material(self, texture):
        if texture not in self.materials:
            rl = f'{NS}:{TEX}{texture}.png' if not texture.startswith('../') else f'{NS}:textures/models/{texture[3:]}.png'
            self.doc['images'].append({'mimeType': 'image/png', 'name': texture.split('/')[-1],
                                       'extras': {'resourceLocation': rl}})
            self.doc['textures'].append({'source': len(self.doc['images']) - 1, 'sampler': 0})
            self.doc['materials'].append({'name': texture.split('/')[-1], 'pbrMetallicRoughness': {
                'baseColorTexture': {'index': len(self.doc['textures']) - 1}, 'metallicFactor': 0,
                'roughnessFactor': 1}, 'alphaMode': 'MASK'})
            self.materials[texture] = len(self.doc['materials']) - 1
        return self.materials[texture]

    def node(self, name, parent=None, translation=None, extras=None, mesh=None):
        n = {'name': name}
        if translation is not None and any(abs(t) > 1e-9 for t in translation):
            n['translation'] = [float(t) for t in translation]
        if extras:
            n['extras'] = extras
        if mesh is not None:
            n['mesh'] = mesh
        self.doc['nodes'].append(n)
        i = len(self.doc['nodes']) - 1
        if parent is None:
            self.doc['scenes'][0]['nodes'].append(i)
        else:
            self.doc['nodes'][parent].setdefault('children', []).append(i)
        return i

    def mesh_node(self, name, parent, obj, group, texture, rot, offset, translation=None, extras=None, tris=None):
        pos, nor, uv = obj.mesh(group, rot, offset, tris)
        prim = {'attributes': {'POSITION': self.accessor(pos, 'VEC3', True), 'NORMAL': self.accessor(nor, 'VEC3'),
                               'TEXCOORD_0': self.accessor(uv, 'VEC2')}, 'material': self.material(texture)}
        self.doc['meshes'].append({'name': name, 'primitives': [prim]})
        return self.node(name, parent, translation, extras, len(self.doc['meshes']) - 1)

    def collider(self, name, parent, faces, data):
        """Convex solid, one primitive per face (polygon fan)."""
        prims = []
        for f in faces:
            tri = np.array([p for k in range(1, len(f) - 1) for p in (f[0], f[k], f[k + 1])], np.float32)
            prims.append({'attributes': {'POSITION': self.accessor(tri, 'VEC3', True)}})
        self.doc['meshes'].append({'name': name, 'primitives': prims})
        return self.node(name, parent, None, {'combinedassaultRole': 'collider', 'gemrenderHidden': True,
                                              'combinedassault': data}, len(self.doc['meshes']) - 1)

    def write(self, path):
        doc = self.doc
        doc['buffers'][0] = {'byteLength': len(self.blob)}
        text = json.dumps(doc, separators=(',', ':')).encode()
        text += b' ' * (-len(text) % 4)
        blob = bytes(self.blob) + b'\0' * (-len(self.blob) % 4)
        with path.open('wb') as f:
            f.write(struct.pack('<III', 0x46546C67, 2, 28 + len(text) + len(blob)))
            f.write(struct.pack('<II', len(text), 0x4E4F534A) + text + struct.pack('<II', len(blob), 0x004E4942) + blob)


def socket(g, name, parent, at, role, extras=None):
    e = {'combinedassaultRole': role, 'gemrenderHidden': True}
    if role in ('bolt', 'sight', 'view'):
        e['combinedassaultInterface'] = PART
    if extras:
        e.update(extras)
    return g.node(name, parent, at, e)


def octagon(pos):
    """Prism faces (outward CCW) around `pos`: apothem = max |x|, |z|; y = its span."""
    a = float(np.max(np.abs(pos[:, [0, 2]])))
    y0, y1 = float(pos[:, 1].min()), float(pos[:, 1].max())
    r = a / math.cos(math.pi / 8)
    ring = [(r * math.cos(math.pi / 8 * (2 * k + 1)), r * math.sin(math.pi / 8 * (2 * k + 1))) for k in range(8)]
    faces = [[(x, y1, z) for x, z in reversed(ring)], [(x, y0, z) for x, z in ring]]
    for k in range(8):
        (x0, z0), (x1, z1) = ring[k], ring[(k + 1) % 8]
        faces.append([(x0, y0, z0), (x0, y1, z0), (x1, y1, z1), (x1, y0, z1)])
    return faces


def build(tid, spec, objs, limits):
    rot = rot_y(spec['rot'])
    g = Gltf()
    root = g.node(tid, extras={'asset': f'NTM turret {tid}', 'combinedassaultRole': 'body',
                               'source': 'HBM NTM (Continuum) ' + spec['base'][1] + '.obj'})
    name, obj, group, tex = spec['base']
    g.mesh_node(name, root, objs[obj], group, tex, rot, (0, 0, 0))
    g.collider('collider_base', root, octagon(objs[obj].mesh(group, rot, (0, 0, 0))[0]), {'main': True, 'name': 'base'})
    cobj, cgroup, ctex = spec['carriage']
    mount = g.node('mount', root, extras={'combinedassaultRole': 'part', 'combinedassaultInterface': PART})
    g.mesh_node('carriage', mount, objs[cobj], cgroup, ctex, rot, (0, 0, 0))
    pivot = np.array(spec['pivot'])
    head = g.node('head', mount, rot @ pivot, {'combinedassaultRole': 'pitch', 'combinedassaultInterface': PART,
                                               'combinedassault': {'x_rot_min': -limits[0], 'x_rot_max': limits[1]}})
    weak = {}
    for pid, groups in WEAK.get(tid, {}).items():
        weak[pid] = {}
        for grp, sel in groups.items():
            o = objs[next(x[1] for x in spec['gun'] if x[2] == grp)]
            weak[pid][grp] = list(range(len(o.groups[grp]))) if sel is None \
                else sorted(i for k in sel for i in o.components(grp)[k])
    taken = {}
    for groups in weak.values():
        for grp, tris in groups.items():
            taken.setdefault(grp, set()).update(tris)
    for name, obj, group, tex in spec['gun']:
        rest = [i for i in range(len(objs[obj].groups[group])) if i not in taken.get(group, ())]
        if rest:
            g.mesh_node(name.lower(), head, objs[obj], group, tex, rot, pivot, tris=rest)
    sight = rot @ np.array(SIGHTS.get(tid, DEFAULT_SIGHT))
    for pid, groups in weak.items():
        frame = g.node(pid, head, extras={'combinedassaultRole': 'part', 'combinedassaultInterface': pid})
        for k, (grp, tris) in enumerate(groups.items()):
            _, obj, _, tex = next(x for x in spec['gun'] if x[2] == grp)
            g.mesh_node(f'{pid}_mesh{k}', frame, objs[obj], grp, tex, rot, pivot, tris=tris)
            if pid == 'sensor':
                pos = objs[obj].mesh(grp, rot, pivot, tris)[0]
                lo, hi = pos.min(axis=0), pos.max(axis=0)
                sight = np.array([(lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2, hi[2] + 0.03])
    for name, obj, group, tex, axis, _ in spec['spins']:
        at = np.array(axis)
        s = g.node(name, head, rot @ (at - pivot))
        g.mesh_node(name + '_mesh', s, objs[obj], group, tex, rot, at)
    for name, obj, group, tex in spec.get('slides', ()):
        s = g.node(name, head)
        g.mesh_node(name + '_mesh', s, objs[obj], group, tex, rot, pivot)
        if name == 'crane':
            rack = g.node('magazine', s, extras={'combinedassaultRole': 'part', 'combinedassaultInterface': 'magazine'})
            for rtype, (rtex, model) in HIMARS_TYPES.items():
                pod = g.node('pod_' + rtype, rack)
                tex = '../projectiles/' + rtex
                g.mesh_node('tube_' + rtype, pod, objs[obj], 'TubeSingle' if model else 'TubeStandard', tex, rot, pivot)
                caps = ['CapSingle'] if model else ['CapStandard%d' % (i + 1) for i in range(6)]
                for i, cap in enumerate(caps):
                    g.mesh_node('cap_%s_%d' % (rtype, i), pod, objs[obj], cap, tex, rot, pivot)
    for name, obj, group, tex, offset in spec['extra']:
        # Richard rack: MissileLoaded drawn at each slot offset of the launcher frame
        g.mesh_node(name, head, objs[obj], group, tex, rot, pivot - np.array(offset))
    for i, b in enumerate(BOLTS[tid]):
        socket(g, f'socket_bolt_{PART}_{i}', head, rot @ np.array(b), 'bolt', {'combinedassault': {'index': i}})
    socket(g, f'socket_sight_{PART}', head, sight, 'sight')
    socket(g, f'socket_view_{PART}', head, sight, 'view')
    top = max(np.max(np.abs(objs[spec['base'][1]].v), axis=0)[1], pivot[1] + 1)
    socket(g, 'socket_camera', root, (0, top + 2.5, 0), 'camera')
    socket(g, 'socket_camera_zoomed', root, (0, top + 2.5, 0), 'camera_zoomed')
    socket(g, 'socket_center_of_mass', root, (0, 0.5, 0), 'center_of_mass')
    return g


# NTM elevation / depression per turret (TE getters) -> CA x_rot window (up = negative)
LIMITS = {'chekhov': (45, 30), 'jeremy': (30, 45), 'tauon': (35, 35), 'richard': (25, 25), 'howard': (90, 50),
          'howard_damaged': (90, 50), 'maxwell': (40, 35), 'fritz': (45, 30), 'sentry': (20, 20), 'arty': (90, 30),
          'himars': (60, 0)}


def script(tid, spec):
    lines = [f'// wfntm {tid} (tools/ntm_turret_pack.py): NTM RenderTurret* motion on CA part state.',
             'function updateBones(context) {',
             '    var builder = createPoseBuilder();',
             f'    builder.setRotation("mount", 0, -context.getPartYRot("{PART}"), 0);',
             f'    builder.setRotation("head", context.getPartXRot("{PART}"), 0, 0);']
    if spec['spins']:
        # no spin_up => 1 always: turn only while firing (NTM: while it has a target)
        lines += [f'    var rate = context.getWeaponSpin("{PART}", 0);',
                  f'    if (rate >= 1 && context.getWeaponShotSeconds("{PART}", 0) > 0.5) rate = 0;',
                  f'    var spin = context.getFloat("spin", 0) + rate * {SPIN_DEG_PER_TICK} * 20 * context.frameSeconds();',
                  '    spin = spin % 360;', '    context.setFloat("spin", spin);']
        for name, *_, sign in spec['spins']:
            lines.append(f'    builder.setRotation("{name}", 0, 0, {sign} * spin);')
    if tid == 'richard':
        lines.append(f'    var loaded = context.getWeaponRemainAmmo("{PART}", 0);')
        lines.append('    for (var i = 0; i < 17; i++) context.setBoneVisible("missile_" + i, i < loaded);')
    if tid == 'sentry':
        # NTM: barrel snaps back 0.5/tick to 1, returns 0.25/tick; shots alternate L / R
        lines += [f'    var t = context.getWeaponShotSeconds("{PART}", 0) * 20;',
                  f'    var shots = context.getWeaponShots("{PART}", 0);',
                  '    var back = t < 2 ? t * 0.5 : Math.max(0, 1 - (t - 2) * 0.25);',
                  '    builder.setTranslation(shots % 2 == 1 ? "barrel_l" : "barrel_r", 0, 0, -0.5 * back);']
    if tid == 'arty':
        # NTM: recoils 0.5/tick to 1, creeps back 0.05/tick; x 2.5 blocks
        lines += [f'    var t = context.getWeaponShotSeconds("{PART}", 0) * 20;',
                  '    var back = t < 2 ? t * 0.5 : Math.max(0, 1 - (t - 2) * 0.05);',
                  '    builder.setTranslation("barrel", 0, 0, -2.5 * back);']
    if tid == 'himars':
        # NTM crane: 80 ticks out (5 blocks back), pod swap, 80 back; caps = rockets left
        lines += [f'    var r = context.getWeaponReload("{PART}", 0);',
                  '    var out = r <= 0 ? 0 : r < 0.5 ? r * 2 : (1 - r) * 2;',
                  '    builder.setTranslation("crane", 0, 0, 5 * out);',
                  f'    var left = context.getWeaponRemainAmmo("{PART}", 0);',
                  f'    var round = context.getWeaponRound("{PART}", 0);',
                  '    var loaded = round.indexOf("227mm/") >= 0 ? round.substring(round.indexOf("227mm/") + 6) : "";',
                  f'    var types = {json.dumps({k: 1 if m else 6 for k, (_, m) in HIMARS_TYPES.items()})};',
                  '    for (var t in types) {',
                  '        context.setBoneVisible("pod_" + t, t == loaded);',
                  '        for (var i = 0; i < types[t]; i++) context.setBoneVisible("cap_" + t + "_" + i, t == loaded && i < left);',
                  '    }']
    lines += ['    return builder;', '}', '']
    return '\n'.join(lines)


def main():
    res = Path(sys.argv[1])
    models = res / 'assets/hbm/models/turrets'
    objs = {p.stem: Obj(p) for p in models.glob('*.obj')}
    out_models = PACK / 'assets' / NS / 'models' / PART
    out_scripts = PACK / 'assets' / NS / 'scripts'
    out_ctl = PACK / 'assets' / NS / 'animation_controllers'
    for d in (out_models, out_scripts, out_ctl):
        d.mkdir(parents=True, exist_ok=True)
    textures = set()
    only = set(sys.argv[2:])
    for tid, spec in TURRETS.items():
        if only and tid not in only:
            continue
        g = build(tid, spec, objs, LIMITS[tid])
        g.write(out_models / f'{tid}.glb')
        textures.update(g.materials)
        (out_scripts / f'{tid}.js').write_text(script(tid, spec))
        (out_ctl / f'{tid}_controller.json').write_text(json.dumps(
            {'name': f'{tid}_controller', 'script': f'{NS}:{tid}', 'parameters': {},
             'graph': {'type': 'script', 'function': 'updateBones'}}, indent=4) + '\n')
    for friendly in ('base_friendly', 'carriage_friendly', 'sentry_damaged'):
        textures.add(friendly)
    for t in sorted(textures):
        src = res / 'assets/hbm' / (TEX + t + '.png' if not t.startswith('../') else 'textures/models/' + t[3:] + '.png')
        dst = PACK / 'assets' / NS / (TEX + t + '.png' if not t.startswith('../') else 'textures/models/' + t[3:] + '.png')
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dst)
    print('wrote', len(TURRETS), 'models,', len(textures), 'textures ->', PACK)


if __name__ == '__main__':
    main()
