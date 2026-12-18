package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.dungeon.BossGates;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.npc.NpcEntity;
import com.dominiontrademarketing.kingdomcore.registry.ModEntities;
import com.dominiontrademarketing.kingdomcore.rules.ClanNpcSettings;
import com.dominiontrademarketing.kingdomcore.rules.CompanionDefinition;
import com.dominiontrademarketing.kingdomcore.rules.ModuleDefinition;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Clan NPCs: the Steward who comes with the Keep, and the NPCs a King hires with clan coins. Each stands in its
 * building and gives the clan something real: double production, free weapon reforges, an extra brew, a loot buyer,
 * a boss blessing, teleports, faster companion training and expeditions for Guards.
 * Wages come out of the clan bank every Monday; weeks nobody played are free; if the bank can't pay, the NPCs
 * stop working until it can (nothing is lost). Numbers: kingdom_settings/clan_npcs.json.
 */
public final class ClanNpcs {
    /** Persistent tag on the entity: "clanId/role/index". */
    public static final String TAG = "kingdom_core_clan_npc";
    public static final String STEWARD = "steward";
    private static final double TALK_RANGE = 6.0;
    private static final int SYNC_TICKS = 200;
    private static final int MINUTE_TICKS = 1200;
    /** Live NPC entity per key, so they aren't spawned twice. */
    private static final Map<String, UUID> SPAWNED = new HashMap<>();
    /** Real time (ms) each player can be blessed again. */
    private static final Map<UUID, Long> BLESSED = new HashMap<>();
    private static final int[][] OFFSETS = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}};

    private ClanNpcs() {}

    static ClanNpcSettings settings() {
        return Definitions.clanNpcs();
    }

    // ------------------------------------------------------------ rules

    static boolean hasBuilding(Clan clan, String roleId) {
        ClanNpcSettings.Role r = settings().roles().get(roleId);
        return r != null && clan.levelOf(r.building()) >= r.level();
    }

    /** True when this NPC is doing its job: paid, home and its building stands. */
    public static boolean working(Clan clan, Clan.Hire h) {
        return !clan.unpaid && !h.away() && hasBuilding(clan, h.role);
    }

    /** True if the clan has a working NPC of this role (the Steward works whenever the Keep stands). */
    public static boolean hasWorking(Clan clan, String roleId) {
        if (roleId.equals(STEWARD)) return clan.has("keep");
        for (Clan.Hire h : clan.hires) if (h.role.equals(roleId) && working(clan, h)) return true;
        return false;
    }

    public static int slotsUsed(Clan clan) {
        int n = 0;
        for (Clan.Hire h : clan.hires) {
            ClanNpcSettings.Role r = settings().roles().get(h.role);
            if (r == null || r.slot()) n++;
        }
        return n;
    }

    /** Wages due a week: every hired NPC whose building still stands. */
    public static long wages(Clan clan) {
        long total = 0;
        for (Clan.Hire h : clan.hires) {
            ClanNpcSettings.Role r = settings().roles().get(h.role);
            if (r != null && hasBuilding(clan, h.role)) total += r.wage();
        }
        return total;
    }

    /** Production multiplier for a module: 2 when a working NPC boosts it. */
    public static double boost(Clan clan, String module) {
        for (Clan.Hire h : clan.hires) {
            ClanNpcSettings.Role r = settings().roles().get(h.role);
            if (r != null && module.equals(r.boosts()) && working(clan, h)) return 2.0;
        }
        return 1.0;
    }

    @Nullable
    public static String hireProblem(Clan clan, String roleId) {
        return hireProblem(clan, roleId, 0);
    }

    /**
     * @param purse the hiring King's own coins: like buildings, the clan bank pays first and the King tops up the rest
     *              (play test 2026-12-18: an Outpost King with 731 coins of their own saw only "Hire: Locked")
     */
    @Nullable
    public static String hireProblem(Clan clan, String roleId, long purse) {
        ClanNpcSettings.Role r = settings().roles().get(roleId);
        return settings().hireProblem(roleId, r == null ? 0 : clan.levelOf(r.building()), clan.hired(roleId), slotsUsed(clan),
                Definitions.kingdom().npcSlots(clan.tier), clan.bank + Math.max(0, purse), ClanNpcs::buildingName);
    }

    static long purse(ServerPlayer player) {
        return KingdomData.get(player.server).player(player.getUUID()).coins;
    }

    static String buildingName(String module) {
        ModuleDefinition def = Definitions.modules().get(module);
        return def == null ? module.replace('_', ' ') : def.name();
    }

    static String roleName(String roleId) {
        ClanNpcSettings.Role r = settings().roles().get(roleId);
        return r == null ? roleId : r.name();
    }

    // ------------------------------------------------------------ hiring

    public static Component hire(ServerPlayer player, String roleId) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        if (!Kingdoms.isKing(clan, player)) return Chat.error("Only the King can hire NPCs.");
        String problem = hireProblem(clan, roleId, purse(player));
        if (problem != null) return Chat.error(problem);
        ClanNpcSettings.Role r = settings().roles().get(roleId);
        String unpaid = Kingdoms.pay(player, clan, r.hire(), Map.of());
        if (unpaid != null) return Chat.error(unpaid);
        clan.hires.add(new Clan.Hire(roleId, System.currentTimeMillis()));
        KingdomData.get(player.server).setDirty();
        sync(player.server, clan);
        Kingdoms.tell(player.server, clan, Component.literal(player.getGameProfile().getName() + " hired a " + r.name() + " for "
                + r.hire() + " clan coins (wage " + r.wage() + " a week). " + r.job()).withStyle(ChatFormatting.GREEN));
        return Component.empty();
    }

    /** Hires without a player (King checks done). Returns why it failed, or null. */
    @Nullable
    public static String hire(MinecraftServer server, Clan clan, String roleId) {
        String problem = hireProblem(clan, roleId);
        if (problem != null) return problem;
        ClanNpcSettings.Role r = settings().roles().get(roleId);
        clan.bank -= r.hire();
        clan.hires.add(new Clan.Hire(roleId, System.currentTimeMillis()));
        KingdomData.get(server).setDirty();
        sync(server, clan);
        return null;
    }

    public static Component fire(ServerPlayer player, String roleId) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        if (!Kingdoms.isKing(clan, player)) return Chat.error("Only the King can let NPCs go.");
        Clan.Hire pick = null;
        for (Clan.Hire h : clan.hires) {
            if (!h.role.equals(roleId)) continue;
            if (pick == null || pick.away() && !h.away()) pick = h;
        }
        if (pick == null) return Chat.error("You have no " + roleName(roleId) + ".");
        if (pick.away()) return Chat.error("Your " + roleName(roleId) + " is away on an expedition. Wait until they're back.");
        clan.hires.remove(pick);
        KingdomData.get(player.server).setDirty();
        sync(player.server, clan);
        return Component.literal("The " + roleName(roleId) + " has left your service. Hire fees aren't refunded.").withStyle(ChatFormatting.YELLOW);
    }

    /** Every role, what it does and whether the clan can hire it, in chat. */
    public static Component list(ServerPlayer player) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        var out = Component.literal("Clan NPCs: " + slotsUsed(clan) + "/" + Definitions.kingdom().npcSlots(clan.tier) + " slots, wages "
                + wages(clan) + " a week, bank " + clan.bank + (clan.unpaid ? ". §cUnpaid: NPCs are not working." : ".")).withStyle(ChatFormatting.GOLD);
        for (ClanNpcSettings.Role r : settings().roles().values()) {
            int n = r.id().equals(STEWARD) ? (clan.has("keep") ? 1 : 0) : clan.hired(r.id());
            String problem = hireProblem(clan, r.id(), purse(player));
            out.append(Component.literal("\n " + r.name() + (n > 0 ? " §a×" + n : "") + "§7 (" + buildingName(r.building())
                    + (r.slot() ? ", " + r.hire() + " to hire, " + r.wage() + "/week" : "") + "): §f" + r.job()).withStyle(ChatFormatting.GRAY));
            if (problem == null && Kingdoms.isKing(clan, player)) {
                out.append(" ").append(Chat.button("[Hire]", "/kingdom clan npc hire " + r.id(), r.job(), ChatFormatting.GREEN));
            }
        }
        return out;
    }

    // ------------------------------------------------------------ ticking

    public static void tick(MinecraftServer server) {
        int t = server.getTickCount();
        if (t % SYNC_TICKS != 0) return;
        KingdomData data = KingdomData.get(server);
        long now = System.currentTimeMillis();
        boolean minute = t % MINUTE_TICKS == 0;
        for (Clan clan : data.clans().values()) {
            for (UUID m : clan.members) {
                if (server.getPlayerList().getPlayer(m) != null && !clan.activeWeek) {
                    clan.activeWeek = true;
                    data.setDirty();
                }
            }
            if (minute) {
                if (wagesFor(server, clan, now)) data.setDirty();
                if (returns(server, clan, now)) data.setDirty();
            }
            sync(server, clan);
        }
        if (minute) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) finishTraining(p, now);
        }
        // NPCs of clans that are gone
        for (Iterator<Map.Entry<String, UUID>> it = SPAWNED.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, UUID> e = it.next();
            if (data.clans().containsKey(e.getKey().split("/")[0])) continue;
            Entity ent = server.overworld().getEntity(e.getValue());
            if (ent != null) ent.discard();
            it.remove();
        }
    }

    /** Pays wages on a new week, or once the bank can pay again. Returns true if anything changed. */
    public static boolean wagesFor(MinecraftServer server, Clan clan, long now) {
        long week = ClanNpcSettings.weekOf(now);
        long wages = wages(clan);
        if (clan.lastWageWeek == 0) {
            clan.lastWageWeek = week;
            return true;
        }
        if (week > clan.lastWageWeek) {
            long due = ClanNpcSettings.wageDue(clan.bank, wages, clan.activeWeek);
            if (due > 0) {
                clan.bank -= due;
                clan.unpaid = false;
                Kingdoms.tell(server, clan, Component.literal("Wage day: paid " + due + " clan coins to your NPCs.").withStyle(ChatFormatting.GOLD));
            } else if (due < 0) {
                clan.unpaid = true;
                Kingdoms.tell(server, clan, Component.literal("Wage day: the bank can't pay " + wages + " coins. Your NPCs stop working until it can. Deposit with /kingdom clan bank deposit.").withStyle(ChatFormatting.RED));
            }
            clan.lastWageWeek = week;
            clan.activeWeek = false;
            return true;
        }
        if (clan.unpaid && clan.bank >= wages) {
            clan.bank -= wages;
            clan.unpaid = false;
            Kingdoms.tell(server, clan, Component.literal("Wages paid (" + wages + " coins). Your NPCs are back at work.").withStyle(ChatFormatting.GREEN));
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------ expeditions

    public static Component expedition(ServerPlayer player, String boss) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        String problem = expedition(player.server, clan, boss, System.currentTimeMillis());
        if (problem != null) return Chat.error(problem);
        ClanNpcSettings.Expedition e = settings().expedition(boss);
        Kingdoms.tell(player.server, clan, Component.literal("A Guard set out for the " + e.name() + ". Back in " + hours(e.hours())
                + " with loot for the clan stock.").withStyle(ChatFormatting.GREEN));
        return Component.empty();
    }

    /** Sends a Guard. Returns why it can't, or null. */
    @Nullable
    public static String expedition(MinecraftServer server, Clan clan, String boss, long now) {
        ClanNpcSettings.Expedition e = settings().expedition(boss);
        if (e == null) return "There's no expedition to " + boss + ".";
        if (!Kingdoms.bossBeaten(server, clan, boss)) return "A clan member must beat the " + Kingdoms.bossName(boss) + " first.";
        if (clan.unpaid) return "Your NPCs won't work until wages are paid.";
        for (Clan.Hire h : clan.hires) if (h.away() && h.trip.equals(boss)) return "A Guard is already on the way to the " + e.name() + ".";
        Clan.Hire guard = null;
        boolean any = false;
        for (Clan.Hire h : clan.hires) {
            if (!h.role.equals("guard")) continue;
            any = true;
            if (working(clan, h)) {
                guard = h;
                break;
            }
        }
        if (guard == null) return any ? "Every Guard is away or the Watchtower is gone." : "Hire a Guard at the Watchtower first.";
        guard.trip = boss;
        guard.awayUntil = now + (long) (e.hours() * 3_600_000L);
        KingdomData.get(server).setDirty();
        sync(server, clan);
        return null;
    }

    /** Guards back from expeditions put their loot in the stock. Returns true if any came back. */
    public static boolean returns(MinecraftServer server, Clan clan, long now) {
        boolean changed = false;
        int cap = Definitions.production().cap(clan.levelOf("storehouse"));
        for (Clan.Hire h : clan.hires) {
            if (!h.away() || now < h.awayUntil) continue;
            ClanNpcSettings.Expedition e = settings().expedition(h.trip);
            StringBuilder got = new StringBuilder();
            if (e != null) {
                for (Map.Entry<String, Integer> l : e.loot().entrySet()) {
                    int have = clan.stock.getOrDefault(l.getKey(), 0);
                    int add = Math.max(0, Math.min(l.getValue(), cap - have));
                    if (add <= 0) continue;
                    clan.stock.put(l.getKey(), have + add);
                    if (got.length() > 0) got.append(", ");
                    got.append(add).append(' ').append(ModuleBlocks.itemName(l.getKey()));
                }
            }
            Kingdoms.tell(server, clan, Component.literal("A Guard is back from the " + (e == null ? h.trip : e.name()) + (got.length() > 0
                    ? " with " + got + " for the clan stock." : ". The stock was full, so they brought nothing.")).withStyle(ChatFormatting.GOLD));
            h.trip = "";
            h.awayUntil = 0;
            changed = true;
        }
        if (changed) sync(server, clan);
        return changed;
    }

    static String hours(double h) {
        if (h < 1) return Math.round(h * 60) + " minutes";
        return (h == Math.floor(h) ? String.valueOf((int) h) : String.format(java.util.Locale.ROOT, "%.1f", h)) + (h == 1 ? " hour" : " hours");
    }

    // ------------------------------------------------------------ perks

    /** Gear never breaks, so the clan Blacksmith re-rolls the held weapon instead: free, once a day each (person 2026-12-17). */
    public static Component reforge(ServerPlayer player) {
        Clan clan = Kingdoms.clanOf(player);
        String problem = perkProblem(player, clan, "blacksmith");
        if (problem != null) return Chat.error(problem);
        problem = com.dominiontrademarketing.kingdomcore.gear.WeaponRolls.reforge(player);
        if (problem != null) return Chat.error(problem);
        ItemStack stack = player.getMainHandItem();
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.NEUTRAL, 0.8f, 1.1f);
        return Component.literal("Reforged: ").withStyle(ChatFormatting.GREEN).append(stack.getHoverName());
    }

    public static Component sell(ServerPlayer player) {
        Clan clan = Kingdoms.clanOf(player);
        String problem = perkProblem(player, clan, "merchant");
        if (problem != null) return Chat.error(problem);
        Map<String, Integer> counts = new LinkedHashMap<>();
        var inv = player.getInventory();
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack s = inv.items.get(i);
            if (s.isEmpty()) continue;
            String id = BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
            if (settings().merchantPrices().containsKey(id)) counts.merge(id, s.getCount(), Integer::sum);
        }
        // the loot pouch sells too
        KingdomData.get(player.server).player(player.getUUID()).pouch.forEach((id, n) -> {
            if (settings().merchantPrices().containsKey(id)) counts.merge(id, (int) Math.min(100_000, n), Integer::sum);
        });
        long coins = 0;
        Map<String, Integer> sold = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            long v = settings().sellValue(e.getKey(), e.getValue());
            if (v <= 0) continue;
            coins += v;
            sold.put(e.getKey(), e.getValue());
        }
        if (coins <= 0) return Chat.error("You carry nothing the Merchant buys (or too little of it).");
        Kingdoms.takeFromInventory(player, sold);
        clan.bank += coins;
        KingdomData.get(player.server).setDirty();
        return Component.literal("Sold " + Kingdoms.describe(sold) + " for " + coins + " coins, paid into the clan bank.").withStyle(ChatFormatting.GREEN);
    }

    public static Component bless(ServerPlayer player) {
        Clan clan = Kingdoms.clanOf(player);
        String problem = perkProblem(player, clan, "priest");
        if (problem != null) return Chat.error(problem);
        long now = System.currentTimeMillis();
        long ready = BLESSED.getOrDefault(player.getUUID(), 0L);
        if (now < ready) return Chat.error("The Priest can bless you again in " + Math.max(1, (ready - now) / 60_000) + " min.");
        int ticks = settings().blessingMinutes() * 1200;
        player.addEffect(new MobEffectInstance(MobEffects.HEALTH_BOOST, ticks, 1));
        player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, ticks, 0));
        player.heal(player.getMaxHealth());
        BLESSED.put(player.getUUID(), now + settings().blessingCooldownMinutes() * 60_000L);
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.BEACON_POWER_SELECT, SoundSource.NEUTRAL, 0.8f, 1.3f);
        return Component.literal("Blessed: +4 hearts and less damage for " + settings().blessingMinutes() + " minutes.").withStyle(ChatFormatting.GREEN);
    }

    /** Waykeeper teleports: "town" or a boss gate the player has beaten. */
    public static Component travel(ServerPlayer player, String where) {
        Clan clan = Kingdoms.clanOf(player);
        String problem = perkProblem(player, clan, "waykeeper");
        if (problem != null) return Chat.error(problem);
        MinecraftServer server = player.server;
        if (where.equals("town")) {
            ServerLevel level = server.overworld();
            BlockPos spawn = level.getSharedSpawnPos();
            BlockPos at = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spawn);
            player.teleportTo(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, player.getYRot(), player.getXRot());
            return Component.literal("The Waykeeper sends you to town.").withStyle(ChatFormatting.AQUA);
        }
        PlayerRecord r = KingdomData.get(server).player(player.getUUID());
        if (!r.bossClears.contains(where)) return Chat.error("You can only travel to gates of bosses you've beaten.");
        GlobalPos gate = KingdomData.get(server).gates().get(where);
        ServerLevel level = gate == null ? null : server.getLevel(gate.dimension());
        if (level == null) return Chat.error("That gate isn't built yet.");
        BlockPos at = besideGate(server, level, gate.pos());
        player.teleportTo(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, player.getYRot(), player.getXRot());
        return Component.literal("The Waykeeper sends you to the " + Kingdoms.bossName(where) + " gate.").withStyle(ChatFormatting.AQUA);
    }

    /** A spot 12 blocks from a gate toward town, on the ground, so travelling doesn't walk you into the fight. */
    public static BlockPos besideGate(MinecraftServer server, ServerLevel level, BlockPos gate) {
        int[] town = BossGates.townCenter(server);
        double dx = town[0] - gate.getX(), dz = town[1] - gate.getZ();
        double len = Math.max(1, Math.sqrt(dx * dx + dz * dz));
        BlockPos side = new BlockPos(gate.getX() + (int) Math.round(dx / len * 12), gate.getY(), gate.getZ() + (int) Math.round(dz / len * 12));
        // Level.getHeight answers the bottom of the world for a chunk that isn't loaded, which dropped players
        // at y=-64 under the gate. Load (or generate) the spot's chunk first, like any teleport does.
        level.getChunk(side.getX() >> 4, side.getZ() >> 4);
        BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, side);
        // never below the world's floor or deep under the gate (a void or cave column): stand on the gate's own height instead
        if (top.getY() <= level.getMinBuildHeight() + 1) return new BlockPos(side.getX(), gate.getY() + 1, side.getZ());
        return top;
    }

    /** Why a perk can't be used: not in a clan, no working NPC, or not standing by it. */
    @Nullable
    static String perkProblem(ServerPlayer player, @Nullable Clan clan, String roleId) {
        if (clan == null) return "You're not in a clan.";
        if (!hasWorking(clan, roleId)) {
            if (clan.hired(roleId) > 0 && clan.unpaid) return "Your " + roleName(roleId) + " won't work until wages are paid.";
            return "Your clan has no " + roleName(roleId) + " at work.";
        }
        if (!near(player, clan, roleId)) return "Talk to your " + roleName(roleId) + " to do that.";
        return null;
    }

    static boolean near(ServerPlayer player, Clan clan, String roleId) {
        String prefix = clan.id + "/" + roleId + "/";
        return !player.serverLevel().getEntities(player, player.getBoundingBox().inflate(TALK_RANGE),
                e -> e.getPersistentData().getString(TAG).startsWith(prefix)).isEmpty();
    }

    // ------------------------------------------------------------ companion training

    /** Barracks or Training Grounds the player is at, or null. */
    @Nullable
    static Clan.PlacedModule trainingYard(ServerPlayer player, Clan clan) {
        if (!player.level().dimension().location().toString().equals(clan.heartDim)) return null;
        for (Clan.PlacedModule m : clan.modules) {
            if (!m.module.equals("barracks") && !m.module.equals("training_grounds")) continue;
            BlockPos c = KingdomStations.center(m);
            double dx = player.getX() - c.getX(), dz = player.getZ() - c.getZ();
            if (dx * dx + dz * dz <= 24 * 24) return m;
        }
        return null;
    }

    public static Component train(ServerPlayer player, String companionId) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        Clan.PlacedModule yard = trainingYard(player, clan);
        if (yard == null) return Chat.error("Go to your kingdom's Barracks or Training Grounds to train companions.");
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        long now = System.currentTimeMillis();
        finishTraining(player, now);
        CompanionDefinition def = Definitions.companions().get(companionId);
        if (def == null || !r.companions.contains(companionId)) return Chat.error("You don't have that companion.");
        if (!r.training.isEmpty()) return Chat.error("Your " + companionName(r.training) + " is still training ("
                + Math.max(1, (r.trainingDoneAt - now) / 60_000) + " min left).");
        ClanNpcSettings.Training t = settings().training();
        int level = r.companionLevel(companionId);
        if (level >= t.maxLevel()) return Chat.error("Your " + def.name() + " is fully trained.");
        boolean grounds = clan.has("training_grounds");
        boolean trainer = hasWorking(clan, "trainer");
        long cost = t.coins(level);
        if (!Coins.spend(player, cost)) return Chat.error("Training to level " + (level + 1) + " costs " + cost + " coins.");
        int minutes = t.minutes(level, grounds, trainer);
        r.training = companionId;
        r.trainingDoneAt = now + minutes * 60_000L;
        KingdomData.get(player.server).setDirty();
        return Component.literal("Your " + def.name() + " is training for level " + (level + 1) + ". Ready in " + minutes + " min"
                + (level + 1 == t.empoweredLevel() ? ", with its stronger ability." : ".")).withStyle(ChatFormatting.GREEN);
    }

    /**
     * The daily drill at the Barracks (fix #15: the kingdom helps your own level). Once a day, a share of the XP the
     * player needs for their next level: 10% at the Barracks, 15% with Training Grounds, +5% with a Trainer. Draft.
     */
    public static long drillXp(int level, boolean grounds, boolean trainer) {
        long need = Definitions.levels().need(level);
        double share = (grounds ? 0.15 : 0.10) + (trainer ? 0.05 : 0);
        return Math.max(20, Math.round(need * share));
    }

    public static Component drill(ServerPlayer player) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        if (trainingYard(player, clan) == null) return Chat.error("Go to your kingdom's Barracks or Training Grounds to drill.");
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        long day = Definitions.contracts().day(System.currentTimeMillis());
        if (r.drillDay == day) return Chat.error("You already drilled today. The troops drill again tomorrow.");
        long xp = drillXp(r.level, clan.has("training_grounds"), hasWorking(clan, "trainer"));
        r.drillDay = day;
        KingdomData.get(player.server).setDirty();
        com.dominiontrademarketing.kingdomcore.level.Levels.addXp(player, xp, "Barracks drill");
        openTraining(player);
        return Component.empty();
    }

    /** Finishes a player's companion training once its time is up. */
    public static void finishTraining(ServerPlayer player, long now) {
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        if (r.training.isEmpty() || now < r.trainingDoneAt) return;
        int level = Math.min(settings().training().maxLevel(), r.companionLevel(r.training) + 1);
        r.companionLevels.put(r.training, level);
        player.sendSystemMessage(Component.literal("Your " + companionName(r.training) + " finished training: level " + level
                + (level == settings().training().empoweredLevel() ? ". Its ability is stronger now!" : ".")
                + " Call it again to see it.").withStyle(ChatFormatting.GOLD));
        r.training = "";
        r.trainingDoneAt = 0;
        KingdomData.get(player.server).setDirty();
    }

    static String companionName(String id) {
        CompanionDefinition def = Definitions.companions().get(id);
        return def == null ? id : def.name();
    }

    public static void openTraining(ServerPlayer player) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) return;
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        finishTraining(player, System.currentTimeMillis());
        ClanNpcSettings.Training t = settings().training();
        boolean grounds = clan.has("training_grounds");
        boolean trainer = hasWorking(clan, "trainer");
        ClientSync.Dialog d = new ClientSync.Dialog("Barracks", "minecraft:iron_sword");
        d.subtitle("Daily drill for XP. Training: level " + t.empoweredLevel() + " empowers a companion");
        d.chip(grounds ? "Grounds: " + (int) t.groundsSpeed() + "x faster" : "No Training Grounds", grounds ? "good" : "warn");
        if (trainer) d.chip("Trainer: 2x faster", "good");
        if (!r.training.isEmpty()) {
            d.chip("Training " + companionName(r.training) + ": " + Math.max(1, (r.trainingDoneAt - System.currentTimeMillis()) / 60_000) + " min", "info");
        }
        d.section("Drill");
        long drillDay = Definitions.contracts().day(System.currentTimeMillis());
        long xp = drillXp(r.level, grounds, trainer);
        if (r.drillDay == drillDay) d.locked("minecraft:target", "Daily drill", "Done today. Back tomorrow for more XP");
        else d.action("minecraft:target", "Daily drill: +" + xp + " XP", "Once a day. Training Grounds and a Trainer add more", "kingdom clan drill");
        if (r.companions.isEmpty()) d.line("No companions yet. The Tavern Keeper's quests unlock them.");
        else d.section("Companions");
        for (String id : r.companions) {
            int level = r.companionLevel(id);
            if (level >= t.maxLevel()) d.info("minecraft:lead", companionName(id) + " (level " + level + ")", "Fully trained").tag("Max");
            else if (!r.training.isEmpty()) d.locked("minecraft:lead", companionName(id) + " (level " + level + ")", "One companion trains at a time");
            else d.action("minecraft:lead", "Train " + companionName(id) + " to level " + (level + 1),
                    t.coins(level) + " coins, " + t.minutes(level, grounds, trainer) + " min", "kingdom clan train " + id);
        }
        d.close("Close");
        ClientSync.openDialog(player, d);
    }

    // ------------------------------------------------------------ talking

    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        String tag = event.getTarget().getPersistentData().getString(TAG);
        if (tag.isEmpty()) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)) return;
        String[] parts = tag.split("/");
        if (parts.length < 2) return;
        KingdomData data = KingdomData.get(player.server);
        Clan clan = data.clans().get(parts[0]);
        if (clan == null) return;
        if (!clan.members.contains(player.getUUID())) {
            player.sendSystemMessage(Chat.npc(roleName(parts[1]), "I serve the " + clan.name + " clan. Good day to you."));
            return;
        }
        talk(player, clan, parts[1]);
    }

    static void talk(ServerPlayer player, Clan clan, String roleId) {
        ClanNpcSettings.Role role = settings().roles().get(roleId);
        if (role == null) return;
        ClientSync.Dialog d = new ClientSync.Dialog(role.name(), role.hand());
        d.subtitle(roleId.equals(STEWARD) ? "Runs the " + clan.name + " kingdom" : "Works for the " + clan.name + " clan");
        // painted portrait (art kingdoms/concept/46)
        d.portrait("kingdom_core:textures/gui/kingdom/portrait/" + roleId + ".png");
        boolean king = Kingdoms.isKing(clan, player);
        if (!roleId.equals(STEWARD) && clan.unpaid) {
            d.chip("Unpaid: not working", "bad");
            d.greet("We haven't been paid. Nobody works until the clan bank can pay " + wages(clan) + " coins.");
            d.action("minecraft:gold_ingot", "Deposit coins", "Type an amount in chat", "kingdom clan bank deposit ");
            d.close("Close");
            ClientSync.openDialog(player, d);
            return;
        }
        switch (roleId) {
            case STEWARD -> steward(d, clan, king, purse(player));
            case "guard" -> {
                int home = 0, away = 0;
                for (Clan.Hire h : clan.hires) if (h.role.equals("guard")) { if (h.away()) away++; else home++; }
                d.greet("Guards at home fight off sieges. Send us out and we bring back loot.");
                d.chip("Home: " + home, home > 0 ? "good" : "warn");
                if (away > 0) d.chip("Away: " + away, "info");
                for (Clan.Hire h : clan.hires) {
                    if (!h.role.equals("guard") || !h.away()) continue;
                    ClanNpcSettings.Expedition e = settings().expedition(h.trip);
                    d.line("Away at the " + (e == null ? h.trip : e.name()) + ", back in " + Math.max(1, (h.awayUntil - System.currentTimeMillis()) / 60_000) + " min.");
                }
                // the painted expedition map (art kingdoms/concept/51): your kingdom in the middle, a flag on each boss's lands
                d.picture("kingdom_core:textures/gui/kingdom/expedition_map.png", 512, 288);
                d.pin(0.5, 0.57, "Your kingdom", "Guards at home: " + home + ", away: " + away + ".", true);
                for (ClanNpcSettings.Expedition e : settings().expeditions()) {
                    if (!e.onMap()) continue;
                    boolean open = Kingdoms.bossBeaten(player.server, clan, e.boss());
                    d.pin(e.mapX(), e.mapY(), e.name(), (open ? hours(e.hours()) + " away.\nBrings back: " + lootText(e)
                            : "Beat the " + Kingdoms.bossName(e.boss()) + " to open this expedition."), open);
                }
                d.section("Expeditions");
                d.line("Loot goes to the clan stock. Your Forge and the town Blacksmith use it for gear alloys.");
                // every open trip, then only the next locked one (8 bosses would crowd the dialog)
                boolean shownLocked = false;
                for (ClanNpcSettings.Expedition e : settings().expeditions()) {
                    if (!Kingdoms.bossBeaten(player.server, clan, e.boss())) {
                        if (shownLocked) continue;
                        shownLocked = true;
                        d.locked("minecraft:map", e.name(), "Beat the " + Kingdoms.bossName(e.boss()) + " first");
                        continue;
                    }
                    d.action("minecraft:filled_map", e.name() + " (" + hours(e.hours()) + ")", lootText(e), "kingdom clan expedition " + e.boss());
                }
            }
            case "blacksmith" -> {
                d.greet("Bring me a weapon and I'll reforge it. Free for the clan.");
                String wait = com.dominiontrademarketing.kingdomcore.gear.WeaponRolls.reforgeWait(player);
                if (!com.dominiontrademarketing.kingdomcore.gear.WeaponRolls.isWeapon(player.getMainHandItem())) {
                    d.locked("minecraft:iron_sword", "Reforge my weapon", "Hold the weapon you want re-rolled");
                } else if (wait != null) {
                    d.locked("minecraft:iron_sword", "Reforge my weapon", "Ready again in " + wait);
                } else {
                    d.action(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()).toString(),
                            "Reforge my weapon", "Free, once a day · new perks, rarity never drops", "kingdom clan npc reforge");
                }
            }
            case "merchant" -> {
                d.greet("I buy spare mob loot. Coins go to the clan bank.");
                d.action("minecraft:emerald", "Sell my loot", "Sells every mob drop I buy from your bag", "kingdom clan npc sell");
            }
            case "priest" -> {
                d.greet("Facing a boss? Let me bless you.");
                d.action("minecraft:golden_apple", "Bless me", "More health, less damage for " + settings().blessingMinutes() + " min", "kingdom clan npc bless");
            }
            case "waykeeper" -> {
                d.greet("Where to?");
                d.action("minecraft:bell", "Travel to town", "", "kingdom clan npc travel town");
                PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
                int buttons = 1;
                for (String boss : KingdomData.get(player.server).gates().keySet()) {
                    if (!r.bossClears.contains(boss) || buttons++ >= 6) continue;
                    d.action("minecraft:ender_pearl", "Travel to the " + Kingdoms.bossName(boss) + " gate", "A boss you've beaten", "kingdom clan npc travel " + boss);
                }
            }
            case "trainer" -> {
                openTraining(player);
                return;
            }
            default -> {
                d.greet(role.job());
                if (!role.boosts().isEmpty()) {
                    Clan.PlacedModule m = clan.firstOf(role.boosts());
                    if (m != null) d.chip(Production.describe(clan, m) + " (with me)", "good");
                }
                if (roleId.equals("alchemist")) d.chip("Every brew makes one more", "good");
            }
        }
        if (king && !roleId.equals(STEWARD)) {
            d.section("King only");
            d.action("minecraft:barrier", "Let the " + role.name() + " go", "No refund", "kingdom clan npc fire " + roleId);
        }
        d.close("Goodbye");
        ClientSync.openDialog(player, d);
    }

    static String lootText(ClanNpcSettings.Expedition e) {
        StringBuilder sb = new StringBuilder("Brings back ");
        boolean first = true;
        for (Map.Entry<String, Integer> l : e.loot().entrySet()) {
            if (!first) sb.append(", ");
            sb.append(l.getValue()).append(' ').append(ModuleBlocks.itemName(l.getKey()));
            first = false;
        }
        return sb.toString();
    }

    private static void steward(ClientSync.Dialog d, Clan clan, boolean king, long purse) {
        int slots = Definitions.kingdom().npcSlots(clan.tier);
        d.greet("Welcome home. What do you need?");
        d.chip("Bank: " + clan.bank + " coins", clan.unpaid ? "bad" : "good");
        d.chip("Wages: " + wages(clan) + "/week", "info");
        d.chip("NPCs: " + slotsUsed(clan) + "/" + slots, "info");
        if (clan.unpaid) d.chip("Wages unpaid: NPCs stopped", "bad");
        Map<String, Integer> staff = new LinkedHashMap<>();
        for (Clan.Hire h : clan.hires) staff.merge(h.role, 1, Integer::sum);
        if (!staff.isEmpty()) {
            StringBuilder sb = new StringBuilder("Staff: ");
            boolean first = true;
            for (Map.Entry<String, Integer> e : staff.entrySet()) {
                if (!first) sb.append(", ");
                sb.append(roleName(e.getKey())).append(e.getValue() > 1 ? " x" + e.getValue() : "");
                first = false;
            }
            d.line(sb.toString());
        }
        d.section("Kingdom");
        d.action("minecraft:book", "Open the Kingdom Book", "Build, upgrade and manage (I key)", "kingdom clan book");
        d.action("minecraft:writable_book", "Kingdom chronicles", "Story chains for each theme", "kingdom clan chronicle");
        d.action("minecraft:gold_ingot", "Deposit coins", "Type an amount in chat. Pays wages", "kingdom clan bank deposit ");
        d.action("minecraft:player_head", "All NPCs and what they do", "", "kingdom clan npc");
        if (king) {
            d.section("Hire (King only)");
            hireRows(d, clan, purse);
        }
    }

    /**
     * Every NPC a King could hire, ready ones first, then each locked one with the one thing standing in its way
     * ("Build a Forge first", "Costs 300: bank 40 + yours 120"), so the path to a worker is always visible.
     */
    static void hireRows(ClientSync.Dialog d, Clan clan, long purse) {
        int slots = Definitions.kingdom().npcSlots(clan.tier);
        List<ClanNpcSettings.Role> ready = new ArrayList<>();
        List<String[]> locked = new ArrayList<>();
        for (ClanNpcSettings.Role r : settings().roles().values()) {
            if (!r.slot()) continue;
            String problem = hireProblem(clan, r.id(), purse);
            if (problem == null) {
                ready.add(r);
            } else if (clan.levelOf(r.building()) > 0 || r.building().equals("watchtower") || r.building().equals("farm")
                    || r.building().equals("lumber_yard")) {
                // roles whose building stands (or a starter building any Camp can put up) get their own row
                locked.add(new String[] {r.hand(), "Hire a " + r.name(), problem});
            }
        }
        if (slotsUsed(clan) >= slots) {
            d.locked("minecraft:player_head", "All " + slots + " NPC slots are taken",
                    "Each kingdom tier adds a slot. Let one go from its building to make room.");
            return;
        }
        for (ClanNpcSettings.Role r : ready) {
            long fromBank = Math.min(clan.bank, r.hire());
            String price = fromBank >= r.hire() ? r.hire() + " coins from the bank"
                    : r.hire() + " coins (bank " + fromBank + ", you " + (r.hire() - fromBank) + ")";
            d.action(r.hand(), "Hire a " + r.name(), price + ", then " + r.wage() + "/week from the bank. " + r.job(), "kingdom clan npc hire " + r.id());
        }
        for (String[] l : locked) d.locked(l[0], l[1], l[2]);
        if (ready.isEmpty() && locked.isEmpty()) {
            d.locked("minecraft:player_head", "Hire an NPC", "Build a Farm, Lumber Yard or Watchtower to hire your first worker");
        }
        d.line("Slots: " + slotsUsed(clan) + "/" + slots + ". Each tier adds one.");
    }

    // ------------------------------------------------------------ entities

    /** @param theme the theme of the building the NPC stands in (the Steward dresses for the Keep's theme) */
    private record Spot(String role, BlockPos pos, String theme) {}

    /** Where each clan NPC should stand right now, by key "clanId/role/index". */
    static Map<String, Spot> desired(Clan clan) {
        Map<String, Spot> out = new LinkedHashMap<>();
        if (!clan.hasHeart()) return out;
        Clan.PlacedModule keep = clan.firstOf("keep");
        if (keep != null) {
            BlockPos p = mark(keep, STEWARD);
            if (p != null) out.put(clan.id + "/" + STEWARD + "/0", new Spot(STEWARD, p, keep.theme));
        }
        Map<String, Integer> index = new HashMap<>();
        for (Clan.Hire h : clan.hires) {
            if (h.away() || !hasBuilding(clan, h.role)) continue;
            ClanNpcSettings.Role r = settings().roles().get(h.role);
            int i = index.merge(h.role, 1, Integer::sum) - 1;
            List<Clan.PlacedModule> homes = new ArrayList<>();
            for (Clan.PlacedModule m : clan.modules) if (m.module.equals(r.building())) homes.add(m);
            if (homes.isEmpty()) continue;
            Clan.PlacedModule home = homes.get(i % homes.size());
            BlockPos p = mark(home, "worker");
            if (p == null) continue;
            int[] o = OFFSETS[(i / homes.size()) % OFFSETS.length];
            out.put(clan.id + "/" + h.role + "/" + i, new Spot(h.role, p.offset(o[0], 0, o[1]), home.theme));
        }
        return out;
    }

    /** World position of an NPC mark in a module, or the module's middle if it has none. */
    @Nullable
    static BlockPos mark(Clan.PlacedModule m, String name) {
        ModuleDefinition def = Definitions.modules().get(m.module);
        if (def == null) return null;
        int[] at = def.level(m.level).npcs().get(name);
        if (at == null) at = def.level(m.level).npcs().get("worker");
        if (at == null) return KingdomStations.center(m);
        return ModuleBlocks.toWorld(def, m.origin, m.rot, at[0], at[1], at[2]);
    }

    /** Spawns, moves and removes a clan's NPC entities to match its hires. Only touches loaded spots. */
    public static void sync(MinecraftServer server, Clan clan) {
        sync(server, clan, false);
    }

    /** @param anyLoaded also spawn in loaded chunks that aren't ticking (the self test's far-away kingdom) */
    static void sync(MinecraftServer server, Clan clan, boolean anyLoaded) {
        if (ModuleBuilder.busy()) return;
        ServerLevel level = server.overworld();
        if (!level.dimension().location().toString().equals(clan.heartDim)) return;
        Map<String, Spot> want = desired(clan);
        String prefix = clan.id + "/";
        for (Iterator<Map.Entry<String, UUID>> it = SPAWNED.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, UUID> e = it.next();
            if (!e.getKey().startsWith(prefix) || want.containsKey(e.getKey())) continue;
            Entity ent = level.getEntity(e.getValue());
            if (ent != null) ent.discard();
            it.remove();
        }
        for (Map.Entry<String, Spot> w : want.entrySet()) {
            BlockPos p = w.getValue().pos();
            UUID id = SPAWNED.get(w.getKey());
            Entity ent = id == null ? null : level.getEntity(id);
            if (ent != null && ent.isAlive()) {
                if (ent.blockPosition().distSqr(p) > 2) ent.teleportTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
                // a rethemed Keep re-dresses its Steward
                ClanNpcSettings.Role role = settings().roles().get(w.getValue().role());
                if (role != null && ent instanceof NpcEntity npc) {
                    String skin = skin(w.getValue(), role);
                    if (!skin.equals(npc.skin())) npc.setSkin(skin);
                }
                continue;
            }
            if (anyLoaded ? !level.isLoaded(p) : !level.isPositionEntityTicking(p)) continue;
            NpcEntity npc = spawn(level, w.getKey(), w.getValue());
            if (npc != null) SPAWNED.put(w.getKey(), npc.getUUID());
        }
    }

    /** The Steward wears its Keep's theme (art: kingdoms/concept/30-hearts-stewards.png); the rest use clan_npcs.json. */
    static String skin(Spot spot, ClanNpcSettings.Role role) {
        if (STEWARD.equals(spot.role()) && spot.theme() != null && Definitions.themes().containsKey(spot.theme())) {
            return com.dominiontrademarketing.kingdomcore.KingdomCore.MODID + ":textures/entity/npc/steward_" + spot.theme() + ".png";
        }
        return role.skin();
    }

    @Nullable
    private static NpcEntity spawn(ServerLevel level, String key, Spot spot) {
        ClanNpcSettings.Role role = settings().roles().get(spot.role());
        if (role == null) return null;
        NpcEntity npc = ModEntities.NPC.get().create(level);
        if (npc == null) return null;
        npc.moveTo(spot.pos().getX() + 0.5, spot.pos().getY(), spot.pos().getZ() + 0.5, level.random.nextFloat() * 360f, 0);
        npc.setCustomName(Component.literal(role.name()).withStyle(ChatFormatting.AQUA));
        npc.setCustomNameVisible(true);
        npc.setSkin(skin(spot, role));
        var hand = BuiltInRegistries.ITEM.get(ResourceLocation.parse(role.hand()));
        npc.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(hand));
        for (EquipmentSlot slot : EquipmentSlot.values()) npc.setDropChance(slot, 0f);
        npc.setInvulnerable(true);
        npc.setSilent(true);
        npc.getPersistentData().putString(TAG, key);
        level.addFreshEntity(npc);
        return npc;
    }

    /** Keeps one entity per NPC: drops copies and NPCs no longer hired as they load. */
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getLevel() instanceof ServerLevel level)) return;
        String key = event.getEntity().getPersistentData().getString(TAG);
        if (key.isEmpty()) return;
        Clan clan = KingdomData.get(level.getServer()).clans().get(key.split("/")[0]);
        if (clan == null || !desired(clan).containsKey(key)) {
            event.setCanceled(true);
            return;
        }
        UUID have = SPAWNED.get(key);
        if (have != null && !have.equals(event.getEntity().getUUID())) {
            Entity other = level.getEntity(have);
            if (other != null && other.isAlive()) {
                event.setCanceled(true);
                return;
            }
        }
        SPAWNED.put(key, event.getEntity().getUUID());
    }

    /** How many clan NPC entities stand near a spot (for the self test). */
    static int entitiesNear(ServerLevel level, BlockPos pos, String clanId) {
        return level.getEntities((Entity) null, new net.minecraft.world.phys.AABB(pos).inflate(64),
                e -> e.getPersistentData().getString(TAG).startsWith(clanId + "/")).size();
    }

    /** The live NPC entities of one role in a clan (loaded ones only). */
    static List<Entity> entities(ServerLevel level, Clan clan, String roleId) {
        List<Entity> out = new ArrayList<>();
        String prefix = clan.id + "/" + roleId + "/";
        for (Map.Entry<String, UUID> e : SPAWNED.entrySet()) {
            if (!e.getKey().startsWith(prefix)) continue;
            Entity ent = level.getEntity(e.getValue());
            if (ent != null && ent.isAlive()) out.add(ent);
        }
        return out;
    }

    /** Removes every NPC entity of a clan (self test clean-up). */
    static void removeAll(MinecraftServer server, String clanId) {
        for (Iterator<Map.Entry<String, UUID>> it = SPAWNED.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, UUID> e = it.next();
            if (!e.getKey().startsWith(clanId + "/")) continue;
            Entity ent = server.overworld().getEntity(e.getValue());
            if (ent != null) ent.discard();
            it.remove();
        }
    }

    public static void reset() {
        SPAWNED.clear();
        BLESSED.clear();
    }
}
