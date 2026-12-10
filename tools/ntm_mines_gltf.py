"""NTM landmine OBJs -> WFLib mine glTFs (assets/wfntm/raw_models/mines), LandmineRenderer transforms baked in.

usage: python3 tools/ntm_mines_gltf.py <NTM-Continuum checkout>
"""
import json
import math
import struct
import sys
from pathlib import Path

# id: (obj, texture, scale, translate y, rotate y deg) per hbm LandmineRenderer (root: rotate Y 180)
MINES = {
    "ap": ("ap_mine", "mine_ap_grass", 0.375, -0.0625 * 3.5, 180),
    "shrap": ("ap_mine", "mine_shrapnel", 0.375, -0.0625 * 3.5, 180),
    "he": ("marelet", "mine_marelet", 1.0, 0.0, 90),
    "fat": ("mine_fat", "mine_fat", 0.25, 0.0, 180),
    "naval": ("naval_mine", "mine_naval", 1.0, 0.5, 180),
}


def parse(path):
    v, vt, vn, tris = [], [], [], []
    for line in path.read_text().splitlines():
        p = line.split()
        if not p:
            continue
        if p[0] == "v":
            v.append(tuple(map(float, p[1:4])))
        elif p[0] == "vt":
            vt.append((float(p[1]), float(p[2])))
        elif p[0] == "vn":
            vn.append(tuple(map(float, p[1:4])))
        elif p[0] == "f":
            idx = [tuple(int(x) - 1 if x else -1 for x in (c.split("/") + ["", ""])[:3]) for c in p[1:]]
            for i in range(1, len(idx) - 1):
                tris.append((idx[0], idx[i], idx[i + 1]))
    return v, vt, vn, tris


def convert(root, mine, spec, out):
    obj, tex, scale, ty, rot = spec
    v, vt, vn, tris = parse(root / f"src/main/resources/assets/hbm/models/bombs/{obj}.obj")
    c, s = math.cos(math.radians(rot)), math.sin(math.radians(rot))

    def xf(p, normal=False):
        x, y, z = p
        x, z = x * c + z * s, -x * s + z * c
        return (x, y, z) if normal else (x * scale, y * scale + ty, z * scale)

    pos, nor, uv = [], [], []
    for tri in tris:
        a, b, d = [v[i[0]] for i in tri]
        e1 = [b[k] - a[k] for k in range(3)]
        e2 = [d[k] - a[k] for k in range(3)]
        flat = (e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0])
        for i in tri:
            pos.append(xf(v[i[0]]))
            t = vt[i[1]] if i[1] >= 0 else (0.0, 0.0)
            uv.append((t[0], 1.0 - t[1]))
            n = vn[i[2]] if i[2] >= 0 else flat
            ln = math.sqrt(sum(q * q for q in n)) or 1.0
            nor.append(xf(tuple(q / ln for q in n), True))
    count = len(pos)
    blob = b"".join(struct.pack("<3f", *p) for p in pos) + b"".join(struct.pack("<3f", *n) for n in nor) \
        + b"".join(struct.pack("<2f", *t) for t in uv)
    lo = [min(p[k] for p in pos) for k in range(3)]
    hi = [max(p[k] for p in pos) for k in range(3)]
    gltf = {
        "asset": {"version": "2.0", "generator": "wfntm tools/ntm_mines_gltf.py"},
        "scene": 0,
        "scenes": [{"name": "Scene", "nodes": [1]}],
        "nodes": [{"name": f"{mine}_mesh", "mesh": 0}, {"name": f"NTM_{mine}_ROOT", "children": [0]}],
        "meshes": [{"name": mine, "primitives": [{"attributes": {"POSITION": 0, "NORMAL": 1, "TEXCOORD_0": 2},
                                                  "material": 0}]}],
        "materials": [{"name": tex, "doubleSided": True,
                       "pbrMetallicRoughness": {"baseColorTexture": {"index": 0}, "metallicFactor": 0.0}}],
        "textures": [{"source": 0, "sampler": 0}],
        "samplers": [{"magFilter": 9728, "minFilter": 9728}],
        "images": [{"mimeType": "image/png", "name": tex,
                    "extras": {"resourceLocation": f"hbm:textures/models/bombs/{tex}.png"}}],
        "buffers": [{"byteLength": len(blob), "extras": {"resourceLocation": f"wfntm:raw_models/mines/{mine}.bin"}}],
        "bufferViews": [{"buffer": 0, "byteOffset": 0, "byteLength": count * 12},
                        {"buffer": 0, "byteOffset": count * 12, "byteLength": count * 12},
                        {"buffer": 0, "byteOffset": count * 24, "byteLength": count * 8}],
        "accessors": [{"bufferView": 0, "componentType": 5126, "count": count, "type": "VEC3", "min": lo, "max": hi},
                      {"bufferView": 1, "componentType": 5126, "count": count, "type": "VEC3"},
                      {"bufferView": 2, "componentType": 5126, "count": count, "type": "VEC2"}],
    }
    (out / f"{mine}.bin").write_bytes(blob)
    (out / f"{mine}.gltf").write_text(json.dumps(gltf, indent=1) + "\n")
    return count, lo, hi


if __name__ == "__main__":
    root = Path(sys.argv[1])
    out = Path(__file__).resolve().parent.parent / "src/main/resources/assets/wfntm/raw_models/mines"
    for mine, spec in MINES.items():
        print(mine, *convert(root, mine, spec, out))
