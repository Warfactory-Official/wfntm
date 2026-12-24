# NTM's own ammunition models, and where wfntm uses them

Source of truth: NTM's `TracerRegistry` (what a round looks like in flight) and each weapon's renderer (what a gun draws loaded).
`tools/obj_ammo_glb.py <name> <obj> <group> <texture> <scale>` turns one OBJ group into a round GLB (metres, base at the origin, nose +Z) that WFLib
uses as the cartridge / held round / item / ground model of a **caseless** load (`ProjectileLook.Override.withModel`).

## In flight (all via the NTM tracer, `NtmAmmoClient.Tracer`: every wfntm variant that has an NTM config)
| NTM round | NTM model | wfntm variant |
|---|---|---|
| nuke_standard / demo / high | fatman.obj `MiniNuke` (0.125) | `wfntm:ntm_nuke/standard` |
| folly_nuke | projectiles.obj `MissileMIRV` (0.5) | `wfntm:folly/nuke` |
| ct_mortar, ct_mortar_charge | charge_thrower.obj `Mortar` (0.0583, `--nose +z --bore`) | `wfntm:ct/mortar`, `ct/mortar_charge` |
| ct_hook | charge_thrower.obj `Hook` (0.0583, `--nose +z --bore`) + HookWire | `wfntm:ct/hook` (rope is ours now: `NtmGrapple`) |
| rocket_rpzb_*, rocket_ncrpa_*, nuke_hive | panzerschreck.obj `Rocket` (0.125) | `wfntm:ntm_rocket/*` |
| rocket_ml_* | missile_launcher.obj `Missile` (0.25) | missile launcher rounds |
| rocket_qd_* | projectiles.obj `Rocket` (1.0) | quadro rounds |
| g40_*, shell_*, nuke_tots | projectiles.obj `Grenade` (0.25) | 40 mm / 240 mm / tots |
| g26_flare / supply / weapon | flare sprite tinted red / blue / green | `wfntm:26mm_flare/*` |

## As the item, ground drop, and the round a gun carries (this work)
Done (caseless, own calibre, NTM model on the cartridge): mini nuke (`ntm_nuke/standard`, 484 x 250 mm), mortar charge and heavy mortar charge
(`ct/mortar*`, 922 x 250 mm), grappling hook (`ct/hook`, 734 x 487 mm). Seen on the ground in the harness; not yet seen in an inventory slot.
Flare shells: cased calibre, so no model override; they take NTM's flare colours (red / blue / green) and the flare gun carries them in its reload.

Not done, and why:
- **Cased calibres** (`folly` brass, `26mm_flare` aluminium, `ntm_rocket`, `227mm`): WFLib only takes a model for caseless loads. The folly shell, panzerschreck rocket,
  missile and quadro rocket models would need a caseless calibre or a WFLib change.
- **Carried in the gun**: only the flare gun (and anything on a MineAssault donor family with a `held_round` frame) shows its round during reload. The fatman, charge
  thrower, folly, stinger, panzerschreck, missile launcher, quadro and fliegerfaust reload clips have no held round; they need a held_round frame plus a round channel
  in the clip, as the flare now has (`tools/flare_break.py`).
- Magazines (aberrator, bolter, carbine ...): NTM's `Magazine` / `Bullet` parts are part of those guns' own models and already ride the MA magazine items.
