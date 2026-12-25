#!/usr/bin/env python3
"""Check the AMAT suppressor mounts and uses its NTM report."""
import json
import shutil
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT.parent / 'MineAssault' / 'tools'))
from malib.sketchfab_attachments import gather, points
from ntm_gun_pack import amat_suppressor, amat_skins
from sketchfab_prepare import Scene

pack = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
with tempfile.TemporaryDirectory() as work:
    target = Path(work) / 'pack'
    for name in ('CREDITS.md', 'assets/wfntm/lang/en_us.json', 'assets/wfntm/sounds.json',
                 *(str(p.relative_to(pack)) for p in pack.glob('assets/wfntm/textures/sketchfab/tier_*.png')),
                 'assets/wfntm/models/gun_amat.glb', 'assets/wfntm/textures/sketchfab/gun_amat_0.png',
                 'mineassault/wfntm/guns/gun_amat.json'):
        dest = target / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(pack / name, dest)
    amat_suppressor(target, Path(work) / 'build', pack / 'assets/wfntm/models/gun_amat_penance.glb')
    amat_skins(target, ROOT.parent / 'NTM-Continuum/versions/1.21.1-neoforge/build/resources/main',
               Path(work) / 'skins')
    gun = json.loads((target / 'mineassault/wfntm/guns/gun_amat.json').read_text())
    assert gun['slots']['barrel']['placement']['wfntm:amat_suppressor']['hide'] == ['muzzlebrake_assembly']
    scene = Scene(target / 'assets/wfntm/models/gun_amat.glb')
    for variant in ('subtlety', 'penance'):
        place = gun['slots']['skin']['placement'][f'wfntm:amat_skin_{variant}']
        assert place['show'] == [f'gun_{variant}', f'bolt_{variant}', f'muzzlebrake_{variant}']
        assert all(part in gun['hide'] for part in place['show'])
        for parent_name, child_name in (('ma_bolt', f'bolt_{variant}'),
                                        ('muzzlebrake_assembly', f'muzzlebrake_{variant}')):
            parent = next(n for n in scene.nodes if n.get('name') == parent_name)
            assert child_name in [scene.nodes[i].get('name') for i in parent['children']]
        item = json.loads((target / f'mineassault/wfntm/attachments/amat_skin_{variant}.json').read_text())
        assert not item.get('modifiers')
    assert gun['sounds']['fireSuppressed']['event'] == 'wfntm:ntm.weapon.silencer_shoot'
    sounds = json.loads((target / 'assets/wfntm/sounds.json').read_text())
    assert sounds['ntm.weapon.silencer_shoot']['sounds'][0]['name'] == 'hbm:weapon.silencer_shoot'
    model = target / 'assets/wfntm/models/amat_suppressor.glb'
    _, parts = gather(model)
    assert len(points(parts)) > 0
    data = json.loads((target / 'mineassault/wfntm/attachments/amat_suppressor.json').read_text())
    assert data['suppressor'] and data['hideFlash']
print('AMAT suppressor generation: OK')
