// wfntm richard (tools/ntm_turret_pack.py): NTM RenderTurret* motion on CA part state.
function updateBones(context) {
    var builder = createPoseBuilder();
    builder.setRotation("mount", 0, -context.getPartYRot("turret"), 0);
    builder.setRotation("head", context.getPartXRot("turret"), 0, 0);
    var loaded = context.getWeaponRemainAmmo("turret", 0);
    for (var i = 0; i < 17; i++) context.setBoneVisible("missile_" + i, i < loaded);
    return builder;
}
