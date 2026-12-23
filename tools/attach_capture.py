#!/usr/bin/env python3
"""Photograph every gun bare, with each attachment, and fully loaded, into one contact sheet per gun.

  attach_capture.py OUT [gun ...]     needs a client with the MineAssault harness on [::1]:25599, a loaded world
                                      and the player holding nothing important (inventory is overwritten)

Columns: right side, left side, three-quarter from above, top (floating item); hip, aimed, from the front (the player);
the inventory icon. Look for floating or buried parts, a part that should have gone, and a blocked sight line.
"""
import json
import sys
import time
import urllib.request
from pathlib import Path

from PIL import Image, ImageDraw

DATA = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns/mineassault/wfntm'
URL = 'http://[::1]:25599/mcp'
# the stage: a flat slab far from claims and beacons
X, Y, Z = 1008.5, 150, 1008.5


def call(tool, **args):
    body = json.dumps({'jsonrpc': '2.0', 'id': 1, 'method': 'tools/call',
                       'params': {'name': tool, 'arguments': args}}).encode()
    reply = json.load(urllib.request.urlopen(
        urllib.request.Request(URL, body, {'Content-Type': 'application/json'}), timeout=200))
    if 'error' in reply:
        raise RuntimeError(reply['error'])
    return ' '.join(c.get('text', '') for c in reply['result']['content'])


def cmd(command, must=True):
    out = call('stage_command', command=command, as_player='Dev')
    if must and '"success":true' not in out:
        raise RuntimeError(f'{command}: {out[:300]}')


def shot(path):
    call('screenshot', file=str(path))
    return Image.open(path).convert('RGB')


def crop(image, x0, y0, x1, y1):
    w, h = image.size
    return image.crop((int(w * x0), int(h * y0), int(w * x1), int(h * y1))).resize((400, 225))


def stack(gun, mode, mounts):
    fitted = ','.join(f'{slot}:{{item:"{key}"}}' for slot, key in mounts.items())
    return f'{{id:"wfntm:{gun}",count:1,components:{{"mineassault:gun_state":{{mode:"{mode}",attachments:{{{fitted}}}}}}}}}'


def held(gun, mode, mounts):
    fitted = ','.join(f'{slot}:{{item:"{key}"}}' for slot, key in mounts.items())
    return f'wfntm:{gun}[mineassault:gun_state={{mode:"{mode}",attachments:{{{fitted}}}}}]'


def aim_toggle():
    """MineAssault: a right click shorter than 4 ticks toggles aiming; a hold only zooms."""
    call('key', name='key.use', action='down')  # no pause: the request round trip alone is a click
    call('key', name='key.use', action='up')


def key_hints(image):
    """White text pixels in the lower-left key list, which MineAssault hides while aiming."""
    w, h = image.size
    box = image.crop((0, int(h * .74), int(w * .1), int(h * .92))).convert('L')
    return sum(box.histogram()[215:])


def loadouts(spec):
    slots = {k: v['accepts'] for k, v in spec.get('slots', {}).items() if v.get('accepts')}
    out = [('bare', {})]
    out += [(key.split(':')[1], {slot: key}) for slot, keys in slots.items() for key in keys]
    if len(slots) > 1:
        out.append(('ALL', {slot: keys[0] for slot, keys in slots.items()}))
    return out


def capture(gun, spec, out):
    mode = spec['fireModes'][0]
    mode = mode['mode'] if isinstance(mode, dict) else mode
    rows = []
    tmp = out / 'frame.png'
    for label, mounts in loadouts(spec):
        cells = []
        # --- the gun alone, as a floating item (an armour stand shows through for a spectator and hides parts)
        cmd('gamemode spectator Dev')
        cmd('clear Dev', must=False)
        cmd('kill @e[type=item_display]', must=False)
        cmd(f'summon item_display {X} {Y + 1.4} {Z} {{Tags:["shot"],item_display:"thirdperson_righthand",'
            f'item:{stack(gun, mode, mounts)}}}')
        for cam in ((X - 2.1, Y - .22, Z, -90, 0), (X + 2.1, Y - .22, Z, 90, 0),
                    (X - 1.3, Y + 1.1, Z - 1.3, -45, 35), (X, Y + 2.1, Z, 0, 90)):
            cmd('tp Dev %.2f %.2f %.2f %d %d' % cam)
            time.sleep(.7)
            cells.append(crop(shot(tmp), .2, .2, .8, .8))
        cmd('kill @e[type=item_display]', must=False)
        # --- the player: hip, aimed, from the front
        cmd('gamemode creative Dev')
        cmd(f'tp Dev {X} {Y} {Z - 8} 0 0')
        time.sleep(.6)  # empty hands drop any aim left over
        cmd(f'item replace entity Dev weapon.mainhand with {held(gun, mode, mounts)}')
        time.sleep(3.5)  # the heaviest guns take this long to draw
        hip = shot(tmp)
        cells.append(hip.resize((400, 225)))
        for _ in range(6):  # at low fps a click can be lost, or read as a hold
            aim_toggle()
            time.sleep(2)
            aimed = shot(tmp)
            if key_hints(aimed) < key_hints(hip) / 3:
                break
        else:
            print(f'{gun} {label}: did not aim', flush=True)
        cells.append(aimed.resize((400, 225)))
        call('camera_mode', mode='front')
        time.sleep(.9)
        cells.append(crop(shot(tmp), .33, .36, .67, .7))
        call('camera_mode', mode='first')
        cells.append(crop(shot(tmp), .27, .86, .42, 1.0))
        rows.append((label, cells))
    sheet = Image.new('RGB', (400 * 8, 243 * len(rows)), 'black')
    draw = ImageDraw.Draw(sheet)
    for r, (label, cells) in enumerate(rows):
        draw.text((6, r * 243 + 4), f'{gun}: {label}', fill='yellow')
        for c, cell in enumerate(cells):
            sheet.paste(cell, (c * 400, r * 243 + 18))
    sheet.save(out / f'{gun}.png')
    print(gun, len(rows), 'loadouts', flush=True)


def main():
    out = Path(sys.argv[1]).resolve()
    out.mkdir(parents=True, exist_ok=True)
    guns = {p.stem: json.loads(p.read_text()) for p in sorted((DATA / 'guns').glob('*.json'))}
    wanted = sys.argv[2:] or [g for g, s in guns.items() if len(loadouts(s)) > 1]
    cmd(f'forceload add {int(X) - 16} {int(Z) - 16} {int(X) + 16} {int(Z) + 16}', must=False)
    cmd(f'fill {int(X) - 18} {Y - 1} {int(Z) - 18} {int(X) + 18} {Y - 1} {int(Z) + 18} minecraft:light_gray_concrete',
        must=False)
    cmd('weather clear')
    cmd('gamerule doWeatherCycle false')
    failed = []
    for gun in wanted:
        try:
            capture(gun, guns[gun], out)
        except RuntimeError as e:
            failed.append(gun)
            print(gun, 'FAILED', e, flush=True)
    (out / 'frame.png').unlink(missing_ok=True)
    sys.exit(f'failed: {failed}' if failed else 0)


if __name__ == '__main__':
    main()
