#!/usr/bin/env python3
"""Check Henry finishes and the animated parts across regeneration."""
import json
import shutil
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT.parent / 'MineAssault/tools'))
from ntm_gun_pack import henry_skins
from sketchfab_prepare import Scene

pack = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
resources = ROOT.parent / 'NTM-Continuum/versions/1.21.1-neoforge/build/resources/main'
with tempfile.TemporaryDirectory() as work:
    target = Path(work) / 'pack'
    for name in ('CREDITS.md', 'assets/wfntm/lang/en_us.json', 'assets/wfntm/sounds.json',
                 *(str(p.relative_to(pack)) for p in pack.glob('assets/wfntm/textures/sketchfab/tier_*.png')),
                 'assets/wfntm/models/gun_henry.glb', 'assets/wfntm/textures/sketchfab/gun_henry_0.png',
                 'assets/wfntm/textures/sketchfab/henry_lincoln.png',
                 'assets/wfntm/textures/sketchfab/henry_counter.png', 'mineassault/wfntm/guns/gun_henry.json'):
        dest = target / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(pack / name, dest)
    for i in range(2):
        henry_skins(target, resources, Path(work) / f'build{i}')
    gun = json.loads((target / 'mineassault/wfntm/guns/gun_henry.json').read_text())
    scene = Scene(target / 'assets/wfntm/models/gun_henry.glb')
    for variant in ('lincoln', 'counter'):
        key = f'wfntm:henry_skin_{variant}'
        assert gun['slots']['skin']['accepts'].count(key) == 1
        assert all(n in gun['hide'] for n in gun['slots']['skin']['placement'][key]['show'])
        for part in ('hammer', 'charging handle'):
            node = next(n for n in scene.nodes if n.get('name') == part)
            assert any(scene.nodes[i].get('name') == f'{part}_{variant}' for i in node['children'])
print('Henry finish generation: OK')
