package com.wf.wfntm.grenade;

import com.hbm.entity.grenade.EntityGrenadeBouncyGeneric;
import com.hbm.entity.grenade.EntityGrenadeUniversal;
import com.hbm.items.ModDataComponents;
import com.hbm.items.ModEntityItems;
import com.hbm.sound.ModGunSounds;
import com.hbm.sound.ModSounds;
import com.hbm.items.weapon.ItemGenericGrenade;
import com.hbm.items.weapon.grenade.GrenadeData;
import com.hbm.items.weapon.grenade.ItemGrenadeExtra;
import com.hbm.items.weapon.grenade.ItemGrenadeFilling;
import com.hbm.items.weapon.grenade.ItemGrenadeFuze;
import com.hbm.items.weapon.grenade.ItemGrenadeShell;
import com.hbm.items.weapon.grenade.ItemGrenadeUniversal;
import com.wf.mineassault.grenade.GrenadeItem;
import com.wf.mineassault.grenade.LiveGrenade;
import com.wf.wflib.warhead.api.Warheads;
import com.wf.wfntm.WfNtm;
import com.wf.wfntm.convert.NtmConversions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * NTM hand grenades in MineAssault's hands: {@code hbm:grenade_universal} stacks become
 * {@code wfntm:grenade_<shell>_<filling>} (fuze and extra stay on the stack in NTM's own component), dynamite sticks
 * likewise. Released, the grenade is NTM's own entity, so fuzes, fillings and extras are NTM's code.
 */
public final class NtmGrenades {
    private static final ResourceLocation UNIVERSAL = id("grenade_universal");
    public static final ResourceLocation STICK = id("grenade_stick");

    /** Dynamite: lighter struck to wick caught. */
    public static final int LIGHT_TICKS = 24;

    private NtmGrenades() {
    }

    public static void init() {
        NtmConversions.register(NtmGrenades::convert);
        // MineAssault's defs need a registered warhead; its own flight and detonation are never used
        Warheads.register(UNIVERSAL, (source, pos) -> {
        });
        Warheads.register(STICK, (source, pos) -> {
        });
        LiveGrenade.register(UNIVERSAL, new Universal());
        LiveGrenade.register(STICK, new Stick());
    }

    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(WfNtm.MOD_ID, path);
    }

    private static String name(Enum<?> e) {
        return e.name().toLowerCase(Locale.ROOT);
    }

    static ResourceLocation itemId(ItemGrenadeShell.EnumGrenadeShell shell, ItemGrenadeFilling.EnumGrenadeFilling filling) {
        return id("grenade_" + name(shell) + "_" + name(filling));
    }

    private static @Nullable ItemStack convert(ItemStack stack) {
        ResourceLocation to;
        GrenadeData data = null;
        if (stack.is(ModEntityItems.grenade_universal.get())) {
            data = ItemGrenadeUniversal.getData(stack);
            // another mod's registered filling has no wfntm item: it stays NTM's
            if (!(data.filling() instanceof ItemGrenadeFilling.EnumGrenadeFilling filling)) {
                return null;
            }
            to = itemId(data.shell(), filling);
        } else if (stack.is(ModEntityItems.stick_dynamite.get())) {
            to = id("grenade_dynamite");
        } else if (BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals("hbm:stick_dynamite_fishing")) {
            to = id("grenade_dynamite_fishing");
        } else {
            return null;
        }
        if (!BuiltInRegistries.ITEM.containsKey(to)) {
            return null;
        }
        ItemStack out = new ItemStack(BuiltInRegistries.ITEM.get(to));
        // an oversized stack stays NTM's: converting would delete the rest
        if (stack.getCount() > out.getMaxStackSize()) {
            return null;
        }
        out.setCount(stack.getCount());
        if (data != null) {
            ModDataComponents.GRENADE.set(out, data);
        }
        return out;
    }

    /** Shell and filling from the item, fuze and extra from the stack; no component = NTM's default 3 s, none. */
    static GrenadeData data(ItemStack stack) {
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        GrenadeData held = ModDataComponents.GRENADE.get(stack).orElse(GrenadeData.DEFAULT);
        for (ItemGrenadeShell.EnumGrenadeShell shell : ItemGrenadeShell.EnumGrenadeShell.values()) {
            for (ItemGrenadeFilling.EnumGrenadeFilling filling : ItemGrenadeFilling.EnumGrenadeFilling.values()) {
                if (path.equals(itemId(shell, filling).getPath())) {
                    return new GrenadeData(shell, filling, held.fuze(), held.extra());
                }
            }
        }
        return held;
    }

    /** A dynamite stick in MineAssault's hands. */
    public static boolean isStick(ItemStack stack) {
        return stack.getItem() instanceof GrenadeItem g && g.def().warhead().equals(STICK);
    }

    /** The hand grenade item drawn for a thrown NTM grenade, null for another mod's filling. */
    public static @Nullable ItemStack look(ItemStack ntm) {
        if (ntm.isEmpty() || !(ItemGrenadeUniversal.getData(ntm).filling()
                instanceof ItemGrenadeFilling.EnumGrenadeFilling filling)) {
            return null;
        }
        return item(itemId(ItemGrenadeUniversal.getData(ntm).shell(), filling));
    }

    /** As {@link #look} for a dynamite stick; NTM's other generic grenades stay NTM's. */
    public static @Nullable ItemStack stickLook(ItemGenericGrenade stick) {
        if (stick == ModEntityItems.stick_dynamite.get()) {
            return item(id("grenade_dynamite"));
        }
        return BuiltInRegistries.ITEM.getKey(stick).toString().equals("hbm:stick_dynamite_fishing")
                ? item(id("grenade_dynamite_fishing")) : null;
    }

    private static @Nullable ItemStack item(ResourceLocation id) {
        return BuiltInRegistries.ITEM.containsKey(id) ? new ItemStack(BuiltInRegistries.ITEM.get(id)) : null;
    }

    private static void place(net.minecraft.world.entity.Entity grenade, Vec3 pos, Vec3 velocity) {
        grenade.setPos(pos);
        grenade.setDeltaMovement(velocity);
    }

    private static final class Universal implements LiveGrenade {
        @Override
        public int fuseTicks(ItemStack stack) {
            // impact and airburst have no in-hand timer
            return switch (data(stack).fuze()) {
                case S3 -> 60;
                case S7 -> 140;
                case S15 -> 300;
                case IMPACT, AIRBURST -> Integer.MAX_VALUE;
            };
        }

        @Override
        public double throwSpeed(ItemStack stack) {
            return data(stack).shell().getYeetForce();
        }

        /** NTM's own arming sound for the shell. */
        @Override
        public SoundEvent pinSound(ItemStack stack) {
            return switch (data(stack).shell()) {
                case FRAG -> ModGunSounds.REVOLVER_COCK.get();
                case STICK -> ModGunSounds.BOLT_OPEN.get();
                case TECH -> ModSounds.GRENADE_TECH.get();
                case NUKE -> ModSounds.GRENADE_NUKA.get();
            };
        }

        @Override
        public void launch(ServerPlayer thrower, ItemStack look, Vec3 pos, Vec3 velocity, int cooked) {
            GrenadeData data = data(look);
            ItemStack ntm = ItemGrenadeUniversal.make(data.shell(), data.filling(), data.fuze(), data.extra());
            EntityGrenadeUniversal grenade = new EntityGrenadeUniversal(thrower.level(), thrower, ntm);
            place(grenade, pos, velocity);
            // NTM's timer starts at the throw; a cooked timed fuze starts part-way (impact / airburst arm from release)
            boolean timed = data.fuze() != ItemGrenadeFuze.EnumGrenadeFuze.IMPACT
                    && data.fuze() != ItemGrenadeFuze.EnumGrenadeFuze.AIRBURST;
            grenade.ticksInAir = timed ? cooked : 0;
            thrower.level().addFreshEntity(grenade);
        }
    }

    private static final class Stick implements LiveGrenade {
        private static ItemGenericGrenade item(ItemStack look) {
            boolean fishing = BuiltInRegistries.ITEM.getKey(look.getItem()).getPath().endsWith("fishing");
            return fishing ? (ItemGenericGrenade) BuiltInRegistries.ITEM.get(
                    ResourceLocation.parse("hbm:stick_dynamite_fishing")) : ModEntityItems.stick_dynamite.get();
        }

        @Override
        public int fuseTicks(ItemStack stack) {
            return 60;
        }

        @Override
        public double throwSpeed(ItemStack stack) {
            return 1.5;
        }

        @Override
        public int armTicks(ItemStack stack) {
            return LIGHT_TICKS;
        }

        /** Lid flick, a dry strike, the strike that catches, then the lid shut over the burning wick. */
        @Override
        public void arming(ServerPlayer holder, ItemStack stack, int tick) {
            switch (tick) {
                case 0 -> sound(holder, SoundEvents.IRON_TRAPDOOR_OPEN, 1.9F);
                case LIGHT_TICKS / 3 -> sound(holder, SoundEvents.FLINTANDSTEEL_USE, 0.8F);
                case LIGHT_TICKS / 2 -> sound(holder, SoundEvents.FLINTANDSTEEL_USE, 1.1F);
                case LIGHT_TICKS -> {
                    sound(holder, SoundEvents.TNT_PRIMED, 1.4F);
                    sound(holder, SoundEvents.IRON_TRAPDOOR_CLOSE, 1.9F);
                }
                default -> {
                }
            }
        }

        private static void sound(ServerPlayer p, SoundEvent sound, float pitch) {
            p.level().playSound(null, p.getX(), p.getEyeY(), p.getZ(), sound, SoundSource.PLAYERS, 0.8F, pitch);
        }

        @Override
        public void launch(ServerPlayer thrower, ItemStack look, Vec3 pos, Vec3 velocity, int cooked) {
            EntityGrenadeBouncyGeneric grenade = new EntityGrenadeBouncyGeneric(thrower.level(), thrower) {
                {
                    this.timer = cooked;
                }
            }.setType(item(look));
            place(grenade, pos, velocity);
            thrower.level().addFreshEntity(grenade);
        }
    }
}
