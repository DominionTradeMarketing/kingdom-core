package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.gear.WeaponRolls;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.ShieldItem;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;

/**
 * One chat line for loot that matters (person 2026-12-18: "It should tell you what important loot you get in chat"):
 * gear (weapons, armor, shields), gems, ores and alloys, rare drops and secret items, item tag #kingdom_core:notable_loot.
 * Junk and common drops stay quiet. Pickups within a second are grouped into one line ("Loot: Rough Ruby x3, Moonfang"),
 * each name hoverable for the tooltip. Covers ground pickups, the loot pouch and boss loot.
 */
public final class LootNotes {
    public static final TagKey<Item> NOTABLE = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "notable_loot"));
    /** Ticks a line waits for more pickups before it is sent. */
    static final int GROUP_TICKS = 20;

    private record Pending(long since, Map<String, ItemStack> items) {}

    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    private LootNotes() {}

    /** Gear, gems, ores, alloys, rare drops, secret items. Never a thrown item or junk. */
    public static boolean notable(ItemStack stack) {
        if (stack.isEmpty()) return false;
        Item item = stack.getItem();
        if (stack.is(NOTABLE)) return true;
        if (WeaponRolls.isWeapon(item) || item instanceof ArmorItem || item instanceof ShieldItem) return true;
        Rarity r = stack.getRarity();
        return r == Rarity.RARE || r == Rarity.EPIC;
    }

    /** Ground pickups into the bag (the pouch calls {@link #picked} itself). */
    public static void onPickup(ItemEntityPickupEvent.Post event) {
        if (!(event.getPlayer() instanceof ServerPlayer p)) return;
        int got = event.getOriginalStack().getCount() - event.getCurrentStack().getCount();
        if (got > 0) picked(p, event.getItemEntity(), event.getOriginalStack(), got);
    }

    /** {@code count} of {@code stack} went to {@code p}; {@code from} is the item entity (null for loot handed over). */
    public static void picked(ServerPlayer p, ItemEntity from, ItemStack stack, int count) {
        if (count <= 0 || p.isCreative() || p.isSpectator() || !notable(stack)) return;
        if (from != null && Titles.thrown(from)) return;
        Pending pend = PENDING.computeIfAbsent(p.getUUID(), k -> new Pending(p.server.getTickCount(), new LinkedHashMap<>()));
        String key = BuiltInRegistries.ITEM.getKey(stack.getItem()) + "|" + stack.getHoverName().getString();
        ItemStack have = pend.items.get(key);
        if (have == null) {
            ItemStack one = stack.copyWithCount(count);
            pend.items.put(key, one);
        } else {
            have.grow(count);
        }
    }

    /** Sends lines whose grouping time is up. Called every server tick. */
    public static void tick(MinecraftServer server) {
        if (PENDING.isEmpty()) return;
        int now = server.getTickCount();
        var it = PENDING.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            if (now - e.getValue().since < GROUP_TICKS) continue;
            it.remove();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p != null) p.sendSystemMessage(line(new ArrayList<>(e.getValue().items.values())));
        }
    }

    /** "✦ Loot: [Rough Ruby] x3, [Moonfang]" with each name colored by rarity and hoverable. */
    public static MutableComponent line(List<ItemStack> items) {
        MutableComponent out = Component.literal("✦ Loot: ").withStyle(ChatFormatting.GOLD);
        for (int i = 0; i < items.size(); i++) {
            ItemStack s = items.get(i);
            if (i > 0) out.append(Component.literal(", ").withStyle(ChatFormatting.GRAY));
            out.append(s.getDisplayName());
            if (s.getCount() > 1) out.append(Component.literal(" x" + s.getCount()).withStyle(ChatFormatting.GRAY));
        }
        return out;
    }

    /** Drops what is waiting (player left, server stopping). */
    public static void forget(UUID player) {
        PENDING.remove(player);
    }

    public static void clear() {
        PENDING.clear();
    }

    /** Boot check: what counts, grouping, and the line itself. */
    public static String selfTest(ServerPlayer hero) {
        List<String> bad = new ArrayList<>();
        Item ruby = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "rough_ruby"));
        Item longsword = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "steel_longsword"));
        if (!notable(new ItemStack(ruby))) bad.add("rough ruby not notable");
        if (!notable(new ItemStack(longsword))) bad.add("steel longsword not notable");
        if (!notable(new ItemStack(net.minecraft.world.item.Items.DIAMOND))) bad.add("diamond not notable");
        for (Item junk : List.of(net.minecraft.world.item.Items.BONE, net.minecraft.world.item.Items.STRING,
                net.minecraft.world.item.Items.COBBLESTONE, net.minecraft.world.item.Items.OAK_LOG, net.minecraft.world.item.Items.BREAD)) {
            if (notable(new ItemStack(junk))) bad.add(BuiltInRegistries.ITEM.getKey(junk) + " counted as notable");
        }
        forget(hero.getUUID());
        picked(hero, null, new ItemStack(ruby), 2);
        picked(hero, null, new ItemStack(ruby), 1);
        picked(hero, null, new ItemStack(net.minecraft.world.item.Items.BONE), 5);
        Pending pend = PENDING.get(hero.getUUID());
        if (pend == null || pend.items.size() != 1) bad.add("grouping holds " + (pend == null ? 0 : pend.items.size()) + " entries, expected 1");
        else {
            String text = line(new ArrayList<>(pend.items.values())).getString();
            if (!text.contains("x3") || !text.startsWith("✦ Loot: ")) bad.add("line reads '" + text + "'");
        }
        forget(hero.getUUID());
        return bad.isEmpty() ? "OK" : "FAIL " + bad;
    }
}
