#!/usr/bin/env python3
"""NTM sedna guns -> MineAssault pack `wfntm_guns`.

  ntm_gun_pack.py <Continuum>/versions/1.21.1-neoforge/build/resources/main <MineAssault> <dump.json>
                  [--only gun_a,gun_b] [--out DIR] [--probe]

dump: client `WFNTM_GUN_ANIM_DUMP=<file>` (gun.client.NtmGunDump). Per gun from it: drawn parts (OBJ + group) and
their textures, held rest pose, aimed eye (= ADS cheek, sight line), NTM cues, magazine class / capacity / ammo,
fire delay, auto. `ntm_guns/<gun>.json`: family + physical stats + overrides; geometry points (OBJ units, OBJ frame:
+X gun left, +Z muzzle, rest pose) default to `auto_points`.
prepare: groups at rest -> ../skech-models/prepared_ntm/<gun>/ (body glb, parts/magazine_1.glb, parts/optic.glb,
report.jsonl).
build: MA `malib.sketchfab.build` (library call: no MA tree writes) -> pack (or --out); scoped guns' optics via
`malib.sketchfab_attachments.build` into the same pack, fixed default of the gun's `sight` slot.
motions: NTM cues -> MA keyed family `wfntm:<gun>` (malib.keyed); gun defs -> it + NTM fire / orchestra sounds.
  Entry `"motions": "ma"`: MA family motions kept (NTM fire sound only).
spin: entry `spin` {node, barrels} -> gun-model clips spin_up / spin / spin_down (rotation about the bore = model Z
  through the origin) + `trigger_held` layer: enter = windup spinUp, loop = one turn at rpm, exit = spinDown.
bipod: entry `bipod` {legs regex, hinge (OBJ units), fold} -> MA `malib.bipods.static_convert` -> fixed bipod attachment.
vendor: every MA content-pack ref (sounds, motions, recoils, assets) copied into `wfntm`: slim MA jars ship no packs.
--probe: per gun resolved data (kind, calibre, parts, moving channels, auto points) as JSON, no build.
"""
import argparse
import json
import re
import shutil
import sys
import tempfile
from itertools import groupby
from pathlib import Path

import numpy as np

import rig_standard
import tier_looks

WFNTM = Path(__file__).resolve().parents[1]
GUNS_DIR = WFNTM / 'tools/ntm_guns'
PACK = 'wfntm_guns'
NS = 'wfntm'
FLIP = np.diag([-1.0, 1.0, -1.0])
CREDIT = "HBM's Nuclear Tech Mod (NTM Continuum port), weapon model"
# family key -> (MA spec file, MA family, generic). generic: model-specific keys stripped, operations from channels.
FAMILIES = {
    'm3': ('ww2', 'm3', False), 'smg': ('smgs', 'smg', False), 'bullpup': ('bullpups', 'bullpup', False),
    'g3': ('marksman', 'g3', False), 'carbine': ('ww2', 'carbine', False),
    'garand': ('ww2', 'garand', False),  # carbine handling foley owner
    'rifle': ('assault', 'ar', True), 'subgun': ('smgs', 'smg', True), 'pistol': ('pistols', 'pistol', True), 'revolver': ('revolvers', 'python', True),
    'shotgun': ('shotguns', 'pump', True), 'pump': ('shotguns', 'pump', False), 'autoshotgun': ('shotguns', 'auto', True),
    'sniper': ('boltaction', 'bolt', True), 'awp': ('snipers', 'awp', False), 'mg': ('lmgs', 'belt', True), 'lmg': ('lmgs', 'lmg', True),
    'launcher': ('launchers', 'rpg_noiron', True), 'gl': ('launchers', 'break', True),
}
FOLEY_FAMILIES = {'garand'}
FAMILY_STRIP = ('slots', 'railSlots', 'optic_hides')  # MA attachment lists: other packs' optics
GENERIC_STRIP = ('parts', 'grips', 'chamber', 'cylinder', 'hammer', 'round', 'loadSocket', 'rocket', 'handguard', 'leaf',
                 'rail', 'optic_hides', 'boltGroup', 'gripAt', 'slots', 'railSlots', 'feed', 'irons')
OPEN_ACTION = {'launcher', 'gl'}
STOCKLESS = {'pistol', 'revolver'}
# family key -> operation part -> node name in the prepared body (non-generic families)
PART_NAMES = {'charging_handle': 'charging handle', 'bolt': 'bolt', 'trigger': 'trigger'}
# motion channel -> rig role; generic part channels name their node `<channel>`
CHANNEL_ROLE = {'magazine': 'mag_socket', 'charging_handle': 'charging_handle', 'bolt': 'bolt', 'stock': 'stock',
                'cover': 'feed_cover', 'slide': 'slide', 'pump': 'pump', 'cylinder': 'cylinder', 'hammer': 'hammer',
                'chamber': 'chamber', 'selector': 'selector'}
CHANNEL_OPERATION = {'charging_handle': 'charging_handle', 'bolt': 'bolt', 'slide': 'slide', 'pump': 'pump'}
KINDS = {'MagazineFullReload': 'mag', 'MagazineSingleReload': 'internal', 'MagazineBelt': 'belt',
         'MagazineFluid': 'fluid', 'MagazineInfinite': 'energy', 'MagazineEnergy': 'energy'}
CELL_TAGS = {'energy': '#wfntm:ntm_batteries', 'fluid': '#wfntm:flamer_fuel'}
# bullpup: eye this far (m) behind the rear sight; stocked: cheek this far (m) ahead of the butt (MA CHEEK_FROM_BUTT)
EYE_BEHIND = 0.07
CHEEK_FROM_BUTT = 0.16
RETICLE_MOA = 412.5  # MA procedural scope reticles: 120 mrad image width
# mm; NTM aimed camera sits inside the tube. 25 => MA PiP field ring fills the lens (black)
EYE_RELIEF_MM = 80.0
PISTOL_ADS_GRIP_MM = 400.0  # MA WeaponPose.PISTOL_ADS_GRIP_DEPTH: stockless ADS eye this far behind the grip
# m per OBJ unit when an entry gives no lengthM (median of hand-set guns)
UNIT_M = 0.0425
DEFAULT_RECOIL = {
    'pistol': {'mechanism': 'short_recoil', 'device': 'bare', 'character': 'ma_recoil:pistol'},
    'revolver': {'mechanism': 'manual', 'device': 'bare', 'character': 'ma_recoil:pistol'},
    'shotgun': {'mechanism': 'manual', 'device': 'bare', 'character': 'ma_recoil:shotgun'},
    'pump': {'mechanism': 'manual', 'device': 'bare', 'character': 'ma_recoil:shotgun'},
    'autoshotgun': {'mechanism': 'long_stroke', 'device': 'bare', 'character': 'ma_recoil:shotgun'},
    'sniper': {'mechanism': 'manual', 'device': 'brake', 'character': 'ma_recoil:battle'},
    'mg': {'mechanism': 'short_recoil', 'device': 'flash_hider', 'character': 'ma_recoil:battle'},
    'lmg': {'mechanism': 'direct_gas', 'device': 'flash_hider', 'character': 'ma_recoil:battle'},
    'launcher': {'mechanism': 'recoilless', 'device': 'bare', 'brace': 'shoulder', 'character': 'ma_recoil:launcher'},
    'gl': {'mechanism': 'manual', 'device': 'bare', 'character': 'ma_recoil:launcher'},
    'rifle': {'mechanism': 'direct_gas', 'device': 'flash_hider', 'character': 'ma_recoil:ar'},
    'subgun': {'mechanism': 'blowback', 'device': 'bare', 'character': 'ma_recoil:smg'},
}


def load_guns(only) -> dict:
    return {p.stem: json.loads(p.read_text()) for p in sorted(GUNS_DIR.glob('*.json')) if not only or p.stem in only}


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
        if not tris:
            continue
        c = np.array(tris).reshape(-1, 3)
        p = v[c[:, 0]]
        uv = vt[c[:, 1]] if c[0, 1] is not None else np.zeros((len(p), 2))
        n = vn[c[:, 2]] if c[0, 2] is not None else None
        out[name] = (p, uv, n)
    return out


def merged(parts: list):
    p = np.concatenate([q[0] for q in parts])
    uv = np.concatenate([q[1] for q in parts])
    n = None if any(q[2] is None for q in parts) else np.concatenate([q[2] for q in parts])
    return p, uv, n


class Glb:
    """Minimal glTF writer: one buffer, one material per texture."""

    def __init__(self, textures: list[bytes]):
        self.bin = bytearray()
        self.doc = {'asset': {'version': '2.0', 'generator': 'wfntm ntm_gun_pack', 'copyright': CREDIT},
                    'scene': 0, 'scenes': [{'nodes': []}], 'nodes': [], 'meshes': [], 'accessors': [],
                    'bufferViews': [], 'buffers': [{'byteLength': 0}]}
        self.doc.update({'images': [{'bufferView': self.view(t), 'mimeType': 'image/png'} for t in textures],
                         'samplers': [{'magFilter': 9728, 'minFilter': 9728}],
                         'textures': [{'source': i, 'sampler': 0} for i in range(len(textures))],
                         'materials': [{'name': f'ntm{i}', 'alphaMode': 'MASK', 'doubleSided': True,
                                        'pbrMetallicRoughness': {'baseColorTexture': {'index': i}, 'metallicFactor': 0.0,
                                                                 'roughnessFactor': 1.0}}
                                       for i in range(len(textures))]})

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

    def mesh(self, name: str, p: np.ndarray, uv: np.ndarray, n: np.ndarray | None, material: int = 0) -> int:
        self.doc['meshes'].append({'name': name, 'primitives': [self.primitive(p, uv, n, material)]})
        self.doc['nodes'].append({'name': name, 'mesh': len(self.doc['meshes']) - 1})
        return len(self.doc['nodes']) - 1

    def tinted(self, texture: int, rgb: int) -> int:
        """Material: texture x `rgb` (NTM render tint)."""
        m = json.loads(json.dumps(self.doc['materials'][texture]))
        m['pbrMetallicRoughness']['baseColorFactor'] = [(rgb >> s & 255) / 255 for s in (16, 8, 0)] + [1.0]
        self.doc['materials'].append(m)
        return len(self.doc['materials']) - 1

    def primitive(self, p: np.ndarray, uv: np.ndarray, n: np.ndarray | None, material: int) -> dict:
        if n is None:
            t = p.reshape(-1, 3, 3)
            f = np.cross(t[:, 1] - t[:, 0], t[:, 2] - t[:, 0])
            f /= np.maximum(np.linalg.norm(f, axis=1, keepdims=True), 1e-12)
            n = np.repeat(f, 3, axis=0)
        uv = np.c_[uv[:, 0], 1 - uv[:, 1]]
        prim = {'attributes': {'POSITION': self.accessor(p.astype('<f4'), 'VEC3'),
                               'NORMAL': self.accessor(n.astype('<f4'), 'VEC3'),
                               'TEXCOORD_0': self.accessor(uv.astype('<f4'), 'VEC2')},
                'indices': self.accessor(np.arange(len(p), dtype=np.uint32), 'SCALAR', 34963), 'material': material}
        return prim

    def node(self, **n) -> int:
        self.doc['nodes'].append(n)
        return len(self.doc['nodes']) - 1

    def encode(self) -> bytes:
        from glb_format import encode
        self.doc['buffers'][0]['byteLength'] = len(self.bin)
        return encode(self.doc, bytes(self.bin))


def canon(v) -> np.ndarray:
    return np.asarray(v, float) @ FLIP.T


def label(key: str) -> str:
    """Dump part key `hbm:models/weapons/<obj>.obj#+<A,B>` / `#*` -> group label (`A,B` / obj stem)."""
    path, sel = key.split('#', 1)
    return sel[1:] if sel.startswith('+') else Path(path).stem


def matrices(frame: dict) -> dict:
    return {label(k): np.array(v).reshape(4, 4).T for k, v in frame.items()}


class Gun:
    """Entry + dump, resolved."""

    def __init__(self, gun_id: str, g: dict, d: dict, resources: Path, lang: dict):
        self.id, self.g, self.d = gun_id, g, d
        if 'rest' not in d:
            raise SystemExit(f'{gun_id}: dump has no held tree ({d.get("error")})')
        self.keys = {label(k): k for k in d['rest']}
        self.rest = matrices(d['rest'])
        drop = set(g.get('drop', ()))
        self.labels = [k for k in self.keys if k not in drop]
        self.cfg = d['configs'][0]
        self.resources = resources
        self.geometry = {k: self.mesh_of(k) for k in self.labels}
        self.body = g.get('body') or self.auto_body()
        inv = np.linalg.inv(self.rest[self.body])
        self.orient = self.auto_orient()
        self.place = {k: self.orient @ inv @ self.rest[k] for k in self.labels}
        self.placed = {k: self.moved(k, self.place[k]) for k in self.labels}
        cls = self.cfg['mag']['class']
        self.magazine = [k for k in g['magazine'] if k in self.labels] if 'magazine' in g \
            else self.auto_magazine() if cls == 'MagazineFullReload' and 'kind' not in g and g['family'] != 'revolver' \
            else []
        self.kind = g.get('kind') or ('mag' if self.magazine else 'internal' if cls == 'MagazineFullReload'
                                      else KINDS[cls])
        self.per_round = self.kind == 'internal' and g.get('perRound', 'RELOAD_CYCLE' in d['cues'])
        self.name = g.get('name') or lang.get(f'item.hbm.{gun_id}', gun_id)
        self.family = g['family']
        self.channels = g['channels'] if 'channels' in g else self.auto_channels()
        self.auto = self.auto_points()
        self.points = {**self.auto, **{k: g[k] for k in POINTS if k in g}}
        self.calibre = g.get('calibre') or self.auto_calibre()
        delay = max(self.cfg['delay'], 1)
        self.rpm = g.get('rpm', round(1200 / delay))
        modes = ['auto'] if self.cfg['auto'] else ['semi']
        if self.cfg['roundsPerCycle'] > 1:
            modes = [{'mode': modes[0], 'volley': self.cfg['roundsPerCycle']}]
        self.modes = g.get('fireModes', modes)
        self.capacity = g.get('capacity', self.cfg['mag']['capacity'])
        self.optic = self.auto_optic()
        self.round_box = None  # prepare: entry `shell` bounds, canonical

    def auto_optic(self) -> dict | None:
        """NTM scope overlay -> PiP optic: entry `scope` (zoom = NTM renderer FOV ratio) + optic geometry: group
        `scope.group` (default `Scope`), with `scope.box` (OBJ units, gun frame) its welded islands inside the box."""
        if 'scope' not in self.cfg:
            return None
        if 'scope' not in self.g:
            raise SystemExit(f'{self.id}: NTM scoped gun; set "scope" {{"zoom": ...}}')
        s = {'group': 'Scope', **self.g['scope']}
        if s['group'] not in self.labels:
            raise SystemExit(f'{self.id}: scope group {s["group"]} not drawn; set "scope.group" (+ "box")')
        return s

    def auto_orient(self) -> np.ndarray:
        """Body OBJ frame -> gun frame (+Z muzzle, +Y up, +X gun left): aimed view rotation snapped to the nearest
        signed axis permutation (models drawn turned, e.g. along X); identity without an aimed view."""
        aim = matrices(self.d.get('aim', {}))
        out = np.eye(4)
        if self.body not in aim:
            return out
        r = aim[self.body][:3, :3] / np.linalg.norm(aim[self.body][:3, :3], axis=0)
        m = np.diag([-1.0, 1.0, -1.0]) @ r
        p = np.zeros((3, 3))
        for row in np.argsort(-np.abs(m).max(1)):
            col = max((c for c in range(3) if not p[:, c].any()), key=lambda c: abs(m[row, c]))
            p[row, col] = np.sign(m[row, col])
        out[:3, :3] = p
        return out

    def auto_body(self) -> str:
        """Receiver: first BODY_NAMES label, else a whole-OBJ label, else the largest group."""
        for name in BODY_NAMES:
            if name in self.labels:
                return name
        stems = [k for k in self.labels if self.keys[k].endswith('#*')]
        return stems[0] if stems else max(self.labels, key=lambda k: len(self.geometry[k][0]))

    def auto_magazine(self) -> list:
        mags = [k for k in self.labels if re.fullmatch(r'(mag|magazine|drum)', k.lower())]
        return mags + [k for k in self.labels if re.fullmatch(r'(bullets?|belt)', k.lower())] if mags else []

    def mesh_of(self, lab: str):
        path, sel = self.keys[lab].split('#', 1)
        groups = obj_groups(self.resources / 'assets/hbm' / path.split(':', 1)[1])
        names = list(groups) if sel == '*' else sel[1:].split(',')
        texture = self.d.get('textures', {}).get(self.keys[lab]) or f'hbm:textures/models/weapons/{self.g["texture"]}.png'
        return (*merged([groups[n] for n in names]), texture)

    def moved(self, lab: str, m: np.ndarray):
        p, uv, n, tex = self.geometry[lab]
        return p @ m[:3, :3].T + m[:3, 3], uv, None if n is None else n @ m[:3, :3].T, tex

    def auto_calibre(self) -> str | None:
        if self.kind in ('energy', 'fluid'):
            return self.g['round'].rsplit('/', 1)[0] if 'round' in self.g else None
        cals = [a['calibre'] for a in self.cfg['mag']['accepts'] if 'calibre' in a]
        if not cals:
            raise SystemExit(f'{self.id}: no calibre (dump accepts {self.cfg["mag"]["accepts"][:3]}); set "calibre"')
        c = cals[0]
        return c.split(':', 1)[1] if c.startswith('wflib:') else c

    def auto_channels(self) -> dict:
        """Moving parts (off rest > 0.02 units / 2 deg in any cue) -> channel by name; unknown names ride the body."""
        moving = set()
        g0 = self.rest[self.body]
        for states in self.d['cues'].values():
            for s in states.values():
                for f in s['frames'][::5]:
                    m = matrices(f)
                    if self.body not in m:
                        continue
                    for k in self.labels:
                        if k == self.body or k not in m:
                            continue
                        local = np.linalg.inv(m[self.body]) @ m[k] @ np.linalg.inv(self.rest[k]) @ g0
                        if np.abs(local[:3, 3]).max() > 0.02 or np.abs(local[:3, :3] - np.eye(3)).max() > 0.035:
                            moving.add(k)
        out = {}
        for k in sorted(moving):
            channel = channel_of(k)
            if channel == 'magazine' and self.kind != 'mag' or channel is None:
                continue
            if channel not in out.values():
                out[k] = channel
        return out

    def auto_points(self) -> dict:
        """Geometry priors from the rest pose (OBJ frame): bore = muzzle-end centre, grip = lowest column of the
        receiver band, eye / sight line = the aimed view."""
        pts = np.concatenate([self.placed[k][0] for k in self.labels if k not in self.magazine])
        z0, z1 = pts[:, 2].min(), pts[:, 2].max()
        length = z1 - z0
        front = pts[pts[:, 2] > z1 - 0.03 * length]
        rear = pts[pts[:, 2] < z0 + 0.03 * length]
        bore = float(np.median(front[:, 1]))
        muzzle = [float(np.median(front[:, 0])), bore, float(z1 + 1e-3 * length)]  # ahead of the face vertices
        stockless = self.family in STOCKLESS
        lo, hi = (z0, z0 + 0.6 * length) if stockless else (z0 + 0.25 * length, z0 + 0.7 * length)
        band = pts[(pts[:, 2] >= lo) & (pts[:, 2] <= hi)]
        low = band[np.argmin(band[:, 1])]
        drop = max(bore - low[1], 0.1 * length)
        grip = [0.0, bore - 0.55 * drop, float(low[2] + 0.1 * drop)]
        trigger = [0.0, bore - 0.3 * drop, float(low[2] + 0.45 * drop)]
        zl = trigger[2] + 0.4 * (z1 - trigger[2])
        under = pts[np.abs(pts[:, 2] - zl) < 0.03 * length]
        grip_left = [0.0, float(under[:, 1].min()) if len(under) else bore - 0.1 * length, float(zl)]
        if stockless:
            grip_left = [grip[0], grip[1] - 0.15 * drop, grip[2] + 0.05 * drop]
        breech_z = float(trigger[2] + 0.15 * length) if not stockless else float(trigger[2] + 0.05 * length)
        out = {'muzzle': muzzle, 'breech': [muzzle[0], bore, min(breech_z, z1 - 0.1 * length)],
               'eject': [-0.3 * drop, bore + 0.15 * drop, breech_z], 'trigger': trigger, 'grip_right': grip,
               'grip_left': grip_left, 'butt': [0.0, float(np.median(rear[:, 1])), float(z0)],
               'load': [0.0, bore - 0.4 * drop, breech_z], 'beltFeed': [0.25 * drop, bore, breech_z]}
        eye, ahead = self.eye()
        edges = np.linspace(z0 + 0.3 * length, z1 - 0.1 * length, 13)
        profile = [pts[(pts[:, 2] >= a) & (pts[:, 2] < b)][:, 1].max() for a, b in zip(edges, edges[1:])
                   if ((pts[:, 2] >= a) & (pts[:, 2] < b)).any()]  # top surface per slice
        top = float(np.percentile(profile, 90))
        if eye is None:  # no aimed view: level line over the receiver top, eye behind the rear end
            eye = np.array([0.0, top + 0.05 * length, z0 - (0.6 if stockless else 0.05) * length])
            ahead = np.array([0, 0, 1.0])
        elif eye[1] < np.median(profile) and not any('scope' in k.lower() for k in self.labels):
            # NTM aims through the receiver (no sights): line just over its top
            eye = np.array([eye[0], top + 0.02 * length, eye[2]])
            ahead = np.array([0, 0, 1.0])
        out['eye'] = eye.tolist()
        front_z = z1 - 0.05 * length
        rear_z = min(max(eye[2] + 0.05 * length, z0 + 0.3 * length), front_z - 0.2 * length)
        out['sightRear'] = (eye + ahead * (rear_z - eye[2]) / ahead[2]).tolist()
        out['sightFront'] = (eye + ahead * (front_z - eye[2]) / ahead[2]).tolist()
        for name, channel in (('charging_grab', 'charging_handle'), ('pump_grab', 'pump')):
            part = next((k for k, c in self.channels.items() if c == channel), None)
            if part is not None:
                out[name] = self.placed[part][0].mean(0).tolist()
        return out

    def eye(self):
        """Aimed camera in the body frame (OBJ units) + unit forward; None when the gun draws no aimed body."""
        aim = matrices(self.d.get('aim', {}))
        if self.body not in aim:
            return None, None
        inv = self.orient @ np.linalg.inv(aim[self.body])
        eye = inv @ np.array([0, 0, 0, 1.0])
        ahead = inv[:3, :3] @ np.array([0, 0, -1.0])
        ahead /= np.linalg.norm(ahead)
        if ahead[2] < 0.5:  # not looking down the gun (pose without sights)
            return None, None
        return eye[:3], ahead

    def probe(self) -> dict:
        return {'kind': self.kind, 'perRound': self.per_round, 'calibre': self.calibre, 'capacity': self.capacity,
                'rpm': self.rpm, 'fireModes': self.modes, 'name': self.name, 'body': self.body, 'labels': self.labels,
                'channels': self.channels, 'cues': sorted(self.d['cues']), 'config': {
                    k: self.cfg[k] for k in ('delay', 'auto', 'roundsPerCycle', 'damage', 'reload', 'reloadCycle',
                                             'reloadEnd', 'scope') if k in self.cfg},
                'bounds': {k: [self.placed[k][0].min(0).round(3).tolist(), self.placed[k][0].max(0).round(3).tolist()]
                           for k in self.labels},
                'points': {k: np.round(v, 3).tolist() for k, v in self.points.items()},
                'auto': {k: np.round(v, 3).tolist() for k, v in self.auto.items()}}


BODY_NAMES = ('Gun', 'Rifle', 'Body', 'MainBody', 'Launcher', 'Tube', 'Cannon', 'Internals,Rifle', 'FrameDark', 'Grip',
              'Stock')
POINTS = ('muzzle', 'breech', 'eject', 'trigger', 'grip_right', 'grip_left', 'butt', 'load', 'beltFeed',
          'charging_grab', 'pump_grab', 'eye', 'sightRear', 'sightFront')
CHANNEL_NAMES = [('magazine', r'^(mag(azine)?|clip|drum|battery|capacitor|belt)\d*$'),
                 ('charging_handle', r'handle|lever|slide$|^latch$'), ('bolt', r'bolt|breech'), ('pump', r'pump'),
                 ('cylinder', r'cylinder|drum'), ('hammer', r'hammer'), ('stock', r'stock'),
                 ('cover', r'cover|flap|lid|hood'), ('chamber', r'barrel')]


def channel_of(lab: str) -> str | None:
    low = lab.lower()
    for channel, pattern in CHANNEL_NAMES:
        if re.search(pattern, low):
            return channel
    return None


def prepare(out: Path, gun: Gun) -> dict:
    """Body + magazine part, groups at their held rest placement; role frames. -> report row."""
    g, d = gun.g, out / gun.id
    (d / 'parts').mkdir(parents=True, exist_ok=True)
    groups = dict(gun.placed)
    for name, boxes in g.get('cut', {}).items():  # Z-facing triangles with centroid in a box
        p, uv, n, tex = groups[name]
        t = p.reshape(-1, 3, 3)
        c = t.mean(1)
        f = np.cross(t[:, 1] - t[:, 0], t[:, 2] - t[:, 0])
        facing = np.abs(f[:, 2]) > 0.9 * np.linalg.norm(f, axis=1)
        drop = np.zeros(len(t), bool)
        for lo, hi in boxes:
            drop |= facing & np.all((c >= lo) & (c <= hi), axis=1)
        keep = np.repeat(~drop, 3)
        groups[name] = (p[keep], uv[keep], None if n is None else n[keep], tex)
    for src, boxes in g.get('split', {}).items():  # islands wholly inside a box -> own group
        p, uv, n, tex = groups[src]
        for name, box in boxes.items():
            take = np.repeat(island_mask(p, box), 3)
            groups[name] = (p[take], uv[take], None if n is None else n[take], tex)
            p, uv, n = p[~take], uv[~take], None if n is None else n[~take]
        groups[src] = (p, uv, n, tex)
    textures = list(dict.fromkeys(q[3] for q in groups.values()))
    images = [(gun.resources / 'assets' / t.split(':')[0] / t.split(':', 1)[1]).read_bytes() for t in textures]
    if 'shell' in g:  # family `round` part round_1: one mesh (loader centres on primitive 0), NTM casing tints
        part = Glb(images)
        prims = [part.primitive(canon(groups[k][0]), groups[k][1], None if groups[k][2] is None else canon(groups[k][2]),
                                part.tinted(textures.index(groups[k][3]), int(rgb, 16)))
                 for k, rgb in g['shell'].items()]
        part.doc['meshes'].append({'name': 'round_1', 'primitives': prims})
        part.doc['scenes'][0]['nodes'] = [part.node(name='round_1', mesh=0)]
        (d / 'parts' / 'round_1.glb').write_bytes(part.encode())
        shell = canon(np.concatenate([groups.pop(k)[0] for k in g['shell']]))
        gun.round_box = np.array([shell.min(0), shell.max(0)])
    if gun.optic:
        name = gun.optic['group']
        p, uv, n, tex = groups[name]
        inside = island_mask(p, gun.optic['box']) if 'box' in gun.optic else np.ones(len(p) // 3, bool)
        keep, take = np.repeat(~inside, 3), np.repeat(inside, 3)
        if keep.any():
            groups[name] = (p[keep], uv[keep], None if n is None else n[keep], tex)
        else:
            del groups[name]
        body_z = np.concatenate([q[0][:, 2] for k, q in groups.items() if k not in gun.magazine])
        metres = gun.g.get('lengthM', np.ptp(body_z) * UNIT_M) / np.ptp(body_z)
        p, uv, n = p[take], uv[take], None if n is None else n[take]
        glass = np.repeat(~lens_caps(canon(p) * metres), 3)
        optic = Glb(images)
        mesh = optic.mesh('optic', canon(p[glass]), uv[glass], None if n is None else canon(n[glass]),
                          textures.index(tex))
        optic.doc['scenes'][0]['nodes'] = [optic.node(name='optic', children=[mesh])]
        (d / 'parts' / 'optic.glb').write_bytes(optic.encode())
        gun.optic_bounds = np.array([canon(p[glass]).min(0), canon(p[glass]).max(0)])
    pt = gun.points
    roles = {r: pt[r] for r in ('muzzle', 'breech', 'eject', 'butt', 'grip_right', 'grip_left')}
    parts, files = [], [f'{gun.id}.glb']
    if gun.magazine:
        mag = np.concatenate([groups[k][0] for k in gun.magazine]) @ FLIP.T
        lo, hi = mag.min(0), mag.max(0)
        top = np.array([(lo[0] + hi[0]) / 2, hi[1], (lo[2] + hi[2]) / 2])
        part = Glb(images)
        meshes = [part.mesh(f'mag_{k.lower()}', canon(groups[k][0]) - top, groups[k][1],
                            None if groups[k][2] is None else canon(groups[k][2]), textures.index(groups[k][3]))
                  for k in gun.magazine]
        mount = part.node(name='ma_mount', translation=[0.0, 0.0, 0.0], extras={'mineassaultRole': 'mount'})
        root = part.node(name='magazine', children=[*meshes, mount],
                         extras={'mineassaultRole': 'root', 'credits': [{'title': 'magazine', 'credit': CREDIT}]})
        part.doc['nodes'][meshes[0]]['extras'] = {'sketchfabPart': 'magazine', 'placement': 'attached',
                                                 'bodyFrame': [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, *top.tolist(), 1]}
        part.doc['scenes'][0]['nodes'] = [root]
        (d / 'parts' / 'magazine_1.glb').write_bytes(part.encode())
        roles['mag_socket'] = tuple(FLIP.T @ top)  # FLIP is its own inverse
        parts = [{'category': 'magazine', 'method': 'ntm', 'name': 'magazine_1', 'placement': 'attached',
                  'bounds': [lo.round(5).tolist(), hi.round(5).tolist()], 'top': top.round(5).tolist(),
                  'file': 'parts/magazine_1.glb'}]
        files.append('parts/magazine_1.glb')
    if gun.per_round and generic(gun):  # else family loadSocket
        roles['load_socket'] = pt['load']
    if gun.kind == 'belt':
        roles['belt_feed'] = roles['belt_box_socket'] = pt['beltFeed']
    if generic(gun):
        if 'pump' in gun.channels.values():
            roles['pump_grab'] = pt['pump_grab']

    body = Glb(images)
    names = node_names(gun)
    kids = []
    for k, (p, uv, n, tex) in groups.items():
        if k in gun.magazine:
            continue
        name = names.get(k, k.lower())
        if k in g.get('pivot', {}):  # node origin at the pivot (OBJ units), mesh under it: def `jiggle` swings it
            at = canon(g['pivot'][k])
            mesh = body.mesh(f'{name} mesh', canon(p) - at, uv, None if n is None else canon(n), textures.index(tex))
            kids.append(body.node(name=name, translation=at.tolist(), children=[mesh]))
        else:
            kids.append(body.mesh(name, canon(p), uv, None if n is None else canon(n), textures.index(tex)))
    for role, at in roles.items():
        frame = {'name': f'ma_{role}', 'translation': canon(at).tolist(), 'extras': {'mineassaultRole': role}}
        if role == 'eject' and at[0] > 0:  # port on the gun's left: case exits canonical -X
            frame['rotation'] = [0.0, 1.0, 0.0, 0.0]
        kids.append(body.node(**frame))
    root = body.node(name=f'ntm_{gun.id}', children=kids,
                     extras={'mineassaultRole': 'root', 'credits': [{'title': gun.name, 'credit': CREDIT}]})
    body.doc['scenes'][0]['nodes'] = [root]
    (d / f'{gun.id}.glb').write_bytes(body.encode())

    pts = np.concatenate([canon(q[0]) for k, q in groups.items() if k not in gun.magazine])
    return {'model': gun.id, 'status': 'ok', 'kind': 'gun', 'files': files,
            'orientation': {'forward': '-Z', 'up': '+Y', 'method': 'ntm'}, 'length': round(float(np.ptp(pts[:, 2])), 4),
            'parts': parts, 'frames': {f'ma_{r}': 'ntm_gun_pack' for r in roles}, 'notes': []}


def island_mask(p: np.ndarray, box) -> np.ndarray:
    """Triangle soup -> per-triangle mask: welded island (shared positions) wholly inside `box`."""
    from malib.sketchfab_attachments import components
    u, inv = np.unique(np.round(p, 4), axis=0, return_inverse=True)
    tri = inv.reshape(-1, 3)
    lo, hi = np.asarray(box, float)
    out = np.zeros(len(tri), bool)
    for c in components(tri, u):
        out[c] = np.all((u[tri[c]] >= lo) & (u[tri[c]] <= hi))
    return out


def lens_caps(p: np.ndarray) -> np.ndarray:
    """Metric canonical soup -> per-triangle mask: Z-facing faces eye-side of MA's eyepiece disc overlapping its ring
    (NTM solid glass / caps / housing backs) => would occlude the PiP lens."""
    from malib.sketchfab_attachments import EYEPIECE_FILL, eyepiece
    disc = eyepiece(p).p
    c, ring = disc[0, :2], np.linalg.norm(disc[1, :2] - disc[0, :2]) / EYEPIECE_FILL
    t = p.reshape(-1, 3, 3)
    f = np.cross(t[:, 1] - t[:, 0], t[:, 2] - t[:, 0])
    facing = np.abs(f[:, 2]) > 0.9 * np.linalg.norm(f, axis=1)
    return facing & (t[:, :, 2].mean(1) >= disc[0, 2]) & (distance_2d(c, t[:, :, :2]) < ring)


def distance_2d(c: np.ndarray, t: np.ndarray) -> np.ndarray:
    """Point `c` -> triangles `t` [n, 3, 2]: distance (0 inside)."""
    edges = []
    for i in range(3):
        a, b = t[:, i], t[:, (i + 1) % 3]
        ab = b - a
        u = np.clip(np.einsum('ij,ij->i', c - a, ab) / np.maximum(np.einsum('ij,ij->i', ab, ab), 1e-18), 0, 1)
        edges.append(np.linalg.norm(a + ab * u[:, None] - c, axis=1))
    side = [np.sign((t[:, (i + 1) % 3, 0] - t[:, i, 0]) * (c[1] - t[:, i, 1])
                    - (t[:, (i + 1) % 3, 1] - t[:, i, 1]) * (c[0] - t[:, i, 0])) for i in range(3)]
    inside = (side[0] == side[1]) & (side[1] == side[2])
    return np.where(inside, 0.0, np.min(edges, axis=0))


def generic(gun: Gun) -> bool:
    return FAMILIES[gun.family][2]


def node_names(gun: Gun) -> dict:
    """OBJ group -> prepared node name: entry `names`; generic families: channel parts `<channel>`, `trigger`."""
    if not generic(gun):
        return gun.g.get('names', {})
    out = {k: node(c) for k, c in gun.channels.items() if c != 'magazine'}
    out.update({k: 'trigger' for k in gun.labels if k.lower() == 'trigger'})
    return {**out, **gun.g.get('names', {})}


def node(channel: str) -> str:
    """Generic part node name: MA matches `norm_name` (`_` -> space)."""
    return channel.replace('_', ' ')


def mm(at, metres: float) -> list[float]:
    return (canon(at) * metres * 1000).round(2).tolist()


def cal_rl(cal: str) -> str:
    return cal if ':' in cal else f'wflib:{cal}'


def family_of(ma: Path, key: str) -> dict:
    src, fam, is_generic = FAMILIES[key]
    f = json.loads((ma / 'tools/malib/specs' / f'{src}.json').read_text())['families'][fam]
    f = {k: v for k, v in f.items() if k not in FAMILY_STRIP}
    if not is_generic:
        return f
    f = {k: v for k, v in f.items() if k not in GENERIC_STRIP}
    f['operations'] = ['trigger']
    f.setdefault('grab', 'right_end')  # charging_grab feature on a charging_handle part
    f['action'] = 'open' if key in OPEN_ACTION else 'closed'
    if key == 'pistol':  # handgun: no butt on the shoulder
        f['stockless'] = True
    return f


def spec(ma: Path, guns: dict[str, Gun], rows: dict) -> dict:
    keys = {gun.family for gun in guns.values()}
    if 'carbine' in keys:  # the garand's reference def is the carbine's handling foley; its pack (WW2 content) is not always checked out
        keys |= FOLEY_FAMILIES
    families = {k: family_of(ma, k) for k in keys}
    out, mags, optics = {}, {}, {}
    for gun_id, gun in guns.items():
        g, pt = gun.g, gun.points
        length = gun.length = g.get('lengthM', round(rows[gun_id]['length'] * UNIT_M, 3))
        metres = length / rows[gun_id]['length']
        gun.metres = metres
        family = families[gun.family]
        frames = {}
        if 'sight' in g:  # hand-set iron line (y, rear z, front z)
            y, rear_z, front_z = g['sight']
            rear, front = canon((0, y, rear_z)), canon((0, y, front_z))
            line = (front - rear) / np.linalg.norm(front - rear)
            if family.get('eyeBehind') is not None or gun.family == 'bullpup':
                cheek = rear - line * g.get('eyeBehind', EYE_BEHIND) / metres
            else:
                butt = canon(pt['butt'])
                cheek = rear + line * ((butt[2] - CHEEK_FROM_BUTT / metres) - rear[2]) / line[2]
            frames.update(sight_rear=mm((0, y, rear_z), metres), sight_front=mm((0, y, front_z), metres),
                          cheek=(cheek * metres * 1000).round(2).tolist())
        elif 'eye' in pt:  # NTM aimed eye: cheek; sight line along the view
            frames.update(sight_rear=mm(pt['sightRear'], metres), sight_front=mm(pt['sightFront'], metres),
                          cheek=mm(pt['eye'], metres))
        else:
            raise SystemExit(f'{gun_id}: no aimed view in the dump; set "sight"')
        if 'grips' not in family:  # else stock_grips: motion source hands moved onto the trigger + stock section
            frames.update(grip_right=mm(pt['grip_right'], metres), grip_left=mm(pt['grip_left'], metres))
        if 'charging_grab' in g and not generic(gun):
            frames['charging_grab'] = mm(g['charging_grab'], metres)
        entry = {
            'recoil': g.get('recoil', DEFAULT_RECOIL.get(gun.family, DEFAULT_RECOIL['rifle'])), 'family': gun.family,
            'model': gun_id, 'name': gun.name, 'lengthM': length, 'barrelMm': g.get('barrelMm', round(length * 450)),
            'massKg': g.get('massKg', 4.0), 'calibre': gun.calibre, 'rpm': gun.rpm, 'fireModes': gun.modes,
            'irons': {'window': [0.6, 0.9] if 'sight' in g else [0.02, 0.98], 'align': False}, 'handguard': None,
            'frames': frames}
        definition = dict(g.get('def', {}))
        if gun.kind == 'mag':
            mag_key = f'{gun_id[4:]}_{gun.capacity}'
            mags[mag_key] = {'model': gun_id, 'capacity': gun.capacity, 'massKg': g.get('magKg', 0.3),
                             'name': f'{gun.name} magazine ({gun.capacity})'}
            entry['feed'] = {'magazine': {'accepts': [f'{NS}:mag/{mag_key}']}}
        elif gun.kind == 'internal':
            entry['feed'] = {'internal': {'capacity': gun.capacity, 'calibres': [cal_rl(gun.calibre)],
                                          'perRound': bool(gun.per_round)}}
        elif gun.kind == 'belt':
            mag_key = f'{gun_id[4:]}_box'
            mags[mag_key] = {'gun': gun_id, 'feed': 'belt', 'capacity': g.get('beltCapacity', 100),
                             'massKg': g.get('magKg', 3.0), 'name': f'{gun.name} belt'}
            entry['feed'] = {'belt': {'accepts': [f'{NS}:mag/{mag_key}']}}
        else:
            cell = {'accepts': g.get('accepts', CELL_TAGS[gun.kind])}
            delivery = definition.get('delivery', {}).get('type', 'round')
            if delivery in ('beam', 'spray'):
                cell['perSecond'] = g.get('perSecond', 2000 if gun.kind == 'energy' else 100)
            else:
                cell.update(perShot=g.get('perShot', 500 if gun.kind == 'energy' else 10), round=g['round'])
            if g.get('inventory'):  # MA inventory cell: fires straight from carried rounds, no reload
                cell['inventory'] = True
            if g.get('endless'):  # shots cost nothing: no cell, no reload
                cell = {'endless': True, 'round': g['round']}
            entry['feed'] = {gun.kind: cell}
            definition.setdefault('action', 'open')  # MA: cell feed => open
        if generic(gun):
            ops = ['trigger', *(CHANNEL_OPERATION[c] for c in dict.fromkeys(gun.channels.values())
                                if c in CHANNEL_OPERATION)]
            if gun.per_round:
                ops.append('single_round_load')
            definition['operations'] = ops
            entry['parts'] = {CHANNEL_ROLE[c]: f'^{node(c)}$' for c in gun.channels.values() if c != 'magazine'}
            entry['parts']['trigger'] = '^trigger$'
        else:
            entry['parts'] = {**{op: f'^{PART_NAMES[op]}$' for op in family['operations'] if op in PART_NAMES},
                              **g.get('roles', {})}
        if 'trigger' not in node_names(gun).values():
            entry['triggerAt'] = mm(pt['trigger'], metres)
        if 'bolt' in g:  # family motion drives a bolt channel; model has no bolt mesh
            entry['parts']['bolt'] = '^bolt$'
            entry['nodes'] = {'bolt': mm(g['bolt'], metres)}
            definition['operations'] = [*family['operations'], 'bolt']
        if 'zoom' in g:
            entry['ads'] = {'zoom': g['zoom']}
            if gun_id in ('gun_fatman', 'gun_charge_thrower'):
                entry['ads']['zeros'] = [0]  # NTM fires along the aim; MA's default 100 m zero lobs a 40-60 m/s round over everything near
        if gun.optic:
            key, s = f'{gun_id[4:]}_scope', gun.optic
            lo, hi = gun.optic_bounds * metres * 1000
            mount = [round((lo[0] + hi[0]) / 2, 2), round(lo[1], 2), round((lo[2] + hi[2]) / 2, 2)]
            frames['mount_socket:sight'] = mount
            definition['slots'] = {'sight': {'accepts': [f'{NS}:{key}'], 'default': f'{NS}:{key}'}}
            zoom = s['zoom'] if isinstance(s['zoom'], list) else [s['zoom']]
            sight = {'zoom': zoom, 'pip': True, 'reticle': f'mineassault:textures/reticle/{s["reticle"]}.png',
                     'reticleSize': RETICLE_MOA, 'channels': [{'id': 'main', 'zoom': zoom}],
                     **{k: s[k] for k in ('sensors', 'rangefinder') if k in s}}
            optics[key] = {'source': f'prepared_ntm/{gun_id}', 'part': 'optic', 'kind': 'sight', 'slot': 'sight',
                           'name': f'{gun.name} scope', 'scale': metres, 'lens': {'disc': True},
                           'eyeMm': s.get('eyeMm', round(mm(pt['grip_right'], metres)[2] + PISTOL_ADS_GRIP_MM
                                                         - hi[2], 1) if gun.family in STOCKLESS else EYE_RELIEF_MM),
                           'frames': {'mount': mount}, 'def': {'massKg': s.get('massKg', 0.5), 'sight': sight}}
        pivots = dict(g.get('pivots', {}))
        cover = next((k for k, c in gun.channels.items() if c == 'cover'), None)
        if cover and 'feed_cover' not in pivots and generic(gun):  # feed_cover is a frame: part re-parented under it
            pivots['feed_cover'] = gun.placed[cover][0].mean(0).tolist()
        if pivots:
            entry['partPivots'] = {role: mm(at, metres) for role, at in pivots.items()}
        if definition:
            entry['def'] = definition
        entry.update(g.get('entry', {}))
        out[gun_id] = entry
    return {'pack': PACK, 'tab': '[MA] NTM', 'namespace': NS, 'creator': 'ntm',
            'description': '[MA] NTM guns', 'requires': ['ma_synth', 'ma_recoil'], 'families': families,
            'calibres': {gun.calibre: {'round': None} for gun in guns.values() if gun.calibre}, 'magazines': mags,
            'guns': out}, optics


def held_rounds(target: Path, guns: dict[str, Gun]):
    """Entry `shell`: held_round rim / nose (held round centred on it) + chamber rim = NTM shell's rear centre at rest."""
    from glb_format import chunks, encode
    for gun_id, gun in guns.items():
        if gun.round_box is None:
            continue
        path = target / f'assets/{NS}/models/{gun_id}.glb'
        (_, head), (_, binary) = chunks(path)
        doc = json.loads(head)
        held = next(n for n in doc['nodes'] if (n.get('extras') or {}).get('mineassaultRole') == 'held_round')
        lo, hi = gun.round_box
        half = (hi[2] - lo[2]) / 2
        rim = np.array([(lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2, hi[2]]) - held['translation']
        held['extras'].update(mineassaultRoundBase=[0.0, 0.0, round(half, 5)],
                              mineassaultRoundNose=[0.0, 0.0, round(-half, 5)],
                              mineassaultChamberRim=[round(float(v), 5) for v in rim])
        path.write_bytes(encode(doc, binary))


def merge_optics(built: Path, target: Path):
    """MA attachment build of the integrated optics -> into the gun pack (models, textures, defs, lang, credits)."""
    for sub in ('assets', 'mineassault'):
        shutil.copytree(built / sub, target / sub, dirs_exist_ok=True,
                        ignore=shutil.ignore_patterns('en_us.json'))
    lang = target / f'assets/{NS}/lang/en_us.json'
    lang.write_text(json.dumps({**json.loads(lang.read_text()),
                                **json.loads((built / f'assets/{NS}/lang/en_us.json').read_text())}, indent=1) + '\n')
    credits = target / 'CREDITS.md'
    have = credits.read_text().splitlines()
    credits.write_text(''.join(line + '\n' for line in have + [
        line for line in (built / 'CREDITS.md').read_text().splitlines() if line.startswith('- ') and line not in have]))


def copy_model(model: Path, directory: Path) -> Path:
    from sketchfab_prepare import Scene
    dest = directory / model.name
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(model, dest)
    for image in Scene(model).doc.get('images', []):
        if 'uri' in image:
            texture = directory / image['uri']
            texture.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(model.parent / image['uri'], texture)
    return dest


def stinger_scope(target: Path, tmp: Path):
    """NTM aims the Stinger through the tube beside the launch tube, but has no scope overlay, so `auto_optic` skips it:
    cut that welded island out of the built body and mount it as a PiP optic (no-op once cut)."""
    from glb_format import chunks, encode
    from malib import sketchfab_attachments
    from malib.rig import metres_per_unit

    path = target / f'assets/{NS}/models/gun_stinger.glb'
    (_, head), (_, binary) = chunks(path)
    doc = json.loads(head)
    if any(n.get('name') == 'ma_mount_socket_sight' for n in doc['nodes']):
        return
    def_path = target / f'mineassault/{NS}/guns/gun_stinger.json'
    definition = json.loads(def_path.read_text())
    scale = metres_per_unit(definition)
    body = next(m for m in doc['meshes'] if m['name'] == 'stinger')['primitives'][0]

    def read(i, dtype, width):
        a = doc['accessors'][i]
        start = doc['bufferViews'][a['bufferView']].get('byteOffset', 0) + a.get('byteOffset', 0)
        return np.frombuffer(binary, dtype, a['count'] * width, start).reshape(-1, width)

    points = read(body['attributes']['POSITION'], np.float32, 3)
    kind = doc['accessors'][body['indices']]['componentType']
    tris = read(body['indices'], {5123: np.uint16, 5125: np.uint32}[kind], 1).reshape(-1, 3).astype(np.uint32)
    corners = points[tris]
    lo, hi = np.array([-1.9, 3.8, -8.3]), np.array([-0.9, 4.8, -5.4])  # model units: the scope tube
    tube = ((corners >= lo) & (corners <= hi)).all((1, 2))
    if not tube.any():
        raise SystemExit('gun_stinger: scope tube not found')
    glass = tube.copy()
    glass[tube] = ~lens_caps(corners[tube].reshape(-1, 3) * scale)

    def accessor(values, component, kind, **bounds) -> int:
        nonlocal binary
        data = values.tobytes()
        doc['bufferViews'].append({'buffer': 0, 'byteOffset': len(binary), 'byteLength': len(data)})
        doc['accessors'].append({'bufferView': len(doc['bufferViews']) - 1, 'componentType': component,
                                 'count': len(values), 'type': kind, **bounds})
        binary += data
        doc['buffers'][0]['byteLength'] = len(binary)
        return len(doc['accessors']) - 1

    # the optic gets its own vertices: shared ones would keep the whole gun in its bounds
    used, optic_tris = np.unique(tris[glass], return_inverse=True)
    attributes = {}
    for name, i in body['attributes'].items():
        kind = doc['accessors'][i]['type']
        values = read(i, np.float32, int(kind[-1]))[used]
        bounds = {'min': values.min(0).tolist(), 'max': values.max(0).tolist()} if name == 'POSITION' else {}
        attributes[name] = accessor(values, 5126, kind, **bounds)
    optic_primitive = {**body, 'attributes': attributes,
                       'indices': accessor(optic_tris.astype(np.uint32).ravel(), 5125, 'SCALAR')}
    body['indices'] = accessor(tris[~tube].ravel(), 5125, 'SCALAR')
    source = tmp / 'stinger' / 'stinger.glb'
    source.parent.mkdir(parents=True)
    optic = {**doc, 'meshes': [{'name': 'optic', 'primitives': [optic_primitive]}],
             'nodes': [{'name': 'optic', 'mesh': 0}], 'scenes': [{'nodes': [0]}], 'scene': 0}
    for image in doc['images']:
        dest = source.parent / image['uri']
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(path.parent / image['uri'], dest)
    source.write_bytes(encode(optic, binary))

    low, high = corners[tube].min((0, 1)) * scale * 1000, corners[tube].max((0, 1)) * scale * 1000
    mount = [round(float(v), 2) for v in ((low[0] + high[0]) / 2, low[1], (low[2] + high[2]) / 2)]
    sight = {'zoom': [1.2], 'pip': True, 'reticle': 'mineassault:textures/reticle/fine_cross.png',
             'reticleSize': RETICLE_MOA, 'channels': [{'id': 'main', 'zoom': [1.2]}]}
    attachment = {'local': str(source.parent), 'keep': '.', 'kind': 'sight', 'slot': 'sight', 'name': 'Stinger scope',
                  'scale': scale, 'lens': {'disc': True}, 'eyeMm': EYE_RELIEF_MM, 'frames': {'mount': mount},
                  'def': {'massKg': 0.5, 'sight': sight}}
    built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                            'attachments': {'stinger_scope': attachment}}, tmp)
    merge_optics(built, target)
    doc['nodes'].append({'name': 'ma_mount_socket_sight', 'translation': [v / 1000 / scale for v in mount],
                         'extras': {'mineassaultRole': 'mount_socket', 'mineassaultInterface': 'sight'}})
    root = next(n for n in doc['nodes'] if (n.get('extras') or {}).get('mineassaultRole') == 'root')
    root.setdefault('children', []).append(len(doc['nodes']) - 1)
    path.write_bytes(encode(doc, binary))
    definition['slots'] = {'sight': {'accepts': [f'{NS}:stinger_scope'], 'default': f'{NS}:stinger_scope'}}
    def_path.write_text(json.dumps(definition, indent=2) + '\n')


def g3_suppressor(target: Path, tmp: Path, zebra: Path | None = None):
    """Use Zebra's NTM silencer mesh as a removable G3 barrel attachment."""
    from malib import sketchfab_attachments
    from malib.rig import metres_per_unit
    from sketchfab_prepare import Scene

    model = target / f'assets/{NS}/models/gun_g3.glb'
    scene = Scene(model)
    socket = next(i for i, node in enumerate(scene.nodes)
                  if node.get('extras', {}).get('mineassaultRole') == 'mount_socket'
                  and node['extras'].get('mineassaultInterface') == 'barrel')
    path = target / f'mineassault/{NS}/guns/gun_g3.json'
    definition = json.loads(path.read_text())
    scale = metres_per_unit(definition)
    mount = (scene.world[socket][:3, 3] * scale * 1000).tolist()
    if zebra is None:
        zebra = target / f'assets/{NS}/models/gun_g3_zebra.glb'
        if not zebra.exists():
            zebra = WFNTM / f'src/main/resources/mineassault_packs/{PACK}/assets/{NS}/models/gun_g3_zebra.glb'
    source = tmp / 'gun_g3_zebra'
    copy_model(zebra, source)
    attachment = {'local': str(source), 'keep': r'(^| / )silencer( |$)',
                  'kind': 'barrel', 'slot': 'barrel', 'name': 'G3 suppressor', 'scale': scale,
                  'frames': {'mount': mount}, 'def': {'massKg': 0.3, 'suppressor': True, 'hideFlash': True}}
    built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                            'attachments': {'g3_suppressor': attachment}}, tmp)
    merge_optics(built, target)
    definition.setdefault('slots', {})['barrel'] = {'accepts': [f'{NS}:g3_suppressor'],
        'placement': {f'{NS}:g3_suppressor': {'hide': ['flash_hider']}}}
    for key in ('fireSuppressed', 'fireSuppressed3p'):
        definition['sounds'][key] = {'event': event('weapon.fire.silenced'), 'range': 16.0}
    path.write_text(json.dumps(definition, indent=2) + '\n')
    sounds_path = target / f'assets/{NS}/sounds.json'
    sounds = json.loads(sounds_path.read_text())
    sounds['ntm.weapon.fire.silenced'] = {'sounds': [{'name': 'hbm:weapon.fire.silenced', 'type': 'event'}]}
    sounds_path.write_text(json.dumps(sounds, indent=2) + '\n')


def g3_scope(target: Path, zebra: Path, fallback: Path):
    """Mount the existing Zebra scope on the same G3 receiver geometry."""
    from malib.glbedit import Glb
    from sketchfab_prepare import Scene

    path = target / f'assets/{NS}/models/gun_g3.glb'
    glb = Glb(path)
    root = next(i for i, n in enumerate(glb.nodes) if n.get('extras', {}).get('mineassaultRole') == 'root')
    source = Scene(zebra)
    src_root = next(i for i, n in enumerate(source.nodes) if n.get('extras', {}).get('mineassaultRole') == 'root')
    socket = next(i for i, n in enumerate(source.nodes) if n.get('extras', {}).get('mineassaultRole') == 'mount_socket'
                  and n['extras'].get('mineassaultInterface') == 'sight')
    at = (np.linalg.inv(source.world[src_root]) @ source.world[socket])[:3, 3].tolist()
    if not any(n.get('extras', {}).get('mineassaultInterface') == 'sight'
               and n.get('extras', {}).get('mineassaultRole') == 'mount_socket' for n in glb.nodes):
        glb.nodes[root].setdefault('children', []).append(len(glb.nodes))
        glb.nodes.append({'name': 'ma_mount_socket_sight', 'translation': at,
                          'extras': {'mineassaultRole': 'mount_socket', 'mineassaultInterface': 'sight'}})
        path.write_bytes(glb.encode())

    scope = f'mineassault/{NS}/attachments/g3_zebra_scope.json'
    if not (target / scope).exists():
        (target / scope).parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(fallback / scope, target / scope)
        copy_model(fallback / f'assets/{NS}/models/g3_zebra_scope.glb', target / f'assets/{NS}/models')
        with (target / 'CREDITS.md').open('a') as credits:
            credits.write('- `models/g3_zebra_scope.glb`: HBM\'s Nuclear Tech Mod (NTM Continuum port), weapon model\n')
    lang = target / f'assets/{NS}/lang/en_us.json'
    names = json.loads(lang.read_text())
    names['item.wfntm.g3_zebra_scope'] = 'G3 scope'
    lang.write_text(json.dumps(names, indent=1) + '\n')
    definition = target / f'mineassault/{NS}/guns/gun_g3.json'
    data = json.loads(definition.read_text())
    data.setdefault('slots', {})['sight'] = {'accepts': [f'{NS}:g3_zebra_scope']}
    definition.write_text(json.dumps(data, indent=2) + '\n')


def g3_stock_removal(target: Path, tmp: Path):
    """Keep existing guns stocked; fitting the sawed-off part hides the stock."""
    from malib import sketchfab_attachments
    from malib.glbedit import Glb
    from malib.rig import metres_per_unit

    path = target / f'assets/{NS}/models/gun_g3.glb'
    definition = target / f'mineassault/{NS}/guns/gun_g3.json'
    data = json.loads(definition.read_text())
    scale = metres_per_unit(data)
    _, parts = sketchfab_attachments.gather(path)
    stock = next(q for q in parts if q.path.endswith(' / stock'))
    rear = float(sketchfab_attachments.points([stock])[:, 2].min())
    glb = Glb(path)
    root = next(n for n in glb.nodes if n.get('extras', {}).get('mineassaultRole') == 'root')
    if not any(n.get('extras', {}).get('mineassaultInterface') == 'stock'
               and n.get('extras', {}).get('mineassaultRole') == 'mount_socket' for n in glb.nodes):
        root.setdefault('children', []).append(len(glb.nodes))
        glb.nodes.append({'name': 'ma_mount_socket_stock', 'translation': [0, 0, rear],
                          'extras': {'mineassaultRole': 'mount_socket', 'mineassaultInterface': 'stock'}})
        path.write_bytes(glb.encode())
    source = tmp / 'gun_g3'
    copy_model(path, source)
    mm = scale * 1000
    attachment = {'local': str(source), 'keep': r'(^| / )rifle( |$)', 'kind': 'barrel', 'slot': 'stock',
                  'name': 'G3 stock removal', 'scale': scale, 'frames': {'mount': [0, 0, (rear + 0.002) * mm]},
                  'within': [[-1000, -1000, (rear - 0.02) * mm], [1000, 1000, (rear + 0.02) * mm]],
                  'def': {'massKg': 0}}
    built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                            'attachments': {'g3_stock_removal': attachment}}, tmp / 'built')
    cap = built / f'assets/{NS}/models/g3_stock_removal.glb'
    model = Glb(cap)
    for node in model.nodes:
        if node.get('extras', {}).get('mineassaultRole') == 'muzzle':
            node.pop('extras')
    cap.write_bytes(model.encode())
    merge_optics(built, target)
    data.setdefault('slots', {})['stock'] = {'accepts': [f'{NS}:g3_stock_removal'],
        'placement': {f'{NS}:g3_stock_removal': {'hide': ['stock']}}}
    definition.write_text(json.dumps(data, indent=2) + '\n')


def g3_furniture(target: Path, resources: Path):
    """Use NTM's polymer and Zebra furniture textures."""
    import copy
    from malib import sketchfab_attachments
    from malib.glbedit import Glb
    from malib.rig import metres_per_unit

    path = target / f'assets/{NS}/models/gun_g3.glb'
    glb = Glb(path)
    root = next(n for n in glb.nodes if n.get('extras', {}).get('mineassaultRole') == 'root')
    nodes = {n.get('name'): i for i, n in enumerate(glb.nodes)}
    if 'stock_assembly' not in nodes:
        stock = nodes['stock']
        root['children'].remove(stock)
        root['children'].append(len(glb.nodes))
        glb.nodes.append({'name': 'stock_assembly', 'children': [stock]})
    assembly = next(n for n in glb.nodes if n.get('name') == 'stock_assembly')
    if 'ma_mount_socket_skin' not in nodes:
        root['children'].append(len(glb.nodes))
        glb.nodes.append({'name': 'ma_mount_socket_skin',
                          'extras': {'mineassaultRole': 'mount_socket', 'mineassaultInterface': 'skin'}})

    texture_dir = target / f'assets/{NS}/textures/sketchfab'
    texture_dir.mkdir(parents=True, exist_ok=True)
    for color in ('green', 'black', 'zebra'):
        texture = 'g3_zebra.png' if color == 'zebra' else f'g3_polymer_{color}.png'
        shutil.copy2(resources / f'assets/hbm/textures/models/weapons/{texture}', texture_dir / texture)
        if f'stock_{color}' not in nodes:
            image = len(glb.doc['images'])
            glb.doc['images'].append({'uri': f'../textures/sketchfab/{texture}', 'mimeType': 'image/png',
                                     'extras': {'resourceLocation': f'{NS}:textures/sketchfab/{texture}'}})
            tex = copy.deepcopy(glb.doc['textures'][0])
            tex['source'] = image
            tex_index = len(glb.doc['textures'])
            glb.doc['textures'].append(tex)
            material = copy.deepcopy(glb.doc['materials'][0])
            material['name'] = f'g3_polymer_{color}'
            material['pbrMetallicRoughness']['baseColorTexture']['index'] = tex_index
            mat_index = len(glb.doc['materials'])
            glb.doc['materials'].append(material)
        else:
            mesh = glb.nodes[nodes[f'stock_{color}']]['mesh']
            mat_index = glb.doc['meshes'][mesh]['primitives'][0]['material']
        for name, parent in (('rifle', root), ('stock', assembly)):
            if f'{name}_{color}' not in nodes:
                node = copy.deepcopy(glb.nodes[nodes[name]])
                node['name'] = f'{name}_{color}'
                mesh = copy.deepcopy(glb.doc['meshes'][node['mesh']])
                mesh['name'] = node['name']
                for primitive in mesh['primitives']:
                    primitive['material'] = mat_index
                node['mesh'] = len(glb.doc['meshes'])
                glb.doc['meshes'].append(mesh)
                parent.setdefault('children', []).append(len(glb.nodes))
                glb.nodes.append(node)
    path.write_bytes(glb.encode())

    definition = target / f'mineassault/{NS}/guns/gun_g3.json'
    data = json.loads(definition.read_text())
    hidden = data.setdefault('hide', [])
    for color in ('green', 'black', 'zebra'):
        for name in (f'rifle_{color}', f'stock_{color}'):
            if name not in hidden:
                hidden.append(name)
    stock = data['slots']['stock']['placement'][f'{NS}:g3_stock_removal']
    stock['hide'] = ['stock_assembly']
    slot = {'accepts': [], 'placement': {}}
    entries = {}
    scale = metres_per_unit(data) * 0.05
    with tempfile.TemporaryDirectory() as tmp:
        local = Path(tmp) / 'gun_g3'
        copy_model(path, local)
        _, parts = sketchfab_attachments.gather(path)
        for color in ('green', 'black', 'zebra'):
            part = next(q for q in parts if q.path.endswith(f' / stock_{color}'))
            points = sketchfab_attachments.points([part])
            center = ((points.min(0) + points.max(0)) * 0.5 * scale * 1000).tolist()
            modifiers = {} if color == 'zebra' else {'modifiers': {
                'recoilPitch': {'multiplier': 0.5}, 'recoilYaw': {'multiplier': 0.5}}}
            entries[f'g3_furniture_{color}'] = {
                'local': str(local), 'keep': rf'(^| / )stock_{color}( |$)', 'kind': 'barrel', 'slot': 'skin',
                'name': 'G3 Zebra furniture' if color == 'zebra' else f'G3 {color} polymer furniture',
                'scale': scale, 'frames': {'mount': center}, 'def': modifiers}
        built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                                'attachments': entries}, Path(tmp) / 'built')
        for color in ('green', 'black', 'zebra'):
            model_path = built / f'assets/{NS}/models/g3_furniture_{color}.glb'
            model = Glb(model_path)
            for node in model.nodes:
                if node.get('extras', {}).get('mineassaultRole') == 'muzzle':
                    node.pop('extras')
            model_path.write_bytes(model.encode())
            attachment_path = built / f'mineassault/{NS}/attachments/g3_furniture_{color}.json'
            attachment = json.loads(attachment_path.read_text())
            attachment['display']['gui'] = {'rotate': [0, -90, 0], 'scale': [0.75, 0.75, 0.75]}
            attachment_path.write_text(json.dumps(attachment, indent=2) + '\n')
        merge_optics(built, target)
    for color in ('green', 'black'):
        key = f'{NS}:g3_furniture_{color}'
        slot['accepts'].append(key)
        slot['placement'][key] = {'hide': ['rifle', 'stock'],
                                  'show': [f'rifle_{color}', f'stock_{color}']}
    key = f'{NS}:g3_furniture_zebra'
    slot['accepts'].append(key)
    slot['placement'][key] = {'hide': ['rifle', 'stock'], 'show': ['rifle_zebra', 'stock_zebra']}
    data['slots']['skin'] = slot
    definition.write_text(json.dumps(data, indent=2) + '\n')
    lang = target / f'assets/{NS}/lang/en_us.json'
    names = json.loads(lang.read_text())
    names.update({f'item.{NS}.g3_furniture_{c}': f'G3 {c} polymer furniture' for c in ('green', 'black')})
    names[f'item.{NS}.g3_furniture_zebra'] = 'G3 Zebra furniture'
    lang.write_text(json.dumps(names, indent=1) + '\n')
    credits = target / 'CREDITS.md'
    text = credits.read_text()
    for color in ('green', 'black'):
        line = f"- `textures/sketchfab/g3_polymer_{color}.png`: HBM's Nuclear Tech Mod (NTM Continuum port), weapon texture\n"
        if line not in text:
            text += line
    line = "- `textures/sketchfab/g3_zebra.png`: HBM's Nuclear Tech Mod (NTM Continuum port), weapon texture\n"
    if line not in text:
        text += line
    credits.write_text(text)


# Side-on, a short tube is a plain rectangle: turned so the open end shows.
CHOKE_ICON = [25, -50, 0]


def shotgun_choke(target: Path, tmp: Path, guns: list[str], key: str, name: str, radius: float,
                  offsets: tuple = (0,), z_shift: float = 0, length: float = .034, forward: float = .006):
    """Fit a visible choke to matching shotgun barrel sockets."""
    from io import BytesIO
    from PIL import Image
    from malib import sketchfab_attachments
    from malib.rig import metres_per_unit
    from sketchfab_prepare import Scene

    path = target / f'mineassault/{NS}/guns/{guns[0]}.json'
    gun = json.loads(path.read_text())
    scale = metres_per_unit(gun)
    scene = Scene(target / f'assets/{NS}/models/{guns[0]}.glb')
    socket = next(i for i, n in enumerate(scene.nodes) if n.get('extras', {}).get('mineassaultRole') == 'mount_socket'
                  and n['extras'].get('mineassaultInterface') == 'barrel')
    mount = scene.world[socket][:3, 3]
    # Open-ended collar, in the gun's model units: two grooves round the body, both ends in bare steel, the bore dark.
    wall = .004 if radius >= .01 else .001
    body, bare, dark, bore, groove, span = 1 / 6, 1 / 2, 5 / 6, radius - wall, radius - wall * .45, length + forward
    cut = [forward - span * at for at in (.3, .4, .5, .6)]
    outline = [(bore, forward), (radius, forward), (radius, cut[0]), (groove, cut[0]), (groove, cut[1]), (radius, cut[1]),
               (radius, cut[2]), (groove, cut[2]), (groove, cut[3]), (radius, cut[3]), (radius, -length), (bore, -length),
               (bore, forward)]
    triangles, uvs = [], []
    for offset in offsets:
        ox, oy = offset if isinstance(offset, tuple) else (offset, 0)
        for i in range(24):
            a, b = i * 2 * np.pi / 24, (i + 1) * 2 * np.pi / 24
            for (r0, z0), (r1, z1) in zip(outline, outline[1:]):
                p = [mount + np.array([ox + r * np.cos(t), oy + r * np.sin(t), z + z_shift]) / scale
                     for t, r, z in ((a, r0, z0), (b, r0, z0), (b, r1, z1), (a, r1, z1))]
                triangles.extend((p[0], p[1], p[2], p[0], p[2], p[3]))
                uvs.extend([(dark if r0 == r1 == bore else bare if bore in (r0, r1) else body, .5)] * 6)
    png = BytesIO()
    swatch = Image.new('RGBA', (3, 1), (55, 57, 54, 255))
    swatch.putpixel((1, 0), (126, 128, 124, 255))
    swatch.putpixel((2, 0), (14, 14, 14, 255))
    swatch.save(png, format='PNG')
    glb = Glb([png.getvalue()])
    glb.doc['asset']['copyright'] = 'WFNTM'
    mesh = glb.mesh('choke', np.array(triangles), np.array(uvs), None)
    glb.doc['scenes'][0]['nodes'] = [mesh]
    tmp.mkdir(parents=True, exist_ok=True)
    source = tmp / 'choke'
    source.mkdir()
    (source / 'choke.glb').write_bytes(glb.encode())
    at = (mount * scale * 1000).tolist()
    entry = {'local': str(source), 'keep': 'choke', 'kind': 'barrel', 'slot': 'barrel',
             'name': name, 'scale': scale, 'frames': {'mount': at},
             'def': {'massKg': 0.08, 'modifiers': {'pattern': {'multiplier': 0.5}}}}
    built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                            'attachments': {key: entry}}, tmp / 'built')
    merge_optics(built, target)
    item = target / f'mineassault/{NS}/attachments/{key}.json'
    choke = json.loads(item.read_text())
    # The slot fits the longest side; turned, a short tube is wider than that.
    points = np.array(triangles)
    (sx, sy), (cx, cy) = (f(np.radians(CHOKE_ICON[:2])) for f in (np.sin, np.cos))
    turned = points @ np.array([[cy, 0, sy], [sx * sy, cx, -sx * cy]]).T
    fit = float(np.ptp(points, axis=0).max() / np.ptp(turned, axis=0).max())
    choke['display']['gui'] = {'rotate': CHOKE_ICON, 'scale': [round(min(1, fit), 3)] * 3}
    item.write_text(json.dumps(choke, indent=2) + '\n')
    for gun_id in guns:
        path = target / f'mineassault/{NS}/guns/{gun_id}.json'
        gun = json.loads(path.read_text())
        accepts = gun.setdefault('slots', {}).setdefault('barrel', {}).setdefault('accepts', [])
        if f'{NS}:{key}' not in accepts:
            accepts.append(f'{NS}:{key}')
        path.write_text(json.dumps(gun, indent=2) + '\n')


def maresleg_choke(target: Path, tmp: Path):
    """Barrel parts mount at the receiver, so the sawn-off barrel's muzzle is ahead of its mount too."""
    from malib.glbedit import Glb as EditableGlb
    from malib.rig import metres_per_unit
    path = target / f'assets/{NS}/models/gun_maresleg.glb'
    gun = json.loads((target / f'mineassault/{NS}/guns/gun_maresleg.json').read_text())
    glb = EditableGlb(path)
    muzzle = next(n for n in glb.nodes if n.get('extras', {}).get('mineassaultRole') == 'muzzle')['translation'][2]
    socket = next(n for n in glb.nodes if n.get('extras', {}).get('mineassaultInterface') == 'barrel')
    socket['translation'][2] = -3.75
    path.write_bytes(glb.encode())
    shotgun_choke(target, tmp, ['gun_maresleg'], 'maresleg_choke', "Mare's Leg choke", 0.019,
                  z_shift=(muzzle + 3.75) * metres_per_unit(gun))


def pepperbox_choke(target: Path, tmp: Path):
    """Six short collars rotate with the Pepperbox barrel cluster."""
    from malib.glbedit import Glb as EditableGlb
    from malib.gltf import decompose
    from sketchfab_prepare import Scene

    path = target / f'assets/{NS}/models/gun_pepperbox.glb'
    scene = Scene(path)
    cylinder = next(i for i, n in enumerate(scene.nodes) if n.get('name') == 'cylinder')
    socket = next(i for i, n in enumerate(scene.nodes) if n.get('extras', {}).get('mineassaultInterface') == 'barrel')
    glb = EditableGlb(path)
    if socket not in glb.nodes[cylinder].get('children', []):
        for node in glb.nodes:
            if socket in node.get('children', []):
                node['children'].remove(socket)
        t, r, s = decompose(np.linalg.inv(scene.world[cylinder]) @ scene.world[socket])
        glb.nodes[socket].pop('matrix', None)
        glb.nodes[socket].update(translation=t.tolist(), rotation=r.tolist(), scale=s.tolist())
        glb.nodes[cylinder].setdefault('children', []).append(socket)
        path.write_bytes(glb.encode())
    offsets = tuple((.0089 * np.sin(i * np.pi / 3), .0089 * np.cos(i * np.pi / 3)) for i in range(6))
    shotgun_choke(target, tmp, ['gun_pepperbox'], 'pepperbox_choke', 'Pepperbox choke', .0045, offsets,
                  length=.012, forward=.003)


def liberator_choke(target: Path, tmp: Path):
    """Four collars follow the Liberator's rotating four-barrel assembly."""
    from malib.glbedit import Glb as EditableGlb
    from malib.gltf import decompose
    from sketchfab_prepare import Scene

    path = target / f'assets/{NS}/models/gun_liberator.glb'
    scene = Scene(path)
    chamber = next(i for i, n in enumerate(scene.nodes) if n.get('name') == 'chamber')
    socket = next(i for i, n in enumerate(scene.nodes) if n.get('extras', {}).get('mineassaultInterface') == 'barrel')
    glb = EditableGlb(path)
    if socket not in glb.nodes[chamber].get('children', []):
        for node in glb.nodes:
            if socket in node.get('children', []):
                node['children'].remove(socket)
        t, r, s = decompose(np.linalg.inv(scene.world[chamber]) @ scene.world[socket])
        glb.nodes[socket].pop('matrix', None)
        glb.nodes[socket].update(translation=t.tolist(), rotation=r.tolist(), scale=s.tolist())
        glb.nodes[chamber].setdefault('children', []).append(socket)
        path.write_bytes(glb.encode())
    shotgun_choke(target, tmp, ['gun_liberator'], 'liberator_choke', 'Liberator choke', .009,
                  ((-.01, -.01), (-.01, .01), (.01, -.01), (.01, .01)))


def sacred_dragon(target: Path, resources: Path, tmp: Path):
    """Convert the standard double barrel with NTM's short Sacred Dragon barrel and finish."""
    import copy
    from malib import sketchfab_attachments
    from malib.glbedit import Glb as EditableGlb
    from malib.rig import metres_per_unit
    from sketchfab_prepare import Scene

    path = target / f'assets/{NS}/models/gun_double_barrel.glb'
    definition = target / f'mineassault/{NS}/guns/gun_double_barrel.json'
    fallback = WFNTM / f'src/main/resources/mineassault_packs/{PACK}/assets/{NS}/models/gun_double_barrel_sacred_dragon.glb'
    variant = target / f'assets/{NS}/models/gun_double_barrel_sacred_dragon.glb'
    if not variant.exists():
        variant = fallback
    scale = metres_per_unit(json.loads(definition.read_text()))
    original = Scene(path)
    socket = next(i for i, n in enumerate(original.nodes) if n.get('extras', {}).get('mineassaultInterface') == 'barrel')
    mount = original.world[socket][:3, 3]
    other = Scene(variant)
    muzzle = next(i for i, n in enumerate(other.nodes) if n.get('extras', {}).get('mineassaultRole') == 'muzzle')
    exit_pos = other.world[muzzle][:3, 3]
    glb = EditableGlb(path)
    nodes = {n.get('name'): i for i, n in enumerate(glb.nodes)}
    names = ['stock', 'buckle', 'charging handle', 'shells']
    for name in names + ['chamber']:
        node = glb.nodes[nodes[name]]
        if 'mesh' in node:
            node.setdefault('children', []).append(len(glb.nodes))
            glb.nodes.append({'name': name + '_sacred_base', 'mesh': node.pop('mesh')})
    nodes = {n.get('name'): i for i, n in enumerate(glb.nodes)}
    texture = 'double_barrel_sacred_dragon.png'
    texture_dir = target / f'assets/{NS}/textures/sketchfab'
    texture_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(resources / f'assets/hbm/textures/models/weapons/{texture}', texture_dir / texture)
    if 'stock_sacred' not in nodes:
        image = len(glb.doc['images'])
        glb.doc['images'].append({'uri': f'../textures/sketchfab/{texture}', 'mimeType': 'image/png',
                                  'extras': {'resourceLocation': f'{NS}:textures/sketchfab/{texture}'}})
        tex = copy.deepcopy(glb.doc['textures'][0]); tex['source'] = image
        tex_id = len(glb.doc['textures']); glb.doc['textures'].append(tex)
        material = copy.deepcopy(glb.doc['materials'][0])
        material['pbrMetallicRoughness']['baseColorTexture']['index'] = tex_id
        mat_id = len(glb.doc['materials']); glb.doc['materials'].append(material)
        for name in names:
            parent = glb.nodes[nodes[name]]
            base = glb.nodes[nodes[name + '_sacred_base']]
            node = copy.deepcopy(base); node['name'] = name + '_sacred'
            mesh = copy.deepcopy(glb.doc['meshes'][node['mesh']]); mesh['name'] = node['name']
            for primitive in mesh['primitives']:
                primitive['material'] = mat_id
            node['mesh'] = len(glb.doc['meshes']); glb.doc['meshes'].append(mesh)
            parent['children'].append(len(glb.nodes)); glb.nodes.append(node)
    path.write_bytes(glb.encode())
    local = tmp / 'gun_double_barrel_sacred_dragon'
    copy_model(variant, local)
    key = 'double_barrel_sacred_dragon_conversion'
    entry = {'local': str(local), 'keep': r'(^| / )chamber( |$)', 'kind': 'barrel', 'slot': 'barrel',
             'name': 'Sacred Dragon conversion', 'scale': scale,
             'frames': {'mount': (mount * scale * 1000).tolist(), 'muzzle': (exit_pos * scale * 1000).tolist()},
             'def': {'modifiers': {'damage': {'multiplier': 1.5}, 'durability': {'multiplier': 6},
                                   'pattern': {'multiplier': 1.35}}}}
    built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                            'attachments': {key: entry}}, tmp / 'built')
    merge_optics(built, target)
    gun = json.loads(definition.read_text())
    slot = gun.setdefault('slots', {}).setdefault('barrel', {'accepts': []})
    item = f'{NS}:{key}'
    if item not in slot['accepts']:
        slot['accepts'].append(item)
    show = [name + '_sacred' for name in names]
    slot.setdefault('placement', {})[item] = {'hide': [name + '_sacred_base' for name in names]
                                               + ['chamber_sacred_base', 'barrelshort'], 'show': show}
    for name in show:
        if name not in gun.setdefault('hide', []):
            gun['hide'].append(name)
    definition.write_text(json.dumps(gun, indent=2) + '\n')
    credits = target / 'CREDITS.md'
    text = credits.read_text()
    line = f"- `textures/sketchfab/{texture}`: HBM's Nuclear Tech Mod (NTM Continuum port), weapon texture\n"
    if line not in text:
        credits.write_text(text + line)


def double_barrel_choke(target: Path, tmp: Path):
    """Two choke collars move with the break-action barrel."""
    from malib.glbedit import Glb as EditableGlb
    from malib.gltf import decompose
    from malib.rig import metres_per_unit
    from sketchfab_prepare import Scene

    path = target / f'assets/{NS}/models/gun_double_barrel.glb'
    gun = json.loads((target / f'mineassault/{NS}/guns/gun_double_barrel.json').read_text())
    scale = metres_per_unit(gun)
    scene = Scene(path)
    chamber = next(i for i, n in enumerate(scene.nodes) if n.get('name') == 'chamber')
    socket = next(i for i, n in enumerate(scene.nodes) if n.get('extras', {}).get('mineassaultRole') == 'mount_socket'
                  and n['extras'].get('mineassaultInterface') == 'barrel')
    glb = EditableGlb(path)
    variant = target / f'assets/{NS}/models/gun_double_barrel_sacred_dragon.glb'
    if not variant.exists():
        variant = WFNTM / f'src/main/resources/mineassault_packs/{PACK}/assets/{NS}/models/gun_double_barrel_sacred_dragon.glb'
    short = Scene(variant)
    short_muzzle = next(i for i, n in enumerate(short.nodes) if n.get('extras', {}).get('mineassaultRole') == 'muzzle')
    muzzle = next(i for i, n in enumerate(scene.nodes) if n.get('extras', {}).get('mineassaultRole') == 'muzzle')
    desired = scene.world[socket].copy()
    desired[:3, 3] = short.world[short_muzzle][:3, 3]
    desired[2, 3] += 0.25
    if socket not in glb.nodes[chamber].get('children', []):
        for node in glb.nodes:
            if socket in node.get('children', []):
                node['children'].remove(socket)
        glb.nodes[chamber].setdefault('children', []).append(socket)
    t, r, s = decompose(np.linalg.inv(scene.world[chamber]) @ desired)
    glb.nodes[socket].pop('matrix', None)
    glb.nodes[socket].update(translation=t.tolist(), rotation=r.tolist(), scale=s.tolist())
    path.write_bytes(glb.encode())
    socket_x = desired[0, 3] * scale
    z_shift = (scene.world[muzzle][2, 3] - desired[2, 3]) * scale
    shotgun_choke(target, tmp, ['gun_double_barrel'], 'double_barrel_choke', 'Double-barrel choke', 0.0215,
                  (-0.0215 - socket_x, 0.0215 - socket_x), z_shift)


def amat_suppressor(target: Path, tmp: Path, penance: Path | None = None):
    """Reuse the Penance silencer for the standard AMAT."""
    from malib import sketchfab_attachments
    from malib.rig import metres_per_unit
    from sketchfab_prepare import Scene

    path = target / f'mineassault/{NS}/guns/gun_amat.json'
    gun = json.loads(path.read_text())
    scale = metres_per_unit(gun)
    model = Scene(target / f'assets/{NS}/models/gun_amat.glb')
    socket = next(i for i, n in enumerate(model.nodes) if n.get('extras', {}).get('mineassaultRole') == 'mount_socket'
                  and n['extras'].get('mineassaultInterface') == 'barrel')
    mount = (model.world[socket][:3, 3] * scale * 1000).tolist()
    if penance is None:
        penance = target / f'assets/{NS}/models/gun_amat_penance.glb'
    local = tmp / 'gun_amat_penance'
    copy_model(penance, local)
    attachment = {'local': str(local), 'keep': r'(^| / )silencer( |$)', 'kind': 'barrel', 'slot': 'barrel',
                  'name': 'AMAT suppressor', 'scale': scale, 'frames': {'mount': mount},
                  'def': {'massKg': 0.5, 'suppressor': True, 'hideFlash': True}}
    built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                            'attachments': {'amat_suppressor': attachment}}, tmp / 'built')
    merge_optics(built, target)
    gun.setdefault('slots', {})['barrel'] = {'accepts': [f'{NS}:amat_suppressor'],
        'placement': {f'{NS}:amat_suppressor': {'hide': ['muzzlebrake']}}}
    for key in ('fireSuppressed', 'fireSuppressed3p'):
        gun['sounds'][key] = {'event': f'{NS}:ntm.weapon.silencer_shoot', 'range': 16.0}
    path.write_text(json.dumps(gun, indent=2) + '\n')
    sounds_path = target / f'assets/{NS}/sounds.json'
    sounds = json.loads(sounds_path.read_text())
    sounds['ntm.weapon.silencer_shoot'] = {'sounds': [{'name': 'hbm:weapon.silencer_shoot', 'type': 'event'}]}
    sounds_path.write_text(json.dumps(sounds, indent=2) + '\n')


def panzerschreck_shield_removal(target: Path, tmp: Path):
    """Remove the shield while leaving a small tube fitting as the attachment item."""
    from malib import sketchfab_attachments
    from malib.glbedit import Glb as EditableGlb
    from malib.rig import metres_per_unit

    path = target / f'assets/{NS}/models/gun_panzerschreck.glb'
    definition = target / f'mineassault/{NS}/guns/gun_panzerschreck.json'
    gun = json.loads(definition.read_text())
    scale = metres_per_unit(gun)
    _, parts = sketchfab_attachments.gather(path)
    shield = next(p for p in parts if p.path.endswith(' / shield'))
    bounds = sketchfab_attachments.points([shield])
    z = float((bounds[:, 2].min() + bounds[:, 2].max()) / 2)
    glb = EditableGlb(path)
    root = next(n for n in glb.nodes if n.get('extras', {}).get('mineassaultRole') == 'root')
    existing = next((n for n in glb.nodes if n.get('name') == 'ma_mount_socket_shield'), None)
    if existing:
        existing['extras']['mineassaultInterface'] = 'skin'
        path.write_bytes(glb.encode())
    if not any(n.get('extras', {}).get('mineassaultInterface') == 'skin' for n in glb.nodes):
        root.setdefault('children', []).append(len(glb.nodes))
        glb.nodes.append({'name': 'ma_mount_socket_shield', 'translation': [0, 0, z],
                          'extras': {'mineassaultRole': 'mount_socket', 'mineassaultInterface': 'skin'}})
        path.write_bytes(glb.encode())
    from io import BytesIO
    from PIL import Image
    local = tmp / 'shield_fitting'
    local.mkdir(parents=True, exist_ok=True)
    points = []
    for i in range(24):
        a, b = i * 2 * np.pi / 24, (i + 1) * 2 * np.pi / 24
        r = 0.045 / scale
        p = [np.array([r * np.cos(t), r * np.sin(t), z + dz / scale])
             for t, dz in ((a, -.006), (b, -.006), (b, .006), (a, .006))]
        points.extend((p[0], p[1], p[2], p[0], p[2], p[3]))
    png = BytesIO()
    Image.new('RGBA', (1, 1), (60, 60, 55, 255)).save(png, format='PNG')
    fitting = Glb([png.getvalue()])
    fitting.doc['scenes'][0]['nodes'] = [fitting.mesh('fitting', np.array(points), np.zeros((len(points), 2)), None)]
    (local / 'shield_fitting.glb').write_bytes(fitting.encode())
    mm = scale * 1000
    entry = {'local': str(local), 'keep': 'fitting', 'kind': 'barrel', 'slot': 'skin',
             'name': 'Panzerschreck shield removal', 'scale': scale, 'frames': {'mount': [0, 0, z * mm]},
             'def': {'massKg': 0}}
    built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                            'attachments': {'panzerschreck_shield_removal': entry}}, tmp / 'built')
    model_path = built / f'assets/{NS}/models/panzerschreck_shield_removal.glb'
    item_model = EditableGlb(model_path)
    for node in item_model.nodes:
        if node.get('extras', {}).get('mineassaultRole') == 'muzzle':
            node.pop('extras')
    model_path.write_bytes(item_model.encode())
    merge_optics(built, target)
    gun.setdefault('slots', {}).pop('shield', None)
    gun['slots']['skin'] = {'accepts': [f'{NS}:panzerschreck_shield_removal'],
        'placement': {f'{NS}:panzerschreck_shield_removal': {'hide': ['shield']}}}
    definition.write_text(json.dumps(gun, indent=2) + '\n')


def ntm_silencer(target: Path, resources: Path, tmp: Path, gun_id: str, obj: str, title: str):
    """Fit NTM's own silencer mesh to a gun's barrel socket."""
    from malib import sketchfab_attachments
    from malib.rig import metres_per_unit
    from sketchfab_prepare import Scene

    path = target / f'mineassault/{NS}/guns/{gun_id}.json'
    gun = json.loads(path.read_text())
    scale = metres_per_unit(gun)
    scene = Scene(target / f'assets/{NS}/models/{gun_id}.glb')
    socket = next(i for i, n in enumerate(scene.nodes) if n.get('extras', {}).get('mineassaultRole') == 'mount_socket'
                  and n['extras'].get('mineassaultInterface') == 'barrel')
    mount = scene.world[socket][:3, 3]
    p, uv, normal = obj_groups(resources / f'assets/hbm/models/weapons/{obj}.obj')['Silencer']
    p = canon(p)
    if normal is not None:
        normal = canon(normal)
    lo, hi = p.min(axis=0), p.max(axis=0)
    p = p - np.array([(lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2, hi[2]]) + mount
    front = mount + np.array([0, 0, lo[2] - hi[2]])
    texture = (resources / f'assets/hbm/textures/models/weapons/{obj}.png').read_bytes()
    glb = Glb([texture])
    glb.doc['asset']['copyright'] = "HBM's Nuclear Tech Mod (NTM Continuum port)"
    glb.doc['scenes'][0]['nodes'] = [glb.mesh('silencer', p, uv, normal)]
    local = tmp / 'source'
    local.mkdir(parents=True, exist_ok=True)
    (local / 'source.glb').write_bytes(glb.encode())
    key = gun_id.removeprefix('gun_') + '_suppressor'
    entry = {'local': str(local), 'keep': 'silencer', 'kind': 'barrel', 'slot': 'barrel', 'name': title,
             'scale': scale, 'frames': {'mount': (mount * scale * 1000).tolist(),
                                        'muzzle': (front * scale * 1000).tolist()},
             'def': {'massKg': 0.3, 'suppressor': True, 'hideFlash': True}}
    built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                            'attachments': {key: entry}}, tmp / 'built')
    merge_optics(built, target)
    accepts = gun.setdefault('slots', {}).setdefault('barrel', {}).setdefault('accepts', [])
    if f'{NS}:{key}' not in accepts:
        accepts.append(f'{NS}:{key}')
    for sound in ('fireSuppressed', 'fireSuppressed3p'):
        gun.setdefault('sounds', {})[sound] = {'event': event('weapon.fire.silenced'), 'range': 16.0}
    path.write_text(json.dumps(gun, indent=2) + '\n')
    sounds_path = target / f'assets/{NS}/sounds.json'
    sounds = json.loads(sounds_path.read_text())
    sounds['ntm.weapon.fire.silenced'] = {'sounds': [{'name': 'hbm:weapon.fire.silenced', 'type': 'event'}]}
    sounds_path.write_text(json.dumps(sounds, indent=2) + '\n')
    credits = target / 'CREDITS.md'
    text = credits.read_text()
    line = f"- `models/{key}.glb`: HBM's Nuclear Tech Mod (NTM Continuum port), weapon model and texture\n"
    if line not in text:
        credits.write_text(text + line)


def greasegun_furniture(target: Path, resources: Path, tmp: Path):
    """Restore NTM's clean Grease Gun finish and its furniture stats."""
    import copy
    from malib import sketchfab_attachments
    from malib.glbedit import Glb
    from malib.gltf import decompose
    from malib.rig import metres_per_unit

    model_path = target / f'assets/{NS}/models/gun_greasegun.glb'
    glb = Glb(model_path)
    nodes = {n.get('name'): i for i, n in enumerate(glb.nodes)}
    root = next(n for n in glb.nodes if n.get('extras', {}).get('mineassaultRole') == 'root')
    if 'ma_mount_socket_skin' not in nodes:
        root.setdefault('children', []).append(len(glb.nodes))
        glb.nodes.append({'name': 'ma_mount_socket_skin',
                          'extras': {'mineassaultRole': 'mount_socket', 'mineassaultInterface': 'skin'}})
    texture = 'greasegun_clean.png'
    texture_dir = target / f'assets/{NS}/textures/sketchfab'
    texture_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(resources / f'assets/hbm/textures/models/weapons/{texture}', texture_dir / texture)
    if 'gun_clean' not in nodes:
        image = len(glb.doc['images'])
        glb.doc['images'].append({'uri': f'../textures/sketchfab/{texture}', 'mimeType': 'image/png',
                                  'extras': {'resourceLocation': f'{NS}:textures/sketchfab/{texture}'}})
        tex = copy.deepcopy(glb.doc['textures'][0]); tex['source'] = image
        tex_id = len(glb.doc['textures']); glb.doc['textures'].append(tex)
        material = copy.deepcopy(glb.doc['materials'][0])
        material['pbrMetallicRoughness']['baseColorTexture']['index'] = tex_id
        mat_id = len(glb.doc['materials']); glb.doc['materials'].append(material)
        for name in ('gun', 'stock', 'charging handle', 'flap'):
            original = nodes[name]
            source = glb.nodes[original]
            if name in ('stock', 'charging handle'):
                parent = source
                base = {'name': name + '_base', 'mesh': source.pop('mesh')}
                parent.setdefault('children', []).append(len(glb.nodes)); glb.nodes.append(base)
                source = base
            else:
                parent = next(n for n in glb.nodes if original in n.get('children', []))
            node = copy.deepcopy(source)
            node['name'] = name + '_clean'
            node.pop('extras', None)
            mesh = copy.deepcopy(glb.doc['meshes'][node['mesh']]); mesh['name'] = node['name']
            for primitive in mesh['primitives']:
                primitive['material'] = mat_id
            node['mesh'] = len(glb.doc['meshes']); glb.doc['meshes'].append(mesh)
            parent.setdefault('children', []).append(len(glb.nodes)); glb.nodes.append(node)
    for node in glb.nodes:
        if node.get('name') in ('gun', 'flap', 'gun_clean', 'flap_clean') and 'matrix' in node:
            t, r, s = decompose(np.asarray(node.pop('matrix'), float).reshape(4, 4).T)
            node.update(translation=t.tolist(), rotation=r.tolist(), scale=s.tolist())
    model_path.write_bytes(glb.encode())

    definition = target / f'mineassault/{NS}/guns/gun_greasegun.json'
    gun = json.loads(definition.read_text())
    original = ['gun', 'stock_base', 'charging handle_base', 'flap']
    clean = ['gun_clean', 'stock_clean', 'charging handle_clean', 'flap_clean']
    slot = gun.setdefault('slots', {}).setdefault('skin', {'accepts': [], 'placement': {}})
    key = f'{NS}:greasegun_furniture'
    if key not in slot['accepts']:
        slot['accepts'].append(key)
    slot['placement'][key] = {'hide': original, 'show': clean}
    for name in clean:
        if name not in gun.setdefault('hide', []):
            gun['hide'].append(name)
    local = tmp / 'gun_greasegun'
    copy_model(model_path, local)
    # spread: NTM zeroes the innate 0.015 of a 0.015 + 0.025 hip cone; MA has one spread scale
    entry = {'local': str(local), 'keep': r'(^| / )gun_clean( |$)', 'kind': 'barrel', 'slot': 'skin',
             'name': 'Grease Gun refurbished furniture', 'scale': metres_per_unit(gun) * 0.05,
             'frames': {'mount': [0, 0, 0]}, 'def': {'modifiers': {
                 'damage': {'multiplier': 5 / 3}, 'durability': {'multiplier': 3},
                 'rpm': {'multiplier': 2}, 'spread': {'multiplier': 0.625}}}}
    built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                            'attachments': {'greasegun_furniture': entry}}, tmp / 'built')
    item_model = built / f'assets/{NS}/models/greasegun_furniture.glb'
    item_glb = Glb(item_model)
    for node in item_glb.nodes:
        if node.get('extras', {}).get('mineassaultRole') == 'muzzle':
            node.pop('extras')
    item_model.write_bytes(item_glb.encode())
    item_path = built / f'mineassault/{NS}/attachments/greasegun_furniture.json'
    item = json.loads(item_path.read_text())
    item['display']['gui'] = {'rotate': [0, -90, 0], 'scale': [0.75, 0.75, 0.75]}
    item_path.write_text(json.dumps(item, indent=2) + '\n')
    merge_optics(built, target)
    definition.write_text(json.dumps(gun, indent=2) + '\n')
    lang = target / f'assets/{NS}/lang/en_us.json'
    translations = json.loads(lang.read_text())
    translations[f'item.{NS}.greasegun_furniture'] = 'Grease Gun refurbished furniture'
    lang.write_text(json.dumps(translations, indent=1) + '\n')
    credits = target / 'CREDITS.md'
    text = credits.read_text()
    line = f"- `textures/sketchfab/{texture}`: HBM's Nuclear Tech Mod (NTM Continuum port), weapon texture\n"
    if line not in text:
        credits.write_text(text + line)


def ntm_bayonet(target: Path, resources: Path, tmp: Path, gun_id: str, obj: str, texture: str, title: str):
    """Fit the NTM bayonet mesh and enable its alternate-fire feature."""
    from malib import sketchfab_attachments
    from malib.glbedit import Glb as EditableGlb
    from malib.rig import metres_per_unit
    from sketchfab_prepare import Scene

    path = target / f'mineassault/{NS}/guns/{gun_id}.json'
    gun = json.loads(path.read_text())
    scale = metres_per_unit(gun)
    scene = Scene(target / f'assets/{NS}/models/{gun_id}.glb')
    socket = next(i for i, n in enumerate(scene.nodes) if n.get('extras', {}).get('mineassaultRole') == 'mount_socket'
                  and n['extras'].get('mineassaultInterface') == 'barrel')
    at = scene.world[socket][:3, 3]
    p, uv, normal = obj_groups(resources / f'assets/hbm/models/weapons/{obj}.obj')['Bayonet']
    p = canon(p)
    if normal is not None:
        normal = canon(normal)
    local = tmp / 'bayonet'
    local.mkdir(parents=True, exist_ok=True)
    source = Glb([(resources / f'assets/hbm/textures/models/weapons/{texture}').read_bytes()])
    source.doc['asset']['copyright'] = "HBM's Nuclear Tech Mod (NTM Continuum port)"
    source.doc['scenes'][0]['nodes'] = [source.mesh('bayonet', p, uv, normal)]
    (local / 'bayonet.glb').write_bytes(source.encode())
    key = gun_id.removeprefix('gun_') + '_bayonet'
    entry = {'local': str(local), 'keep': 'bayonet', 'kind': 'barrel', 'slot': 'barrel', 'name': title,
             'scale': scale, 'frames': {'mount': (at * scale * 1000).tolist()}, 'def': {'massKg': .4}}
    built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                            'attachments': {key: entry}}, tmp / 'built')
    model_path = built / f'assets/{NS}/models/{key}.glb'
    model = EditableGlb(model_path)
    for node in model.nodes:
        if node.get('extras', {}).get('mineassaultRole') == 'muzzle':
            node.pop('extras')
    model_path.write_bytes(model.encode())
    merge_optics(built, target)
    accepts = gun.setdefault('slots', {}).setdefault('barrel', {}).setdefault('accepts', [])
    if f'{NS}:{key}' not in accepts:
        accepts.append(f'{NS}:{key}')
    gun.setdefault('features', {})[f'{NS}:bayonet'] = {}
    gun['altFire'] = {'feature': f'{NS}:bayonet'}
    path.write_text(json.dumps(gun, indent=2) + '\n')
    family = gun_id.removeprefix('gun_')
    motion_dir = target / f'assets/{NS}/models/motions/{family}'
    inspect = motion_dir / 'inspect.glb'
    source_motion = Scene(inspect)
    motion = EditableGlb(inspect)
    original = source_motion.doc['animations'][0]
    for node in motion.nodes:
        if node.get('extras', {}).get('mineassaultMotionChannel') == 'stock':
            node['extras'].pop('mineassaultMotionChannel')
    motion.doc['animations'] = [{'name': 'stab', 'samplers': [], 'channels': []}]
    times = np.linspace(0, 1.5, 31)
    def offset(t):
        if t <= .25:
            return np.array([0, 1, -2]) * np.sin((t / .25) * np.pi / 2)
        if t <= .5:
            return np.array([0, 1, -2])
        if t <= .75:
            return np.array([0, 1, -2]) + np.array([0, 0, 7]) * (1 - np.cos((t - .5) / .25 * np.pi / 2))
        if t <= 1:
            return np.array([0, 1, 5])
        return np.array([0, 1, 5]) * (1 + np.cos((t - 1) / .5 * np.pi)) / 2
    for channel in original['channels']:
        node = channel['target']['node']
        prop = channel['target']['path']
        if source_motion.nodes[node].get('extras', {}).get('mineassaultMotionChannel') == 'stock':
            continue
        value = source_motion.floats(original['samplers'][channel['sampler']]['output'])[0]
        values = np.array([value + canon(offset(t)) * scale if source_motion.nodes[node].get('name') == 'motion_weapon'
                           and prop == 'translation' else value for t in times])
        motion.add_channel(0, node, prop, times, values)
    (motion_dir / 'stab.glb').write_bytes(motion.encode())
    motion_def = target / f'mineassault/{NS}/motions/{family}/stab.json'
    motion_def.parent.mkdir(parents=True, exist_ok=True)
    motion_def.write_text(json.dumps({'family': f'{NS}:{family}', 'action': 'stab',
        'model': f'{NS}:models/motions/{family}/stab.glb', 'clip': 'stab', 'start': 0, 'end': 1.5, 'speed': 1}, indent=2) + '\n')
    credits = target / 'CREDITS.md'
    text = credits.read_text()
    line = f"- `models/{key}.glb`: HBM's Nuclear Tech Mod (NTM Continuum port), weapon model and texture\n"
    if line not in text:
        credits.write_text(text + line)


def ntm_scope(target: Path, resources: Path, tmp: Path, gun_id: str, obj: str, texture: str, title: str):
    """Fit a scope exported from the gun's original NTM model."""
    from malib import sketchfab_attachments
    from malib.glbedit import Glb as EditableGlb
    from malib.rig import metres_per_unit

    path = target / f'assets/{NS}/models/{gun_id}.glb'
    definition = target / f'mineassault/{NS}/guns/{gun_id}.json'
    gun = json.loads(definition.read_text())
    scale = metres_per_unit(gun)
    p, uv, normal = obj_groups(resources / f'assets/hbm/models/weapons/{obj}.obj')['Scope']
    p = canon(p)
    if normal is not None:
        normal = canon(normal)
    lo, hi = p.min(axis=0), p.max(axis=0)
    at = np.array([(lo[0] + hi[0]) / 2, lo[1], (lo[2] + hi[2]) / 2])
    model = EditableGlb(path)
    if not any(n.get('extras', {}).get('mineassaultInterface') == 'sight' for n in model.nodes):
        root = next(n for n in model.nodes if n.get('extras', {}).get('mineassaultRole') == 'root')
        root.setdefault('children', []).append(len(model.nodes))
        model.nodes.append({'name': 'ma_mount_socket_sight', 'translation': at.tolist(),
                            'extras': {'mineassaultRole': 'mount_socket', 'mineassaultInterface': 'sight'}})
        path.write_bytes(model.encode())
    local = tmp / 'scope'
    local.mkdir(parents=True, exist_ok=True)
    source = Glb([(resources / f'assets/hbm/textures/models/weapons/{texture}').read_bytes()])
    source.doc['asset']['copyright'] = "HBM's Nuclear Tech Mod (NTM Continuum port)"
    source.doc['scenes'][0]['nodes'] = [source.mesh('scope', p, uv, normal)]
    (local / 'scope.glb').write_bytes(source.encode())
    key = gun_id.removeprefix('gun_') + '_scope'
    sight = {'zoom': [3.0], 'pip': True, 'reticle': 'mineassault:textures/reticle/german4.png',
             'reticleSize': RETICLE_MOA, 'channels': [{'id': 'main', 'zoom': [3.0]}]}
    entry = {'local': str(local), 'keep': 'scope', 'kind': 'sight', 'slot': 'sight', 'name': title,
             'scale': scale, 'lens': {'disc': True}, 'eyeMm': EYE_RELIEF_MM,
             'frames': {'mount': (at * scale * 1000).tolist()}, 'def': {'massKg': .5, 'sight': sight}}
    ring = sketchfab_attachments.EYEPIECE_RING
    sketchfab_attachments.EYEPIECE_RING = 0.35  # the charge thrower's eyepiece is narrow beside its mounting plate
    try:
        built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                                'attachments': {key: entry}}, tmp / 'built')
    finally:
        sketchfab_attachments.EYEPIECE_RING = ring
    merge_optics(built, target)
    slot = gun.setdefault('slots', {}).setdefault('sight', {})
    accepts = slot.setdefault('accepts', [])
    if f'{NS}:{key}' not in accepts:
        accepts.append(f'{NS}:{key}')
    if gun_id == 'gun_carbine':
        slot.setdefault('placement', {})[f'{NS}:{key}'] = {'hide': ['ironsight']}
    definition.write_text(json.dumps(gun, indent=2) + '\n')
    credits = target / 'CREDITS.md'
    text = credits.read_text()
    line = f"- `models/{key}.glb`: HBM's Nuclear Tech Mod (NTM Continuum port), weapon model and texture\n"
    if line not in text:
        credits.write_text(text + line)


def heavy_revolver_scope(target: Path):
    """Fit the existing Lil Mac scope to the identical standard revolver."""
    import copy
    from malib.glbedit import Glb as EditableGlb
    from sketchfab_prepare import Scene

    source = WFNTM / f'src/main/resources/mineassault_packs/{PACK}'
    variant = target / f'assets/{NS}/models/gun_heavy_revolver_lilmac.glb'
    if not variant.exists():
        variant = source / f'assets/{NS}/models/gun_heavy_revolver_lilmac.glb'
    scope = target / f'mineassault/{NS}/attachments/heavy_revolver_lilmac_scope.json'
    if not scope.exists():
        scope.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source / f'mineassault/{NS}/attachments/heavy_revolver_lilmac_scope.json', scope)
        copy_model(source / f'assets/{NS}/models/heavy_revolver_lilmac_scope.glb', target / f'assets/{NS}/models')
    model_path = target / f'assets/{NS}/models/gun_heavy_revolver.glb'
    glb = EditableGlb(model_path)
    if not any(n.get('extras', {}).get('mineassaultInterface') == 'sight' for n in glb.nodes):
        model = Scene(variant)
        i = next(i for i, n in enumerate(model.nodes) if n.get('extras', {}).get('mineassaultInterface') == 'sight')
        node = copy.deepcopy(model.nodes[i])
        node.pop('children', None)
        root = next(n for n in glb.nodes if n.get('extras', {}).get('mineassaultRole') == 'root')
        root.setdefault('children', []).append(len(glb.nodes)); glb.nodes.append(node)
        model_path.write_bytes(glb.encode())
    path = target / f'mineassault/{NS}/guns/gun_heavy_revolver.json'
    gun = json.loads(path.read_text())
    accepts = gun.setdefault('slots', {}).setdefault('sight', {}).setdefault('accepts', [])
    if f'{NS}:heavy_revolver_lilmac_scope' not in accepts:
        accepts.append(f'{NS}:heavy_revolver_lilmac_scope')
    path.write_text(json.dumps(gun, indent=2) + '\n')
    lang = target / f'assets/{NS}/lang/en_us.json'
    translations = json.loads(lang.read_text())
    translations[f'item.{NS}.heavy_revolver_lilmac_scope'] = 'Lil Mac scope'
    lang.write_text(json.dumps(translations, indent=1) + '\n')


def same_model_skins(target: Path, resources: Path, tmp: Path, gun_id: str, variants: list[tuple[str, str, str]]):
    """Add NTM finishes for variants whose geometry and UVs match the base gun."""
    import copy
    from malib import sketchfab_attachments
    from malib.glbedit import Glb as EditableGlb
    from malib.rig import metres_per_unit

    path = target / f'assets/{NS}/models/{gun_id}.glb'
    definition = target / f'mineassault/{NS}/guns/{gun_id}.json'
    gun = json.loads(definition.read_text())
    glb = EditableGlb(path)
    root = next(n for n in glb.nodes if n.get('extras', {}).get('mineassaultRole') == 'root')
    if not any(n.get('extras', {}).get('mineassaultInterface') == 'skin' for n in glb.nodes):
        root.setdefault('children', []).append(len(glb.nodes))
        glb.nodes.append({'name': 'ma_mount_socket_skin',
                          'extras': {'mineassaultRole': 'mount_socket', 'mineassaultInterface': 'skin'}})
    marker = '_finish_base'
    for node in list(glb.nodes):
        if (node.get('extras') or {}).get('mineassaultRole') == 'extractor':  # bare steel under every finish
            continue
        if 'mesh' in node and '_finish_' not in node.get('name', '') and not node.get('name', '').startswith('tier_'):
            mesh = node.pop('mesh')
            node.setdefault('children', []).append(len(glb.nodes))
            glb.nodes.append({'name': node['name'] + marker, 'mesh': mesh})
    bases = [(i, n) for i, n in enumerate(glb.nodes) if n.get('name', '').endswith(marker)]
    texture_dir = target / f'assets/{NS}/textures/sketchfab'
    texture_dir.mkdir(parents=True, exist_ok=True)
    for variant, texture, title in variants:
        shutil.copy2(resources / f'assets/hbm/textures/models/weapons/{texture}', texture_dir / texture)
        if not any(n.get('name') == f'{bases[0][1]["name"]}_{variant}' for n in glb.nodes):
            image = len(glb.doc['images'])
            glb.doc['images'].append({'uri': f'../textures/sketchfab/{texture}', 'mimeType': 'image/png',
                                      'extras': {'resourceLocation': f'{NS}:textures/sketchfab/{texture}'}})
            tex = copy.deepcopy(glb.doc['textures'][0]); tex['source'] = image
            tex_id = len(glb.doc['textures']); glb.doc['textures'].append(tex)
            material = copy.deepcopy(glb.doc['materials'][0])
            material['pbrMetallicRoughness']['baseColorTexture']['index'] = tex_id
            mat_id = len(glb.doc['materials']); glb.doc['materials'].append(material)
            for i, base in bases:
                parent = next(n for n in glb.nodes if i in n.get('children', []))
                node = copy.deepcopy(base); node['name'] = f'{base["name"]}_{variant}'
                mesh = copy.deepcopy(glb.doc['meshes'][node['mesh']]); mesh['name'] = node['name']
                for primitive in mesh['primitives']:
                    primitive['material'] = mat_id
                node['mesh'] = len(glb.doc['meshes']); glb.doc['meshes'].append(mesh)
                parent['children'].append(len(glb.nodes)); glb.nodes.append(node)
    path.write_bytes(glb.encode())
    slot = gun.setdefault('slots', {}).setdefault('skin', {'accepts': [], 'placement': {}})
    for variant, texture, title in variants:
        key = f'{NS}:{gun_id.removeprefix("gun_")}_finish_{variant}'
        show = [f'{n["name"]}_{variant}' for _, n in bases]
        if key not in slot['accepts']:
            slot['accepts'].append(key)
        slot['placement'][key] = {'hide': [n['name'] for _, n in bases], 'show': show}
        for name in show:
            if name not in gun.setdefault('hide', []):
                gun['hide'].append(name)
        local = tmp / variant / gun_id
        copy_model(path, local)
        first = bases[0][1]['name'] + '_' + variant
        entry = {'local': str(local), 'keep': rf'(^| / ){re.escape(first)}( |$)', 'kind': 'barrel', 'slot': 'skin',
                 'name': title, 'scale': metres_per_unit(gun) * 0.05, 'frames': {'mount': [0, 0, 0]}}
        built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                                'attachments': {key.split(':')[1]: entry}}, tmp / f'built_{variant}')
        model_path = built / f'assets/{NS}/models/{key.split(":")[1]}.glb'
        item_model = EditableGlb(model_path)
        for node in item_model.nodes:
            if node.get('extras', {}).get('mineassaultRole') == 'muzzle':
                node.pop('extras')
        model_path.write_bytes(item_model.encode())
        item_path = built / f'mineassault/{NS}/attachments/{key.split(":")[1]}.json'
        item = json.loads(item_path.read_text()); item['display']['gui'] = {'rotate': [0, -90, 0], 'scale': [0.75] * 3}
        item_path.write_text(json.dumps(item, indent=2) + '\n')
        merge_optics(built, target)
    definition.write_text(json.dumps(gun, indent=2) + '\n')
    credits = target / 'CREDITS.md'
    text = credits.read_text()
    for _, texture, _ in variants:
        line = f"- `textures/sketchfab/{texture}`: HBM's Nuclear Tech Mod (NTM Continuum port), weapon texture\n"
        if line not in text:
            text += line
    credits.write_text(text)


def henry_skins(target: Path, resources: Path, tmp: Path):
    """Lincoln and Counter use the Henry mesh; expose their textures as finishes."""
    import copy
    from malib import sketchfab_attachments
    from malib.glbedit import Glb as EditableGlb
    from malib.gltf import decompose
    from malib.rig import metres_per_unit

    path = target / f'assets/{NS}/models/gun_henry.glb'
    definition = target / f'mineassault/{NS}/guns/gun_henry.json'
    gun = json.loads(definition.read_text())
    glb = EditableGlb(path)
    nodes = {n.get('name'): i for i, n in enumerate(glb.nodes)}
    root = next(n for n in glb.nodes if n.get('extras', {}).get('mineassaultRole') == 'root')
    if 'ma_mount_socket_skin' not in nodes:
        root.setdefault('children', []).append(len(glb.nodes))
        glb.nodes.append({'name': 'ma_mount_socket_skin',
                          'extras': {'mineassaultRole': 'mount_socket', 'mineassaultInterface': 'skin'}})
    names = ['gun', 'sight', 'hammer', 'charging handle', 'front', 'bullet']
    for name in ('hammer', 'charging handle'):
        source = glb.nodes[nodes[name]]
        if 'mesh' in source:
            source.setdefault('children', []).append(len(glb.nodes))
            glb.nodes.append({'name': name + '_base', 'mesh': source.pop('mesh')})
    nodes = {n.get('name'): i for i, n in enumerate(glb.nodes)}
    bases = ['gun', 'sight', 'hammer_base', 'charging handle_base', 'front', 'bullet']
    texture_dir = target / f'assets/{NS}/textures/sketchfab'
    texture_dir.mkdir(parents=True, exist_ok=True)
    for variant in ('lincoln', 'counter'):
        texture = f'henry_{variant}.png'
        shutil.copy2(resources / f'assets/hbm/textures/models/weapons/{texture}', texture_dir / texture)
        if f'gun_{variant}' not in nodes:
            image = len(glb.doc['images'])
            glb.doc['images'].append({'uri': f'../textures/sketchfab/{texture}', 'mimeType': 'image/png',
                                      'extras': {'resourceLocation': f'{NS}:textures/sketchfab/{texture}'}})
            tex = copy.deepcopy(glb.doc['textures'][0]); tex['source'] = image
            tex_id = len(glb.doc['textures']); glb.doc['textures'].append(tex)
            material = copy.deepcopy(glb.doc['materials'][0])
            material['pbrMetallicRoughness']['baseColorTexture']['index'] = tex_id
            mat_id = len(glb.doc['materials']); glb.doc['materials'].append(material)
            for name, base in zip(names, bases):
                original = nodes[base]
                parent = next(n for n in glb.nodes if original in n.get('children', []))
                node = copy.deepcopy(glb.nodes[original]); node['name'] = f'{name}_{variant}'
                node.pop('extras', None)
                mesh = copy.deepcopy(glb.doc['meshes'][node['mesh']]); mesh['name'] = node['name']
                for primitive in mesh['primitives']:
                    primitive['material'] = mat_id
                node['mesh'] = len(glb.doc['meshes']); glb.doc['meshes'].append(mesh)
                parent.setdefault('children', []).append(len(glb.nodes)); glb.nodes.append(node)
        for node in glb.nodes:
            if node.get('name') in bases + [f'{name}_{variant}' for name in names] and 'matrix' in node:
                t, r, s = decompose(np.asarray(node.pop('matrix'), float).reshape(4, 4).T)
                node.update(translation=t.tolist(), rotation=r.tolist(), scale=s.tolist())
        nodes = {n.get('name'): i for i, n in enumerate(glb.nodes)}
    path.write_bytes(glb.encode())
    slot = gun.setdefault('slots', {}).setdefault('skin', {'accepts': [], 'placement': {}})
    for variant in ('lincoln', 'counter'):
        key = f'{NS}:henry_skin_{variant}'
        variants = [f'{name}_{variant}' for name in names]
        if key not in slot['accepts']:
            slot['accepts'].append(key)
        slot['placement'][key] = {'hide': bases, 'show': variants}
        for name in variants:
            if name not in gun.setdefault('hide', []):
                gun['hide'].append(name)
        local = tmp / variant / 'gun_henry'
        copy_model(path, local)
        entry = {'local': str(local), 'keep': rf'(^| / )gun_{variant}( |$)', 'kind': 'barrel', 'slot': 'skin',
                 'name': f'Henry {variant.title()} finish', 'scale': metres_per_unit(gun) * 0.05,
                 'frames': {'mount': [0, 0, 0]}}
        built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                                'attachments': {f'henry_skin_{variant}': entry}}, tmp / f'built_{variant}')
        model_path = built / f'assets/{NS}/models/henry_skin_{variant}.glb'
        item_model = EditableGlb(model_path)
        for node in item_model.nodes:
            if node.get('extras', {}).get('mineassaultRole') == 'muzzle':
                node.pop('extras')
        model_path.write_bytes(item_model.encode())
        item_path = built / f'mineassault/{NS}/attachments/henry_skin_{variant}.json'
        item = json.loads(item_path.read_text()); item['display']['gui'] = {'rotate': [0, -90, 0], 'scale': [0.75] * 3}
        item_path.write_text(json.dumps(item, indent=2) + '\n')
        merge_optics(built, target)
    definition.write_text(json.dumps(gun, indent=2) + '\n')
    credits = target / 'CREDITS.md'
    text = credits.read_text()
    for variant in ('lincoln', 'counter'):
        line = f"- `textures/sketchfab/henry_{variant}.png`: HBM's Nuclear Tech Mod (NTM Continuum port), weapon texture\n"
        if line not in text:
            text += line
    credits.write_text(text)


def uzi_saturnite(target: Path, resources: Path, tmp: Path):
    """Apply the NTM Saturnite texture to the Uzi's body, stock and moving handle."""
    import copy
    from malib import sketchfab_attachments
    from malib.glbedit import Glb
    from malib.gltf import decompose
    from malib.rig import metres_per_unit
    import numpy as np

    path = target / f'assets/{NS}/models/gun_uzi.glb'
    glb = Glb(path)
    nodes = {n.get('name'): i for i, n in enumerate(glb.nodes)}
    root = next(n for n in glb.nodes if n.get('extras', {}).get('mineassaultRole') == 'root')
    if 'ma_mount_socket_skin' not in nodes:
        root['children'].append(len(glb.nodes))
        glb.nodes.append({'name': 'ma_mount_socket_skin',
                          'extras': {'mineassaultRole': 'mount_socket', 'mineassaultInterface': 'skin'}})
    texture = 'uzi_saturnite.png'
    texture_dir = target / f'assets/{NS}/textures/sketchfab'
    texture_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(resources / f'assets/hbm/textures/models/weapons/{texture}', texture_dir / texture)
    if 'gun_saturnite' not in nodes:
        image = len(glb.doc['images'])
        glb.doc['images'].append({'uri': f'../textures/sketchfab/{texture}', 'mimeType': 'image/png',
                                  'extras': {'resourceLocation': f'{NS}:textures/sketchfab/{texture}'}})
        tex = copy.deepcopy(glb.doc['textures'][0]); tex['source'] = image
        index = len(glb.doc['textures']); glb.doc['textures'].append(tex)
        material = copy.deepcopy(glb.doc['materials'][0])
        material['pbrMetallicRoughness']['baseColorTexture']['index'] = index
        mat = len(glb.doc['materials']); glb.doc['materials'].append(material)
        for name in ('gun', 'stockfront', 'stockback', 'charging handle'):
            original = nodes[name]
            source = glb.nodes[original]
            if name == 'charging handle':
                parent = source
                base = {'name': 'charging_handle_base', 'mesh': source.pop('mesh')}
                parent.setdefault('children', []).append(len(glb.nodes)); glb.nodes.append(base)
                source = base
            else:
                parent = next(n for n in glb.nodes if original in n.get('children', []))
            node = copy.deepcopy(source)
            node['name'] = name + '_saturnite'
            node.pop('extras', None)
            mesh = copy.deepcopy(glb.doc['meshes'][node['mesh']]); mesh['name'] = node['name']
            for primitive in mesh['primitives']:
                primitive['material'] = mat
            node['mesh'] = len(glb.doc['meshes']); glb.doc['meshes'].append(mesh)
            parent.setdefault('children', []).append(len(glb.nodes)); glb.nodes.append(node)
    for node in glb.nodes:
        if node.get('name') in ('stockfront', 'stockback', 'stockfront_saturnite', 'stockback_saturnite') and 'matrix' in node:
            t, r, s = decompose(np.asarray(node.pop('matrix'), float).reshape(4, 4).T)
            node.update(translation=t.tolist(), rotation=r.tolist(), scale=s.tolist())
    path.write_bytes(glb.encode())

    definition = target / f'mineassault/{NS}/guns/gun_uzi.json'
    gun = json.loads(definition.read_text())
    names = ('gun', 'stockfront', 'stockback', 'charging_handle_base')
    variants = ['gun_saturnite', 'stockfront_saturnite', 'stockback_saturnite', 'charging handle_saturnite']
    slot = gun.setdefault('slots', {}).setdefault('skin', {'accepts': [], 'placement': {}})
    key = f'{NS}:uzi_saturnite'
    if key not in slot['accepts']:
        slot['accepts'].append(key)
    slot['placement'][key] = {'hide': list(names), 'show': variants}
    for name in variants:
        if name not in gun.setdefault('hide', []):
            gun['hide'].append(name)
    local = tmp / 'gun_uzi'
    copy_model(path, local)
    entry = {'local': str(local), 'keep': r'(^| / )gun_saturnite( |$)', 'kind': 'barrel', 'slot': 'skin',
             'name': 'Uzi Saturnite furniture', 'scale': metres_per_unit(gun) * 0.05,
             'frames': {'mount': [0, 0, 0]}, 'def': {'modifiers': {
                 'damage': {'multiplier': 2}, 'durability': {'multiplier': 5}}}}
    built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                            'attachments': {'uzi_saturnite': entry}}, tmp / 'built')
    model_path = built / f'assets/{NS}/models/uzi_saturnite.glb'
    model = Glb(model_path)
    for node in model.nodes:
        if node.get('extras', {}).get('mineassaultRole') == 'muzzle':
            node.pop('extras')
    model_path.write_bytes(model.encode())
    item_path = built / f'mineassault/{NS}/attachments/uzi_saturnite.json'
    item = json.loads(item_path.read_text())
    item['display']['gui'] = {'rotate': [0, -90, 0], 'scale': [0.75, 0.75, 0.75]}
    item_path.write_text(json.dumps(item, indent=2) + '\n')
    merge_optics(built, target)
    definition.write_text(json.dumps(gun, indent=2) + '\n')
    lang = target / f'assets/{NS}/lang/en_us.json'
    translations = json.loads(lang.read_text())
    translations[f'item.{NS}.uzi_saturnite'] = 'Uzi Saturnite furniture'
    lang.write_text(json.dumps(translations, indent=1) + '\n')
    credits = target / 'CREDITS.md'
    text = credits.read_text()
    line = f"- `textures/sketchfab/{texture}`: HBM's Nuclear Tech Mod (NTM Continuum port), weapon texture\n"
    if line not in text:
        credits.write_text(text + line)


def amat_skins(target: Path, resources: Path, tmp: Path):
    """Apply the shared AMAT model's alternate NTM textures to its moving parts."""
    import copy
    from malib import sketchfab_attachments
    from malib.glbedit import Glb
    from malib.rig import metres_per_unit

    path = target / f'assets/{NS}/models/gun_amat.glb'
    glb = Glb(path)
    nodes = {n.get('name'): i for i, n in enumerate(glb.nodes)}
    root = next(n for n in glb.nodes if n.get('extras', {}).get('mineassaultRole') == 'root')
    bolt = next(n for n in glb.nodes if n.get('extras', {}).get('mineassaultRole') == 'bolt')
    if 'muzzlebrake_assembly' not in nodes:
        root['children'].remove(nodes['muzzlebrake'])
        root['children'].append(len(glb.nodes))
        glb.nodes.append({'name': 'muzzlebrake_assembly', 'children': [nodes['muzzlebrake']]})
    brake = next(n for n in glb.nodes if n.get('name') == 'muzzlebrake_assembly')
    if 'ma_mount_socket_skin' not in nodes:
        root['children'].append(len(glb.nodes))
        glb.nodes.append({'name': 'ma_mount_socket_skin',
                          'extras': {'mineassaultRole': 'mount_socket', 'mineassaultInterface': 'skin'}})
    texture_dir = target / f'assets/{NS}/textures/sketchfab'
    texture_dir.mkdir(parents=True, exist_ok=True)
    for variant in ('subtlety', 'penance'):
        texture = f'amat_{variant}.png'
        shutil.copy2(resources / f'assets/hbm/textures/models/weapons/{texture}', texture_dir / texture)
        if f'gun_{variant}' in nodes:
            continue
        image = len(glb.doc['images'])
        glb.doc['images'].append({'uri': f'../textures/sketchfab/{texture}', 'mimeType': 'image/png',
                                  'extras': {'resourceLocation': f'{NS}:textures/sketchfab/{texture}'}})
        tex = copy.deepcopy(glb.doc['textures'][0]); tex['source'] = image
        index = len(glb.doc['textures']); glb.doc['textures'].append(tex)
        material = copy.deepcopy(glb.doc['materials'][0])
        material['pbrMetallicRoughness']['baseColorTexture']['index'] = index
        mat = len(glb.doc['materials']); glb.doc['materials'].append(material)
        for name, parent in (('gun', root), ('bolt', bolt), ('muzzlebrake', brake)):
            node = copy.deepcopy(glb.nodes[nodes[name]]); node['name'] = f'{name}_{variant}'
            mesh = copy.deepcopy(glb.doc['meshes'][node['mesh']]); mesh['name'] = node['name']
            for primitive in mesh['primitives']:
                primitive['material'] = mat
            node['mesh'] = len(glb.doc['meshes']); glb.doc['meshes'].append(mesh)
            parent.setdefault('children', []).append(len(glb.nodes)); glb.nodes.append(node)
    for i, node in enumerate(glb.nodes):
        if node.get('name') in ('bolt', 'bolt_subtlety', 'bolt_penance') and 'matrix' in node:
            glb.set_local(i, np.asarray(node['matrix'], float).reshape(4, 4).T)
    path.write_bytes(glb.encode())

    definition = target / f'mineassault/{NS}/guns/gun_amat.json'
    gun = json.loads(definition.read_text())
    gun['slots']['barrel']['placement'][f'{NS}:amat_suppressor']['hide'] = ['muzzlebrake_assembly']
    slot = gun['slots'].setdefault('skin', {'accepts': [], 'placement': {}})
    entries = {}
    scale = metres_per_unit(gun) * 0.05
    local = tmp / 'gun_amat'
    copy_model(path, local)
    for variant in ('subtlety', 'penance'):
        key = f'{NS}:amat_skin_{variant}'
        if key not in slot['accepts']:
            slot['accepts'].append(key)
        slot['placement'][key] = {'hide': ['gun', 'bolt', 'muzzlebrake'],
                                  'show': [f'gun_{variant}', f'bolt_{variant}', f'muzzlebrake_{variant}']}
        for part in ('gun', 'bolt', 'muzzlebrake'):
            hidden = f'{part}_{variant}'
            if hidden not in gun.setdefault('hide', []):
                gun['hide'].append(hidden)
        entries[f'amat_skin_{variant}'] = {'local': str(local), 'keep': rf'(^| / )gun_{variant}( |$)',
            'kind': 'barrel', 'slot': 'skin', 'name': f'AMAT {variant.title()} finish', 'scale': scale,
            'frames': {'mount': [0, 0, 0]}, 'def': {}}
    built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                            'attachments': entries}, tmp / 'built')
    for variant in ('subtlety', 'penance'):
        model_path = built / f'assets/{NS}/models/amat_skin_{variant}.glb'
        model = Glb(model_path)
        for node in model.nodes:
            if node.get('extras', {}).get('mineassaultRole') == 'muzzle':
                node.pop('extras')
        model_path.write_bytes(model.encode())
        item_path = built / f'mineassault/{NS}/attachments/amat_skin_{variant}.json'
        item = json.loads(item_path.read_text())
        item['display']['gui'] = {'rotate': [0, -90, 0], 'scale': [0.75, 0.75, 0.75]}
        item_path.write_text(json.dumps(item, indent=2) + '\n')
    merge_optics(built, target)
    definition.write_text(json.dumps(gun, indent=2) + '\n')
    lang = target / f'assets/{NS}/lang/en_us.json'
    names = json.loads(lang.read_text())
    names.update({f'item.{NS}.amat_skin_{v}': f'AMAT {v.title()} finish' for v in ('subtlety', 'penance')})
    lang.write_text(json.dumps(names, indent=1) + '\n')
    credits = target / 'CREDITS.md'
    text = credits.read_text()
    for variant in ('subtlety', 'penance'):
        line = f"- `textures/sketchfab/amat_{variant}.png`: HBM's Nuclear Tech Mod (NTM Continuum port), weapon texture\n"
        if line not in text:
            text += line
    credits.write_text(text)


STEP = 0.01  # dump sample step, s
REACH = 0.2
F4 = np.diag([-1.0, 1.0, -1.0, 1.0])
ORIENT = {'mag': {'forearm': [0.25, 0.55, -0.8], 'palm': [1, 0, 0]},
          'handle': {'forearm': [0.3, 0.3, -1], 'palm': [0, -1, 0]}}
COMMON = {'draw': [('EQUIP', 'full')], 'fire': [('CYCLE', 'full')], 'charge': [('CYCLE_DRY', 'empty')],
          'inspect': [('INSPECT', 'full')], 'inspectEmpty': [('INSPECT', 'empty')], 'unjam': [('JAMMED', 'full')]}
RELOADS = {'reloadTactical': [('RELOAD', 'full'), ('RELOAD_END', 'full')],
           'reloadEmpty': [('RELOAD', 'empty'), ('RELOAD_END', 'empty')]}
LOADS = {'loadStart': [('RELOAD', 'empty')], 'loadLoop': [('RELOAD_CYCLE', 'empty')],
         'loadEnd': [('RELOAD_END', 'empty')]}
DRY_CLICK = 'weapon.reload.dryfireclick'
FALLBACK = {'unjam': [('CYCLE_DRY', 'full')]}  # no JAMMED cue
STATIC = {'draw': 0.25, 'fire': 0.05, 'inspect': 0.5}  # s
DONOR_SOUNDS = ('modeSwitch', 'casing', 'dryFire')  # donor family sounds kept; handling foley = NTM orchestra


def actions_of(gun: Gun) -> dict:
    if gun.per_round:
        return {**COMMON, **LOADS}
    if gun.kind == 'mag':
        return {**COMMON, **RELOADS, 'inspectUnloaded': [('INSPECT', 'empty')]}
    return {**COMMON, **RELOADS}


def placements(dump: dict, body: str) -> dict:
    """OBJ group -> held rest placement vs the body (OBJ units)."""
    rest = matrices(dump['rest'])
    inv = np.linalg.inv(rest[body])
    return {k: inv @ m for k, m in rest.items()}


def euler(r: np.ndarray) -> np.ndarray:
    """R = Rx Ry Rz (malib.keyed.rotation) -> deg."""
    y = np.arcsin(np.clip(r[0, 2], -1, 1))
    return np.degrees([np.arctan2(-r[1, 2], r[2, 2]), y, np.arctan2(-r[0, 1], r[0, 0])])


def rigid(m: np.ndarray, pivot: np.ndarray) -> dict:
    """Canonical-metre transform -> keyed turn about `pivot` + move."""
    return {'turn': euler(m[:3, :3]), 'move': m[:3, 3] - pivot + m[:3, :3] @ pivot}


def clip_runs(gun: Gun, runs, metres: float, roles: dict, channels: dict) -> tuple[dict, list]:
    """Cue runs -> keyed clip (weapon + part keys, linear, every STEP) + (run start s, cue, fill) list."""
    dump, body = gun.d, gun.body
    rest = gun.rest
    g0 = rest[body]
    o, oi = gun.orient, np.linalg.inv(gun.orient)
    fills = sorted(int(f) for f in next(iter(dump['cues'].values()), {'0': None}))
    pick = {'empty': str(fills[0]), 'full': str(fills[-1])}
    weapon, parts, starts, t0 = [], {c: [] for c in channels.values()}, [], 0.0
    pivot = roles['grip_right'][:3, 3]
    for cue, fill in runs:
        if cue not in dump['cues']:
            continue
        states = dump['cues'][cue]
        starts.append((t0, cue, fill))
        frames = states.get(pick[fill], next(iter(states.values())))['frames']
        for i, f in enumerate(frames):
            m, t = matrices(f), t0 + i * STEP
            gt = m.get(body, g0)
            w = F4 @ o @ np.linalg.inv(g0) @ gt @ oi @ F4
            w[:3, 3] *= metres
            weapon.append((t, rigid(w, pivot)))
            for part, channel in channels.items():
                if part not in m:
                    parts[channel].append((t, {'hidden': True}))
                    continue
                local = F4 @ o @ np.linalg.inv(gt) @ m[part] @ np.linalg.inv(rest[part]) @ g0 @ oi @ F4
                local[:3, 3] *= metres
                key = rigid(local, roles[CHANNEL_ROLE[channel]][:3, 3])
                parts[channel].append((t, key))
        t0 += (len(frames) - 1) * STEP + STEP
    clip = {'end': round(t0 - STEP, 4), 'weapon': keys(weapon)}
    for channel, ks in parts.items():
        clip[channel] = keys(ks)
    return clip, starts


def keys(samples: list) -> list:
    """(t, {turn, move} | {hidden}) -> keyed keys, every key linear; turn unwrapped."""
    out, last = [], None
    for t, k in samples:
        if 'turn' in k:
            turn = np.asarray(k['turn'], float)
            if last is not None:  # Rx Ry Rz twin (x+180, 180-y, z+180) = same rotation; nearest to the last key
                twin = turn + (180.0, 0.0, 180.0)
                twin[1] = 180.0 - turn[1]
                turn = min((last + (c - last + 180) % 360 - 180 for c in (turn, twin)),
                           key=lambda c: np.abs(c - last).sum())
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


def left_hand(clip: dict, channels: set, action: str, roles) -> list:
    """grip_left; mag spans: on the magazine; charging handle / bolt / pump spans: on the grab riding it; per-round
    loads: at the load socket."""
    if action == 'loadLoop':
        return [[0.0, {'at': 'load_socket', 'orient': 'mag'}]]
    if action == 'loadStart':
        return [[0.0, {'at': 'grip_left'}], [round(min(REACH, clip['end']), 4), {'at': 'load_socket', 'orient': 'mag'}]]
    if action == 'loadEnd':
        return [[0.0, {'at': 'load_socket', 'orient': 'mag'}], [round(min(REACH, clip['end']), 4), {'at': 'grip_left'}]]
    grabs = {'charging_handle': 'charging_grab', 'bolt': 'charging_grab', 'pump': 'pump_grab'}
    grab = next((c for c in grabs if c in channels and grabs[c] in roles), None)
    spans = [(a, b, {'at': 'mag_hand', 'on': 'magazine', 'orient': 'mag'}) for a, b in moving(clip, 'magazine')]
    if grab:
        spans += [(a, b, {'at': grabs[grab], 'on': grab, 'orient': 'handle'}) for a, b in moving(clip, grab)]
    out = [[0.0, {'at': 'grip_left'}]]
    for a, b, target in sorted(spans, key=lambda s: s[0]):
        a0, b1 = max(a - REACH, out[-1][0] + 0.01), min(b + REACH, clip['end'])
        out += [[round(a0, 4), out[-1][1] if a0 > out[-1][0] else {'at': 'grip_left'}], [round(a, 4), target],
                [round(b, 4), target], [round(max(b1, b + 0.01), 4), {'at': 'grip_left'}]]
    out[-1][0] = min(out[-1][0], clip['end'])
    return out


ORCHESTRA = re.compile(r'cue\((?:GunAnimation\.(\w+),\s*(\d+),\s*(\w+)\.(\w+),\s*([\d.]+)F,\s*([\d.]+)F'
                       r'|(\d+),\s*(\w+)\.(\w+),\s*([\d.]+)F,\s*([\d.]+)F,\s*([\w., ]+))\)')


def orchestra(continuum: Path, gun_id: str, name: str | None) -> list:
    """NTM Orchestras cues of the gun (ORCHESTRA_<name>, default the id, shortened from the right) ->
    (cue, s, event, volume, pitch)."""
    src = continuum / 'src/main/java/com/hbm'
    text = (src / 'items/weapon/sedna/factory/Orchestras.java').read_text()
    words = (name or gun_id[4:]).upper().split('_')
    start = next((text.index(f'ORCHESTRA_{"_".join(words[:n])} = ') for n in range(len(words), 0, -1)
                  if f'ORCHESTRA_{"_".join(words[:n])} = ' in text), None)
    if start is None:
        return []
    block = text[start:]
    block = block[:block.index(');\n')]
    sounds = {}
    for cls in ('sound/ModGunSounds.java', 'sound/ModSounds.java'):
        for f in src.rglob(Path(cls).name):
            sounds.update({(f.stem, a): b for a, b in re.findall(r'(\w+) = register\("([\w.]+)"\)', f.read_text())})
    out = []
    for m in ORCHESTRA.finditer(block):
        if m.group(1):
            cues, tick, cls, field, vol, pitch = [m.group(1)], m.group(2), m.group(3), m.group(4), m.group(5), m.group(6)
        else:
            tick, cls, field, vol, pitch = m.group(7), m.group(8), m.group(9), m.group(10), m.group(11)
            cues = [c.strip().split('.')[-1] for c in m.group(12).split(',')]
        if (cls, field) not in sounds:
            continue
        for cue in cues:
            out.append((cue, int(tick) * 0.05, sounds[(cls, field)], float(vol), float(pitch)))
    return out


EVENTS = set()


def event(hbm: str) -> str:
    """hbm event path -> pack event wfntm:ntm.<path> (MA: pack sounds only; delegates to the hbm event)."""
    EVENTS.add(hbm)
    return f'{NS}:ntm.{hbm}'


def motions(ma: Path, target: Path, guns: dict[str, Gun], continuum: Path, build: Path):
    """Per gun: keyed family wfntm:<gun> from the dump; gun def -> it, NTM sounds."""
    from malib import keyed, motion
    from malib.gltf import Gltf
    for gun_id, gun in guns.items():
        if gun.g.get('motions') == 'ma':
            definition = target / f'mineassault/{NS}/guns/{gun_id}.json'
            old = json.loads(definition.read_text())
            if 'soundsFrom' in gun.g:  # shipped MA gun: keys match the shipped clips (spec keys predate gun-edit)
                pack, name = gun.g['soundsFrom'].split('/')
                shipped = json.loads(next((ma / 'content/packs' / pack).glob(f'mineassault/*/guns/{name}.json'))
                                     .read_text())['sounds']
                old['sounds'] = {**{k: v for k, v in old['sounds'].items() if k.startswith('fire') or k == 'casing'},
                                 **{k: v for k, v in shipped.items() if not k.startswith('fire') and k != 'casing'}}
            for key, hbm in gun.g.get('sounds', {}).items():
                old['sounds'][key] = {**old['sounds'][key], 'event': event(hbm)}
            ntm_fire(old['sounds'], gun.d['fire'])
            held_loop(old['sounds'], gun.g)
            if 'feed' in gun.g:
                feed_loads(ma, target, gun, old, build, keyed, motion)
            definition.write_text(json.dumps(old, indent=2) + '\n')
            continue
        try:
            gun_motions(ma, target, gun, continuum, build, keyed, motion, Gltf)
        except Exception as e:
            e.add_note(f'gun {gun_id} motions')
            raise
    (target / f'assets/{NS}/sounds.json').write_text(json.dumps(
        {f'ntm.{e}': {'sounds': [{'name': f'hbm:{e}', 'type': 'event'}]} for e in sorted(EVENTS)}, indent=2) + '\n')


def gun_motions(ma: Path, target: Path, gun: Gun, continuum: Path, build: Path, keyed, motion, Gltf):
    gun_id, g, d = gun.id, gun.g, gun.d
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
    bound = {part: c for part, c in gun.channels.items() if CHANNEL_ROLE[c] in k.roles}
    channels = set(bound.values())
    clips, actions, commits, sounds, atoms_of = {'idle': {'end': 0.1}}, {}, {}, {}, {}
    cues = orchestra(continuum, gun_id, g.get('orchestra'))
    for action, runs in actions_of(gun).items():
        clip, starts = clip_runs(gun, runs, k.metres, k.roles, bound)
        if not starts and action in FALLBACK:
            clip, starts = clip_runs(gun, FALLBACK[action], k.metres, k.roles, bound)
        if not starts and action in STATIC:  # no NTM cue: held still
            rest = {'turn': [0.0, 0.0, 0.0], 'move': [0.0, 0.0, 0.0]}
            clip = {'end': STATIC[action], 'weapon': [[0.0, rest, 'linear'], [STATIC[action], rest, 'linear']]}
        elif not starts:
            continue
        name = motion.stem(action)
        if action != 'fire':
            clip['hand_left'] = left_hand(clip, channels, action, k.roles)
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
    mag = moving(clips['reload_tactical'], 'magazine') if gun.kind == 'mag' and 'reload_tactical' in clips else []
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
    contacts_spec = {'grip_right': {'hand': 'hand_right'}, 'grip_left': {'hand': 'hand_left'}}
    for role in ('mag_socket', 'charging_grab', 'pump_grab', 'load_socket'):
        if role in k.roles:
            contacts_spec[role] = {'node': role}
    source_parts = {c: c for c in channels if c != 'magazine'}
    if 'magazine' in channels:
        source_parts['magazine'] = {'node': 'magazine', 'origin': 'mag_socket'}
    if 'trigger' in k.roles:
        source_parts['trigger'] = {'pull': [0.0, 0.0, 0.004], 'keys': [[0.0, 1.0], [0.04, 1.0], [0.08, 0.0]],
                                   'actions': ['fire']}
    points = {'mag_hand': {'role': 'mag_socket', 'offset': [-0.03, -0.07, 0.0]}} if 'mag_socket' in k.roles else {}
    spec_ = {
        'motion': {'pack': str(target), 'family': f'{NS}:{gun_id[4:]}'},
        'realLengthM': gun.length,
        'source': {'model': str(build / f'{gun_id}.glb'), 'def': str(build / f'{gun_id}.json'), 'forward': '-Z',
                   'up': '+Y', 'weapon': 'weapon', 'reference': {'clip': 'idle', 'time': 0.0},
                   'hands': {'hand_right': 'arm_right', 'hand_left': 'arm_left'},
                   'contacts': contacts_spec, 'parts': source_parts},
        'actions': actions, 'commits': commits,
        'partsOnly': {'fire': [c for c in channels if c != 'magazine'] + (['trigger'] if 'trigger' in k.roles else [])},
        'reuse': {'sprint': donor} if gun_id not in OWN_CARRY and sprint_fits(ma, donor, k.roles, Gltf) else {}, 'reversed': {'takedown': 'draw'},
        'keyed': {'gun': {'model': str(model), 'def': str(definition)}, 'hold': hold, 'points': points,
                  'orient': ORIENT, 'parts': parts, 'clips': clips}}
    keyed.build(spec_)
    if spec_['reuse']:  # motion assets must live in the defining pack
        sprint = target / f'mineassault/{NS}/motions/{gun_id[4:]}/sprint.json'
        sprint_def = json.loads(sprint.read_text())
        src_ns, src_rel = sprint_def['model'].split(':')
        own = f'models/motions/{gun_id[4:]}/sprint.glb'
        shutil.copy(ma / f'content/packs/{src_ns}/assets/{src_ns}/{src_rel}', target / f'assets/{NS}/{own}')
        sprint_def['model'] = f'{NS}:{own}'
        sprint.write_text(json.dumps(sprint_def, indent=2) + '\n')
    new = {k2: v for k2, v in old['sounds'].items() if k2.startswith('fire') or k2 in DONOR_SOUNDS}
    new.update(sounds)
    ntm_fire(new, d['fire'])
    held_loop(new, g)
    old['sounds'] = new
    old['animationFamily'] = spec_['motion']['family']
    definition.write_text(json.dumps(old, indent=2) + '\n')


# the donor's sprint takes these off screen; without a clip MineAssault poses the run itself
OWN_CARRY = {f'gun_{g}' for g in ('lasrifle', 'minigun', 'minigun_hell', 'minigun_lacunae', 'stg77', 'tau')}
M4 = np.diag([-1.0, 1.0, 1.0, 1.0])  # gun-frame X mirror
FEED_REUSE = ('draw', 'fire', 'cycle', 'inspect', 'inspectEmpty', 'sprint', 'takedown')
FEED_RATE = 60  # MA clip samples / s
AT_GRIP = 0.01  # m: MA right hand this near its grip => our grip_right
SPLICE_SPEED = 4.0  # m/s between frames: MA clip splice (pouch -> port), eased instead
SPLICE_MIN_S, SPLICE_EASE, SPLICE_MAX_S = 0.1, 0.6, 0.2  # s, m/s, s: splice crossfade (MA hold ease; cap keeps reach)
GRIP_BLEND = 0.12  # m from MA's grip: right hand blends unmirrored-about-our-grip -> mirrored-about-socket
# s: shell grabbed (MA loadStartEmpty) / at the port / in the chamber / hand off
CHAMBER_T = {'grab': 0.952, 'port': 1.2, 'in': 1.35, 'off': 1.46}
# loadStartEmpty retimed after the grab (MA s -> ours): pouch -> port 0.25 s; right hand back on the grip before the pump
# goes forward
EMPTY_MAP = ((0.0, 0.0), (0.952, 0.952), (1.36, 1.46), (1.40, 1.76), (1.50, 1.86), (1.667, 2.15))
GRIP_BACK = (1.68, 1.94)  # s: right hand on the grip (pump forward 1.76 -> 1.86 inside)
PORT_OUT = (0.07, 0.012, 0.0)  # m: shell off the chamber toward the ejection port (x sign = port side)
HAND_OFF = (0.08, -0.03, 0.0)  # m: right hand backing out of the port after the push (x sign = port side)


def rotvec(r: np.ndarray) -> np.ndarray:
    from malib.gltf import quaternion_from_rotation
    q = np.asarray(quaternion_from_rotation(r))
    x, y, z, w = q if q[3] >= 0 else -q  # q sign free; w < 0 => angle > 180 about the flipped axis
    w = min(w, 1.0)
    s = np.sqrt(max(1 - w * w, 0))
    return np.zeros(3) if s < 1e-9 else np.array([x, y, z]) / s * 2 * np.arccos(w)


def expmap(v: np.ndarray) -> np.ndarray:
    from malib.keyed import axis_turn
    a = np.linalg.norm(v)
    return np.eye(3) if a < 1e-9 else axis_turn(v / a, np.degrees(a))


def feed_loads(ma: Path, target: Path, gun: Gun, old: dict, build: Path, keyed, motion):
    """Entry `feed` {from: MA pump family, speed, shift}: family wfntm:<gun> = `from` clips (FEED_REUSE) + keyed tube
    loads. Right hand + shell = `from` load clips sampled in the gun frame, X-mirrored about the load socket (fetch on
    the gun's right; tube fed from below). Gun body = NTM held reload roll about `grip_left` (+ `shift` m), driven by
    the `from` clip's roll progress (anticipation, overshoot) + its residual sway / push reactions. loadStartEmpty:
    right hand on the grip while the pump goes back, shell through the port into the chamber, right hand back on the
    grip, pump forward, loop pose."""
    from malib.gltf import Gltf
    from_ns, from_family = gun.g['feed']['from'].split(':')
    speed = gun.g['feed']['speed']
    shift = np.asarray(gun.g['feed']['shift'], float)
    gun_id = gun.id
    model = target / f'assets/{NS}/models/{gun_id}.glb'
    definition = target / f'mineassault/{NS}/guns/{gun_id}.json'
    k = keyed.Keyed({'keyed': {'gun': {'model': str(model), 'def': str(definition)}}})
    socket = k.roles['load_socket'][:3, 3]
    grip_l, grip_r = k.roles['grip_left'][:3, 3], k.roles['grip_right'][:3, 3]
    side = np.sign(k.roles['eject'][:3, 0][0])  # case exit direction x = port side
    port_out, hand_off = np.multiply(PORT_OUT, (side, 1, 1)), np.multiply(HAND_OFF, (side, 1, 1))
    points, orients = {}, {}

    def ma_clip(action):
        g = Gltf(ma / f'content/packs/{from_ns}/assets/{from_ns}/models/motions/{from_family}/{motion.stem(action)}.glb')
        end = float(g.key_times(action, 0, 99)[-1])
        s_ma = np.asarray(g.nodes[g.slot('contact_load_socket')]['translation'])
        gl_ma = np.asarray(g.nodes[g.slot('contact_grip_left')]['translation'])
        origin = np.asarray(g.extras(g.slot('motion_round'))['mineassaultMotionOrigin']) if 'motion_round' in g.by_name \
            else None
        out = []
        for t in np.unique(np.r_[np.arange(0, end, 1 / FEED_RATE), end]):
            w = g.world(action, float(t))
            weapon = w[g.slot('motion_weapon')]
            wi = np.linalg.inv(weapon)
            hand = wi @ w[g.slot('motion_hand_right')]
            hand[:3, :3] /= np.linalg.norm(hand[:3, :3], axis=0)
            pump = (wi @ w[g.slot('motion_pump')])[2, 3]
            left = M4[:3, :3] @ ((wi @ w[g.slot('motion_hand_left')])[:3, 3] - gl_ma - (0, 0, pump))
            rnd, shown = None, False
            if origin is not None:
                local = wi @ w[g.slot('motion_round')]
                shown = np.linalg.norm(local[:3, 0]) > 0.5
                local[:3, :3] /= max(np.linalg.norm(local[:3, 0]), 1e-9)
                rnd = np.eye(4)
                rnd[:3, 3] = origin
                rnd = rnd @ local
            body = M4 @ weapon @ M4
            body[:3, :3] /= np.linalg.norm(body[:3, :3], axis=0)
            out.append((float(t), hand, rnd, shown, body, pump, left))
        return end, s_ma, out

    def ours(m, s_ma):
        """MA gun-frame matrix -> ours: X-mirrored about the load socket."""
        r = M4 @ m @ M4
        r[:3, 3] = socket + (M4[:3, :3] @ (m[:3, 3] - s_ma))
        return r

    def hand_key(m, linear=True):
        name = f'f{len(points)}'
        points[name] = {'role': 'load_socket', 'offset': (m[:3, 3] - socket).round(6).tolist()}
        orients[name] = {'forearm': m[:3, 1].round(6).tolist(), 'palm': m[:3, 0].round(6).tolist()}
        return [{'at': name, 'orient': name}] + (['linear'] if linear else [])

    def round_key(p, hidden=False):
        key = rigid(p @ np.linalg.inv(translate(socket)), socket)
        return {'turn': key['turn'].round(4).tolist(), 'move': key['move'].round(6).tolist(),
                **({'hidden': True} if hidden else {})}

    clip_n, _ = clip_runs(gun, [('RELOAD', 'full')], k.metres, k.roles, {})
    rv_n = rotvec(keyed.rotation(clip_n['weapon'][-1][1]['turn']))  # NTM held reload roll
    sources = {a: ma_clip(a) for a in ('loadStart', 'loadStartEmpty', 'loadLoop', 'loadEnd')}
    held_ma = sources['loadLoop'][2][0][4]  # MA held load pose
    rv_m, p_m = rotvec(held_ma[:3, :3]), held_ma[:3, 3]

    def body(samples, when=lambda t: t):
        """MA weapon = roll progress u (projection on its held roll) x residual; ours = NTM roll x u about grip_left
        + shift x u + MA residual (rotation local, translation)."""
        out = []
        for t, *_, w, _, _ in samples:
            u = rotvec(w[:3, :3]) @ rv_m / (rv_m @ rv_m)
            r = expmap(u * rv_n) @ expmap(u * rv_m).T @ w[:3, :3]
            m = np.eye(4)
            m[:3, :3] = r
            m[:3, 3] = grip_l - r @ grip_l + u * shift + (w[:3, 3] - u * p_m)
            out.append((when(t), rigid(m, grip_r)))
        return keys(out)

    def mapped(h, s_ma):
        """MA right hand (gun frame) -> ours: X-mirrored about the load socket; within GRIP_BLEND of MA's grip blended
        to unmirrored about our grip => no seam leaving / reaching the grip."""
        at_grip = h.copy()
        at_grip[:3, 3] += grip_r
        u = min(np.linalg.norm(h[:3, 3]) / GRIP_BLEND, 1.0)
        return keyed.blend(at_grip, ours(h, s_ma), u * u * (3 - 2 * u))

    def dense(samples, s_ma, until=None, carry=True):
        """MA frames -> right hand + round keys; MA splices (hand teleports between frames) crossfaded from the frames
        before into the post-splice pose (MA MotionBinding hold ease)."""
        frames = [x for x in samples if until is None or x[0] <= until + 1e-6]
        ms = [mapped(h, s_ma) for _, h, *_ in frames]
        rs = [ours(p, s_ma) if p is not None else translate(socket) for _, _, p, *_ in frames]
        i = len(ms) - 1
        while i > 0:
            gap = np.linalg.norm(ms[i][:3, 3] - ms[i - 1][:3, 3])
            if gap * FEED_RATE <= SPLICE_SPEED:
                i -= 1
                continue
            i0 = i  # run of fast frames = one splice
            while i0 > 1 and np.linalg.norm(ms[i0 - 1][:3, 3] - ms[i0 - 2][:3, 3]) * FEED_RATE > SPLICE_SPEED:
                i0 -= 1
            gap = np.linalg.norm(ms[i][:3, 3] - ms[i0 - 1][:3, 3])
            t1 = frames[i][0]
            dur = max(min(max(SPLICE_MIN_S, gap / SPLICE_EASE), SPLICE_MAX_S), t1 - frames[i0 - 1][0])
            j = next(n for n in range(i) if frames[n][0] >= t1 - dur - 1e-6)
            for n in range(j, i):
                f = (frames[n][0] - frames[j][0]) / (t1 - frames[j][0])
                f = f * f * (3 - 2 * f)
                ms[n] = keyed.blend(ms[n], ms[i], f)
                rs[n] = keyed.blend(rs[n], rs[i], f)
            i = j
        hand, rnd = [], []
        for (t, h, p, shown, *_), m, r in zip(frames, ms, rs):
            grip = np.linalg.norm(h[:3, 3]) < AT_GRIP  # MA grip contact = gun-frame origin
            hand.append([t, {'at': 'grip_right'}, 'linear'] if grip else [t, *hand_key(m)])
            if carry:
                rnd.append([t, round_key(r, p is None or not shown), 'linear'])
        return hand, rnd

    clips, actions = {'idle': {'end': 0.1}}, {}
    left = [[0.0, {'at': 'grip_left', 'on': 'pump'}]]
    for action in ('loadStart', 'loadLoop', 'loadEnd'):
        end, s_ma, samples = sources[action]
        hand, rnd = dense(samples, s_ma)
        clips[action] = {'end': end, 'weapon': body(samples), 'hand_right': hand, 'hand_left': left, 'round': rnd}
    _, s_ma, samples = sources['loadStartEmpty']
    when = lambda t: float(np.interp(t, *zip(*EMPTY_MAP)))
    end = EMPTY_MAP[-1][1]
    T = CHAMBER_T
    hand, _ = dense(samples, s_ma, T['grab'], carry=False)
    hand[-1] = hand[-1][:2]  # eased into the port approach
    grab = next(x for x in samples if x[0] >= T['grab'])
    held = next(x for x in samples if x[3])  # first frame the MA shell shows: its seat in the hand
    rel = M4 @ np.linalg.inv(held[1]) @ held[2] @ M4
    extras = next(n for n in json.loads(chunks_json(model))['nodes']
                  if (n.get('extras') or {}).get('mineassaultRole') == 'held_round')['extras']
    half = extras['mineassaultRoundBase'][2] * k.metres
    chamber = translate(socket + np.asarray(extras['mineassaultChamberRim']) * k.metres - (0, 0, half))
    port = translate(port_out) @ chamber
    in_hand = ours(grab[1], s_ma) @ rel
    shut = when(1.50)
    hand += [[T['port'], *hand_key(port @ np.linalg.inv(rel), False)],
             [T['in'], *hand_key(chamber @ np.linalg.inv(rel), False)],
             [T['off'], *hand_key(translate(hand_off) @ chamber @ np.linalg.inv(rel), False)],
             [GRIP_BACK[0], {'at': 'grip_right'}], [GRIP_BACK[1], {'at': 'grip_right'}],
             [end, *hand_key(ours(sources['loadLoop'][2][0][1], sources['loadLoop'][1]), False)]]  # loop's first pose
    rest = round_key(translate(socket), True)
    rnd = [[0.0, rest, 'linear'], [T['grab'] - 1 / FEED_RATE, rest, 'linear'], [T['grab'], round_key(in_hand)],
           [T['port'], round_key(port)], [T['in'], round_key(chamber)], [shut, round_key(chamber)],
           [shut + 1 / FEED_RATE, round_key(chamber, True)]]
    stroke = [[when(t), {'move': [0.0, 0.0, round(pump, 6)]}, 'linear'] for t, *_, pump, _ in samples]
    for i, (t, *_, lh) in enumerate(samples):  # left hand slides on the forend (MA inertia)
        points[f'l{i}'] = {'role': 'grip_left', 'offset': lh.round(6).tolist()}
    left_empty = [[when(t), {'at': f'l{i}', 'on': 'pump'}, 'linear'] for i, (t, *_) in enumerate(samples)]
    clips['loadStartEmpty'] = {'end': end, 'weapon': body(samples, when), 'hand_right': hand, 'hand_left': left_empty,
                               'round': rnd, 'pump': stroke, 'bolt': stroke}
    for action, clip in clips.items():
        if action != 'idle':
            actions[action] = [{'clip': action, 'start': 0.0, 'end': clip['end'], 'speed': speed}]
    family = f'{NS}:{gun_id[4:]}'
    contacts_spec = {'grip_right': {'hand': 'hand_right'}, 'grip_left': {'hand': 'hand_left'},
                     **{r: {'node': r} for r in ('pump_grab', 'load_socket')}}
    contacts = Gltf(ma / f'content/packs/{from_ns}/assets/{from_ns}/models/motions/{from_family}/inspect.glb')
    hold = {side_: contacts.nodes[contacts.slot(f'contact_grip_{side_}')]['rotation'] for side_ in ('right', 'left')}
    keyed.build({
        'motion': {'pack': str(target), 'family': family}, 'realLengthM': gun.length,
        'source': {'model': str(build / f'{gun_id}.glb'), 'def': str(build / f'{gun_id}.json'), 'forward': '-Z',
                   'up': '+Y', 'weapon': 'weapon', 'reference': {'clip': 'idle', 'time': 0.0},
                   'hands': {'hand_right': 'arm_right', 'hand_left': 'arm_left'}, 'contacts': contacts_spec,
                   'parts': {c: c for c in ('pump', 'bolt', 'round')}},
        'actions': actions, 'reuse': {a: gun.g['feed']['from'] for a in FEED_REUSE},
        'keyed': {'gun': {'model': str(model), 'def': str(definition)}, 'hold': hold, 'points': points,
                  'orient': orients, 'parts': {'pump': {'role': 'pump'}, 'bolt': {'role': 'bolt'},
                                               'round': {'role': 'held_round'}}, 'clips': clips}})
    old['animationFamily'] = family
    old['sounds'] = {key: v for key, v in old['sounds'].items() if not key.startswith('load')}
    counts = {}
    for action, at, ev in gun.g['feed']['sounds']:  # [action, s into the clip, hbm event | MA event RL]
        i = counts[action] = counts.get(action, -1) + 1
        old['sounds'][f'{action}.0.{i}'] = {'event': ev if ':' in ev else event(ev), 'range': 16,
                                           'delay': round(at / speed, 4)}


def translate(v) -> np.ndarray:
    m = np.eye(4)
    m[:3, 3] = v
    return m


def chunks_json(path: Path) -> bytes:
    from glb_format import chunks
    return chunks(path)[0][1]


def held_loop(sounds: dict, g: dict):
    """Entry `heldLoop` (hbm event): MA held delivery (spray / beam) plays only `heldLoop`, never `fire`."""
    if 'heldLoop' in g:
        sounds['heldLoop'] = {'event': event(g['heldLoop']), 'range': 32.0}


def ntm_fire(sounds: dict, fire: dict):
    if 'event' in fire:
        for key in ('fire', 'fire3p'):
            sounds[key] = {'event': event(fire['event'].split(':')[1]), 'range': 64.0,
                           'volume': min(fire['volume'], 1.0), 'pitch': fire['pitch']}


def sprint_fits(ma: Path, family: str, roles, Gltf) -> bool:
    """Donor family has a sprint whose motion contacts (`contact_<role>` nodes) all exist on the gun."""
    ns, name = family.split(':')
    if not (ma / f'content/packs/{ns}/mineassault/{ns}/motions/{name}/sprint.json').exists():
        return False
    clip = Gltf(ma / f'content/packs/{ns}/assets/{ns}/models/motions/{name}/sprint.glb')
    needed = {n['name'][len('contact_'):] for n in clip.nodes if n.get('name', '').startswith('contact_')}
    return all(r in roles for r in needed - {'grip_right', 'grip_left'})


SPIN_STEP_DEG = 30.0  # key spacing: slerp takes the short arc


def spin(target: Path, guns: dict[str, Gun]):
    """Entry `spin` -> gun-model clips + layer `spin` (windup: accelerate / constant / decelerate)."""
    from glb_format import chunks, encode
    for gun_id, gun in guns.items():
        if 'spin' not in gun.g:
            continue
        model = target / f'assets/{NS}/models/{gun_id}.glb'
        definition = target / f'mineassault/{NS}/guns/{gun_id}.json'
        gd = json.loads(definition.read_text())
        windup = gd['trigger']
        up, down = windup['spinUp'], windup['spinDown']
        omega = gd['rpm'] * 6.0 / gun.g['spin']['barrels']  # deg/s: one barrel per round
        turn = 360.0 / omega
        dt = SPIN_STEP_DEG / omega
        theta_up = omega * up / 2

        def span(t0, length, angle):
            ts = np.linspace(0, length, max(2, int(np.ceil(length / dt)) + 1))
            return [(t0 + t, angle(t)) for t in ts]
        clips = {'spin_up': span(0, up, lambda t: omega * t * t / (2 * up)),
                 'spin': span(0, turn, lambda t: theta_up + omega * t),
                 'spin_down': span(0, down, lambda t: theta_up + omega * (t - t * t / (2 * down)))}
        (_, doc_bytes), (_, binary) = chunks(model)
        doc, binary = json.loads(doc_bytes), bytearray(binary)
        node = next(i for i, n in enumerate(doc['nodes']) if n.get('name') == gun.g['spin']['node'])

        def accessor(a, kind):
            binary.extend(b'\0' * (-len(binary) % 4))
            doc['bufferViews'].append({'buffer': 0, 'byteOffset': len(binary), 'byteLength': a.nbytes})
            binary.extend(a.tobytes())
            acc = {'bufferView': len(doc['bufferViews']) - 1, 'componentType': 5126, 'count': len(a), 'type': kind}
            if kind == 'SCALAR':
                acc.update(min=[float(a.min())], max=[float(a.max())])
            doc['accessors'].append(acc)
            return len(doc['accessors']) - 1
        layer = {}
        for name, keys in clips.items():
            times = np.array([t for t, _ in keys], '<f4')
            half = np.radians([a for _, a in keys]) / 2
            quats = np.stack([0 * half, 0 * half, np.sin(half), np.cos(half)], 1).astype('<f4')
            doc.setdefault('animations', []).append({'name': name, 'samplers': [
                {'input': accessor(times, 'SCALAR'), 'output': accessor(quats, 'VEC4'), 'interpolation': 'LINEAR'}],
                'channels': [{'sampler': 0, 'target': {'node': node, 'path': 'rotation'}}]})
            layer[name] = {'clip': name, 'start': 0.0, 'end': round(float(times[-1]), 4)}
        doc['buffers'][0]['byteLength'] = len(binary)
        model.write_bytes(encode(doc, binary))
        gd['layers'] = {'spin': {'activation': 'trigger_held', 'blend': 'override', 'enter': layer['spin_up'],
                                 'loop': layer['spin'], 'exit': layer['spin_down']}}
        definition.write_text(json.dumps(gd, indent=2) + '\n')


def tau_spin(target: Path):
    """Animate Tau's rotor about the NTM renderer's (0, -0.25, 0) pivot."""
    from glb_format import chunks, encode
    model = target / f'assets/{NS}/models/gun_tau.glb'
    definition = target / f'mineassault/{NS}/guns/gun_tau.json'
    (_, doc_bytes), (_, data) = chunks(model)
    doc, binary = json.loads(doc_bytes), bytearray(data)
    nodes = doc['nodes']
    rotor = next(i for i, n in enumerate(nodes) if n.get('name') == 'rotor')
    pivot = next((i for i, n in enumerate(nodes) if n.get('name') == 'tau_rotor_pivot'), None)
    if pivot is None:
        parent = next(n for n in nodes if rotor in n.get('children', []))
        pivot = len(nodes)
        parent['children'][parent['children'].index(rotor)] = pivot
        nodes[rotor]['translation'] = [0, 0.25, 0]
        nodes.append({'name': 'tau_rotor_pivot', 'translation': [0, -0.25, 0], 'children': [rotor]})
    # rebuilt every run: the loop has to end on the quaternion it starts on (see below), older bakes did not
    doc['animations'] = [a for a in doc.get('animations', []) if a['name'] not in ('tau_spin_up', 'tau_spin_loop')]
    existing = set()

    def accessor(array, kind):
        binary.extend(b'\0' * (-len(binary) % 4))
        doc['bufferViews'].append({'buffer': 0, 'byteOffset': len(binary), 'byteLength': array.nbytes})
        binary.extend(array.tobytes())
        acc = {'bufferView': len(doc['bufferViews']) - 1, 'componentType': 5126, 'count': len(array), 'type': kind}
        if kind == 'SCALAR':
            acc.update(min=[float(array.min())], max=[float(array.max())])
        doc['accessors'].append(acc)
        return len(doc['accessors']) - 1

    # Quaternions double-cover rotations: one turn ends on -q, so a one turn loop jumps from -1 to +1 at its seam (a glitch frame
    # per revolution). Two turns end on +1, the key it starts on. 4 turns/s both ways: the spin-up ends at its fastest.
    for name, duration, turns, accelerate in (('tau_spin_up', 3.0, 6, True), ('tau_spin_loop', 0.5, 2, False)):
        if name in existing:
            continue
        times = np.linspace(0, duration, turns * 48 + 1).astype('<f4')
        phase = times / duration
        angle = -2 * np.pi * turns * (phase * phase if accelerate else phase)
        q = np.stack([angle * 0, angle * 0, np.sin(angle / 2), np.cos(angle / 2)], 1).astype('<f4')
        doc.setdefault('animations', []).append({'name': name, 'samplers': [
            {'input': accessor(times, 'SCALAR'), 'output': accessor(q, 'VEC4'), 'interpolation': 'LINEAR'}],
            'channels': [{'sampler': 0, 'target': {'node': pivot, 'path': 'rotation'}}]})
    doc['buffers'][0]['byteLength'] = len(binary)
    model.write_bytes(encode(doc, binary))
    gun = json.loads(definition.read_text())
    gun.setdefault('layers', {})['tau_rotor'] = {'activation': 'alt_trigger_held', 'blend': 'override',
        'enter': {'clip': 'tau_spin_up', 'start': 0, 'end': 3},
        'loop': {'clip': 'tau_spin_loop', 'start': 0, 'end': 0.5}, 'fadeOut': 0.15}
    definition.write_text(json.dumps(gun, indent=2) + '\n')


def bipods(target: Path, guns: dict[str, Gun]):
    """Entry `bipod` {legs (node regex), hinge (OBJ units), fold?} -> MA static bipod attachment `wfntm:bipod_<gun>`."""
    from malib import bipods as mb
    todo = {k: gun for k, gun in guns.items() if 'bipod' in gun.g}
    if not todo:
        return
    with tempfile.TemporaryDirectory() as tmp:
        (Path(tmp) / NS).symlink_to(target)
        # TODO: malib.bipods writes only into MA's own attachment pack (module CONTENT / ATTACHMENTS); repointed here
        mb.CONTENT, mb.ATTACHMENTS = Path(tmp), NS
        for gun_id, gun in todo.items():
            b = gun.g['bipod']
            entry = {'legs': b['legs'], 'hinge': mm(b['hinge'], gun.metres), **({'fold': b['fold']} if 'fold' in b else {})}
            print(mb.static_convert(target / f'assets/{NS}/models/{gun_id}.glb',
                                    target / f'mineassault/{NS}/guns/{gun_id}.json', entry, True))


def atomize(ma: Path, target: Path):
    """Whole-action MA foley keys (`sketchfab.build` output) -> atom keys / events (MA `sound_atoms.rewrite_gun`, pack
    `atoms.json` spans): monolith events are gone from the motion packs."""
    from malib import sound_atoms as sa
    spans = {}
    for f in sorted((ma / 'content/packs').glob('*/atoms.json')):
        spans.update(json.loads(f.read_text()))
    anchored = {next((ma / 'content/packs' / p / 'assets').iterdir()).name for p in sa.NOISE}
    motions = sa.motion_defs()
    for path in sorted((target / f'mineassault/{NS}/guns').glob('*.json')):
        d = json.loads(path.read_text())
        if sa.rewrite_gun(d, spans, motions, anchored):
            path.write_text(json.dumps(d, indent=2) + '\n')


def vendor(ma: Path, target: Path):
    """MA content-pack refs in the pack's JSON -> copies under `wfntm` (slim MA jars: no content packs).
    Copies keyed by source ns (own keyed families / models share their paths): event -> `wfntm:<ns>/<path>` (+ oggs),
    `animationFamily` / motion `family` -> `wfntm:<ns>/<path>` motion defs, `character` -> recoil `wfntm:<ns>/<path>`,
    other -> asset `wfntm:<dir>/<ns>/<rest>`."""
    packs = {}
    for pack in sorted((ma / 'content/packs').iterdir()):
        for sub in ('assets', 'mineassault'):
            for ns in (pack / sub).glob('*') if (pack / sub).is_dir() else ():
                packs.setdefault(ns.name, pack)
    packs.pop(NS, None)
    sounds_json = target / f'assets/{NS}/sounds.json'
    sounds = json.loads(sounds_json.read_text()) if sounds_json.exists() else {}
    credited = set()

    def put(src: Path, dst: Path):
        if dst.exists() and dst.read_bytes() != src.read_bytes():
            raise SystemExit(f'vendor: {dst} differs from {src}')
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dst)
        credited.add(packs_of[src])

    packs_of = {}

    def source(ns: str, rel: str) -> Path:
        f = packs[ns] / rel
        if not f.is_file():
            raise SystemExit(f'vendor: {ns} ref {rel} not in {packs[ns].name}')
        packs_of[f] = packs[ns]
        return f

    def sound_event(ns: str, path: str) -> str:
        key = f'{ns}/{path}'
        if key not in sounds:
            entry = json.loads(source(ns, f'assets/{ns}/sounds.json').read_text()).get(path)
            if entry is None:
                raise SystemExit(f'vendor: sound event {ns}:{path} undefined')
            entry = json.loads(json.dumps(entry))
            for snd in entry['sounds']:
                one = snd if isinstance(snd, dict) else {'name': snd}
                sns, spath = one['name'].split(':', 1) if ':' in one['name'] else ('minecraft', one['name'])
                if sns in packs and one.get('type') == 'event':
                    one['name'] = f'{NS}:{sound_event(sns, spath)}'
                elif sns in packs:
                    put(source(sns, f'assets/{sns}/sounds/{spath}.ogg'), target / f'assets/{NS}/sounds/{sns}/{spath}.ogg')
                    one['name'] = f'{NS}:{sns}/{spath}'
                if isinstance(snd, str):
                    entry['sounds'][entry['sounds'].index(snd)] = one['name']
                else:
                    snd.update(one)
            sounds[key] = entry
        return key

    families = {}

    def family(ns: str, path: str) -> str:
        if (ns, path) not in families:
            families[ns, path] = f'{NS}:{ns}/{path}'
            src = packs[ns] / f'mineassault/{ns}/motions'
            found = [f for f in src.rglob('*.json') if json.loads(f.read_text()).get('family') == f'{ns}:{path}']
            if not found:
                raise SystemExit(f'vendor: motion family {ns}:{path} has no motions')
            for f in found:
                packs_of[f] = packs[ns]
                dst = target / f'mineassault/{NS}/motions/{ns}' / f.relative_to(src)
                put(f, dst)
                dst.write_text(json.dumps(walk(json.loads(dst.read_text())), indent=2) + '\n')
        return families[ns, path]

    def ref(key: str | None, v: str) -> str:
        ns, path = v.split(':', 1)
        if key == 'event':
            return f'{NS}:{sound_event(ns, path)}'
        if key in ('animationFamily', 'family'):
            return family(ns, path)
        if key == 'character':
            put(source(ns, f'mineassault/{ns}/recoils/{path}.json'), target / f'mineassault/{NS}/recoils/{ns}/{path}.json')
            return f'{NS}:{ns}/{path}'
        head, rest = path.split('/', 1)
        put(source(ns, f'assets/{ns}/{path}'), target / f'assets/{NS}/{head}/{ns}/{rest}')
        return f'{NS}:{head}/{ns}/{rest}'

    def walk(o, key=None):
        if isinstance(o, dict):
            return {k: walk(v, k) for k, v in o.items()}
        if isinstance(o, list):
            return [walk(v, key) for v in o]
        if isinstance(o, str) and re.fullmatch(r'[a-z0-9_.-]+:[a-z0-9_./-]+', o) and o.split(':')[0] in packs:
            return ref(key, o)
        return o

    for f in sorted((target / f'mineassault/{NS}').rglob('*.json')):
        d = json.loads(f.read_text())
        out = walk(d)
        if out != d:
            f.write_text(json.dumps(out, indent=2) + '\n')
    sounds_json.write_text(json.dumps(sounds, indent=2) + '\n')
    meta = target / 'pack.mcmeta'
    m = json.loads(meta.read_text())
    m['mineassault'].pop('requires', None)
    meta.write_text(json.dumps(m, indent=2) + '\n')
    credits = target / 'CREDITS.md'
    text = credits.read_text()
    for pack in sorted(credited, key=lambda q: q.name):
        lines = [line for line in (pack / 'CREDITS.md').read_text().splitlines() if line.startswith('- ')] \
            if (pack / 'CREDITS.md').exists() else []
        text += ''.join(f'{line} (vendored from MA `{pack.name}`)\n' for line in lines if line not in text)
    credits.write_text(text)


def fix_calibres(target: Path):
    """MA build writes magazine calibres as wflib:<key>; wfntm calibre keys carry their namespace."""
    for f in (target / f'mineassault/{NS}/magazines').rglob('*.json'):
        d = json.loads(f.read_text())
        if d['calibre'].startswith('wflib:') and d['calibre'].count(':') == 2:
            d['calibre'] = d['calibre'][len('wflib:'):]
            f.write_text(json.dumps(d, indent=2) + '\n')


# Variant -> (NTM base damage over that of the gun its round is balanced for, share of the hip-fire penalty kept,
# base durability / its durability; 0 = NTM fires it without wear). Capacitors carry the laser pistol's 25.
VARIANTS = {
    'gun_g3_zebra': (7.5 / 5, 0.4, 0.5),
    'gun_amat_subtlety': (50 / 30, 1, 350 / 1000), 'gun_amat_penance': (45 / 30, 0, 350 / 5000),
    'gun_henry_lincoln': (20 / 10, 0, 1), 'gun_henry_counter': (50 / 15, 0, 300 / 30000),  # shares the bolter's round
    'gun_heavy_revolver_lilmac': (30 / 15, 1, 600 / 31000), 'gun_heavy_revolver_protege': (30 / 15, 1, 600 / 31000),
    'gun_light_revolver_atlas': (12.5 / 7.5, 1, 1), 'gun_maresleg_broken': (48 / 16, 1, 0),
    'gun_autoshotgun_shredder': (50 / 48, 1, 1), 'gun_autoshotgun_sexy': (64 / 48, 1, 0),
    'gun_double_barrel_sacred_dragon': (45 / 30, 1, 1000 / 6000), 'gun_autoshotgun_heretic': (100 / 30, 1, 0),
    'gun_laser_pistol_pew_pew': (30 / 25, 1, 1), 'gun_laser_pistol_morning_glory': (30 / 25, 0.5, 500 / 1500),
    'gun_lasrifle': (50 / 25, 1, 1), 'gun_minigun_lacunae': (12 / 25, 1, 1), 'gun_minigun_hell': (25 / 6, 1, 0.1),
}


def variant_stats(target: Path, guns):
    """NTM's own damage, hip-fire penalty and durability on the special variants."""
    for gun_id in VARIANTS:
        if gun_id not in guns:
            continue
        damage, hip, wear = VARIANTS[gun_id]
        path = target / f'mineassault/{NS}/guns/{gun_id}.json'
        gun = json.loads(path.read_text())
        if hip != 1 and 'damageFactor' not in gun['ballistics']:  # once: the hip cone is scaled in place
            aimed = gun['spread']['ads']
            for posture in ('stand', 'kneel', 'prone', 'move'):
                gun['spread'][posture] = round(aimed + (gun['spread'][posture] - aimed) * hip, 8)
        gun['ballistics']['damageFactor'] = round(damage, 4)
        if wear != 1:
            gun['maintenance'] = {'wear': 0} if wear == 0 else {'fragility': round(wear, 4)}
        path.write_text(json.dumps(gun, indent=2) + '\n')


def clip_z(p: np.ndarray, uv: np.ndarray, cut: float) -> tuple[np.ndarray, np.ndarray]:
    """Triangles (n, 3, 3) kept behind the plane z = cut; the faces in front of it (the bore end) move back onto it."""
    out_p, out_uv = [], []
    for t, u in zip(p, uv):
        if (t[:, 2] < cut).all():
            if np.ptp(t[:, 2]) < 1e-4:
                out_p.append(np.column_stack([t[:, :2], np.full(3, cut)]))
                out_uv.append(u)
            continue
        poly = []
        for i in range(3):
            a, b, ua, ub = t[i], t[(i + 1) % 3], u[i], u[(i + 1) % 3]
            if a[2] >= cut:
                poly.append((a, ua))
            if (a[2] < cut) != (b[2] < cut):
                k = (cut - a[2]) / (b[2] - a[2])
                poly.append((a + (b - a) * k, ua + (ub - ua) * k))
        for i in range(1, len(poly) - 1):
            out_p.append(np.array([poly[0][0], poly[i][0], poly[i + 1][0]]))
            out_uv.append(np.array([poly[0][1], poly[i][1], poly[i + 1][1]]))
    return np.concatenate(out_p), np.concatenate(out_uv)


def sawn_off(target: Path, tmp: Path, gun_id: str, title: str, part: str, muzzle: tuple, hide: list[str],
             cut: float | None = None):
    """NTM's saw: the long barrel (and the Mare's Leg stock) goes, `part` of the gun's own model stays as the short one."""
    from malib import sketchfab_attachments
    from malib.rig import metres_per_unit
    from sketchfab_prepare import Scene

    path = target / f'mineassault/{NS}/guns/{gun_id}.json'
    gun = json.loads(path.read_text())
    scale = metres_per_unit(gun)
    scene, parts = sketchfab_attachments.gather(target / f'assets/{NS}/models/{gun_id}.glb')
    socket = next(i for i, n in enumerate(scene.nodes) if n.get('extras', {}).get('mineassaultRole') == 'mount_socket'
                  and n['extras'].get('mineassaultInterface') == 'barrel')
    mount = scene.world[socket][:3, 3]
    source = next(q for q in parts if q.path.endswith(f' / {part}'))
    p, uv = source.p[source.tri], source.uv[source.tri] * [1, -1] + [0, 1]  # Glb.mesh takes OBJ texture coordinates
    p, uv = clip_z(p, uv, cut) if cut is not None else (p.reshape(-1, 3), uv.reshape(-1, 2))
    texture = (target / f'assets/{NS}/textures/sketchfab/{gun_id}_0.png').read_bytes()
    glb = Glb([texture])
    glb.doc['asset']['copyright'] = CREDIT
    glb.doc['scenes'][0]['nodes'] = [glb.mesh('sawn', p, uv, None)]
    local = tmp / 'source'
    local.mkdir(parents=True, exist_ok=True)
    (local / 'source.glb').write_bytes(glb.encode())
    key = gun_id.removeprefix('gun_') + '_sawn_off'
    entry = {'local': str(local), 'keep': 'sawn', 'kind': 'barrel', 'slot': 'barrel', 'name': title, 'scale': scale,
             'frames': {'mount': (mount * scale * 1000).tolist(), 'muzzle': (np.array(muzzle) * scale * 1000).tolist()},
             'def': {'modifiers': {'damage': {'multiplier': 1.35}, 'pattern': {'multiplier': 1.5}}}}
    built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                            'attachments': {key: entry}}, tmp / 'built')
    merge_optics(built, target)
    slot = gun.setdefault('slots', {}).setdefault('barrel', {'accepts': []})
    item = f'{NS}:{key}'
    if item not in slot['accepts']:
        slot['accepts'].append(item)
    slot.setdefault('placement', {})[item] = {'hide': hide}
    path.write_text(json.dumps(gun, indent=2) + '\n')


def add_socket(path: Path, interface: str, at, turn=(0, 0, 0, 1), on=None):
    """A mount socket at {at} of the resting gun, once; on its root, or riding the unturned node {on}."""
    from malib.glbedit import Glb as EditableGlb
    glb = EditableGlb(path)
    if any(n.get('extras', {}).get('mineassaultInterface') == interface
           and n['extras'].get('mineassaultRole') == 'mount_socket' for n in glb.nodes):
        return
    root = next(n for n in glb.nodes if n.get('extras', {}).get('mineassaultRole') == 'root')
    if on:
        from sketchfab_prepare import Scene
        scene = Scene(path)
        i = next(i for i, n in enumerate(glb.nodes) if n.get('name') == on)
        root, world = glb.nodes[i], scene.world[i]
        assert np.allclose(world[:3, :3], np.eye(3)), on
        at = [round(float(v), 4) for v in np.array(at) - world[:3, 3]]
    root.setdefault('children', []).append(len(glb.nodes))
    glb.nodes.append({'name': f'ma_mount_socket_{interface}', 'translation': list(at), 'rotation': list(turn),
                      'extras': {'mineassaultRole': 'mount_socket', 'mineassaultInterface': interface}})
    path.write_bytes(glb.encode())


def zebra_stock_removal(target: Path):
    """The G3's sawn-off stock fits the Zebra: same receiver."""
    from malib import sketchfab_attachments
    path = target / f'mineassault/{NS}/guns/gun_g3_zebra.json'
    model = target / f'assets/{NS}/models/gun_g3_zebra.glb'
    _, parts = sketchfab_attachments.gather(model)
    stock = next(q for q in parts if q.path.endswith(' / stock'))
    add_socket(model, 'stock', [0, 0, float(stock.p[:, 2].min())])
    gun = json.loads(path.read_text())
    item = f'{NS}:g3_stock_removal'
    gun.setdefault('slots', {})['stock'] = {'accepts': [item], 'placement': {item: {'hide': ['stock']}}}
    path.write_text(json.dumps(gun, indent=2) + '\n')


# gun -> right-hand receiver face the drive sits on, model units (tools check: test_ntm_drives.py)
DRIVE_FACE = {'gun_autoshotgun': (1.0, 1.0, 3.75), 'gun_autoshotgun_shredder': (1.0, 1.0, 3.75),
              'gun_mk108': (1.0, -0.5, 5.5), 'gun_minigun': (2.0, -0.25, 7.25)}
# item -> (name, guns, modifiers, band colour)
DRIVES = {
    'drive_speedup': ('Overdriven action', ['gun_autoshotgun', 'gun_autoshotgun_shredder', 'gun_mk108'],
                      {'rpm': {'multiplier': 2}}, (184, 104, 48)),
    'minigun_speedup': ('Minigun overdrive motor', ['gun_minigun'],
                        {'rpm': {'multiplier': 3}, 'spread': {'multiplier': 1.5}}, (184, 104, 48)),
    'minigun_slowdown': ('Minigun reduction gear', ['gun_minigun'],
                         {'rpm': {'multiplier': 0.5}, 'spread': {'multiplier': 0.5}}, (196, 170, 60)),
}


def bolt_on(target: Path, tmp: Path, key: str, name: str, shape, colours, kg: float, modifiers, credit='WFNTM'):
    """A part of our own for something NTM only has an icon of. {shape}(box, drum) draws it in metres, +X off the gun."""
    from io import BytesIO
    from PIL import Image
    from malib import sketchfab_attachments
    from malib.glbedit import Glb as EditableGlb
    triangles, uvs = [], []

    def u(colour):
        return (colour + .5) / len(colours), .5

    def quad(a, b, c, d, colour):
        triangles.extend((a, b, c, a, c, d))
        uvs.extend([u(colour)] * 6)

    def box(lo, hi, colour):
        x0, y0, z0, x1, y1, z1 = *lo, *hi
        v = [np.array(q) for q in ((x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0),
                                   (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1))]
        for f in ((3, 2, 1, 0), (4, 5, 6, 7), (0, 1, 5, 4), (2, 3, 7, 6), (1, 2, 6, 5), (3, 0, 4, 7)):
            quad(*(v[i] for i in f), colour)

    def drum(r, z0, z1, colour, x=.02):
        ring = [(x + r * np.cos(a), r * np.sin(a)) for a in np.arange(12) * np.pi / 6]
        for (ax, ay), (bx, by) in zip(ring, ring[1:] + ring[:1]):
            quad(*(np.array(q) for q in ((ax, ay, z0), (ax, ay, z1), (bx, by, z1), (bx, by, z0))[::-1]), colour)
            for z, order in ((z0, 1), (z1, -1)):
                triangles.extend(np.array(q) for q in ((x, 0, z), (bx, by, z), (ax, ay, z))[::order])
                uvs.extend([u(colour)] * 3)
    shape(box, drum)
    png = Image.new('RGBA', (len(colours), 1))
    for i, colour in enumerate(colours):
        png.putpixel((i, 0), (*colour, 255))
    data = BytesIO()
    png.save(data, format='PNG')
    glb = Glb([data.getvalue()])
    glb.doc['asset']['copyright'] = credit
    glb.doc['scenes'][0]['nodes'] = [glb.mesh('drive', np.array(triangles), np.array(uvs), None)]
    local = tmp / key / 'source'
    local.mkdir(parents=True, exist_ok=True)
    (local / 'source.glb').write_bytes(glb.encode())
    entry = {'local': str(local), 'keep': 'drive', 'kind': 'barrel', 'slot': 'mount', 'name': name, 'scale': 1,
             'frames': {'mount': [0, 0, 0]}, 'def': {'massKg': kg, 'modifiers': modifiers}}
    built, _ = sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                            'attachments': {key: entry}}, tmp / key / 'built')
    model = built / f'assets/{NS}/models/{key}.glb'
    edit = EditableGlb(model)
    for node in edit.nodes:
        if node.get('extras', {}).get('mineassaultRole') == 'muzzle':
            node.pop('extras')
    model.write_bytes(edit.encode())
    merge_optics(built, target)


def accept(gun, slot: str, key: str):
    accepts = gun.setdefault('slots', {}).setdefault(slot, {'accepts': []})['accepts']
    if f'{NS}:{key}' not in accepts:
        accepts.append(f'{NS}:{key}')


def slot_names(target: Path, **names):
    lang = target / f'assets/{NS}/lang/en_us.json'
    text = json.loads(lang.read_text())
    for slot, name in names.items():
        text |= {f'mineassault.slot.{slot}': name, f'mineassault.tooltip.slot.{slot}': f'{name}: %s'}
    lang.write_text(json.dumps(text, indent=1) + '\n')


def drives(target: Path, tmp: Path, guns):
    """NTM's fire-rate parts have no model: an electric motor bolted to the receiver, coloured by what it does."""
    for key, (name, fits, modifiers, band) in DRIVES.items():
        fits = [g for g in fits if g in guns]
        if not fits:
            continue

        def shape(box, drum):
            box((-.004, -.02, -.045), (.006, .02, .045), 0)
            if key.endswith('slowdown'):  # flat gear case, small motor
                drum(.024, -.045, -.02, 0)
                drum(.0245, -.036, -.029, 1)
                drum(.013, -.02, .04, 2)
            else:
                drum(.017, -.045, .045, 0)
                drum(.0185, -.03, -.018, 1)
                drum(.0185, .018, .03, 1)
                drum(.006, -.055, .05, 2)
        bolt_on(target, tmp, key, name, shape, ((62, 65, 66), band, (128, 130, 128)), .4, modifiers)
        for gun_id in fits:
            add_socket(target / f'assets/{NS}/models/{gun_id}.glb', 'drive', DRIVE_FACE[gun_id])
            path = target / f'mineassault/{NS}/guns/{gun_id}.json'
            gun = json.loads(path.read_text())
            accept(gun, 'drive', key)
            path.write_text(json.dumps(gun, indent=2) + '\n')
    slot_names(target, drive='Drive')


# NTM's materials: name, colour of its icon
MATERIALS = {'iron': 'Iron', 'steel': 'Steel', 'dura': 'HSS', 'desh': 'Desh', 'wsteel': 'Weapon Steel',
             'ferro': 'Ferrouranium', 'tcalloy': 'Resistant Alloy', 'bigmt': 'Saturnite', 'bronze': 'Bronze'}
TIER_PARTS = {'damage': ('Optimized %s Receiver', {'damage': {'multiplier': 1.15}}),
              'durability': ('High-Durability %s Parts', {'durability': {'multiplier': 2}})}
# gun -> its material and where each part sits (model units, resting gun; "on": the moving part that carries them).
# No durability: a fuel-fed gun does not wear. The chemthrower does no damage of its own either, so it takes neither.
TIERS = json.loads((WFNTM / 'tools/ntm_tiers.json').read_text())


def tiers(target: Path, tmp: Path, guns, resources: Path):
    """NTM's damage and durability parts. NTM only has their item textures, so each is that texture, 16 mm wide, as solid
    pixels on the receiver, like a held item."""
    from PIL import Image

    def sprite(image):
        colours = sorted({p[:3] for p in image.getdata() if p[3]})

        def shape(box, drum):
            for row in range(16):
                for colour, run in groupby(range(16), lambda c: image.getpixel((c, row))):
                    run = list(run)
                    if colour[3]:
                        box((-.006, .007 - row * .001, .007 - run[-1] * .001),
                            (.002, .008 - row * .001, .008 - run[0] * .001), colours.index(colour[:3]))
        return shape, colours
    for material, name in MATERIALS.items():
        fits = {g: t for g, t in TIERS.items() if g in guns and t['material'] == material}
        for slot, ntm in (('damage', 'damage'), ('durability', 'dura')):
            if not any(slot in t for t in fits.values()):
                continue
            title, modifiers = TIER_PARTS[slot]
            key = f'{material}_{slot}'
            icon = f'assets/hbm/textures/items/weapon_mod_generic.{material}_{ntm}.png'
            shape, colours = sprite(Image.open(resources / icon).convert('RGBA'))
            bolt_on(target, tmp, key, title % name, shape, colours, .1, modifiers,
                    "HBM's Nuclear Tech Mod (NTM Continuum port), item texture")
            for gun_id, t in fits.items():
                if slot not in t:
                    continue
                add_socket(target / f'assets/{NS}/models/{gun_id}.glb', slot, t[slot],
                           (0, 0, 0, 1) if t[slot][0] > 0 else (0, 1, 0, 0), t.get('on'))
                path = target / f'mineassault/{NS}/guns/{gun_id}.json'
                gun = json.loads(path.read_text())
                accept(gun, slot, key)
                if not gun['feed'].keys() & {'fluid', 'energy'} and 'wfntm:capacitor' not in str(gun['feed']):
                    gun.setdefault('features', {})['wfntm:blast_damage'] = {}
                path.write_text(json.dumps(gun, indent=2) + '\n')
    for gun_id in sorted(tier_looks.LOOKS.keys() & guns & TIERS.keys()):
        t = TIERS[gun_id]
        tier_looks.Look(target, NS, gun_id, t['material']).apply(
            {slot: f"{NS}:{t['material']}_{slot}" for slot in TIER_PARTS if slot in t})
    hide_skin_items(target, guns)
    slot_names(target, damage='Receiver', durability='Working parts')


OPTICS = ('atacr', 'drs_th', 'elcan_specterdr', 'eotech_xps2', 'reap_ir', 'reflex_rds', 'romeo_8t', 'ta11_acog', 'ta31_acog',
          'ta33_acog', 'vudu', 'xm157')
ACCESSORIES = ('peq15', 'rail_laser', 'klesch_2d', 'weapon_light')
GRIPS = ('magpul_afg', 'magpul_rvg', 'mgl_vfg')
CANS_762 = ('suppressor', 'trash_panda', 'birdcage_762', 'prong_762', 'brake_762')  # MineAssault's own for its G3
# part: (name, length mm, slots on the rail)
RAIL_PARTS = {
    'top_rail': ('Picatinny top rail', 180, {'sight': OPTICS, 'rail_top': (*ACCESSORIES, 'g33', 'offset_mount')}),
    'under_rail': ('Picatinny under rail', 160, {'grip': GRIPS, 'rail_under': ACCESSORIES})}
# gun: part -> (y, z) mm of the rail's middle on the gun's surface
RAILS = {'gun_g3': {'top_rail': (34, 98), 'under_rail': (-18, -230)},
         'gun_g3_zebra': {'top_rail': (30, 88), 'under_rail': (-16, -205)},
         'gun_autoshotgun': {'top_rail': (156, -20)}, 'gun_autoshotgun_shredder': {'top_rail': (174, -22)},
         'gun_lasrifle': {'top_rail': (92, -2)}}

# gun: (barrel's end under the muzzle device, mm; the device; the gun's own suppressor; MineAssault's parts for that thread)
MUZZLES = {'gun_g3': (-461.7, 'flash_hider', 'g3_suppressor', CANS_762)}


def rails(target: Path, tmp: Path, guns):
    """MIL-STD-1913 rails to fit on NTM's guns; MineAssault's own attachments go on them."""
    from malib.glbedit import Glb as EditableGlb
    from malib.rig import metres_per_unit
    for key, (name, length, slots) in RAIL_PARTS.items():
        fits = {g: r[key] for g, r in RAILS.items() if g in guns and key in r}
        if not fits:
            continue
        half = length / 2000

        def shape(box, drum):
            box((-.0079, -.003, -half), (.0079, .006, half), 0)
            box((-.0106, .004, -half), (.0106, .006, half), 0)
            for i in range(length // 10):
                z = -half + .0026 + i * .01
                box((-.0106, .006, z), (.0106, .009, z + .0048), 1)
        bolt_on(target, tmp, key, name, shape, [(38, 40, 43), (50, 52, 56)], length * .0006, {})
        model = target / f'assets/{NS}/models/{key}.glb'
        glb = EditableGlb(model)
        root = next(n for n in glb.nodes if n.get('extras', {}).get('mineassaultRole') == 'root')
        for role, z in (('rail_start', half), ('rail_end', -half)):  # 2.8 mm below the crest
            root.setdefault('children', []).append(len(glb.nodes))
            glb.nodes.append({'name': role, 'translation': [0, .0062, z],
                              'extras': {'mineassaultRole': role, 'mineassaultInterface': 'top'}})
        model.write_bytes(glb.encode())
        path = target / f'mineassault/{NS}/attachments/{key}.json'
        part = json.loads(path.read_text())
        part['slots'] = {s: {'rail': 'top', 'accepts': [f'ma_attachments:{a}' for a in sorted(of)]} for s, of in slots.items()}
        path.write_text(json.dumps(part, indent=2) + '\n')
        for gun_id, (y, z) in fits.items():
            path = target / f'mineassault/{NS}/guns/{gun_id}.json'
            gun = json.loads(path.read_text())
            mm = metres_per_unit(gun) * 1000
            add_socket(target / f'assets/{NS}/models/{gun_id}.glb', key, (0, y / mm, z / mm),
                       (0, 0, 0, 1) if key == 'top_rail' else (0, 0, 1, 0))
            accept(gun, key, key)
            if key == 'top_rail' and 'sight' in gun['slots']:
                gun['slots'][key]['excludes'] = ['sight']
            path.write_text(json.dumps(gun, indent=2) + '\n')
    path = target / 'pack.mcmeta'
    meta = json.loads(path.read_text())
    requires = meta['mineassault'].setdefault('requires', [])
    if 'ma_attachments' not in requires:
        requires.append('ma_attachments')
        path.write_text(json.dumps(meta, indent=2) + '\n')
    slot_names(target, top_rail='Top rail', under_rail='Under rail', rail_under='Under rail')


def muzzle_parts(target: Path, guns):
    """MineAssault's muzzle parts sit on the bare barrel end: the gun's socket moves there, its own suppressor stays put."""
    from malib.glbedit import Glb as EditableGlb
    from malib.rig import metres_per_unit
    for gun_id, (end, device, own, parts) in MUZZLES.items():
        if gun_id not in guns:
            continue
        path = target / f'mineassault/{NS}/guns/{gun_id}.json'
        gun = json.loads(path.read_text())
        slot = gun['slots']['barrel']
        for part in parts:
            if f'ma_attachments:{part}' not in slot['accepts']:
                slot['accepts'].append(f'ma_attachments:{part}')
        slot['hide'] = [device]
        path.write_text(json.dumps(gun, indent=2) + '\n')
        unit = metres_per_unit(gun)
        models = target / f'assets/{NS}/models'
        glb = EditableGlb(models / f'{gun_id}.glb')
        socket = glb.nodes[glb.slot('ma_mount_socket_barrel')]
        back = end / 1000 / unit - socket['translation'][2]
        socket['translation'][2] += back
        (models / f'{gun_id}.glb').write_bytes(glb.encode())
        glb = EditableGlb(models / f'{own}.glb')
        mount = next(n for n in glb.nodes if n.get('extras', {}).get('mineassaultRole') == 'mount')
        x, y, z = mount.get('translation', (0, 0, 0))
        mount['translation'] = [x, y, z + back * unit]
        (models / f'{own}.glb').write_bytes(glb.encode())


def hide_skin_items(target: Path, guns):
    """A fitted skin also draws its item, a hand-long copy of the gun, at its socket: too small to see."""
    from malib.glbedit import Glb as EditableGlb

    for gun_id in sorted(guns):
        path = target / f'assets/{NS}/models/{gun_id}.glb'
        if not path.exists():
            continue
        glb = EditableGlb(path)
        for node in glb.nodes:
            if node.get('name') == 'ma_mount_socket_skin' and 'scale' not in node:
                node['scale'] = [.01] * 3
                path.write_bytes(glb.encode())


STACKED = {'gun_uzi': ('uzi', 30), 'gun_greasegun': ('greasegun', 30), 'gun_aberrator': ('aberrator', 5)}


def stacked_mags(target: Path, guns):
    """NTM's stacked magazine: half as many rounds again, in a body longer by as much."""
    import mag_hud_shapes
    from malib.glbedit import Glb as EditableGlb

    lang_path = target / f'assets/{NS}/lang/en_us.json'
    for gun_id, (name, rounds) in STACKED.items():
        if gun_id not in guns:
            continue
        capacity = rounds * 3 // 2
        old, new = f'{name}_{rounds}', f'{name}_{capacity}'
        glb = EditableGlb(target / f'assets/{NS}/models/mag_{old}.glb')
        body = next(n for n in glb.nodes if n.get('name') == 'mag_magazine')
        done = set()
        for primitive in glb.doc['meshes'][body['mesh']]['primitives']:
            index = primitive['attributes']['POSITION']
            if index in done:
                continue
            done.add(index)
            accessor = glb.doc['accessors'][index]
            view = glb.doc['bufferViews'][accessor['bufferView']]
            at = view.get('byteOffset', 0) + accessor.get('byteOffset', 0)
            step = view.get('byteStride', 12) // 4
            p = np.frombuffer(glb.binary, np.float32, (accessor['count'] - 1) * step + 3, at).copy()
            y = p[1::step]
            y[y < (y.min() + y.max()) / 2] -= np.ptp(y) * (capacity / rounds - 1)
            glb.binary[at:at + p.nbytes] = p.tobytes()
            accessor['min'][1] = float(y.min())
        model = target / f'assets/{NS}/models/mag_{new}.glb'
        model.write_bytes(glb.encode())
        folder = target / f'mineassault/{NS}/magazines/mag'
        mag = json.loads((folder / f'{old}.json').read_text())
        mag.update(capacity=capacity, massKg=round(mag['massKg'] * capacity / rounds, 3), model=f'{NS}:models/mag_{new}.glb')
        mag['hudShape'] = mag_hud_shapes.shape(model)
        (folder / f'{new}.json').write_text(json.dumps(mag, indent=2) + '\n')
        lang = json.loads(lang_path.read_text())
        lang[f'item.{NS}.mag.{new}'] = lang[f'item.{NS}.mag.{old}'].replace('magazine', 'stacked magazine') \
            .replace(f'({rounds})', f'({capacity})')
        lang_path.write_text(json.dumps(lang, indent=1) + '\n')
        path = target / f'mineassault/{NS}/guns/{gun_id}.json'
        gun = json.loads(path.read_text())
        accepts = gun['feed']['magazine']['accepts']
        if f'{NS}:mag/{new}' not in accepts:
            accepts.append(f'{NS}:mag/{new}')
        path.write_text(json.dumps(gun, indent=2) + '\n')


def workshop_parts(target: Path, tmp: Path, guns, resources: Path):
    """NTM's upgrades that MineAssault's own stats, slots and magazines can express."""
    variant_stats(target, guns)
    if 'gun_maresleg' in guns:
        sawn_off(target, tmp / 'maresleg_sawn', 'gun_maresleg', "Mare's Leg sawn-off", 'barrel', (0, 1, -4.77),
                 ['stock', 'barrel'], cut=-4.75)
    if 'gun_double_barrel' in guns:
        sawn_off(target, tmp / 'double_barrel_sawn', 'gun_double_barrel', 'Double barrel sawn-off', 'barrelshort',
                 (0.0625, 0, -3.52), ['chamber_sacred_base', 'barrelshort'])
    if 'gun_g3_zebra' in guns:
        zebra_stock_removal(target)
    drives(target, tmp / 'drives', guns)
    rails(target, tmp / 'rails', guns)
    muzzle_parts(target, guns)
    tiers(target, tmp / 'tiers', guns, resources)
    stacked_mags(target, guns)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('resources', type=Path)
    ap.add_argument('ma', type=Path)
    ap.add_argument('dump', type=Path)
    ap.add_argument('--only', default='')
    ap.add_argument('--out', type=Path)
    ap.add_argument('--probe', action='store_true')
    a = ap.parse_args()
    only = {s for s in a.only.split(',') if s}
    sys.path.insert(0, str(a.ma / 'tools'))
    dump = json.loads(a.dump.read_text())
    lang = json.loads((a.resources / 'assets/hbm/lang/en_us.json').read_text())
    guns = {}
    for gun_id, g in load_guns(only).items():
        try:
            guns[gun_id] = Gun(gun_id, g, dump[gun_id], a.resources, lang)
        except Exception as e:
            e.add_note(f'gun {gun_id}')
            raise
    if a.probe:
        print(json.dumps({k: gun.probe() for k, gun in guns.items()}, indent=1))
        return
    from malib import sketchfab
    prepared = sketchfab.SKETCH / 'prepared_ntm'
    prepared.mkdir(parents=True, exist_ok=True)
    rows = {gun_id: prepare(prepared, gun) for gun_id, gun in guns.items()}
    report = prepared / 'report.jsonl'
    old = {json.loads(line)['model']: line for line in report.read_text().splitlines()} if report.exists() else {}
    old.update({k: json.dumps(v) for k, v in rows.items()})
    report.write_text(''.join(old[k] + '\n' for k in sorted(old)))
    s, optics = spec(a.ma, guns, rows)
    target = a.out or WFNTM / 'src/main/resources/mineassault_packs' / PACK
    with tempfile.TemporaryDirectory() as tmp:
        zebra = None
        penance = None
        if 'gun_g3' in guns and 'gun_g3_zebra' not in guns:
            original = WFNTM / f'src/main/resources/mineassault_packs/{PACK}'
            model = original / f'assets/{NS}/models/gun_g3_zebra.glb'
            zebra = copy_model(model, Path(tmp) / 'zebra' / 'models')
            fallback = Path(tmp) / 'g3_scope'
            copy_model(original / f'assets/{NS}/models/g3_zebra_scope.glb', fallback / f'assets/{NS}/models')
            scope = f'mineassault/{NS}/attachments/g3_zebra_scope.json'
            (fallback / scope).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(original / scope, fallback / scope)
        if 'gun_amat' in guns and 'gun_amat_penance' not in guns:
            model = WFNTM / f'src/main/resources/mineassault_packs/{PACK}/assets/{NS}/models/gun_amat_penance.glb'
            penance = copy_model(model, Path(tmp) / 'penance' / 'models')
        built = sketchfab.build(s, Path(tmp))
        if target.exists():
            shutil.rmtree(target)
        shutil.copytree(built, target)
        if optics:
            from malib import sketchfab_attachments
            merge_optics(sketchfab_attachments.build({'pack': PACK, 'namespace': NS, 'description': '',
                                                      'attachments': optics}, Path(tmp) / 'optics')[0], target)
        fix_calibres(target)
        bipods(target, guns)
        held_rounds(target, guns)
        motions(a.ma, target, guns, a.resources.parents[4], Path(tmp) / 'keyed')
        from smooth_ntm_motions import smooth_family
        for gun_id in guns:
            smooth_family(target, gun_id[4:])
        if 'gun_g3' in guns:
            g3_suppressor(target, Path(tmp) / 'g3_attachment', zebra)
            g3_scope(target, zebra or target / f'assets/{NS}/models/gun_g3_zebra.glb',
                     fallback if zebra else target)
            g3_stock_removal(target, Path(tmp) / 'g3_stock')
            g3_furniture(target, a.resources)
        if 'gun_stinger' in guns:
            stinger_scope(target, Path(tmp) / 'stinger_scope')
        if 'gun_amat' in guns:
            amat_suppressor(target, Path(tmp) / 'amat_attachment', penance)
            amat_skins(target, a.resources, Path(tmp) / 'amat_skins')
        if 'gun_uzi' in guns:
            uzi_saturnite(target, a.resources, Path(tmp) / 'uzi_saturnite')
        if 'gun_greasegun' in guns:
            greasegun_furniture(target, a.resources, Path(tmp) / 'greasegun_furniture')
        if 'gun_henry' in guns:
            henry_skins(target, a.resources, Path(tmp) / 'henry_skins')
        for gun_id, variants in [
            ('gun_heavy_revolver', [('lilmac', 'lilmac.png', 'Heavy revolver Lil Mac finish'),
                                    ('protege', 'protege.png', 'Heavy revolver Protege finish')]),
            ('gun_light_revolver', [('atlas', 'bio_revolver_atlas.png', 'Light revolver Atlas finish')]),
            ('gun_laser_pistol', [('morning_glory', 'laser_pistol_morning_glory.png', 'Laser pistol Morning Glory finish')]),
            ('gun_flamer', [('topaz', 'flamethrower_topaz.png', 'Flamethrower Topaz finish')]),
            ('gun_minigun', [('lacunae', 'minigun_lacunae.png', 'Minigun Lacunae finish')]),
            ('gun_missile_launcher', [('laser', 'missile_launcher_laser.png', 'Missile launcher laser finish')]),
        ]:
            if gun_id in guns:
                same_model_skins(target, a.resources, Path(tmp) / f'{gun_id}_finishes', gun_id, variants)
        if 'gun_heavy_revolver' in guns:
            heavy_revolver_scope(target)
        for gun_id, obj, texture, title in [('gun_mas36', 'mas36', 'mas36.png', 'MAS-36 scope'),
                                             ('gun_carbine', 'carbine', 'carbine_scope.png', 'Carbine scope'),
                                             ('gun_charge_thrower', 'charge_thrower', 'charge_thrower.png', 'Charge thrower scope')]:
            if gun_id in guns:
                ntm_scope(target, a.resources, Path(tmp) / f'{gun_id}_scope', gun_id, obj, texture, title)
        for gun_id, obj, texture, title in [('gun_mas36', 'mas36', 'mas36.png', 'MAS-36 bayonet'),
                                             ('gun_carbine', 'carbine', 'carbine_bayonet.png', 'Carbine bayonet')]:
            if gun_id in guns:
                ntm_bayonet(target, a.resources, Path(tmp) / f'{gun_id}_bayonet', gun_id, obj, texture, title)
        if 'gun_maresleg' in guns:
            maresleg_choke(target, Path(tmp) / 'maresleg_choke')
        if 'gun_double_barrel' in guns:
            double_barrel_choke(target, Path(tmp) / 'double_barrel_choke')
            sacred_dragon(target, a.resources, Path(tmp) / 'sacred_dragon')
        if 'gun_liberator' in guns:
            liberator_choke(target, Path(tmp) / 'liberator_choke')
        if 'gun_pepperbox' in guns:
            pepperbox_choke(target, Path(tmp) / 'pepperbox_choke')
        if 'gun_panzerschreck' in guns:
            panzerschreck_shield_removal(target, Path(tmp) / 'panzerschreck_shield')
        for gun_id, obj, title in [('gun_uzi', 'uzi', 'Uzi suppressor'),
                                   ('gun_star_f', 'uzi', 'Star F suppressor'),
                                   ('gun_am180', 'am180', 'AM-180 suppressor')]:
            if gun_id in guns:
                ntm_silencer(target, a.resources, Path(tmp) / f'{gun_id}_suppressor', gun_id, obj, title)
        if 'gun_spas12' in guns:
            shotgun_choke(target, Path(tmp) / 'spas_choke', ['gun_spas12'], 'spas_choke', 'SPAS-12 choke', 0.022)
        auto_choke = [gun_id for gun_id in ('gun_autoshotgun_sexy', 'gun_autoshotgun_heretic') if gun_id in guns]
        if auto_choke:
            shotgun_choke(target, Path(tmp) / 'auto_choke', auto_choke, 'autoshotgun_choke', 'Auto shotgun choke', 0.027)
        spin(target, guns)
        if 'gun_tau' in guns:
            tau_spin(target)
        workshop_parts(target, Path(tmp), guns, a.resources)
        atomize(a.ma, target)
        vendor(a.ma, target)
        rig_standard.standard(target)
    print(target)


if __name__ == '__main__':
    main()
