#!/usr/bin/env python3
"""Give a baked-in-place mesh node a pivot: glb_pivot.py model.glb "node name" x,y,z

Some imported models keep every part's vertices in model space under a node at the origin, so a donor clip that rotates
the node swings the part around the model origin. This moves the node to the pivot (adding to its translation) and
subtracts the pivot from its mesh vertices: the rest pose is unchanged, rotations now turn about the pivot.
"""
import json, struct, sys


def load(path):
    data = open(path, 'rb').read()
    jlen = struct.unpack('<I', data[12:16])[0]
    return json.loads(data[20:20 + jlen]), bytearray(data[20 + jlen + 8:])


def save(path, doc, binary):
    js = json.dumps(doc, separators=(',', ':')).encode()
    js += b' ' * (-len(js) % 4)
    binary += b'\0' * (-len(binary) % 4)
    out = struct.pack('<4sII', b'glTF', 2, 12 + 8 + len(js) + 8 + len(binary))
    out += struct.pack('<I4s', len(js), b'JSON') + js + struct.pack('<I4s', len(binary), b'BIN\0') + bytes(binary)
    open(path, 'wb').write(out)


def pivot(path, name, p):
    doc, binary = load(path)
    node = next(n for n in doc['nodes'] if n.get('name') == name)
    if 'rotation' in node or 'scale' in node:
        raise SystemExit('node has its own rotation/scale: not handled')
    mesh = doc['meshes'][node['mesh']]
    users = [n.get('name') for n in doc['nodes'] if n.get('mesh') == node['mesh']]
    if users != [name]:
        raise SystemExit(f'mesh shared with {users}')
    seen = set()
    for prim in mesh['primitives']:
        if 'targets' in prim:
            raise SystemExit('morph targets: not handled')
        idx = prim['attributes']['POSITION']
        if idx in seen:
            continue
        seen.add(idx)
        for other in doc['meshes']:
            if other is not mesh and any(q['attributes'].get('POSITION') == idx for q in other['primitives']):
                raise SystemExit('POSITION accessor shared with another mesh')
        a = doc['accessors'][idx]
        bv = doc['bufferViews'][a['bufferView']]
        base = bv.get('byteOffset', 0) + a.get('byteOffset', 0)
        stride = bv.get('byteStride', 12)
        lo, hi = [1e9] * 3, [-1e9] * 3
        for i in range(a['count']):
            off = base + i * stride
            v = [x - q for x, q in zip(struct.unpack_from('<3f', binary, off), p)]
            struct.pack_into('<3f', binary, off, *v)
            lo = [min(l, x) for l, x in zip(lo, v)]
            hi = [max(h, x) for h, x in zip(hi, v)]
        a['min'], a['max'] = lo, hi
    t = node.get('translation', [0, 0, 0])
    node['translation'] = [x + q for x, q in zip(t, p)]
    save(path, doc, binary)


if __name__ == '__main__':
    pivot(sys.argv[1], sys.argv[2], [float(v) for v in sys.argv[3].split(',')])
