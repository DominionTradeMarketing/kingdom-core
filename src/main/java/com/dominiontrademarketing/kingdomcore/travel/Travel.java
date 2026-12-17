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
        go(player, level, h.x(), h.y(), h.z(), h.yaw());
        return Component.literal("Home.").withStyle(ChatFormatting.GOLD);
    }

    /** Why the player can't travel right now, or null if they can. */
    private static Component blocked(ServerPlayer player) {
        if (DungeonManager.isInRun(player.getUUID()) || inDungeonWorld(player)) return Chat.error("You can't leave a dungeon that way. Win or fall!");
        if (player.getLastHurtByMob() != null && player.tickCount - player.getLastHurtByMobTimestamp() < COMBAT_SECONDS * 20) {
            return Chat.error("You're in a fight. Wait " + COMBAT_SECONDS + " seconds after the last hit.");
        }
        long now = System.currentTimeMillis();
        Long last = LAST_TRIP.get(player.getUUID());
        if (last != null && now - last < COOLDOWN_SECONDS * 1000L && !player.hasPermissions(2)) {
            return Chat.error("Travel is ready in " + ((COOLDOWN_SECONDS * 1000L - (now - last)) / 1000 + 1) + " s.");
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
