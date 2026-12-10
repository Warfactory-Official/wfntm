# Warfactory: Nuclear Tech Compatibility Project

`wfntm`: NTM Continuum <-> WFLib, AHF, CombinedAssault, MineAssault. NeoForge 1.21.1.

Build needs sibling checkouts, composite-built (not on Maven):
- `NTM-Continuum` on branch `wfntm-api` at `continuum_dir` (default `../../NTM-Continuum`)
- `Golem-Core` on branch `wfntm-api` beside it (Continuum includes `../Golem-Core`)

Gradle and the Continuum build need JDK 25 (`JAVA_HOME`); the mod targets Java 21.
