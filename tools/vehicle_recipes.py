"""NTM recipes for CombinedAssault's vehicles, written into src/main/resources/data/wfntm/recipe.

usage: python3 tools/vehicle_recipes.py

- PARTS: vehicle parts (icons: tools/vehicle_parts.py), by NTM's assembly machine.
- GROUND: the Vehicle Assembly Plant (wfntm:vehicle_assembly), from those parts.
- AIRCRAFT: the Aircraft Assembly Hall (wfntm:aircraft_assembly), likewise.
- OTHER: too big for either or nothing CombinedAssault can show being built: NTM's assembly machine makes the spawn item.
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


GLASS, WELDED = "#c:glass_panes", "weldedplate"


def cast(metal, count):
    return {"material": metal, "shape": CAST, "count": count}


# ticks' factor, HE per tick, n plates of it (Technetium Steel has none: cast ones, three plates each), motor, circuit, engine
METALS = {
    "steel": (1, 100, lambda n: item(PLATES, n), MOTOR, BASIC, DIESEL),
    "aluminium": (1, 100, lambda n: item(ALUMINIUM, n), MOTOR, BASIC, DIESEL),
    "titanium": (2, 250, lambda n: item(TITANIUM, n), DESH, ADVANCED, COMBUSTION),
    "dura_steel": (2, 250, lambda n: item(DURA, n), DESH, ADVANCED, COMBUSTION),
    "desh": (3, 500, lambda n: item("hbm:plate_desh", n), DESH, ADVANCED, COMBUSTION),
    "tcalloy": (4, 1000, lambda n: cast("tcalloy", -(-n // 3)), DESH, ADVANCED, COMBUSTION),
}


def parts(metal):
    """Ticks, HE per tick and materials of each part in a metal."""
    slow, power, plates, motor, circuit, engine = METALS[metal]
    made = {
        "frame": (200, [plates(4), steel(CAST, 8)]),
        "track": (200, [plates(4), item(RUBBER, 8)]),
        "wheel": (100, [plates(1), item(RUBBER, 2)]),
        "leg": (200, [plates(2), item(motor)]),
        "engine": (300, [plates(8), item(motor), item(engine)]),
        "cockpit": (200, [plates(4), item(motor), item(circuit, 2), item(CRT)]),
        "weapons": (300, [plates(4), item(motor, 2), item(ADVANCED, 4), item(GUN, 4)]),
        "launcher": (300, [plates(8), item(motor, 2), item(ADVANCED, 4), item(GUN, 2)]),
        "barrel": (200, [plates(8), item(GUN, 2)]),
        "armour": (100, [cast(metal, 4)]),
        "airframe": (300, [plates(16)]),
        "wing": (200, [plates(12)]),
        "canopy": (200, [plates(4), item(GLASS, 4), item(circuit, 2), item(CRT)]),
        "rotor": (200, [plates(8), item(motor)]),
        "jet_engine": (300, [plates(8), item(motor), item(TURBINE)]),
        "hull": (400, [cast(metal, 8), steel(WELDED, 4)]),
        "propeller": (200, [plates(4), item(motor)]),
    }
    if metal == "steel":  # the first ones: simpler, for light vehicles
        made |= {
            "frame": (200, [plates(8), steel(CAST, 4), item(MOTOR)]),
            "track": (200, [plates(8), item(RUBBER, 6)]),
            "engine": (300, [plates(16), item(DIESEL)]),
            "cockpit": (200, [plates(4), item(MOTOR), item(BASIC, 2)]),
            "weapons": (300, [plates(8), item(MOTOR), item(ADVANCED, 2), item(GUN, 2)]),
            "launcher": (300, [plates(8), item(MOTOR), item(ADVANCED, 3), item(GUN)]),
            "barrel": (400, [steel("pipe", 8), item(GUN, 2)]),
        }
    return {f"{name}_{metal}": (ticks * slow, power, materials) for name, (ticks, materials) in made.items()}


PARTS = {name: made for metal in METALS for name, made in parts(metal).items()}
CAR = [part("engine_steel"), part("cockpit_steel")]
APC = [part("frame_steel", 4), part("engine_dura_steel"), part("cockpit_steel")]
TANK = [part("frame_dura_steel", 2), part("track_dura_steel", 2), part("engine_dura_steel"), part("cockpit_dura_steel"),
        part("armour_steel", 4)]
WALKER = [part("frame_dura_steel", 2), part("engine_dura_steel"), part("cockpit_dura_steel"), part("weapons_dura_steel"), item(ADVANCED, 2)]

# vehicles, ticks, HE per tick, parts
GROUND = {
    "light": ("fennek humvee toyota_land_cruiser_79 toyota_technical toyota_technical_bmp1", 1200, 500,
              [part("frame_steel"), part("wheel_steel", 4), *CAR]),
    "truck": ("kamaz4310 kamaz_tanker ural_4320", 1800, 500, [part("frame_steel", 2), part("wheel_steel", 6), *CAR]),
    "truck_8x8": ("m983", 1800, 500, [part("frame_steel", 2), part("wheel_steel", 8), *CAR]),
    "apc": ("armored_dozer bmp2 bob_semple m113 tunnelbore", 2400, 1000, [*APC, part("weapons_steel"), part("track_steel", 2)]),
    "apc_6x6": ("m142", 2400, 1000, [*APC, part("launcher_steel"), part("wheel_steel", 6)]),
    "apc_8x8": ("centauro m1129", 2400, 1000, [*APC, part("weapons_steel"), part("wheel_steel", 8)]),
    "tank": ("gepard leopard_2a4 m1a2 merkava pzh_2000 t84 t90", 3600, 2500,
             [*TANK, part("weapons_dura_steel"), part("barrel_steel")]),
    "tank_launcher": ("tos1m", 3600, 2500, [*TANK, part("launcher_dura_steel")]),
    "walker_biped": ("walker_biped", 3000, 2500, [*WALKER, part("leg_dura_steel", 2), item(DESH, 2)]),
    "walker_quad": ("walker_quad", 3000, 2500, [*WALKER, part("leg_dura_steel", 4)]),
}
AIRCRAFT = {
    "helicopter": ("ah64d ah_6 ch47 ka52 mh60l mi24 uh1d w3", 2400, 1000,
                   [part("airframe_aluminium", 3), part("rotor_aluminium", 2), part("canopy_aluminium"), part("jet_engine_titanium", 2),
                    item(ADVANCED, 4)]),
    "plane": ("a10 av8b mq9", 3600, 2500,
              [part("airframe_aluminium", 3), part("wing_aluminium", 2), part("canopy_aluminium"), part("jet_engine_titanium", 4),
               item(ADVANCED, 10)]),
    "fast_plane": ("f16c f22a f35a rafale su33 su47 tornado", 3600, 2500,
                   [part("airframe_aluminium", 2), part("airframe_titanium"), part("wing_titanium", 2), part("canopy_titanium"),
                    part("jet_engine_titanium", 4), item(ADVANCED, 10)]),
}
OTHER = {
    "drone": ("amazog mavic", 200, 100, [item(ALUMINIUM, 8), item(MOTOR, 4), item(BASIC, 2)]),
    "walker": ("walker_spider", 3000, 2500,
               [part("frame_tcalloy", 2), part("leg_tcalloy", 8), part("engine_dura_steel", 2), part("cockpit_dura_steel"),
                part("weapons_dura_steel", 2), part("armour_steel", 4)]),
    "tiltrotor": ("mv22", 3600, 2500,
              [part("airframe_aluminium", 3), part("wing_aluminium", 2), part("canopy_aluminium"), part("jet_engine_titanium", 4),
               item(ADVANCED, 10)]),
    "large_plane": ("c130j c5 tu95ms", 6000, 5000,
                    [part("airframe_aluminium", 6), part("wing_aluminium", 4), part("canopy_aluminium", 2),
                     part("jet_engine_titanium", 8), item(CONTROL, 2), item(CRT, 2)]),
    "stealth_bomber": ("b2a", 6000, 5000,
                       [part("airframe_tcalloy", 2), part("airframe_aluminium", 2), part("wing_titanium", 4), part("canopy_titanium", 2),
                        part("jet_engine_titanium", 8), item(CONTROL, 2), item(CRT, 2)]),
    "boat": ("lcac narcosub riverine", 1200, 500,
             [part("hull_steel", 2), part("engine_steel", 2), part("propeller_steel", 2), item(RUBBER, 16), item(BASIC, 4)]),
    "ship": ("kilo meko_a200 osa visby", 6000, 5000,
             [part("hull_steel", 8), part("engine_desh", 4), part("weapons_desh", 4), part("propeller_steel", 2), item(CRT, 4)]),
    "carrier": ("nimitz", 12000, 25000,
                [part("hull_steel", 14), part("hull_tcalloy", 2), part("weapons_desh", 4), part("propeller_dura_steel", 4),
                 item("hbm:machine_large_turbine", 4), item(CONTROL, 8), item(DESH, 20), item(CRT, 8)]),
}
SYSTEM = dict.fromkeys((*AIRCRAFT, "tiltrotor", "large_plane", "stealth_bomber"), "aircraft")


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


for kind, table, order in (("wfntm:vehicle_assembly", GROUND, 0), ("wfntm:aircraft_assembly", AIRCRAFT, 0), ("hbm:assembly_machine", OTHER, 200_000)):
    shutil.rmtree(OUT / kind.split(":")[1], ignore_errors=True)
    for name, (vehicles, ticks, power, parts) in table.items():
        for vehicle in vehicles.split():
            write(kind, name, order, vehicle, ticks, power, parts, SYSTEM.get(name))
            order += 1

for order, (name, (ticks, power, materials)) in enumerate(PARTS.items(), 199_800):
    (OUT / f"assembly_machine/vehicle_{name}.json").write_text(json.dumps({
        "type": "hbm:assembly_machine", "name": f"wfntm.vehicle_{name}", "input_items": materials,
        "output_items": [f"wfntm:vehicle_{name}"], "duration": ticks, "power": power, "order": order}, indent=2) + "\n")

PLANTS = {
    "vehicle_plant": (1200, 100, [item("#c:concretes", 64), steel(CAST, 16), item("hbm:steel_beam", 16), item(MOTOR, 8), item(ADVANCED, 4),
                                  item("hbm:machine_assembly_machine", 2)]),
    "aircraft_hall": (2400, 250, [item("#c:concretes", 64), steel(CAST, 32), item("hbm:steel_beam", 64), item(DESH, 8), item(ADVANCED, 8),
                                  item("hbm:machine_assembly_machine", 4)]),
}
for order, (name, (ticks, power, materials)) in enumerate(PLANTS.items(), 199_998):
    (OUT / f"assembly_machine/{name}.json").write_text(json.dumps({
        "type": "hbm:assembly_machine", "name": f"wfntm.{name}", "input_items": materials,
        "output_items": [f"wfntm:{name}"], "duration": ticks, "power": power, "order": order}, indent=2) + "\n")
