"""The guns' handling sounds: every take is there, none too loud, placing them twice changes nothing, no load is silent."""
import copy
import json
import re

import numpy as np

import gun_sounds as G
import sound_check as check

events = json.loads((G.PACK / 'assets/wfntm/sounds.json').read_text())
files = {f'wfntm:{f.relative_to(G.SOUNDS).with_suffix("")}' for f in (G.SOUNDS / 'foley').glob('*/*.ogg')}
listed = {name for event in (*G.TAKES, *G.SHOTS) for name in events[G.NAME + event]['sounds']}
assert files == listed, files ^ listed
for event, (want, *_, cuts) in G.TAKES.items():
    assert len(events[G.NAME + event]['sounds']) == len(cuts) > 1, event
    assert check.heard(f'wfntm:{G.NAME}{event}')[0] < want + 1, event

for event, (want, *_) in G.SHOTS.items():
    assert abs(check.heard(f'wfntm:{G.NAME}{event}')[0] - want) < 2, (event, check.heard(f'wfntm:{G.NAME}{event}'))
used = (G.LIST).read_text().splitlines()
assert used and not [f for f in used if re.search('eft|357/handling', f, re.I)], 'whose permission is not known'

for _, gun, d in check.guns([]):
    again = copy.deepcopy(d)
    G.place(gun, again)
    assert again == d, f'{gun}: run gun_sounds.py {gun}'
    for key, sound in d['sounds'].items():
        assert sound['event'].split(':')[1] in events or not sound['event'].startswith('wfntm:'), (gun, key)
    for action in check.clips(d):
        if action.startswith(('load', 'reload')) and (gun, action) != ('tesla_cannon', 'loadEnd'):  # 0.1 s, nothing moves
            assert any(k.startswith(f'{action}.') for k in d['sounds']), f'{gun} {action} is silent'
    for action in G.INSPECTS:  # a gun only turned about is silent
        moved = [s for k, s in d['sounds'].items() if k.startswith(f'{action}.') and check.FOLEY.search(s['event']) and s.get('volume', 1)]
        assert len(moved) == len(G.TOUCHED.get(gun, ())) * (action in check.clips(d)), (gun, action, moved)
    if 'internal' not in d['feed']:
        assert d['sounds']['magSeated']['volume'] == d['sounds']['magSeatedEmpty']['volume'] == 0, gun
    if gun in G.HENRY.split():  # the lever is heard at the bottom of its stroke and shut again
        moved = dict(zip(('leaves', 'far', 'home'), (at for at, _ in [(t, w) for t, w in G.stops(*check.clips(d)['cycle'][:2])['charging_handle'][0]])))
        heard = [s['delay'] + check.heard(s['event'])[1] for k, s in d['sounds'].items() if k.startswith('cycle.')]
        assert np.allclose(heard, [moved['far'], moved['home']], atol=0.02), (heard, moved)
print('ok')
