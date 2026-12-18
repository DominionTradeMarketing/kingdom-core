package com.dominiontrademarketing.kingdomcore.qol;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.party.PartyManager;
import com.dominiontrademarketing.kingdomcore.quest.QuestManager;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/**
 * Loot is shared with everyone taking part (person 2026-12-18: "make sure all loot from gameplay is shared to all
 * participants in that activity"). When a mob dies, the killer gets its drops as usual, and everyone else taking part
 * gets their own roll of the same loot (plus quest items they still need) straight into their bag. Nobody has to race
 * for drops. Taking part means:
 * <ul>
 * <li>the killer's party members nearby (town.json party_share_range),</li>
 * <li>the other fighters of a dungeon raid (for room enemies; the boss itself is handled by the dungeon),</li>
 * <li>the players taking part in a world event (for its enemies),</li>
 * <li>everyone who hit a rare boss, and their party nearby (RareBosses calls {@link #share}).</li>
 * </ul>
 * Mobs from spawners share nothing, so a mob farm can't be multiplied by bringing friends.
 */
public final class SharedLoot {
    /** Who already got their roll for each death, so a player in the party and the raid only rolls once. */
    private static final Map<LivingEntity, Set<UUID>> ROLLED = new WeakHashMap<>();

    private SharedLoot() {}

    public static void onLivingDeath(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead instanceof Player || !(dead.level() instanceof ServerLevel level)) return;
        ServerPlayer killer = QuestManager.killer(event.getSource());
        if (killer == null || Coins.fromSpawner(dead)) return;
        claim(dead, killer.getUUID());
        Set<ServerPlayer> mates = new LinkedHashSet<>();
        int range = Definitions.town().partyShareRange();
        for (UUID id : PartyManager.members(killer.getUUID())) {
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(id);
            if (p != null && p.level() == level && !p.isDeadOrDying() && p.distanceTo(dead) <= range) mates.add(p);
        }
        mates.addAll(DungeonManager.raidMates(dead));
        mates.addAll(WorldEvents.participantsOf(dead));
        mates.remove(killer);
        for (ServerPlayer p : mates) share(dead, event.getSource(), p);
    }

    /** Gives {@code player} their own roll of {@code dead}'s loot (once per death), straight into their bag. */
    public static void share(LivingEntity dead, DamageSource source, ServerPlayer player) {
        if (!(dead.level() instanceof ServerLevel level) || player.level() != level || !claim(dead, player.getUUID())) return;
        List<ItemStack> items = roll(level, dead, source, player);
        for (Item item : QuestManager.questDrops(player, dead)) {
            if (items.stream().noneMatch(s -> s.is(item))) items.add(new ItemStack(item));
        }
        give(player, items);
    }

    /** Several players at once (rare boss helpers). */
    public static void share(LivingEntity dead, DamageSource source, Collection<ServerPlayer> players) {
        for (ServerPlayer p : players) share(dead, source, p);
    }

    /** Marks that {@code player} got (or is getting) their roll of this death. False if they already had it. */
    public static boolean claim(LivingEntity dead, UUID player) {
        return ROLLED.computeIfAbsent(dead, d -> new HashSet<>()).add(player);
    }

    static List<ItemStack> roll(ServerLevel level, LivingEntity dead, DamageSource source, ServerPlayer player) {
        LootTable table = level.getServer().reloadableRegistries().getLootTable(dead.getLootTable());
        LootParams params = new LootParams.Builder(level)
                .withParameter(LootContextParams.THIS_ENTITY, dead)
                .withParameter(LootContextParams.ORIGIN, dead.position())
                .withParameter(LootContextParams.DAMAGE_SOURCE, source)
                .withOptionalParameter(LootContextParams.ATTACKING_ENTITY, player)
                .withOptionalParameter(LootContextParams.DIRECT_ATTACKING_ENTITY, player)
                .withParameter(LootContextParams.LAST_DAMAGE_PLAYER, player)
                .withLuck(player.getLuck())
                .create(LootContextParamSets.ENTITY);
        return new java.util.ArrayList<>(table.getRandomItems(params));
    }

    /** Into the bag like a pick-up (see {@link #store}), with the pick-up sound. */
    public static void give(ServerPlayer player, List<ItemStack> items) {
        if (store(player, items)) player.playNotifySound(SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.3f, 1.6f);
    }

    /**
     * Puts loot away exactly as if the player had walked over it, so every way of getting loot fits together: items the
     * pouch auto-collects (and junk, if they turned that on) go into the pouch, the rest into the inventory, and it
     * counts toward collections and titles. Anything that doesn't fit drops at their feet. True if anything was given.
     */
    public static boolean store(ServerPlayer player, List<ItemStack> items) {
        boolean any = false;
        for (ItemStack stack : items) {
            if (stack.isEmpty()) continue;
            any = true;
            ItemStack copy = stack.copy();
            Titles.collected(player, null, copy.getItem(), copy.getCount());
            if (Pouch.collects(player, copy)) {
                Pouch.add(player, copy);
                continue;
            }
            if (!player.getInventory().add(copy) && !copy.isEmpty()) player.drop(copy, false);
        }
        return any;
    }
}
