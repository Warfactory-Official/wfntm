#!/usr/bin/env python3
"""Hold editor checks in the harness (MineAssault `/ma hold ...` commands drive the same functions the GUI buttons call):

  clock    play a clip, pause, screenshots 1.5 s apart must be identical; seek moves it; resume plays on
  scope    @hold edit: changes the idle hold, not the clip at a parked time; @reloadTactical edit: the reverse
  equip    re-equip a gun (hotbar away and back), frames every ~100 ms vs the settled pose: how long until it matches

Run with the harness up and a stage world open. Uses `lag`; saves frames under --out. Edits are changed in the running game only (`/ma hold reset|set`
never write the config file), so the saved hold_edits.json is untouched.
"""
import argparse, json, sys, time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import anim_capture as a
from PIL import Image, ImageChops
import numpy as np

I = 'WFLib Continuum Test'
GUN = 'wfntm:gun_lag'


def cmd(c, wait=0.9):
    a.call(I, 'send_command', {'command': c}); time.sleep(wait); a.clear_screens(I)


def shot(path):
    a.call(I, 'screenshot', {'file': str(path), 'max_width': 960}); time.sleep(0.25)
    return Image.open(path).convert('RGB')


def region(im):
    w, h = im.size
    return np.asarray(im.crop((int(w * .15), int(h * .45), int(w * .95), h - 24)).convert('L'), dtype=np.int16)


def diff(x, y):
    return float((abs(region(x) - region(y)) > 24).mean())


def setup():
    cmd('clear @s'); cmd('give @s wfntm:gun_lag'); cmd('tp @s ~ ~ ~ ~ 0')
    a.clear_screens(I); a.key(I, 'key.hotbar.1', 'click'); time.sleep(2.5); a.clear_screens(I)
    cmd('ma hold reset')


def clock(out):
    r = {}
    cmd('ma hold play reloadTactical', 0.1); time.sleep(0.5)
    cmd('ma hold pause', 0.2)
    p1 = shot(out / 'clock_p1.png'); time.sleep(1.5); p2 = shot(out / 'clock_p2.png')
    r['paused_frames_differ'] = diff(p1, p2)
    cmd('ma hold seek 0.2', 0.3); s1 = shot(out / 'clock_s02.png')
    cmd('ma hold seek 0.9', 0.3); s2 = shot(out / 'clock_s09.png')
    r['seek_changes_pose'] = diff(s1, s2)
    cmd('ma hold seek 0.9', 0.3); s3 = shot(out / 'clock_s09b.png')
    r['same_seek_repeatable'] = diff(s2, s3)
    cmd('ma hold resume', 0.2); time.sleep(0.4); q1 = shot(out / 'clock_r1.png'); time.sleep(0.5); q2 = shot(out / 'clock_r2.png')
    r['resumed_frames_differ'] = diff(q1, q2)
    time.sleep(4)
    return r


def at(t, out, name):
    cmd('ma hold play reloadTactical', 0.1); time.sleep(0.2)
    cmd('ma hold seek %s' % t, 0.35)
    return shot(out / name)


def scope(out):
    r = {}
    cmd('ma hold reset'); time.sleep(0.5)
    base_idle = shot(out / 'sc_base_idle.png'); base_rl = at(0.9, out, 'sc_base_rl.png')
    cmd('ma hold resume', 0.2); time.sleep(4)
    # a visible, large edit on the left hand anchor
    for label, key in (('hold', 'ma_grip_left@hold'), ('reload', 'ma_grip_left@reloadTactical'), ('all', 'ma_grip_left')):
        cmd('ma hold reset'); cmd('ma hold set "%s" 2 -2 1 0 0 0 1' % key); time.sleep(0.6)
        idle = shot(out / f'sc_{label}_idle.png'); rl = at(0.9, out, f'sc_{label}_rl.png')
        cmd('ma hold resume', 0.2); time.sleep(4)
        r[label] = {'idle_vs_base': diff(idle, base_idle), 'reload_vs_base': diff(rl, base_rl)}
    cmd('ma hold reset'); cmd('ma hold resume', 0.2)
    return r


def equip(out, edits):
    """Frames after re-equipping the gun, every ~100 ms; difference of each to the settled pose."""
    cmd('ma hold reset')
    for k in edits: cmd(k, 0.5)
    time.sleep(1)
    a.key(I, 'key.hotbar.2', 'click'); time.sleep(1.0)   # empty slot: no gun
    frames = []
    a.key(I, 'key.hotbar.1', 'click')
    t0 = time.time()
    for i in range(14):
        frames.append((round(time.time() - t0, 2), shot(out / f'eq_{len(edits)}_{i}.png')))
        time.sleep(0.1)
    time.sleep(3)
    settled = shot(out / f'eq_{len(edits)}_settled.png')
    return [(t, round(diff(f, settled), 3)) for t, f in frames]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--out', type=Path, default=Path('/tmp/hold_test'))
    ap.add_argument('tests', nargs='*', default=['clock', 'scope', 'equip'])
    n = ap.parse_args()
    n.out.mkdir(parents=True, exist_ok=True)
    setup()
    res = {}
    if 'clock' in n.tests: res['clock'] = clock(n.out)
    if 'scope' in n.tests: res['scope'] = scope(n.out)
    if 'equip' in n.tests:
        res['equip_no_edit'] = equip(n.out, [])
        res['equip_all_edit'] = equip(n.out, ['ma hold set "ma_grip_left" 2 -2 1 0 0 0 1'])
        res['equip_hold_edit'] = equip(n.out, ['ma hold set "ma_grip_left@hold" 2 -2 1 0 0 0 1'])
    cmd('ma hold reset')
    print(json.dumps(res, indent=1))
    (n.out / 'results.json').write_text(json.dumps(res, indent=1))


if __name__ == '__main__':
    main()
