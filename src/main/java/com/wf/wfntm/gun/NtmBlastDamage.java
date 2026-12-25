package com.wf.wfntm.gun;

import com.mojang.serialization.Codec;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.gun.Guns;
import com.wf.mineassault.gun.Stats;
import com.wf.mineassault.pack.api.feature.Features;
import com.wf.mineassault.pack.api.feature.GunFeature;
import com.wf.mineassault.pack.def.AttachmentDef;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.wflib.round.api.RocketEntity;
import com.wf.wfntm.ammo.NtmAmmo;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Feature {@code wfntm:blast_damage}: attachments that raise a gun's damage raise its rounds' blasts, and a rocket's direct hit,
 * as NTM's do; MineAssault scales a bullet's direct hit alone. Sprays: {@link #spraying}. The factor is the gun's when it fired: {@link #SHOTS} keeps
 * it by round, the mixins on WFLib's rounds make it {@link #current} while one lands.
 */
public final class NtmBlastDamage {
    /** Rounds in flight remembered; a minigun fires 60 a second and none flies for a minute. */
    private static final int MAX = 4096;
    /** Round key, or a rocket's UUID -> factor; 1 is left out. */
    private static final Map<Object, Float> SHOTS = Collections.synchronizedMap(new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Object, Float> eldest) {
            return size() > MAX;
        }
    });
    private static final ThreadLocal<Float> CURRENT = ThreadLocal.withInitial(() -> 1F);
    private static final ThreadLocal<Float> SPRAY = ThreadLocal.withInitial(() -> 1F);

    private NtmBlastDamage() {
    }

    public static void init() {
        Features.REGISTRY.register(NtmAmmo.rl("blast_damage"), new GunFeature<Unit>() {
            @Override
            public Codec<Unit> codec() {
                return Codec.unit(Unit.INSTANCE);
            }

            @Override
            public Set<Target> targets() {
                return Set.of(Target.GUN);
            }

            @Override
            public void shot(ServerPlayer p, ItemStack gun, GunDef def, Unit config, Vec3 origin, Vec3 dir, float charge,
                             long[] launched) {
                float factor = factor(gun);
                if (factor == 1) {
                    return;
                }
                for (long id : launched) {
                    // a rocket is launched as an entity, every other round by its key
                    remember(p.level().getEntity((int) id) instanceof RocketEntity r && r.shooter() == p && r.tickCount == 0
                            ? r : (Object) id, factor);
                }
            }
        });
        NeoForge.EVENT_BUS.addListener(LivingIncomingDamageEvent.class, e -> {
            if (SPRAY.get() != 1) {
                e.setAmount(e.getAmount() * SPRAY.get());
            }
        });
    }

    /**
     * Runs {@code contact}, a spray's effects on what it touches, with the damage factor of the gun its owner holds.
     * shortcut: changing guns while the last drops fly changes their damage; carry it on the stream if that ever shows.
     */
    public static void spraying(@Nullable Entity owner, Runnable contact) {
        ItemStack gun = owner instanceof LivingEntity l ? l.getMainHandItem() : ItemStack.EMPTY;
        SPRAY.set(gun.getItem() instanceof GunItem ? factor(gun) : 1);
        try {
            contact.run();
        } finally {
            SPRAY.set(1F);
        }
    }

    /** What the attachments on {@code gun} multiply its damage by. */
    static float factor(ItemStack gun) {
        return Stats.eval(Guns.state(gun), AttachmentDef.Stat.DAMAGE, 1);
    }

    /** Rounds remembered that landed or still fly, newest last. */
    static java.util.List<Float> shots() {
        synchronized (SHOTS) {
            return java.util.List.copyOf(SHOTS.values());
        }
    }

    static void remember(Object round, float factor) {
        SHOTS.put(round instanceof Entity e ? e.getUUID() : round, factor);
    }

    /** {@code round}: a round's key or the rocket itself. */
    public static float of(Object round) {
        return SHOTS.getOrDefault(round instanceof Entity e ? e.getUUID() : round, 1F);
    }

    public static float current() {
        return CURRENT.get();
    }

    /** Runs {@code landing} with {@code round}'s factor on every blast it sets off. */
    public static void during(Object round, Runnable landing) {
        float before = CURRENT.get();
        CURRENT.set(of(round));
        try {
            landing.run();
        } finally {
            CURRENT.set(before);
        }
    }
}
