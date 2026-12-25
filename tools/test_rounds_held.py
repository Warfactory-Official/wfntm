#!/usr/bin/env python3
"""No gun holds a shot too many. A closed or manual action keeps one round in a chamber besides its feed: right for a
pump, lever, bolt or self-loading gun, wrong for the rest, and that round is not drawn in a barrel of its own either."""
import json
from pathlib import Path

GUNS = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns/mineassault/wfntm/guns'
CHAMBER = {'henry', 'henry_counter', 'henry_lincoln', 'maresleg', 'maresleg_broken', 'mas36', 'congolake', 'spas12'}  # internal feed
OPEN_BOLT = {'uzi', 'am180', 'greasegun', 'mk108', 'minigun', 'minigun_hell',
             'autoshotgun', 'autoshotgun_heretic', 'autoshotgun_sexy', 'autoshotgun_shredder', 'bolter'}

bad = []
for path in sorted(GUNS.glob('*.json')):
    gun, name = json.loads(path.read_text()), path.stem.removeprefix('gun_')
    if gun['action'] != 'open' and ('internal' in gun['feed'] and name not in CHAMBER or name in OPEN_BOLT):
        bad.append(name)
assert not bad, f'hold a shot too many: {bad}'
print('Rounds held: OK')
