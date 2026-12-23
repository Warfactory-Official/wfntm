#!/usr/bin/env python3
"""Keep the gun low while the Sexy / Heretic autoshotguns reload: NTM's clip lifts it 11 cm, up into the camera.
Scales the weapon track of their load clips toward rest in place. Run once after ntm_gun_pack.py (not idempotent)."""
import json
import struct
from pathlib import Path

import numpy as np

MOTIONS = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns/assets/wfntm/models/motions'
LIFT = 0.6  # share of NTM's lift and tilt kept
CLIPS = ('reload_empty', 'reload_tactical', 'load_start')


def damp(path):
    data = bytearray(path.read_bytes())
    length = struct.unpack_from('<I', data, 12)[0]
    gltf, start = json.loads(data[20:20 + length]), 28 + length
    for animation in gltf['animations']:
        for channel in animation['channels']:
            kind = channel['target']['path']
            if gltf['nodes'][channel['target']['node']]['name'] != 'motion_weapon' or kind == 'scale':
                continue
            accessor = gltf['accessors'][animation['samplers'][channel['sampler']]['output']]
            view = gltf['bufferViews'][accessor['bufferView']]
            assert accessor['componentType'] == 5126 and 'byteStride' not in view
            width = 4 if kind == 'rotation' else 3
            values = np.frombuffer(data, '<f4', accessor['count'] * width,
                                   start + view.get('byteOffset', 0) + accessor.get('byteOffset', 0)).reshape(-1, width)
            if kind == 'rotation':  # nlerp from identity: fine for the clip's 18 degrees
                unit = np.where(values[:, 3:] < 0, -values, values) * LIFT + np.array([0, 0, 0, 1 - LIFT])
                values[:] = unit / np.linalg.norm(unit, axis=1, keepdims=True)
            else:
                values *= LIFT
    path.write_bytes(data)


for gun in ('autoshotgun_sexy', 'autoshotgun_heretic'):
    for clip in CLIPS:
        if (MOTIONS / gun / f'{clip}.glb').exists():
            damp(MOTIONS / gun / f'{clip}.glb')
            print(gun, clip)
