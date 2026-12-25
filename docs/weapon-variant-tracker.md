# NTM weapon variants and upgrades

Research tracker. Grades: A = mostly fits MineAssault today; B = useful but needs model or behavior work; C = substantial engine work. A grade is an estimate, not proof that the exported model fits. Keep existing item IDs and loaded ammunition safe when migrating.

Working instruction: When asked to continue attachment work, use this tracker and work through multiple actionable items per prompt, in list order where practical. Implement and verify each, update its status and limitations here, and keep going until the requested work is complete or a real blocker requires input. Do not stop after one item just to ask whether to continue.

Broader source review: [weapon effects research](weapon-effects-research.md).

Current order of work: [attachment plan](attachment-plan.md).

## G3 first

- [x] G3 furniture: green/black NTM textures, half recoil, and stock-removal compatibility generated as attachments. Model and generator checks pass; verify all combinations in game. Grade B.
- [x] G3 Zebra furniture: Zebra-textured rifle and stock as a furniture option, with no recoil change; stock removal still hides the stock. Verify fit and combinations in game. Grade A/B.
- [x] G3 suppressor: visible NTM silencer, hidden flash hider and suppressed sound. Model and generated definitions checked; in-game fit still needs verification. Grade A.
- [x] G3 scope: reuse Zebra's NTM optic, with a sight socket on the G3. Model and generated definitions checked; in-game fit still needs verification. Grade A.
- [ ] G3 stock removal: attachment hides the stock and uses the rifle's flat rear face inside the receiver, avoiding cropped-stock fragments; in-game fit still needs verification. NTM's faster draw and equip animation still need MineAssault support. Grade B.
- [ ] Zebra conversion: shared G3 with Zebra finish, silencer and sight, plus Zebra stats, sound, ammunition and fire modes. Grade B/C. MineAssault attachment definitions currently cannot switch feed or fire modes. Plan safe migration of existing Zebra guns and magazines before removing any IDs.
- [ ] Verify each in hand, inventory, third person, on reload, and after saving and loading.

Evidence: G3 and Zebra GLBs both have named `rifle`, `stock`, `trigger`, `bolt`, `plug`, `charging handle` and `selector` nodes. G3 has `flash_hider`; Zebra has `silencer` and a sight socket. G3 has a barrel socket but no sight socket. This proves named nodes exist, not that the other meshes or textures are interchangeable.

Zebra NTM behavior: built-in silencer and scope, incendiary ammo configuration, separate damage, durability, recoil and hip spread. In the current WFNTM pack both guns are 600 RPM; Zebra has auto and semi, a different magazine, model, animation family, sight, recoil, spread and sound. Check source behavior and current port separately: their differences are not automatically intentional.

## Zebra incendiary behavior

NTM's Zebra uses the same four 5.56 mm ammo items as the standard G3 (SP, FMJ, JHP and AP), but maps them to gun-specific incendiary configurations. Every hit on a living target applies at least 300 ticks of NTM phosphorus. This is an intrinsic property of the Zebra's receiver, not a separate incendiary cartridge or selectable firing mode. The current WFNTM G3 and Zebra magazines both use `wflib:5.56x45`; the registered standard 5.56 variants do not encode the Zebra's gun-specific phosphorus effect, so it is not yet reproduced by the port.

Implemented one separate soft-point-based phosphorus 5.56 cartridge with the Zebra’s server-side NTM on-hit effect; ordinary rounds stay ordinary in every gun. A game test verifies the 300-tick minimum and stacking; verify loading, visuals and multiplayer in game. This deliberately changes NTM behavior, where every standard Zebra round has the effect. Decide whether to provide one phosphorus load or preserve SP/FMJ/JHP/AP as separate phosphorus variants.

Evidence: NTM `BallisticGunCatalog` G3/Zebra definitions and `XFactory556mm.incendiary()`; WFNTM `NtmAmmo` and generated G3 magazine definitions.

## Special gun families

- [ ] AMAT Subtlety and Penance finishes: skin attachments apply their NTM textures to the shared rifle, bolt and muzzle brake, with suppressor compatibility. Scope, bipod and magazine are separate models and do not yet follow the skin; in-game fit and animation need verification. These finishes do not change ammunition or variant behavior. Grade B.

- [ ] AMAT → Subtlety: model and magazine; special ammo, damage and durability. B.
- [ ] AMAT → Penance: model, magazine, sound, special ammo, thermal sight and no hip spread penalty. B/C.
- [x] AMAT suppressor: Penance's NTM suppressor geometry and the AMAT-specific silenced sound are available on the standard AMAT. Model and generator checks pass; in-game fit remains to check.
- [ ] Auto shotgun → Shredder: different model and belt feed. C.
- [ ] Auto shotgun → Sexy / Heretic: models, feeds, rate and animations. C.
- [ ] Double barrel → Sacred Dragon: conversion uses the original short barrel and texture, moves the muzzle, and applies 1.5× damage, 6× durability and 1.35× pellet spread. The barrel attachment follows the break-action; the regular paired choke remains available as an alternative. Pack and generator checks pass. Verify fit, muzzle and reload in game; preserve the existing Sacred Dragon ID and loaded shells until migration is implemented. Grade B.
- [ ] Flamer → Topaz / Daybreaker: Topaz has the same geometry and UVs, so a cosmetic Topaz finish now covers the standard flamer's model. Flame behavior remains separate; Daybreaker adds a heat shield and changes feed, rate and sound. Retain existing guns and verify finish in game. C.
- [ ] Heavy revolver → Lil Mac / Protégé: body geometry and UVs match the standard revolver. Cosmetic finishes now use both alternate NTM textures on all the moving parts, and the Lil Mac scope can be attached separately. Source weapon stats and Protégé sound still need conversion; retain existing weapon IDs and verify finishes and scope in game. B.
- [ ] Henry → Lincoln: identical exported geometry; a Lincoln finish now covers the Henry and its animated parts. NTM Lincoln doubles base damage (10 → 20 by default), removes hip-fire spread and raises shot pitch. The finish is cosmetic; its separate gun remains until those differences and loaded-ammo migration are handled. Verify in game. B.
- [ ] Henry → Counter: identical exported geometry; a Counter finish now covers the Henry and its animated parts. NTM Counter uses rebar-only ammunition, 5× default base damage, 100× durability, different shot pitch, kill tracking and a protection module. The finish is cosmetic; retain the separate gun until those differences and safe migration are handled. Verify in game. C.
- [ ] Laser pistol → Pew Pew: five-shot volley, rate, model and sound. C.
- [ ] Laser pistol → Morning Glory: matching geometry and UVs; a cosmetic Morning Glory finish covers its moving parts. Rate and sound still need conversion; keep the existing gun and verify in game. B.
- [ ] Light revolver → Atlas: matching geometry and UVs; a cosmetic Atlas finish covers its moving parts. Check remaining source stats and animation differences before migration; keep the existing gun and verify in game. B.
- [ ] Mare's leg → Broken: model and dimensions. B; check behavior and geometry.
- [ ] Minigun → Hell / Lacunae: Lacunae has matching geometry and UVs, so a cosmetic Lacunae finish now covers the standard minigun and its moving parts. Ammo or energy feed, rate and sound still need conversion; Hell has a different chamber. Retain existing guns and verify finish in game. C.
- [ ] Missile launcher → Laser: matching geometry and UVs; a cosmetic laser finish now covers the standard launcher and its moving parts. Energy feed, rate and sound still need conversion; retain the existing gun and verify finish in game. C.
- [ ] Dual and akimbo weapons: two firing configurations. C; separate behavior review.

## AMAT ammunition and behavior investigation

NTM Continuum source defaults, not guaranteed values in a configured world. All three use a seven-round magazine, 25-tick delay (48 RPM), semi-auto, and the same reload/draw timing and recoil. The Subtlety and Penance finishes are separate cosmetic attachments; neither changes behavior.

| Feature | NTM source | Current WFNTM / MineAssault | Best home |
| --- | --- | --- | --- |
| Ordinary .50 BMG | All three accept SP, FMJ, JHP, AP, DU, Starmetal and HE. | The three magazine definitions are all `wflib:12.7x99`; `GunLogic.acceptsRound` accepts any variant of that caliber. | Ammunition items, not firing modes. |
| Equestrian | Subtlety alone has this extra secret round. It deals no direct damage and drops a building 50 blocks above the hit. | `wfntm:12.7x99/equestrian` is registered and its hit/block effect spawns the NTM falling-building entity. Caliber-only magazine validation also lets standard AMAT and Penance magazines accept it; source restriction is not enforced. | Keep as a consumed cartridge and preserve the impact effect. If exclusivity is wanted, add a receiver/ammo authorization rule, not a mode that creates free buildings. Verify in game. |
| Black lightning | Penance alone gets this secret round: 1.5× damage, 3× headshot, 30 threshold negation, 0.35 armor piercing, 5× wear, penetrates entities and ignores blocks (`spectral`). | `wfntm:12.7x99/black` exists with damage, headshot and armor modifiers, but caliber-only validation allows all three rifles. WFNTM's ammo definition does not encode NTM's spectral collision or 5× wear; it uses the WFLib AP base for penetration. | Keep as a consumed cartridge. Exact through-wall behavior and per-round wear need explicit projectile/ammo support; do not represent as a free firing mode. |
| Receiver damage | Base 30, Subtlety 50 (1.667×), Penance 45 (1.5×). | Current gun definitions have no variant damage override. WFLib energy-based damage is a different model. | Receiver upgrade using attachment `damage` multiplier is possible, but calibrate against actual port damage before choosing multipliers. |
| Durability | Base 350, Subtlety 1,000, Penance 5,000. | MineAssault has part wear and `durability` modifier; it is not the same single NTM durability pool. The three generated AMAT barrel wear definitions are the same. | Receiver/material upgrade, after mapping equivalent lifetime across part wear. Raw 1,000/350 or 5,000/350 is only an approximation. |
| Penance hip accuracy | Penance removes the source's 0.05 hip-fire penalty; others retain it. | All three generated guns currently have the same posture and ADS spread. The existing attachment `spread` modifier scales overall gun spread, including ADS; it cannot remove only the hip penalty. | Receiver or stock upgrade with a separate hip-fire modifier; do not use a blanket spread multiplier as an exact replacement. |
| Penance thermal scope | Thermal sight and a separate scope texture. | The Penance optic is a separate model, but its definition currently uses ordinary 4×/8× PiP and mildot; no thermal behavior is specified. | Optional scope attachment, once thermal rendering exists. Its item/model also needs fitting to the standard rifle. |
| Suppressor and sound | Penance has a suppressor and silenced report. The standard AMAT's NTM suppressor uses `FIRE_AMAT_SILENCER`, registered as `hbm:weapon.silencer_shoot`. | The AMAT suppressor uses that same sound event. | Suppressor attachment; keep the sound tied to the fitted part. |
| Mode selection | All three are semi-auto. Ammo type is chosen by loading it, not by a gun mode. | MineAssault supports semi, auto and burst modes, but attachments do not alter feed or modes. | Keep semi-auto. Do not add a fictitious mode to change cartridge effects or bypass ammunition consumption. |

**Migration:** Keep existing gun and magazine IDs until a migration preserves each loaded magazine, chambered round, wear, and attachments. A skin or receiver upgrade must not silently replace or discard special rounds. The separate scope, bipod and magazine do not yet inherit the AMAT skin.

Evidence: NTM `BallisticGunCatalog.bmgGun`, `XFactory50` and `EntityBulletBaseMK4`; WFNTM `NtmAmmo`, `NtmRoundEffects`, generated AMAT and magazine definitions; MineAssault `GunLogic.acceptsRound`, `Stats` and `AttachmentDef.Stat`.

## Shotgun investigation

- Auto shotgun / Shredder: NTM shares fire delay (10 ticks), durability (2,000) and sound; base uses a 20-round 12ga magazine and 48 default damage, Shredder uses a belt and 50 damage. Exported bodies have the same bounds; Shredder has an extra magazine mesh. Shredder also turns the same shells into beams that create ammo-specific ricocheting submunitions on impact; WFNTM currently uses ordinary 12ga rounds. A conversion must preserve that behavior and ammunition safely, and use the right visible belt or magazine. Grade C.
- Sexy: 100-round 12ga magazine, 4-tick delay, 5,000 durability, 64 default damage, different reload and inspect timing. Heretic: 250-round 10ga magazine, 3-tick delay, 100 default damage. Both use no-wear fire in NTM; do not infer that durability alone reproduces it. Grade C.
- Shredder speed upgrade also fits the base auto shotgun and MK108. It halves fire and dry-fire delays (integer division), but defines no visible model. An RPM multiplier approximates ordinary fire only; dry-fire timing and appearance still need work. Grade B/C.
- Standard double barrel and Sacred Dragon share two-round feed and 10ga ammunition configurations. Default NTM damage is 30 versus 45, durability 1,000 versus 6,000; Sacred Dragon ammo spread is 1.35×. In the exported standard GLB the long barrel is named `chamber` and the short section is `barrelshort`; Sacred Dragon retains the short section only, named `chamber`. The models were independently scaled to the same declared 1.1 m length, so matching node coordinates alone does not prove equal in-game size. A conversion must move the muzzle and keep the break-open animation aligned, then migrate loaded shells safely. Grade B/C.
- Mare's leg has separately exported `stock` and `barrel` meshes; Broken omits both and also differs in ammunition and wear. NTM's saw modifier changes damage, spread and animation, but its renderer tests the Broken item rather than the upgrade when hiding those meshes. Decide and verify the intended appearance rather than assuming the source already draws a sawn-off upgrade. Grade C.
- MineAssault's `FireMath.pellet` applies gun cone and round `patternDeg` separately; attachment `spread` changes the former, while the new `pattern` modifier changes the latter. The saw and Sacred Dragon still need their other behavior and model changes.

## Existing NTM modifications

- [ ] Generic damage tiers: +15% damage. A. No visible change found; needs visual design if all upgrades must show.
- [ ] Generic durability tiers: double durability. A/B. No visible change found; needs visual design.
- [ ] Suppressors: sound and visible parts on supported weapons. A; export and fit parts.
- [ ] Scopes: G3, heavy revolver, MAS-36, carbine and charge thrower have visible NTM optics, covering NTM's compatible list. MAS-36, carbine and charge thrower use original scope meshes and textures with approximately 3× magnification; carbine's iron sight is hidden when scoped. Model and generator checks pass; verify sight picture and fit in game. Grade B.
- [x] G3 furniture: alternate appearance and recoil changes. A/B.
- [ ] Uzi Saturnite furniture: generated attachment changes the body, stock, and animated charging handle to the NTM texture and applies 5x durability. The damage multiplier is 2x, matching NTM's default 3 + 3 damage but scaling differently for other ammunition or configuration. The separate magazine model still uses its normal texture; matching NTM needs magazine skin support in MineAssault. Akimbo is not covered. Generator checks pass; verify appearance and stats in game. B.
- [ ] Uzi, Star F and AM-180 suppressors: generated from NTM's original silencer meshes and textures; suppress flash and use the NTM silenced report. The Uzi and Star F use the same NTM mesh; akimbo guns are not covered. The Uzi suppressor does not yet take the Saturnite texture. Model and generation checks pass; verify attachment fit and report in game. Grade B.
- [ ] Shotgun choke: visible SPAS-12, Mare's Leg, double-barrel, Liberator, and shared Sexy/Heretic auto-shotgun attachments use 0.5× pellet pattern. The double-barrel's paired collars follow its break-action barrel, and the Liberator's four collars follow its rotating barrel assembly. The collars are new designs; NTM does not show separate choke meshes. Verify fit and spread in game; other compatible guns still need fitted models. Grade B.
- [x] Sawed-off shotguns / Mare's leg: 1.35× damage, ammo spread 1.5×, innate spread at least 0.025; Mare's leg also changes draw and animations. C: pellet-pattern modifier, shortened muzzle and visuals needed. The source renderer only hides Mare's leg stock and barrel for the Broken gun, not for the saw upgrade; the upgrade does change its inventory pose. Built 2026-12-24 (`sawn_off`), checked in game; the 0.025 minimum spread and the changed draw animation are not reproduced.
- [ ] G3 stock removal: visible stock removal and shorter draw. B.
- [ ] Panzerschreck shield removal: attachment hides the shield and its server shot handler uses NTM's 4 fire damage and 100 fire effect. Models pass pack validation and a server game test checks shielded and unshielded shots against NTM's damage call. Verify appearance in game. NTM's reduced 5-tick draw time remains unsupported. Grade B/C.
- [ ] Grease Gun refurbished furniture: clean texture on receiver, stock, charging handle and flap; 3× durability, 2× RPM and zero gun spread. Damage uses 5/3×, matching NTM's default 3 + 2 but scaling differently with other ammunition or configuration. The separate magazine and round remain their normal textures. NTM also changes casing presentation; verify model, reload and stats in game. Grade B.
- [x] Minigun speedup/slowdown; shotgun and MK108 speedup: RPM change. A/B; no model change confirmed. Built 2026-12-24 (`drives`) with a small motor model of ours; fire rates measured in game.
- [ ] Liberator speedloader: reload behavior. B/C; visible loader and reload support needed.
- [ ] MAS-36 / carbine bayonets: original visible NTM meshes and alternate-fire stab, with 15-tick hit delay, 30-tick action, firing lockout, configurable NTM damage, hit sounds, and first-person thrust following NTM's timing. Server game test checks timing, single-hit and lockout; model and motion checks pass. Verify fit, animation and melee in game. Grade B.
- [x] Stacked magazines: capacity and magazine behavior. B/C; preserve loaded rounds when removing; verify visuals. Built 2026-12-24 for the Uzi, grease gun and Aberrator (`stacked_mags`), checked in game.
- [ ] LAS rifle shotgun, capacitor and auto: firing or energy changes. C; inspect each visual.
- [ ] N.I.4.N.I. nickel / doubloons: special behavior; coin-related model identifiers exist. B/C; inspect visuals. Needs coin throwing first: in NTM these parts raise the number of throwable coins.
- [ ] Caliber conversions: ammo compatibility, capacity and damage. C; need safe feed changes and visible barrel/magazine decisions.
- [ ] Drill heads, engines, magnet, sifter and canisters: mining and fuel systems; separate review. C.
- [ ] Test modifiers: debug only; skip player-facing port.

## Sources and constraints

- NTM modifier registry: `NTM-Continuum/src/main/java/com/hbm/items/weapon/sedna/mods/XWeaponModManager.java`.
- NTM gun configurations: `NTM-Continuum/src/main/java/com/hbm/items/weapon/sedna/factory/`.
- WFNTM shipped definitions: `src/main/resources/mineassault_packs/wfntm_guns/mineassault/wfntm/guns/`.
- MineAssault pack format: `MineAssault/docs/public/PACK_FORMAT.md`. Attachments support named-node hide/show and stat modifiers; documented stats do not change a gun's feed, modes or projectile behavior.
- Models pointing to different files do not prove different or interchangeable geometry. Check exported parts and in-game presentation before marking done.
