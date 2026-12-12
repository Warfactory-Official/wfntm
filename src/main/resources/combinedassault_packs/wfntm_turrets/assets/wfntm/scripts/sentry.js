// wfntm sentry (tools/ntm_turret_pack.py): NTM RenderTurret* motion on CA part state.
function updateBones(context) {
    var builder = createPoseBuilder();
    builder.setRotation("mount", 0, -context.getPartYRot("turret"), 0);
    builder.setRotation("head", context.getPartXRot("turret"), 0, 0);
    var t = context.getWeaponShotSeconds("turret", 0) * 20;
    var shots = context.getWeaponShots("turret", 0);
    var back = t < 2 ? t * 0.5 : Math.max(0, 1 - (t - 2) * 0.25);
    builder.setTranslation(shots % 2 == 1 ? "barrel_l" : "barrel_r", 0, 0, -0.5 * back);
    return builder;
}
