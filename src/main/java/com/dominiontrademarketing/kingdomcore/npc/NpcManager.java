package com.dominiontrademarketing.kingdomcore.npc;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.quest.QuestManager;
import com.dominiontrademarketing.kingdomcore.registry.ModEntities;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;

import net.minecraft.ChatFormatting;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityStruckByLightningEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Town NPCs: a still, unkillable figure with a player-style look and an outfit for its job.
 * Right-clicking it opens its screen. NPCs placed as villagers before this change are
 * swapped for the new look automatically when their chunk loads.
 */
public final class NpcManager {
    public static final String ROLE_TAG = "kingdom_core_npc";

    public enum Role {
        TAVERN("Tavern Keeper", "Main story and boss quests",
                "kingdom_core:textures/entity/npc/tavern.png", 0x6B4226, Items.HONEY_BOTTLE, Items.LEATHER_BOOTS),
        CLASS_MASTER("Class Master", "Classes and skills",
                "kingdom_core:textures/entity/npc/class_master.png", 0x7A1F1F, Items.IRON_SWORD, Items.IRON_BOOTS),
        QUEST_BOARD("Bounty Master", "Bounties: farm coins and XP",
                "minecraft:textures/entity/player/wide/kai.png", 0x2F3B2A, Items.WRITABLE_BOOK, Items.CHAINMAIL_BOOTS),
        MARKET_TRADER("Market Trader", "Gear, potions and supplies for coins",
                "minecraft:textures/entity/player/wide/alex.png", 0x8A6D1E, Items.EMERALD, Items.LEATHER_BOOTS),
        KING("The King", "Royal bounties for beaten bosses",
                "kingdom_core:textures/entity/npc/king.png", 0x4A1A5B, Items.STICK, Items.GOLDEN_BOOTS),
        CLAN_REGISTRAR("Clan Registrar", "Parties and clan kingdoms",
                "kingdom_core:textures/entity/npc/clan_registrar.png", 0x2A4A7A, Items.WRITABLE_BOOK, Items.LEATHER_BOOTS),
        DUNGEON_SCOUT("Dungeon Scout", "Boss gates and the bestiary",
                "kingdom_core:textures/entity/npc/dungeon_scout.png", 0x3B5323, Items.SPYGLASS, Items.CHAINMAIL_BOOTS),
        BLACKSMITH("Blacksmith", "Gear for your class: buy and forge",
                "kingdom_core:textures/entity/npc/blacksmith.png", 0x3A3A3A, Items.MACE, Items.IRON_BOOTS),
        ALCHEMIST("Alchemist", "Potions and cures",
                "kingdom_core:textures/entity/npc/alchemist.png", 0x4B2D6B, Items.POTION, Items.LEATHER_BOOTS),
        GATE_GUARD("Gate Guard", "Directions around town",
                "minecraft:textures/entity/player/wide/steve.png", 0x7A1F1F, Items.CROSSBOW, Items.IRON_BOOTS),
        STABLEMASTER("Stablemaster", "Mounts, coats and care",
                "kingdom_core:textures/entity/npc/stablemaster.png", 0x5A3A22, Items.SADDLE, Items.LEATHER_BOOTS),
        JEWELER("Jeweler", "Buys ores and gems, cuts gems",
                "kingdom_core:textures/entity/npc/jeweler.png", 0x2A3A6A, Items.AMETHYST_SHARD, Items.LEATHER_BOOTS),
        BANKER("Banker", "Keeps your coins safe, pays interest",
                "kingdom_core:textures/entity/npc/banker.png", 0x1E3A2A, Items.GOLD_INGOT, Items.LEATHER_BOOTS);

        private final String title;
        private final String job;
        private final String skin;
        private final int apronColor;
        private final Item hand;
        private final Item feet;

        Role(String title, String job, String skin, int apronColor, Item hand, Item feet) {
            this.title = title;
            this.job = job;
            this.skin = skin;
            this.apronColor = apronColor;
            this.hand = hand;
            this.feet = feet;
        }

        public String id() { return name().toLowerCase(Locale.ROOT); }
        public String title() { return title; }
        public String job() { return job; }
        /** Item id shown as this NPC's icon in menus (what they hold). */
        public String icon() { return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(hand).toString(); }

        /** Hat for roles that wear one (the King's crown, the guard's helmet). */
        @Nullable
        public Item head() {
            return switch (this) {
                case KING -> Items.GOLDEN_HELMET;
                case GATE_GUARD -> Items.IRON_HELMET;
                default -> null;
            };
        }

        @Nullable
        public static Role byId(String id) {
            for (Role r : values()) if (r.id().equals(id)) return r;
            return null;
        }
    }

    /** How close a player must be to an NPC for its chat buttons to work. */
    public static final double TALK_RANGE = 6.0;

    /** Old villager NPCs waiting to be swapped for the new look (can't add entities during the join event). */
    private static final List<Villager> TO_UPGRADE = new ArrayList<>();

    private NpcManager() {}

    @Nullable
    public static Role roleOf(Entity entity) {
        if (!entity.getPersistentData().contains(ROLE_TAG)) return null;
        return Role.byId(entity.getPersistentData().getString(ROLE_TAG));
    }

    public static boolean isNpc(Entity entity) {
        return roleOf(entity) != null;
    }

    public static NpcEntity spawn(ServerLevel level, double x, double y, double z, float yaw, Role role) {
        NpcEntity npc = ModEntities.NPC.get().create(level);
        npc.moveTo(x, y, z, yaw, 0);
        npc.setYHeadRot(yaw);
        npc.setYBodyRot(yaw);
        npc.setCustomName(Component.literal(role.title()).withStyle(ChatFormatting.GOLD));
        npc.setCustomNameVisible(true);
        dress(npc, role);
        npc.setInvulnerable(true);
        npc.setSilent(true);
        npc.getPersistentData().putString(ROLE_TAG, role.id());
        // this NPC now plays the role: an older copy still saved in some chunk is removed when it loads
        KingdomData data = KingdomData.get(level.getServer());
        data.npcIds().put(role.id(), npc.getUUID());
        data.setDirty();
        retireOthers(level, npc, role);
        level.addFreshEntity(npc);
        remember(level, npc, role);
        return npc;
    }

    /** Removes other NPCs with this role that are loaded right now (unloaded ones go when they load). */
    private static void retireOthers(ServerLevel level, NpcEntity keep, Role role) {
        for (ServerLevel l : level.getServer().getAllLevels()) {
            List<Entity> old = new ArrayList<>();
            for (Entity e : l.getAllEntities()) {
                if (e != keep && roleOf(e) == role) old.add(e);
            }
            old.forEach(Entity::discard);
        }
    }

    /** True for roles drawn with a painted Kingdom Core skin, whose clothes are part of the skin. */
    public static boolean customSkin(Role role) {
        return role.skin.startsWith("kingdom_core:");
    }

    /**
     * Sets the NPC's skin and outfit for its role. NPCs with a painted skin only carry their tool (and the King
     * his crown); the others wear a dyed apron and boots. Also run on NPCs already in the world when they load,
     * so a new look reaches them without re-placing the town.
     */
    static void dress(NpcEntity npc, Role role) {
        npc.setSkin(role.skin);
        npc.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(role.hand));
        if (customSkin(role)) {
            npc.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
            npc.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
        } else {
            ItemStack apron = new ItemStack(Items.LEATHER_CHESTPLATE);
            apron.set(DataComponents.DYED_COLOR, new DyedItemColor(role.apronColor, false));
            npc.setItemSlot(EquipmentSlot.CHEST, apron);
            npc.setItemSlot(EquipmentSlot.FEET, new ItemStack(role.feet));
        }
        npc.setItemSlot(EquipmentSlot.HEAD, role.head() != null ? new ItemStack(role.head()) : ItemStack.EMPTY);
        for (EquipmentSlot slot : EquipmentSlot.values()) npc.setDropChance(slot, 0f);
    }

    /** Saves where an NPC stands so the HUD can point players to it. */
    private static void remember(ServerLevel level, Entity npc, Role role) {
        KingdomData data = KingdomData.get(level.getServer());
        GlobalPos here = GlobalPos.of(level.dimension(), npc.blockPosition());
        if (!here.equals(data.npcs().get(role.id()))) {
            data.npcs().put(role.id(), here);
            data.setDirty();
        }
    }

    /** Removes the nearest NPC within 5 blocks. */
    public static boolean removeNearest(ServerPlayer player) {
        List<Entity> npcs = player.serverLevel().getEntities(player, player.getBoundingBox().inflate(5), NpcManager::isNpc);
        Entity nearest = null;
        for (Entity e : npcs) {
            if (nearest == null || e.distanceToSqr(player) < nearest.distanceToSqr(player)) nearest = e;
        }
        if (nearest == null) return false;
        Role role = roleOf(nearest);
        KingdomData data = KingdomData.get(player.server);
        if (role != null && GlobalPos.of(player.level().dimension(), nearest.blockPosition()).equals(data.npcs().get(role.id()))) {
            data.npcs().remove(role.id());
            data.setDirty();
        }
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
        if (role == Role.CLASS_MASTER) {
            // The skill screen has no room for small talk, so the Class Master greets you in chat. (The Tavern
            // Keeper's quest dialog greets you itself; a chat line too was a duplicate, play test 2026-12-18.)
            String hello = TownNpcs.greeting(role, player);
            if (!hello.isEmpty()) player.sendSystemMessage(com.dominiontrademarketing.kingdomcore.util.Chat.npc(role.title(), hello));
        }
        QuestManager.visited(player, role);
        com.dominiontrademarketing.kingdomcore.network.StayOpen.talking(player, role);
        talk(player, role);
    }

    /** Opens an NPC's screen (also how a dialog refreshes after an action, network/StayOpen). */
    public static void talk(ServerPlayer player, Role role) {
        switch (role) {
            case TAVERN, QUEST_BOARD -> QuestManager.talk(player, role);
            case CLASS_MASTER -> ClientSync.openSkills(player, true);
            default -> TownNpcs.talk(player, role);
        }
    }

    /** Stops lightning harming NPCs. */
    public static void onLightning(EntityStruckByLightningEvent event) {
        if (isNpc(event.getEntity())) event.setCanceled(true);
    }

    /** Queues villager NPCs from before the new look, to be replaced next tick. */
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (event.getEntity() instanceof Villager v && isNpc(v)) {
            TO_UPGRADE.add(v);
        } else if (event.getEntity() instanceof NpcEntity npc && event.getLevel() instanceof ServerLevel level) {
            Role role = roleOf(npc);
            if (role != null) {
                KingdomData data = KingdomData.get(level.getServer());
                java.util.UUID owner = data.npcIds().get(role.id());
                if (owner == null) {
                    // an NPC from before roles were tracked: the first one seen keeps the role
                    data.npcIds().put(role.id(), npc.getUUID());
                    data.setDirty();
                } else if (!owner.equals(npc.getUUID())) {
                    // a leftover copy (its chunk wasn't loaded when the town was rebuilt or the NPC re-placed)
                    com.dominiontrademarketing.kingdomcore.KingdomCore.LOGGER.info("Removed duplicate {} at {}", role.title(), npc.blockPosition().toShortString());
                    event.setCanceled(true);
                    return;
                }
                remember(level, npc, role);
                if (!role.skin.equals(npc.skin())) dress(npc, role);
            }
        }
    }

    public static void tick(MinecraftServer server) {
        if (TO_UPGRADE.isEmpty()) return;
        for (Villager v : List.copyOf(TO_UPGRADE)) {
            Role role = roleOf(v);
            if (role != null && !v.isRemoved() && v.level() instanceof ServerLevel level) {
                spawn(level, v.getX(), v.getY(), v.getZ(), v.getYRot(), role);
                v.discard();
            }
        }
        TO_UPGRADE.clear();
    }
}
