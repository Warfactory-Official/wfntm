package com.wf.wfntm.gun;

import com.mojang.serialization.Codec;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.gun.GunLogic;
import com.wf.mineassault.gun.Guns;
import com.wf.mineassault.pack.api.feature.Features;
import com.wf.mineassault.pack.api.feature.GunFeature;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.gun.client.NtmGrappleClient;
import com.wf.wflib.round.api.ImpactContext;
import com.wf.wflib.round.api.ImpactEffects;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Unit;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Charge thrower grappling hook on WFLib physics. The {@code ct/hook} round carries the {@link #GRAPPLE} impact effect: where it
 * lands (block or entity) a rope is fixed to the shooter. While the shooter holds the thrower:
 * <ul>
 * <li>alt-fire key toggles reeling (the server cannot see the jump key): reel in (accelerate towards the anchor, the rope shortens to follow); within {@link #CATCH} the hook lets go;</li>
 * <li>sneak held: brake (speed halves each tick, the rope keeps its length);</li>
 * <li>neither: the rope is a constraint, the player swings on it and cannot get further away than its length.</li>
 * </ul>
 * The hook also lets go when the shooter reloads the thrower (rounds go up), puts it away, dies, changes dimension, or the
 * anchor entity dies. Rope drawn client-side ({@link NtmGrappleClient}).
 */
public final class NtmGrapple {
    public static final ResourceLocation GRAPPLE = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "grapple");
    private static final ResourceLocation THROWER = ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "gun_charge_thrower");
    /** Distance at which a reeling hook lets go, blocks. */
    static final double CATCH = 2.0;
    private static final double REEL = 0.1, LIFT = 0.04, MAX_ROPE = 160;
    private static final Map<UUID, Rope> ROPES = new HashMap<>();

    private static final class Rope {
        final ServerLevel level;
        final Entity entity;
        final Vec3 fixed;
        final int roundsAtCast;
        double length;
        boolean reeling;

        Rope(ServerLevel level, Entity entity, Vec3 fixed, double length, int roundsAtCast) {
            this.level = level;
            this.entity = entity;
            this.fixed = fixed;
            this.length = length;
            this.roundsAtCast = roundsAtCast;
        }

        Vec3 anchor() {
            return entity == null ? fixed : entity.position().add(fixed);
        }
    }

    private NtmGrapple() {
    }

    public static void init(IEventBus modBus) {
        registerFeature();
        modBus.addListener(NtmGrapple::register);
        NeoForge.EVENT_BUS.addListener(NtmGrapple::tick);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> ROPES.remove(e.getEntity().getUUID()));
    }

    /** Called with the other round effects, before any ammo variant names it. */
    public static void registerEffect() {
        ImpactEffects.register(GRAPPLE, NtmGrapple::cast);
    }

    private static void registerFeature() {
        Features.REGISTRY.register(GRAPPLE, new GunFeature<Unit>() {
            @Override
            public Codec<Unit> codec() {
                return Codec.unit(Unit.INSTANCE);
            }

            @Override
            public Set<Target> targets() {
                return Set.of(Target.GUN);
            }

            @Override
            public void alt(ServerPlayer p, ItemStack gun, GunDef def, Unit config) {
                Rope r = ROPES.get(p.getUUID());
                if (r != null) {
                    r.reeling = !r.reeling;
                    p.displayClientMessage(Component.literal(r.reeling ? "Reeling in" : "Rope held"), true);
                }
            }
        });
    }

    private static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(WfNtm.MOD_ID).optional().playToClient(Sync.TYPE, Sync.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> NtmGrappleClient.set(p.player, p.on, p.anchor)));
    }

    private static void cast(ImpactContext ctx) {
        if (!(ctx.shooter() instanceof ServerPlayer p) || ctx.level() != p.level()) {
            return;
        }
        Entity hit = ctx.entity();
        Vec3 at = ctx.at();
        Vec3 fixed = hit == null ? at : at.subtract(hit.position());
        double length = at.distanceTo(eye(p));
        if (length > MAX_ROPE) {
            return;
        }
        let(p);
        int rounds = rounds(p);
        ROPES.put(p.getUUID(), new Rope(ctx.level(), hit, fixed, length, rounds));
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(p, new Sync(p.getId(), true, at));
    }

    private static void let(ServerPlayer p) {
        if (ROPES.remove(p.getUUID()) != null) {
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(p, new Sync(p.getId(), false, Vec3.ZERO));
        }
    }

    private static Vec3 eye(Player p) {
        return new Vec3(p.getX(), p.getY() + p.getEyeHeight(), p.getZ());
    }

    private static int rounds(ServerPlayer p) {
        return p.getMainHandItem().getItem() instanceof GunItem g
                ? GunLogic.roundsLeft(g.def(), Guns.state(p.getMainHandItem())) : -1;
    }

    private static boolean holdsThrower(ServerPlayer p) {
        return p.getMainHandItem().getItem() instanceof GunItem g && g.def().id().equals(THROWER);
    }

    private static void tick(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || ROPES.isEmpty()) {
            return;
        }
        Rope r = ROPES.get(p.getUUID());
        if (r == null) {
            return;
        }
        if (!p.isAlive() || p.level() != r.level || !holdsThrower(p) || rounds(p) > r.roundsAtCast
                || r.entity != null && !r.entity.isAlive()) {
            let(p);
            return;
        }
        step(p, r);
    }

    /** One tick of rope physics; lets go when it has reeled in. */
    private static void step(ServerPlayer p, Rope r) {
        Vec3 eye = eye(p), anchor = r.anchor();
        Vec3 to = anchor.subtract(eye);
        double line = to.length();
        Vec3 motion = p.getDeltaMovement();
        if (r.reeling) {
            if (line < CATCH) {
                let(p);
                return;
            }
            Vec3 pull = to.normalize().scale(REEL);
            motion = motion.add(pull.x, pull.y + LIFT, pull.z);
            r.length = Math.min(r.length, line);
        } else if (p.isShiftKeyDown()) {
            motion = motion.scale(0.5);
            r.length = Math.min(r.length, line);
        } else {
            // constraint: where the next tick would leave the player further out than the rope, pull the move back onto the sphere
            Vec3 next = eye.add(motion);
            Vec3 out = next.subtract(anchor);
            if (out.length() > r.length) {
                Vec3 onto = anchor.add(out.normalize().scale(r.length));
                Vec3 fix = onto.subtract(eye);
                if (fix.length() < 3.0) {
                    motion = fix;
                }
            }
        }
        p.setDeltaMovement(motion);
        p.hurtMarked = true;
        if (motion.y > -0.1) {
            p.fallDistance = 0;
        }
    }

    /** The player {@code player} has a rope to {@code anchor} ({@code on}) or let go. */
    public record Sync(int player, boolean on, Vec3 anchor) implements CustomPacketPayload {
        public static final Type<Sync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, "grapple"));
        public static final StreamCodec<FriendlyByteBuf, Sync> CODEC = StreamCodec.of(
                (buf, s) -> {
                    buf.writeVarInt(s.player);
                    buf.writeBoolean(s.on);
                    buf.writeVec3(s.anchor);
                },
                buf -> new Sync(buf.readVarInt(), buf.readBoolean(), buf.readVec3()));

        @Override
        public Type<Sync> type() {
            return TYPE;
        }
    }
}
