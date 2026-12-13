#!/usr/bin/env python3
"""Check Tau's charge rotor rig, playback and generator idempotence."""
import json
import shutil
import tempfile
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT.parent / 'MineAssault' / 'tools'))
from glb_format import chunks
from ntm_gun_pack import tau_spin

pack = ROOT / 'src/main/resources/mineassault_packs/wfntm_guns'
with tempfile.TemporaryDirectory() as work:
    target = Path(work)
    model = 'assets/wfntm/models/gun_tau.glb'
    definition = 'mineassault/wfntm/guns/gun_tau.json'
    for name in (model, definition):
        dest = target / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(pack / name, dest)
    tau_spin(target)
    tau_spin(target)
    gun = json.loads((target / definition).read_text())
    layer = gun['layers']['tau_rotor']
    assert layer['activation'] == 'alt_trigger_held'
    assert layer['enter']['end'] == 3 and layer['loop']['end'] == 0.25
    doc = json.loads(chunks(target / model)[0][1])
    pivot = next(i for i, n in enumerate(doc['nodes']) if n.get('name') == 'tau_rotor_pivot')
    assert doc['nodes'][pivot]['translation'] == [0, -0.25, 0]
    assert doc['nodes'][doc['nodes'][pivot]['children'][0]]['name'] == 'rotor'
    clips = [a for a in doc['animations'] if a['name'] in ('tau_spin_up', 'tau_spin_loop')]
    assert len(clips) == 2 and all(a['channels'][0]['target']['node'] == pivot for a in clips)
print('Tau rotor generation checks passed')
