package com.wf.wfntm.gun;

import com.mojang.authlib.GameProfile;
import com.wf.mineassault.attach.AttachmentItem;
import com.wf.mineassault.attach.Loadout;
import com.wf.mineassault.fire.ServerFire;
import com.wf.mineassault.gun.Bolt;
import com.wf.mineassault.gun.GunItem;
import com.wf.mineassault.gun.GunState;
import com.wf.mineassault.gun.Guns;
import com.wf.mineassault.gun.MagRef;
import com.wf.mineassault.gun.Mount;
import com.wf.mineassault.gun.Stats;
import com.wf.mineassault.pack.def.AttachmentDef;
import com.wf.mineassault.pack.def.GunDef;
import com.wf.mineassault.pack.def.Slot;
import com.wf.wflib.ammo.api.Ammo;
import com.wf.wflib.magazine.api.MagContents;
import com.wf.wflib.magazine.api.MagFill;
import com.wf.wflib.magazine.api.Run;
import com.wf.wfntm.WfNtm;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Every shipped gun against every shipped attachment, through MineAssault's own fit, stat, save and fire rules. */
@GameTestHolder(WfNtm.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NtmAttachmentGameTests {
    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();

    private NtmAttachmentGameTests() {
    }

    private static List<Item> items(Class<? extends Item> type) {
        return BuiltInRegistries.ITEM.stream()
                .filter(i -> type.isInstance(i) && BuiltInRegistries.ITEM.getKey(i).getNamespace().equals(WfNtm.MOD_ID))
                .sorted(Comparator.comparing(i -> BuiltInRegistries.ITEM.getKey(i).getPath())).map(i -> (Item) i).toList();
    }

    private static String name(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).getPath();
    }

    /** Fit rules: listed attachments go on and come off cleanly, everything else is refused, nothing is orphaned. */
    @GameTest(template = "empty_80")
    public static void attachmentsFitDetachAndSave(GameTestHelper h) {
        List<String> bad = new ArrayList<>();
        List<Item> attachments = items(AttachmentItem.class);
        Map<ResourceLocation, Integer> used = new LinkedHashMap<>();
        attachments.forEach(a -> used.put(((AttachmentItem) a).def().id(), 0));
        int pairs = 0;
        for (Item item : items(GunItem.class)) {
            GunDef def = ((GunItem) item).def();
            def.slots().forEach((slot, sd) -> sd.accepts().stream().filter(id -> id.getNamespace().equals(WfNtm.MOD_ID))
                    .filter(id -> !used.containsKey(id)).forEach(id -> bad.add(name(item) + ": no item " + id)));
            ItemStack stack = new ItemStack(item);
            GunState bare = loaded(def, strip(def, Guns.state(stack)));
            for (Item a : attachments) {
                AttachmentDef ad = ((AttachmentItem) a).def();
                var sd = def.slots().get(ad.slot());
                boolean listed = sd != null && sd.accepts().contains(ad.id());
                var result = Loadout.attach(def, bare, List.of(ad.slot()), mount(a));
                String pair = name(item) + " + " + name(a);
                if (!listed) {
                    if (result.state() != null) {
                        bad.add(pair + ": unlisted attachment accepted");
                    }
                    continue;
                }
                pairs++;
                used.merge(ad.id(), 1, Integer::sum);
                if (result.state() == null) {
                    bad.add(pair + ": refused " + result.refusal());
                    continue;
                }
                GunState on = result.state();
                if (!on.mag().equals(bare.mag()) || !on.internal().equals(bare.internal())
                        || !on.chamber().equals(bare.chamber())) {
                    bad.add(pair + ": rounds changed on attach");
                }
                for (AttachmentDef.Stat stat : AttachmentDef.Stat.values()) {
                    float v = Stats.eval(on, stat, 1);
                    if (!Float.isFinite(v) || v <= 0 || v > 10) {
                        bad.add(pair + ": " + stat.key() + " x" + v);
                    }
                }
                if (Loadout.attach(def, on, List.of(ad.slot()), mount(a)).state() != null) {
                    bad.add(pair + ": fitted twice");
                }
                Guns.set(stack, on);
                var saved = stack.save(h.getLevel().registryAccess());
                ItemStack read = ItemStack.parse(h.getLevel().registryAccess(), saved).orElse(ItemStack.EMPTY);
                if (read.isEmpty() || !Guns.state(read).equals(on)) {
                    bad.add(pair + ": does not survive save and load");
                }
                var off = Loadout.detach(def, on, List.of(ad.slot()));
                if (off.state() == null || !off.state().equals(bare)) {
                    bad.add(pair + ": detach does not restore the gun");
                }
            }
        }
        used.forEach((id, n) -> {
            if (n == 0) {
                bad.add(id + ": fits no gun");
            }
        });
        LOG.info("attachment fit: {} attachments, {} gun/attachment pairs, {} problems", attachments.size(),
                pairs, bad.size());
        bad.forEach(b -> LOG.error("attachment: {}", b));
        h.assertTrue(pairs > 0, "no pairs found");
        h.assertTrue(bad.isEmpty(), bad.size() + " attachment problems, first: " + (bad.isEmpty() ? "" : bad.getFirst()));
        h.succeed();
    }

    /** Differential: every full loadout of a gun must fire exactly as the bare gun does, and use one round. */
    @GameTest(template = "empty_80", timeoutTicks = 200)
    public static void everyLoadoutStillFires(GameTestHelper h) {
        ServerPlayer player = player(h);
        List<String> bad = new ArrayList<>();
        List<String> unfired = new ArrayList<>();
        int loadouts = 0;
        for (Item item : items(GunItem.class)) {
            GunDef def = ((GunItem) item).def();
            if (def.slots().values().stream().allMatch(sd -> sd.accepts().isEmpty())) {
                continue;
            }
            ItemStack stack = new ItemStack(item);
            GunState bare = loaded(def, strip(def, Guns.state(stack)));
            String baseline = shoot(player, stack, def, bare);
            if (!baseline.startsWith("FIRED")) {
                unfired.add(name(item) + " " + baseline);
            }
            List<GunState> all = List.of(bare);
            for (var slot : def.slots().entrySet()) {
                List<GunState> next = new ArrayList<>(all);
                for (GunState state : all) {
                    for (ResourceLocation id : slot.getValue().accepts()) {
                        var r = Loadout.attach(def, state, List.of(slot.getKey()), mount(BuiltInRegistries.ITEM.get(id)));
                        if (r.state() != null) {
                            next.add(r.state());
                        }
                    }
                }
                all = next;
            }
            for (GunState state : all) {
                loadouts++;
                String got = shoot(player, stack, def, state);
                if (!got.equals(baseline)) {
                    bad.add(name(item) + " " + state.attachments().values().stream()
                            .map(m -> name(m.item().value())).toList() + ": " + got + ", bare " + baseline);
                }
            }
        }
        player.discard();
        LOG.info("attachment fire: {} loadouts, {} differ; bare guns that did not fire here: {}", loadouts,
                bad.size(), unfired);
        bad.forEach(b -> LOG.error("attachment: {}", b));
        h.assertTrue(bad.isEmpty(), bad.size() + " loadouts fire differently, first: " + (bad.isEmpty() ? "" : bad.getFirst()));
        h.succeed();
    }

    private static String shoot(ServerPlayer player, ItemStack stack, GunDef def, GunState state) {
        Guns.set(stack, state);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        ServerFire.forget(player);
        var verdict = ServerFire.scriptedFire(player);
        GunState after = Guns.state(stack);
        return verdict + " used " + (rounds(state) - rounds(after));
    }

    private static int rounds(GunState s) {
        return s.internal().total() + s.mag().map(MagRef::live).orElse(0) + (s.chamber().isPresent() ? 1 : 0);
    }

    private static Mount mount(Item attachment) {
        return Mount.of(BuiltInRegistries.ITEM.wrapAsHolder(attachment), 0);
    }

    private static GunState strip(GunDef def, GunState s) {
        for (Slot slot : def.slots().keySet()) {
            var r = Loadout.detach(def, s, List.of(slot));
            if (r.state() != null) {
                s = r.state();
            }
        }
        return s;
    }

    /** Three rounds in the gun's feed and one chambered; guns with no such calibre (cells) stay as they are. */
    private static GunState loaded(GunDef def, GunState s) {
        if (def.feed() instanceof GunDef.Feed.Internal in) {
            var round = Ammo.variants().stream().filter(v -> in.calibres().contains(v.calibre())).map(v -> v.id())
                    .sorted().findFirst();
            return round.map(r -> s.withInternal(new MagContents(List.of(new Run(r, 3)), 1))
                    .withChamber(Optional.of(r), Bolt.READY)).orElse(s);
        }
        if (def.magazines().isEmpty()) {
            return s;
        }
        ItemStack mag = new ItemStack(BuiltInRegistries.ITEM.get(def.magazines().getFirst()));
        if (!MagFill.isMagazine(mag)) {
            return s;
        }
        var round = Ammo.variants().stream().map(v -> v.id()).filter(id -> MagFill.fits(MagFill.magazine(mag), id))
                .sorted().findFirst();
        return round.map(r -> s.withMag(Optional.of(new MagRef(mag.getItemHolder(),
                        new MagContents(List.of(new Run(r, 3)), MagFill.contents(mag).links()), 0)))
                .withChamber(Optional.of(r), Bolt.READY)).orElse(s);
    }

    private static ServerPlayer player(GameTestHelper h) {
        var profile = new GameProfile(UUID.randomUUID(), "wfntm_attach");
        var player = new ServerPlayer(h.getLevel().getServer(), h.getLevel(), profile, ClientInformation.createDefault());
        new ServerGamePacketListenerImpl(h.getLevel().getServer(), new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(profile, false)) {
            @Override
            public void send(Packet<?> packet, PacketSendListener listener) {
            }

            @Override
            public boolean hasChannel(ResourceLocation id) {
                return true;
            }
        };
        BlockPos pos = h.absolutePos(new BlockPos(3, 3, 3));
        player.setPos(pos.getX() + .5, pos.getY() + 10, pos.getZ() + .5);
        player.setXRot(-80);
        h.getLevel().addFreshEntity(player);
        return player;
    }
}
