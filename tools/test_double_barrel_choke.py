#!/usr/bin/env python3
"""Check that both chokes stay attached to the moving break-action barrel."""
import json
import shutil
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT.parent / 'MineAssault/tools'))
from ntm_gun_pack import double_barrel_choke
from sketchfab_prepare import Scene

pack = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
with tempfile.TemporaryDirectory() as work:
    target = Path(work) / 'pack'
    for name in ('CREDITS.md', 'assets/wfntm/lang/en_us.json', 'assets/wfntm/sounds.json',
                 'assets/wfntm/models/gun_double_barrel.glb', 'assets/wfntm/textures/sketchfab/gun_double_barrel_0.png',
                 'assets/wfntm/textures/sketchfab/double_barrel_sacred_dragon.png',
                 'mineassault/wfntm/guns/gun_double_barrel.json'):
        dest = target / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(pack / name, dest)
    for i in range(2):
        double_barrel_choke(target, Path(work) / f'build{i}')
    gun = json.loads((target / 'mineassault/wfntm/guns/gun_double_barrel.json').read_text())
    assert gun['slots']['barrel']['accepts'].count('wfntm:double_barrel_choke') == 1
    scene = Scene(target / 'assets/wfntm/models/gun_double_barrel.glb')
    chamber = next(n for n in scene.nodes if n.get('name') == 'chamber')
    assert any(scene.nodes[i].get('extras', {}).get('mineassaultInterface') == 'barrel'
               for i in chamber['children'])
    item = json.loads((target / 'mineassault/wfntm/attachments/double_barrel_choke.json').read_text())
    assert item['modifiers']['pattern']['multiplier'] == 0.5
print('Double-barrel choke generation: OK')
