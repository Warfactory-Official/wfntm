# Where gun parts go

Rules for how fitted parts look on NTM's guns. A part is shown where the real part is, and it replaces that part of the gun.
It is never a band or a block added somewhere else.

## Two kinds of part

| Kind | Examples | How it shows |
|---|---|---|
| Swapped: part of the gun itself | receiver, bolt, barrel, stock, magazine, furniture | the gun's own part gives way to another version of it, same place, same joints |
| Bolted on: an accessory | scope, suppressor, bayonet, bipod, choke, laser | a separate object at a mounting point; the gun under it stays as it was |

NTM's damage and durability upgrades are the first kind.

## Where each part goes

| Part | Place | Shape to look for |
|---|---|---|
| Receiver, frame | the housing between barrel and stock, round the bolt, over the trigger and magazine well | the whole housing in the new metal, with heavier walls |
| Bolt, carrier, hammer, trigger, charging handle | inside the receiver; seen through the ejection port and on its sides | the part's own shape in the new metal; it moves with the part |
| Barrel | from the front of the receiver to the muzzle | thicker, fluted or shorter |
| Muzzle device | on the end of the barrel only | suppressor, choke, brake, bayonet lug |
| Sight | on top of the receiver, on the line of aim | |
| Bipod, grip, light | under or beside the handguard | |
| Magazine | in the magazine well | |
| Stock | behind the receiver | |

## NTM's two upgrades

- **Damage = "Optimized ... Receiver".** The receiver, and nothing on the barrel. NTM's item picture is a ribbed block of metal.
- **Durability = "High-Durability ... Parts".** Only the parts that move and wear: bolt, hammer, trigger, charging handle. Not the receiver:
  that is the other upgrade, and with both fitted each must still be seen.

What counts as the receiver:

| Guns | Receiver |
|---|---|
| G3 (2), Uzi, grease gun, StG 77, AM180, carbine, anti-materiel rifle, M2, MK108, SPAS-12, Henry (2), Mare's Leg, auto shotgun, Shredder | the housing round the bolt |
| heavy revolver, light revolver (2), pepperbox, flare gun, Liberator | the frame that holds the cylinder or barrels |
| Star F, LAG | the frame with the grip; the slide is a working part |
| Congo Lake, Panzerschreck, Quadro, missile launcher, Fat Man | the firing unit at the trigger, not the tube |
| laser pistol (2), laser rifle, tau cannon, tesla cannon | the housing of the power unit (games call this the capacitor) |
| flamer (2) | the valve block between tank and nozzle |
| minigun | the breech and gear housing behind the barrels |

## Rails for MineAssault's attachments

A rail is a part of its own (`top_rail`, `under_rail`; `RAIL_PARTS` and `RAILS` in `tools/ntm_gun_pack.py`), so a gun without one keeps its
look. MineAssault's attachments then go on the rail:

| Rail | Takes |
|---|---|
| Top | 12 sights and scopes, the G33 magnifier, the offset mount, lasers, lights |
| Under | the angled, vertical and drum-launcher foregrips, lasers, lights |

- Section: MIL-STD-1913 (crest 21.2 mm wide, slots every 10 mm); the rail's line lies 2.8 mm below the crest, where MineAssault's clamps sit.
- The gun needs a flat run at least as long as the rail (180 mm on top, 160 mm below: the angled grip alone is 151 mm).
- A sight's eye is 37 to 59 mm above the surface the rail lies on. The gun's iron sights must be lower than that or they stand in the view.
- A top rail and the gun's own scope exclude each other.
- MineAssault's muzzle parts need the mounting point on the bare barrel's end, with the gun's own device hidden (`MUZZLES`).

| Gun | Top, mm above the bore line | Irons | Rail |
|---|---|---|---|
| G3 | 34 | | built: top and under |
| G3 Zebra | 30 | 68 | built: top and under, instead of its own scope |
| Auto shotgun, Shredder | 156, 174 | 186, 207 | built: top |
| Laser rifle | 92 | 136 | built: top, instead of its own scope |
| Grease gun | 22 | 35 | no: only a short rail would go over the receiver |
| Uzi | 48 to 60 | 70 | no: short, and the top is stepped, so it would need feet |
| Henry (2) | 85 to 89 | 129 | no: possible as a scout rail, for the taller optics only |
| SPAS-12 | 180 | 252 | no: its irons are 70 mm up, so it would need a raised rail |
| Pistols, revolvers, double barrels, launchers, flamers, minigun, tau, tesla | | | no: no flat top, or it moves or opens |

## Building one

1. Take the gun's own receiver faces and cut them where the receiver really ends, even where one long face runs on into the barrel shroud.
2. Lift them about 1 mm and recolour them in the material, keeping the gun's own markings and seams.
3. Add machined detail in the same metal: a heavier block where the barrel is held, long ribs, pin heads. `raised` and `pins` in
   `tools/tier_looks.py` move the gun's own surface out, so the detail follows its shape. No dark blocks with coloured stripes.
4. Keep clear: ejection port and bolt travel, magazine, both hands, line of aim, moving parts.
5. Put the mounting point on the part, so the attachment screen's line ends there.
6. Check with both upgrades, with each alone, and with every skin.
