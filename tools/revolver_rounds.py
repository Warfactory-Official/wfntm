#!/usr/bin/env python3
"""Six real chambers on the five revolvers: the cartridges baked into NTM's cylinders go, an empty round node sits in each chamber
(MineAssault draws the cartridge there: live, spent or none) and the cylinder turns one chamber per round loaded, as its Rhino's does.
Edits the built pack; re-runnable. After revolver_crane.py / revolver_break.py, before hand_load.py on all five.
"""
import json

import numpy as np

import glb_pivot
from hand_load import PACK, attributes, floats, keyed, texel

STEP = 60
MOTIONS = PACK / 'mineassault/wfntm/motions/ma_motions_revolver/revolver'
# units: chamber ring and bore radius, the cartridges' rims on the cylinder's own axis, its axis in its parent; case radius m
HEAVY = {'cylinder': 'ma_cylinder', 'ring': 0.75, 'bore': 0.335, 'rim': 1.22, 'case': 0.0058, 'swings': 'ma_chamber'}
LIGHT = {'cylinder': 'drum', 'axis': [0.0, 1.2, 0.0], 'ring': 0.75, 'bore': 0.36, 'rim': 3.11, 'case': 0.0048, 'swings': 'chamber'}
FAMILY = 'wfntm:swing_revolver'


def baked(name):
    return name.startswith(('casings_finish', 'bullets_finish'))


def bores(doc, binary, mesh, ring, radius):
    """The light drum's painted cartridge ends (flat discs at both ends) -> six open bores."""
    prim, = doc['meshes'][mesh]['primitives']
    at, normal, uv = (floats(doc, binary, prim['attributes'][k]) for k in ('POSITION', 'NORMAL', 'TEXCOORD_0'))
    index = np.arange(len(at))
    if 'indices' in prim:
        a = doc['accessors'][prim['indices']]
        v = doc['bufferViews'][a['bufferView']]
        index = np.frombuffer(bytes(binary), {5123: '<u2', 5125: '<u4', 5121: 'u1'}[a['componentType']], a['count'],
                              v.get('byteOffset', 0) + a.get('byteOffset', 0)).astype(int)
    faces = index.reshape(-1, 3)
    z = at[faces][:, :, 2]
    disc = np.isclose(z, 3.01, atol=0.015).all(1) | np.isclose(z, 0.64, atol=0.015).all(1)
    if not disc.any():
        return
    keep = faces[~disc].ravel()
    dark, corners, normals = texel(doc, (24, 23, 23)), [], []
    for k in range(6):
        middle = np.array([0, 1.2]) + ring * np.array([np.cos(np.radians(90 + 60 * k)), np.sin(np.radians(90 + 60 * k))])
        for a, b in ((np.radians(45 * i + 22.5), np.radians(45 * i + 67.5)) for i in range(8)):
            p, q = (middle + radius * 1.04 * np.array([np.cos(x), np.sin(x)]) for x in (a, b))
            corners += [[*p, 0.6], [*p, 3.05], [*q, 3.05], [*p, 0.6], [*q, 3.05], [*q, 0.6]]  # seen from inside
            normals += [[-np.cos((a + b) / 2), -np.sin((a + b) / 2), 0]] * 6
    doc['meshes'][mesh]['primitives'] = [{**{k: v for k, v in prim.items() if k != 'indices'}, 'attributes': attributes(doc, binary, {
        'POSITION': np.vstack((at[keep], corners)), 'NORMAL': np.vstack((normal[keep], normals)),
        'TEXCOORD_0': np.vstack((uv[keep], [dark] * len(corners)))})}]


def star(doc, binary, material):
    """The extractor: a six-armed plate that lies on the cylinder's back and lifts the cases by their rims."""
    outline = [np.radians(30 * i) for i in range(12)]
    ring = np.array([[np.cos(a) * r, np.sin(a) * r] for a, r in zip(outline, (0.62, 0.36) * 6)])
    at, normal = [], []
    for i in range(12):
        p, q = ring[i], ring[(i + 1) % 12]
        side = np.array([q[1] - p[1], p[0] - q[0], 0]) / np.linalg.norm(q - p)
        at += [[0, 0, 0.05], [*p, 0.05], [*q, 0.05], [0, 0, 0], [*q, 0], [*p, 0], [*p, 0], [*q, 0], [*q, 0.05], [*p, 0], [*q, 0.05], [*p, 0.05]]
        normal += [[0, 0, 1]] * 3 + [[0, 0, -1]] * 3 + [side.tolist()] * 6
    doc['meshes'].append({'name': 'extractor', 'primitives': [{'material': material, 'attributes': attributes(doc, binary, {
        'POSITION': at, 'NORMAL': normal, 'TEXCOORD_0': [texel(doc, (118, 114, 112))] * len(at)})}]})
    return len(doc['meshes']) - 1


def model(path, cfg, metres):
    doc, binary = glb_pivot.load(str(path))
    nodes = doc['nodes']
    find = lambda name: next((i for i, n in enumerate(nodes) if n.get('name') == name), None)  # noqa: E731
    parent = lambda i: next(n for n in nodes if i in n.get('children', []))  # noqa: E731
    grab = find('ma_charging_grab')  # the latch's: MineAssault would pull the loading hand along to it
    if grab is not None and 'axis' in cfg:
        parent(grab)['children'].remove(grab)
        nodes[grab] = {'name': 'ma_latch_old'}
        nodes[find('charging handle')]['extras']['mineassaultRole'] = 'forward_assist'  # a part that moves in clips and asks nothing of a hand
        glb_pivot.save(str(path), doc, binary)
    if find('ma_round_0') is not None:
        return
    root = next(i for i, n in enumerate(nodes) if (n.get('extras') or {}).get('mineassaultRole') == 'root')

    def add(under, **node):
        nodes.append(node)
        nodes[under].setdefault('children', []).append(len(nodes) - 1)
        return len(nodes) - 1

    for node in nodes:
        if baked(node.get('name', '')):
            node.pop('mesh', None)
    drum = find(cfg['cylinder'])
    if 'axis' in cfg:
        for i in {n['mesh'] for n in nodes if n.get('name', '').startswith('drum_finish')}:
            bores(doc, binary, i, cfg['ring'], cfg['bore'])
        inner, own = nodes[drum].pop('children'), np.array(cfg['axis'])
        nodes[drum]['translation'] = own.tolist()
        nodes[add(drum, name='drum_body', translation=(-own).tolist())]['children'] = inner
    nodes[drum]['extras'] = {'mineassaultRole': 'cylinder', 'mineassaultIndex': STEP}
    scale = cfg['bore'] * 0.98 / cfg['case']  # a case fills its chamber: NTM's are a little under life size

    def chamber(degrees, z):  # clockwise from the bore, seen from behind
        a = np.radians(90 - degrees)
        return [round(cfg['ring'] * np.cos(a), 5), round(cfg['ring'] * np.sin(a), 5), z]

    for k in range(6):
        add(drum, name=f'ma_round_{k}', translation=chamber(STEP * (k + 1), cfg['rim']), rotation=[0, 1, 0, 0], scale=[scale] * 3)
    add(drum, name='ma_extractor', translation=[0, 0, cfg['rim'] - 0.05], extras={'mineassaultRole': 'extractor'},
        mesh=star(doc, binary, doc['meshes'][next(n['mesh'] for n in nodes if 'mesh' in n)]['primitives'][0]['material']))
    # the chamber being loaded: one past the bore. In the space of what carries it
    seat = np.add(chamber(STEP, cfg['rim']), nodes[drum]['translation'])
    for name in ('ma_load_socket', 'ma_held_round'):
        i = find(name)
        parent(i)['children'].remove(i)  # hand_load.py's clips give the round in the gun's frame
        nodes[root]['children'].append(i)
        nodes[i]['translation'] = (seat + nodes[find(cfg['swings'])]['translation']).round(5).tolist()
    nodes[find('ma_held_round')].update(scale=[scale * metres] * 3, extras={'mineassaultRole': 'held_round'})  # its origin is the rim
    parent(find('ma_round'))['children'].remove(find('ma_round'))
    nodes[root]['children'].append(find('ma_round'))
    nodes[find('ma_round')]['name'] = 'ma_round_old'
    glb_pivot.save(str(path), doc, binary)


def definition(path):
    d = json.loads(path.read_text())
    d['feed']['internal']['perRound'] = True
    d['roundNodes'] = {f'ma_round_{k}': k for k in range(6)}
    for shown in [d, *(p for one in d.get('slots', {}).values() for p in one.get('placement', {}).values())]:
        for key in {'hide', 'show'} & shown.keys():
            shown[key] = [n for n in shown[key] if not baked(n)]
    d['operations'] = [o for o in d['operations'] if o != 'charging_handle']
    d['ejectDelay'] = 0.72 if 'heavy' in path.name else 0.62  # as hand_load.py's reload punches the star
    if 'heavy' in path.name:
        d['animationFamily'] = FAMILY
    path.write_text(json.dumps(d, indent=2) + '\n')


if __name__ == '__main__':
    for gun, cfg in (*((f'heavy_revolver{skin}', HEAVY) for skin in ('', '_lilmac', '_protege')), ('light_revolver', LIGHT), ('light_revolver_atlas', LIGHT)):
        gun_def, file = PACK / f'mineassault/wfntm/guns/gun_{gun}.json', PACK / f'assets/wfntm/models/gun_{gun}.glb'
        if file.exists():
            model(file, cfg, keyed.metres_per_unit(keyed.load_def(gun_def)))
        definition(gun_def)
        print(gun, 'ok')
    own = MOTIONS.parents[1] / 'swing_revolver'  # MineAssault's family with hand_load.py's reload in it
    own.mkdir(exist_ok=True)
    for file in MOTIONS.glob('*.json'):
        if not (own / file.name).exists():
            (own / file.name).write_text(json.dumps({**json.loads(file.read_text()), 'family': FAMILY}, indent=2) + '\n')
