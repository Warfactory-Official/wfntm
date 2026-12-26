#!/usr/bin/env python3
"""Live animation walk-through: every wfntm gun through idle / ADS / fire / reload / inspect / sprint / alt fire in the
harness game, screenshots per step and one contact sheet per gun, to look for wrong hand positions and clips that do not
play. Needs the harness running ("WFLib Continuum Test", workspace 15) with a world loaded; it takes over the player's
inventory and hotbar, so run it on a throwaway stage world.

  python3 tools/anim_capture.py [gun ...] [--out DIR] [--instance NAME]

No gun names = every gun in the pack. Pair with tools/anim_audit.py (static numbers from the clips): the audit says which
guns to look at, this shows what the player sees.
"""
import argparse
import json
import os
import subprocess
import sys
import time
from pathlib import Path

from checkouts import checkout

WFNTM = Path(__file__).resolve().parents[1]
PACK = WFNTM / 'src/main/resources/mineassault_packs/wfntm_guns/mineassault/wfntm'
MA_MCP = checkout('MineAssault') / 'tools/ma_mcp.py'

# hold < 0: key stays down while the frames are taken (ADS, sprint; sprint also walks forward)
# (step, keys held then released after `hold` s, frames to grab, seconds between frames); None key = just look
STEPS = [
    ('idle', None, 0, 1, 0.0),
    ('ads', 'key.use', 0.13, 3, 0.35),   # a tap (< 4 ticks) toggles the sights; a held button only zooms
    ('reload', 'key.mineassault.reload', 0.05, 12, 0.3),
    ('fire', 'key.attack', 0.12, 3, 0.08),
    ('mag_check', 'key.mineassault.mag_check', 0.05, 4, 0.5),
    ('sprint', 'key.sprint', -1, 4, 0.35),
]
ALT = ('alt_fire', 'key.mineassault.alt_fire', 0.12, 4, 0.12)


def call(instance, tool, args=None):
    out = subprocess.run([sys.executable, str(MA_MCP), '--instance', instance, 'call', tool, json.dumps(args or {})],
                         capture_output=True, text=True, timeout=120)
    return (out.stdout + out.stderr).strip().splitlines()[-1:] or ['']


TAGS = WFNTM / 'src/main/resources/data/wfntm/tags/item'


def tag_first(tag):
    values = json.loads((TAGS / (tag.split(':')[1] + '.json')).read_text())['values']
    first = values[0]
    return first if isinstance(first, str) else first['id']


def ammo_items(feed):
    """(item id, count) to hand over for a gun's feed: magazines, belt boxes, calibre cartridges, fuel, cells."""
    kind, spec = next(iter(feed.items()), (None, {}))
    if kind in ('magazine', 'belt'):
        return [(i, 3) for i in spec.get('accepts', [])]
    if kind == 'internal':  # WFLib cartridge item: <ns>:cartridge_<path, . / - -> _>
        out = []
        for c in spec.get('calibres', []):
            ns, path = c.split(':')
            out.append((f"{ns}:cartridge_{path.replace('.', '_').replace('/', '_').replace('-', '_')}", 64))
        return out
    if kind in ('energy', 'fluid'):
        acc = spec.get('accepts')
        if spec.get('endless'):  # needs none
            return []
        first = acc[0] if isinstance(acc, list) else tag_first(acc)
        return [(first, 16)]
    return []


def clear_screens(instance):
    """send_command sometimes leaves ChatScreen open, which swallows every key: close it through the hidden window."""
    for _ in range(4):
        if '"screen":"none"' in ''.join(call(instance, 'get_status')):
            return
        windows = json.loads(subprocess.run(['hyprctl', 'clients', '-j'], capture_output=True, text=True).stdout)
        for w in windows:
            # only this instance's window: never send keys to another client, above all the user's own game
            if w['title'].startswith('Minecraft') and os.path.realpath(f"/proc/{w['pid']}/cwd") == os.path.realpath(
                    os.path.join(instance, 'minecraft')):
                subprocess.run(['hyprctl', 'dispatch',
                                f'hl.dsp.send_shortcut({{mods="", key="ESCAPE", window="address:{w["address"]}"}})'],
                               capture_output=True)
        time.sleep(0.5)


def key(instance, name, action):
    call(instance, 'key', {'name': name, 'action': action})


def press(instance, name, hold):
    if hold <= 0.12:
        key(instance, name, 'click')
        return
    key(instance, name, 'down')
    time.sleep(hold)
    key(instance, name, 'up')


def sheet(frames, out):
    """Contact sheet of one gun's frames, label under each; skipped quietly when PIL is not installed."""
    try:
        from PIL import Image, ImageDraw
    except ImportError:
        return
    images = [(label, Image.open(p)) for label, p in frames]
    w, h = 480, 270
    cols = 4
    rows = (len(images) + cols - 1) // cols
    canvas = Image.new('RGB', (cols * w, rows * (h + 18)), 'black')
    draw = ImageDraw.Draw(canvas)
    for i, (label, im) in enumerate(images):
        x, y = (i % cols) * w, (i // cols) * (h + 18)
        canvas.paste(im.resize((w, h)), (x, y))
        draw.text((x + 4, y + h + 3), label, fill='white')
    canvas.save(out)


def capture(instance, gun, out_dir):
    definition = json.loads((PACK / f'guns/gun_{gun}.json').read_text())
    shots = out_dir / gun
    shots.mkdir(parents=True, exist_ok=True)
    call(instance, 'send_command', {'command': 'clear @s'})
    call(instance, 'send_command', {'command': f'give @s wfntm:gun_{gun}'})
    call(instance, 'send_command', {'command': 'tp @s ~ ~ ~ ~ 0'})  # level view: guns pitch with the camera, looking at the ground hides them
    for item, count in ammo_items(definition.get('feed', {})):
        call(instance, 'send_command', {'command': f'give @s {item} {count}'})
    clear_screens(instance)
    key(instance, 'key.hotbar.1', 'click')
    time.sleep(2.0)  # draw
    steps = list(STEPS)
    if '"altFire"' in (PACK / f'guns/gun_{gun}.json').read_text():
        steps.append(ALT)
    frames = []
    for step, binding, hold, count, gap in steps:
        clear_screens(instance)
        held = [binding] + (['key.forward'] if step == 'sprint' else []) if binding and hold < 0 else []
        for k in held:
            key(instance, k, 'down')
        if binding and not held:
            press(instance, binding, hold)
        time.sleep(0.5 if held else 0)
        for i in range(count):
            path = shots / f'{step}_{i}.png'
            call(instance, 'screenshot', {'file': str(path), 'max_width': 960})
            if path.exists():
                frames.append((f'{step} {i}', path))
            time.sleep(gap)
        for k in held:
            key(instance, k, 'up')
        if step == 'ads':
            press(instance, binding, hold)
        time.sleep(0.6)
    sheet(frames, out_dir / f'{gun}.png')
    return len(frames)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('guns', nargs='*')
    ap.add_argument('--out', type=Path, default=WFNTM / 'build/anim_capture')
    ap.add_argument('--instance', default='WFLib Continuum Test')
    a = ap.parse_args()
    guns = a.guns or sorted(p.stem[4:] for p in (PACK / 'guns').glob('gun_*.json'))
    a.out.mkdir(parents=True, exist_ok=True)
    for gun in guns:
        print(f'{gun}: {capture(a.instance, gun, a.out)} frames', flush=True)
    print(f'-> {a.out}')


if __name__ == '__main__':
    main()
