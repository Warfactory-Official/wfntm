package com.wf.wfntm.empyrean;


/** Only loaded when Empyrean is installed ({@link NtmCoverage#EMPYREAN}). */
public final class EmpyreanCompat {

    private EmpyreanCompat() {
    }

    public static void init() {
        NtmEnvironment.init();
        NtmOrbits.init();
    }
}
