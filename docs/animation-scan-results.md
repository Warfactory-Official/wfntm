# Animation scan: results (2026-12-24)

Phase 1 and 2 of [animation-rework-plan.md](animation-rework-plan.md). 652 clips on 65 guns, scanned with `tools/anim_scan.py`
(on `integrate-20261223`), plus photos of every gun at rest, aiming and running. This is the scan **before** the rework;
what has been redone since is in [animation-guide.md](animation-guide.md).

## Ranking

| Rank | Guns | What is wrong |
|---|---|---|
| **1 Broken (17)** | laser_pistol, _morning_glory, _pew_pew | Reload: the forearms go through each other and the gun; then a 0.7 s freeze |
| | light_revolver, light_revolver_atlas, lasrifle, minigun, minigun_hell, minigun_lacunae, stg77, tau | Gone from view, or nearly, while running |
| | fireext | Disappears completely when aiming; inspect does nothing |
| | fatman | Arm end shows in the inspect and unjam; arm slightly through the gun as the reload starts |
| | congolake | Inspect: arm through the gun, then a 1.2 s freeze |
| | henry, henry_counter, henry_lincoln | Arm end shows for 4 frames at the start of each round loaded; elbow jumps once in the unjam |
| **2 Awkward (18)** | autoshotgun_heretic, autoshotgun_sexy | Hand starts loading 73 cm off the grip, 2.5 s freeze in the reload, 3.2 s inspect in which nothing moves |
| | m2, tesla_cannon, chemthrower | Reload or loading starts with the hand 24-53 cm off the grip; inspect does nothing |
| | autoshotgun, uzi, carbine, greasegun, g3_zebra, aberrator, g3, lag, hangman, am180 | Hand starts loading 26-58 cm off the grip; the first five also move very little |
| | double_barrel, double_barrel_sacred_dragon | Inspect: hand 13-30 cm off the grip, gun never moves; 0.7 s freeze in the reload |
| | fliegerfaust | Reload stretches the arm; arm end shows in the unjam |
| **3 Lifeless (13)** | missile_launcher_laser | Still plays the old, rejected launcher reload: gun still for 91% of it |
| | charge_thrower | 2 s freeze in the reload |
| | star_f, spas12, autoshotgun_shredder | Freezes of 0.7-1.2 s, or a gun that hardly moves in the inspect |
| | bolter, coilgun, folly | Inspect does nothing (0.5 s placeholder) |
| | egon, mas36 | Gun hardly moves in the inspect |
| | maresleg, maresleg_broken, quadro | Gun hardly moves while each round goes in |
| **4 Fine (17)** | flamer, flamer_daybreaker, flamer_topaz, mk108, panzerschreck, stinger, pepperbox, liberator | Only the rare charge / unjam clips are stiff |
| | heavy_revolver, _lilmac, _protege, flaregun, n_i_4_n_i, missile_launcher, amat, amat_penance, amat_subtlety | Nothing worth fixing |

Also seen: `gun_henry_counter` has no proper name in the language file.

## How far to trust it

- **Calibration:** the clips from before the hand-keyed rework flag as they should. The old MK108 flags for the arm end on all 13
  clips and for the arm through the gun on 11; the current one on none. Limits are the worst that MineAssault's own guns (41 families,
  607 clips) or an approved clip reaches, so most approved clips pass by design.
- **Approved work that flags:** henry loading (4 frames), quadro loading, light_revolver running. All other approved reloads and
  inspects pass.
- **Weak check:** a hand twisted off the arm only flags past 145 degrees, because approved inspects reach 144. Bad bends below that
  need the eye.
- **Running:** judged from two photos per gun; the scan alone missed stg77, minigun_hell and lasrifle.
- **Not done:** video of every clip, Quake Pro FOV, scopes, shaders, and the camera-nudge test for flickering faces. The overlapping
  faces in the table are from the model files only.

## Every finding

Numbers are cm2 (arm through the gun, faces overlap), frames (arm end, elbow), cm (grip, reach), seconds (pause, nothing happens) or a
share of the clip (gun sits still, out of view).

| Gun | Findings |
|---|---|
| aberrator | **hand off the grip**: loadStart (49)<br>**gun sits still**: charge (0.677), unjam (0.677) |
| am180 | **hand off the grip**: inspect (9.44 at 3.3 s), inspectEmpty (9.44 at 3.3 s), inspectUnloaded (9.44 at 3.3 s), loadStart (26.5) |
| amat | none |
| amat_penance | none |
| amat_subtlety | none |
| autoshotgun | **hand off the grip**: inspect (24.3 at 1.6 s), inspectEmpty (24.3 at 1.6 s), inspectUnloaded (24.3 at 1.6 s), loadStart (48)<br>**nothing happens**: charge (0.233)<br>**gun sits still**: charge (1), inspect (0.898), inspectEmpty (0.898), inspectUnloaded (0.898), reloadEmpty (0.636), reloadTactical (0.636), unjam (0.821), unload (0.957)<br>**pause**: reloadEmpty (0.467 at 0.7 s), reloadTactical (0.467 at 0.7 s), unload (0.467 at 0.7 s) |
| autoshotgun_heretic | **hand off the grip**: charge (51.2 at 0.0 s), loadStart (72.6), unjam (51.2 at 0.0 s)<br>**nothing happens**: inspect (3.23), inspectEmpty (3.23), inspectUnloaded (3.23)<br>**gun sits still**: inspect (1), inspectEmpty (1), inspectUnloaded (1), loadStart (0.72), reloadEmpty (0.745), reloadTactical (0.745), unload (0.789)<br>**pause**: loadStart (0.567 at 1.6 s), reloadEmpty (2.47 at 3.2 s), reloadTactical (2.47 at 3.2 s) |
| autoshotgun_sexy | **hand off the grip**: charge (51.2 at 0.0 s), loadStart (72.6), unjam (51.2 at 0.0 s)<br>**nothing happens**: inspect (3.23), inspectEmpty (3.23), inspectUnloaded (3.23)<br>**gun sits still**: inspect (1), inspectEmpty (1), inspectUnloaded (1), loadStart (0.72), reloadEmpty (0.745), reloadTactical (0.745), unload (0.789)<br>**pause**: loadStart (0.567 at 1.6 s), reloadEmpty (2.47 at 3.2 s), reloadTactical (2.47 at 3.2 s) |
| autoshotgun_shredder | **nothing happens**: charge (0.233)<br>**gun sits still**: charge (1), inspect (0.898), inspectEmpty (0.898), unjam (0.821) |
| bolter | **nothing happens**: inspect (0.5)<br>**gun sits still**: inspect (1), unjam (0.686) |
| carbine | **hand off the grip**: charge (15.7 at 0.7 s), loadStart (31.3)<br>**gun sits still**: charge (1), inspect (0.672), inspectEmpty (0.672), inspectUnloaded (0.672), loadStart (0.779), reloadEmpty (0.756), reloadTactical (0.756), unload (0.682) |
| charge_thrower | **faces overlap**: model (1.06)<br>**pause**: loadStart (2 at 2.5 s), reloadEmpty (2 at 2.5 s), reloadTactical (2 at 2.5 s)<br>**gun sits still**: loadStart (0.826), reloadEmpty (0.826), reloadTactical (0.826) |
| chemthrower | **hand off the grip**: reloadEmpty (24.4), reloadTactical (24.4)<br>**nothing happens**: inspect (0.5)<br>**gun sits still**: inspect (1)<br>**pause**: reloadEmpty (0.367 at 1.3 s) |
| coilgun | **faces overlap**: model (8.04)<br>**nothing happens**: inspect (0.5)<br>**gun sits still**: inspect (1) |
| congolake | **arm through the gun**: inspect (123 at 4.8 s), inspectEmpty (123 at 4.8 s)<br>**pause**: inspect (1.17 at 2.3 s), inspectEmpty (1.17 at 2.3 s) |
| double_barrel | **hand off the grip**: inspect (30.1 at 1.2 s), inspectEmpty (30.1 at 1.2 s)<br>**gun sits still**: inspect (1), inspectEmpty (1)<br>**pause**: loadStart (0.7 at 1.3 s), reloadEmpty (0.7 at 1.3 s), reloadTactical (0.7 at 1.3 s) |
| double_barrel_sacred_dragon | **hand off the grip**: inspect (12.9 at 1.2 s), inspectEmpty (12.9 at 1.2 s)<br>**gun sits still**: inspect (1), inspectEmpty (1)<br>**pause**: loadStart (0.7 at 1.3 s), reloadEmpty (0.7 at 1.3 s), reloadTactical (0.7 at 1.3 s) |
| egon | **gun sits still**: inspect (0.867), inspectEmpty (0.867) |
| fatman | **arm end shows**: inspect (14), inspectEmpty (14), unjam (14)<br>**arm through the gun**: loadStart (86.1 at 0.1 s), reloadEmpty (86.1 at 0.1 s), reloadTactical (86.1 at 0.1 s)<br>**gun sits still**: inspect (0.689), inspectEmpty (0.689), unjam (0.767)<br>**pause**: loadStart (0.467 at 1.4 s), reloadEmpty (0.467 at 1.4 s), reloadTactical (0.467 at 1.4 s) |
| fireext | **hand off the grip**: reloadEmpty (11.2), reloadTactical (11.2)<br>**nothing happens**: inspect (0.5)<br>**gun sits still**: inspect (1)<br>**pause**: reloadEmpty (0.367 at 1.3 s) |
| flamer | **pause**: unjam (0.333 at 0.6 s) |
| flamer_daybreaker | **pause**: unjam (0.333 at 0.6 s) |
| flamer_topaz | **pause**: unjam (0.333 at 0.6 s) |
| flaregun | none |
| fliegerfaust | **arm end shows**: unjam (10)<br>**arm out of reach**: loadStart (50.7 at 0.8 s), reloadEmpty (50.7 at 0.8 s), reloadTactical (50.7 at 0.8 s), unjam (83.6 at 0.8 s)<br>**faces overlap**: model (27.7)<br>**gun out of view**: unjam (0.615 at 1.8 s)<br>**pause**: unjam (0.733 at 1.7 s) |
| folly | **faces overlap**: model (98.9)<br>**nothing happens**: inspect (0.5)<br>**gun sits still**: inspect (1) |
| g3 | **hand off the grip**: loadStart (57.9) |
| g3_zebra | **hand off the grip**: loadStart (32.1)<br>**gun sits still**: charge (0.722), inspect (0.898), inspectEmpty (0.898), inspectUnloaded (0.898), unjam (0.743), unload (1) |
| greasegun | **hand off the grip**: loadStart (32.9)<br>**gun sits still**: loadStart (0.647), reloadEmpty (0.656), reloadTactical (0.656), unjam (0.732), unload (0.682) |
| hangman | **hand off the grip**: loadStart (29.9) |
| heavy_revolver | **faces overlap**: model (7.57) |
| heavy_revolver_lilmac | **faces overlap**: model (1.37) |
| heavy_revolver_protege | **faces overlap**: model (1.37) |
| henry | **arm end shows**: loadLoop (4)<br>**elbow jumps**: unjam (1 at 2.6 s)<br>**pause**: charge (0.333 at 0.4 s)<br>**gun sits still**: loadLoop (0.625) |
| henry_counter | **arm end shows**: loadLoop (4)<br>**elbow jumps**: unjam (1 at 2.6 s)<br>**pause**: charge (0.333 at 0.4 s)<br>**gun sits still**: loadLoop (0.625) |
| henry_lincoln | **arm end shows**: loadLoop (4)<br>**elbow jumps**: unjam (1 at 2.6 s)<br>**pause**: charge (0.333 at 0.4 s)<br>**gun sits still**: loadLoop (0.625) |
| lag | **hand off the grip**: charge (15.7), loadStart (39.2) |
| laser_pistol | **arm through the gun**: loadStart (125 at 0.6 s), reloadEmpty (125 at 0.6 s), reloadTactical (125 at 0.6 s)<br>**pause**: loadStart (0.667 at 2.0 s), reloadEmpty (0.667 at 2.0 s), reloadTactical (0.667 at 2.0 s), unjam (0.333 at 1.5 s)<br>**gun sits still**: unjam (0.782) |
| laser_pistol_morning_glory | **arm through the gun**: loadStart (125 at 0.6 s), reloadEmpty (125 at 0.6 s), reloadTactical (125 at 0.6 s)<br>**pause**: loadStart (0.667 at 2.0 s), reloadEmpty (0.667 at 2.0 s), reloadTactical (0.667 at 2.0 s), unjam (0.333 at 1.5 s)<br>**gun sits still**: unjam (0.782) |
| laser_pistol_pew_pew | **arm through the gun**: loadStart (141 at 0.6 s), reloadEmpty (141 at 0.6 s), reloadTactical (141 at 0.6 s)<br>**pause**: loadStart (0.667 at 2.0 s), reloadEmpty (0.667 at 2.0 s), reloadTactical (0.667 at 2.0 s), unjam (0.333 at 1.5 s)<br>**gun sits still**: unjam (0.782) |
| lasrifle | **gun sits still**: inspect (0.846), inspectEmpty (0.846), loadStart (0.909), reloadEmpty (0.909), reloadTactical (0.909), unjam (0.889)<br>**pause**: loadStart (1.33 at 1.7 s), reloadEmpty (1.33 at 1.7 s), reloadTactical (1.33 at 1.7 s), unjam (0.433 at 1.3 s) |
| liberator | **faces overlap**: model (2.52)<br>**gun sits still**: unjam (1) |
| light_revolver | **gun out of view**: sprint (0.789 at 0.1 s) |
| light_revolver_atlas | **gun out of view**: sprint (0.789 at 0.1 s) |
| m2 | **hand off the grip**: reloadEmpty (52.7), reloadTactical (52.7)<br>**nothing happens**: inspect (0.5)<br>**gun sits still**: inspect (1)<br>**pause**: reloadEmpty (0.367 at 1.3 s) |
| maresleg | **elbow jumps**: charge (4 at 1.0 s), unjam (7 at 0.0 s)<br>**gun sits still**: loadLoop (0.68) |
| maresleg_broken | **gun sits still**: loadLoop (0.68) |
| mas36 | **gun sits still**: charge (0.744), inspect (0.744), inspectEmpty (0.744) |
| minigun | **faces overlap**: model (2.17)<br>**nothing happens**: charge (1.03), unjam (1.03)<br>**gun sits still**: charge (1), inspect (0.767), inspectEmpty (0.767), unjam (1) |
| minigun_hell | **faces overlap**: model (4.32)<br>**nothing happens**: charge (1.03), unjam (1.03)<br>**gun sits still**: charge (1), inspect (0.767), inspectEmpty (0.767), unjam (1) |
| minigun_lacunae | **faces overlap**: model (2.17)<br>**nothing happens**: charge (1.03), unjam (1.03)<br>**gun sits still**: charge (1), inspect (0.767), inspectEmpty (0.767), unjam (1) |
| missile_launcher | none |
| missile_launcher_laser | **pause**: reloadEmpty (0.967 at 1.7 s), reloadTactical (0.967 at 1.7 s)<br>**gun sits still**: reloadEmpty (0.908), reloadTactical (0.908) |
| mk108 | **nothing happens**: charge (0.7)<br>**gun sits still**: charge (1), unjam (0.811) |
| n_i_4_n_i | none |
| panzerschreck | **gun out of view**: unjam (0.705 at 0.3 s)<br>**pause**: unjam (0.467 at 1.2 s) |
| pepperbox | **pause**: charge (0.467 at 0.5 s), unjam (2 at 2.9 s)<br>**gun sits still**: charge (1), unjam (0.758) |
| quadro | **gun out of view**: unjam (0.574 at 0.7 s)<br>**gun sits still**: loadLoop (0.767)<br>**pause**: unjam (0.467 at 1.2 s) |
| spas12 | **pause**: inspect (1.2 at 2.3 s), inspectEmpty (1.2 at 2.3 s) |
| star_f | **hand off the grip**: loadStart (6.71)<br>**gun sits still**: charge (0.731), inspect (0.733), inspectEmpty (0.733), inspectUnloaded (0.733), unjam (0.792)<br>**pause**: inspect (1.1 at 1.5 s), inspectEmpty (1.1 at 1.5 s), inspectUnloaded (1.1 at 1.5 s), reloadEmpty (0.733 at 1.2 s), reloadTactical (0.733 at 1.2 s) |
| stg77 | **hand off the grip**: loadStart (18.2)<br>**gun sits still**: charge (0.645), unjam (0.645) |
| stinger | **pause**: unjam (0.467 at 1.2 s) |
| tau | **gun out of view**: sprint (1)<br>**gun sits still**: inspect (0.867), inspectEmpty (0.867) |
| tesla_cannon | **hand off the grip**: loadEnd (34.2 at 0.4 s), loadStart (34.2)<br>**nothing happens**: charge (0.5), inspect (2), inspectEmpty (2), unjam (0.5)<br>**gun sits still**: charge (1), inspect (1), inspectEmpty (1), unjam (1) |
| uzi | **hand off the grip**: loadStart (47.4)<br>**faces overlap**: model (50)<br>**gun sits still**: loadStart (0.717), reloadEmpty (0.732), reloadTactical (0.732), unjam (0.693), unload (0.724)<br>**pause**: reloadEmpty (0.733 at 1.2 s), reloadTactical (0.733 at 1.2 s) |
