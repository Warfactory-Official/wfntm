package com.wf.wfntm.empyrean;

/** On NTM: Space's terrain classes (mixin): the cube planet they build their surfaces, caves and deposits on, or null. */
public interface CubeTerrain {
    void wfntm$setGround(CubeGround ground);

    CubeGround wfntm$ground();

    static CubeGround of(Object terrain) {
        return terrain instanceof CubeTerrain on ? on.wfntm$ground() : null;
    }
}
