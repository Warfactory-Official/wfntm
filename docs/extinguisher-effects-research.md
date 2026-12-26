# Fire extinguisher effects: what was read and what was built

Water, foam and sand are drawn by `gun/client/NtmExtinguisherFx.java` and the `spray*` shaders in
`assets/wfntm/shaders/core`. The server still decides what is hit, put out and covered; this is only the look and sound.

## Water: a cone of air with drops in it

Realistic water, and then a solid blocky jet, looked wrong next to blocks. The water is a straight cone, as wide as the
one the server hits in: pale puffs that rush out, are held up by the air, swell and thin, and blue drops that fly further
and splash. Both use the game's own puff particle sprites and the biome's water colour, so resource packs change them too.

## Foam: thickness drawn as one surface

- Simon Green (NVIDIA, GDC 2010) adds particle thickness with additive blending and shades the sum as one surface [1].
  **Used**, with the normal taken from the slope of the thickness, which needs one pass fewer.
- Van der Laan et al. smooth the surface by curvature flow over many passes [2]. **Not used**: a thin jet has little
  surface to smooth, and the passes cost time per frame.
- Akinci et al. turn foam thickness into brightness by a soft step and darken hollows [3]. **Used**: foam is lit by light
  that wraps around it, and is darker in its creases. Clots are lumpy by noise, swell after leaving the nozzle, stick
  where they land and sink away.
- An overview of game foam methods [4] covers texture-based foam for open water. **Not used**: there is no water plane.

## Sand: grains, not a surface

- Royer et al. filmed falling sand and found it gathers into clusters, from cohesion far weaker than a liquid's
  surface tension [5]. **Used**: sand flies in loose pinches, never as a joined surface.
- Each pinch is one quad whose shader draws the separate grains, and past the distance where grains are smaller than a
  pixel it draws their average cover, so it does not flicker. A little soft dust goes with it, and grains bounce.

## Sound

Real recordings, all CC0 (public domain) on each one's own freesound.org page, so they may be cut, shipped and sold
without credit. `tools/extinguisher_sounds.py` cuts them. Each of water, foam and sand has a start, a loop, a stop and a
landing.

| Recording | By | Used for |
|---|---|---|
| [Garden Hose Spraying](https://freesound.org/s/684884/) | DrinkingPeter | water jet |
| [water_hose](https://freesound.org/s/754321/) | KenneysGarage | water start |
| [Hose Sounds](https://freesound.org/s/435052/) | JazzyBay | water stop, water on concrete |
| [Carbon dioxide fire extinguisher; long blast](https://freesound.org/s/676004/) | craigsmith | foam start, jet, stop |
| [Fire Hose Spray Foam](https://freesound.org/s/438628/) | craigsmith | foam landing |
| [Spraying Noise](https://freesound.org/s/852533/) | Seth_Makes_Sounds | the dry air behind the sand |
| [SAND POUR](https://freesound.org/s/627070/) | nicoproson | sand in the jet, sand landing |

Mastering sets them outdoors: treble softened, a bounce off the ground and off things around, a faint tail, loops at one
loudness and each start and stop level with its loop. In game they play through WFLib's sound engine, which muffles them
with distance and adds the room's reverb indoors. The jet is heard from the nozzle's tip, the landing from where the thick
of the jet comes down, as loud as there is jet coming down.

The cuts come from freesound's HQ previews; the originals need an account. The water loop is a stretch of the hose without
a gurgle in it. "sandfall" (326302, 326304) was left out: it is an edit of another person's recording.

## Cost

Measured at 1920x1080 in a dev client without Sodium or a shader pack, median of 600 frames:

| | nothing | 1 spraying | 8 spraying |
|---|---|---|---|
| water | 0.7 ms | 0.7 ms | 0.9 ms |
| foam | 0.6 ms | 0.7 ms | 1.9 ms |
| sand | 0.6 ms | 0.7 ms | 1.2 ms |

At most 12000 bits exist at once, over all jets.

## Not checked

- Shader packs: no Iris build for this version was at hand.
- Sources [2] to [5] were read in part, for the method; the numbers in the code were set by eye in game.

## Sources

1. https://developer.download.nvidia.com/presentations/2010/gdc/Direct3D_Effects.pdf
2. https://www.win.tue.nl/~wstahw/edu/2IV05/andrei/particle_rendering/provided/p91-van_der_laan.pdf
3. https://cg.informatik.uni-freiburg.de/publications/2013_WSCG_screenSpaceFoamRendering.pdf
4. https://80.lv/articles/breakdown-back-approaches-to-realtime-foam-rendering/
5. https://jfi.uchicago.edu/~jaeger/group/JaegerGroupPapers/granular/2009RoyerGranStreams.pdf
