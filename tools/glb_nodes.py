#!/usr/bin/env python3
"""Move named nodes in a GLB: glb_nodes.py model.glb name=x,y,z ... (translation in model units, parent-local)."""
import json, struct, sys

def edit(path, moves):
    data = open(path, 'rb').read()
    magic, ver, length = struct.unpack('<4sII', data[:12])
    jlen, jtype = struct.unpack('<I4s', data[12:20])
    doc = json.loads(data[20:20 + jlen])
    rest = data[20 + jlen:]
    found = set()
    for n in doc['nodes']:
        if n.get('name') in moves:
            n['translation'] = moves[n['name']]; found.add(n['name'])
    missing = set(moves) - found
    if missing: raise SystemExit(f'no such node: {missing}')
    js = json.dumps(doc, separators=(',', ':')).encode()
    js += b' ' * (-len(js) % 4)
    out = struct.pack('<4sII', magic, ver, 12 + 8 + len(js) + len(rest)) + struct.pack('<I4s', len(js), jtype) + js + rest
    open(path, 'wb').write(out)

if __name__ == '__main__':
    moves = {a.split('=')[0]: [float(v) for v in a.split('=')[1].split(',')] for a in sys.argv[2:]}
    edit(sys.argv[1], moves)
