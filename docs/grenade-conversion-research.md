# NTM grenades through MineAssault: research and tracker

Implemented 2026-12-21 (`com.wf.wfntm.grenade`, pack `wfntm_grenades` from `tools/ntm_grenade_pack.py`): MineAssault handles the hand and releases NTM's own grenade entity, so the effect work below is NTM code and the checklist items are verification, not reimplementation. Target: NTM effects and recipes, WFLib damage, MineAssault hand animation and controls. The MineAssault handling requirement deliberately changes NTM's original draw/throw controls and permits cooking; compare effects from release onward, with that difference explicit.

Source baseline: the local NTM Continuum, WFNTM, MineAssault and WFLib source trees. WFNTM targets Minecraft 1.21.1; Continuum is a multi-version port whose common code also documents 26.1 and 1.7 behavior. These are source findings, not proof of historical NTM or runtime parity. All tick times below assume 20 ticks per second.

## Scope and shape

The main family is one `hbm:grenade_universal` item with four saved selectors: shell, filling, fuze and optional extra. There are 4 shells, 13 fillings, 5 fuzes and 4 extras. Compatibility gives 19 shell/filling pairs; each supports all five fuzes and either no extra or one of the four extras: **475 valid combinations**. The default for missing data is frag shell, HE, 3-second fuze, no extra. NTM currently exposes all 475 as creative stacks; avoid duplicating that clutter in the conversion while keeping every combination craftable and discoverable in the recipe viewer.

There are also two registered generic hand-thrown sticks: dynamite and fishing dynamite. Disperser canisters and waste pearls are separate throwable systems; launcher grenades are ammunition. Do not silently convert these other families as hand grenades without tracing their item behavior and deciding scope.

## Shells and fuzes

| Shell | Valid fillings | NTM stack limit | Draw ticks | Bounce | Throw force |
|---|---|---:|---:|---:|---:|
| Frag | powder, HE, demo, incendiary, WP, cluster | 4 | 30 | 0.5 | 1.0 |
| Stick | powder, HE, demo, incendiary, WP, cluster | 4 | 43 | 0.25 | 1.5 |
| Tech | EMP, plasma, laser | 2 | 30 | 0.5 | 1.0 |
| Nuke | heavy cluster, nuclear, nuclear demo, schrabidium | 1 | 43 | 0.25 | 1.5 |

NTM launches at the stated force along the look direction, bounces off blocks with shell restitution and 0.8 tangential retention, and plays bounce sound above speed 0.2. Shell draw timings are NTM's original animation and must not be blindly imposed on MineAssault's animation. MineAssault currently derives throw speed from weight and uses different physics; match the requested trajectory and bounce explicitly instead of assuming equal numeric values imply equal flight.

| Fuze | NTM behavior after throw |
|---|---|
| S3 / S7 / S15 | Detonate at 60 / 140 / 300 ticks. |
| Impact | Detonate on impact only after timer reaches 10 ticks. |
| Airburst | From tick 30, trace 10 blocks downward using block outline; detonate when a block is found. |

These timers start on the thrown NTM entity. MineAssault starts a fuse when the spoon is released, even in hand. Timed fuzes should use the remaining cooked time; impact/airburst need explicit handling so they do not inherit an accidental ordinary timed detonation. Define and test their cooked-in-hand behavior during implementation: NTM has no equivalent in-hand trigger. NTM checks fuze before extra on tick and on impact; preserve ordering and guard against double detonation.

| Extra | Effect |
|---|---|
| Glue | Sticks to the first **block** hit. |
| Proximity fuze | From tick 10, every third tick, detonate if a living entity other than the thrower is within 10 blocks; no line-of-sight test in this code. |
| Fragmentation sleeve | On detonation, adds fragmentation with 10 damage per projectile: 25 projectiles normally, 38 for frag shell (loop condition against 37.5). |
| Triplex | After the parent effect, spawn three matching shell/filling grenades with S3 fuze, no extra, radial horizontal speed 0.25 and vertical speed 0.75; triplet flame trail, inherited thrower. No recursive triplex. |

NTM's regular `standardExplode` does **not** call the fragmentation helper; the sleeve specifically adds those projectiles. Do not add WFLib's default 1,500 fragments to every frag-shell grenade.

## Filling effects

Values are source parameters, not a promise that WFLib damage after armor will be numerically identical. Standard blast notation is `(range, source damage, threshold negation, resistance negation)`; it uses the NTM smooth entity processor and no block allocator unless noted. Preserve sounds, visuals, attribution and protection checks as well as the numbers.

| Filling | Source behavior | Work needed |
|---|---|---|
| Powder | Standard blast (5, 10, 5, 0). | Reuse NTM VNT through WFNTM blast bridge; verify damage and cover. |
| HE | Standard blast (7.5, 25, 10, 0.1). | Same. |
| Demo | Range 5, smooth damage 10; standard block allocator and processor; weapon explosion effect. | Keep terrain damage and protection gate. |
| Incendiary | Standard blast (3, 10, 0, 0); diesel lingering fire area (6, 2), 200 ticks; ignite flammable surroundings within cube radius 2. | Existing fire bridge is useful; check area, lifetime, fire spread and owner. |
| White phosphorus | Same small blast; phosphorus lingering fire area (6, 2), 600 ticks; ignite radius 3; three scattered haze effects. | Existing fire bridge needs parity testing; see warning below. |
| Cluster | Standard blast (7.5, 15, 10, 0.1), then 30 explosive pellets; 37 with frag shell. Pellets have damage 15, life 100, gravity 0.04, speed 1.5 and explode with tiny size 1.5 on impact after tick 2. | Preserve projectile trajectories, impacts, counts and damage routing; WFLib generic frag rays are not equivalent. |
| EMP | Electric smooth damage 15, range 3; NTM EMP blast radius 5. | Preserve both damage and NTM electronics effects; verify existing EMP bridge. |
| Plasma | Plasma-class smooth damage 50, range 5, energy visual and sound. | Existing blast bridge maps NTM plasma to WFLib LASER class; verify this is appropriate for armor. |
| Laser | Tiny range-2 damage-5 blast, then a 30-damage laser beam to each living target within 15 blocks except thrower; beams use NTM hitscan. | Preserve target selection, obstruction, beam effects and WFLib hitboxes/armor. |
| Heavy cluster | Standard blast (7.5, 15, 10, 0.1), then 15 heavy explosive pellets, damage 30; impact blast size 5 after tick 2. | Match secondary projectiles and terrain behavior, not just a larger primary blast. |
| Nuclear | Range 10, smooth damage 100, range multiplier 1.5; irradiation 1; mushroom effect and satellite report. No explicit block allocator in this branch. | Keep radiation, effects, detection and entity damage; do not substitute a default WFLib mini-nuke. |
| Nuclear demo | Range 10, smooth damage 50, range multiplier 1.5; block allocator 64 and fire mutator; irradiation 1.5; mushroom and satellite report. | Preserve terrain/fire and radiation separately from ordinary nuclear. |
| Schrabidium | NTM Fleija explosion entity with size 20; if not immediately removed, sound and Fleija cloud. | Preserve special entity, cloud, configuration and ownership/protection semantics; inspect its complete lifecycle before porting. |

The existing WFNTM fire bridge replaces NTM phosphorus **lingering patches** with WFLib NORMAL fire for 300 ignition ticks, while NTM's living phosphorus burn maps to WFLib PHOSPHORUS. This is an existing behavior to investigate, not evidence of exact phosphorus parity. Likewise the blast bridge translates VNT processors to AEF, so test falloff, piercing, cover, shields and vehicle impacts rather than assuming both engines calculate identically.

## Recipes

The special shapeless assembly recipe accepts exactly one shell, one compatible filling, one fuze, and optionally one extra in any grid positions. Foreign items, duplicates, more than four occupied ingredient slots and incompatible shell/filling pairs reject the recipe. It outputs one universal grenade with those selectors and the shell's stack limit. Extras are assembled at creation; the source does not establish a later upgrade recipe.

The following are component recipes in the source. Slashes separate shaped rows; `.` is an empty slot. Counts are output counts; ingredients named as tags retain their tag matching. The source files below are authoritative for exact identifiers and component-bearing cell ingredients.

| Part | Output | Pattern | Key |
|---|---:|---|---|
| Frag shell | 4 | B/P/S | B steel bolt tag, P aluminium plate tag, S steel shell tag |
| Stick shell | 4 | S/B/W | S steel shell tag, B steel bolt tag, W planks tag |
| Tech shell | 4 | C/M/S | C basic circuit, M weapon-steel mechanism tag, S weapon-steel shell tag |
| Nuke shell | 2 | .S./CMC/.S. | C advanced circuit, M weapon-steel mechanism tag, S weapon-steel shell tag |
| S3 fuze | 4 | S/F | S steel bolt tag, F safety fuse |
| S7 fuze | 4 | S/F/F | same |
| S15 fuze | 4 | .S./.F./FFF | same |
| Impact fuze | 4 | C/S/F | C any smokeless powder dust tag, S steel bolt tag, F safety fuse |
| Airburst fuze | 4 | C/S/F | C vacuum tube circuit, S steel bolt tag, F safety fuse |
| Powder filling | 4 | F/I/F | F gunpowder, I polymer plate |
| HE filling | 4 | F/I/F | F dynamite ball, I polymer plate |
| Demo filling | 4 | F/I/F | F any high-explosive ingot tag, I polymer plate |
| Incendiary filling | 4 | F/I/F | F red phosphorus dust tag, I polymer plate |
| WP filling | 4 | F/I/F | F phosphorus ingot tag, I polymer plate |
| Cluster filling | 4 | F/I/F | F cluster pellet, I polymer plate |
| Heavy cluster filling | 1 | F/I/F | F cluster pellet, I weapon-steel plate tag |
| EMP filling | 4 | .C./KWK | C basic circuit, K gold coil, W weapon-steel plate tag |
| Plasma filling | 4 | .C./KWK | C capacitor board, K tritium cell, W weapon-steel plate tag |
| Laser filling | 4 | .C./KWK | C atomic clock circuit, K redstone crystal, W weapon-steel plate tag |
| Nuclear filling | 1 | .T./CPC/.T. | T TATB ball, C weapon-steel plate tag, P Pu-239 nugget tag |
| Nuclear demo filling | 1 | TPT/CPC/TPT | T TATB ball, C neutron reflector, P Pu-239 nugget tag |
| Schrabidium filling | 1 | BCB/TST/BCB | B cast combine-steel plate tag, C controller circuit, T TATB ball, S SAS3 cell |
| Glue | 1 | .P./PSP/.P. | P paper, S slime ball |
| Proximity fuze extra | 1 | C/F | C circuit chip, F safety fuse |
| Frag sleeve | 1 | BBB/.T./BBB | B steel bolt tag, T duct tape |
| Triplex | — | — | Registered extra and valid assembly ingredient; no component crafting recipe found in the searched Continuum recipe sources. Do not invent one without checking upstream/data packs. |

`hbm:stick_dynamite`: four from `.S./PDP/PDP`, S safety fuse, P paper, D dynamite ball. It has 60-tick fuse, 0.5 bounce, range-5 smooth damage 15 and no terrain damage. `hbm:stick_dynamite_fishing`: 60 ticks, 0.5 bounce, power-3 no-block vanilla blast and 15 random water-position attempts within ±7; successful attempts spawn buoyant fish loot. No fishing-stick recipe was found in the searched recipe sources. The port notes its historical dispenser behavior is not ported. Preserve these as distinct effects and check their recipes/availability in the actual loaded data packs.

## MineAssault and WFLib fit

- MineAssault's grenade state is server authoritative: idle → pin pulled → spoon released/cooking → throw. It supports repinning, cooking off in hand, live drop on loss/death/logout, creative consumption, first-person viewmodel and third-person pin/throw poses. Its network messages replicate state and body animation. Reuse that state machine, not NTM's old held animation.
- Its `GrenadeItem` is final, and both server handling and client viewmodel/input check that exact item class and read a fixed `GrenadeDef`. Definition fuse, charge, rig and stack are not chosen from an NTM stack. An NTM item implementing WFLib `ChargeItem` alone will **not** make it usable through MineAssault. Extend the responsible MineAssault handling/render path for stack-derived grenade information, or provide a compatible item strategy after checking registration and migration. Hold state must remember the actual stack data, including when searching inventory after a switch; comparing only item identity risks throwing a different configuration.
- WFLib `ThrownCharge` carries and saves a visual ItemStack and a `ChargeSpec`, including bounce, impact, sticky, fuse and warhead ID. Registered `Warheads` can supply a detonation callback. That supports part of the conversion, but stock `ChargeSpec` has no airburst, proximity, arming delay, triplex or arbitrary NTM component payload. WFLib impact requires a hard contact above speed 0.15; sticky attaches to blocks **and entities**. Both differ from NTM. Never fake these by merely setting booleans. Server-side flight/trigger extension or a suitable existing NTM entity adapted to MineAssault handling needs a concrete design before coding.
- Warhead registration is fixed by ID; dynamic components can be carried by the saved stack and interpreted at detonation if the chosen carrier exposes it safely. Confirm cook-off, triplets, client sync, save/reload and non-hand carriers all retain data. Do not register 475 separate item IDs or discard existing `hbm:grenade_universal` data. Preserve original IDs, components, recipe viewer and existing world inventories; decide the precise compatibility mechanism from actual registration constraints. Test older saved live NTM entities as well as held stacks.
- The existing WFNTM `NtmBlasts` hooks VNT into WFLib AEF, retaining NTM block protection and translating processors; `NtmFire` bridges lingering fire. Reuse those paths when retaining NTM effect code is practical. NTM effect methods presently expect `EntityGrenadeUniversal`, so invoking them on a WFLib carrier needs a deliberate refactor/adapter or extraction of effects with equivalent context, not a cast. Existing NTM projectile and EMP bridges also need validation for secondary damage.
- Route damage through WFLib's existing blast, typed damage, fire and hitbox paths exactly once, with original thrower/direct entity and faction where available. Test WFLib armor, NTM shield side effects, AHF hitboxes and CA vehicle hulls; ensure neither NTM and WFLib armor nor two explosion backends apply damage twice. Preserve NTM world effects, protection gates, radiation, EMP, hazards, drops and effects; WFLib damage alignment does not authorize changing their recipes or environmental effects.
- MineAssault models require GLB semantic nodes `root`, `grip_right`, `pin`, optional `spoon` and `spoon_released`. NTM supplies four shell shapes and body/label/fuze textures and colors, drawn dynamically by its grenade renderer. Convert those assets to compatible rigs and retain filling/fuze colors and relevant extra visuals on held, inventory and thrown models. Check stick/tech/nuke pin and spoon anatomy rather than forcing a visible M67 spoon onto each shape. The two dynamite sticks currently use sprites, so they need suitable hand models. Verify lighting, pivots, both hands, third-person poses and released parts in game.

## Implementation checklist

- [ ] Verify the actual 1.21.1 runtime build and active data packs, upstream source/version and existing saves; resolve missing triplex and fishing recipes without inventing content.
- [ ] Extend MineAssault's stack-aware handling and rendering at the owning layer; retain NTM item identity, components, stack limits, crafted output and live state safely. Specify cooking for non-timed fuzes and any unavoidable behavior differences.
- [ ] Convert four shell rigs and dynamite models, colors and extras; use MineAssault first- and third-person animation, with a compact creative listing and recipe-viewer access to all valid combinations.
- [ ] Implement timed, impact, airburst, glue and proximity behavior with correct arming, ordering, physics, ownership and persistence; implement triplex without recursive extras.
- [ ] Integrate all 13 fillings plus sleeve and both fixed sticks using existing NTM/WFNTM/WFLib behavior where it actually matches. Audit phosphorus, projectiles, laser, EMP, radiation, Fleija, terrain and protection independently.
- [ ] Test every valid shell/filling pair with each fuze and extra, plus representative full cross-product automation. Verify invalid recipes, exact part ingredients and output data; save/reload, inventory switching, stacking, existing worlds and live entities.
- [ ] Test cooking, in-hand detonation, repin, drop, death, logout, creative, throw from both perspectives and multiplayer tracking; impacts before/after arming, airburst over terrain, proximity including thrower, glue against blocks/entities, and triplex child state.
- [ ] Compare NTM and conversion in controlled scenes: damage/falloff/cover, armor and shields, AHF targets and vehicles, fire/WP, pellet count and impact, EMP, radiation, terrain and claims, particles, sound and attribution. Repeat in dimensions and after chunk unload/reload. Inspect all four models and unusual extras in the harness.

## Source references

- NTM composition, effects and recipes: /home/overlord/Codebases/NTM-Continuum/src/main/java/com/hbm/items/weapon/grenade/ ; /home/overlord/Codebases/NTM-Continuum/src/main/java/com/hbm/entity/grenade/EntityGrenadeUniversal.java ; /home/overlord/Codebases/NTM-Continuum/src/main/java/com/hbm/inventory/recipes/GrenadeCraftingRecipe.java
- NTM part recipes: /home/overlord/Codebases/NTM-Continuum/src/main/java/com/hbm/inventory/recipes/gen/CraftingRecipesGenerated.java ; /home/overlord/Codebases/NTM-Continuum/src/main/java/com/hbm/inventory/recipes/RestoredCraftingRecipes.java
- NTM fixed sticks and models: /home/overlord/Codebases/NTM-Continuum/src/main/java/com/hbm/items/weapon/ItemGrenadeDynamite.java ; /home/overlord/Codebases/NTM-Continuum/src/main/java/com/hbm/items/weapon/ItemGrenadeFishing.java ; /home/overlord/Codebases/NTM-Continuum/src/main/java/com/hbm/client/render/item/ItemRenderGrenade.java ; /home/overlord/Codebases/NTM-Continuum/src/main/resources/assets/hbm/models/weapons/grenades.obj
- MineAssault controls, visuals and format: /home/overlord/Codebases/MineAssault/src/main/java/com/wf/mineassault/grenade/ ; /home/overlord/Codebases/MineAssault/docs/public/PACK_FORMAT.md
- WFLib flight and warheads: /home/overlord/Codebases/WFLib-main/src/main/java/com/wf/wflib/grenade/api/ ; /home/overlord/Codebases/WFLib-main/src/main/java/com/wf/wflib/warhead/api/Warheads.java ; /home/overlord/Codebases/WFLib-main/docs/grenades.md
- Existing compatibility: /home/overlord/Codebases/wfntm/src/main/java/com/wf/wfntm/explosion/NtmBlasts.java ; /home/overlord/Codebases/wfntm/src/main/java/com/wf/wfntm/fire/NtmFire.java ; /home/overlord/Codebases/wfntm/src/main/java/com/wf/wfntm/damage/NtmDamage.java
