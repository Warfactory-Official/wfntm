#!/usr/bin/env python3
"""Draws (takedown = the same clip reversed) and inspects for the guns `hand_load.py` does not build.
Rerun after ntm_gun_pack.py, flare_load.py or revolver_break.py.

    python3 tools/own_looks.py gun ...
"""
import json
import shutil
import sys
import tempfile
from pathlib import Path

import numpy as np

from hand_load import FOLEY, PACK, Gltf, Look, drawn, keyed, quaternion_matrix
from malib import preview

MODELS, MOTIONS = PACK / 'assets/wfntm/models', PACK / 'mineassault/wfntm/motions'
TWO_HANDED = [[0.09, 'pouch']]
INSPECTS = ('inspect', 'inspect_empty', 'inspect_unloaded', 'inspect_unloaded_empty')
# gun -> its family's folder, clip whose contacts are the hands at rest, looks; guns of one family share the clips
LOOKS = {
    'flaregun': ('flaregun_break', 'ma_motions_gl/motions/break/load_start', {'draw': drawn(0.55)}),
    'light_revolver': ('break_pistol', 'motions/break_pistol/load_start', {'draw': drawn(0.55)}),
    'amat': ('ma_motions_awp/awp', 'ma_motions_awp/motions/awp/draw', {'draw': drawn(0.8, TWO_HANDED)}),
    'n_i_4_n_i': ('n_i_4_n_i', 'motions/n_i_4_n_i/inspect', {'draw': drawn(0.55)}),
    'hangman': ('hangman', 'motions/hangman/inspect', {'draw': drawn(0.6, TWO_HANDED)}),
}
SPEC = {'seat': [0, 0, 0], 'opening': [0, 0, 0], 'poses': [], 'end': 1, 'reach': 0.03, 'bow': 0.05}


def build(gun):
    folder, resting, looks = LOOKS[gun]
    family, out = f'wfntm:{folder}', MODELS / f'motions/{folder}'
    gun_def = PACK / f'mineassault/wfntm/guns/gun_{gun}.json'
    config = {'gun': {'model': str(MODELS / f'gun_{gun}.glb'), 'def': str(gun_def)}}
    donor = Gltf(MODELS / f'{resting}.glb')
    hold = {s: donor.nodes[donor.slot(f'contact_grip_{s}')].get('rotation', [0, 0, 0, 1]) for s in ('right', 'left')}
    k = keyed.Keyed({'keyed': config})
    stance = 'pistol' if preview.pistol_hold(Path(config['gun']['model']), json.loads(gun_def.read_text())) else None
    points, orients, clips, parts = {}, {}, {'idle': {'end': 0.1}}, {}
    for name, look in looks.items():
        one = Look(SPEC, look, k, {s: quaternion_matrix(q)[:3, :3] for s, q in hold.items()}, stance)
        assert np.allclose(one.weapon(look['end']), 0, atol=1e-3)
        clips[name], moving = one.clip(0, look['end'], points, orients, False)
        parts.update(moving)
        loose = one.loose_arms()
        print(gun, name, look['end'], f'ARM END ON SCREEN {loose}' if loose else '')
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        keyed.build({
            'motion': {'pack': str(tmp), 'family': family}, 'realLengthM': 1.0,
            'source': {'model': str(tmp / 'source.glb'), 'def': str(tmp / 'source.json'), 'forward': '-Z', 'up': '+Y',
                       'weapon': 'weapon', 'reference': {'clip': 'idle', 'time': 0.0},
                       'hands': {'hand_right': 'arm_right', 'hand_left': 'arm_left'},
                       'contacts': {f'grip_{s}': {'hand': f'hand_{s}'} for s in ('right', 'left')}, 'parts': {c: c for c in parts}},
            'actions': {name: [{'clip': name, 'start': 0.0, 'end': look['end']}] for name, look in looks.items()},
            'keyed': {**config, 'hold': hold, 'parts': parts, 'points': points, 'orient': orients, 'clips': clips}})
        out.mkdir(parents=True, exist_ok=True)
        for name in looks:
            shutil.copy(next(tmp.rglob(f'{name}.glb')), out / f'{name}.glb')
    d = json.loads(gun_def.read_text())
    for name, look in looks.items():
        for file in ('draw', 'takedown') if name == 'draw' else INSPECTS:
            target = MOTIONS / folder / f'{file}.json'
            if not target.exists():
                continue
            action = json.loads(target.read_text())['action']
            target.write_text(json.dumps({
                'family': family, 'action': action, 'model': f'wfntm:models/motions/{folder}/{name}.glb', 'clip': name,
                'start': 0.0, 'end': look['end'], 'speed': 1.0, **({'reverse': True} if file == 'takedown' else {})}, indent=2) + '\n')
            if look['sounds']:
                d['sounds'] = {key: v for key, v in d['sounds'].items() if not key.startswith(f'{action}.')}
                d['sounds'].update({f'{action}.0.{i}': {'event': f'wfntm:{event}', 'range': 16, 'delay': at}
                                    for i, (event, at) in enumerate(look['sounds'])})
    if any(look['sounds'] for look in looks.values()):
        gun_def.write_text(json.dumps(d, indent=2) + '\n')


if __name__ == '__main__':
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    for name in sys.argv[1:]:
        build(name)
