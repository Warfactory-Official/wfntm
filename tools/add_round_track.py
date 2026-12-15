#!/usr/bin/env python3
"""Give a front/top-loaded NTM gun a visible round in its reload clips: a round node + held_round frame on the gun model, and a
`motion_round` channel (NTM's own payload bus, converted to the model's axes and metres) in each reload clip.

    add_round_track.py charge_thrower|fatman

NTM OBJ space -> glb model space is a half-turn about Y (x -> -x, z -> -z). 1 model unit = lengthM / glb length, in metres.
"""
import json, math, struct, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
M = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns/assets/wfntm/models'
sys.path.insert(0, str(Path(__file__).parent))
import glb_pivot

# NTM payload bus: [(dx, dy, dz, ms)] OBJ units; first entry is a set (ms 0). rest = loaded position (glb units), len = round length (units)
GUNS = {
    'charge_thrower': dict(k=0.8 / 13.75, rest=(0, 0, -5.4), length=7.4, scale=0.466, flip_x=True, hide=1.85, clips=['reload_tactical', 'reload_empty'],
                           bus=[(0, -10, -5, 0), (0, -10, -5, 500), (0, 0, 5, 750), (0, 0, 0, 500), (0, 0, 0, 4000)]),
    'fatman': dict(k=1.2 / 15.75, rest=(0, 1, 1.3), length=3.9, scale=0.61, flip_x=True, clips=['reload_tactical', 'reload_empty'],
                   bus=[(5, -4, 3, 0), (5, -4, 3, 750), (2, 0.5, 3, 500), (1, 0.5, 3, 100), (0, 0, 3, 100), (0, 0, 3, 750), (0, 0, 0, 750)]),
}


def ease(t):
    return t * t * (3 - 2 * t)


def sample(bus, t):
    """Offset (OBJ units) at time t seconds."""
    at, prev = 0.0, bus[0][:3]
    for dx, dy, dz, ms in bus[1:]:
        end = at + ms / 1000
        if t <= end:
            f = ease((t - at) / (ms / 1000)) if ms else 1
            return tuple(a + (b - a) * f for a, b in zip(prev, (dx, dy, dz)))
        at, prev = end, (dx, dy, dz)
    return prev


def add_accessor(doc, binary, data, typ, ncomp):
    off = len(binary)
    binary += struct.pack('<%df' % len(data), *data)
    binary += b'\0' * (-len(binary) % 4)
    doc['bufferViews'].append({'buffer': 0, 'byteOffset': off, 'byteLength': len(data) * 4})
    doc['accessors'].append({'bufferView': len(doc['bufferViews']) - 1, 'componentType': 5126, 'count': len(data) // ncomp, 'type': typ})
    if typ == 'SCALAR':
        doc['accessors'][-1]['min'], doc['accessors'][-1]['max'] = [min(data)], [max(data)]
    doc['buffers'][0]['byteLength'] = len(binary)
    return len(doc['accessors']) - 1


def edit_clip(path, g):
    doc, binary = glb_pivot.load(str(path))
    if any(n.get('name') == 'motion_round' for n in doc['nodes']):
        return False
    sx = -1 if g['flip_x'] else 1
    origin = [g['rest'][0] * g['k'], g['rest'][1] * g['k'], g['rest'][2] * g['k']]
    doc['nodes'].append({'name': 'motion_round', 'extras': {'mineassaultMotionChannel': 'round', 'mineassaultMotionOrigin': origin}})
    idx = len(doc['nodes']) - 1
    doc['nodes'][0].setdefault('children', []).append(idx)
    anim = doc['animations'][0]
    dur = max(max(doc['accessors'][s['input']]['max']) for s in anim['samplers'])
    n = int(dur * 30) + 1
    times = [i / 30 for i in range(n)]
    tr = []
    for t in times:
        dx, dy, dz = sample(g['bus'], t)
        tr += [-dx * g['k'], dy * g['k'], -dz * g['k']]
    tin = add_accessor(doc, binary, times, 'SCALAR', 1)
    anim['samplers'] += [{'input': tin, 'output': add_accessor(doc, binary, tr, 'VEC3', 3), 'interpolation': 'LINEAR'},
                         {'input': tin, 'output': add_accessor(doc, binary, [v for t in times for v in ([0.0] * 3 if t > g.get('hide', 1e9) else [1.0] * 3)], 'VEC3', 3), 'interpolation': 'LINEAR'}]
    s = len(anim['samplers'])
    anim['channels'] += [{'sampler': s - 2, 'target': {'node': idx, 'path': 'translation'}},
                         {'sampler': s - 1, 'target': {'node': idx, 'path': 'scale'}}]
    glb_pivot.save(str(path), doc, binary)
    return True


def edit_model(name, g):
    path = M / f'gun_{name}.glb'
    doc, binary = glb_pivot.load(str(path))
    nodes = doc['nodes']
    have = {n.get('name') for n in nodes}
    root = next(i for i, n in enumerate(nodes) if n.get('name') == f'ntm_gun_{name}')
    half = g['length'] / 2
    for n in ({'name': 'ma_load_socket', 'translation': list(g['rest']), 'extras': {'mineassaultRole': 'load_socket'}},
              {'name': 'ma_round', 'translation': list(g['rest']), 'scale': [g['scale']] * 3},
              {'name': 'ma_held_round', 'translation': list(g['rest']), 'extras': {
                  'mineassaultRole': 'held_round', 'mineassaultRoundBase': [0.0, 0.0, half], 'mineassaultRoundNose': [0.0, 0.0, -half]}}):
        if n['name'] in have:
            continue
        nodes.append(n)
        nodes[root].setdefault('children', []).append(len(nodes) - 1)
    glb_pivot.save(str(path), doc, binary)
    return True


def main():
    name = sys.argv[1]
    g = GUNS[name]
    print('model', edit_model(name, g))
    for c in g['clips']:
        p = M / f'motions/{name}/{c}.glb'
        if p.exists():
            print(c, edit_clip(p, g))
    d = ROOT / f'src/main/resources/mineassault_packs/wfntm_guns/mineassault/wfntm/guns/gun_{name}.json'
    j = json.loads(d.read_text())
    j['roundNodes'] = {'ma_round': 0}
    ops = j.setdefault('operations', [])
    if 'single_round_load' not in ops:
        ops.insert(0, 'single_round_load')
    d.write_text(json.dumps(j, indent=2) + '\n')


main()
