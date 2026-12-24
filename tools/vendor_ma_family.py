#!/usr/bin/env python3
"""Vendor one of MineAssault's motion families (and the handling sounds of one reference gun) into the wfntm pack.

    vendor_ma_family.py <ma pack> <family dir> <reference gun def, relative to the MA pack dir> [--skip fire,fire3p,fireDistant]
    e.g.  vendor_ma_family.py ma_motions_gl break ma_defaults_launchers/mineassault/ma_launch/guns/m79.json

Copies the clips (models/motions/<family>/*.glb -> models/<pack>/motions/<family>/), the motion defs with their family / model
references moved into `wfntm`, and every sound event the reference gun uses (except the fire sounds) with its sounds.json entry.
The gun def then says animationFamily `wfntm:<pack>/<family>` and its sound events `wfntm:<pack>/<path>`.
"""
import json, shutil, sys
from pathlib import Path

from checkouts import checkout

MA = checkout('MineAssault') / 'content/packs'
PACK = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns'


def main(pack, family, ref, skip):
    src = MA / pack
    models_dst = PACK / f'assets/wfntm/models/{pack}/motions/{family}'
    models_dst.mkdir(parents=True, exist_ok=True)
    for g in (src / f'assets/{pack}/models/motions/{family}').glob('*.glb'):
        shutil.copy2(g, models_dst / g.name)
    defs_dst = PACK / f'mineassault/wfntm/motions/{pack}/{family}'
    defs_dst.mkdir(parents=True, exist_ok=True)
    for j in (src / f'mineassault/{pack}/motions/{family}').glob('*.json'):
        d = json.loads(j.read_text())
        d['family'] = f'wfntm:{pack}/{family}'
        d['model'] = d['model'].replace(f'{pack}:models/', f'wfntm:models/{pack}/')
        (defs_dst / j.name).write_text(json.dumps(d, indent=2) + '\n')
    ref_def = json.loads((MA / ref).read_text())
    events = {v['event'] for k, v in ref_def['sounds'].items() if k not in skip and isinstance(v, dict) and 'event' in v}
    sounds_src = json.loads((src / f'assets/{pack}/sounds.json').read_text())
    sounds_dst_file = PACK / 'assets/wfntm/sounds.json'
    sounds_dst = json.loads(sounds_dst_file.read_text())
    copied = 0
    for e in sorted(events):
        key = e.split(':', 1)[1]            # db_short/db_short_draw
        entry = sounds_src.get(key)
        if entry is None:
            print('no sound entry for', e)
            continue
        new = json.loads(json.dumps(entry).replace(f'{pack}:', f'wfntm:{pack}/'))
        sounds_dst[f'{pack}/{key}'] = new
        for s in entry['sounds']:
            rel = s['name'].split(':', 1)[1]
            f = src / f'assets/{pack}/sounds/{rel}.ogg'
            if f.exists():
                out = PACK / f'assets/wfntm/sounds/{pack}/{rel}.ogg'
                out.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(f, out)
                copied += 1
            else:
                print('missing ogg', f)
    sounds_dst_file.write_text(json.dumps(sounds_dst, indent=2) + '\n')
    print(f'{pack}/{family}: clips + defs vendored; {len(events)} sound events, {copied} files')


if __name__ == '__main__':
    skip = set()
    a = sys.argv[1:]
    if '--skip' in a:
        i = a.index('--skip'); skip = set(a[i + 1].split(',')); del a[i:i + 2]
    main(a[0], a[1], a[2], skip or {'fire', 'fire3p', 'fireDistant'})
