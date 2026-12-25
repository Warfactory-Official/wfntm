#!/usr/bin/env python3
"""The ammo counter's magazine outline (`hudShape`) from the magazine's own model.

  mag_shapes.py lag_17 ...      writes them
  mag_shapes.py --sheet OUT     draws every magazine's, writes nothing
"""
import json
import sys

from PIL import Image, ImageDraw

from hand_load import PACK  # puts MineAssault's tools on the path
import mag_hud_shapes as hud

MAGS = PACK / 'mineassault/wfntm/magazines/mag'


def outline(name):
    d = json.loads((MAGS / f'{name}.json').read_text())
    points = hud.shape(PACK / 'assets' / d['model'].replace(':', '/'))
    return d, [[round(1 - x, 4), y] for x, y in reversed(points)]  # NTM's muzzles point to -z


def main():
    if sys.argv[1] != '--sheet':
        for name in sys.argv[1:]:
            d, points = outline(name)
            (MAGS / f'{name}.json').write_text(json.dumps({**d, 'hudShape': points}, indent=2) + '\n')
            print(name, len(points))
        return
    names = sorted(f.stem for f in MAGS.glob('*.json') if 'model' in json.loads(f.read_text()))
    sheet = Image.new('RGB', (8 * 150, -(-len(names) // 8) * 230), (40, 44, 52))
    draw = ImageDraw.Draw(sheet)
    for i, name in enumerate(names):
        x0, y0 = i % 8 * 150 + 20, i // 8 * 230 + 8
        draw.polygon([(x0 + x * 110, y0 + (1 - y) * 200) for x, y in outline(name)[1]], fill=(230, 230, 220))
        draw.text((x0, y0 + 205), name, fill=(200, 200, 200))
    sheet.save(sys.argv[2])


if __name__ == '__main__':
    main() if len(sys.argv) > 1 else sys.exit(__doc__)
