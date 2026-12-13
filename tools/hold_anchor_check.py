#!/usr/bin/env python3
"""Where each gun's right / left grip anchor lands in the first-person arm frame, against the fixed hand points.

MineAssault's first person uses display.thirdPerson (translate, rotate, scale): arm-frame point = translate + k * scale * R * node
(k = metres per model unit, R = rotation X, Y, Z in degrees as joml rotationXYZ). The right hand sits at H = (-0.0625, 0.625, 0), so a gun
held right has its grip_right at H. Prints the miss in cm and flags guns whose anchors are out of arm's reach, which is what draws
"no arms" or a pole of an arm. Reads the built defs and the GLB; pass gun names or none for all.
"""
import json, math, struct, sys
from pathlib import Path

PACK = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns'
H = (-0.0625, 0.625, 0.0)
K = 0.09375


def glb(path):
    b = path.read_bytes()
    n = struct.unpack('<I', b[12:16])[0]
    return json.loads(b[20:20 + n])


def rot(v, deg):
    x, y, z = v
    for axis, a in zip('xyz', map(math.radians, deg)):
        c, s = math.cos(a), math.sin(a)
        if axis == 'x': y, z = c * y - s * z, s * y + c * z
        if axis == 'y': x, z = c * x + s * z, -s * x + c * z
        if axis == 'z': x, y = c * x - s * y, s * x + c * y
    return (x, y, z)


def world(doc, idx, parents):
    t = [0.0, 0.0, 0.0]
    while idx is not None:
        n = doc['nodes'][idx]
        tr = n.get('translation', [0, 0, 0])
        t = [a + b for a, b in zip(t, tr)]  # root nodes carry no rotation here (checked by the caller)
        idx = parents.get(idx)
    return t


def anchors(gun):
    doc = glb(PACK / f'assets/wfntm/models/gun_{gun}.glb')
    parents = {c: i for i, n in enumerate(doc['nodes']) for c in n.get('children', [])}
    out = {}
    for i, n in enumerate(doc['nodes']):
        r = (n.get('extras') or {}).get('mineassaultRole')
        if r in ('grip_right', 'grip_left', 'muzzle', 'breech', 'trigger'):
            out[r] = world(doc, i, parents)
    return out


def check(gun):
    d = json.loads((PACK / f'mineassault/wfntm/guns/gun_{gun}.json').read_text())
    tp = d['display'].get('thirdPerson') or {}
    tr, ro, sc = tp.get('translate', [0, 0, 0]), tp.get('rotate', [0, 0, 0]), tp.get('scale', [1, 1, 1])[0]
    a = anchors(gun)
    res = {}
    for role in ('grip_right', 'grip_left'):
        if role in a:
            p = rot([v * K * sc for v in a[role]], ro)
            res[role] = [t + q for t, q in zip(tr, p)]
    return res, d.get('pose', {})


if __name__ == '__main__':
    guns = sys.argv[1:] or sorted(p.stem[4:] for p in (PACK / 'mineassault/wfntm/guns').glob('gun_*.json'))
    for g in guns:
        try:
            res, pose = check(g)
        except Exception as e:
            print(g, 'ERR', e); continue
        r = res.get('grip_right')
        miss = math.dist(r, H) * 100 if r else None
        l = res.get('grip_left')
        span = math.dist(r, l) * 100 if r and l else None
        off = pose.get('hip', {}).get('offset')
        print(f'{g:28} right miss {miss:6.1f} cm  hands apart {span if span is None else round(span):>4} cm  hip.offset {off}')
