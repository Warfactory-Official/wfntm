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
import com.wf.wfntm.gun.NtmCells;
import dev.golem.core.render.RecordingSubmitSink;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/** Look of each wfntm variant on its WFLib round ({@link RoundFx}, or the NTM model of its config); black powder muzzle discharge (1.7 Lego numbers). */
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
        NeoForge.EVENT_BUS.addListener(ItemTooltipEvent.class, e -> {
            if (NtmCells.canister(e.getItemStack())) {  // it is never fired itself: what it feeds, for its speed and weight
                e.getToolTip().set(1, Component.translatable("tooltip.wfntm.imfe_canister", NtmCells.canisterShots(e.getItemStack()))
                        .withStyle(ChatFormatting.GRAY));
            }
        });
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
        NtmAmmo.tracers().forEach((v, rgb) -> RoundFx.style(v, new RoundFx.Style(RoundFx.Kind.TRACER, rgb)));
        NtmAmmo.beams().forEach((v, rgb) -> RoundFx.style(v, new RoundFx.Style(RoundFx.Kind.ENERGY, rgb)));
        NtmAmmo.rockets().forEach(v -> {
            RoundFx.style(v, new RoundFx.Style(RoundFx.Kind.ROCKET, 0));
            RoundRenderers.register(v, new Tracer(NtmAmmo.config(v), true));
        });
        // what is left is a body NTM has a model or flare for: shells, grenades, bolts, signal stars
        NtmAmmo.configs().forEach((variant, config) -> {
            if (!RoundFx.styled(variant)) {
                RoundRenderers.register(variant, new Tracer(config, false));
            }
        });
    }

    /** The rocket NTM draws for the launcher that fired it: its shared {@code rocket_<load>} configs have no look at all. */
    private static ResourceLocation rocket(ResourceLocation config, String gun) {
        String launcher = switch (gun) {
            case "gun_panzerschreck" -> "rpzb";
            case "gun_missile_launcher" -> "ml";
            case "gun_missile_launcher_laser" -> "ncrpa";
            case "gun_fliegerfaust" -> null;
            default -> "qd";
        };
        return ResourceLocation.fromNamespaceAndPath("hbm", launcher == null ? "rocket_ff"
                : config.getPath().replace("rocket_", "rocket_" + launcher + "_"));
    }

    /** 1.7 {@code RenderBulletMK4}: length = speed (b/t), rotations from the flight. */
    private static final class Tracer implements RoundRenderer {
        private final ResourceLocation config;
        private final boolean rocket;
        private final BulletProjectileRenderer.State state = new BulletProjectileRenderer.State();
        private final RecordingSubmitSink sink = new RecordingSubmitSink();

        Tracer(ResourceLocation config, boolean rocket) {
            this.config = config;
            this.rocket = rocket;
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, Vec3 nose, boolean burning) {
            throw new UnsupportedOperationException("entity-less rounds only");
        }

        @Override
        public void render(ClientRounds.Round round, float partialTick, PoseStack pose, MultiBufferSource buffers,
                           int light, Vec3 nose) {
            BulletConfig c = BulletConfigs.get((rocket ? rocket(config, RoundFx.gun(round)) : config).toString());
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
            // A rocket's flame is RoundFx's: 0 leaves out NTM's ribbon.
            state.length = rocket ? 0 : Math.min(Math.sqrt(vx * vx + vy * vy + vz * vz), flown);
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
