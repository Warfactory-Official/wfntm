package com.wf.wfntm.ammo;

import com.google.gson.JsonObject;
import com.hbm.blocks.ModFluidNetBlocks;
import com.hbm.items.weapon.ItemAmmoHIMARS.HIMARSRocketType;
import com.hbm.particle.helper.ExplosionCreator;
import com.hbm.explosion.ExplosionLarge;
import com.wf.wfntm.convert.NtmConversions;
import com.wf.wflib.ammo.api.Ammo;
import com.wf.wflib.ammo.api.AmmoItems;
import com.wf.wflib.ammo.api.AmmoVariant;
import com.wf.wflib.round.api.ImpactContext;
import com.wf.wflib.round.api.ImpactEffect;
import com.wf.wflib.round.api.ImpactEffects;
import com.wf.wflib.round.api.ImpactTrigger;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * NTM HIMARS rockets: WFLib {@code wfntm:227mm/<type>} rounds (ballistic, laid by CA indirect fire; NTM steers to the
 * point), impact {@code wfntm:himars/<type>}. Pod item -> its rockets as rounds.
 */
public final class NtmRockets {

    /** Lazy: items register after mod construction. */
    @Nullable
    private static Map<Item, HIMARSRocketType> byItem;

    private NtmRockets() {
    }

    public static ResourceLocation variant(HIMARSRocketType type) {
        return NtmAmmo.rl("227mm/" + type.name().toLowerCase(Locale.ROOT));
    }

    static void init() {
        Map<HIMARSRocketType, ImpactEffect> impacts = impacts();
        AmmoVariant base = NtmAmmo.Cal.H227.base();
        for (HIMARSRocketType type : HIMARSRocketType.values()) {
            ResourceLocation impact = NtmAmmo.rl("himars/" + type.name().toLowerCase(Locale.ROOT));
            ImpactEffects.register(impact, impacts.get(type));
            Ammo.register(AmmoVariant.builder(variant(type), NtmAmmo.Cal.H227.id(), "227mm " + type.name())
                    .flight(base.speed(), base.projectileMassKg(), base.quadraticDrag()).drag(base.drag())
                    .gravity(base.gravity()).damagePerKJ(base.damagePerKJ()).blockPen(0)
                    .effect(new AmmoVariant.Effect(impact, ImpactTrigger.HIT, 1f, new JsonObject()))
                    .effect(new AmmoVariant.Effect(impact, ImpactTrigger.BLOCK, 1f, new JsonObject())).build(),
                    NtmAmmo.SOURCE);
        }
        NtmConversions.register(stack -> {
            HIMARSRocketType type = byItem().get(stack.getItem());
            return type == null ? null : AmmoItems.stack(variant(type), type.amount * stack.getCount());
        });
    }

    private static Map<Item, HIMARSRocketType> byItem() {
        Map<Item, HIMARSRocketType> m = byItem;
        if (m == null) {
            m = new HashMap<>();
            for (HIMARSRocketType type : HIMARSRocketType.values()) {
                ResourceLocation pod = ResourceLocation.fromNamespaceAndPath("hbm", "ammo_himars_" + type.name);
                if (!BuiltInRegistries.ITEM.containsKey(pod)) {
                    throw new IllegalStateException("NTM HIMARS pod " + pod + " missing");
                }
                m.put(BuiltInRegistries.ITEM.get(pod), type);
            }
            byItem = m;
        }
        return m;
    }

    private static Map<HIMARSRocketType, ImpactEffect> impacts() {
        Map<HIMARSRocketType, ImpactEffect> m = new EnumMap<>(HIMARSRocketType.class);
        m.put(HIMARSRocketType.SMALL, ctx -> {
            NtmShells.vnt(ctx, 20F, 3F, false);
            Vec3 at = struck(ctx);
            ExplosionCreator.composeEffect(ctx.level(), at.x, at.y, at.z, 15, 5F, 1F, 45F, 10, 0, 50, 1F, 3F, -2F,
                    200F);
        });
        m.put(HIMARSRocketType.SMALL_HE, ctx -> {
            NtmShells.vnt(ctx, 20F, 3F, true);
            Vec3 at = struck(ctx);
            ExplosionCreator.composeEffectStandard(ctx.level(), at.x, at.y, at.z);
        });
        m.put(HIMARSRocketType.SMALL_WP, ctx -> NtmShells.phosphorus(ctx, 20F, 30, 20, 30, 10, 15, 15F));
        m.put(HIMARSRocketType.SMALL_TB, ctx -> thermobaric(ctx, 20F, 10F, 20F));
        m.put(HIMARSRocketType.SMALL_LAVA, ctx -> NtmShells.vnt(ctx, 20F, 3F, true,
                () -> ModFluidNetBlocks.volcanic_lava_block.get().defaultBlockState()));
        m.put(HIMARSRocketType.SMALL_MINI_NUKE, ctx -> NtmShells.nuke(ctx.level(), NtmShells.back(ctx), 100, 100F));
        m.put(HIMARSRocketType.LARGE, ctx -> {
            NtmShells.vnt(ctx, 50F, 5F, true);
            Vec3 at = struck(ctx);
            ExplosionCreator.composeEffectLarge(ctx.level(), at.x, at.y, at.z);
        });
        m.put(HIMARSRocketType.LARGE_TB, ctx -> thermobaric(ctx, 50F, 12F, 35F));
        for (HIMARSRocketType type : HIMARSRocketType.values()) {
            if (!m.containsKey(type)) {
                throw new IllegalStateException("NTM HIMARS rocket " + type + " has no impact");
            }
        }
        return m;
    }

    private static void thermobaric(ImpactContext ctx, float size, float rangeMod, float mush) {
        Vec3 at = ctx.at();
        NtmShells.boom(ctx);
        NtmShells.vnt(ctx, size, rangeMod, true);
        ExplosionLarge.spawnShrapnels(ctx.level(), at.x, at.y, at.z, 30);
        ExplosionCreator.composeEffectRBMKMush(ctx.level(), at.x, at.y, at.z, mush);
    }

    /** NTM {@code struckBlockCentre}. */
    private static Vec3 struck(ImpactContext ctx) {
        return ctx.block() != null ? Vec3.atCenterOf(ctx.block().getBlockPos()) : ctx.at();
    }
}
