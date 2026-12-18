package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * One-time tips that introduce each system the moment it becomes useful, so a player who knows nothing finds every
 * part of the game just by playing (person 2026-12-18: "The player knows nothing when they begin, so they need to be
 * able to get instructions by just playing"). Like the contextual tutorials of Hades, Monster Hunter's "Hunter's
 * Notes" pop-ups and the first-time hints of Stardew Valley: shown once, when it matters, with a button that leads
 * there. Never during the Getting started path (it has its own steps), at most one tip every two minutes, and each
 * tip only once per player (kept in the player's saved data, so a relog doesn't repeat them).
 */
public final class Tips {
    private Tips() {}

    /** Saved under the player's persisted data (kept through death): the ids of tips already shown. */
    static final String SHOWN_KEY = "kingdom_core_tips";
    /** Saved: the server tick of the last tip, for the gap between tips. */
    static final String LAST_KEY = "kingdom_core_tip_last";
    /** Ticks between two tips (two minutes). */
    static final int GAP = 20 * 120;

    private static final TagKey<Item> ORES = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", "ores"));
    private static final TagKey<Item> RAW = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", "raw_materials"));
    private static final TagKey<Item> GEMS = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", "gems"));

    /**
     * One tip: when it shows, what it says, and the button (label, command without the slash, hover text).
     * {@code beforeStart} tips may show during the Getting started path too.
     */
    public record Tip(String id, Predicate<ServerPlayer> when, String text, String button, String command, String hover, boolean beforeStart) {}

    /** Every tip, most useful first: if several are due, the first one shows now and the next waits its turn. */
    public static final List<Tip> TIPS = List.of(
            new Tip("death", p -> false,
                    "You fell, but nothing is lost: your things wait in your grave (the HUD points there). Carried coins can drop, so bank them.",
                    "Find the Banker", "kingdom town track npc banker", "Point the arrow at the Banker", true),
            new Tip("journey", p -> true,
                    "From here on, the box on the right always shows your next step. Press ` for the menu: Journey shows your next boss, your gear and your level.",
                    "Open Journey", "kingdom bosses", "Your next boss and how to get ready", false),
            new Tip("mount", p -> outOfTown(p) && !p.isPassenger(),
                    "Long walk? The Stablemaster gives you a horse for free. Whistle it anywhere with Alt+R.",
                    "Find the Stablemaster", "kingdom town track npc stablemaster", "Point the arrow at the Stablemaster", false),
            new Tip("ores", p -> carries(p, s -> s.is(ORES) || s.is(RAW) || s.is(GEMS)),
                    "Ores and gems sell for more coins than anything else. The Jeweler buys them and cuts gems. Mining also gives XP.",
                    "Find the Jeweler", "kingdom town track npc jeweler", "Point the arrow at the Jeweler", false),
            new Tip("bank", p -> record(p).coins >= 150,
                    "You're carrying a lot of coins. Dying drops some of them; the Banker keeps them safe and pays interest.",
                    "Find the Banker", "kingdom town track npc banker", "Point the arrow at the Banker", false),
            new Tip("bag", p -> usedSlots(p) >= 30,
                    "Bag nearly full? The Market Trader's \"Sell junk\" button sells everything you don't need in one click.",
                    "Find the Market Trader", "kingdom town track npc market_trader", "Point the arrow at the Market Trader", false),
            new Tip("skills", p -> record(p).level >= 4 && !record(p).classId.isEmpty(),
                    "New skills make you much stronger. The Class Master sells them for coins; your skill bar shows the keys.",
                    "Find the Class Master", "kingdom town track npc class_master", "Point the arrow at the Class Master", false),
            new Tip("gear", p -> record(p).level >= 5 && !record(p).classId.isEmpty(),
                    "Level 5: the Blacksmith can upgrade your class gear to Steel. Journey > Gear in the ` menu shows the whole ladder.",
                    "Find the Blacksmith", "kingdom town track npc blacksmith", "Point the arrow at the Blacksmith", false),
            new Tip("party", p -> p.server.getPlayerCount() > 1
                            && !com.dominiontrademarketing.kingdomcore.party.PartyManager.inParty(p) && record(p).level >= 3,
                    "Friends online? Team up: party members share kills, XP and quest items. Character > Party in the ` menu.",
                    "Open Party", "kingdom party", "Invite friends to your party", false),
            new Tip("travel", p -> record(p).travelSpots.size() >= 2,
                    "You've found travel points. Fast travel between them from World > Travel in the ` menu.",
                    "Open Travel", "kingdom travel", "Fast travel to places you've found", false),
            // fresh-player audit 2026-12-18: /sethome, world events and the Barracks drill were only findable by command
            new Tip("home", p -> outOfTown(p) && com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns.tierAt(p.server, p.blockPosition()) >= 2,
                    "Far from town? Set a home anywhere with /sethome and come back with /home. /hub takes you to town.",
                    "Set home here", "sethome", "Save this spot as your home", false),
            new Tip("events", p -> !record(p).worldEvents && record(p).level >= 8 && outOfTown(p),
                    "Want more action? World events send waves of enemies and a named elite at you in the wilds, for big loot. They're off until you turn them on.",
                    "Turn world events on", "kingdom events on", "You can turn them off again in the quest log (J)", false),
            new Tip("drill", p -> hasYard(p) && record(p).drillDay != com.dominiontrademarketing.kingdomcore.data.Definitions.contracts().day(System.currentTimeMillis()),
                    "Your kingdom has a Barracks: drill there once a day for free XP. The Guard sends expeditions for gear alloy parts.",
                    "Open the Barracks", "kingdom clan train", "Walk to your Barracks to drill", false));

    static boolean hasYard(ServerPlayer p) {
        var clan = KingdomData.get(p.server).clanOf(p.getUUID());
        return clan != null && (clan.has("barracks") || clan.has("training_grounds"));
    }

    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.tickCount % 40 != 17 || p.isSpectator()) return;
        if (com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager.isInRun(p.getUUID())) return;
        Tip due = due(p);
        if (due != null) show(p, due);
    }

    /** The tip to show this player now, or null (already shown, too soon after the last one, or nothing applies). */
    public static Tip due(ServerPlayer p) {
        CompoundTag data = data(p);
        long now = p.server.getTickCount();
        if (data.contains(LAST_KEY) && now - data.getLong(LAST_KEY) < GAP && now >= data.getLong(LAST_KEY)) return null;
        boolean starting = !com.dominiontrademarketing.kingdomcore.quest.StarterPath.finished(record(p));
        for (Tip t : TIPS) {
            if (shown(p, t.id()) || (starting && !t.beforeStart())) continue;
            try {
                if (t.when().test(p)) return t;
            } catch (RuntimeException e) {
                // a tip must never break the tick
            }
        }
        return null;
    }

    /**
     * Tips that lead to a town NPC also start a short "Discover" quest (benchmark 2026-12-18, like FFXIV's feature
     * quests): it sits in the quest log (J), the HUD arrow points at the NPC, and talking to them pays a small reward.
     */
    public static final java.util.Map<String, String> DISCOVER = java.util.Map.of(
            "bank", "discover_banker", "mount", "discover_stable", "ores", "discover_jeweler",
            "bag", "discover_market", "skills", "discover_skills", "gear", "discover_gear");

    /** Starts the tip's Discover quest if it has one the player hasn't done. Returns true if it started. */
    static boolean startDiscover(ServerPlayer p, Tip t) {
        String id = DISCOVER.get(t.id());
        var quest = id == null ? null : com.dominiontrademarketing.kingdomcore.data.Definitions.quests().get(id);
        if (quest == null) return false;
        PlayerRecord r = record(p);
        if (r.activeQuests.containsKey(id) || r.completedQuests.contains(id)) return false;
        r.activeQuests.put(id, new int[quest.objectives().size()]);
        KingdomData.get(p.server).setDirty();
        return true;
    }

    /** Shows a tip once: a gold line with a button, a soft chime, and remembers it. */
    public static void show(ServerPlayer p, Tip t) {
        CompoundTag data = data(p);
        List<String> ids = new ArrayList<>(shownIds(p));
        ids.add(t.id());
        data.putString(SHOWN_KEY, String.join(",", ids));
        data.putLong(LAST_KEY, p.server.getTickCount());
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG, data);
        boolean quest = startDiscover(p, t);
        p.sendSystemMessage(Component.literal(quest ? "New Discover quest: " : "Tip: ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal(t.text() + (quest ? " (Quest log: J) " : " ")).withStyle(ChatFormatting.YELLOW))
                .append(Chat.button("[" + t.button() + "]", "/" + t.command(), t.hover(), ChatFormatting.AQUA)));
        p.level().playSound(null, p.blockPosition(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 0.5f, 1.4f);
        if (quest) com.dominiontrademarketing.kingdomcore.network.ClientSync.sync(p, true);
    }

    /** Shows a tip by id right away if this player hasn't seen it (for events like a first death). */
    public static void trigger(ServerPlayer p, String id) {
        if (shown(p, id)) return;
        for (Tip t : TIPS) if (t.id().equals(id)) show(p, t);
    }

    public static boolean shown(ServerPlayer p, String id) {
        return shownIds(p).contains(id);
    }

    static List<String> shownIds(ServerPlayer p) {
        String s = data(p).getString(SHOWN_KEY);
        return s.isEmpty() ? List.of() : List.of(s.split(","));
    }

    /** For tests and admins: forget every tip this player saw. */
    public static void reset(ServerPlayer p) {
        CompoundTag data = data(p);
        data.remove(SHOWN_KEY);
        data.remove(LAST_KEY);
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG, data);
    }

    /** The part of the player's saved data that survives death (like CombatFx's damage-number switch). */
    static CompoundTag data(ServerPlayer p) {
        return p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
    }

    static PlayerRecord record(ServerPlayer p) {
        return KingdomData.get(p.server).player(p.getUUID());
    }

    static boolean outOfTown(ServerPlayer p) {
        return p.level().dimension() == Level.OVERWORLD
                && com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns.tierAt(p.server, p.blockPosition()) >= 1;
    }

    static boolean carries(ServerPlayer p, Predicate<ItemStack> test) {
        for (int i = 0; i < p.getInventory().items.size(); i++) {
            ItemStack s = p.getInventory().items.get(i);
            if (!s.isEmpty() && test.test(s)) return true;
        }
        return false;
    }

    static int usedSlots(ServerPlayer p) {
        int n = 0;
        for (ItemStack s : p.getInventory().items) if (!s.isEmpty()) n++;
        return n;
    }

}
