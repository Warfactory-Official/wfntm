package com.wf.wfntm.spray.client;

import com.hbm.client.ChemicalClientEffects;
import com.hbm.client.render.projectile.ChemicalProjectileRenderer;
import com.hbm.inventory.fluid.FluidType;
import com.hbm.inventory.fluid.Fluids;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.spray.NtmSprays;
import com.wf.wflib.mist.MistSystem;
import com.wf.wflib.mist.api.spray.SprayJetEntity;
import com.wf.wflib.mist.api.spray.SprayJetLooks;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** NTM fluids' jets: chemthrower particles + {@link ChemicalProjectileRenderer} (gas / flame clouds, beams). */
public final class NtmSprayLooks {

    private NtmSprayLooks() {
    }

    public static void init(IEventBus modBus) {
        SprayJetLooks.LOOKS.register(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "ntm_fluids"), 0, jet -> {
            FluidType type = NtmSprays.type(jet.fluid());
            if (type == Fluids.NONE) {
                return false;
            }
            ChemicalClientEffects.tick(jet, type);
            return true;
        });
        // replaces WFLib's no-op renderer: mod buses fire in dependency order
        modBus.addListener((EntityRenderersEvent.RegisterRenderers event) ->
                event.registerEntityRenderer(MistSystem.SPRAY_JET.get(), context -> {
                    ChemicalProjectileRenderer<SprayJetEntity> renderer = new ChemicalProjectileRenderer<>(context,
                            new ChemicalProjectileRenderer.Carrier<>() {
                                @Override
                                public FluidType fluid(SprayJetEntity entity) {
                                    return NtmSprays.type(entity.fluid());
                                }

                                @Override
                                public int maxAge(SprayJetEntity entity) {
                                    return entity.jet().maxAge();
                                }
                            });
                    renderer.gem();
                    return renderer;
                }));
    }
}
