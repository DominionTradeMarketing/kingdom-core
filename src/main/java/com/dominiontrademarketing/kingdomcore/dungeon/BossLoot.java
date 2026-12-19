package com.dominiontrademarketing.kingdomcore.dungeon;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

/**
 * Boss loot for every fighter (person 2026-12-18: "only one of us got loot"). Twilight Forest bosses put their drops
 * in one shared chest, so whoever opened it first took everything. Now every fighter rolls the boss's loot table
 * on their own and gets it straight into their bag; the boss's own drops and chest are removed.
 */
public final class BossLoot {
    private BossLoot() {}

    /** Loot rolled for a fighter who was dead at that moment: handed over when they respawn. */
    private static final java.util.Map<UUID, List<ItemStack>> WAITING = new java.util.HashMap<>();

    /** After a respawn: the boss loot rolled while the player was dead goes into their bag (at their feet if full). */
    static void handWaiting(ServerPlayer player) {
        List<ItemStack> kept = WAITING.remove(player.getUUID());
        if (kept == null || kept.isEmpty()) return;
        int n = 0;
        for (ItemStack stack : kept) {
            n += stack.getCount();
            if (!player.getInventory().add(stack) && !stack.isEmpty()) player.drop(stack, false);
        }
        player.sendSystemMessage(Component.literal("Boss loot: " + n + (n == 1 ? " item" : " items") + " added to your bag.")
                .withStyle(ChatFormatting.GOLD));
    }

    /** Server stop. */
    static void reset() {
        WAITING.clear();
    }

    /**
     * Rolls the boss's loot for every fighter of the run and gives it to them, wherever they are (person 2026-12-18:
     * "all loot from gameplay is shared to all participants"): a fighter who fell and was sent home still gets
     * their roll, and one on the death screen gets it when they respawn. Only someone who logged off misses out.
     * A boss that comes as a group (the six Knight Phantoms) rolls its table once per boss, like Twilight Forest
     * does, plus its "_defeated" table.
     */
    static void give(MinecraftServer server, Collection<UUID> fighters, LivingEntity boss, DamageSource source, int bosses) {
        if (!(boss.level() instanceof ServerLevel level)) return;
        ResourceKey<LootTable> key = boss.getLootTable();
        if (server.reloadableRegistries().getLootTable(key) == LootTable.EMPTY) {
            KingdomCore.LOGGER.warn("Boss {} has no loot table {}", boss.getType(), key.location());
            return;
        }
        String dungeonId = dungeonOf(boss);
        var data = com.dominiontrademarketing.kingdomcore.data.KingdomData.get(server);
        for (UUID id : fighters) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) continue;
            if (!p.isAlive()) {
                // a dead player's bag doesn't survive the respawn: keep their roll until they're back
                List<ItemStack> kept = WAITING.computeIfAbsent(id, k -> new java.util.ArrayList<>());
                boolean firstClear = dungeonId == null || !data.player(id).bossClears.contains(dungeonId);
                for (ItemStack stack : TwilightTrim.forClear(roll(level, boss, source, p, bosses), firstClear)) if (!stack.isEmpty()) kept.add(stack.copy());
                p.sendSystemMessage(Component.literal("Boss loot is waiting for you: respawn to get it.").withStyle(ChatFormatting.GOLD));
                continue;
            }
            // Trophies are a keepsake: only the first clear gives one (the clear is recorded after this).
            boolean first = dungeonId == null || !data.player(id).bossClears.contains(dungeonId);
            List<ItemStack> items = TwilightTrim.forClear(roll(level, boss, source, p, bosses), first);
            int count = 0;
            for (ItemStack stack : items) {
                if (stack.isEmpty()) continue;
                count += stack.getCount();
                com.dominiontrademarketing.kingdomcore.qol.LootNotes.picked(p, null, stack, stack.getCount());
                ItemStack copy = stack.copy();
                if (!p.getInventory().add(copy) && !copy.isEmpty()) p.drop(copy, false);
            }
            p.sendSystemMessage(Component.literal("Boss loot: " + count + (count == 1 ? " item" : " items") + " added to your bag.")
                    .withStyle(ChatFormatting.GOLD));
            p.playNotifySound(SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.8f, 1.4f);
        }
    }

    /** One fighter's loot: the boss table once per boss, plus the boss's "_defeated" table if it has one. */
    static List<ItemStack> roll(ServerLevel level, LivingEntity boss, DamageSource source, ServerPlayer player, int bosses) {
        ResourceKey<LootTable> key = boss.getLootTable();
        var tables = level.getServer().reloadableRegistries();
        List<ItemStack> out = new java.util.ArrayList<>();
        LootTable table = tables.getLootTable(key);
        for (int i = 0; i < Math.max(1, bosses); i++) out.addAll(roll(level, table, boss, source, player));
        ResourceKey<LootTable> defeated = ResourceKey.create(key.registryKey(), key.location().withSuffix("_defeated"));
        LootTable extra = tables.getLootTable(defeated);
        if (extra != LootTable.EMPTY) out.addAll(roll(level, extra, boss, source, player));
        return out;
    }

    static List<ItemStack> roll(ServerLevel level, LootTable table, LivingEntity boss, DamageSource source, ServerPlayer player) {
        LootParams params = new LootParams.Builder(level)
                .withParameter(LootContextParams.THIS_ENTITY, boss)
                .withParameter(LootContextParams.ORIGIN, boss.position())
                .withParameter(LootContextParams.DAMAGE_SOURCE, source)
                .withOptionalParameter(LootContextParams.ATTACKING_ENTITY, player)
                .withOptionalParameter(LootContextParams.DIRECT_ATTACKING_ENTITY, player)
                .withParameter(LootContextParams.LAST_DAMAGE_PLAYER, player)
                .withLuck(player.getLuck())
                .create(LootContextParamSets.ENTITY);
        return table.getRandomItems(params);
    }

    /** The boss's own drops are replaced by the rolls above. */
    public static void onDrops(LivingDropsEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead instanceof Mob && dead.getTags().contains(DungeonManager.RUN_TAG)
                && dead.level().dimension().equals(DungeonManager.DUNGEON_DIMENSION) && isBoss(dead)) {
            event.setCanceled(true);
        }
    }

    private static boolean isBoss(LivingEntity e) {
        return dungeonOf(e) != null;
    }

    /** The gate dungeon this boss belongs to, or null. */
    @javax.annotation.Nullable
    private static String dungeonOf(LivingEntity e) {
        String type = net.minecraft.world.entity.EntityType.getKey(e.getType()).toString();
        for (var def : com.dominiontrademarketing.kingdomcore.data.Definitions.dungeons().values()) {
            if (def.boss().equals(type)) return def.id();
        }
        return null;
    }

    /** Removes the boss's loot chest (Twilight Forest puts it near the arena center when the boss is gone). */
    static void removeChests(ServerLevel level, BlockPos center) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                for (int dy = -4; dy <= 3; dy++) {
                    p.set(center.getX() + dx, ArenaBuilder.FLOOR_Y + dy, center.getZ() + dz);
                    if (level.getBlockEntity(p) instanceof Container c) {
                        c.clearContent();
                        level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                    }
                }
            }
        }
    }
}
