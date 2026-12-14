#!/usr/bin/env python3
"""Soften a clip's weapon swing: clip_weapon_scale.py <gun> <clip> <factor>

Turns every motion_weapon rotation key by `factor` of its angle (about the same axis) and scales the translation keys, in place.
A sprint pose authored for one gun (the tau's 52 degree carry) swings another gun's far hand off screen; factor 0.5 halves it.
"""
import json, math, struct, sys
from pathlib import Path

MOTIONS = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns/assets/wfntm/models/motions'


def scale(path, k):
    b = bytearray(path.read_bytes())
    n = struct.unpack('<I', b[12:16])[0]
    doc = json.loads(b[20:20 + n])
    base = 20 + n + 8
    names = [x.get('name') for x in doc['nodes']]
    seen = set()
    for anim in doc['animations']:
        for ch in anim['channels']:
            if names[ch['target']['node']] != 'motion_weapon' or ch['target']['path'] not in ('rotation', 'translation'):
                continue
            idx = anim['samplers'][ch['sampler']]['output']
            if idx in seen:
                raise SystemExit('accessor shared between channels')
            seen.add(idx)
            a = doc['accessors'][idx]
            bv = doc['bufferViews'][a['bufferView']]
            off = base + bv.get('byteOffset', 0) + a.get('byteOffset', 0)
            nc = 4 if a['type'] == 'VEC4' else 3
            for i in range(a['count']):
                o = off + i * nc * 4
                v = list(struct.unpack_from(f'<{nc}f', b, o))
                if nc == 4:
                    x, y, z, w = v
                    if w < 0:
                        x, y, z, w = -x, -y, -z, -w
                    half = math.acos(max(-1.0, min(1.0, w)))
                    s = math.sin(half)
                    axis = (x / s, y / s, z / s) if s > 1e-6 else (0, 0, 0)
                    h = half * k
                    v = [axis[0] * math.sin(h), axis[1] * math.sin(h), axis[2] * math.sin(h), math.cos(h)]
                else:
                    v = [c * k for c in v]
                struct.pack_into(f'<{nc}f', b, o, *v)
    path.write_bytes(bytes(b))
    return len(seen)


if __name__ == '__main__':
    gun, clip, k = sys.argv[1], sys.argv[2], float(sys.argv[3])
    print(gun, clip, scale(MOTIONS / gun / f'{clip}.glb', k), 'channel(s) scaled by', k)
