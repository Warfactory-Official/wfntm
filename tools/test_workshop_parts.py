#!/usr/bin/env python3
"""Check the saws, stock removal, fire-rate drives, stacked magazines and variant stats, built twice into a copy."""
import json
import shutil
import sys
import tempfile
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT.parent / 'MineAssault/tools'))
from malib.rig import metres_per_unit
from malib.sketchfab_attachments import gather
from ntm_gun_pack import DRIVE_FACE, DRIVES, STACKED, VARIANTS, workshop_parts
from sketchfab_prepare import Scene

pack = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
data, models = 'mineassault/wfntm', 'assets/wfntm/models'


def frames(scene):
    return {n['extras']['mineassaultRole']: scene.world[i][:3, 3] for i, n in enumerate(scene.nodes)
            if n.get('extras', {}).get('mineassaultRole')}


with tempfile.TemporaryDirectory() as work:
    target = Path(work) / 'pack'
    shutil.copytree(pack, target)
    guns = {p.stem for p in (target / data / 'guns').glob('*.json')}
    first = None
    for i in range(2):
        workshop_parts(target, Path(work) / f'build{i}', guns)
        state = {p.relative_to(target): p.read_bytes() for p in target.rglob('*') if p.is_file() and p.name != 'CREDITS.md'}
        assert first in (None, state), 'second run changed the pack'
        first = state
    gun = {g: json.loads((target / data / f'guns/{g}.json').read_text()) for g in guns}
    lang = json.loads((target / 'assets/wfntm/lang/en_us.json').read_text())

    for g, (damage, _, _) in VARIANTS.items():
        assert abs(gun[g]['ballistics']['damageFactor'] - damage) < 1e-3, g
        assert gun[g]['spread']['stand'] >= gun[g]['spread']['ads'], g

    for g, key in (('gun_maresleg', 'maresleg_sawn_off'), ('gun_double_barrel', 'double_barrel_sawn_off')):
        slot = gun[g]['slots']['barrel']
        assert slot['accepts'].count(f'wfntm:{key}') == 1
        scene, parts = gather(target / models / f'{g}.glb')
        names = {n.get('name') for n in scene.nodes}
        assert set(slot['placement'][f'wfntm:{key}']['hide']) <= names, key
        part = frames(Scene(target / models / f'{key}.glb'))
        host = frames(scene)
        mount = next(scene.world[i][2, 3] for i, n in enumerate(scene.nodes)
                     if n.get('extras', {}).get('mineassaultInterface') == 'barrel')
        muzzle = mount + (part['muzzle'][2] - part['mount'][2]) / metres_per_unit(gun[g])
        # the short muzzle sits well behind the long one, at the front of what stays drawn
        assert muzzle - host['muzzle'][2] > 3, (key, muzzle, host['muzzle'])
        left = [q for q in parts if q.path.split(' / ')[-1] not in slot['placement'][f'wfntm:{key}']['hide']]
        assert min(q.p[:, 2].min() for q in left) > muzzle - .1, key

    assert gun['gun_g3_zebra']['slots']['stock']['accepts'] == ['wfntm:g3_stock_removal']
    for key, (_, fits, modifiers, _) in DRIVES.items():
        part = json.loads((target / data / f'attachments/{key}.json').read_text())
        assert part['modifiers'] == modifiers and f'item.wfntm.{key}' in lang
        assert set(frames(Scene(target / models / f'{key}.glb'))) >= {'mount'}
        for g in fits:
            assert gun[g]['slots']['drive']['accepts'].count(f'wfntm:{key}') == 1
            scene = Scene(target / models / f'{g}.glb')
            at = [scene.world[i][:3, 3] for i, n in enumerate(scene.nodes)
                  if n.get('extras', {}).get('mineassaultInterface') == 'drive']
            assert len(at) == 1 and np.allclose(at[0], DRIVE_FACE[g]), g

    for g, (name, rounds) in STACKED.items():
        more = rounds * 3 // 2
        mag = json.loads((target / data / f'magazines/mag/{name}_{more}.json').read_text())
        assert mag['capacity'] == more and f'wfntm:mag/{name}_{more}' in gun[g]['feed']['magazine']['accepts']
        assert f'({more})' in lang[f'item.wfntm.mag.{name}_{more}']
        size = []
        for n in (rounds, more):
            _, parts = gather(target / models / f'mag_{name}_{n}.glb')
            y = np.concatenate([q.p[:, 1] for q in parts if 'mag_magazine' in q.path])
            size.append((np.ptp(y), y.max()))
        assert abs(size[1][0] / size[0][0] - more / rounds) < .01 and abs(size[1][1] - size[0][1]) < 1e-4, (name, size)
print('Workshop parts: OK')
