# Grenade and dynamite animation: research notes (24 Dec 2026)

Rows marked *full* come from the whole text (figures not viewed, text only). The rest are search summaries. Nothing here was
measured in our game unless it says so.

## What was found, and what we did with it

| Finding | Source | Used here |
|---|---|---|
| Anticipation makes an action readable, but a long wind-up reads as input lag; players see it thousands of times, so keep it short. | [Infinity Ward animator AMA](https://pcgamer.com/informative-infinity-ward-animator-talks-fps-design-animations), [common mistakes in game animation](https://www.gamedeveloper.com/programming/common-mistakes-in-game-animation) | Pin pull unchanged. Lighting takes 24 ticks (1.2 s) on purpose: it is the cost of dynamite. |
| Responsiveness competes with natural motion; it matters more the harder the moment is. | Jörg et al., SAP 2012; [Normoyle & Jörg, MIG 2014](https://core.ac.uk/download/76389183.pdf) | Letting go cancels lighting at once and costs nothing. |
| An overarm throw accelerates trunk, then arm, then hand, then follows through. Summary only. | [Overhead throwing phases](https://pmc.ncbi.nlm.nih.gov/articles/PMC3445080) | Not applied: the first-person throw is still MineAssault's two-part spring. Next thing to try. |
| Sprite fire reads well with few particles when the shader carries the look; smoke is low-frequency. | [GPU Gems ch. 6](https://developer.nvidia.com/gpugems/GPUGems/gpugems_ch06.html), [GPU Gems 3 ch. 23](https://developer.nvidia.com/gpugems/GPUGems3/gpugems3_ch23.html) | One quad each for flame and sparks, seven noise puffs for smoke. |
| *Full.* Soft particles fade a sprite by `saturate((sceneZ - particleZ) * scale)`, through a contrast curve so the fade has no visible edge. Needs the scene depth as a texture; their sample lost 25-60% frame rate in a deliberately heavy test. | [NVIDIA SoftParticles](https://developer.download.nvidia.com/whitepapers/2007/SDK10/SoftParticles_hi.pdf) | Not done: puffs can show a hard edge against a wall. |
| Red Dead Redemption lets a lit stick be held ("cooked") before the throw. | [game wiki](https://reddeadredemption2.wiki.fextralife.com/Dynamite) | Fuse runs from the moment the wick catches. |

## Read in full

| Finding | Source | What it means for us |
|---|---|---|
| Elbow extension and shoulder flexion peak together right at release (0.17% of the throw before it). Upper arm internal rotation and trunk flexion peak just after. Healthy throwers, 3D motion capture, n=18. | [Owens et al. 2024](https://hira.hope.ac.uk/4313/1/owens-et-al-2024-alterations-to-the-kinetic-chain-sequence-after-a-shoulder-injury-in-throwing-athletes.pdf) | At `RELEASE_AT` the arm should be at its straightest and fastest; roll and downward follow-through belong after it. Not applied. |
| Long-axis rotations (upper arm roll, forearm pronation) come last, at or near release, after the bending motions. | [Marshall, proximal-to-distal sequencing](https://ojs.ub.uni-konstanz.de/cpa/article/view/2228/2085) | A late forearm roll would sell the throw. Wrist orientation is currently off during the toss because turning it all at once twisted the forearm, so it would have to be a small roll on its own channel. Not applied. |
| Fire: a painted flame profile, distorted by scrolling noise on the height coordinate, more toward the tip, a different noise offset per flame, one or two octaves for a stylised look. | [Fuller et al., procedural volumetric fire](https://web.cs.ucdavis.edu/~hamann/FullerKrishnanMahrousHamannJoyFirePaperFor_I3D2007AsSubmitted11012006.pdf) | `wick_fx.fsh` already does the equivalent in 2D (teardrop, scrolling fbm that grows with height, per-instance seed). Nothing changed. |
| HUD against in-world displays for ammo, health, weapon and navigation. | [Peacocke et al. 2018](https://www.yorku.ca/mack/ec2018.pdf) | Nothing for grenades. |

Could not be fetched: Normoyle & Jörg 2014 (403 at CORE and Penn), a Frontiers throwing paper (503), a Thieme throwing
paper (bot check).

## Gaps

No study was found on grenade fuse cues or warnings, and no developer account of first-person dynamite or lighter
animation. One search on how real fuses burn was refused by the search tool and not retried.

## The lighting beat, in ticks

| Tick | What happens |
|---|---|
| 0 | Off hand brings the lighter in; lid clink |
| 3–7 | Lid flips open, overshoots a little, settles |
| 8 | Dry strike: wheel turns, sparks |
| 12 | Second strike catches; flame grows over 3 ticks |
| 24 | Wick catches: fuse starts, sparks and smoke on the wick |
| 26–29 | Lid snaps shut as the hands part |
