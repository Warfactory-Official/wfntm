#!/usr/bin/env python3
"""Do the hands leave the screen while sprint starts / stops? (harness gun_trace: palm NDC per drawn frame)

    sprint_trace.py [gun ...]     prints, per gun, the lowest palm y reached during the sprint blend and how many frames were below -1
"""
import json, sys, time
sys.path.insert(0, str(__import__('pathlib').Path(__file__).parent))
import anim_capture as ac, anim_test as t


def run(gun):
    t.equip(gun, [])
    t.command('tp @s ~ ~ ~ 0 0', 0.5); time.sleep(1.2)
    t.state(reset=True)
    ac.key(t.INSTANCE, 'key.sprint', 'down'); ac.key(t.INSTANCE, 'key.forward', 'down'); time.sleep(1.0)
    ac.key(t.INSTANCE, 'key.sprint', 'up'); ac.key(t.INSTANCE, 'key.forward', 'up'); time.sleep(0.5)
    raw = t.call('gun_trace', {})
    rows = json.loads(raw[raw.find('['):raw.rfind(']')+1].replace('\\"', '"'))
    rows = [r for r in rows if 0.001 < r[1] < 0.999] or rows
    out = [r for r in rows if min(r[4], r[7]) < -1 or r[5] <= 0 or r[8] <= 0]
    return {'frames': len(rows), 'out': len(out), 'minY': round(min(min(r[4], r[7]) for r in rows), 2)}


if __name__ == '__main__':
    for g in sys.argv[1:]:
        print(f'{g:24}', run(g), flush=True)
