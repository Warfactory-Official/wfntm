"""NTM recipes for CombinedAssault's vehicles, written into src/main/resources/data/wfntm/recipe.

usage: python3 tools/vehicle_recipes.py

- PARTS: vehicle parts, by NTM's assembly machine.
- GROUND: the Vehicle Assembly Plant (wfntm:vehicle_assembly), from those parts.
- OTHER: too big for its bed or nothing CombinedAssault can show being built: NTM's assembly machine makes the spawn item.
"""
import json
import pathlib
import shutil

OUT = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/data/wfntm/recipe"


def steel(shape, count):
    return {"material": "steel", "shape": shape, "count": count}


def item(name, count=1):
    return {"ingredient": name, "count": count}


PLATES, CAST = "#c:plates/steel", "castplate"
RUBBER, MOTOR, DESH = "#c:ingots/any_rubber", "hbm:motor", "hbm:motor_desh"
BASIC, ADVANCED, CONTROL = "hbm:circuit_basic", "hbm:circuit_advanced", "hbm:circuit_controller"
DIESEL, COMBUSTION, TURBINE = "hbm:machine_diesel", "hbm:machine_combustion_engine", "hbm:turbine_tungsten"
ALUMINIUM, TITANIUM, GUN, CRT = "#c:plates/aluminium", "#c:plates/titanium", "#c:mechanisms/weaponsteel", "hbm:crt_display"

DURA = "#c:plates/dura_steel"


def part(name, count=1):
    return item(f"wfntm:vehicle_{name}", count)


# ticks, HE per tick, materials
PARTS = {
    "frame_steel": (200, 100, [item(PLATES, 8), steel(CAST, 4), item(MOTOR)]),
    "wheel": (100, 100, [item(PLATES), item(RUBBER, 2)]),
    "track_steel": (200, 100, [item(PLATES, 8), item(RUBBER, 6)]),
    "engine_steel": (300, 100, [item(PLATES, 16), item(DIESEL)]),
    "cockpit_steel": (200, 100, [item(PLATES, 4), item(MOTOR), item(BASIC, 2)]),
    "weapons_steel": (300, 100, [item(PLATES, 8), item(MOTOR), item(ADVANCED, 2), item(GUN, 2)]),
    "frame_dura_steel": (400, 250, [steel(CAST, 8), item(DURA, 4)]),
    "track_dura_steel": (400, 250, [item(DURA, 4), item(RUBBER, 8)]),
    "engine_dura_steel": (600, 250, [item(DURA, 8), item(DESH), item(COMBUSTION)]),
    "cockpit_dura_steel": (400, 250, [item(DURA, 4), item(DESH), item(ADVANCED, 2), item(CRT)]),
    "weapons_dura_steel": (600, 250, [item(DURA, 4), item(DESH, 2), item(ADVANCED, 4), item(GUN, 4)]),
    "barrel": (400, 250, [steel("pipe", 8), item(GUN, 2)]),
    "armour": (200, 250, [steel(CAST, 4)]),
}
APC = [part("frame_steel", 4), part("engine_dura_steel"), part("cockpit_steel"), part("weapons_steel")]

# vehicles, ticks, HE per tick, parts
GROUND = {
    "light": ("fennek humvee toyota_land_cruiser_79 toyota_technical toyota_technical_bmp1", 1200, 500,
              [part("frame_steel"), part("wheel", 4), part("engine_steel"), part("cockpit_steel")]),
    "truck": ("kamaz4310 kamaz_tanker ural_4320", 1800, 500,
              [part("frame_steel", 2), part("wheel", 6), part("engine_steel"), part("cockpit_steel")]),
    "truck_8x8": ("m983", 1800, 500,
                  [part("frame_steel", 2), part("wheel", 8), part("engine_steel"), part("cockpit_steel")]),
    "apc": ("armored_dozer bmp2 bob_semple m113 tunnelbore", 2400, 1000,
            [*APC, part("track_steel", 2)]),
    "apc_6x6": ("m142", 2400, 1000, [*APC, part("wheel", 6)]),
    "apc_8x8": ("centauro m1129", 2400, 1000, [*APC, part("wheel", 8)]),
    "tank": ("gepard leopard_2a4 m1a2 merkava pzh_2000 t84 t90 tos1m", 3600, 2500,
             [part("frame_dura_steel", 2), part("track_dura_steel", 2), part("engine_dura_steel"), part("cockpit_dura_steel"),
              part("weapons_dura_steel"), part("barrel"), part("armour", 4)]),
    "walker": ("walker_biped walker_quad", 3000, 2500,
               [part("frame_dura_steel", 2), part("engine_dura_steel"), part("cockpit_dura_steel"), part("weapons_dura_steel"),
                item(DESH, 4), item(ADVANCED, 2)]),
}
OTHER = {
    "drone": ("amazog mavic", 200, 100, [item(ALUMINIUM, 8), item(MOTOR, 4), item(BASIC, 2)]),
    "walker": ("walker_spider", 3000, 2500,
               [steel(CAST, 32), item("#c:plates/dura_steel", 48), item(DESH, 16), item(ADVANCED, 12), item(GUN, 8), item(CRT),
                item(COMBUSTION, 2)]),
    "helicopter": ("ah64d ah_6 ch47 ka52 mh60l mi24 uh1d w3", 2400, 1000,
                   [item(ALUMINIUM, 64), item(TITANIUM, 16), item(DESH, 4), item(TURBINE, 2), item(ADVANCED, 6), item(CRT)]),
    "plane": ("a10 av8b f16c f22a f35a mq9 mv22 rafale su33 su47 tornado", 3600, 2500,
              [item(ALUMINIUM, 64), item(TITANIUM, 48), item(DESH, 4), item(TURBINE, 4), item(ADVANCED, 12), item(CRT, 2)]),
    "large_plane": ("b2a c130j c5 tu95ms", 6000, 5000,
                    [item(ALUMINIUM, 64), item(ALUMINIUM, 64), item(TITANIUM, 64), item(DESH, 8), item(TURBINE, 8), item(CONTROL, 2),
                     item(CRT, 4)]),
    "boat": ("lcac narcosub riverine", 1200, 500,
             [item(PLATES, 64), item(RUBBER, 16), item(MOTOR, 4), item(BASIC, 4), item(DIESEL, 2)]),
    "ship": ("kilo meko_a200 osa visby", 6000, 5000,
             [steel("weldedplate", 32), steel(CAST, 64), item(DESH, 16), item(ADVANCED, 16), item(GUN, 16), item(CRT, 4),
              item(COMBUSTION, 4)]),
    "carrier": ("nimitz", 12000, 25000,
                [steel("weldedplate", 64), steel("weldedplate", 64), steel(CAST, 64), item(DESH, 32), item(CONTROL, 8), item(GUN, 16),
                 item(CRT, 8), item("hbm:machine_large_turbine", 4)]),
}
SYSTEM = {"helicopter": "aircraft", "plane": "aircraft", "large_plane": "aircraft"}


def write(kind, name, order, vehicle, ticks, power, parts, system=None):
    folder = OUT / kind.split(":")[1]
    recipe = {
        "type": kind, "name": f"wfntm.vehicle.{vehicle}", "input_items": parts,
        "output_items": [{"id": "combinedassault:vehicle_spawn_item", "components": {
            "minecraft:custom_data": {"CombinedAssaultId": f"combinedassault:{vehicle}"}}}],
        "duration": ticks, "power": power, "order": order,
    }
    if system:
        recipe = {"neoforge:conditions": [{"type": "wflib:system", "system": f"combinedassault:{system}"}], **recipe}
    folder.mkdir(parents=True, exist_ok=True)
    (folder / f"{vehicle}.json").write_text(json.dumps(recipe, indent=2) + "\n")


for kind, table, order in (("wfntm:vehicle_assembly", GROUND, 0), ("hbm:assembly_machine", OTHER, 200_000)):
    shutil.rmtree(OUT / kind.split(":")[1], ignore_errors=True)
    for name, (vehicles, ticks, power, parts) in table.items():
        for vehicle in vehicles.split():
            write(kind, name, order, vehicle, ticks, power, parts, SYSTEM.get(name))
            order += 1

for order, (name, (ticks, power, materials)) in enumerate(PARTS.items(), 199_900):
    (OUT / f"assembly_machine/vehicle_{name}.json").write_text(json.dumps({
        "type": "hbm:assembly_machine", "name": f"wfntm.vehicle_{name}", "input_items": materials,
        "output_items": [f"wfntm:vehicle_{name}"], "duration": ticks, "power": power, "order": order}, indent=2) + "\n")

(OUT / "assembly_machine/vehicle_plant.json").write_text(json.dumps({
    "type": "hbm:assembly_machine", "name": "wfntm.vehicle_plant",
    "input_items": [item("#c:concretes", 64), steel(CAST, 16), item("hbm:steel_beam", 16), item(MOTOR, 8), item(ADVANCED, 4),
                    item("hbm:machine_assembly_machine", 2)],
    "output_items": ["wfntm:vehicle_plant"], "duration": 1200, "power": 100, "order": 199_999}, indent=2) + "\n")
