package com.dominiontrademarketing.kingdomcore.travel;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.core.particles.ParticleTypes;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * /hub (the town's spawn gate), /sethome and /home, for every player. Not in a dungeon, not right after
 * taking damage from a mob, and one trip a minute, so they can't be used to run from a fight.
 */
public final class Travel {
    /** Seconds between trips. Draft. */
    public static final int COOLDOWN_SECONDS = 60;
    /** Seconds after a mob hit before travel works. Draft. */
    public static final int COMBAT_SECONDS = 10;

    private static final Map<UUID, Long> LAST_TRIP = new ConcurrentHashMap<>();

    private Travel() {}

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("hub").executes(c -> reply(c, Travel::hub)));
        d.register(Commands.literal("spawn").executes(c -> reply(c, Travel::hub)));
        d.register(Commands.literal("sethome").executes(c -> reply(c, Travel::setHome)));
        d.register(Commands.literal("home").executes(c -> reply(c, Travel::home)));
        NPC_COMMANDS.forEach((cmd, role) -> d.register(Commands.literal(cmd).executes(c -> reply(c, p -> toNpc(p, role)))));
    }

    /** Short commands that take a player to a town NPC (free, no cooldown; not in a fight or a dungeon). */
    public static final Map<String, com.dominiontrademarketing.kingdomcore.npc.NpcManager.Role> NPC_COMMANDS = new java.util.LinkedHashMap<>();
    static {
        NPC_COMMANDS.put("quest", com.dominiontrademarketing.kingdomcore.npc.NpcManager.Role.TAVERN);
        NPC_COMMANDS.put("tavern", com.dominiontrademarketing.kingdomcore.npc.NpcManager.Role.TAVERN);
        NPC_COMMANDS.put("bounty", com.dominiontrademarketing.kingdomcore.npc.NpcManager.Role.QUEST_BOARD);
        NPC_COMMANDS.put("classmaster", com.dominiontrademarketing.kingdomcore.npc.NpcManager.Role.CLASS_MASTER);
        NPC_COMMANDS.put("blacksmith", com.dominiontrademarketing.kingdomcore.npc.NpcManager.Role.BLACKSMITH);
        NPC_COMMANDS.put("market", com.dominiontrademarketing.kingdomcore.npc.NpcManager.Role.MARKET_TRADER);
        NPC_COMMANDS.put("alchemist", com.dominiontrademarketing.kingdomcore.npc.NpcManager.Role.ALCHEMIST);
        NPC_COMMANDS.put("king", com.dominiontrademarketing.kingdomcore.npc.NpcManager.Role.KING);
        NPC_COMMANDS.put("registrar", com.dominiontrademarketing.kingdomcore.npc.NpcManager.Role.CLAN_REGISTRAR);
        NPC_COMMANDS.put("scout", com.dominiontrademarketing.kingdomcore.npc.NpcManager.Role.DUNGEON_SCOUT);
        NPC_COMMANDS.put("stable", com.dominiontrademarketing.kingdomcore.npc.NpcManager.Role.STABLEMASTER);
        NPC_COMMANDS.put("jeweler", com.dominiontrademarketing.kingdomcore.npc.NpcManager.Role.JEWELER);
        NPC_COMMANDS.put("bank", com.dominiontrademarketing.kingdomcore.npc.NpcManager.Role.BANKER);
    }

    /** Puts the player on a free spot a few blocks in front of the NPC, facing it. */
    public static Component toNpc(ServerPlayer player, com.dominiontrademarketing.kingdomcore.npc.NpcManager.Role role) {
        net.minecraft.core.GlobalPos at = KingdomData.get(player.server).npcs().get(role.id());
        if (at == null) return Chat.error("The " + role.title() + " isn't in town yet.");
        Component held = heldBack(player);
        if (held != null) return held;
        ServerLevel level = player.server.getLevel(at.dimension());
        if (level == null) return Chat.error("The " + role.title() + "'s world isn't loaded.");
        DungeonManager.leaveAfterWin(player);
        BlockPos npc = at.pos();
        BlockPos spot = standSpot(level, npc);
        double x = spot.getX() + 0.5, z = spot.getZ() + 0.5;
        float yaw = (float) Math.toDegrees(Math.atan2(-(npc.getX() + 0.5 - x), npc.getZ() + 0.5 - z));
        Long last = LAST_TRIP.get(player.getUUID());
        go(player, level, x, spot.getY(), z, yaw);
        // NPC trips are free: they don't use up the /hub /home cooldown.
        if (last == null) LAST_TRIP.remove(player.getUUID());
        else LAST_TRIP.put(player.getUUID(), last);
        return Component.literal(role.title() + ". Right-click them to talk.").withStyle(ChatFormatting.GOLD);
    }

    /** A spot 2-3 blocks from {@code npc} with solid ground and room to stand, or the NPC's own spot. */
    static BlockPos standSpot(ServerLevel level, BlockPos npc) {
        int[][] dirs = {{0, 1}, {1, 0}, {0, -1}, {-1, 0}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};
        for (int dist = 3; dist >= 2; dist--) {
            for (int[] d : dirs) {
                for (int dy = 0; dy >= -1; dy--) {
                    BlockPos feet = npc.offset(d[0] * dist, dy, d[1] * dist);
                    if (canStand(level, feet)) return feet;
                }
                BlockPos up = npc.offset(d[0] * dist, 1, d[1] * dist);
                if (canStand(level, up)) return up;
            }
        }
        return npc;
    }

    private static boolean canStand(ServerLevel level, BlockPos feet) {
        return level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), net.minecraft.core.Direction.UP)
                && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()
                && level.getFluidState(feet).isEmpty();
    }

    private static int reply(CommandContext<CommandSourceStack> c, java.util.function.Function<ServerPlayer, Component> action) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        c.getSource().sendSuccess(() -> action.apply(player), false);
        return 1;
    }

    public static Component hub(ServerPlayer player) {
        Component no = blocked(player);
        if (no != null) return no;
        ServerLevel overworld = player.server.overworld();
        BlockPos spawn = overworld.getSharedSpawnPos();
        DungeonManager.leaveAfterWin(player);
        go(player, overworld, spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, 180f);
        return Component.literal("Welcome back to town.").withStyle(ChatFormatting.GOLD);
    }

    public static Component setHome(ServerPlayer player) {
        if (DungeonManager.isInRun(player.getUUID()) || inDungeonWorld(player)) return Chat.error("You can't set your home in a dungeon.");
        KingdomData data = KingdomData.get(player.server);
        data.player(player.getUUID()).home = new PlayerRecord.ReturnPoint(player.level().dimension().location().toString(),
                player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
        data.setDirty();
        return Component.literal("Home set here. Use /home to come back.").withStyle(ChatFormatting.GREEN);
    }

    public static Component home(ServerPlayer player) {
        PlayerRecord.ReturnPoint h = KingdomData.get(player.server).player(player.getUUID()).home;
        if (h == null) return Chat.error("You have no home yet. Stand where you want it and use /sethome.");
        Component no = blocked(player);
        if (no != null) return no;
        ResourceLocation dim = ResourceLocation.tryParse(h.dimension());
        ServerLevel level = dim == null ? null : player.server.getLevel(ResourceKey.create(Registries.DIMENSION, dim));
        if (level == null) return Chat.error("Your home's world is gone. Set a new one with /sethome.");
        DungeonManager.leaveAfterWin(player);
        go(player, level, h.x(), h.y(), h.z(), h.yaw());
        return Component.literal("Home.").withStyle(ChatFormatting.GOLD);
    }

    /** Why the player can't travel right now, or null if they can. */
    private static Component blocked(ServerPlayer player) {
        Component held = heldBack(player);
        if (held != null) return held;
        long now = System.currentTimeMillis();
        Long last = LAST_TRIP.get(player.getUUID());
        if (last != null && now - last < COOLDOWN_SECONDS * 1000L && !player.hasPermissions(2)) {
            return Chat.error("Travel is ready in " + ((COOLDOWN_SECONDS * 1000L - (now - last)) / 1000 + 1) + " s.");
        }
        return null;
    }

    /**
     * Why a dungeon or a fight holds the player where they are, or null. Once the boss is down (the loot window) the
     * dungeon is free to leave, right away: the fight is won, so the last hit doesn't count as combat.
     */
    private static Component heldBack(ServerPlayer player) {
        if (DungeonManager.wonAndWaiting(player.getUUID())) return null;
        if (DungeonManager.isInRun(player.getUUID()) || inDungeonWorld(player)) return Chat.error("You can't leave a dungeon that way. Win or fall!");
        if (player.getLastHurtByMob() != null && player.tickCount - player.getLastHurtByMobTimestamp() < COMBAT_SECONDS * 20) {
            return Chat.error("You're in a fight. Wait " + COMBAT_SECONDS + " seconds after the last hit.");
        }
        return null;
    }

    private static boolean inDungeonWorld(ServerPlayer player) {
        return player.level().dimension().location().getPath().equals("dungeons")
                && player.level().dimension().location().getNamespace().equals("kingdom_core");
    }

    private static void go(ServerPlayer player, ServerLevel level, double x, double y, double z, float yaw) {
        LAST_TRIP.put(player.getUUID(), System.currentTimeMillis());
        ((ServerLevel) player.level()).sendParticles(ParticleTypes.PORTAL, player.getX(), player.getY() + 1, player.getZ(), 40, 0.4, 0.8, 0.4, 0.2);
        player.teleportTo(level, x, y, z, yaw, 0f);
        level.sendParticles(ParticleTypes.PORTAL, x, y + 1, z, 40, 0.4, 0.8, 0.4, 0.2);
        level.playSound(null, x, y, z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.7f, 1.2f);
    }
}
