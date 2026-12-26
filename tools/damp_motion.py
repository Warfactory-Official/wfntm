#!/usr/bin/env python3
"""Tone down NTM's weapon motion where it puts the gun in the camera (reloads: Sexy / Heretic lift 11 cm, bolter 46 cm) or
stands it upright (sprint: am180 58 deg, mas36 39 deg; others about 26). Scales the weapon track toward rest in place.
Run once after ntm_gun_pack.py (not idempotent); name `gun:clip` to damp only those."""
import json
import struct
import sys
from pathlib import Path

import numpy as np

MOTIONS = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns/assets/wfntm/models/motions'
RELOAD = ('reload_empty', 'reload_tactical', 'load_start')
KEEP = {  # (gun, clips): share of NTM's lift and tilt kept
    ('autoshotgun_sexy', RELOAD): 0.6, ('autoshotgun_heretic', RELOAD): 0.6, ('bolter', RELOAD): 0.35,
    ('am180', ('sprint',)): 0.45, ('mas36', ('sprint',)): 0.3,
    # borrowed runs that dropped the whole gun off screen
    **{(g, ('sprint',)): 0.5 for g in ('g3_zebra', 'hangman', 'henry', 'henry_counter', 'henry_lincoln', 'fireext')},
    **{(g, ('sprint',)): 0.6 for g in ('maresleg', 'liberator', 'autoshotgun', 'autoshotgun_shredder',
                                       'autoshotgun_sexy')},
    ('chemthrower', ('sprint',)): 0.3,  # held by the back end, a wide turn took it out of view
    ('maresleg', ('inspect',)): 0.5,  # its 95 degree swing at the grip took the gun out of view
}


def damp(path, keep):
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
            if kind == 'rotation':  # nlerp from identity: close enough under 60 degrees
                unit = np.where(values[:, 3:] < 0, -values, values) * keep + np.array([0, 0, 0, 1 - keep])
                values[:] = unit / np.linalg.norm(unit, axis=1, keepdims=True)
            else:
                values *= keep
    path.write_bytes(data)


for (gun, clips), keep in KEEP.items():
    for clip in clips:
        if sys.argv[1:] and f'{gun}:{clip}' not in sys.argv[1:]:
            continue
        if (MOTIONS / gun / f'{clip}.glb').exists():
            damp(MOTIONS / gun / f'{clip}.glb', keep)
            print(gun, clip)
