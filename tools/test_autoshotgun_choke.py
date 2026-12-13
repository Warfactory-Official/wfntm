#!/usr/bin/env python3
"""Check both compatible auto shotguns use the same fitted choke."""
import json
import shutil
import tempfile
from pathlib import Path

import numpy as np
from malib.rig import metres_per_unit
from ntm_gun_pack import shotgun_choke
from sketchfab_prepare import Scene

pack = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns'
guns = ['gun_autoshotgun_sexy', 'gun_autoshotgun_heretic']
with tempfile.TemporaryDirectory() as work:
    target = Path(work) / 'pack'
    names = ['CREDITS.md', 'assets/wfntm/lang/en_us.json']
    for gun in guns:
        names.extend((f'mineassault/wfntm/guns/{gun}.json', f'assets/wfntm/models/{gun}.glb'))
    for name in names:
        dest = target / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(pack / name, dest)
    before = [json.loads((target / f'mineassault/wfntm/guns/{g}.json').read_text()) for g in guns]
    sockets = []
    for gun, definition in zip(guns, before):
        scene = Scene(target / f'assets/wfntm/models/{gun}.glb')
        idx = next(i for i, n in enumerate(scene.nodes) if n.get('extras', {}).get('mineassaultInterface') == 'barrel')
        sockets.append(scene.world[idx][:3, 3] * metres_per_unit(definition))
    assert np.allclose(sockets[0], sockets[1])
    shotgun_choke(target, Path(work) / 'build', guns, 'autoshotgun_choke', 'Auto shotgun choke', 0.027)
    for gun, original in zip(guns, before):
        definition = json.loads((target / f'mineassault/wfntm/guns/{gun}.json').read_text())
        assert definition['feed'] == original['feed']
        assert 'wfntm:autoshotgun_choke' in definition['slots']['barrel']['accepts']
    choke = json.loads((target / 'mineassault/wfntm/attachments/autoshotgun_choke.json').read_text())
    assert choke['modifiers']['pattern']['multiplier'] == 0.5
    scene = Scene(target / 'assets/wfntm/models/autoshotgun_choke.glb')
    muzzle = next(i for i, n in enumerate(scene.nodes) if n.get('extras', {}).get('mineassaultRole') == 'muzzle')
    assert abs(scene.world[muzzle][2, 3] + 0.034) < 1e-6
print('Auto shotgun choke checks passed')
