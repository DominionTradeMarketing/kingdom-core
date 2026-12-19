package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

import com.dominiontrademarketing.kingdomcore.companion.CompanionEntity;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.dungeon.BossGates;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.party.PartyManager;
import com.dominiontrademarketing.kingdomcore.rules.ContractSettings;
import com.dominiontrademarketing.kingdomcore.rules.ContractSettings.Daily;
import com.dominiontrademarketing.kingdomcore.rules.ContractSettings.Template;
import com.dominiontrademarketing.kingdomcore.rules.EnemyRings;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * Daily contracts (Draft, kingdom_settings/contracts.json): three small goals a day, the same for everyone, that count
 * by themselves (no NPC to visit). Each pays coins when done; all three give a Daily Chest. They reset at midnight
 * (the server's time zone in the settings) and missing a day costs nothing. Shown in the quest log (J) and the HUD.
 */
public final class Contracts {
    /** The clock, so the boot check can move to another day. */
    static LongSupplier clock = System::currentTimeMillis;

    private Contracts() {}

    static ContractSettings settings() {
        return Definitions.contracts();
    }

    /** Today's contracts. */
    public static List<Daily> today() {
        ContractSettings s = settings();
        return s.pick(s.day(clock.getAsLong()));
    }

    /** The player's record, with progress reset if a new day has started. */
    static PlayerRecord fresh(ServerPlayer p) {
        KingdomData data = KingdomData.get(p.server);
        PlayerRecord r = data.player(p.getUUID());
        long day = settings().day(clock.getAsLong());
        int n = today().size();
        if (r.contractDay != day || r.contractProgress.length != n) {
            r.contractDay = day;
            r.contractProgress = new int[n];
            r.contractPaid = 0;
            r.contractChest = false;
            data.setDirty();
        }
        return r;
    }

    /** Tests that count exact coin rewards: today's contracts count as paid and the chest as earned, so nothing extra pays out. */
    public static void settleForTest(ServerPlayer p) {
        PlayerRecord r = fresh(p);
        r.contractPaid = -1;
        r.contractChest = true;
    }

    /** Adds {@code amount} to every one of today's contracts that {@code match} accepts. */
    static void progress(ServerPlayer p, Predicate<Template> match, int amount) {
        PlayerRecord r = fresh(p);
        List<Daily> list = today();
        boolean changed = false;
        for (int i = 0; i < list.size(); i++) {
            Daily d = list.get(i);
            if (r.contractProgress[i] >= d.count() || !match.test(d.template())) continue;
            r.contractProgress[i] = Math.min(d.count(), r.contractProgress[i] + amount);
            changed = true;
            if (r.contractProgress[i] >= d.count() && (r.contractPaid & (1 << i)) == 0) {
                r.contractPaid |= 1 << i;
                // one banner with the rewards on it, not a chat line plus reward lines (play test 2026-12-18)
                java.util.List<String> chips;
                com.dominiontrademarketing.kingdomcore.network.Toasts.begin(p);
                try {
                    Coins.give(p, d.template().coins(), "Daily contract");
                    com.dominiontrademarketing.kingdomcore.level.Levels.onContract(p);
                } finally {
                    chips = com.dominiontrademarketing.kingdomcore.network.Toasts.end(p);
                }
                com.dominiontrademarketing.kingdomcore.network.Toasts.show(p, "quest", "Daily contract done", d.text(), "", chips);
                p.playNotifySound(SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6f, 1.3f);
            } else if (r.contractProgress[i] < d.count()) {
                p.displayClientMessage(Component.literal(d.text() + " " + r.contractProgress[i] + "/" + d.count()).withStyle(ChatFormatting.YELLOW), true);
            }
        }
        if (!changed) return;
        KingdomData.get(p.server).setDirty();
        int all = (1 << list.size()) - 1;
        if (!r.contractChest && (r.contractPaid & all) == all) {
            r.contractChest = true;
            r.chestsEarned++;
            com.dominiontrademarketing.kingdomcore.level.Levels.onDailyChest(p);
            ItemStack chest = new ItemStack(QolItems.DAILY_CHEST.get());
            if (!p.getInventory().add(chest)) p.drop(chest, false);
            p.sendSystemMessage(Component.literal("All of today's contracts are done! You got a Daily Chest: right-click it to open.")
                    .withStyle(ChatFormatting.GOLD));
            p.playNotifySound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.6f, 1.0f);
        }
    }

    // ------------------------------------------------------------ what counts

    /** Kills: the killer (or the companion's owner) and party members nearby. Spawner mobs don't count, as for coins. */
    public static void onLivingDeath(LivingDeathEvent event) {
        ServerPlayer killer = null;
        if (event.getSource().getEntity() instanceof ServerPlayer p) killer = p;
        else if (event.getSource().getEntity() instanceof CompanionEntity c) killer = c.owner();
        LivingEntity dead = event.getEntity();
        if (killer == null || dead instanceof ServerPlayer || Coins.fromSpawner(dead)) return;
        for (ServerPlayer p : sharers(killer)) {
            progress(p, t -> killCounts(p, t, dead), 1);
        }
    }

    /** The killer and the party members within range in the same world. */
    static List<ServerPlayer> sharers(ServerPlayer killer) {
        List<ServerPlayer> out = new ArrayList<>();
        out.add(killer);
        double range = settings().partyRange();
        for (UUID id : PartyManager.members(killer.getUUID())) {
            if (id.equals(killer.getUUID())) continue;
            ServerPlayer mate = killer.server.getPlayerList().getPlayer(id);
            if (mate != null && mate.level() == killer.level() && mate.distanceTo(killer) <= range) out.add(mate);
        }
        return out;
    }

    static boolean killCounts(ServerPlayer p, Template t, LivingEntity dead) {
        return switch (t.type()) {
            case KILL -> {
                String target = t.target();
                if (target.equals("monster")) yield dead instanceof Enemy;
                if (target.startsWith("#")) {
                    ResourceLocation tag = ResourceLocation.tryParse(target.substring(1));
                    yield tag != null && dead.getType().is(TagKey.create(Registries.ENTITY_TYPE, tag));
                }
                yield BuiltInRegistries.ENTITY_TYPE.getKey(dead.getType()).toString().equals(target);
            }
            case KILL_FAR -> {
                if (!(dead instanceof Enemy) || !dead.level().dimension().equals(Level.OVERWORLD)) yield false;
                int[] c = BossGates.townCenter(p.server);
                int tier = EnemyRings.tierAt(EnemyRings.distance(dead.getBlockX(), dead.getBlockZ(), c[0], c[1]));
                int need;
                try {
                    need = Integer.parseInt(t.target().trim());
                } catch (NumberFormatException e) {
                    need = 2;
                }
                yield tier >= need;
            }
            default -> false;
        };
    }

    /** Mining and harvesting. Runs last, so blocks protected land keeps don't count. */
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled() || !(event.getPlayer() instanceof ServerPlayer p) || p.isCreative() || p.isSpectator()) return;
        BlockState state = event.getState();
        progress(p, t -> blockCounts(t, state), 1);
    }

    static boolean blockCounts(Template t, BlockState state) {
        return switch (t.type()) {
            case MINE -> {
                String target = t.target();
                if (target.startsWith("#")) {
                    ResourceLocation tag = ResourceLocation.tryParse(target.substring(1));
                    yield tag != null && state.is(TagKey.create(Registries.BLOCK, tag));
                }
                yield BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals(target);
            }
            case HARVEST -> state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state);
            default -> false;
        };
    }

    /** A Bounty Master bounty was turned in. */
    public static void onBounty(ServerPlayer p) {
        progress(p, t -> t.type() == ContractSettings.Type.BOUNTY, 1);
    }

    // ------------------------------------------------------------ HUD and quest log

    /** {"list":[{text, have, count, coins, done}], "resetIn": minutes, "chest": bool} for the HUD sync. */
    public static JsonObject json(ServerPlayer p) {
        PlayerRecord r = fresh(p);
        List<Daily> list = today();
        JsonObject o = new JsonObject();
        JsonArray arr = new JsonArray();
        for (int i = 0; i < list.size(); i++) {
            Daily d = list.get(i);
            JsonObject j = new JsonObject();
            j.addProperty("text", d.text());
            j.addProperty("have", r.contractProgress[i]);
            j.addProperty("count", d.count());
            j.addProperty("coins", d.template().coins());
            j.addProperty("done", r.contractProgress[i] >= d.count());
            j.addProperty("where", com.dominiontrademarketing.kingdomcore.quest.QuestWhere.contractWhere(d.template()));
            arr.add(j);
        }
        o.add("list", arr);
        o.addProperty("resetIn", settings().minutesToReset(clock.getAsLong()));
        o.addProperty("chest", r.contractChest);
        o.addProperty("chestCoins", settings().chestCoins());
        o.addProperty("events", r.worldEvents);
        return o;
    }

    // ------------------------------------------------------------ boot check

    /** Fake player: kills, mining and a bounty finish today's contracts, pay coins once, give the chest; a new day resets. */
    public static String selfTest(ServerPlayer p) {
        List<String> bad = new ArrayList<>();
        LongSupplier real = clock;
        try {
            // a fixed day whose pick has a kill, a mine and a bounty contract is found by search
            ContractSettings s = settings();
            long day = -1;
            for (long d = 20_000; d < 21_000; d++) {
                List<ContractSettings.Type> types = s.pick(d).stream().map(x -> x.template().type()).toList();
                if (types.contains(ContractSettings.Type.BOUNTY) && types.contains(ContractSettings.Type.MINE)) {
                    day = d;
                    break;
                }
            }
            if (day < 0) return "FAIL no day with a mine and a bounty contract in 1000 days";
            long noon = java.time.LocalDate.ofEpochDay(day).atTime(12, 0).atZone(java.time.ZoneId.of(s.zone())).toInstant().toEpochMilli();
            clock = () -> noon;
            PlayerRecord r = KingdomData.get(p.server).player(p.getUUID());
            r.contractDay = -1;
            long coins = r.coins;
            p.getInventory().clearContent();
            List<Daily> list = today();
            long expected = 0;
            for (Daily d : list) {
                expected += d.template().coins();
                for (int k = 0; k < d.count(); k++) {
                    switch (d.template().type()) {
                        case BOUNTY -> onBounty(p);
                        default -> progress(p, t -> t == d.template(), 1);
                    }
                }
            }
            // more kills after they're done change nothing
            for (Daily d : list) progress(p, t -> t == d.template(), 5);
            if (r.coins - coins != expected) bad.add("paid " + (r.coins - coins) + " coins, expected " + expected);
            if (!r.contractChest) bad.add("no Daily Chest after all contracts");
            if (p.getInventory().countItem(QolItems.DAILY_CHEST.get()) != 1) bad.add("Daily Chest not in the inventory");
            JsonObject j = json(p);
            if (j.getAsJsonArray("list").size() != list.size() || !j.getAsJsonArray("list").get(0).getAsJsonObject().get("done").getAsBoolean())
                bad.add("HUD json " + j);
            // checks of what counts
            Template oreT = new Template("t", "t", ContractSettings.Type.MINE, "#c:ores", 1, 1, 0);
            if (!blockCounts(oreT, net.minecraft.world.level.block.Blocks.IRON_ORE.defaultBlockState())) bad.add("iron ore isn't an ore");
            if (blockCounts(oreT, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState())) bad.add("stone counts as an ore");
            Template cropT = new Template("t", "t", ContractSettings.Type.HARVEST, "", 1, 1, 0);
            if (blockCounts(cropT, net.minecraft.world.level.block.Blocks.WHEAT.defaultBlockState())) bad.add("unripe wheat counts");
            if (!blockCounts(cropT, net.minecraft.world.level.block.Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7))) bad.add("ripe wheat doesn't count");
            // opening the chest pays its coins
            long before = r.coins;
            int slot = p.getInventory().findSlotMatchingItem(new ItemStack(QolItems.DAILY_CHEST.get()));
            ItemStack chest = slot < 0 ? new ItemStack(QolItems.DAILY_CHEST.get()) : p.getInventory().getItem(slot);
            String opened = DailyChestItem.open(p, chest);
            if (r.coins - before != s.chestCoins()) bad.add("chest paid " + (r.coins - before) + " of " + s.chestCoins() + " (" + opened + ")");
            if (!chest.isEmpty()) bad.add("chest not used up");
            // next day: fresh contracts
            clock = () -> noon + 24 * 3_600_000L;
            json(p);
            for (int v : r.contractProgress) if (v != 0) bad.add("progress kept into the next day");
            if (r.contractChest || r.contractPaid != 0) bad.add("chest or payments kept into the next day");
            p.getInventory().clearContent();
        } finally {
            clock = real;
        }
        return bad.isEmpty() ? "OK" : "FAIL " + bad;
    }
}
