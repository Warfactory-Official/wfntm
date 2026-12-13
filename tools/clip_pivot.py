#!/usr/bin/env python3
"""Pivot check of guns on MineAssault donor clips: does a clip turn a part about a point the part is not at?

A donor clip animates `motion_<role>` nodes relative to the part's own node. Imported models often keep a part's
vertices in model space under a node at the origin, so a turn of the part swings it around the origin instead. For
every animated part: the biggest turn, how far its mesh centre travels in that turn, and the fix command.

    python3 tools/clip_pivot.py [gun ...]
"""
import json
import math
import struct
import sys
from pathlib import Path

PACK = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns'
SWING = 0.5   # model units: a mesh centre moving farther than this in a clip turn has the wrong pivot


def glb(path):
    b = path.read_bytes()
    n = struct.unpack('<I', b[12:16])[0]
    return json.loads(b[20:20 + n]), b[20 + n + 8:]


def accessor(doc, binary, i):
    a = doc['accessors'][i]
    bv = doc['bufferViews'][a['bufferView']]
    off = bv.get('byteOffset', 0) + a.get('byteOffset', 0)
    n = {'SCALAR': 1, 'VEC3': 3, 'VEC4': 4}[a['type']]
    stride = bv.get('byteStride', n * 4)
    return [struct.unpack_from(f'<{n}f', binary, off + k * stride) for k in range(a['count'])]


def mesh_centre(doc, binary, node):
    pts = []
    for p in doc['meshes'][node['mesh']]['primitives']:
        pts += accessor(doc, binary, p['attributes']['POSITION'])
    lo = [min(p[i] for p in pts) for i in range(3)]
    hi = [max(p[i] for p in pts) for i in range(3)]
    return [(a + b) / 2 for a, b in zip(lo, hi)], [b - a for a, b in zip(lo, hi)]


def parts(doc, binary):
    """role -> (node, centre relative to the node origin, size)"""
    out = {}
    for n in doc['nodes']:
        role = (n.get('extras') or {}).get('mineassaultRole')
        if role and 'mesh' in n:
            out[role] = (n,) + mesh_centre(doc, binary, n)
    return out


def check(gun):
    d = json.loads((PACK / f'mineassault/wfntm/guns/gun_{gun}.json').read_text())
    family = d.get('animationFamily', '')
    if 'ma_motions_' not in family:
        return None
    pack, fam = family.split(':')[1].split('/')
    model_doc, model_bin = glb(PACK / f'assets/wfntm/models/gun_{gun}.glb')
    model = parts(model_doc, model_bin)
    found = {}
    for clip in sorted((PACK / f'assets/wfntm/models/{pack}/motions/{fam}').glob('*.glb')):
        doc, binary = glb(clip)
        names = [n.get('name', '') for n in doc['nodes']]
        for anim in doc.get('animations', []):
            for ch in anim['channels']:
                if ch['target']['path'] != 'rotation':
                    continue
                role = names[ch['target']['node']].removeprefix('motion_')
                if role not in model:
                    continue
                qs = accessor(doc, binary, anim['samplers'][ch['sampler']]['output'])
                angle = max(2 * math.degrees(math.acos(min(1.0, abs(q[3])))) for q in qs)
                node, centre, size = model[role]
                if angle < 5:
                    continue
                swing = 2 * math.sin(math.radians(angle) / 2) * math.dist(centre, (0, 0, 0)) if 'translation' not in node else None
                cur = found.get(role)
                if swing is not None and (cur is None or swing > cur[1]):
                    found[role] = (angle, swing, clip.stem, centre, node['name'])
    return found


if __name__ == '__main__':
    guns = sys.argv[1:] or sorted(p.stem[4:] for p in (PACK / 'mineassault/wfntm/guns').glob('gun_*.json'))
    for gun in guns:
        found = check(gun)
        if found is None:
            continue
        for role, (angle, swing, clip, centre, name) in found.items():
            flag = 'PIVOT' if swing > SWING else 'ok'
            c = ','.join(f'{v:.2f}' for v in centre)
            print(f'{gun:22} {role:16} {angle:5.0f} deg in {clip:16} centre-travel {swing:5.2f}  {flag}'
                  + (f'  -> glb_pivot.py gun_{gun}.glb "{name}" {c}' if flag == 'PIVOT' else ''))
