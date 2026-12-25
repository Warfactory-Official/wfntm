# Attachment plan (2026-12-24)

Source: NTM Continuum `XWeaponModManager` (3e0f562d) and the gun catalogues, compared with wfntm 7f2fdd1 and
MineAssault 6a47f00c. Read from code; nothing here has been tried in game. Per-gun notes: `weapon-variant-tracker.md`.

## Where we stand

A "pair" is one mod on one gun. Test mods are left out.

| NTM mods | Pairs | Done | Open, gun is in wfntm | Open, gun is not in wfntm |
| --- | --- | --- | --- | --- |
| Damage and durability tiers | 82 | 72 | 4 (refused, see step 3) | 6 |
| Special parts (silencer, scope, saw, choke...) | 49 | 25 | 17 | 7 |
| Caliber conversions | 23 | 0 | 18 | 5 |
| Mining drill parts | 11 | 0 | 0 | 11 |

"Done" means built and passing its checks; most still need the in-game look listed in the tracker.

Three gaps matter beyond missing parts:

1. **Special variants have no damage of their own.** No wfntm gun sets `ballistics.damageFactor`, so a variant firing the
   same round as its base gun hits equally hard. NTM's differ by up to 3x.
2. **No survival route** (since built, step 4). NTM guns did turn into ours, but only because the armour converter matches
   any item by name: they lost their mods and rounds, and NTM's upgrade recipes no longer took them.
3. **Attachments cannot change how a gun feeds or fires.** MineAssault attachments only change nine stats, looks, sights,
   lights and suppression. Caliber, capacity, fire mode, pellet count and reload style need a MineAssault change.

## Order of attack

### 1. Variant stats (data only)
`damageFactor` from NTM's default base damage, relative to the sibling firing the same round:

| Variant | NTM damage | Factor |
| --- | --- | --- |
| Zebra | 7.5 vs 5 | 1.5 |
| AMAT Subtlety / Penance | 50 / 45 vs 30 | 1.67 / 1.5 |
| Lincoln | 20 vs 10 | 2 |
| Lil Mac, Protege | 30 vs 15 | 2 |
| Atlas | 12.5 vs 7.5 | 1.67 |
| Broken | 48 vs 16 | 3 |
| Sexy / Shredder | 64 / 50 vs 48 | 1.33 / 1.04 |
| Sacred Dragon / Heretic | 45 / 100 vs 30 | 1.5 / 3.33 |
| Pew Pew, Morning Glory | 30 vs 25 | 1.2 |
| Laser rifle, Lacunae | 50 / 12 vs 25 | 2 / 0.48 |
| Counter | 50 vs the Bolter's 15 (same .75 bolt here) | 3.33 |
| Minigun Hell | 25 vs 6 | 4.17 |

Built 2026-12-24 with the hip-spread and durability differences (`variant_stats`; game test `variantsHitAsHardAsInNtm`).
Still different from NTM: Hell fires plain 7.62x51 instead of its armour-piercing electric pellet, and the Counter a
Bolter round instead of rebar.

### 2. Parts that work with today's MineAssault
- **Saw**, Mare's Leg and double barrel: damage x1.35, pattern x1.5. Mare's Leg `stock` and `barrel` are already separate;
  the double barrel reuses the Sacred Dragon short barrel. NTM's 0.025 minimum gun spread has no exact stat.
- **Stock removal**, Zebra: reuse the G3 part.
- **Speed-up**, auto shotgun, Shredder, MK108: rpm x2. **Slow-down**, minigun: rpm x0.5, tighter spread.
- **Speed-up**, minigun: NTM fires 3 rounds per cycle with spread x1.5; built as rpm x3 (3,600).
- **Stacked magazines**, grease gun 45, Uzi 45, Aberrator 7: ordinary larger magazines, with a visibly longer model.

All of the above is built (`workshop_parts`; `tools/test_workshop_parts.py`). NTM has no model for the fire-rate parts,
so they are a small motor of ours on the receiver. Moved out of this step:
- **Coins**, N.I.4.N.I.: not skins. In NTM the gun recharges coins to throw (up to 4, +2 per part) and wfntm has no coin
  throwing, so that feature has to come first (step 6).
- **Laser rifle barrel and under-barrel**: would do nothing until step 5, so their models are exported there.

### 3. Material tiers: done
Nine materials, each with a damage part (+15%) and a durability part (half the wear): 18 parts for 37 guns, in two new
slots. The table of guns, materials and positions is `tools/ntm_tiers.json`; `tiers` in `tools/ntm_gun_pack.py` builds
them. NTM only has item textures for them, so each is that texture as solid pixels (like a held item), on the left of the receiver
(one on each side where only one fits; on the barrel or slide of a pistol).
- **Damage** counts however the gun hurts: bullets and lasers by MineAssault's own stat; blasts and rocket hits through
  the gun feature `wfntm:blast_damage` (`NtmBlastDamage`: more damage, same reach); tau and tesla in their own code;
  the flamers' burning fuel by `NtmBlastDamage.spraying` (MineAssault's own 4 a second on top stays). The mini nuke's
  blast stays, as in NTM.
- **Refused**, and handed back on conversion: both parts on the chemthrower (NTM's has no gun damage to raise) and the
  durability part on the two flamers and it (fuel-fed guns do not wear in MineAssault).
- Any other part that raises damage, such as the saturnite skins, now raises these guns' blasts too.

### 4. Survival route: done
NTM's recipes and loot are the source; wfntm turns the result into the pack gun (`NtmGuns`, `tools/ntm_recipes.py`).
- **Guns** convert in the inventory or when dropped, with their mods, loaded rounds and wear. Magazine-fed guns come with
  an empty magazine. What ours cannot hold (caliber parts, laser rifle parts, a second barrel part) goes back
  to the player. Mobs keep NTM's gun, which NTM's AI can fire; it converts when dropped.
- **Upgrades**: NTM's 12 crafting recipes and 10 pedestal rituals that use up a gun take ours too.
- **Parts**: NTM's weapon mods become one gun's part on any NTM anvil (search "silencer": five suppressors). This is one way:
  ours wear out, so changing back would repair them for free. Looks without stats cost plastic and dye; plain magazines
  and bipods cost steel. These last costs are ours, not NTM's.
- **Rounds**: the ammo press makes the Stinger's 9M32M; NTM's ammo container counts our guns.

Not obtainable, as in NTM itself: Heretic, Bolter, coilgun, Counter, Hell, laser missile launcher. The ZOMG has no NTM
twin and no recipe. Left out: the fuel in an NTM chemthrower's tank, and five of the six mini nukes (no cartridge yet).

### 5. MineAssault: attachments that change the gun
Let an attachment override feed (capacity, calibres, single or whole reload), fire modes, pellets and sounds. The
under-barrel weapons already swap in another gun definition while firing and reloading (`Underbarrel.armed`), so extend that
path. Rule: fitting or removing such a part first returns loaded rounds to the player. It unlocks, in this order:
1. Laser rifle: capacitor (36 shots, +5% damage), automatic (240 rpm, 0.66x, loses its scope), shotgun barrel (3x
   projectiles, 0.35x damage each).
2. Liberator speedloader: all four shells at once. Needs a new reload animation.
3. Calibers, 18 pairs: Henry 7 (.22, 9 mm, .45, .357, 5.56, 7.62, .50), LAG 3, Uzi 2, minigun 2, grease gun, Star F,
   carbine and G3 one each. Magazine guns also need a magazine per caliber.

### 6. Separate projects
- **Dual wielding**: Mare's Leg, Uzi, Star F, minigun, Dani revolvers, Aberrator pair. MineAssault has no dual wield; this is
  shooting, reloading, HUD and new animations. Covers 7 special, 6 tier and 5 caliber pairs.
- **Mining drill**: 4 heads, 4 engines, magnet, sifter, canisters. It is a mining tool more than a gun.
- **Coin throwing** for the N.I.4.N.I., then its nickel and doubloon parts.
- **Not in wfntm either**: jade shotgun (`gun_jshotgun`), B92.

## Recommendation on variants
Keep the variants as their own guns with their own IDs and give them correct stats (step 1), rather than turning base guns
into them. That avoids migrating saved guns and loaded ammo; the matching finishes stay cosmetic.

## Rules for each step
- Every part is visible on the gun, and gets a generator check plus a game test for its effect.
- Look at each one in the hidden game: hip, aiming, reload, third person, inventory, and with the gun's other parts.
- Models and motions belong to the animation session: agree before touching a gun it is working on.
