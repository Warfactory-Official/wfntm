#!/usr/bin/env python3
"""A gun that draws every round it holds in its own barrel must be `open`: a closed one moves a round to a chamber nobody draws."""
import json
from pathlib import Path

GUNS = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns/mineassault/wfntm/guns'
bad = []
for path in sorted(GUNS.glob('*.json')):
    gun = json.loads(path.read_text())
    internal, nodes = gun.get('feed', {}).get('internal'), gun.get('roundNodes', {})
    if internal and len(nodes) > 1 and len(nodes) == internal['capacity'] and gun['action'] != 'open':
        bad.append(path.stem)
assert not bad, f'one barrel looks empty when loaded: {bad}'
print('Rounds drawn in their barrels: OK')
