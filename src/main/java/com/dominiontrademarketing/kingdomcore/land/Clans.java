package com.dominiontrademarketing.kingdomcore.land;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.rules.Area;
import com.dominiontrademarketing.kingdomcore.rules.KingdomTiers;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.mojang.authlib.GameProfile;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/**
 * Clans and the Kingdom Heart (the minimum needed for land claims; modules, themes and NPCs come later).
 * A clan's land is only the square around its Heart. That is the only claimable land in the world.
 */
public final class Clans {
    /** Boss a clan member must have beaten before the Heart can be planted. */
    public static final String HEART_BOSS = "naga";
    /** Pending invites: invited player to clan id. */
    private static final Map<UUID, String> INVITES = new HashMap<>();

    private Clans() {}

    /** Clan id the player has a pending invite from, or null. */
    @javax.annotation.Nullable
    public static String pendingInvite(UUID player) {
        return INVITES.get(player);
    }

    public static Component info(ServerPlayer player) {
        KingdomData data = KingdomData.get(player.server);
        Clan clan = data.clanOf(player.getUUID());
        if (clan == null) {
            return Chat.info("You're not in a clan. Start one with /kingdom clan create <name>, or ask a King to invite you.");
        }
        MutableComponent msg = Component.literal("Clan " + clan.name + "\n").withStyle(ChatFormatting.GOLD);
        msg.append(Chat.info("King: " + nameOf(player.server, clan.king) + "\n"));
        List<String> names = new ArrayList<>();
        for (UUID m : clan.members) names.add(nameOf(player.server, m));
        msg.append(Chat.info("Members: " + String.join(", ", names) + "\n"));
        msg.append(Chat.info("Tier: " + KingdomTiers.name(clan.tier) + "\n"));
        Area land = clan.territory();
        if (land == null) {
            msg.append(Chat.info("Kingdom Heart: not planted. The King plants it with /kingdom clan heart (a member must have beaten the Naga)."));
        } else {
            BlockPos h = clan.heart;
            msg.append(Chat.info("Kingdom Heart: " + h.getX() + " " + h.getY() + " " + h.getZ() + "\n"));
            msg.append(Chat.info("Land: " + land.describe()));
        }
        return msg;
    }

    public static Component list(MinecraftServer server) {
        Map<String, Clan> clans = KingdomData.get(server).clans();
        if (clans.isEmpty()) return Chat.info("No clans yet.");
        MutableComponent msg = Component.literal("Clans\n").withStyle(ChatFormatting.GOLD);
        for (Clan c : clans.values()) {
            msg.append(Chat.info(c.name + " (" + c.members.size() + " members, " + KingdomTiers.name(c.tier)
                    + (c.hasHeart() ? ", Heart at " + c.heart.getX() + " " + c.heart.getZ() : ", no Heart yet") + ")\n"));
        }
        return msg;
    }

    public static Component create(ServerPlayer player, String name) {
        KingdomData data = KingdomData.get(player.server);
        if (data.clanOf(player.getUUID()) != null) return Chat.error("You're already in a clan. Leave it first.");
        if (!name.matches("[A-Za-z0-9_]{3,16}")) return Chat.error("Clan names are 3 to 16 letters, numbers or _.");
        String id = name.toLowerCase();
        if (data.clans().containsKey(id)) return Chat.error("There's already a clan called " + name + ".");
        data.clans().put(id, new Clan(id, name, player.getUUID()));
        data.setDirty();
        INVITES.remove(player.getUUID());
        KingdomCore.LOGGER.info("Clan {} created by {}", name, player.getGameProfile().getName());
        return Component.literal("Clan " + name + " founded. You are its King. ").withStyle(ChatFormatting.GREEN)
                .append(Chat.info("Invite friends with /kingdom clan invite <player>. Once a member has beaten the Naga, plant your Kingdom Heart with /kingdom clan heart."));
    }

    public static Component invite(ServerPlayer king, ServerPlayer target) {
        KingdomData data = KingdomData.get(king.server);
        Clan clan = data.clanOf(king.getUUID());
        if (clan == null || !clan.king.equals(king.getUUID())) return Chat.error("Only a clan's King can invite.");
        if (data.clanOf(target.getUUID()) != null) return Chat.error(target.getGameProfile().getName() + " is already in a clan.");
        INVITES.put(target.getUUID(), clan.id);
        target.sendSystemMessage(Chat.npc("Clan " + clan.name, king.getGameProfile().getName() + " invites you to join. ")
                .append(Chat.button("Join", "/kingdom clan join " + clan.id, "Join clan " + clan.name, ChatFormatting.GREEN)));
        return Chat.info("Invite sent to " + target.getGameProfile().getName() + ".");
    }

    public static Component join(ServerPlayer player, String clanId) {
        KingdomData data = KingdomData.get(player.server);
        if (data.clanOf(player.getUUID()) != null) return Chat.error("You're already in a clan. Leave it first.");
        String id = clanId.toLowerCase();
        Clan clan = data.clans().get(id);
        if (clan == null || !id.equals(INVITES.get(player.getUUID()))) return Chat.error("You need an invite from that clan's King.");
        INVITES.remove(player.getUUID());
        clan.members.add(player.getUUID());
        data.setDirty();
        tell(player.server, clan, Component.literal(player.getGameProfile().getName() + " joined clan " + clan.name + ".").withStyle(ChatFormatting.GREEN));
        return Component.empty();
    }

    public static Component leave(ServerPlayer player) {
        KingdomData data = KingdomData.get(player.server);
        Clan clan = data.clanOf(player.getUUID());
        if (clan == null) return Chat.error("You're not in a clan.");
        if (clan.king.equals(player.getUUID())) {
            if (clan.members.size() > 1) return Chat.error("A King can't leave while others are in the clan. Kick them first, or use /kingdom clan disband confirm.");
            return disband(player);
        }
        clan.members.remove(player.getUUID());
        data.setDirty();
        tell(player.server, clan, Chat.info(player.getGameProfile().getName() + " left the clan."));
        return Chat.info("You left clan " + clan.name + ".");
    }

    public static Component kick(ServerPlayer king, String name) {
        KingdomData data = KingdomData.get(king.server);
        Clan clan = data.clanOf(king.getUUID());
        if (clan == null || !clan.king.equals(king.getUUID())) return Chat.error("Only a clan's King can kick.");
        UUID target = null;
        for (UUID m : clan.members) {
            if (nameOf(king.server, m).equalsIgnoreCase(name)) target = m;
        }
        if (target == null) return Chat.error(name + " isn't in your clan.");
        if (target.equals(king.getUUID())) return Chat.error("You can't kick yourself.");
        clan.members.remove(target);
        data.setDirty();
        ServerPlayer online = king.server.getPlayerList().getPlayer(target);
        if (online != null) online.sendSystemMessage(Chat.error("You were removed from clan " + clan.name + "."));
        return Chat.info(name + " was removed from the clan.");
    }

    public static Component disband(ServerPlayer king) {
        KingdomData data = KingdomData.get(king.server);
        Clan clan = data.clanOf(king.getUUID());
        if (clan == null || !clan.king.equals(king.getUUID())) return Chat.error("Only a clan's King can disband it.");
        removeHeartBlock(king.server, clan);
        data.clans().remove(clan.id);
        data.setDirty();
        tell(king.server, clan, Chat.error("Clan " + clan.name + " was disbanded. Its land is wild again."));
        KingdomCore.LOGGER.info("Clan {} disbanded by {}", clan.name, king.getGameProfile().getName());
        return Component.empty();
    }

    /** Why this clan's Heart can't stand at x z (too near town, a gate or another kingdom), or null if it can. */
    @javax.annotation.Nullable
    public static String heartProblem(net.minecraft.server.MinecraftServer server, Clan clan, String dim, int x, int z) {
        KingdomData data = KingdomData.get(server);
        List<Area> others = new ArrayList<>();
        for (Clan c : data.clans().values()) {
            if (c != clan && c.fullTerritory() != null) others.add(c.fullTerritory());
        }
        Map<String, Area> zones = new java.util.LinkedHashMap<>();
        Land.protectedZones(server).forEach((k, v) -> zones.put(Land.zoneLabel(k), v));
        return KingdomTiers.plantProblem(dim, x, z, zones, others);
    }

    /** Plants the Kingdom Heart where the King stands. This is what claims the clan's land. */
    public static Component plantHeart(ServerPlayer king) {
        KingdomData data = KingdomData.get(king.server);
        Clan clan = data.clanOf(king.getUUID());
        if (clan == null) return Chat.error("You're not in a clan. Start one with /kingdom clan create <name>.");
        if (!clan.king.equals(king.getUUID())) return Chat.error("Only the King can plant the Kingdom Heart.");
        if (clan.hasHeart()) return Chat.error("Your Heart is already planted at " + clan.heart.getX() + " " + clan.heart.getY() + " " + clan.heart.getZ() + ".");
        if (!king.level().dimension().equals(Level.OVERWORLD)) return Chat.error("Kingdoms can only be founded in the overworld.");
        boolean beaten = clan.members.stream().anyMatch(m -> data.player(m).bossClears.contains(HEART_BOSS));
        if (!beaten) return Chat.error("A clan member must beat the Naga before the Kingdom Heart can be planted.");
        ServerLevel level = king.serverLevel();
        BlockPos pos = king.blockPosition();
        if (!level.getBlockState(pos).canBeReplaced()) return Chat.error("Stand on open ground to plant the Heart.");
        String problem = heartProblem(king.server, clan, level.dimension().location().toString(), pos.getX(), pos.getZ());
        if (problem != null) return Chat.error(problem);

        clan.heart = pos.immutable();
        clan.heartDim = level.dimension().location().toString();
        data.setDirty();
        level.setBlockAndUpdate(pos, com.dominiontrademarketing.kingdomcore.kingdom.HeartPedestal.state(com.dominiontrademarketing.kingdomcore.kingdom.HeartCrystals.theme(clan)));
        level.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 1.2, pos.getZ() + 0.5, 40, 0.4, 0.8, 0.4, 0.02);
        level.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1f, 1f);
        KingdomCore.LOGGER.info("Clan {} planted its Heart at {}", clan.name, pos);
        Area land = clan.territory();
        tell(king.server, clan, Component.literal("The Kingdom Heart of " + clan.name + " is planted! ").withStyle(ChatFormatting.GREEN)
                .append(Chat.info("Your land: " + land.describe() + ". Only clan members can build, break or open chests there.")));
        return Component.empty();
    }

    public static Component removeHeart(ServerPlayer king) {
        KingdomData data = KingdomData.get(king.server);
        Clan clan = data.clanOf(king.getUUID());
        if (clan == null || !clan.king.equals(king.getUUID())) return Chat.error("Only the King can move the Kingdom Heart.");
        if (!clan.hasHeart()) return Chat.error("Your Heart isn't planted.");
        removeHeartBlock(king.server, clan);
        clan.heart = null;
        clan.heartDim = "";
        data.setDirty();
        tell(king.server, clan, Chat.info("The Kingdom Heart was picked up. Your land is wild until it's planted again."));
        return Component.empty();
    }

    /** Admin: set a clan's tier (for testing land growth until tier upgrades exist). */
    public static Component setTier(MinecraftServer server, String clanId, int tier) {
        KingdomData data = KingdomData.get(server);
        Clan clan = data.clans().get(clanId.toLowerCase());
        if (clan == null) return Chat.error("No clan called " + clanId + ".");
        clan.tier = Math.max(0, Math.min(KingdomTiers.MAX_TIER, tier));
        data.setDirty();
        // the Keep grows to match right away, as on a real tier-up (not seconds later, mid-way through what comes next)
        if (!com.dominiontrademarketing.kingdomcore.kingdom.ModuleBuilder.busy())
            com.dominiontrademarketing.kingdomcore.kingdom.Kingdoms.growKeep(server, clan);
        Area land = clan.territory();
        return Chat.info(clan.name + " is now " + KingdomTiers.name(clan.tier) + (land == null ? "." : ". Land: " + land.describe()));
    }

    private static void removeHeartBlock(MinecraftServer server, Clan clan) {
        if (clan.heart == null || !clan.heartDim.equals(Level.OVERWORLD.location().toString())) return;
        ServerLevel level = server.overworld();
        if (com.dominiontrademarketing.kingdomcore.kingdom.HeartPedestal.isHeart(level.getBlockState(clan.heart))) level.setBlockAndUpdate(clan.heart, Blocks.AIR.defaultBlockState());
        com.dominiontrademarketing.kingdomcore.kingdom.HeartCrystals.remove(level, clan.heart);
    }

    private static void tell(MinecraftServer server, Clan clan, Component msg) {
        for (UUID m : clan.members) {
            ServerPlayer p = server.getPlayerList().getPlayer(m);
            if (p != null) p.sendSystemMessage(msg);
        }
    }

    public static String nameOf(MinecraftServer server, UUID id) {
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        if (p != null) return p.getGameProfile().getName();
        if (server.getProfileCache() != null) {
            Optional<GameProfile> prof = server.getProfileCache().get(id);
            if (prof.isPresent()) return prof.get().getName();
        }
        return id.toString().substring(0, 8);
    }

    public static void reset() {
        INVITES.clear();
    }
}
