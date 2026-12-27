"""Models and paints the machinery of the Vehicle Assembly Plant: vehicle_plant.obj + .png. The hall's: aircraft_hall_model.py.

usage: python3 tools/vehicle_plant_model.py

Boxes in 1/16 block, one texel per 1/16. Each part's origin is the joint it turns on; links run along +y, cable side +z.
Lengths here and in VehiclePlantRenderer belong together: SHOULDER, LINK, TOOL, the frame's height.
"""
import pathlib
import random

from PIL import Image

ASSETS = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/assets/wfntm"
WIDTH, HEIGHT = 512, 512
SHOULDER, LINK, TOOL = 18, 35.2, 14.4

WHITE, GREY, DARK, BLACK, GOLD = (222, 224, 226), (112, 107, 112), (72, 69, 76), (36, 35, 41), (206, 158, 82)
YELLOW, STEEL = (222, 170, 48), (126, 128, 134)

parts = {}


def box(part, colour, x0, y0, z0, x1, y1, z1, mark=None, faces="nsewud"):
    """mark: hazard | ring (on e and w) | slots (on all sides) | panel (on all sides) | ribs"""
    parts.setdefault(part, []).append((colour, (x0, y0, z0), (x1, y1, z1), mark, faces))


def centred(part, colour, w, y0, y1, d, mark=None, x=0.0, z=0.0):
    box(part, colour, x - w / 2, y0, z - d / 2, x + w / 2, y1, z + d / 2, mark)


# pedestal, floor at 0; slides on the frame's rail
centred("Pedestal", GREY, 16, 1, 4, 16)
centred("Pedestal", WHITE, 12, 4, 11, 12, "panel")
centred("Pedestal", WHITE, 13, 11, 13, 13, "hazard")
# turns with the arm; shoulder at 0
centred("Turret", GREY, 11, 13 - SHOULDER, 15 - SHOULDER, 11)
for side in (-1, 1):
    centred("Turret", WHITE, 2.5, 15 - SHOULDER, 4, 8, "ring", x=side * 4.4)
centred("Turret", DARK, 3.5, -2.5, 2.5, 5, "ring", x=7.3)

centred("Lower", GREY, 5.8, -3, 3, 6)
centred("Lower", WHITE, 5.6, 3, 27, 6, "slots")
centred("Lower", DARK, 3, 2, 29, 1.4, z=3.6)
centred("Lower", WHITE, 6.6, 27, 31, 7, "hazard")
centred("Lower", WHITE, 5, 31, LINK - 3, 5)

centred("Upper", GREY, 8, -4, 4, 8, "ring")
centred("Upper", DARK, 4.5, -2.8, 2.8, 5.6, "ring", x=6.2)
centred("Upper", WHITE, 4.6, 4, 28, 5, "slots")
centred("Upper", BLACK, 3, 3, 28, 1.6, z=3.2)
centred("Upper", WHITE, 5.6, 28, 31, 6, "hazard")
centred("Upper", WHITE, 3.4, 31, LINK - 2, 4)

# wrist at 0, a tool's contact at -TOOL
centred("Hub", GREY, 5.4, -2.7, 2.7, 5.4, "ring")
centred("Torch", GREY, 3.4, -7, -2, 3.4)
centred("Torch", GOLD, 2.6, -11.6, -7, 2.6)
centred("Torch", BLACK, 1.2, -TOOL, -11.6, 1.2)
centred("Grip", WHITE, 3, -10.4, -2, 3)
centred("Grip", WHITE, 11, -12, -10.4, 9)
for x in (-3.8, 3.8):
    for z in (-2.8, 2.8):
        centred("Grip", BLACK, 2.6, -TOOL, -12, 2.6, x=x, z=z)
centred("Spray", WHITE, 4, -8.5, -2, 4)
centred("Spray", GOLD, 3, -8, -3, 3, x=3.4)
centred("Spray", BLACK, 1.6, -12, -8.5, 1.6)

# bay frame: middle of the bed at 0, length along z; posts clear of the lane between them
H = 100
for x in (-68, 68):
    box("Frame", STEEL, x - 3, 0, -92, x + 3, 1.2, 92)
    for z in (-99, 99):
        centred("Frame", GREY, 9, 0, 3, 9, x=x, z=z)
        centred("Frame", WHITE, 6, 3, 14, 6, "hazard", x=x, z=z)
        centred("Frame", WHITE, 5, 14, H, 5, "slots", x=x, z=z)
    box("Frame", WHITE, x - 3, H, -102, x + 3, H + 6, 102, "slots")
    box("Frame", DARK, x - 1.5, H + 6, -101, x + 1.5, H + 7.5, 101)
for z in (-99, 99):
    box("Frame", WHITE, -65, H + 1, z - 2, 65, H + 5, z + 2)

# parts bin, floor at 0: open on top, low towards the bay's middle (-z); its stock sinks through its floor as it is used
for x in (-11, 11):
    centred("Bin", BLACK, 4, 0, 1.5, 28, x=x)
box("Bin", DARK, -14.5, 1.5, -15, 14.5, 3, 15)
box("Bin", GREY, -14.5, 3, 13.5, 14.5, 17.5, 15, "ribs")
box("Bin", GREY, -14.5, 3, -15, 14.5, 8, -13.5, "ribs")
box("Bin", GREY, -14.8, 8, -15.3, 14.8, 10.5, -13.2, "hazard")
box("Bin", GREY, -14.8, 17.5, 13.2, 14.8, 20, 15.3, "hazard")
for a, b in ((-14.5, -13), (13, 14.5)):
    box("Bin", GREY, a, 3, -13.5, b, 8, 13.5, "ribs")
    box("Bin", GREY, a, 8, -3, b, 17.5, 13.5, "ribs")
    box("Bin", GREY, a - .3, 8, -13.2, b + .3, 10.5, -3, "hazard")
    box("Bin", GREY, a - .3, 17.5, -3, b + .3, 20, 13.2, "hazard")
STOCK = 9
box("Stock", DARK, -13, 3, -13.5, 13, 3 + STOCK - 4, 13.5, "ribs")
for x, z, w, d, y, colour in ((-6, 5, 12, 14, 0, STEEL), (-6, 5, 11, 13, -1.4, GREY), (6.5, -4, 11, 16, -.6, GREY), (6.5, -4, 10, 14, -2, STEEL),
                              (6, 9, 8, 7, 0, GOLD), (-6.5, -8, 9, 8, -1, WHITE), (0, 1, 2, 24, -.4, BLACK)):
    centred("Stock", colour, w, 3 + STOCK - 4, 3 + STOCK + y, d, x=x, z=z)

# overhead store at the bay's rear, open on top for the crane's cables and closed by a curtain it pulls its loads through
box("Store", DARK, -44, 46, -103, 44, 48.5, -70)
box("Store", WHITE, -44, 48.5, -103, 44, 96, -101, "ribs")
for a, b in ((-45.5, -43.5), (43.5, 45.5)):
    box("Store", WHITE, a, 46, -103, b, 96, -70, "ribs")
    box("Store", WHITE, a - .5, 45.5, -70, b + .5, 97, -66.5, "hazard")
box("Store", WHITE, -43, 45.5, -70, 43, 48.5, -66.5, "hazard")
for a, b in ((-43, -5), (5, 43)):
    box("Store", DARK, a, 92, -70, b, 96, -67.5)
for side in (-1, 1):
    for y in (50, 88):
        box("Store", GREY, *(sorted((side * 45.5, side * 66))[0], y, -101, sorted((side * 45.5, side * 66))[1], y + 4, -97))
# crates either side of the hook's way
for x, z, w, y, h, d, colour, mark in ((-30, -86, 22, 48.5, 14, 24, GREY, "ribs"), (-29, -88, 18, 62.5, 11, 18, STEEL, "panel"), (-31, -88, 12, 73.5, 8, 12, GOLD, "panel"),
                                      (30, -88, 21, 48.5, 17, 22, STEEL, "ribs"), (31, -86, 17, 65.5, 12, 17, GREY, "panel"), (24, -75, 9, 48.5, 8, 9, GOLD, "panel")):
    centred("Store", colour, w, y, y + h, d, mark, x=x, z=z)
centred("Strip", BLACK, 7.4, -42, 0, .6)

# travelling crane; bridge and trolley at the runway's top, magnet's contact at 0, cable one block long
Y = 7.5
box("Bridge", WHITE, -58, Y, -3, 58, Y + 6, 3, "slots")
for side in (-1, 1):
    centred("Bridge", WHITE, 12, Y - .2, Y + 6.2, 7, "hazard", x=side * 62)
    centred("Bridge", DARK, 5, Y, Y + 5, 16, "ring", x=side * 68)
centred("Trolley", GREY, 12, Y - 3, Y - .1, 11)
centred("Trolley", WHITE, 9, Y - .1, Y + 7.5, 8.5, "panel")
for x in (-3, 3):
    for z in (-2, 2):
        centred("Cable", BLACK, .8, 0, 16, .8, x=x, z=z)
centred("Magnet", BLACK, 14, 0, 2, 11)
centred("Magnet", WHITE, 14, 2, 4, 11, "hazard")
centred("Magnet", WHITE, 9, 4, 6.5, 7)

# jack under the hull: pad on the floor, post one block long
centred("Pad", BLACK, 6, 0, 1.2, 6)
centred("Post", DARK, 2, 0, 16, 2)

# engines about their middle, along z, in ENGINES' sizes: V8 with a tan rocker cover each side; V12 power pack with its fans
centred("EngineSmall", DARK, 8, -7, -3.5, 14)
centred("EngineSmall", GREY, 10, -3.5, 2, 15, "ribs")
centred("EngineSmall", STEEL, 5, 2, 4.5, 11)
for side in (-1, 1):
    centred("EngineSmall", GOLD, 3, 2, 4, 13, x=side * 4.6)
    centred("EngineSmall", BLACK, 1.6, -2.5, .5, 12, x=side * 5.6)
centred("EngineSmall", BLACK, 5, 4.5, 7, 6)
box("EngineSmall", DARK, -3.5, -4, 7.5, 3.5, 3, 9.4, "ring")
centred("EngineSmall", STEEL, 5, -4, 1, 2.5, z=-8.4)
centred("EngineBig", DARK, 12, -8, -4, 24)
centred("EngineBig", GREY, 15, -4, 2.5, 18, "ribs", z=4)
centred("EngineBig", STEEL, 6, 2.5, 5, 16, z=4)
for side in (-1, 1):
    centred("EngineBig", GOLD, 4, 2.5, 5, 16, x=side * 5.4, z=4)
    centred("EngineBig", BLACK, 1.4, -2.5, 1, 15, x=side * 8.1, z=4)
centred("EngineBig", STEEL, 13, -4, 5, 8, "panel", z=-9.4)
for side in (-1, 1):
    centred("EngineBig", BLACK, 5.6, 5, 6.5, 5.6, x=side * 3.2, z=-9.4)
centred("EngineBig", BLACK, 5, 5, 8, 7, z=5)

FACES = {  # corner order: texture's top left, bottom left, bottom right, top right, seen from outside
    "n": ((0, 0, -1), 0, 1, lambda a, b: ((b[0], b[1], a[2]), (b[0], a[1], a[2]), (a[0], a[1], a[2]), (a[0], b[1], a[2]))),
    "s": ((0, 0, 1), 0, 1, lambda a, b: ((a[0], b[1], b[2]), (a[0], a[1], b[2]), (b[0], a[1], b[2]), (b[0], b[1], b[2]))),
    "w": ((-1, 0, 0), 2, 1, lambda a, b: ((a[0], b[1], a[2]), (a[0], a[1], a[2]), (a[0], a[1], b[2]), (a[0], b[1], b[2]))),
    "e": ((1, 0, 0), 2, 1, lambda a, b: ((b[0], b[1], b[2]), (b[0], a[1], b[2]), (b[0], a[1], a[2]), (b[0], b[1], a[2]))),
    "u": ((0, 1, 0), 0, 2, lambda a, b: ((a[0], b[1], a[2]), (a[0], b[1], b[2]), (b[0], b[1], b[2]), (b[0], b[1], a[2]))),
    "d": ((0, -1, 0), 0, 2, lambda a, b: ((a[0], a[1], b[2]), (a[0], a[1], a[2]), (b[0], a[1], a[2]), (b[0], a[1], b[2]))),
}


def shade(colour, by):
    return tuple(max(0, min(255, round(c * by))) for c in colour) + (255,)


def paint(w, h, colour, mark, face, rng):
    """One face: worn metal, lit top and left edge, dark foot and right edge, then its mark."""
    out = Image.new("RGBA", (w, h))
    px = out.load()
    for y in range(h):
        for x in range(w):
            by = 1 + rng.choice((-.035, 0, 0, 0, .03))
            if min(w, h) > 2:
                by *= 1.14 if y == 0 or x == 0 else .74 if y == h - 1 or x == w - 1 else 1
            px[x, y] = shade(colour, by)
    side = face in "nsew"
    if mark == "hazard" and side:
        for y in range(h):
            for x in range(w):
                px[x, y] = shade(YELLOW if (x + y) % 6 < 3 else BLACK, 1 + rng.choice((-.06, 0, .04)))
    elif mark == "ring" and face in "ew" and min(w, h) >= 5:
        for y in range(1, h - 1):
            for x in range(1, w - 1):
                if x in (1, w - 2) or y in (1, h - 2):
                    px[x, y] = shade(colour, .62)
    elif mark == "slots" and min(w, h) >= 4:
        flat, long = w > h, max(w, h)
        for start in range(3, long - 7, 11):
            for along in range(start, min(start + 7, long - 2)):
                for across in range(2, min(w, h) - 2):
                    px[(along, across) if flat else (across, along)] = shade(colour, .55 if across == 2 else .68)
    elif mark == "panel" and side:
        for x in range(2, w - 2):
            for y in range(2, h - 1):
                px[x, y] = shade(colour, 1.1 if y == 2 or x == 2 else .97)
        for x in range(4, w - 3):
            px[x, h // 2] = shade(colour, .55)
    elif mark == "ribs" and side:
        for x in range(1, w, 2):
            for y in range(1, h - 1):
                px[x, y] = shade(colour, .68)
    return out


def main():
    rng = random.Random(7)
    faces, patches = [], {}
    for name, boxes in parts.items():
        for colour, a, b, mark, wanted in boxes:
            for face in wanted:
                normal, across, up, corners = FACES[face]
                w, h = b[across] - a[across], b[up] - a[up]
                size = max(1, round(w)), max(1, round(h))
                key = size, colour, mark, face in "ew", face in "nsew"
                if key not in patches:
                    patches[key] = paint(*size, colour, mark, face, rng)
                faces.append((name, key, normal, corners(a, b)))
    # shelves, tallest first; one texel of bleed round each patch
    sheet, places, x, y, shelf = Image.new("RGBA", (WIDTH, HEIGHT)), {}, 0, 0, 0
    for key, patch in sorted(patches.items(), key=lambda p: (-p[1].height, -p[1].width, str(p[0]))):
        w, h = patch.size
        if x + w + 2 > WIDTH:
            x, y, shelf = 0, y + shelf, 0
        assert y + h + 2 <= HEIGHT and w + 2 <= WIDTH, "texture full"
        shelf = max(shelf, h + 2)
        sheet.paste(patch.resize((w + 2, h + 2), Image.NEAREST), (x, y))
        sheet.paste(patch, (x + 1, y + 1))
        places[key] = x + 1, y + 1, w, h
        x += w + 2
    used = y + shelf
    lines, current, n = ["# tools/vehicle_plant_model.py"], None, 0
    for name, key, normal, corners in faces:
        if name != current:
            lines.append(f"o {name}")
            current = name
        x, y, w, h = places[key]
        for corner, (u, v) in zip(corners, ((x, y), (x, y + h), (x + w, y + h), (x + w, y))):
            lines.append("v " + " ".join(f"{c / 16:.5f}" for c in corner))
            lines.append(f"vt {u / WIDTH:.6f} {1 - v / HEIGHT:.6f}")
        lines.append("vn {} {} {}".format(*normal))
        lines.append("f " + " ".join(f"{4 * n + i}/{4 * n + i}/{n + 1}" for i in (1, 2, 3, 4)))
        n += 1
    (ASSETS / "models/machine").mkdir(parents=True, exist_ok=True)
    (ASSETS / "textures/machine").mkdir(parents=True, exist_ok=True)
    (ASSETS / "models/machine/vehicle_plant.obj").write_text("\n".join(lines) + "\n")
    sheet.save(ASSETS / "textures/machine/vehicle_plant.png")
    print(n, "faces,", len(patches), "patches, used height", used)


if __name__ == "__main__":
    main()
