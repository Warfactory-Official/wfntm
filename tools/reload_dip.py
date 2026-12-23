#!/usr/bin/env python3
"""Reload motion for the guns NTM gives none MineAssault can play (their canister / box / cell swapped with nothing
moving): the gun dips and rolls while the left hand goes to the belt and back. Lengths are MineAssault's clipless
reload times (ActionTimes), so reload speed is unchanged. Run after ntm_gun_pack.py (idempotent)."""
import json
import math
import struct
from pathlib import Path

import numpy as np

PACK = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns'
SWAP = {'reload_tactical': ('reloadTactical', 2.0), 'reload_empty': ('reloadEmpty', 2.5)}
LOAD = {'load_start': ('loadStart', 0.4), 'load_end': ('loadEnd', 0.4)}  # tesla loads its capacitors one by one
GUNS = {'chemthrower': SWAP, 'fireext': SWAP, 'm2': SWAP, 'tesla_cannon': LOAD}
DOWN, ROLL, PITCH = 0.02, 16.0, -5.0  # weapon: m, deg
HAND = (0.0, -0.3, 0.12)  # left hand off its grip, m: down toward the belt


def ease(t, a, b):
    x = np.clip((t - a) / (b - a), 0, 1)
    return x * x * (3 - 2 * x)


def quaternion(roll, pitch):
    r, p = math.radians(roll) / 2, math.radians(pitch) / 2
    return [math.sin(p) * math.cos(r), math.sin(p) * math.sin(r), math.cos(p) * math.sin(r), math.cos(p) * math.cos(r)]


def frames(gun):
    """Channel and contact nodes of the gun's own inspect clip (hand frames differ per gun), weapon first."""
    data = (PACK / f'assets/wfntm/models/motions/{gun}/inspect.glb').read_bytes()
    gltf = json.loads(data[20:20 + struct.unpack_from('<I', data, 12)[0]])
    nodes = [n for n in gltf['nodes'] if {'mineassaultMotionChannel', 'mineassaultMotionContact'} & set(n.get('extras', {}))]
    nodes.sort(key=lambda n: n['extras'].get('mineassaultMotionChannel') != 'weapon')
    have = {n['extras'].get('mineassaultMotionChannel') for n in nodes}
    nodes += [{'name': f'motion_{c}', 'extras': {'mineassaultMotionChannel': c}}
              for c in ('hand_right', 'hand_left') if c not in have]
    nodes[0] = {**nodes[0], 'children': list(range(1, len(nodes)))}
    return nodes, gltf['extras']


def clip(gun, name, seconds):
    keys = int(seconds * 30) + 1
    t = np.linspace(0, 1, keys)
    if name == 'loadStart':
        dip, hand = ease(t, 0, 1), ease(t, 0.3, 1)
    elif name == 'loadEnd':
        dip, hand = 1 - ease(t, 0, 1), 1 - ease(t, 0, 0.7)
    else:
        dip = ease(t, 0, 0.2) - ease(t, 0.8, 1)
        hand = ease(t, 0.15, 0.4) - ease(t, 0.55, 0.85)  # to the belt, then back with the fresh one
    tracks = [(t * seconds, 'SCALAR'), (np.outer(dip, (0, -DOWN, 0)), 'VEC3'),
              (np.array([quaternion(ROLL * w, PITCH * w) for w in dip]), 'VEC4'), (np.outer(hand, HAND), 'VEC3')]
    binary, views, accessors = b'', [], []
    for values, kind in tracks:
        data = np.asarray(values, '<f4').tobytes()
        views.append({'buffer': 0, 'byteOffset': len(binary), 'byteLength': len(data)})
        accessors.append({'bufferView': len(views) - 1, 'componentType': 5126, 'count': keys, 'type': kind})
        binary += data
    accessors[0].update(min=[0.0], max=[float(np.float32(seconds))])
    nodes, extras = frames(gun)
    left = next(i for i, n in enumerate(nodes) if n['extras'].get('mineassaultMotionChannel') == 'hand_left')
    channels = [(0, 'translation'), (0, 'rotation'), (left, 'translation')]
    for values in (np.zeros((3, 3)), np.tile((0, 0, 1.0), (3, 1))):  # the loader refuses a glTF with no mesh
        data = np.asarray(values, '<f4').tobytes()
        views.append({'buffer': 0, 'byteOffset': len(binary), 'byteLength': len(data)})
        accessors.append({'bufferView': len(views) - 1, 'componentType': 5126, 'count': 3, 'type': 'VEC3'})
        binary += data
    accessors[-2].update(min=[0.0] * 3, max=[0.0] * 3)
    nodes = nodes + [{'name': 'motion_asset_marker', 'mesh': 0, 'scale': [0, 0, 0]}]
    gltf = {'asset': {'version': '2.0', 'generator': 'wfntm tools/reload_dip.py'}, 'scene': 0,
            'scenes': [{'nodes': [0, len(nodes) - 1]}], 'nodes': nodes,
            'meshes': [{'primitives': [{'attributes': {'POSITION': len(accessors) - 2, 'NORMAL': len(accessors) - 1}}]}], 'extras': extras, 'buffers': [{'byteLength': len(binary)}],
            'bufferViews': views, 'accessors': accessors, 'animations': [{'name': name,
                'samplers': [{'input': 0, 'output': i + 1, 'interpolation': 'LINEAR'} for i in range(len(channels))],
                'channels': [{'sampler': i, 'target': {'node': n, 'path': p}} for i, (n, p) in enumerate(channels)]}]}
    text = json.dumps(gltf, separators=(',', ':')).encode()
    text += b' ' * (-len(text) % 4)
    return (struct.pack('<III', 0x46546C67, 2, 28 + len(text) + len(binary)) + struct.pack('<II', len(text), 0x4E4F534A)
            + text + struct.pack('<II', len(binary), 0x004E4942) + binary)


for gun, clips in GUNS.items():
    for stem, (action, seconds) in clips.items():
        model = PACK / f'assets/wfntm/models/motions/{gun}/{stem}.glb'
        model.write_bytes(clip(gun, action, seconds))
        (PACK / f'mineassault/wfntm/motions/{gun}/{stem}.json').write_text(json.dumps(
            {'family': f'wfntm:{gun}', 'action': action, 'model': f'wfntm:models/motions/{gun}/{stem}.glb',
             'clip': action, 'start': 0.0, 'end': seconds, 'speed': 1.0}, indent=2) + '\n')
    print(gun)
