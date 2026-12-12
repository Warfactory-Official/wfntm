// wfntm himars (tools/ntm_turret_pack.py): NTM RenderTurret* motion on CA part state.
function updateBones(context) {
    var builder = createPoseBuilder();
    builder.setRotation("mount", 0, -context.getPartYRot("turret"), 0);
    builder.setRotation("head", context.getPartXRot("turret"), 0, 0);
    var r = context.getWeaponReload("turret", 0);
    var out = r <= 0 ? 0 : r < 0.5 ? r * 2 : (1 - r) * 2;
    builder.setTranslation("crane", 0, 0, 5 * out);
    var left = context.getWeaponRemainAmmo("turret", 0);
    var round = context.getWeaponRound("turret", 0);
    var loaded = round.indexOf("227mm/") >= 0 ? round.substring(round.indexOf("227mm/") + 6) : "";
    var types = {"small": 6, "small_he": 6, "small_wp": 6, "small_tb": 6, "small_lava": 6, "small_mini_nuke": 6, "large": 1, "large_tb": 1};
    for (var t in types) {
        context.setBoneVisible("pod_" + t, t == loaded);
        for (var i = 0; i < types[t]; i++) context.setBoneVisible("cap_" + t + "_" + i, t == loaded && i < left);
    }
    return builder;
}
