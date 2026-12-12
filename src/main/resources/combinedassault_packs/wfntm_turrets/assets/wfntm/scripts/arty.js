// wfntm arty (tools/ntm_turret_pack.py): NTM RenderTurret* motion on CA part state.
function updateBones(context) {
    var builder = createPoseBuilder();
    builder.setRotation("mount", 0, -context.getPartYRot("turret"), 0);
    builder.setRotation("head", context.getPartXRot("turret"), 0, 0);
    var t = context.getWeaponShotSeconds("turret", 0) * 20;
    var back = t < 2 ? t * 0.5 : Math.max(0, 1 - (t - 2) * 0.05);
    builder.setTranslation("barrel", 0, 0, -2.5 * back);
    return builder;
}
