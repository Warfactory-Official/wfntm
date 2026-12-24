#!/usr/bin/env python3
"""MineAssault plays an internal-feed load as loadStart/loadLoop/loadEnd, never reloadTactical/reloadEmpty. NTM guns that
load everything at once (perRound false) only got reload* clips, so their ammo arrived with no animation: give each a
loadStart that plays its reloadEmpty, with the same sounds. Idempotent; rerun after ntm_gun_pack.py.
"""
import json
from pathlib import Path

PACK = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns/mineassault/wfntm'

for path in sorted(PACK.glob('guns/*.json')):
    gun = json.loads(path.read_text())
    internal = gun.get('feed', {}).get('internal')
    if not internal or internal.get('perRound', True):
        continue
    namespace, family = gun['animationFamily'].split(':')
    motions = PACK / 'motions' / family
    clip = motions / 'reload_empty.json'
    if namespace != 'wfntm' or not clip.exists():
        continue
    start = motions / 'load_start.json'
    if not start.exists():
        start.write_text(json.dumps({**json.loads(clip.read_text()), 'action': 'loadStart'}, indent=2) + '\n')
    sounds = gun['sounds']
    for key in [k for k in sounds if k.startswith('reloadEmpty.')]:
        sounds.setdefault(key.replace('reloadEmpty', 'loadStart'), sounds[key])
    path.write_text(json.dumps(gun, indent=2) + '\n')
    print(path.stem, family)
