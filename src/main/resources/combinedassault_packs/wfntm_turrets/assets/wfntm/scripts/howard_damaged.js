// wfntm howard_damaged (tools/ntm_turret_pack.py): NTM RenderTurret* motion on CA part state.
function updateBones(context) {
    var builder = createPoseBuilder();
    builder.setRotation("mount", 0, -context.getPartYRot("turret"), 0);
    builder.setRotation("head", context.getPartXRot("turret"), 0, 0);
    var rate = context.getWeaponSpin("turret", 0);
    if (rate >= 1 && context.getWeaponShotSeconds("turret", 0) > 0.5) rate = 0;
    var spin = context.getFloat("spin", 0) + rate * 45.0 * 20 * context.frameSeconds();
    spin = spin % 360;
    context.setFloat("spin", spin);
    builder.setRotation("barrels_top", 0, 0, 1 * spin);
    builder.setRotation("barrels_bottom", 0, 0, -1 * spin);
    return builder;
}
