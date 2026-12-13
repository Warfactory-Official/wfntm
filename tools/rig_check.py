#!/usr/bin/env python3
"""The geometry rules of MineAssault's RigValidator, on a gun GLB, so a bake cannot ship a model the game refuses to load
("semantic role breech -Z does not point along the bore" crashes the whole mod at boot).

    rig_check.py [gun ...]      no names = every gun model in the pack
Only the bore rule (breech -Z along breech -> muzzle, within 0.98) is mirrored: the frame-matrix rules gave a false alarm on the egon's
grip, which loads fine, so they are left to the game's own check.
"""
import json, struct, sys
from pathlib import Path
import numpy as np

MODELS = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns/assets/wfntm/models'


def _local(n):
    x, y, z, w = n.get('rotation', [0, 0, 0, 1])
    R = np.array([[1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
                  [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
                  [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)]])
    M = np.eye(4)
    M[:3, :3] = R * np.array(n.get('scale', [1, 1, 1]))
    M[:3, 3] = n.get('translation', [0, 0, 0])
    return M


def problems(path):
    b = Path(path).read_bytes()
    d = json.loads(b[20:20 + struct.unpack('<I', b[12:16])[0]])
    parent = {c: i for i, n in enumerate(d['nodes']) for c in n.get('children', [])}
    out, roles = [], {}
    for i, n in enumerate(d['nodes']):
        role = (n.get('extras') or {}).get('mineassaultRole')
        if not role:
            continue
        M, j = _local(n), i
        while j in parent:
            j = parent[j]
            M = _local(d['nodes'][j]) @ M
        roles[role] = M
    if 'breech' in roles and 'muzzle' in roles:
        t = roles['muzzle'][:3, 3] - roles['breech'][:3, 3]
        f = roles['breech'][:3, :3] @ np.array([0, 0, -1.0])
        if np.linalg.norm(t) < 1e-4:
            out.append('breech and muzzle coincide')
        elif float(f @ t) / (np.linalg.norm(f) * np.linalg.norm(t)) < 0.98:
            out.append('breech -Z does not point along the bore')
    return out


if __name__ == '__main__':
    names = sys.argv[1:] or sorted(p.stem for p in MODELS.glob('gun_*.glb'))
    bad = 0
    for n in names:
        for p in problems(MODELS / f"{n if n.startswith('gun_') else 'gun_' + n}.glb"):
            print(f'{n}: {p}'); bad += 1
    print(f'{bad} problem(s)')
    sys.exit(1 if bad else 0)
