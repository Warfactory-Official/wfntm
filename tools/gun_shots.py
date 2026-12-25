#!/usr/bin/env python3
"""Photos and film frames of gun clips from the gun-testing client (tools/gun_client.py start, first).

  gun_shots.py clip OUT gun:action:t1,t2 ...   the clip held at those seconds
  gun_shots.py film OUT gun:action:end ...     every 1/30 s up to `end`, numbered on across clips, for ffmpeg
  gun_shots.py pose OUT gun ...                idle, aiming, and both third-person views
  gun_shots.py reload OUT gun ...              a real reload with the R key; on a fresh boot, clip and film leave live clips frozen

A magazine only shows in the gun after a real reload, so `clip` and `film` load magazine guns first. The first photo after a boot
can be late: take it again.
"""
import json
import os
import sys
import time
from pathlib import Path

import gun_client

os.environ['WFNTM_INSTANCE'] = str(gun_client.BASE)
import anim_capture as ac  # noqa: E402
import anim_test as t  # noqa: E402

DEFS = gun_client.ROOT / 'src/main/resources/mineassault_packs/wfntm_guns/mineassault/wfntm/guns'


def hold(command):
    t.call('send_command', {'command': f'ma hold {command}'})
    ac.clear_screens(t.INSTANCE)


def shot(path, width):
    t.call('screenshot', {'file': str(path), 'max_width': width})


ROUNDS = {'wflib:12ga': 'wflib:12ga/slug', 'wfntm:10ga': 'wfntm:10ga/g10', 'wfntm:22lr': 'wfntm:22lr/sp', 'wflib:40x46': 'wflib:40x46/he'}  # calibres without a ball round


def take(gun, load):
    """The gun in hand with its ammo, loaded by a real reload when it takes magazines."""
    feed = json.loads((DEFS / f'gun_{gun}.json').read_text())['feed']
    gun_client.stage('tp @s 0.5 250 0.5 0 0')
    gun_client.stage('clear @s')
    gun_client.stage(f'give @s wfntm:gun_{gun}')
    for item, count in ac.ammo_items(feed):
        mag = DEFS.parent / f"magazines/{item.split(':')[1]}.json"
        spec = json.loads(mag.read_text()) if mag.exists() else {}
        if (not load or 'belt' in feed) and 'calibre' in spec:  # full, so the counter shows whether the gun loads
            loaded = ROUNDS.get(spec['calibre'], spec['calibre'] + '/ball')
            item += f'[wflib:mag_contents={{runs:[{{round:"{loaded}",count:{spec["capacity"]}}}]}}]'
        gun_client.stage(f'give @s {item} {count}')
    ac.clear_screens(t.INSTANCE)
    ac.key(t.INSTANCE, 'key.hotbar.1', 'click')
    time.sleep(3.5)
    if load and {'magazine', 'belt'} & feed.keys():
        ac.key(t.INSTANCE, 'key.mineassault.reload', 'click')
        time.sleep(8 if 'belt' in feed else 5)


def main():
    mode, out, wanted = sys.argv[1], Path(sys.argv[2]).resolve(), sys.argv[3:]
    out.mkdir(parents=True, exist_ok=True)
    held, n = None, 0
    for item in wanted:
        gun, *clip = item.split(':')
        if gun != held:
            take(gun, mode in ('clip', 'film'))
            held = gun
        if mode in ('clip', 'film'):
            action, times = clip
            times = [float(x) for x in times.split(',')]
            if mode == 'film':
                times = [min(i / 30, times[0] - 0.001) for i in range(round(times[0] * 30) + 1)]
            hold(f'play {action}')
            for at in times:
                hold(f'seek {at:.4f}')
                if mode == 'clip':
                    time.sleep(0.1)
                shot(out / (f'{n:04}.png' if mode == 'film' else f'{gun}_{action}_{at:05.2f}.png'), 960)
                n += 1
            hold('reset')
        elif mode == 'pose':
            shot(out / f'{gun}_idle.png', 960)
            for name in ('aim', None):  # a quick click toggles aiming, a hold only zooms
                ac.key(t.INSTANCE, 'key.use', 'down')
                ac.key(t.INSTANCE, 'key.use', 'up')
                time.sleep(0.9)
                if name:
                    shot(out / f'{gun}_{name}.png', 960)
            for name in ('back', 'front', None):
                ac.key(t.INSTANCE, 'key.togglePerspective', 'click')
                time.sleep(0.6)
                if name:
                    shot(out / f'{gun}_{name}.png', 960)
        elif mode == 'reload':
            ac.key(t.INSTANCE, 'key.mineassault.reload', 'click')
            for k in range(10):
                time.sleep(0.4)
                shot(out / f'{gun}_reload_{k}.png', 960)
        else:
            sys.exit(__doc__)


if __name__ == '__main__':
    if len(sys.argv) < 4:
        sys.exit(__doc__)
    main()
