package com.wf.wfntm.grenade.client;

import com.hbm.client.render.entity.RenderGenericGrenade;
import com.hbm.client.render.entity.RenderGrenadeUniversal;
import com.hbm.entity.ModNtmEntities;
import com.hbm.entity.grenade.EntityGrenadeBouncyGeneric;
import com.hbm.entity.grenade.EntityGrenadeUniversal;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.wf.mineassault.grenade.GrenadeContent;
import com.wf.mineassault.grenade.client.WickFx;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.grenade.NtmGrenades;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Thrown NTM grenades drawn with the models held in MineAssault's hands; anything unconverted stays NTM's. */
@EventBusSubscriber(modid = WfNtm.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class NtmGrenadeRenderers {
    /** Entity centre to the drawn stick's wick, blocks. */
    private static final float WICK = 0.12F;

    private NtmGrenadeRenderers() {
    }

    // LOWEST: replaces NTM's own registration
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void register(EntityRenderersEvent.RegisterRenderers e) {
        e.registerEntityRenderer(ModNtmEntities.GRENADE_UNIVERSAL.get(), Universal::new);
        e.registerEntityRenderer(ModNtmEntities.GRENADE_BOUNCY_GENERIC.get(), Stick::new);
    }

    /** The pack model in the ground transform, centred on the entity, tumbling about X. */
    private static void draw(ItemStack look, Entity entity, float yaw, float spin, boolean landed, PoseStack pose,
                             MultiBufferSource buffers, int light) {
        pose.pushPose();
        pose.translate(0, entity.getBbHeight() / 2, 0);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.mulPose(Axis.XP.rotationDegrees(spin));
        if (landed) {
            pose.mulPose(Axis.ZP.rotationDegrees(-80F));
        }
        Minecraft.getInstance().getItemRenderer().renderStatic(look, ItemDisplayContext.GROUND, light,
                OverlayTexture.NO_OVERLAY, pose, buffers, entity.level(), entity.getId());
        pose.popPose();
    }

    private static final class Universal extends EntityRenderer<EntityGrenadeUniversal> {
        private final EntityRenderer<EntityGrenadeUniversal> ntm;

        Universal(EntityRendererProvider.Context context) {
            super(context);
            ntm = new RenderGrenadeUniversal(context);
        }

        @Override
        public void render(EntityGrenadeUniversal entity, float yaw, float partialTick, PoseStack pose,
                           MultiBufferSource buffers, int light) {
            ItemStack look = NtmGrenades.look(entity.getGrenadeItem());
            if (look == null) {
                ntm.render(entity, yaw, partialTick, pose, buffers, light);
                return;
            }
            // pin and lever are gone once it is in the air
            look.set(GrenadeContent.GRENADE_LIVE.get(), Unit.INSTANCE);
            draw(look, entity, Mth.lerp(partialTick, entity.yRotO, entity.getYRot()),
                    (float) Mth.lerp(partialTick, entity.prevSpin, entity.spin), entity.getBounces() > 0,
                    pose, buffers, light);
        }

        @Override
        public @Nullable ResourceLocation getTextureLocation(EntityGrenadeUniversal entity) {
            return null;
        }
    }

    private static final class Stick extends EntityRenderer<EntityGrenadeBouncyGeneric> {
        private final EntityRenderer<EntityGrenadeBouncyGeneric> ntm;

        Stick(EntityRendererProvider.Context context) {
            super(context);
            ntm = new RenderGenericGrenade<>(context);
        }

        @Override
        public void render(EntityGrenadeBouncyGeneric entity, float yaw, float partialTick, PoseStack pose,
                           MultiBufferSource buffers, int light) {
            ItemStack look = NtmGrenades.stickLook(entity.getGrenade());
            if (look == null) {
                ntm.render(entity, yaw, partialTick, pose, buffers, light);
                return;
            }
            float age = entity.tickCount + partialTick;
            float tumbleYaw = entity.getId() * 37F, spin = age * 18F;
            // the wick is the pin node: the assembled look keeps it
            draw(look, entity, tumbleYaw, spin, false, pose, buffers, light);
            if (WickFx.ready()) {
                Vector3f tip = new Quaternionf().rotationY(tumbleYaw * Mth.DEG_TO_RAD).rotateX(spin * Mth.DEG_TO_RAD)
                        .transform(new Vector3f(0, WICK, 0)).add(0, entity.getBbHeight() / 2, 0);
                // smoke trails behind the flight, and rises once it lies still
                Vector3f trail = entity.getDeltaMovement().scale(-1).add(0, 0.25, 0).normalize().toVector3f();
                WickFx.burning(buffers, pose.last().pose(), tip,
                        entityRenderDispatcher.cameraOrientation(), trail, 0.09F, age / 20F, entity.getId() * 0.31F % 1);
            }
        }

        @Override
        public @Nullable ResourceLocation getTextureLocation(EntityGrenadeBouncyGeneric entity) {
            return null;
        }
    }
}
