package com.dominiontrademarketing.kingdomcore.npc;

import java.util.List;
import java.util.Locale;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.quest.QuestManager;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerType;
import net.neoforged.neoforge.event.entity.EntityStruckByLightningEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Town NPCs. To stay lean, an NPC is a vanilla villager that stands still, can't be hurt, and is tagged
 * with a role. Right-clicking it opens a chat dialogue instead of the trade screen.
 * Step 2 has one NPC: the Tavern Keeper (companion quests and your active companion).
 */
public final class NpcManager {
    public static final String ROLE_TAG = "kingdom_core_npc";

    public enum Role {
        TAVERN("Tavern Keeper", VillagerProfession.CLERIC);

        private final String title;
        private final VillagerProfession look;

        Role(String title, VillagerProfession look) {
            this.title = title;
            this.look = look;
        }

        public String id() { return name().toLowerCase(Locale.ROOT); }
        public String title() { return title; }

        @Nullable
        public static Role byId(String id) {
            for (Role r : values()) if (r.id().equals(id)) return r;
            return null;
        }
    }

    /** How close a player must be to an NPC for its chat buttons to work. */
    public static final double TALK_RANGE = 6.0;

    private NpcManager() {}

    @Nullable
    public static Role roleOf(Entity entity) {
        if (!entity.getPersistentData().contains(ROLE_TAG)) return null;
        return Role.byId(entity.getPersistentData().getString(ROLE_TAG));
    }

    public static boolean isNpc(Entity entity) {
        return roleOf(entity) != null;
    }

    public static Villager spawn(ServerLevel level, double x, double y, double z, float yaw, Role role) {
        Villager v = new Villager(EntityType.VILLAGER, level, VillagerType.PLAINS);
        v.moveTo(x, y, z, yaw, 0);
        v.setYHeadRot(yaw);
        v.setYBodyRot(yaw);
        v.setVillagerData(v.getVillagerData().setProfession(role.look).setLevel(5));
        v.setCustomName(Component.literal(role.title()).withStyle(ChatFormatting.GOLD));
        v.setCustomNameVisible(true);
        v.setNoAi(true);
        v.setInvulnerable(true);
        v.setPersistenceRequired();
        v.setSilent(true);
        v.getPersistentData().putString(ROLE_TAG, role.id());
        level.addFreshEntity(v);
        return v;
    }

    /** Removes the nearest NPC within 5 blocks. */
    public static boolean removeNearest(ServerPlayer player) {
        List<Entity> npcs = player.serverLevel().getEntities(player, player.getBoundingBox().inflate(5), NpcManager::isNpc);
        Entity nearest = null;
        for (Entity e : npcs) {
            if (nearest == null || e.distanceToSqr(player) < nearest.distanceToSqr(player)) nearest = e;
        }
        if (nearest == null) return false;
        nearest.discard();
        return true;
    }

    /** True if an NPC with this role is within talking range, so chat buttons can't be used from across the map. */
    public static boolean isNear(ServerPlayer player, Role role) {
        return !player.serverLevel().getEntities(player, player.getBoundingBox().inflate(TALK_RANGE),
                e -> roleOf(e) == role).isEmpty();
    }

    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        Role role = roleOf(event.getTarget());
        if (role == null) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)) return;
        switch (role) {
            case TAVERN -> QuestManager.talkToTavern(player);
        }
    }

    /** Stops lightning turning an NPC into a witch. */
    public static void onLightning(EntityStruckByLightningEvent event) {
        if (isNpc(event.getEntity())) event.setCanceled(true);
    }
}
