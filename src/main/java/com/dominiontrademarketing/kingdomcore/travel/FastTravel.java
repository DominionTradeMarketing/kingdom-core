package com.dominiontrademarketing.kingdomcore.travel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.kingdom.ClanNpcs;
import com.dominiontrademarketing.kingdomcore.kingdom.Kingdoms;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.dominiontrademarketing.kingdomcore.rules.TravelSettings;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Fast travel between places a player has unlocked: the town (always), boss gates (walk up to one once, or beat its
 * boss) and their clan's kingdom (once the Heart is planted). Opened with R (the Fast Travel map screen) or
 * /kingdom travel. A trip costs a few coins (town is free), needs a short stand-still warm-up, and has a cooldown.
 * Players can't fast travel out of a boss fight or while in combat.
 * <p>
 * Xaero's maps: "Teleport here" (right-click the world map) and waypoint teleports send "/tp @s x y z". Players
 * without operator rights can't run /tp, so that command is turned into a trip to the nearest unlocked point.
 */
public final class FastTravel {
    public static final String TOWN = "town";
    public static final String KINGDOM = "kingdom";
    public static final String GATE_PREFIX = "gate_";
    private static final ResourceKey<Level> DUNGEONS =
            ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("kingdom_core", "dungeons"));
    /** Moving more than this many blocks during the warm-up cancels the trip. */
    private static final double MOVE_LIMIT = 1.5;

    /** One place on the fast travel map. */
    public record Point(String id, String name, String kind, String icon, GlobalPos pos, boolean unlocked, String hint) {}

    private record Pending(String pointId, Vec3 start, long fireAt) {}

    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    private static final Map<UUID, Long> READY_AT = new HashMap<>();
    /** Where each player's last trip landed them (the CI boot check reads it; fake players don't really move). */
    private static final Map<UUID, GlobalPos> LAST_LANDING = new HashMap<>();

    private FastTravel() {}

    public static void register(IEventBus bus) {
        bus.addListener(FastTravel::onRegisterCommands);
        bus.addListener(FastTravel::onCommand);
        bus.addListener(FastTravel::onTick);
        bus.addListener(FastTravel::onLogout);
    }

    private static TravelSettings settings() {
        return Definitions.travel();
    }

    private static long now(MinecraftServer server) {
        return server.getTickCount();
    }

    // ------------------------------------------------------------ points

    /** Every travel point the player can see on the map, unlocked or not. Town first, then kingdom, then gates. */
    public static List<Point> points(ServerPlayer player) {
        MinecraftServer server = player.server;
        KingdomData data = KingdomData.get(server);
        PlayerRecord r = data.player(player.getUUID());
        List<Point> out = new ArrayList<>();
        ServerLevel overworld = server.overworld();
        out.add(new Point(TOWN, "Town", "town", "minecraft:bell", GlobalPos.of(Level.OVERWORLD, overworld.getSharedSpawnPos()), true, "Always open"));
        Clan clan = data.clanOf(player.getUUID());
        if (clan != null && clan.heart != null && !clan.heartDim.isEmpty()) {
            ResourceKey<Level> dim = ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, ResourceLocation.parse(clan.heartDim));
            out.add(new Point(KINGDOM, clan.name + " (your kingdom)", "kingdom", "minecraft:white_banner", GlobalPos.of(dim, clan.heart), true, "Your clan's Heart"));
        }
        for (Map.Entry<String, GlobalPos> e : orderedGates(server).entrySet()) {
            if (!gateRevealed(r, e.getKey())) continue;
            String id = GATE_PREFIX + e.getKey();
            boolean unlocked = r.travelSpots.contains(id) || r.bossClears.contains(e.getKey());
            String icon = "minecraft:lodestone";
            var b = Definitions.bestiary().values().stream().filter(x -> x.dungeon().equals(e.getKey())).findFirst();
            if (b.isPresent() && !b.get().icon().isEmpty()) icon = b.get().icon();
            out.add(new Point(id, Kingdoms.bossName(e.getKey()) + " Gate", "gate", icon, e.getValue(), unlocked,
                    unlocked ? (r.bossClears.contains(e.getKey()) ? "Boss beaten" : "Discovered") : "Walk to this gate once to unlock it"));
        }
        // watchtowers the player has surveyed (wild/Watchtowers)
        for (var t : com.dominiontrademarketing.kingdomcore.wild.Watchtowers.towers(server)) {
            BlockPos door = com.dominiontrademarketing.kingdomcore.wild.Watchtowers.door(server, t);
            if (door == null || !r.travelSpots.contains(t.travelId())) continue;
            out.add(new Point(t.travelId(), t.name(), "tower", "minecraft:bell", GlobalPos.of(Level.OVERWORLD, door), true, "Surveyed"));
        }
        return out;
    }

    /**
     * True once a boss gate shows on the player's maps: when the boss before it in the chain is beaten (the Naga's
     * gate from the start), or the player already found or beat it. Person 2026-12-17: "The boss location should
     * be unlocked from beating the previous boss".
     */
    public static boolean gateRevealed(PlayerRecord r, String dungeon) {
        if (r.bossClears.contains(dungeon) || r.travelSpots.contains(GATE_PREFIX + dungeon)) return true;
        var def = Definitions.dungeons().get(dungeon);
        return def == null || com.dominiontrademarketing.kingdomcore.rules.Progression.clearCounts(def.requires(), r.bossClears);
    }

    /** Built gates in the overworld, in dungeon order (Naga first). */
    public static Map<String, GlobalPos> orderedGates(MinecraftServer server) {
        Map<String, GlobalPos> gates = KingdomData.get(server).gates();
        Map<String, GlobalPos> out = new LinkedHashMap<>();
        for (String id : Definitions.dungeons().keySet()) {
            GlobalPos g = gates.get(id);
            if (g != null && g.dimension().equals(Level.OVERWORLD)) out.put(id, g);
        }
        gates.forEach((id, g) -> {
            if (g.dimension().equals(Level.OVERWORLD)) out.putIfAbsent(id, g);
        });
        return out;
    }

    @Nullable
    static Point point(ServerPlayer player, String id) {
        for (Point p : points(player)) if (p.id().equals(id)) return p;
        return null;
    }

    private static double distance(ServerPlayer player, Point p) {
        if (!player.level().dimension().equals(p.pos().dimension())) return -1;
        BlockPos b = p.pos().pos();
        double dx = player.getX() - (b.getX() + 0.5), dz = player.getZ() - (b.getZ() + 0.5);
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Coins for this player to travel to {@code p} from where they stand (from another dimension: the base cost). */
    public static int cost(ServerPlayer player, Point p) {
        return settings().cost(Math.max(0, distance(player, p)), p.id().equals(TOWN));
    }

    // ------------------------------------------------------------ the map screen

    /** Opens the Fast Travel map on the player's screen. */
    public static void open(ServerPlayer player) {
        KingdomPayloads.send(player, new KingdomPayloads.OpenScreen("travel", screenJson(player).toString()));
    }

    public static JsonObject screenJson(ServerPlayer player) {
        JsonObject o = new JsonObject();
        o.addProperty("title", "Fast Travel");
        JsonArray here = new JsonArray();
        here.add(player.getBlockX());
        here.add(player.getBlockZ());
        o.add("here", here);
        o.addProperty("overworld", player.level().dimension().equals(Level.OVERWORLD));
        o.addProperty("coins", com.dominiontrademarketing.kingdomcore.economy.Coins.balance(player.server, player.getUUID()));
        String blocked = blockedReason(player);
        if (blocked != null) o.addProperty("blocked", blocked);
        JsonArray arr = new JsonArray();
        for (Point p : points(player)) {
            JsonObject j = new JsonObject();
            j.addProperty("id", p.id());
            j.addProperty("name", p.name());
            j.addProperty("kind", p.kind());
            j.addProperty("icon", p.icon());
            j.addProperty("x", p.pos().pos().getX());
            j.addProperty("z", p.pos().pos().getZ());
            j.addProperty("unlocked", p.unlocked());
            j.addProperty("hint", p.hint());
            j.addProperty("cost", cost(player, p));
            double d = distance(player, p);
            j.addProperty("distance", d < 0 ? -1 : (int) Math.round(d));
            j.addProperty("here", d >= 0 && d < settings().minDistance());
            arr.add(j);
        }
        o.add("points", arr);
        return o;
    }

    // ------------------------------------------------------------ travelling

    /** Why the player can't start a trip right now (any destination), or null. */
    @Nullable
    static String blockedReason(ServerPlayer player) {
        if (player.level().dimension().equals(DUNGEONS) || DungeonManager.isInRun(player.getUUID())) return "You can't fast travel out of a boss fight.";
        if (DungeonManager.inCombat(player)) return "You can't fast travel in combat. Wait a few seconds.";
        long left = READY_AT.getOrDefault(player.getUUID(), 0L) - now(player.server);
        if (left > 0) return "Fast travel is ready again in " + Math.max(1, (left + 19) / 20) + "s.";
        return null;
    }

    /** Starts a trip to point {@code id}: checks everything, then the warm-up runs (or it goes at once with no warm-up). */
    public static Component travel(ServerPlayer player, String id) {
        Point p = point(player, id);
        if (p == null) return Chat.error("There's no travel point called \"" + id + "\". Press R to see the map.");
        if (!p.unlocked()) return Chat.error(p.name() + " isn't unlocked yet. " + p.hint() + ".");
        String blocked = blockedReason(player);
        if (blocked != null) return Chat.error(blocked);
        double d = distance(player, p);
        if (d >= 0 && d < settings().minDistance()) return Chat.error("You're already at " + p.name() + ".");
        int cost = cost(player, p);
        long coins = com.dominiontrademarketing.kingdomcore.economy.Coins.balance(player.server, player.getUUID());
        if (coins < cost) return Chat.error("Travelling to " + p.name() + " costs " + cost + " coins. You have " + coins + ".");
        if (player.isPassenger()) player.stopRiding();
        int warm = settings().warmupSeconds();
        if (warm <= 0) return arrive(player, p, cost);
        PENDING.put(player.getUUID(), new Pending(p.id(), player.position(), now(player.server) + warm * 20L));
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.6f, 1.6f);
        return Component.literal("Travelling to " + p.name() + " in " + warm + "s" + (cost > 0 ? " (" + cost + " coins)" : "")
                + ". Don't move.").withStyle(ChatFormatting.AQUA);
    }

    /** Cancels a trip that is warming up. */
    public static Component cancel(ServerPlayer player) {
        return PENDING.remove(player.getUUID()) != null ? Chat.info("Trip cancelled.") : Chat.info("You aren't travelling.");
    }

    /** True while the player's trip is warming up. */
    public static boolean isWarmingUp(ServerPlayer player) {
        return PENDING.containsKey(player.getUUID());
    }

    /** Finishes a warming-up trip right away (CI boot check only; fake players don't tick). */
    public static Component finishNow(ServerPlayer player) {
        Pending pending = PENDING.remove(player.getUUID());
        if (pending == null) return Chat.error("Not travelling.");
        Point p = point(player, pending.pointId());
        if (p == null) return Chat.error("That place is gone.");
        return arrive(player, p, cost(player, p));
    }

    /** Where the player's last trip landed, or null. */
    @Nullable
    public static GlobalPos lastLanding(ServerPlayer player) {
        return LAST_LANDING.get(player.getUUID());
    }

    /** Lets the player travel again at once (CI boot check and admins). */
    public static void resetCooldown(ServerPlayer player) {
        READY_AT.remove(player.getUUID());
    }

    /** Charges, moves the player and starts the cooldown. Checks coins again (they could have spent them during the warm-up). */
    private static Component arrive(ServerPlayer player, Point p, int cost) {
        MinecraftServer server = player.server;
        ServerLevel level = server.getLevel(p.pos().dimension());
        if (level == null) return Chat.error(p.name() + " can't be reached right now.");
        if (cost > 0 && !Coins.spend(player, cost)) return Chat.error("You need " + cost + " coins to travel to " + p.name() + ".");
        BlockPos at = landing(server, level, p);
        ServerLevel from = player.serverLevel();
        from.sendParticles(ParticleTypes.PORTAL, player.getX(), player.getY() + 1, player.getZ(), 40, 0.4, 0.8, 0.4, 0.2);
        from.playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8f, 1.0f);
        player.teleportTo(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, player.getYRot(), player.getXRot());
        player.fallDistance = 0;
        level.sendParticles(ParticleTypes.PORTAL, player.getX(), player.getY() + 1, player.getZ(), 40, 0.4, 0.8, 0.4, 0.2);
        level.playSound(null, at, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8f, 1.2f);
        READY_AT.put(player.getUUID(), now(server) + settings().cooldownSeconds() * 20L);
        LAST_LANDING.put(player.getUUID(), GlobalPos.of(level.dimension(), at));
        ClientSync.sync(player, true);
        return Component.literal("You arrive at " + p.name() + "." + (cost > 0 ? " (-" + cost + " coins)" : "")).withStyle(ChatFormatting.AQUA);
    }

    /** Where a trip to {@code p} puts you: by the town gate, 12 blocks from a boss gate toward town, or beside your Heart. */
    static BlockPos landing(MinecraftServer server, ServerLevel level, Point p) {
        BlockPos target = p.pos().pos();
        // Heights read from a chunk that isn't loaded come back as the bottom of the world, so load (or generate)
        // the chunks around the destination first. 3x3 chunks covers the 12-block gate offset and the Heart search.
        int cx = target.getX() >> 4, cz = target.getZ() >> 4;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) level.getChunk(cx + dx, cz + dz);
        }
        return switch (p.kind()) {
            case "town" -> level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, target);
            case "gate" -> ClanNpcs.besideGate(server, level, target);
            default -> safeNear(level, target);
        };
    }

    /** Open ground near {@code center} (within 10 blocks, not on a roof far above it), or the top block there. */
    static BlockPos safeNear(ServerLevel level, BlockPos center) {
        for (int r = 3; r <= 10; r += 2) {
            for (int i = 0; i < 8; i++) {
                double a = Math.PI * 2 * i / 8;
                int x = center.getX() + (int) Math.round(Math.cos(a) * r);
                int z = center.getZ() + (int) Math.round(Math.sin(a) * r);
                BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, new BlockPos(x, 0, z));
                if (Math.abs(top.getY() - center.getY()) > 6) continue;
                BlockState below = level.getBlockState(top.below());
                if (!below.getFluidState().isEmpty() || !below.isSolid()) continue;
                if (!level.getBlockState(top).isAir() || !level.getBlockState(top.above()).isAir()) continue;
                return top;
            }
        }
        return level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center);
    }

    // ------------------------------------------------------------ Xaero's maps

    /**
     * "Teleport here" from Xaero's map (or a waypoint teleport): starts a trip to the nearest unlocked point within
     * map_click_radius of the clicked spot, or explains why not.
     */
    public static Component fromMap(ServerPlayer player, double x, double z) {
        Point best = null;
        double bestD = Double.MAX_VALUE;
        for (Point p : points(player)) {
            if (!p.unlocked() || !p.pos().dimension().equals(Level.OVERWORLD)) continue;
            double dx = p.pos().pos().getX() + 0.5 - x, dz = p.pos().pos().getZ() + 0.5 - z;
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        if (best == null || bestD > settings().mapClickRadius()) {
            return Chat.error("There's no fast travel point there. Pick a spot near the town, a gate you've found, or your kingdom (press Alt+M for the list).");
        }
        return travel(player, best.id());
    }

    /** Turns a non-operator's "/tp x y z" (what Xaero's map sends) into fast travel. Operators keep the real /tp. */
    private static void onCommand(CommandEvent event) {
        CommandSourceStack source = event.getParseResults().getContext().getSource();
        if (!(source.getEntity() instanceof ServerPlayer player) || source.hasPermission(2)) return;
        String cmd = event.getParseResults().getReader().getString();
        TravelSettings.MapClick click = TravelSettings.parseTeleport(cmd, player.getX(), player.getZ());
        if (click == null) return;
        event.setCanceled(true);
        player.sendSystemMessage(fromMap(player, click.x(), click.z()));
    }

    // ------------------------------------------------------------ ticking

    private static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        long now = now(server);
        if (!PENDING.isEmpty()) {
            for (var it = PENDING.entrySet().iterator(); it.hasNext();) {
                var e = it.next();
                ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
                if (player == null) {
                    it.remove();
                    continue;
                }
                Pending pending = e.getValue();
                if (player.position().distanceTo(pending.start()) > MOVE_LIMIT || DungeonManager.inCombat(player) || !player.isAlive()) {
                    it.remove();
                    player.sendSystemMessage(Chat.error("Trip cancelled: you moved or were attacked."));
                    continue;
                }
                long left = pending.fireAt() - now;
                if (left > 0) {
                    if (left % 20 == 0) player.displayClientMessage(Component.literal("Travelling in " + left / 20 + "...").withStyle(ChatFormatting.AQUA), true);
                    if (now % 4 == 0) player.serverLevel().sendParticles(ParticleTypes.PORTAL, player.getX(), player.getY() + 1, player.getZ(), 6, 0.4, 0.8, 0.4, 0.4);
                    continue;
                }
                it.remove();
                Point p = point(player, pending.pointId());
                player.sendSystemMessage(p == null ? Chat.error("That place is gone.") : arrive(player, p, cost(player, p)));
            }
        }
        if (server.getTickCount() % 20 == 0) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) discover(player);
        }
    }

    /** Unlocks every boss gate the player is standing near. Returns how many were new. */
    public static int discover(ServerPlayer player) {
        if (!player.level().dimension().equals(Level.OVERWORLD) || player.isSpectator()) return 0;
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        int radius = settings().discoverRadius();
        int found = 0;
        for (Map.Entry<String, GlobalPos> e : orderedGates(player.server).entrySet()) {
            String id = GATE_PREFIX + e.getKey();
            if (r.travelSpots.contains(id)) continue;
            BlockPos g = e.getValue().pos();
            double dx = player.getX() - g.getX(), dz = player.getZ() - g.getZ();
            if (dx * dx + dz * dz > (double) radius * radius) continue;
            r.travelSpots.add(id);
            KingdomData.get(player.server).setDirty();
            found++;
            com.dominiontrademarketing.kingdomcore.level.Levels.onGateFound(player, Kingdoms.bossName(e.getKey()) + " Gate");
            player.sendSystemMessage(Component.literal("Fast travel unlocked: " + Kingdoms.bossName(e.getKey()) + " Gate. ")
                    .withStyle(ChatFormatting.AQUA)
                    .append(Chat.button("Open map", "/kingdom travel", "Open the Fast Travel map (Alt+M)", ChatFormatting.GOLD)));
            // no chat waypoint line any more: the gate is already on Xaero's maps by name (client/map/XaeroLandmarks)
        }
        return found;
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING.remove(event.getEntity().getUUID());
        LAST_LANDING.remove(event.getEntity().getUUID());
    }

    public static void reset() {
        PENDING.clear();
        READY_AT.clear();
        LAST_LANDING.clear();
    }

    // ------------------------------------------------------------ /kingdom travel

    private static final SuggestionProvider<CommandSourceStack> POINTS = (c, b) -> {
        ServerPlayer p = c.getSource().getPlayer();
        return SharedSuggestionProvider.suggest(p == null ? List.of() : points(p).stream().filter(Point::unlocked).map(Point::id).toList(), b);
    };

    private static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("kingdom")
                .then(Commands.literal("travel")
                        .executes(c -> reply(c, p -> {
                            open(p);
                            return Component.empty();
                        }))
                        .then(Commands.literal("cancel").executes(c -> reply(c, FastTravel::cancel)))
                        .then(Commands.literal("resetcooldown").requires(src -> src.hasPermission(2)).executes(c -> reply(c, p -> {
                            resetCooldown(p);
                            return Chat.info("Fast travel cooldown cleared.");
                        })))
                        .then(Commands.literal("to").then(Commands.argument("point", StringArgumentType.word()).suggests(POINTS)
                                .executes(c -> reply(c, p -> travel(p, StringArgumentType.getString(c, "point"))))))));
    }

    private static int reply(CommandContext<CommandSourceStack> c, java.util.function.Function<ServerPlayer, Component> action) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        Component msg = action.apply(player);
        if (msg != null && !msg.getString().isEmpty()) c.getSource().sendSuccess(() -> msg, false);
        return 1;
    }
}
