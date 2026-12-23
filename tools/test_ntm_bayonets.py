#!/usr/bin/env python3
"""Check bayonet models, alt-fire wiring and regeneration."""
import json
import shutil
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT.parent / 'MineAssault/tools'))
from ntm_gun_pack import ntm_bayonet
from sketchfab_prepare import Scene

pack = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
resources = ROOT.parent / 'NTM-Continuum/versions/1.21.1-neoforge/build/resources/main'
guns = [('gun_mas36', 'mas36', 'mas36.png', 'MAS-36 bayonet'),
        ('gun_carbine', 'carbine', 'carbine_bayonet.png', 'Carbine bayonet')]
with tempfile.TemporaryDirectory() as work:
    target = Path(work) / 'pack'
    names = ['CREDITS.md', 'assets/wfntm/lang/en_us.json', 'assets/wfntm/sounds.json']
    names += [f'{directory}/{gun}{suffix}' for gun, _, _, _ in guns for directory, suffix in
              [('assets/wfntm/models', '.glb'), ('mineassault/wfntm/guns', '.json')]]
    names += [f'assets/wfntm/textures/sketchfab/{gun}_0.png' for gun, _, _, _ in guns]
    names += [f'assets/wfntm/models/motions/{gun.removeprefix("gun_")}/inspect.glb' for gun, _, _, _ in guns]
    for name in names:
        dest = target / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(pack / name, dest)
    for gun, obj, texture, title in guns:
        for i in range(2):
            ntm_bayonet(target, resources, Path(work) / f'{gun}_{i}', gun, obj, texture, title)
        key = gun.removeprefix('gun_') + '_bayonet'
        definition = json.loads((target / f'mineassault/wfntm/guns/{gun}.json').read_text())
        assert definition['slots']['barrel']['accepts'].count('wfntm:' + key) == 1
        assert definition['altFire']['feature'] == 'wfntm:bayonet'
        model = Scene(target / f'assets/wfntm/models/{key}.glb')
        assert not any(n.get('extras', {}).get('mineassaultRole') == 'muzzle' for n in model.nodes)
        motion = Scene(target / f'assets/wfntm/models/motions/{obj}/stab.glb')
        clip = motion.doc['animations'][0]
        assert clip['name'] == 'stab'
        channel = next(c for c in clip['channels'] if c['target']['path'] == 'translation'
                       and motion.nodes[c['target']['node']]['name'] == 'motion_weapon')
        sampler = clip['samplers'][channel['sampler']]
        times = motion.floats(sampler['input']).reshape(-1)
        values = motion.floats(sampler['output'])
        assert abs(times[-1] - 1.5) < 1e-6 and values[15][2] < values[0][2]
        assert abs(values[-1][2] - values[0][2]) < 1e-6
print('NTM bayonet generation: OK')
