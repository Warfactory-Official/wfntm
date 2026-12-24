#!/usr/bin/env python3
"""Per-gun animation and reload test in the harness game (MineAssault `gun_state` tool).

For every gun (or the ones named), in a loaded stage world:

  reload   each accepted ammunition item on its own: give the gun empty + only that ammo, press reload, and check that
           (a) the feed gained rounds / a cell, (b) a clip was seen playing (busy), (c) it finished. FAIL names which.
  hands    with the gun loaded, run idle / ADS / sprint / fire / reload / inspect / mag check / alt fire / draw at
           five view angles (level, straight down, straight up, left, right) and read where the grip anchors land
           on screen. A hand outside the view (NDC beyond +-1) or more than --slack past its own idle box = FAIL.
  shots    --shots: a screenshot per step and angle under OUT/<gun>/ for looking at.

    python3 tools/anim_test.py [gun ...] [--out DIR] [--only reload|hands] [--angles level,down] [--shots]

Needs the harness up ("WFLib Continuum Test", workspace 15) with a stage world open. It replaces the player's inventory.
Results: OUT/results.json and OUT/report.md (failures first).
"""
import argparse
import json
import os
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import anim_capture as ac

WFNTM = ac.WFNTM
PACK = ac.PACK
INSTANCE = os.environ.get('WFNTM_INSTANCE', 'WFLib Continuum Test')
ANGLES = {'level': (0, 0), 'down': (0, 90), 'up': (0, -90), 'left': (-90, 0), 'right': (90, 0)}  # (yaw, pitch)


def call(tool, args=None):
    out = ac.call(INSTANCE, tool, args)
    return out[0] if out else ''


def command(c, wait=0.5):
    call('send_command', {'command': c})
    time.sleep(wait)
    ac.clear_screens(INSTANCE)


def state(reset=False, read=True):
    raw = call('gun_state', {'reset': reset, 'read': read} if reset else {})
    try:
        return json.loads(raw)
    except ValueError:
        # the tool result is wrapped: pick the JSON object out of it
        a, b = raw.find('{'), raw.rfind('}')
        try:
            return json.loads(raw[a:b + 1].replace('\\"', '"'))
        except ValueError:
            return {'error': raw[:200]}


def tag_values(tag):
    data = json.loads((ac.TAGS / (tag.split(':')[1] + '.json')).read_text())['values']
    return [v if isinstance(v, str) else v['id'] for v in data]


def ammo_options(feed):
    """[(label, [(item, count), ...])]: one entry per accepted ammunition, each tried alone."""
    kind, spec = next(iter(feed.items()), (None, {}))
    out = []
    if kind in ('magazine', 'belt'):
        out = [(i, [(i, 2)]) for i in spec.get('accepts', [])]
    elif kind == 'internal':
        for c in spec.get('calibres', []):
            ns, path = c.split(':')
            item = f"{ns}:cartridge_{path.replace('.', '_').replace('/', '_').replace('-', '_')}"
            out.append((item, [(item, 64)]))
    elif kind in ('energy', 'fluid'):
        acc = spec.get('accepts')
        items = acc if isinstance(acc, list) else tag_values(acc)
        fill = '[hbm:fluid="minecraft:water",hbm:fluid_amount=1000]' if acc == '#wfntm:sprayer_fill' else ''
        out = [(i, [(i + fill, 4)]) for i in items]  # a sprayer's tank / barrel / canister is empty until it holds a fluid
    return kind, out


STAND = '600 -59 -2680'   # open flat ground, far from the wall the grapple test builds; head room matters (a palm 'behind the camera' was a player stuck in a wall)


def equip(gun, ammo):
    command(f'tp @s {STAND} 0 0', 0.5)
    command('clear @s', 0.3)
    command(f'give @s wfntm:gun_{gun}', 0.3)
    for item, n in ammo:
        command(f'give @s {item} {n}', 0.3)
    ac.clear_screens(INSTANCE)
    ac.key(INSTANCE, 'key.hotbar.1', 'click')
    time.sleep(1.8)


def rounds(s):
    """Everything the feed holds, as one comparable number (and the cell text)."""
    return (max(s.get('mag', -1), 0), s.get('internal', 0), 1 if s.get('chamber') else 0, s.get('cell', ''), s.get('magItem', ''))


def reload_test(gun, label, ammo, timeout=9.0):
    equip(gun, ammo)
    before = state()
    if before.get('gun') in (None, 'none') or 'error' in before:
        return {'ammo': label, 'ok': False, 'why': f'gun not in hand: {before}'}
    ac.key(INSTANCE, 'key.mineassault.reload', 'click')
    t0, saw_busy, after = time.time(), False, before
    while time.time() - t0 < timeout:
        time.sleep(0.25)
        after = state()
        saw_busy |= bool(after.get('busy'))
        if saw_busy and not after.get('busy'):
            break
    time.sleep(0.4)
    after = state()
    loaded = rounds(after) != rounds(before)
    res = {'ammo': label, 'loaded': loaded, 'clipPlayed': saw_busy, 'before': rounds(before), 'after': rounds(after)}
    res['ok'] = loaded and saw_busy
    if not res['ok']:
        res['why'] = ('feed unchanged' if not loaded else '') + ('; no clip played' if not saw_busy else '')
    return res


def steps(has_alt):
    # name, key, hold seconds (None = click), extra keys held, settle
    s = [('idle', None, 0, [], 1.0),
         ('ads', 'key.use', 1.2, [], 0.2),
         ('sprint', 'key.sprint', 1.6, ['key.forward'], 0.2),
         ('fire', 'key.attack', 0.3, [], 0.6),
         ('reload', 'key.mineassault.reload', None, [], 4.5),
         ('inspect', 'key.mineassault.inspect', None, [], 3.5),
         ('mag_check', 'key.mineassault.mag_check', None, [], 2.0)]
    if has_alt:
        s.append(('alt_fire', 'key.mineassault.alt_fire', 0.3, [], 0.6))
    s.append(('draw', 'key.hotbar.2', None, [], 0.0))
    return s


def run_step(name, key, hold, extra, settle):
    state(reset=True, read=False)
    ac.clear_screens(INSTANCE)
    if name == 'draw':
        ac.key(INSTANCE, 'key.hotbar.2', 'click')
        time.sleep(0.5)
        ac.key(INSTANCE, 'key.hotbar.1', 'click')
        time.sleep(2.2)
    elif key is None:
        time.sleep(settle)
    elif hold is None:
        ac.key(INSTANCE, key, 'click')
        time.sleep(settle)
    else:
        for k in [key] + extra:
            ac.key(INSTANCE, k, 'down')
        time.sleep(hold)
        for k in [key] + extra:
            ac.key(INSTANCE, k, 'up')
        time.sleep(settle)
    return state()


def hands_test(gun, has_alt, ammo, angles, slack, shots_dir):
    equip(gun, ammo)
    # load it so fire / reload / mag check have something to do
    ac.key(INSTANCE, 'key.mineassault.reload', 'click')
    time.sleep(5.5)
    results = {}
    for aname in angles:
        yaw, pitch = ANGLES[aname]
        command(f'tp @s ~ ~ ~ {yaw} {pitch}', 0.6)
        base = None
        for name, key, hold, extra, settle in steps(has_alt):
            s = run_step(name, key, hold, extra, settle)
            if shots_dir:
                call('screenshot', {'file': str(shots_dir / f'{aname}_{name}.png'), 'max_width': 960})
            hands = s.get('hands', {})
            entry = {r: h for r, h in hands.items()}
            if name == 'idle':
                base = hands
            problems = []
            for role, h in hands.items():
                if h['framesBehind']:
                    problems.append(f'{role} behind the camera in {h["framesBehind"]} frames')
                b = (base or {}).get(role)
                box, bbox = h['ndcBox'], (b or {}).get('ndcBox')
                if name == 'draw':  # the gun rises from below the screen: out of view at the start is the animation; the idle step after it checks it arrived
                    continue
                if name == 'ads' and -1 <= box[0] and box[1] <= 1 and box[3] <= 1:  # a low grip leaves the bottom edge once the gun is up at the eye: every rifle's right hand does
                    continue
                if h['framesOutside'] and not (b and b['framesOutside']):
                    problems.append(f'{role} outside the view in {h["framesOutside"]} frames, box {box}')
                elif bbox and name != 'idle':
                    over = max(bbox[0] - box[0], box[1] - bbox[1], bbox[2] - box[2], box[3] - bbox[3])
                    if over > slack:
                        problems.append(f'{role} {over:.2f} NDC past its idle box ({box} vs {bbox})')
            results[f'{aname}/{name}'] = {'hands': entry, 'frames': s.get('frames'), 'problems': problems}
        command('tp @s ~ ~ ~ 0 0', 0.3)
    return results


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('guns', nargs='*')
    ap.add_argument('--out', type=Path, default=WFNTM / 'build/anim_test')
    ap.add_argument('--only', choices=['reload', 'hands'])
    ap.add_argument('--angles', default=','.join(ANGLES))
    ap.add_argument('--slack', type=float, default=0.4, help='NDC a hand may move past its idle box before it counts')
    ap.add_argument('--shots', action='store_true')
    a = ap.parse_args()
    a.out = a.out.resolve()  # the game writes screenshots, so the path must not depend on its cwd
    guns = a.guns or sorted(p.stem[4:] for p in (PACK / 'guns').glob('gun_*.json'))
    a.out.mkdir(parents=True, exist_ok=True)
    report = {}
    for gun in guns:
        d = json.loads((PACK / f'guns/gun_{gun}.json').read_text())
        kind, opts = ammo_options(d.get('feed', {}))
        entry = {'feed': kind, 'ammoItems': [o[0] for o in opts]}
        if not opts:
            entry['reload'] = [{'ammo': None, 'ok': False, 'why': 'no ammunition item can be derived for this feed'}]
        elif a.only != 'hands':
            entry['reload'] = [reload_test(gun, label, ammo) for label, ammo in opts]
        if a.only != 'reload' and opts:
            shots = None
            if a.shots:
                shots = a.out / gun
                shots.mkdir(parents=True, exist_ok=True)
            entry['hands'] = hands_test(gun, '"altFire"' in (PACK / f'guns/gun_{gun}.json').read_text(), opts[0][1],
                                        a.angles.split(','), a.slack, shots)
        report[gun] = entry
        bad_r = [r for r in entry.get('reload', []) if not r['ok']]
        bad_h = [k for k, v in entry.get('hands', {}).items() if v['problems']]
        print(f'{gun:24} feed {kind:9} reload {len(entry.get("reload", [])) - len(bad_r)}/{len(entry.get("reload", []))}'
              f'  hand problems {len(bad_h)}', flush=True)
        (a.out / 'results.json').write_text(json.dumps(report, indent=1))
    write_report(report, a.out / 'report.md')


def write_report(report, path):
    lines = ['# Animation test report', '']
    for gun, e in report.items():
        probs = [f'- reload `{r["ammo"]}`: {r.get("why")}' for r in e.get('reload', []) if not r['ok']]
        for k, v in e.get('hands', {}).items():
            probs += [f'- {k}: {p}' for p in v['problems']]
        if probs:
            lines += [f'## {gun} ({e["feed"]})', *probs, '']
    ok = [g for g, e in report.items() if not any(not r['ok'] for r in e.get('reload', []))
          and not any(v['problems'] for v in e.get('hands', {}).values())]
    lines += ['## Clean', ', '.join(ok) or 'none']
    path.write_text('\n'.join(lines) + '\n')
    print(f'-> {path}')


if __name__ == '__main__':
    main()
