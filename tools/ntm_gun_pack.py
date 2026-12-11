#!/usr/bin/env python3
"""NTM sedna guns -> MineAssault pack `wfntm_guns` on MA motion families.

  ntm_gun_pack.py <Continuum>/versions/1.21.1-neoforge/build/resources/main <MineAssault> <dump.json>

dump: client `-Dwfntm.gunAnimDump=<file>` (gun.client.NtmGunDump): NTM held-tree part matrices per cue x fill.
prepare: OBJ at the held rest pose (dump `rest`) -> ../skech-models/prepared_ntm/<gun>/ (body glb,
parts/magazine_1.glb, report.jsonl): MA builder input.
build: MA `malib.sketchfab.build` (library call: no MA tree writes) -> src/main/resources/mineassault_packs/wfntm_guns.
motions: NTM cues -> MA keyed family `wfntm:<gun>` (malib.keyed, same pack); gun defs -> it + NTM fire / orchestra
sounds. Left hand: on the part a cue moves (magazine; charging handle / bolt), REACH s before / after.
GUNS coordinates: NTM model units, OBJ frame (+X gun left, +Z muzzle). Canonical = 180 deg about Y.
Sight line height = renderer aimed Y / model scale (e.g. greasegun 2.625/8 / 0.375).
"""
import json
import re
import shutil
import sys
import tempfile
from pathlib import Path

import numpy as np

WFNTM = Path(__file__).resolve().parents[1]
PACK = 'wfntm_guns'
NS = 'wfntm'
FLIP = np.diag([-1.0, 1.0, -1.0])
CREDIT = "HBM's Nuclear Tech Mod (NTM Continuum port), weapon model"
# MA spec file per family key
FAMILY_SOURCES = {'m3': 'ww2', 'smg': 'smgs', 'bullpup': 'bullpups', 'g3': 'marksman', 'carbine': 'ww2',
                   'garand': 'ww2'}  # garand: carbine handling foley owner
# family key -> operation part -> node name in the prepared body
PART_NAMES = {'charging_handle': 'charging handle', 'bolt': 'bolt', 'trigger': 'trigger'}

GUNS = {
    'gun_greasegun': {
        'obj': 'greasegun', 'texture': 'greasegun', 'name': 'M3 Grease Gun',
        'family': 'm3', 'calibre': '9x19', 'capacity': 30, 'rpm': 300, 'fireModes': ['auto'],
        'lengthM': 0.757, 'barrelMm': 203, 'massKg': 3.7, 'magKg': 0.3,
        'recoil': {'mechanism': 'blowback', 'device': 'bare', 'character': 'ma_recoil:smg'},
        'magazine': ['Magazine', 'Bullet'],
        'names': {'Handle': 'charging handle'}, 'roles': {'stock': '^stock$', 'feed_cover': '^flap$'},
        'pivots': {'feed_cover': (0, 0.53125, 0)},  # renderer Flap hinge
        'channels': {'Stock': 'stock', 'Magazine': 'magazine', 'Handle': 'charging_handle', 'Flap': 'cover'},
        'muzzle': (0, 0, 8), 'breech': (0, 0, 2.5), 'eject': (0.7, 0.6, 1.3),
        'trigger': (0, -1.4, -2.4), 'grip_right': (0, -2.15, -3.0), 'grip_left': (0, -1.6, 1.9),
        'butt': (0, -1.9, -11.0), 'sight': (0.875, -4.68, 2.5)},
    'gun_uzi': {
        'obj': 'uzi', 'texture': 'uzi', 'name': 'Uzi',
        'family': 'smg', 'calibre': '9x19', 'capacity': 30, 'rpm': 600, 'fireModes': ['auto'],
        'lengthM': 0.65, 'barrelMm': 260, 'massKg': 3.5, 'magKg': 0.25,
        'recoil': {'mechanism': 'blowback', 'device': 'bare', 'character': 'ma_recoil:smg'},
        'magazine': ['Magazine', 'Bullet'], 'drop': ['GunMirror', 'Silencer'],
        'names': {'Slide': 'charging handle'}, 'bolt': (0, 1.0, 0.5), 'roles': {'stock': '^stock(front|back)$'},
        # TODO: StockBack folds on its own hinge in NTM's draw; rides StockFront here (one stock channel)
        'channels': {'StockFront': 'stock', 'Magazine': 'magazine', 'Slide': 'charging_handle'},
        'muzzle': (0, 0.75, 8.375), 'breech': (0, 0.75, 0.0), 'eject': (-0.9, 1.0, 1.5),
        'trigger': (0, -0.6, 0.45), 'grip_right': (0, -1.6, -1.0), 'grip_left': (0, -0.3, 3.0),
        'butt': (0, -2.55, -11.28), 'sight': (2.1875, -4.8, 5.0)},
    'gun_stg77': {
        'obj': 'stg77', 'texture': 'stg77', 'name': 'StG 77',
        'family': 'bullpup', 'calibre': '5.56x45', 'capacity': 30, 'rpm': 600, 'fireModes': ['auto'],
        'lengthM': 0.79, 'barrelMm': 508, 'massKg': 3.6, 'magKg': 0.13, 'zoom': 1.5,
        'recoil': {'mechanism': 'short_stroke', 'device': 'flash_hider', 'character': 'ma_recoil:ar'},
        'magazine': ['Magazine', 'Bullets'],
        'names': {'Handle': 'charging handle', 'Breech': 'bolt'},
        'channels': {'Magazine': 'magazine', 'Breech': 'bolt', 'Handle': 'charging_handle'},
        # scope rear cap, reticle disc, front cap: opaque (NTM drew a 2D scope overlay) => hollow tube
        'cut': {'Gun': [((-0.3, 1.1, -2.76), (0.3, 1.75, -2.745)), ((-0.2, 1.2, -2.26), (0.2, 1.7, -2.24)),
                        ((-0.25, 1.2, 1.495), (0.25, 1.7, 1.505))]},
        'muzzle': (0, 0, 8), 'breech': (0, 0, -3.0), 'eject': (-0.35, 0.15, -4.0),
        'trigger': (0, -0.9, -0.3), 'grip_right': (0, -1.6, -0.9), 'grip_left': (0, -1.6, 3.0),
        # TODO: scope = built-in optic (PiP 1.5x, NTM reticle); eye at the objective end => ring sight meanwhile
        'butt': (0, -1.5, -8.0), 'sight': (1.4375, 1.2, 1.5), 'eyeBehind': 0.0},
    'gun_g3': {
        'obj': 'g3', 'texture': 'g3', 'name': 'G3',
        'family': 'g3', 'calibre': '5.56x45', 'capacity': 30, 'rpm': 600, 'fireModes': ['auto'],
        'lengthM': 1.026, 'barrelMm': 450, 'massKg': 4.4, 'magKg': 0.2,
        'recoil': {'mechanism': 'delayed', 'device': 'flash_hider', 'character': 'ma_recoil:battle'},
        'magazine': ['Magazine', 'Bullet'], 'drop': ['Scope', 'Silencer'],
        'names': {'Handle': 'charging handle', 'Guide_And_Bolt': 'bolt', 'Trigger': 'trigger'}, 'body': 'Rifle',
        'channels': {'Magazine': 'magazine', 'Guide_And_Bolt': 'bolt', 'Handle': 'charging_handle'},
        'muzzle': (0, 0, 12.5), 'breech': (0, 0, 0.5), 'eject': (-0.47, 0.3, -0.5),
        'trigger': (0, -1.65, -3.2), 'grip_right': (0, -2.4, -4.2), 'grip_left': (0, -0.5, 5.0),
        'butt': (0, -0.8, -12.4), 'sight': (1.1875, -5.3, 9.0), 'charging_grab': (0.45, 0.73, 5.6)},
    'gun_carbine': {
        'obj': 'carbine', 'texture': 'huntsman', 'name': 'Carbine',
        'family': 'carbine', 'calibre': '7.62x51', 'capacity': 14, 'rpm': 240, 'fireModes': ['semi'],
        'lengthM': 0.904, 'barrelMm': 458, 'massKg': 2.36, 'magKg': 0.1,
        'recoil': {'mechanism': 'short_stroke', 'device': 'bare', 'character': 'ma_recoil:battle'},
        'magazine': ['Magazine', 'Bullet'], 'drop': ['Scope', 'Bayonet'],
        'names': {'Slide': 'charging handle'},
        'channels': {'Magazine': 'magazine', 'Slide': 'charging_handle'},
        'muzzle': (0, 0.95, 8.0), 'breech': (0, 0.95, 1.2), 'eject': (-0.5, 1.2, 0.6),
        'trigger': (0, 0.25, -1.0), 'grip_right': (0, -0.3, -1.45), 'grip_left': (0, 0.5, 3.5),
        'butt': (0, -0.4, -8.1), 'sight': (1.5625, -0.45, 7.75)},
}
# bullpup: eye this far (m) behind the rear sight; stocked: cheek this far (m) ahead of the butt (MA CHEEK_FROM_BUTT)
EYE_BEHIND = 0.07
CHEEK_FROM_BUTT = 0.16


def obj_groups(path: Path):
    """OBJ -> {group: (positions [n,3], uvs [n,2], normals [n,3] | None)} as triangle soups."""
    v, vt, vn, groups, cur = [], [], [], {}, None
    for line in path.read_text().splitlines():
        t = line.split()
        if not t:
            continue
        if t[0] == 'v':
            v.append([float(x) for x in t[1:4]])
        elif t[0] == 'vt':
            vt.append([float(x) for x in t[1:3]])
        elif t[0] == 'vn':
            vn.append([float(x) for x in t[1:4]])
        elif t[0] in ('o', 'g'):
            cur = ' '.join(t[1:])
            groups.setdefault(cur, [])
        elif t[0] == 'f':
            corners = [[int(i) - 1 if i else None for i in (p.split('/') + [''] * 2)[:3]] for p in t[1:]]
            for k in range(1, len(corners) - 1):  # fan
                groups[cur].append((corners[0], corners[k], corners[k + 1]))
    v, vt, vn = np.array(v), np.array(vt or [[0, 0]]), np.array(vn or [[0, 1, 0]])
    out = {}
    for name, tris in groups.items():
        c = np.array(tris).reshape(-1, 3)
        p = v[c[:, 0]]
        uv = vt[c[:, 1]] if c[0, 1] is not None else np.zeros((len(p), 2))
        n = vn[c[:, 2]] if c[0, 2] is not None else None
        out[name] = (p, uv, n)
    return out


class Glb:
    """Minimal glTF writer: one buffer, one textured material."""

    def __init__(self, texture: bytes):
        self.bin = bytearray()
        self.doc = {'asset': {'version': '2.0', 'generator': 'wfntm ntm_gun_pack', 'copyright': CREDIT},
                    'scene': 0, 'scenes': [{'nodes': []}], 'nodes': [], 'meshes': [], 'accessors': [],
                    'bufferViews': [], 'buffers': [{'byteLength': 0}]}
        self.doc.update({'images': [{'bufferView': self.view(texture), 'mimeType': 'image/png'}],
                    'samplers': [{'magFilter': 9728, 'minFilter': 9728}], 'textures': [{'source': 0, 'sampler': 0}],
                    'materials': [{'name': 'ntm', 'alphaMode': 'MASK', 'doubleSided': True,
                                   'pbrMetallicRoughness': {'baseColorTexture': {'index': 0}, 'metallicFactor': 0.0,
                                                            'roughnessFactor': 1.0}}]})

    def view(self, data: bytes, target=None) -> int:
        self.bin.extend(b'\0' * (-len(self.bin) % 4))
        self.doc['bufferViews'].append({'buffer': 0, 'byteOffset': len(self.bin), 'byteLength': len(data),
                                        **({'target': target} if target else {})})
        self.bin.extend(data)
        return len(self.doc['bufferViews']) - 1

    def accessor(self, a: np.ndarray, kind: str, target=34962) -> int:
        comp = 5125 if a.dtype == np.uint32 else 5126
        acc = {'bufferView': self.view(a.tobytes(), target), 'componentType': comp, 'count': len(a), 'type': kind}
        if kind == 'VEC3' and comp == 5126:
            acc.update(min=a.min(0).tolist(), max=a.max(0).tolist())
        self.doc['accessors'].append(acc)
        return len(self.doc['accessors']) - 1

    def mesh(self, name: str, p: np.ndarray, uv: np.ndarray, n: np.ndarray | None) -> int:
        if n is None:
            t = p.reshape(-1, 3, 3)
            f = np.cross(t[:, 1] - t[:, 0], t[:, 2] - t[:, 0])
            f /= np.maximum(np.linalg.norm(f, axis=1, keepdims=True), 1e-12)
            n = np.repeat(f, 3, axis=0)
        uv = np.c_[uv[:, 0], 1 - uv[:, 1]]
        prim = {'attributes': {'POSITION': self.accessor(p.astype('<f4'), 'VEC3'),
                               'NORMAL': self.accessor(n.astype('<f4'), 'VEC3'),
                               'TEXCOORD_0': self.accessor(uv.astype('<f4'), 'VEC2')},
                'indices': self.accessor(np.arange(len(p), dtype=np.uint32), 'SCALAR', 34963), 'material': 0}
        self.doc['meshes'].append({'name': name, 'primitives': [prim]})
        self.doc['nodes'].append({'name': name, 'mesh': len(self.doc['meshes']) - 1})
        return len(self.doc['nodes']) - 1

    def node(self, **n) -> int:
        self.doc['nodes'].append(n)
        return len(self.doc['nodes']) - 1

    def encode(self) -> bytes:
        from glb_format import encode
        self.doc['buffers'][0]['byteLength'] = len(self.bin)
        return encode(self.doc, bytes(self.bin))


def canon(v) -> np.ndarray:
    return np.asarray(v, float) @ FLIP.T


def prepare(resources: Path, out: Path, gun_id: str, g: dict, rest: dict) -> dict:
    """Body + magazine part, groups at their held rest placement ({@link #placements}); role frames muzzle / breech /
    eject / mag_socket / butt. -> report row."""
    groups = obj_groups(resources / 'assets/hbm/models/weapons' / f'{g["obj"]}.obj')
    texture = (resources / 'assets/hbm/textures/models/weapons' / f'{g["texture"]}.png').read_bytes()
    for name, boxes in g.get('cut', {}).items():  # Z-facing triangles with centroid in a box
        p, uv, n = groups[name]
        t = p.reshape(-1, 3, 3)
        c = t.mean(1)
        f = np.cross(t[:, 1] - t[:, 0], t[:, 2] - t[:, 0])
        facing = np.abs(f[:, 2]) > 0.9 * np.linalg.norm(f, axis=1)
        drop = np.zeros(len(t), bool)
        for lo, hi in boxes:
            drop |= facing & np.all((c >= lo) & (c <= hi), axis=1)
        keep = np.repeat(~drop, 3)
        groups[name] = (p[keep], uv[keep], None if n is None else n[keep])
    for name, m in rest.items():
        p, uv, n = groups[name]
        groups[name] = (p @ m[:3, :3].T + m[:3, 3], uv, None if n is None else n @ m[:3, :3].T)
    missing = {*g['magazine'], *g.get('drop', ()), *g.get('names', {}), *g.get('channels', {})} - groups.keys()
    if missing:
        raise SystemExit(f'{gun_id}: OBJ lacks groups {sorted(missing)}')
    d = out / gun_id
    (d / 'parts').mkdir(parents=True, exist_ok=True)

    mag = np.concatenate([groups[k][0] for k in g['magazine']]) @ FLIP.T
    lo, hi = mag.min(0), mag.max(0)
    top = np.array([(lo[0] + hi[0]) / 2, hi[1], (lo[2] + hi[2]) / 2])
    part = Glb(texture)
    meshes = [part.mesh(f'mag_{k.lower()}', canon(groups[k][0]) - top, groups[k][1],
                        None if groups[k][2] is None else canon(groups[k][2])) for k in g['magazine']]
    mount = part.node(name='ma_mount', translation=[0.0, 0.0, 0.0], extras={'mineassaultRole': 'mount'})
    root = part.node(name='magazine', children=[*meshes, mount],
                     extras={'mineassaultRole': 'root', 'credits': [{'title': 'magazine', 'credit': CREDIT}]})
    part.doc['nodes'][meshes[0]]['extras'] = {'sketchfabPart': 'magazine', 'placement': 'attached',
                                             'bodyFrame': [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, *top.tolist(), 1]}
    part.doc['scenes'][0]['nodes'] = [root]
    (d / 'parts' / 'magazine_1.glb').write_bytes(part.encode())

    body = Glb(texture)
    names = g.get('names', {})
    kids = [body.mesh(names.get(k, k.lower()), canon(p), uv, None if n is None else canon(n))
            for k, (p, uv, n) in groups.items() if k not in g['magazine'] and k not in g.get('drop', ())]
    roles = {r: g[r] for r in ('muzzle', 'breech', 'eject', 'butt', 'grip_right', 'grip_left')}
    roles['mag_socket'] = tuple(FLIP.T @ top)  # FLIP is its own inverse
    for role, at in roles.items():
        frame = {'name': f'ma_{role}', 'translation': canon(at).tolist(), 'extras': {'mineassaultRole': role}}
        if role == 'eject' and at[0] > 0:  # port on the gun's left: case exits canonical -X
            frame['rotation'] = [0.0, 1.0, 0.0, 0.0]
        kids.append(body.node(**frame))
    root = body.node(name=f'ntm_{g["obj"]}', children=kids,
                     extras={'mineassaultRole': 'root', 'credits': [{'title': g['name'], 'credit': CREDIT}]})
    body.doc['scenes'][0]['nodes'] = [root]
    (d / f'{gun_id}.glb').write_bytes(body.encode())

    pts = np.concatenate([canon(p) for k, (p, _, _) in groups.items()
                          if k not in g['magazine'] and k not in g.get('drop', ())])
    return {'model': gun_id, 'status': 'ok', 'kind': 'gun', 'files': [f'{gun_id}.glb', 'parts/magazine_1.glb'],
            'orientation': {'forward': '-Z', 'up': '+Y', 'method': 'ntm'}, 'length': round(float(np.ptp(pts[:, 2])), 4),
            'parts': [{'category': 'magazine', 'method': 'ntm', 'name': 'magazine_1', 'placement': 'attached',
                       'bounds': [lo.round(5).tolist(), hi.round(5).tolist()], 'top': top.round(5).tolist(),
                       'file': 'parts/magazine_1.glb'}],
            'frames': {f'ma_{r}': 'ntm_gun_pack' for r in roles}, 'notes': []}


def mm(at, metres: float) -> list[float]:
    return (canon(at) * metres * 1000).round(2).tolist()


def spec(ma: Path, rows: dict) -> dict:
    specs = ma / 'tools/malib/specs'
    families = {k: json.loads((specs / f'{src}.json').read_text())['families'][k] for k, src in FAMILY_SOURCES.items()}
    guns, mags = {}, {}
    for gun_id, g in GUNS.items():
        metres = g['lengthM'] / rows[gun_id]['length']
        family = families[g['family']]
        y, rear_z, front_z = g['sight']
        rear, front = canon((0, y, rear_z)), canon((0, y, front_z))
        line = (front - rear) / np.linalg.norm(front - rear)
        if family.get('eyeBehind') is not None or g['family'] == 'bullpup':
            cheek = rear - line * g.get('eyeBehind', EYE_BEHIND) / metres
        else:
            butt = canon(g['butt'])
            cheek = rear + line * ((butt[2] - CHEEK_FROM_BUTT / metres) - rear[2]) / line[2]
        frames = {'sight_rear': mm((0, y, rear_z), metres), 'sight_front': mm((0, y, front_z), metres),
                  'cheek': (cheek * metres * 1000).round(2).tolist()}
        if 'grips' not in family:  # else stock_grips: motion source hands moved onto the trigger + stock section
            frames.update(grip_right=mm(g['grip_right'], metres), grip_left=mm(g['grip_left'], metres))
        if 'charging_grab' in g:
            frames['charging_grab'] = mm(g['charging_grab'], metres)
        mag_key = f'{gun_id[4:]}_{g["capacity"]}'
        mags[mag_key] = {'model': gun_id, 'capacity': g['capacity'], 'massKg': g['magKg'],
                         'name': f'{g["name"]} magazine ({g["capacity"]})'}
        entry = {
            'recoil': g['recoil'], 'family': g['family'], 'model': gun_id, 'name': g['name'],
            'lengthM': g['lengthM'], 'barrelMm': g['barrelMm'], 'massKg': g['massKg'], 'calibre': g['calibre'],
            'rpm': g['rpm'], 'fireModes': g['fireModes'],
            'feed': {'magazine': {'accepts': [f'{NS}:mag/{mag_key}']}},
            'parts': {**{op: f'^{PART_NAMES[op]}$' for op in family['operations'] if op in PART_NAMES},
                      **g.get('roles', {})},
            'irons': {'window': [0.6, 0.9], 'align': False}, 'handguard': None, 'frames': frames}
        if 'Trigger' not in g.get('names', {}):
            entry['triggerAt'] = mm(g['trigger'], metres)
        if 'bolt' in g:  # family motion drives a bolt channel; model has no bolt mesh
            entry['parts']['bolt'] = '^bolt$'
            entry['nodes'] = {'bolt': mm(g['bolt'], metres)}
            entry['def'] = {'operations': [*family['operations'], 'bolt']}
        if 'zoom' in g:
            entry['ads'] = {'zoom': g['zoom']}
        if 'pivots' in g:
            entry['partPivots'] = {role: mm(at, metres) for role, at in g['pivots'].items()}
        guns[gun_id] = entry
    return {'pack': PACK, 'tab': '[MA] NTM', 'namespace': NS, 'creator': 'ntm',
            'description': '[MA] NTM guns', 'requires': ['ma_synth', 'ma_recoil'], 'families': families,
            'calibres': {g['calibre']: {'round': None} for g in GUNS.values()}, 'magazines': mags, 'guns': guns}

STEP = 0.01  # dump sample step, s
REACH = 0.2
F4 = np.diag([-1.0, 1.0, -1.0, 1.0])
ORIENT = {'mag': {'forearm': [0.25, 0.55, -0.8], 'palm': [1, 0, 0]},
          'handle': {'forearm': [0.3, 0.3, -1], 'palm': [0, -1, 0]}}
# MA action -> NTM cue runs (cue, fill: 'empty' | 'full'); one segment each
ACTIONS = {'draw': [('EQUIP', 'full')], 'fire': [('CYCLE', 'full')], 'charge': [('CYCLE_DRY', 'empty')],
           'reloadTactical': [('RELOAD', 'full'), ('RELOAD_END', 'full')],
           'reloadEmpty': [('RELOAD', 'empty'), ('RELOAD_END', 'empty')],
           'inspect': [('INSPECT', 'full')], 'inspectEmpty': [('INSPECT', 'empty')],
           'inspectUnloaded': [('INSPECT', 'empty')], 'unjam': [('JAMMED', 'full')]}
DRY_CLICK = 'weapon.reload.dryfireclick'
FALLBACK = {'unjam': [('CYCLE_DRY', 'full')]}  # no JAMMED cue


def matrices(frame: dict) -> dict:
    return {k.split('#+', 1)[1]: np.array(v).reshape(4, 4).T for k, v in frame.items()}


def placements(dump: dict, g: dict) -> dict:
    """OBJ group -> held rest placement vs the body (OBJ units)."""
    rest = matrices(dump['rest'])
    body = np.linalg.inv(rest[g.get('body', 'Gun')])
    return {k: body @ m for k, m in rest.items()}


def euler(r: np.ndarray) -> np.ndarray:
    """R = Rx Ry Rz (malib.keyed.rotation) -> deg."""
    y = np.arcsin(np.clip(r[0, 2], -1, 1))
    return np.degrees([np.arctan2(-r[1, 2], r[2, 2]), y, np.arctan2(-r[0, 1], r[0, 0])])


def rigid(m: np.ndarray, pivot: np.ndarray) -> dict:
    """Canonical-metre transform -> keyed turn about `pivot` + move."""
    return {'turn': euler(m[:3, :3]), 'move': m[:3, 3] - pivot + m[:3, :3] @ pivot}


def clip_runs(dump: dict, g: dict, runs, metres: float, roles: dict, channels: dict) -> tuple[dict, list]:
    """Cue runs -> keyed clip (weapon + part keys, linear, every STEP) + (run start s, cue, fill) list."""
    body = g.get('body', 'Gun')
    rest = matrices(dump['rest'])
    g0 = rest[body]
    fills = sorted(int(f) for f in next(iter(dump['cues'].values())))
    pick = {'empty': str(fills[0]), 'full': str(fills[-1])}
    weapon, parts, starts, t0 = [], {c: [] for c in channels.values()}, [], 0.0
    pivot = roles['grip_right'][:3, 3]
    for cue, fill in runs:
        if cue not in dump['cues']:
            continue
        starts.append((t0, cue, fill))
        frames = dump['cues'][cue][pick[fill]]['frames']
        for i, f in enumerate(frames):
            m, t = matrices(f), t0 + i * STEP
            gt = m[body]
            w = F4 @ np.linalg.inv(g0) @ gt @ F4
            w[:3, 3] *= metres
            weapon.append((t, rigid(w, pivot)))
            for part, channel in channels.items():
                if part not in m:
                    parts[channel].append((t, {'hidden': True}))
                    continue
                local = F4 @ np.linalg.inv(gt) @ m[part] @ np.linalg.inv(rest[part]) @ g0 @ F4
                local[:3, 3] *= metres
                key = rigid(local, roles[CHANNEL_ROLE[channel]][:3, 3])
                parts[channel].append((t, key))
        t0 += (len(frames) - 1) * STEP + STEP
    clip = {'end': round(t0 - STEP, 4), 'weapon': keys(weapon)}
    for channel, ks in parts.items():
        clip[channel] = keys(ks)
    return clip, starts


CHANNEL_ROLE = {'magazine': 'mag_socket', 'charging_handle': 'charging_handle', 'bolt': 'bolt', 'stock': 'stock',
                'cover': 'feed_cover'}


def keys(samples: list) -> list:
    """(t, {turn, move} | {hidden}) -> keyed keys, every key linear; turn unwrapped."""
    out, last = [], None
    for t, k in samples:
        if 'turn' in k:
            turn = k['turn'] if last is None else last + (k['turn'] - last + 180) % 360 - 180
            last = turn
            k = {'turn': [round(float(v), 4) for v in turn], 'move': [round(float(v), 6) for v in k['move']]}
        out.append([round(t, 4), k, 'linear'])
    return out


def moving(clip: dict, channel: str) -> list:
    """Spans (s) where `channel` is off its rest (> 2 mm / 2 deg), merged across < REACH gaps."""
    spans = []
    for t, k, _ in clip.get(channel, ()):
        off = 'turn' in k and (np.linalg.norm(k['move']) > 0.002 or np.abs(k['turn']).max() > 2)
        if off and spans and t - spans[-1][1] < REACH:
            spans[-1][1] = t
        elif off:
            spans.append([t, t])
    return spans


def left_hand(clip: dict, channels: set) -> list:
    """grip_left; mag spans: on the magazine; charging handle / bolt spans: on charging_grab riding it."""
    grab = 'charging_handle' if 'charging_handle' in channels else 'bolt' if 'bolt' in channels else None
    spans = [(a, b, {'at': 'mag_hand', 'on': 'magazine', 'orient': 'mag'}) for a, b in moving(clip, 'magazine')]
    if grab:
        spans += [(a, b, {'at': 'charging_grab', 'on': grab, 'orient': 'handle'}) for a, b in moving(clip, grab)]
    out = [[0.0, {'at': 'grip_left'}]]
    for a, b, target in sorted(spans, key=lambda s: s[0]):
        a0, b1 = max(a - REACH, out[-1][0] + 0.01), min(b + REACH, clip['end'])
        out += [[round(a0, 4), out[-1][1] if a0 > out[-1][0] else {'at': 'grip_left'}], [round(a, 4), target],
                [round(b, 4), target], [round(max(b1, b + 0.01), 4), {'at': 'grip_left'}]]
    out[-1][0] = min(out[-1][0], clip['end'])
    return out


ORCHESTRA = re.compile(r'cue\((?:GunAnimation\.(\w+),\s*(\d+),\s*(\w+)\.(\w+),\s*([\d.]+)F,\s*([\d.]+)F'
                       r'|(\d+),\s*(\w+)\.(\w+),\s*([\d.]+)F,\s*([\d.]+)F,\s*([\w., ]+))\)')


def orchestra(continuum: Path, gun_id: str) -> list:
    """NTM Orchestras cues of the gun -> (cue, s, event, volume, pitch)."""
    src = continuum / 'src/main/java/com/hbm'
    text = (src / 'items/weapon/sedna/factory/Orchestras.java').read_text()
    block = text[text.index(f'ORCHESTRA_{gun_id[4:].upper()} = '):]
    block = block[:block.index(');\n')]
    sounds = {}
    for cls in ('sound/ModGunSounds.java', 'sound/ModSounds.java'):
        for f in (src).rglob(Path(cls).name):
            sounds.update({(f.stem, a): b for a, b in re.findall(r'(\w+) = register\("([\w.]+)"\)', f.read_text())})
    out = []
    for m in ORCHESTRA.finditer(block):
        if m.group(1):
            cues, tick, cls, field, vol, pitch = [m.group(1)], m.group(2), m.group(3), m.group(4), m.group(5), m.group(6)
        else:
            tick, cls, field, vol, pitch = m.group(7), m.group(8), m.group(9), m.group(10), m.group(11)
            cues = [c.strip().split('.')[-1] for c in m.group(12).split(',')]
        for cue in cues:
            out.append((cue, int(tick) * 0.05, sounds[(cls, field)], float(vol), float(pitch)))
    return out


EVENTS = set()


def event(hbm: str) -> str:
    """hbm event path -> pack event wfntm:ntm.<path> (MA: pack sounds only; delegates to the hbm event)."""
    EVENTS.add(hbm)
    return f'{NS}:ntm.{hbm}'


def motions(ma: Path, target: Path, dump: dict, continuum: Path, build: Path):
    """Per gun: keyed family wfntm:<gun> from the dump; gun def -> it, NTM sounds."""
    from malib import keyed, motion
    from malib.gltf import Gltf
    for gun_id, g in GUNS.items():
        d = dump[gun_id]
        model = target / f'assets/{NS}/models/{gun_id}.glb'
        definition = target / f'mineassault/{NS}/guns/{gun_id}.json'
        k = keyed.Keyed({'keyed': {'gun': {'model': str(model), 'def': str(definition)}}})
        old = json.loads(definition.read_text())
        donor = old['animationFamily']
        hold = {}
        donor_ns, donor_family = donor.split(':')
        contacts = Gltf(ma / f'content/packs/{donor_ns}/assets/{donor_ns}/models/motions/{donor_family}/inspect.glb')
        for side in ('right', 'left'):
            node = contacts.nodes[contacts.slot(f'contact_grip_{side}')]
            hold[side] = node.get('rotation', [0.0, 0.0, 0.0, 1.0])
        bound = {part: c for part, c in g['channels'].items() if CHANNEL_ROLE[c] in k.roles}
        channels = set(bound.values())
        clips, actions, commits, sounds, atoms_of = {'idle': {'end': 0.1}}, {}, {}, {}, {}
        cues = orchestra(continuum, gun_id)
        for action, runs in ACTIONS.items():
            clip, starts = clip_runs(d, g, runs, k.metres, k.roles, bound)
            if not starts and action in FALLBACK:
                clip, starts = clip_runs(d, g, FALLBACK[action], k.metres, k.roles, bound)
            if not starts:
                continue
            name = motion.stem(action)
            if action != 'fire':
                clip['hand_left'] = left_hand(clip, channels)
            clips[name] = clip
            actions[action] = [{'clip': name, 'start': 0.0, 'end': clip['end']}]
            mag = moving(clip, 'magazine')
            if action.startswith('reload') and mag:
                commits[action] = round(mag[-1][1], 4)
            atoms = sorted((t0 + at, ev, vol, pitch) for t0, cue, _ in starts
                           for c, at, ev, vol, pitch in cues if c == cue)
            dry = [x for x in atoms if x[1] == DRY_CLICK]
            if action == 'charge' and dry:  # NTM dry fire = click + charge: click is MA dryFire
                sounds['dryFire'] = {'event': event(DRY_CLICK), 'range': 16, 'volume': dry[0][2], 'pitch': dry[0][3]}
                atoms = [x for x in atoms if x[1] != DRY_CLICK]
            if action != 'fire':  # per-shot cues: MA fire sounds
                atoms_of[action] = atoms
        mag = moving(clips['reload_tactical'], 'magazine') if 'reload_tactical' in clips else []
        if mag:  # mag out of the tactical reload: unload to its low point, loadStart from there
            out = round((mag[0][0] + mag[0][1]) / 2 * keyed.RATE) / keyed.RATE  # keyed source key times
            for action, a, b in (('unload', 0.0, out), ('loadStart', out, clips['reload_tactical']['end'])):
                actions[action] = [{'clip': 'reload_tactical', 'start': round(a, 4), 'end': round(b, 4)}]
                atoms_of[action] = [(t - a, *rest) for t, *rest in atoms_of.get('reloadTactical', ()) if a <= t < b]
        for action, atoms in atoms_of.items():
            for i, (at, ev, vol, pitch) in enumerate(atoms):
                sounds[f'{action}.0.{i}'] = {'event': event(ev), 'range': 16, 'delay': round(at, 3), 'volume': vol,
                                             'pitch': pitch}
        parts = {c: {'role': CHANNEL_ROLE[c]} for c in channels}
        spec = {
            'motion': {'pack': str(target), 'family': f'{NS}:{gun_id[4:]}'},
            'realLengthM': g['lengthM'],
            'source': {'model': str(build / f'{gun_id}.glb'), 'def': str(build / f'{gun_id}.json'), 'forward': '-Z',
                       'up': '+Y', 'weapon': 'weapon', 'reference': {'clip': 'idle', 'time': 0.0},
                       'hands': {'hand_right': 'arm_right', 'hand_left': 'arm_left'},
                       'contacts': {'grip_right': {'hand': 'hand_right'}, 'grip_left': {'hand': 'hand_left'},
                                    'mag_socket': {'node': 'mag_socket'},
                                    **({'charging_grab': {'node': 'charging_grab'}} if 'charging_grab' in k.roles
                                       else {})},
                       'parts': {**{c: c for c in channels if c != 'magazine'},
                                 'magazine': {'node': 'magazine', 'origin': 'mag_socket'},
                                 'trigger': {'pull': [0.0, 0.0, 0.004], 'keys': [[0.0, 1.0], [0.04, 1.0], [0.08, 0.0]],
                                             'actions': ['fire']}}},
            'actions': actions, 'commits': commits,
            'partsOnly': {'fire': [c for c in channels if c != 'magazine'] + ['trigger']},
            'reuse': {'sprint': donor}, 'reversed': {'takedown': 'draw'},
            'keyed': {'gun': {'model': str(model), 'def': str(definition)}, 'hold': hold,
                      'points': {'mag_hand': {'role': 'mag_socket', 'offset': [-0.03, -0.07, 0.0]}},
                      'orient': ORIENT, 'parts': parts, 'clips': clips}}
        keyed.build(spec)
        sprint = target / f'mineassault/{NS}/motions/{gun_id[4:]}/sprint.json'
        sprint_def = json.loads(sprint.read_text())
        src_ns, src_rel = sprint_def['model'].split(':')
        own = f'models/motions/{gun_id[4:]}/sprint.glb'
        shutil.copy(ma / f'content/packs/{src_ns}/assets/{src_ns}/{src_rel}', target / f'assets/{NS}/{own}')
        sprint_def['model'] = f'{NS}:{own}'
        sprint.write_text(json.dumps(sprint_def, indent=2) + '\n')
        fire = d['fire']
        new = {k2: v for k2, v in old['sounds'].items() if '.' not in k2 and k2 not in ('draw', 'takedown')}
        new.update(sounds)
        for key in ('fire', 'fire3p'):
            new[key] = {'event': event(fire['event'].split(':')[1]), 'range': 64.0,
                        'volume': min(fire['volume'], 1.0), 'pitch': fire['pitch']}
        old['sounds'] = new
        old['animationFamily'] = spec['motion']['family']
        definition.write_text(json.dumps(old, indent=2) + '\n')
    (target / f'assets/{NS}/sounds.json').write_text(json.dumps(
        {f'ntm.{e}': {'sounds': [{'name': f'hbm:{e}', 'type': 'event'}]} for e in sorted(EVENTS)}, indent=2) + '\n')


def main(resources: Path, ma: Path, dump_path: Path):
    sys.path.insert(0, str(ma / 'tools'))
    from malib import sketchfab
    prepared = sketchfab.SKETCH / 'prepared_ntm'
    prepared.mkdir(parents=True, exist_ok=True)
    dump = json.loads(dump_path.read_text())
    rows = {gun_id: prepare(resources, prepared, gun_id, g, placements(dump[gun_id], g)) for gun_id, g in GUNS.items()}
    (prepared / 'report.jsonl').write_text(''.join(json.dumps(rows[k]) + '\n' for k in sorted(rows)))
    s = spec(ma, rows)
    with tempfile.TemporaryDirectory() as tmp:
        built = sketchfab.build(s, Path(tmp))
        target = WFNTM / 'src/main/resources/mineassault_packs' / PACK
        if target.exists():
            shutil.rmtree(target)
        shutil.copytree(built, target)
        motions(ma, target, dump, resources.parents[4], Path(tmp) / 'keyed')
    print(target)


if __name__ == '__main__':
    main(Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3]))
