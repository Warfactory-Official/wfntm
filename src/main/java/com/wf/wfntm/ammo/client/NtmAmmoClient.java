package com.wf.wfntm.ammo.client;

import com.hbm.client.particle.BlackPowderCreator;
import com.hbm.client.render.projectile.BulletProjectileRenderer;
import com.hbm.client.render.projectile.TracerRegistry;
import com.hbm.items.weapon.sedna.BulletConfig;
import com.hbm.items.weapon.sedna.BulletConfigs;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.wf.wflib.ammo.api.AmmoItems;
import com.wf.wflib.ammo.api.client.MuzzleEffects;
import com.wf.wflib.round.api.client.ClientRounds;
import com.wf.wflib.round.api.client.RoundRenderer;
import com.wf.wflib.round.api.client.RoundRenderers;
import com.wf.wfntm.ammo.NtmAmmo;
import dev.golem.core.render.RecordingSubmitSink;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

/** NTM tracer of each wfntm variant's config on its WFLib round; black powder muzzle discharge (1.7 Lego numbers). */
public final class NtmAmmoClient {
    private static final BlackPowderCreator BLACK_POWDER = new BlackPowderCreator();

    private NtmAmmoClient() {
    }

    /**
     * Capacitor cartridges keep NTM's flat sprites (they have no case mesh): model {@code cartridge_capacitor} picks
     * standard / overcharge / low wavelength by this property (0 / 0.5 / 1).
     */
    private static void capacitorSprites() {
        ItemProperties.register(AmmoItems.item(NtmAmmo.rl("capacitor")), NtmAmmo.rl("capacitor"),
                (stack, level, entity, seed) -> {
                    String role = AmmoItems.variantOf(stack).id().getPath();
                    return role.endsWith("/overcharge") ? 0.5F : role.endsWith("/ir") ? 1F : 0F;
                });
    }

    public static void init(IEventBus modBus) {
        modBus.addListener((FMLClientSetupEvent e) -> e.enqueueWork(NtmAmmoClient::capacitorSprites));
        MuzzleEffects.MuzzleEffect blackPowder = (level, shooter, muzzle, dir) -> {
            CompoundTag data = new CompoundTag();
            data.putInt("cloudCount", 10);
            data.putFloat("cloudScale", 0.25F);
            data.putFloat("cloudSpeedMult", 0.5F);
            data.putInt("sparkCount", 10);
            data.putFloat("sparkSpeedMult", 0.25F);
            data.putDouble("hX", dir.x);
            data.putDouble("hY", dir.y);
            data.putDouble("hZ", dir.z);
            BLACK_POWDER.makeParticle(level, shooter instanceof Player p ? p : null, level.random, muzzle.x, muzzle.y,
                    muzzle.z, data);
        };
        NtmAmmo.blackPowder().forEach(v -> MuzzleEffects.register(v, blackPowder));
        NtmAmmo.configs().forEach((variant, config) -> RoundRenderers.register(variant, new Tracer(config)));
    }

    /** 1.7 {@code RenderBulletMK4}: length = speed (b/t), rotations from the flight. */
    private static final class Tracer implements RoundRenderer {
        private final ResourceLocation config;
        private final BulletProjectileRenderer.State state = new BulletProjectileRenderer.State();
        private final RecordingSubmitSink sink = new RecordingSubmitSink();

        Tracer(ResourceLocation config) {
            this.config = config;
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, Vec3 nose, boolean burning) {
            throw new UnsupportedOperationException("entity-less rounds only");
        }

        @Override
        public void render(ClientRounds.Round round, float partialTick, PoseStack pose, MultiBufferSource buffers,
                           int light, Vec3 nose) {
            BulletConfig c = BulletConfigs.get(config.toString());
            TracerRegistry.BulletTracer tracer = TracerRegistry.bullet(c.id);
            if (tracer == null) {
                return;
            }
            double vx = round.vx(), vy = round.vy(), vz = round.vz();
            double dx = round.ix(partialTick) - round.ox(), dy = round.iy(partialTick) - round.oy(),
                    dz = round.iz(partialTick) - round.oz();
            double flown = Math.sqrt(dx * dx + dy * dy + dz * dz);
            state.config = c;
            // The streak must not extend behind the round's spawn point on its first frame.
            state.length = Math.min(Math.sqrt(vx * vx + vy * vy + vz * vz), flown);
            assert state.length <= flown;
            state.yaw = (float) Math.toDegrees(Math.atan2(vx, vz));
            state.pitch = (float) Math.toDegrees(Math.atan2(vy, Math.sqrt(vx * vx + vz * vz)));
            state.age = round.age() + partialTick;
            state.lightCoords = light;
            state.cameraOrientation = Minecraft.getInstance().gameRenderer.getMainCamera().rotation();
            pose.pushPose();
            if (c.renderRotations) {
                pose.mulPose(Axis.YP.rotationDegrees(state.yaw - 90F));
                pose.mulPose(Axis.ZP.rotationDegrees(state.pitch + 180F));
            }
            tracer.draw(state, pose, sink);
            pose.popPose();
            sink.flush(buffers, Minecraft.getInstance().level);
        }
    }
}
