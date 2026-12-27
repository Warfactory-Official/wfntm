// NTM delivery drones (tools/ntm_drone_pack.py): what hangs in the frame. 0 nothing, 1 crate, 2 barrel.
function updateBones(context) {
    var cargo = context.getLever("cargo");
    context.setBoneVisible("crate", cargo == 1);
    context.setBoneVisible("barrel", cargo == 2);
    return createPoseBuilder();
}
