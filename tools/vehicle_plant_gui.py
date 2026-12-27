"""Puts the screens of the Vehicle Assembly Plant and the Aircraft Assembly Hall together out of NTM's own (its assembly machine's, widened; lamps of the missile
assembly station; slot frames of the Soyuz pad; monitor of the annihilator). The build stages' icons: the part items' (tools/vehicle_parts.py).
Places: VehiclePlantMenu, VehiclePlantScreen.

usage: python3 tools/vehicle_plant_gui.py <NTM-Continuum>/src/main/resources/assets/hbm/textures/gui
"""
import pathlib
import sys

from PIL import Image, ImageDraw

from vehicle_parts import PARTS

NTM = pathlib.Path(sys.argv[1])
OUT = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/assets/wfntm/textures/gui"
WIDER = 80
FACE, DARK, LIGHT, SLOT = (148, 143, 121, 255), (68, 67, 63, 255), (199, 193, 163, 255), (120, 119, 112, 255)
# pressed into the panel, darkest .. highlight: the shades 0-5 of tools/vehicle_parts.py
ENGRAVED = [(68, 67, 63, 255), (82, 81, 75, 255), (97, 96, 89, 255), (134, 131, 118, 255), (154, 150, 132, 255), (187, 182, 156, 255)]
# other materials' letters by how light they are
SHADES = {key: shade for shade, keys in enumerate(("0abcABCDuvGHgh", "1dEI", "2eJRTUw", "3fSijxmnKo", "4FOyLpqk", "5YlzrM")) for key in keys}
# stages in the build's order: a part's drawing, or one of its own
ICONS = {
    "chassis": PARTS["frame"][1],
    "running": PARTS["wheel"][1].translate(str.maketrans("abcdef", "..0012")),  # no tread: it would run into the frame
    "engine": PARTS["engine"][1],
    "interior": PARTS["cockpit"][1],
    "body": """
................
................
................
....00000000....
...0544444430...
..054111311130..
..0411113111130.
.054111131111310
0544444444444430
0533333333333320
0433333323333220
0330002222000210
0320..0000..0110
.00..........00.
................
................""",
    "opening": """
................
........00000...
......0055430...
....00541130....
...054111130....
..0541111130....
.05411111130....
.05444444430....
.04333333330....
.04333330030....
.04333333330....
.04333333320....
.04333333320....
.03222222210....
..000000000.....
................""",
    "armament": PARTS["weapons"][1],
    "paint": """
................
......0000000...
......0544430...
......0433320...
......0433320...
3......04320....
..3.0..0430.00..
3..050005400540.
..3.44444444430.
3..043333333320.
..3.0.0200433210
3.....02.043320.
.......0.0433210
..........043320
..........032210
...........0000.""",
}
WHEEL = ICONS["running"]
SCREENS = {
    "vehicle_plant": list(ICONS.values()),
    "aircraft_hall": [PARTS["airframe"][1], WHEEL, ICONS["interior"], PARTS["wing"][1], PARTS["jet_engine"][1], PARTS["canopy"][1],
                      ICONS["armament"], ICONS["paint"]],
}


def ntm(name):
    return Image.open(NTM / name).convert("RGBA")


assembler, missile, soyuz, annihilator = (ntm(name) for name in (
    "processing/gui_assembler.png", "gui_missile_assembly.png", "machine/gui_launchpad_soyuz.png", "processing/gui_annihilator.png"))
image = Image.new("RGBA", (256, 272))
draw = ImageDraw.Draw(image)


def well(x, y, w, h, fill):
    draw.rectangle((x - 1, y - 1, x + w, y + h), LIGHT)
    draw.rectangle((x - 1, y - 1, x + w - 1, y + h - 1), DARK)
    draw.point(((x + w, y - 1), (x - 1, y + h)), SLOT)
    draw.rectangle((x, y, x + w - 1, y + h - 1), fill)


def beige(sprite):
    """Off the missile assembly's light panel."""
    swap = {(198, 198, 198, 255): FACE, (255, 255, 255, 255): LIGHT}
    sprite.putdata([swap.get(dot, dot) for dot in (sprite.getpixel((x, y)) for y in range(sprite.height) for x in range(sprite.width))])
    return sprite


# the assembler's panel, pulled apart in the middle; its gear, arrows and tanks painted over
image.paste(assembler.crop((0, 0, 72, 151)))
for x in range(72, 72 + WIDER):
    image.paste(assembler.crop((71, 0, 72, 151)), (x, 0))
image.paste(assembler.crop((72, 0, 176, 151)), (72 + WIDER, 0))
image.paste(assembler.crop((0, 154, 176, 256)), (WIDER // 2, 154))
draw.rectangle((62, 16, 135 + WIDER, 119), FACE)
draw.rectangle((3, 92, 135 + WIDER, 119), FACE)
for x in range(72, 76 + WIDER):
    image.paste(assembler.crop((90, 119, 91, 151)), (x, 119))
image.paste(assembler.crop((3, 119, 61, 151)), (3, 119))
image.paste(assembler.crop((62, 49, 79, 58)), (62, 49))
well(82, 18, 130, 64, (0, 0, 0, 255))
image.paste(annihilator.crop((25, 80, 52, 98)), (7, 100))
image.paste(annihilator.crop((88, 80, 115, 98)), (34, 100))
for i in range(8):
    well(69 + 18 * i, 101, 16, 16, SLOT)
    image.paste(beige(missile.crop((12, 22, 20, 34))), (73 + 18 * i, 88))
    image.paste(beige(missile.crop((67, 23, 73, 31))), (74 + 18 * i, 89))

# what the screen lays over it: in the corner beside the inventory, the progress bar below
image.paste(assembler.crop((176, 0, 192, 61)), (0, 154))
image.paste(soyuz.crop((210, 8, 228, 26)), (18, 154))
image.paste(soyuz.crop((228, 8, 246, 26)), (18, 172))
image.paste(beige(missile.crop((194, 0, 200, 8))), (18, 190))
image.paste(beige(missile.crop((13, 23, 19, 31))), (24, 190))
image.paste(assembler.crop((192, 0, 195, 6)), (18, 198))
image.paste(assembler.crop((195, 0, 198, 6)), (21, 198))
for x in range(150):
    draw.line((x, 256, x, 271), (127 + 128 * x // 149, 0, 0, 255))
for name, icons in SCREENS.items():
    screen = image.copy()
    for i, icon in enumerate(icons):
        rows = icon.split()
        assert [len(row) for row in rows] == [16] * 16, icon
        for y, row in enumerate(rows):
            for x, dot in enumerate(row):
                if dot != ".":
                    screen.putpixel((69 + 18 * i + x, 101 + y), ENGRAVED[SHADES[dot]])
    screen.save(OUT / f"{name}.png")
