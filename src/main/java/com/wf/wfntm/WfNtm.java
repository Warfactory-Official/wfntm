package com.wf.wfntm;

import com.wf.wfntm.emp.NtmEmp;
import net.neoforged.fml.common.Mod;

@Mod(WfNtm.MOD_ID)
public final class WfNtm {

    public static final String MOD_ID = "wfntm";

    public WfNtm() {
        NtmEmp.init();
    }
}
