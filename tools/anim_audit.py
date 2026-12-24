#!/usr/bin/env python3
"""Static animation audit of the generated wfntm_guns pack: every gun, every motion clip.

Per clip: duration, hand-to-grip distance at the start / end (the rest pose must sit on the gun), the farthest the hand
leaves its grip, how much each hand moves (a hand that never moves in a reload is a missing animation), and roughness
(mean |second difference| / mean |step|: NTM's tick-sampled cues stair-step, authored clips are smooth). The same
numbers for the MineAssault donor family's clip of the same action are the yardstick. Findings are ranked per gun.

    python3 tools/anim_audit.py [gun ...] [--json out.json] [--md out.md]
"""
import argparse
import json
import sys
from pathlib import Path

from checkouts import checkout
import numpy as np

WFNTM = Path(__file__).resolve().parents[1]
MA = checkout('MineAssault')
sys.path.insert(0, str(MA / 'tools'))
from malib.gltf import Gltf  # noqa: E402

PACK = WFNTM / 'src/main/resources/mineassault_packs/wfntm_guns'
SPECS = WFNTM / 'tools/ntm_guns'
ON_GUN = 0.04      # m: a resting hand farther than this from its grip is off the gun
EXCURSION = 0.30   # m: a hand wandering farther than this from its grip outside a reload / inspect
ROUGH = 1.5        # x the donor's roughness => rigid
STILL = 0.01       # m: a hand that moves less than this over a clip did not animate
HAND_ACTIONS = {'reload_tactical', 'reload_empty'}
CALM = {'fire', 'sprint', 'idle'}


def load(path):
    try:
        return Gltf(path)
    except Exception:  # unreadable glb is itself a finding
        return None


def node(g, name):
    slot = g.by_name.get(name)
    return slot[0] if slot else None


def positions(g, anim, slot, ref, times):
    """Node position in the weapon's frame at each time."""
    out = []
    for t in times:
        w = g.world(anim, t)
        inv = np.linalg.inv(w[ref])
        out.append((inv @ w[slot])[:3, 3])
    return np.array(out)


def roughness(p):
    if len(p) < 4:
        return 0.0
    step = np.linalg.norm(np.diff(p, axis=0), axis=1)
    acc = np.linalg.norm(np.diff(p, 2, axis=0), axis=1)
    return float(acc.mean() / step.mean()) if step.mean() > 1e-7 else 0.0


def clip_stats(path, start, end):
    g = load(path)
    if g is None or not g.doc.get('animations'):
        return None
    anim = 0
    weapon = node(g, 'motion_weapon')
    if weapon is None:
        return None
    n = max(int((end - start) * 30), 3)
    times = np.linspace(start, end, n)
    stats = {'dur': round(end - start, 2)}
    for side in ('right', 'left'):
        hand, grip = node(g, f'motion_hand_{side}'), node(g, f'contact_grip_{side}')
        if hand is None or grip is None:
            continue
        hp = positions(g, anim, hand, weapon, times)
        gp = positions(g, anim, grip, weapon, times[:1])[0]
        d = np.linalg.norm(hp - gp, axis=1)
        stats[side] = {'start': round(float(d[0]), 3), 'end': round(float(d[-1]), 3), 'max': round(float(d.max()), 3),
                       'travel': round(float(np.linalg.norm(np.diff(hp, axis=0), axis=1).sum()), 3),
                       'rough': round(roughness(hp), 3)}
    wp = positions(g, anim, weapon, weapon, times)
    stats['keys'] = int(g.key_times(anim, start, end).size)
    return stats


def donor_clip(ma_family, action):
    """MA donor family's clip of the same action name, or None."""
    ns, fam = ma_family.split(':')
    pack = MA / 'content/packs' / ns
    for d in sorted((pack / 'mineassault').glob(f'*/motions/{fam}')) if pack.exists() else []:
        f = d / f'{action}.json'
        if f.exists():
            spec = json.loads(f.read_text())
            model = spec.get('model', '')
            mns, rel = model.split(':')
            return MA / 'content/packs' / mns / 'assets' / mns / rel, spec.get('start', 0.0), spec.get('end', 0.0)
    return None


def audit_gun(gun):
    out = {'gun': gun, 'findings': [], 'clips': {}}
    spec = json.loads((SPECS / f'gun_{gun}.json').read_text()) if (SPECS / f'gun_{gun}.json').exists() else {}
    definition = json.loads((PACK / f'mineassault/wfntm/guns/gun_{gun}.json').read_text())
    family = definition.get('animationFamily', '')
    out['family'] = family
    out['source'] = 'MA donor' if not family.startswith('wfntm:') else 'NTM keyed'
    out['motions'] = spec.get('motions', 'keyed')
    donor = spec.get('family')
    motions = PACK / 'mineassault/wfntm/motions' / gun
    magfed = 'magazine' in spec.get('channels', {}).values()
    if not motions.exists():
        out['findings'].append((3, 'no motion clips of its own: runs on the donor family unchanged'))
        return out
    for f in sorted(motions.glob('*.json')):
        action = f.stem
        spec_c = json.loads(f.read_text())
        mns, rel = spec_c['model'].split(':')
        glb = PACK / 'assets' / mns / rel
        s = clip_stats(glb, spec_c.get('start', 0.0), spec_c.get('end', 1.0))
        if s is None:
            out['findings'].append((1, f'{action}: clip unreadable or no weapon track'))
            continue
        out['clips'][action] = s
        for side in ('right', 'left'):
            h = s.get(side)
            if not h:
                continue
            if h['start'] > ON_GUN and action not in ('draw', 'sprint', 'load_start'):
                out['findings'].append((2, f'{action}: {side} hand starts {h["start"]*100:.0f} cm off its grip'))
            if h['end'] > ON_GUN and action not in ('takedown', 'inspect_unloaded', 'unload'):
                out['findings'].append((2, f'{action}: {side} hand ends {h["end"]*100:.0f} cm off its grip'))
            if action in CALM and h['max'] > EXCURSION:
                out['findings'].append((2, f'{action}: {side} hand wanders {h["max"]*100:.0f} cm from its grip'))
        if action in HAND_ACTIONS:
            moved = {side: s.get(side, {}).get('travel', 0) for side in ('right', 'left')}
            if max(moved.values()) < STILL:
                out['findings'].append((1, f'{action}: neither hand moves (no reload animation)'))
            elif magfed and moved['left'] < STILL:
                out['findings'].append((1, f'{action}: left hand never moves on a magazine gun'))
        if s['dur'] <= 0.12 and action not in ('fire',):
            out['findings'].append((1, f'{action}: {s["dur"]} s clip: held still (no NTM cue, no donor)'))
    for action in ('draw', 'fire', 'inspect', 'sprint') + (('reload_tactical',) if magfed else ()):
        if action not in out['clips'] and not family.startswith('ma_') and out['source'] == 'NTM keyed':
            out['findings'].append((1, f'{action}: no clip'))
    # rigidity vs the donor family's same action
    if donor:
        for action, s in out['clips'].items():
            ref = donor_clip(f'ma_motions_{donor}:{donor}', action) or donor_clip(f'ma_motions_{donor}:{donor}',
                                                                                    action.replace('_', ''))
            if not ref:
                continue
            r = clip_stats(*ref)
            for side in ('right', 'left'):
                a, b = s.get(side), (r or {}).get(side)
                if a and b and b['rough'] > 0 and a['rough'] > ROUGH * b['rough'] and a['travel'] > 0.1:
                    out['findings'].append((3, f'{action}: {side} hand roughness {a["rough"]:.2f} vs donor {b["rough"]:.2f}'
                                               f' ({a["rough"] / b["rough"]:.1f}x): stair-stepped'))
    out['findings'].sort(key=lambda x: x[0])
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('guns', nargs='*')
    ap.add_argument('--json', type=Path)
    ap.add_argument('--md', type=Path)
    a = ap.parse_args()
    guns = a.guns or sorted(p.stem[4:] for p in (PACK / 'mineassault/wfntm/guns').glob('gun_*.json'))
    results = [audit_gun(g) for g in guns]
    lines = ['# Animation audit (static)', '',
             '1 = missing / broken, 2 = awkward hold, 3 = rigid or unverified.', '']
    for r in sorted(results, key=lambda r: (min([f[0] for f in r['findings']] or [9]), -len(r['findings']))):
        worst = [f for f in r['findings']]
        lines.append(f"## {r['gun']}  ({r['source']}, {r.get('motions', '')}, {r['family']}): {len(worst)} findings")
        for sev, msg in worst:
            lines.append(f'- [{sev}] {msg}')
        lines.append('')
    text = '\n'.join(lines)
    if a.md:
        a.md.write_text(text)
    if a.json:
        a.json.write_text(json.dumps(results, indent=1))
    print(text if not a.md else f'{len(results)} guns -> {a.md}')


if __name__ == '__main__':
    main()
