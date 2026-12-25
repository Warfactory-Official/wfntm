#!/usr/bin/env python3
"""One group of an NTM weapon OBJ -> a GLB round model for WFLib's ProjectileLook (metres, base at the origin, nose +Z).

    obj_ammo_glb.py <name> <obj> <group> <texture.png> <scale> [--nose auto|+x|-x|+y|-y|+z|-z] [--bore]

scale = NTM's render scale of that model (1 OBJ unit = scale blocks = scale metres). Writes
  assets/wfntm/models/ammo/<name>.glb        (texture by URI, like the gun models)
  assets/wfntm/textures/ammo/<name>.png
and prints the length / diameter in mm for ProjectileLook.Override.withModel.
--bore: the OBJ's own axis is the round's (a grapple's prongs are not even about its rod).
The long axis becomes +Z; `auto` puts the nose at the end whose cross-section is smaller (a missile's tail has the fins).
"""
import json, shutil, struct, sys
from pathlib import Path

import numpy as np

from checkouts import checkout

PACK = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns/assets/wfntm'
HBM = checkout('NTM-Continuum') / 'src/main/resources/assets/hbm'


def read_group(path, group):
    pos, uv, nrm, faces, cur = [], [], [], [], None
    for line in open(path):
        t = line.split()
        if not t:
            continue
        if t[0] in ('o', 'g'):
            cur = t[1]
        elif t[0] == 'v':
            pos.append([float(x) for x in t[1:4]])
        elif t[0] == 'vt':
            uv.append([float(t[1]), float(t[2])])
        elif t[0] == 'vn':
            nrm.append([float(x) for x in t[1:4]])
        elif t[0] == 'f' and cur == group:
            faces.append([tuple((int(i) if i else 0) for i in (v.split('/') + ['', ''])[:3]) for v in t[1:]])
    if not faces:
        raise SystemExit(f'{path}: no faces in group {group!r}')
    return np.array(pos), np.array(uv), np.array(nrm), faces


def build(name, obj, group, texture, scale, nose, bore=False):
    pos, uv, nrm, faces = read_group(HBM / obj, group)
    verts, tris, index = [], [], {}
    for f in faces:
        ids = []
        for p, t, n in f:
            key = (p, t, n)
            if key not in index:
                index[key] = len(verts)
                verts.append((pos[p - 1], uv[t - 1] if t and len(uv) else (0, 0), nrm[n - 1] if n and len(nrm) else (0, 1, 0)))
            ids.append(index[key])
        for k in range(1, len(ids) - 1):
            tris.append((ids[0], ids[k], ids[k + 1]))
    P = np.array([v[0] for v in verts]) * scale
    N = np.array([v[2] for v in verts])
    U = np.array([[v[1][0], 1 - v[1][1]] for v in verts])
    ext = P.max(0) - P.min(0)
    axis = int(np.argmax(ext))
    others = [i for i in range(3) if i != axis]
    centre = np.zeros(3) if bore else (P.max(0) + P.min(0)) / 2
    lo, hi = P[:, axis].min(), P[:, axis].max()
    L = hi - lo
    end_lo = P[:, axis] < lo + 0.15 * L
    end_hi = P[:, axis] > hi - 0.15 * L
    radius = lambda m: float(np.abs(P[m][:, others] - centre[others]).max())
    sign = 1 if (nose == 'auto' and radius(end_hi) < radius(end_lo)) else -1 if nose == 'auto' else None
    if nose != 'auto':
        sign = 1 if nose[0] == '+' else -1
        axis = 'xyz'.index(nose[1]); others = [i for i in range(3) if i != axis]
        lo, hi = P[:, axis].min(), P[:, axis].max(); L = hi - lo
    # new frame: z = sign * (p[axis] - base), x / y = the other two axes about the centre
    z = (P[:, axis] - lo) if sign > 0 else (hi - P[:, axis])
    x = P[:, others[0]] - centre[others[0]]
    y = P[:, others[1]] - centre[others[1]]
    if np.linalg.det(np.array([np.eye(3)[others[0]], np.eye(3)[others[1]], np.eye(3)[axis] * sign])) < 0:
        x = -x   # keep the handedness of the source
    Q = np.stack([x, y, z], 1).astype(np.float32)
    Nn = np.stack([N[:, others[0]] * (1 if True else 1), N[:, others[1]], N[:, axis] * sign], 1).astype(np.float32)
    uvf = U.astype(np.float32)
    idx = np.array(tris, dtype=np.uint32).reshape(-1)
    bin_ = b''
    views, accs = [], []
    for data, comp, typ, target, mn, mx in ((Q, 5126, 'VEC3', 34962, Q.min(0).tolist(), Q.max(0).tolist()), (Nn, 5126, 'VEC3', 34962, None, None),
                                            (uvf, 5126, 'VEC2', 34962, None, None), (idx, 5125, 'SCALAR', 34963, None, None)):
        raw = data.tobytes()
        views.append({'buffer': 0, 'byteOffset': len(bin_), 'byteLength': len(raw), 'target': target})
        a = {'bufferView': len(views) - 1, 'componentType': comp, 'count': len(data) if data.ndim == 1 else data.shape[0], 'type': typ}
        if mn is not None:
            a['min'], a['max'] = mn, mx
        accs.append(a)
        bin_ += raw + b'\0' * (-len(raw) % 4)
    tex_rel = f'textures/ammo/{name}.png'
    (PACK / 'textures/ammo').mkdir(parents=True, exist_ok=True)
    shutil.copy2(HBM / texture, PACK / tex_rel)
    doc = {'asset': {'version': '2.0', 'generator': 'wfntm obj_ammo_glb', 'copyright': "HBM's Nuclear Tech Mod (NTM Continuum port), ammunition model"},
           'scene': 0, 'scenes': [{'nodes': [0]}], 'nodes': [{'name': name, 'mesh': 0}],
           'meshes': [{'primitives': [{'attributes': {'POSITION': 0, 'NORMAL': 1, 'TEXCOORD_0': 2}, 'indices': 3, 'material': 0}]}],
           'accessors': accs, 'bufferViews': views, 'buffers': [{'byteLength': len(bin_)}],
           'images': [{'mimeType': 'image/png', 'uri': f'../../{tex_rel}', 'extras': {'resourceLocation': f'wfntm:{tex_rel}'}}],
           'samplers': [{'magFilter': 9728, 'minFilter': 9728}], 'textures': [{'source': 0, 'sampler': 0}],
           'materials': [{'name': name, 'alphaMode': 'MASK', 'doubleSided': True,
                          'pbrMetallicRoughness': {'baseColorTexture': {'index': 0}, 'metallicFactor': 0.0, 'roughnessFactor': 1.0}}]}
    js = json.dumps(doc, separators=(',', ':')).encode()
    js += b' ' * (-len(js) % 4)
    out = PACK / 'models/ammo'
    out.mkdir(parents=True, exist_ok=True)
    (out / f'{name}.glb').write_bytes(struct.pack('<4sII', b'glTF', 2, 12 + 8 + len(js) + 8 + len(bin_)) + struct.pack('<I4s', len(js), b'JSON') + js
                                      + struct.pack('<I4s', len(bin_), b'BIN\0') + bin_)
    diameter = max(float(Q[:, 0].max() - Q[:, 0].min()), float(Q[:, 1].max() - Q[:, 1].min()))
    print(f'{name}: length {float(Q[:, 2].max()) * 1000:.0f} mm, diameter {diameter * 1000:.0f} mm, nose at {"+" if sign > 0 else "-"}{"xyz"[axis]} of the OBJ')


if __name__ == '__main__':
    a = sys.argv[1:]
    nose, bore = 'auto', '--bore' in a
    a = [x for x in a if x != '--bore']
    if '--nose' in a:
        i = a.index('--nose'); nose = a[i + 1]; del a[i:i + 2]
    build(a[0], a[1], a[2], a[3], float(a[4]), nose, bore)
