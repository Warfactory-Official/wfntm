#!/usr/bin/env python3
"""Spin check of a node while a clip layer plays (harness gun_trace watch): signed angle per frame, speed, and any jump.

    rotor_trace.py <gun> <node> [seconds]     holds the alt trigger for `seconds`, prints speed (turns/s) over time and the largest frame-to-frame deviation
"""
import json, math, sys, time
sys.path.insert(0, str(__import__('pathlib').Path(__file__).parent))
import anim_capture as ac, anim_test as t
import numpy as np


def run(gun, node, secs):
    t.equip(gun, [])
    t.command('tp @s ~ ~ ~ 0 0', 0.5); time.sleep(1)
    t.state(reset=True)
    t.call('gun_trace', {'watch': node})
    time.sleep(0.3)
    ac.key(t.INSTANCE, 'key.mineassault.alt_fire', 'down'); time.sleep(secs)
    ac.key(t.INSTANCE, 'key.mineassault.alt_fire', 'up'); time.sleep(0.4)
    raw = t.call('gun_trace', {'read_watch': True})
    rows = json.loads(raw[raw.find('['):raw.rfind(']') + 1].replace('\\"', '"'))
    t.call('gun_trace', {'watch': ''})
    ms = np.array([r[0] for r in rows])
    R = np.array([np.array(r[1:]).reshape(3, 3) for r in rows])
    # fixed rotation axis from the largest relative rotation, then the signed angle of a vector off it
    rel = [R[0].T @ m for m in R]
    big = max(rel, key=lambda m: math.acos(max(-1, min(1, (np.trace(m) - 1) / 2))))
    w, v = np.linalg.eig(big); k = np.argmin(abs(w - 1)); axis = np.real(v[:, k]); axis /= np.linalg.norm(axis)
    u = np.cross(axis, [1, 0, 0] if abs(axis[0]) < 0.9 else [0, 1, 0]); u /= np.linalg.norm(u); w2 = np.cross(axis, u)
    ang = np.unwrap(np.array([math.atan2(w2 @ (m @ u), u @ (m @ u)) for m in rel]))
    return ms, ang


if __name__ == '__main__':
    gun, node = sys.argv[1], sys.argv[2]
    secs = float(sys.argv[3]) if len(sys.argv) > 3 else 6
    ms, ang = run(gun, node, secs)
    dt = np.diff(ms) / 1000
    sp = np.diff(ang) / (2 * math.pi) / np.maximum(dt, 1e-4)
    print(len(ms), 'frames; median dt ms', round(float(np.median(dt)) * 1000, 2))
    t0 = ms[0]
    for lo in np.arange(0, secs + 0.6, 0.5):
        sel = [(m - t0) / 1000 for m in ms[1:]]
        idx = [i for i, s_ in enumerate(sel) if lo <= s_ < lo + 0.5]
        if idx:
            v = sp[idx]
            print(f't={lo:4.1f}s  speed {np.median(v):+6.2f} turns/s  min {v.min():+6.2f}  max {v.max():+6.2f}')
