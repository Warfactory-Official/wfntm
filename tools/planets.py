#!/usr/bin/env python3
"""Writes src/main/resources/datapacks/planets and the planets' colours from space: NTM: Space's bodies as Empyrean's.

Each planet's ground is Minecraft 1.7's own formula, as NTM: Space uses it (a height and a roughness a biome), with
biomes and heights read from the same noises so they agree. Run from the project folder after changing the table.
"""
import json
import pathlib
import shutil

ROOT = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources"
PACK = ROOT / "datapacks/planets"

# Value of the biome noise below which 0, 5, 10 .. 100 % of it lies (measured over 400,000 points)
SPREAD = [-3, -.868, -.679, -.552, -.448, -.360, -.280, -.207, -.136, -.068, 0, .066, .133, .203, .278, .357, .447, .550, .678, .865, 3]


def below(share):
    at = min(max(share, 0), 1) * 20
    i = min(int(at), 19)
    return round(SPREAD[i] + (SPREAD[i + 1] - SPREAD[i]) * (at - i), 4)


# biomes along the first noise: name, height, roughness, share (measured on NTM: Space's own planets).
# odd: a biome in part of another's place. river: height, share, the biomes it leaves alone; named if it is a biome.
# craters: chance, least and most radius, as Space's. scale: how fast the biomes change.
PLANETS = {
    "ike": dict(stone="ntmspace:ike_stone", sea="minecraft:air", flat=(.325, .05)),
    "minmus": dict(stone="ntmspace:minmus_stone", sea="ntmspace:minmus_smooth", scale=2.2,
                   biomes=[("basins", -1, .02, .512), ("hills", .325, .08, .488)], craters=[(5, 6, 24), (96, 64, 128)]),
    "dres": dict(stone="ntmspace:dres_rock", sea="minecraft:air", scale=2.2,
                 biomes=[("canyon", -1, .34, .512), ("plains", .625, .04, .488)], craters=[(6, 8, 32), (64, 96, 128)]),
    "moho": dict(stone="ntmspace:moho_stone", sea="minecraft:lava", scale=1.9,
                 biomes=[("lava_sea", -.8, .01, .275), ("basalt", 0, .224, .133), ("plateau", .255, .432, .285), ("crag", .275, .666, .307)],
                 river=(None, -.5, .03, ["lava_sea"]), craters=[(6, 8, 32), (64, 96, 128)]),
    "duna": dict(stone="ntmspace:duna_rock", sea="minecraft:air", scale=.46,
                 biomes=[("lowlands", -.6, .01, .132), ("plains", .125, .05, .151), ("polar", .425, .05, .143), ("hills", .525, .51, .154),
                         ("polar_hills", .725, .8, .42)], river=(None, -.5, .03, ["lowlands"])),
    "eve": dict(stone="ntmspace:eve_rock", sea="ntmspace:mercury_block", scale=1.1,
                biomes=[("ocean", -.6, .01, .35), ("plains", .125, .05, .38), ("mountains", .525, .4, .27)],
                odd=("plains", "seismic_plains", .27, .3, .086), river=("river", -.7, .02, ["ocean"])),
    "laythe": dict(stone="minecraft:stone", sea="minecraft:water", scale=1.8,
                   biomes=[("ocean", -1.8, .24, .287), ("coast", -.4, .01, .483), ("islands", .256, .05, .23)],
                   odd=("coast", "polar", -.1, .05, .08)),
    "tekto": dict(stone="hbm:basalt", sea="ntmspace:ccl_block", scale=.92,
                  biomes=[("polyvinyl_plains", .125, .05, .275), ("vinyl_sands", .425, .3, .21), ("forest", .425, .3, .26),
                          ("halogen_hills", .525, .4, .255)], river=("tetrachloric_river", -.7, .026, ["polyvinyl_plains"])),
    # the Mun keeps the shape it was given first: broad seas and highlands
    "mun": dict(stone="ntmspace:moon_rock", sea="hbm:basalt", sea_level=64, craters=[(6, 8, 32), (64, 96, 128)]),
}

# Space's bodies in Empyrean's scale, where Earth's 600 km are 69,099 blocks and its orbit 500 million. Moons' orbits are
# shortened where Empyrean's frame round a planet (4.99 million blocks) would not hold them.
# km radius, mass, orbit (million km of the sun, or blocks of a planet), seconds a turn, colour, slot
KERBIN_ORBIT, KERBIN_YEAR = 13599840, 9203545
BODIES = {
    "moho": dict(km=250, mass=2.5263314e21, orbit=5263138, turn=210000, phase=.62, slot=6, color=[.4863, .4, .3456]),
    "eve": dict(km=700, mass=1.2243980e23, orbit=9832684, turn=80500, phase=.18, slot=5, color=[.408, .298, .553],
                air=dict(height=3000, scale_height=600, rayleigh=[.13, .075, .19], mie=.09, density=5)),
    "duna": dict(km=320, mass=4.5154270e21, orbit=20726155, turn=65517.859, phase=.07, slot=3, color=[.6471, .2824, .1608],
                 air=dict(height=1400, scale_height=280, rayleigh=[.075, .042, .022], mie=.05, density=.1)),
    "ike": dict(km=130, mass=2.7821615e20, parent="duna", blocks=369000, turn=65517.862, period=65517.862, phase=.35, slot=4, color=[.533, .502, .526]),
    "dres": dict(km=138, mass=3.2190937e20, orbit=40839348, turn=34800, phase=.8, slot=7, color=[.318, .306, .318]),
    "minmus": dict(km=60, mass=2.6457580e19, parent="earth", blocks=4700000, turn=40400, period=1077311, phase=.4, slot=2, color=[.6, .882, .764]),
    "jool": dict(km=6000, orbit=68773560, phase=.45, color=[.4588, .6784, .3059]),
    "laythe": dict(km=500, mass=2.9397311e22, parent="jool", blocks=3130000, turn=52980.879, period=52980.879, phase=.2, slot=8,
                   color=[.388, .384, .851],
                   air=dict(height=1800, scale_height=360, rayleigh=[.06, .085, .24], mie=.03, density=.6, breathable=True)),
    "sarnus": dict(km=5300, orbit=125798522, phase=.72, color=[1, .6862, .5882]),
    "tekto": dict(km=480, mass=2.883e21, parent="sarnus", blocks=4700000, turn=57915, period=666154, phase=.6, slot=9, color=[.357, .47, .313],
                  air=dict(height=2600, scale_height=520, rayleigh=[.055, .15, .1], mie=.08, density=1.5)),
}

# land and "sea" from space, the blocks' own colours
COLORS = {
    "mun": ("#A1A1A1", "#4F4F4F"), "ike": ("#838382",), "minmus_hills": ("#B1C4B3", "#94BB9B"), "minmus_basins": ("#94BB9B", "#94BB9B"),
    "dres_plains": ("#5F5D5D",), "dres_canyon": ("#4A4848",),
    "moho_crag": ("#725F4E", "#D45A12"), "moho_basalt": ("#4F4F4F", "#D45A12"), "moho_lava_sea": ("#675443", "#B8480E"), "moho_plateau": ("#7A6653", "#D45A12"),
    "duna_plains": ("#95422B",), "duna_lowlands": ("#6B3526",), "duna_polar": ("#D8C4BA",), "duna_hills": ("#8A4A32",), "duna_polar_hills": ("#C9A898",),
    "eve_plains": ("#924085", "#8E8A96"), "eve_mountains": ("#6E3F86", "#8E8A96"), "eve_ocean": ("#924085", "#8E8A96"),
    "eve_seismic_plains": ("#4E4587", "#8E8A96"), "eve_river": ("#924085", "#8E8A96"),
    "laythe_islands": ("#594539", "#5B209A"), "laythe_ocean": ("#594539", "#160F8A"), "laythe_polar": ("#E4ECF2", "#2A2F9A"), "laythe_coast": ("#594539", "#1F1A92"),
    "tekto_polyvinyl_plains": ("#26352C", "#2D5E51"), "tekto_halogen_hills": ("#35403A", "#2D5E51"), "tekto_tetrachloric_river": ("#B9B49A", "#2D5E51"),
    "tekto_forest": ("#1D2A22", "#2D5E51"), "tekto_vinyl_sands": ("#B9B49A", "#2D5E51"),
}


def add(a, b):
    return {"type": "minecraft:add", "argument1": a, "argument2": b}


def mul(a, b):
    return {"type": "minecraft:mul", "argument1": a, "argument2": b}


def noise(name, scale=1.0):
    return {"type": "minecraft:noise", "noise": name, "xz_scale": scale, "y_scale": 0.0}


def flat(function):
    return {"type": "wfntm:column_cache", "argument": function}


def spline(coordinate, points):
    """points: (from, to, value) in order; the ramps between them are smooth"""
    out = []
    for start, end, value in points:
        value = value if isinstance(value, dict) else round(value, 4)
        out += [{"location": round(at, 4), "derivative": 0, "value": value} for at in ([start] if start == end else [start, end])]
    return {"coordinate": coordinate, "points": out}


def ground(planet):
    """height and steepness as functions, the climate that picks the biomes, and the biomes in it"""
    def shape(root, rough):
        return 63.75 + 17 * root, .75 / (.9 * rough + .1)

    if "biomes" not in planet:
        return *shape(*planet["flat"]), 0, 0, 0, None
    scale = planet["scale"]
    first, second, third = noise("wfntm:planet_biomes", scale), noise("wfntm:planet_places", scale), noise("wfntm:planet_rivers", scale * .3)
    ramp = .07 * min(1.6, scale)
    edges, at = [-2], 0
    for biome in planet["biomes"]:
        at += biome[3]
        edges.append(below(at))
    edges[-1] = 2
    everywhere = [-2, 2]
    rivers = planet.get("river")
    half = below(.5 + rivers[2] / 2) if rivers else 0
    odd = planet.get("odd")
    rare = below(1 - odd[4]) if odd else 0
    entries = []

    def entry(name, t, h, r):
        entries.append((name, dict(temperature=t, humidity=h, weirdness=r, continentalness=0, erosion=0, depth=0, offset=0)))

    for i, (name, *_) in enumerate(planet["biomes"]):
        t = edges[i:i + 2]
        river = rivers and rivers[0] and name not in rivers[3]
        for r in ([[-2, -half], [half, 2]] if river else [everywhere]):
            if odd and odd[0] == name:
                entry(name, t, [-2, rare], r)
                entry(odd[1], t, [rare, 2], r)
            else:
                entry(name, t, everywhere, r)
        if river:
            entry(rivers[0], t, everywhere, [-half, half])

    def function(which):
        def along(replaced, river):
            points = []
            for i, (name, root, rough, _) in enumerate(planet["biomes"]):
                if replaced and odd[0] == name:
                    root, rough = odd[2:4]
                if river and name not in rivers[3]:
                    root, rough = rivers[1], 0
                points.append([edges[i] + ramp / 2, edges[i + 1] - ramp / 2, shape(root, rough)[which]])
            for a, b in zip(points, points[1:]):
                if a[1] < a[0]:
                    a[0] = a[1] = (a[0] + a[1]) / 2
            return spline(first, points)

        land = along(False, False)
        if odd:
            land = spline(second, [(-2, rare - ramp / 2, land), (rare + ramp / 2, 2, along(True, False))])
        if rivers:
            wide = half + ramp / 2
            land = spline(third, [(-2, -wide, land), (-half / 2, half / 2, along(False, True)), (wide, 2, land)])
        return flat({"type": "minecraft:spline", "spline": land})

    return function(0), function(1), first, second, third if rivers and rivers[0] else 0, entries


def settings(name, planet):
    craters = 0
    for chance, least, most in planet.get("craters", []):
        one = {"type": "wfntm:craters", "noise": "minecraft:continentalness", "chance": chance, "least": least, "most": most}
        craters = add(craters, one) if craters else one
    down = {"type": "minecraft:y_clamped_gradient", "from_y": 0, "to_y": 320, "from_value": 0, "to_value": -320}
    first = second = third = 0
    if name == "mun":
        height = flat(add(68, add(mul(14, noise("minecraft:continentalness")), mul(3, noise("minecraft:surface")))))
        density = add(height, down)
        biomes = None
    else:
        height, steep, first, second, third, biomes = ground(planet)
        # 1.7's slow height noise: a few blocks
        height = flat(add(height, add(.5, mul(1.5, noise("minecraft:surface", .25)))))
        # 1.7 samples all of it in cells of 4 x 8 blocks, but two faces' cells do not line up: what is lost between them
        # would stand as cliffs along every edge. So the height is exact, and the roughness has no octaves finer than cells
        rough = {"type": "minecraft:noise", "noise": "wfntm:planet_ground", "xz_scale": .67, "y_scale": .335}
        density = add({"type": "minecraft:interpolated", "argument": mul(63, rough)}, mul(4, {"type": "minecraft:quarter_negative", "argument": mul(steep, add(height, down))}))
    above = mul(1 / 64, add(height, down))
    return biomes, {
        "sea_level": planet.get("sea_level", 63), "disable_mob_generation": False, "aquifers_enabled": False, "ore_veins_enabled": False,
        "legacy_random_source": False, "default_block": {"Name": planet["stone"]}, "default_fluid": block(planet["sea"]),
        "noise": {"min_y": 0, "height": 320, "size_horizontal": 1, "size_vertical": 2},
        "noise_router": {
            # not a barrier: how deep craters cut (PlanetGenerator)
            "barrier": craters,
            "fluid_level_floodedness": 0, "fluid_level_spread": 0, "lava": 0,
            "temperature": first, "vegetation": second, "continents": 0, "erosion": 0, "depth": above, "ridges": third,
            "vein_toggle": 0, "vein_ridged": 0, "vein_gap": 0,
            "initial_density_without_jaggedness": add(above, flat(mul(-1 / 64, craters))) if craters else above,
            "final_density": density},
        "spawn_target": [], "surface_rule": {"type": "minecraft:sequence", "sequence": []}}


def block(name):
    fluid = name in ("minecraft:water", "minecraft:lava", "ntmspace:mercury_block", "ntmspace:ccl_block")
    return {"Name": name, "Properties": {"level": "0"}} if fluid else {"Name": name}


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=1) + "\n")


def year(orbit):
    return KERBIN_YEAR * (orbit / KERBIN_ORBIT) ** 1.5


def blocks(km):
    """a cube's face, in whole chunks, and the radius that goes with it"""
    face = round(100000 * km / 600 / 16) * 16
    return face, round(face * 69099 / 100000)


def main():
    shutil.rmtree(PACK, ignore_errors=True)
    write(PACK / "pack.mcmeta", {"pack": {"pack_format": 48, "description": "NTM: Space's planets for Empyrean"},
                                 "filter": {"block": [{"namespace": "spacemod", "path": "dimension/moon\\.json"}]}})
    for name in ("planet_biomes", "planet_places", "planet_rivers"):
        # wide regions, and Space's small ones in them
        write(PACK / f"data/wfntm/worldgen/noise/{name}.json", {"firstOctave": -12, "amplitudes": [1.5, 0, 0, 0, 0, 32, 32]})
    write(PACK / "data/wfntm/worldgen/noise/planet_ground.json", {"firstOctave": -7, "amplitudes": [1, 1, 1, 1]})
    for name, planet in PLANETS.items():
        biomes, noises = settings(name, planet)
        write(PACK / f"data/wfntm/worldgen/noise_settings/{name}.json", noises)
        source = {"type": "minecraft:fixed", "biome": f"ntmspace:{name}"} if not biomes else {
            "type": "minecraft:multi_noise", "biomes": [{"biome": f"ntmspace:{name}_{biome}", "parameters": at} for biome, at in biomes]}
        write(PACK / f"data/ntmspace/dimension/{name}.json", {"type": f"ntmspace:{name}", "generator": {
            "type": "wfntm:planet", "body": name, "biome_source": source, "settings": f"wfntm:{name}",
            "planet": {"face_size": 25008 if name == "mun" else blocks(BODIES[name]["km"])[0]}}})
        write(PACK / f"data/ntmspace/dimension_type/{name}.json", {
            "ultrawarm": False, "natural": True, "coordinate_scale": 1.0, "has_skylight": True, "has_ceiling": False, "ambient_light": 0.0,
            "monster_spawn_light_level": 0, "monster_spawn_block_light_limit": 0, "piglin_safe": False, "bed_works": True,
            "respawn_anchor_works": False, "has_raids": True, "logical_height": 320, "min_y": 0, "height": 320,
            "infiniburn": "#minecraft:infiniburn_overworld", "effects": f"ntmspace:{name}"})
    body = PACK / "data"
    write(body / "spacemod/spacemod/celestial_body/moon.json", {
        "parent": "spacemod:earth", "orbit": {"radius": 4000000, "period": 180000, "phase": .90625}, "dimension": "ntmspace:mun", "radius": 17280,
        "day": {"length": 72000, "noon": 6000}, "gravity": .166, "oblateness": .0002, "slot": 1, "color": [.55, .55, .53]})
    for name, on in BODIES.items():
        parent = on.get("parent")
        orbit = BODIES[parent]["orbit"] if parent in BODIES else on.get("orbit", KERBIN_ORBIT)
        to = {"parent": "spacemod:sun" if not parent else "spacemod:earth" if parent == "earth" else f"ntmspace:{parent}",
              "orbit": {"radius": on["blocks"], "period": round(on["period"] * 10 / 9)} if parent else {
                  "radius": round(500e6 * orbit / KERBIN_ORBIT), "period": round(2880000 * year(orbit) / KERBIN_YEAR)}}
        to["orbit"]["phase"] = on["phase"]
        to["radius"] = blocks(on["km"])[1]
        to["color"] = on["color"]
        if "slot" in on:
            to |= {"dimension": f"ntmspace:{name}", "slot": on["slot"],
                   # noon to noon: its turn, and what its year adds
                   "day": {"length": round(on["turn"] / (1 - on["turn"] / year(orbit)) * 10 / 9), "noon": 6000},
                   "gravity": round(6.674e-11 * on["mass"] / (on["km"] * 1000) ** 2 / 9.81, 3)}
        if "air" in on:
            to["atmosphere"] = {"breathable": False} | on["air"]
        write(body / f"ntmspace/spacemod/celestial_body/{name}.json", to)
    colors = ROOT / "assets/ntmspace/planet_colors"
    shutil.rmtree(colors, ignore_errors=True)
    for name, color in COLORS.items():
        write(colors / f"{name}.json", dict(zip(("land", "water"), color)))


main()
