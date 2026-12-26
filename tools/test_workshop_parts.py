#!/usr/bin/env python3
"""Check the saws, stock removal, fire-rate drives, material tiers, stacked magazines and variant stats, built twice into a copy."""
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
from malib.picatinny import height_map
from ntm_gun_pack import (DRIVE_FACE, DRIVES, MATERIALS, MUZZLES, RAIL_PARTS, RAILS, STACKED, TIER_PARTS, TIERS, VARIANTS,
                          workshop_parts)
from sketchfab_prepare import Scene
from tier_looks import LOOKS

RESOURCES = ROOT.parent / 'NTM-Continuum/versions/1.21.1-neoforge/build/resources/main'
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
        workshop_parts(target, Path(work) / f'build{i}', guns, RESOURCES)
        state = {p.relative_to(target): p.read_bytes() for p in target.rglob('*') if p.is_file() and p.name != 'CREDITS.md'}
        assert first in (None, state), 'second run changed the pack'
        first = state
    gun = {g: json.loads((target / data / f'guns/{g}.json').read_text()) for g in guns}
    lang = json.loads((target / 'assets/wfntm/lang/en_us.json').read_text())

    for g in guns:  # no tiny copy of the gun beside the skinned one
        path = target / models / f'{g}.glb'
        for n in Scene(path).nodes if path.exists() else ():
            assert n.get('name') != 'ma_mount_socket_skin' or max(n['scale']) <= .01, g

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

    assert {t['material'] for t in TIERS.values()} == set(MATERIALS)
    for material in MATERIALS:
        for slot, (_, modifiers) in TIER_PARTS.items():
            part = json.loads((target / data / f'attachments/{material}_{slot}.json').read_text())
            assert part['modifiers'] == modifiers and f'item.wfntm.{material}_{slot}' in lang
    for g, tier in TIERS.items():
        scene, parts = gather(target / models / f'{g}.glb')
        unit = metres_per_unit(gun[g])
        world = {n.get('extras', {}).get('mineassaultInterface'): scene.world[i] for i, n in enumerate(scene.nodes)
                 if n.get('extras', {}).get('mineassaultRole') == 'mount_socket'}
        centres = []
        for slot in TIER_PARTS:
            assert (slot in tier) == (slot in gun[g]['slots']), (g, slot)
            if slot not in tier:
                assert 'fluid' in gun[g]['feed'], g
                continue
            assert gun[g]['slots'][slot]['accepts'] == [f"wfntm:{tier['material']}_{slot}"], g
            at = world[slot]
            if g in LOOKS:
                # its own pieces, drawn only with the part on, and the flat picture shrunk inside the first of them
                shown = gun[g]['slots'][slot]['placement'][f"wfntm:{tier['material']}_{slot}"]['show']
                pieces = [q for q in parts if q.path.split(' / ')[-1] in shown]
                assert len({q.path for q in pieces}) == len(shown) and set(shown) <= set(gun[g]['hide']), (g, slot)
                first = np.concatenate([q.p for q in pieces if q.path.endswith(' / ' + shown[0])])
                assert (first.min(0) <= at[:3, 3]).all() and (at[:3, 3] <= first.max(0)).all(), (g, slot)
                assert np.linalg.norm(at[:3, 0]) < .02, (g, slot)
                if slot == 'damage':
                    # the receiver only, nothing out on the barrel
                    z = np.concatenate([q.p[:, 2] for q in pieces]) * unit * 1000
                    ends = [box[:2] for _, box, _ in LOOKS[g]['receiver']]
                    assert z.min() > min(e[0] for e in ends) - 6 and z.max() < max(e[1] for e in ends) + 6, (g, z.min(), z.max())
                continue
            side = np.sign(tier[slot][0])
            assert np.allclose(at[:3, 3], tier[slot], atol=1e-3) and np.allclose(at[:3, 0], [side, 0, 0]), (g, slot)
            # the plate stands on the gun: some of its surface within the plate's sunk base, none far above it
            near = np.concatenate([q.p[np.asarray(q.tri).reshape(-1, 3)] for q in parts])
            lo, hi = near.min(1), near.max(1)
            over = (np.abs((lo + hi)[:, 1:] / 2 - at[1:3, 3]) <= (hi - lo)[:, 1:] / 2).all(1)
            outer = (hi if side > 0 else -lo)[over, 0].max()
            assert -.009 < (outer - side * at[0, 3]) * unit < .004, (g, slot, (outer - side * at[0, 3]) * unit)
            centres.append((side, at[:3, 3] * unit))
        if len(centres) == 2 and centres[0][0] == centres[1][0]:
            gap = np.abs(centres[0][1] - centres[1][1])
            assert gap[2] >= .028 or gap[1] >= .016, (g, gap)

    for g, fits in RAILS.items():
        scene, parts = gather(target / models / f'{g}.glb')
        unit = metres_per_unit(gun[g]) * 1000
        shown = [q for q in parts if not set(q.path.split(' / ')) & set(gun[g]['hide'])]
        surface = np.concatenate([q.p[np.asarray(q.tri).reshape(-1, 3)] for q in shown]) * unit
        for key, (y, z) in fits.items():
            assert gun[g]['slots'][key]['accepts'] == [f'wfntm:{key}'] and f'item.wfntm.{key}' in lang
            up, half = (1 if key == 'top_rail' else -1), RAIL_PARTS[key][1] / 2
            heights, zs, xs = height_map(surface, 'top' if up > 0 else 'bottom')
            under = heights[np.abs(zs - z) < half][:, np.abs(xs) < 6].max(1)
            # it lies on the gun: touching at its highest spot, nothing reaching the 1913 grooves
            assert -3 < under.max() - y * up < 6, (g, key, under.max(), y)
            assert (np.median(under) - y * up) > -3, (g, key, 'floats', np.median(under), y)
    for g, (end, device, own, accepted) in MUZZLES.items():
        scene, parts = gather(target / models / f'{g}.glb')
        unit = metres_per_unit(gun[g]) * 1000
        slot = gun[g]['slots']['barrel']
        assert slot['hide'] == [device] and {f'ma_attachments:{a}' for a in accepted} <= set(slot['accepts'])
        socket = next(scene.world[i][2, 3] for i, n in enumerate(scene.nodes)
                      if n.get('extras', {}).get('mineassaultInterface') == 'barrel') * unit
        barrel = min(q.p[:, 2].min() for q in parts if device not in q.path.split(' / ')
                     and not set(q.path.split(' / ')) & set(gun[g]['hide'])) * unit
        assert abs(socket - barrel) < 1, (g, socket, barrel)
        # its own suppressor still covers the barrel's end
        can, body = gather(target / models / f'{own}.glb')
        z = np.concatenate([q.p[:, 2] for q in body]) * 1000 - frames(can)['mount'][2] * 1000
        assert abs(z.max()) < 1 and z.min() < -100, (own, z.min(), z.max())
    for key, (_, length, slots) in RAIL_PARTS.items():
        part = json.loads((target / data / f'attachments/{key}.json').read_text())
        assert set(part['slots']) == set(slots) and all(s['rail'] == 'top' for s in part['slots'].values())
        role = frames(Scene(target / models / f'{key}.glb'))
        assert np.allclose(role['rail_start'][2] - role['rail_end'][2], length / 1000), key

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
