# Weapon effects and recoil: research and what was built

2026-12-24. Tracers, energy weapons, the Tesla Cannon, rockets, the plasma grenade and recoil.

## Sources, and how much of each was read

| Source | Read |
|---|---|
| [xEdit record definitions for New Vegas](https://raw.githubusercontent.com/TES5Edit/TES5Edit/dev-4.1.6/Core/wbDefinitionsFNV.pas) | The projectile, explosion and impact records. Field names only: it holds no values. |
| [Interview thesis on gun feel, diva2:1971715](https://www.diva-portal.org/smash/get/diva2:1971715/FULLTEXT01.pdf) | Chapters 4.1 to 4.2.1 in full, the rest in part. Ten developer interviews. |
| [Witschel & Wressnegger 2020, arXiv 2004.12183](https://arxiv.org/abs/2004.12183) | The parts on recoil. The paper is about detecting aimbots. |
| [Smith 1991, UCT thesis](https://open.uct.ac.za/bitstreams/4505ca73-91fc-4f1f-bf2e-03455898d539/download) | Results 5.1 to 5.3. Measured recoil of real rifles on real shooters. |
| [Seeburrun et al. 2024](https://doi.org/10.3389/fbioe.2024.1352387) | The passages on recoil. |
| Fallout wikis, GECK wiki, Nexus Mods | **Not read.** They refuse automated reading. |

Fallout 3 and New Vegas are not installed here, so nothing was compared against the running games. No peer-reviewed
study of recoil *design* in shooters turned up: the thesis is the nearest thing, and it is interviews, not measurements.

## How the Fallout engine builds a shot

A shot is several records, each with its own light and lifetime:

- **Projectile**: beam, missile, lobbed or flame; a light on the projectile; a separate muzzle flash with its own light
  and duration; a fade time; a tracer *chance*.
- **Impact**: an effect with a duration, aligned to the surface or the projectile, plus a decal.
- **Explosion**: a light, a placed object, and an image-space modifier (a screen tint) with its own radius.

`RoundFx` and the shader `wfntm:round_fx` follow that recipe. All of it is procedural; no Fallout asset is used.

## What was wrong, and what changed

| Weapon | Cause | Now |
|---|---|---|
| Bullet tracers | NTM's solid prism, 1/16 m thick and one tick long (45 m at 900 m/s), started at the eye | A streak about a pixel or two wide, 9 m at most, along the drawn path from the muzzle |
| Lasers | A plain line | White-hot core that dies first, coloured sheath, muzzle glow, impact flash, embers, cooling burn, light |
| Tesla Cannon (the "EMP cannon") | Fired the laser round of its capacitors | NTM's own lightning: bursts and stuns where it lands, low wavelength jumps to mobs within 20 blocks |
| Rockets | The shared `rocket_*` configs have no renderer in NTM; each launcher has its own | The launcher's own NTM rocket, with motor flame, smoke and light |
| Quad launcher | Steering was never ported | Aim to steer, see below |
| Plasma grenade | Three flat rings | Flash, ground ring, boiling ball that breaks up, droplets, burn, green light and screen tint. Damage and sound are NTM's |

### Quad launcher steering

NTM (`XFactoryRocket.steeringAccelerate`): while the shooter aims and the rocket is within 100 blocks, it heads for the
point under the crosshair (200-block ray), and flies at up to 4 blocks a tick. Kept: the ranges, the speed and aiming as
the control. Changed: NTM snaps the rocket round in one tick; ours turns at most 30 degrees a tick, so it flies an arc.
The client no longer predicts such a round, because a predicted copy ignores the server's course changes.

## Recoil

What the sources recommend, against MineAssault's model:

| Recommendation | MineAssault |
|---|---|
| Move the weapon more than the camera (thesis) | Has separate weapon and camera shares |
| Do not pull the camera back for the player (thesis; compensation is the skill, Witschel) | Shoulder guns keep their climb |
| A learnable pattern with some variance (thesis) | Per-gun recoil characters |
| A shoulder impulse of 24 to 35 ms (Smith) | Built from the round's momentum and a body spring |

So the model stays. The data was wrong:

- Energy guns were set up as gas or recoil-operated firearms, so a laser rifle kicked like a 5.56. They are now
  recoilless with no powder flash, as in NTM, whose energy guns have an empty recoil function.
- The three Henry lever actions were gas-operated with a flash hider and an assault rifle's recoil. They are now manual,
  bare, with the battle rifle's.
- The zebra G3 was gas-operated. It is now roller-delayed like the plain G3.
