package com.dominiontrademarketing.kingdomcore.skills;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.rules.ClassDefinition;
import com.dominiontrademarketing.kingdomcore.rules.Cooldowns;
import com.dominiontrademarketing.kingdomcore.rules.EconomySettings;
import com.dominiontrademarketing.kingdomcore.rules.SkillTree;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/**
 * Classes and skill trees: pick a class and buy skills at the Class Master, put actives in the 4 key slots,
 * and use them. Cooldowns live in memory and reset on restart.
 */
public final class Skills {
    public static final String[] KEYS = {"Z", "X", "C", "V"};
    private static final Map<UUID, Cooldowns> COOLDOWNS = new HashMap<>();

    private Skills() {}

    @Nullable
    public static ClassDefinition classOf(ServerPlayer player) {
        return Definitions.classes().get(record(player).classId);
    }

    static PlayerRecord record(ServerPlayer player) {
        return KingdomData.get(player.server).player(player.getUUID());
    }

    /** Shown when a skill needs a target and there isn't one. No cooldown starts. */
    static boolean noTarget(ServerPlayer player) {
        player.displayClientMessage(Component.literal("No target").withStyle(ChatFormatting.GRAY), true);
        return false;
    }

    // ------------------------------------------------------------ class master

    public static Component choose(ServerPlayer player, String classId) {
        ClassDefinition def = Definitions.classes().get(classId);
        if (def == null) return Chat.error("No class called " + classId + ".");
        if (!NpcManager.isNear(player, NpcManager.Role.CLASS_MASTER)) return Chat.error("Talk to the Class Master to pick or switch class.");
        if (DungeonManager.isInRun(player.getUUID())) return Chat.error("You can't switch class during a dungeon.");
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord r = data.player(player.getUUID());
        if (def.id().equals(r.classId)) return Chat.info("You are already a " + def.name() + ".");
        if (!SpinOffs.unlocked(r, def)) {
            return Chat.error(def.name() + " is locked. " + def.unlock().hint());
        }
        int cost = switchCost(r, def);
        if (!Coins.spend(player, cost)) return Chat.error("Switching costs " + cost + " coins. You have " + Coins.balance(player.server, player.getUUID()) + ".");
        r.classId = def.id();
        SpinOffs.syncFamily(r, def.id());
        SpinOffs.fillEmptyKeys(r, def);
        SpinOffSkills.clear(player.getUUID());
        com.dominiontrademarketing.kingdomcore.curse.Curses.onClassChanged(player);
        ClassDefinition kitDef = SpinOffs.familyDef(def);
        boolean kit = giveStarterKit(player, r, kitDef != null ? kitDef : def);
        data.setDirty();
        COOLDOWNS.remove(player.getUUID());
        Passives.refresh(player);
        player.serverLevel().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.8f, 1.2f);
        player.sendSystemMessage(com.dominiontrademarketing.kingdomcore.npc.GetStronger.classTip(player, def));
        return Component.literal("You are now " + (def.name().matches("(?i)^[aeiou].*") ? "an " : "a ") + def.name() + "." + (cost > 0 ? " (-" + cost + " coins)" : "")
                + (kit ? " Your starter weapon is in your bag." : "")).withStyle(ChatFormatting.GOLD);
    }

    /** Coins to switch to {@code def}: free for the first class and within a family (a class and its spin-offs). */
    public static int switchCost(PlayerRecord r, ClassDefinition def) {
        boolean family = !r.classId.isEmpty() && Definitions.family(r.classId).equals(def.family());
        return Definitions.economy().classCost(r.classId, def.id(), family);
    }

    /** Admin and play test: switch class with no Class Master, cost or starter kit. */
    public static Component adminSetClass(ServerPlayer player, String classId) {
        if ("none".equals(classId)) {
            // play test helper: back to a player who has not picked a class yet
            KingdomData data = KingdomData.get(player.server);
            data.player(player.getUUID()).classId = "";
            SpinOffSkills.clear(player.getUUID());
            data.setDirty();
            COOLDOWNS.remove(player.getUUID());
            Passives.refresh(player);
            com.dominiontrademarketing.kingdomcore.network.ClientSync.sync(player, true);
            return Chat.info("Class cleared.");
        }
        ClassDefinition def = Definitions.classes().get(classId);
        if (def == null) return Chat.error("No class called " + classId + ".");
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord r = data.player(player.getUUID());
        r.classId = def.id();
        SpinOffs.syncFamily(r, def.id());
        SpinOffs.fillEmptyKeys(r, def);
        SpinOffSkills.clear(player.getUUID());
        com.dominiontrademarketing.kingdomcore.curse.Curses.onClassChanged(player);
        data.setDirty();
        COOLDOWNS.remove(player.getUUID());
        Passives.refresh(player);
        com.dominiontrademarketing.kingdomcore.network.ClientSync.sync(player, true);
        return Chat.info("Class set to " + def.name() + ".");
    }

    /** Given once to every player on their first login (Draft): food for the first days. */
    static final java.util.Map<String, Integer> WELCOME_KIT = java.util.Map.of("minecraft:bread", 32);
    /** Key in {@link PlayerRecord#starterKits} that marks the welcome kit as given. */
    static final String WELCOME = "welcome";

    /** First login: the welcome kit. Players who picked a class before starter kits existed get theirs too. */
    public static void onLogin(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        PlayerRecord r = record(player);
        if (giveWelcomeKit(player, r)) {
            KingdomData.get(player.server).setDirty();
            player.sendSystemMessage(Component.literal("Welcome! 32 bread is in your bag for the road.").withStyle(ChatFormatting.GOLD));
        }
        ClassDefinition def = Definitions.classes().get(Definitions.family(r.classId));
        if (def != null && giveStarterKit(player, r, def)) {
            KingdomData.get(player.server).setDirty();
            player.sendSystemMessage(Component.literal("Your " + def.name() + " starter weapon is in your bag.").withStyle(ChatFormatting.GOLD));
        }
    }

    /** Hands out the welcome kit once per player; a full bag drops the rest at the player's feet. */
    public static boolean giveWelcomeKit(ServerPlayer player, PlayerRecord r) {
        if (!r.starterKits.add(WELCOME)) return false;
        WELCOME_KIT.forEach((id, count) -> give(player, id, count));
        return true;
    }

    private static void give(ServerPlayer player, String id, int count) {
        net.minecraft.resources.ResourceLocation rl = net.minecraft.resources.ResourceLocation.tryParse(id);
        if (rl == null || !net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(rl)) return;
        net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(rl), count);
        if (!player.getInventory().add(stack)) player.drop(stack, false);
    }

    /** Hands out the class's starter kit once per class; a full bag drops the rest at the player's feet. */
    public static boolean giveStarterKit(ServerPlayer player, PlayerRecord r, ClassDefinition def) {
        if (def.starterKit().isEmpty() || !r.starterKits.add(def.id())) return false;
        def.starterKit().forEach((id, count) -> give(player, id, count));
        return true;
    }

    public static Component buy(ServerPlayer player, String skillId) {
        ClassDefinition def = classOf(player);
        if (def == null) return Chat.error("Pick a class at the Class Master first.");
        if (!NpcManager.isNear(player, NpcManager.Role.CLASS_MASTER)) return Chat.error("Skills are learned at the Class Master.");
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord r = data.player(player.getUUID());
        Set<String> owned = r.skillsFor(def.id());
        EconomySettings eco = Definitions.economy();
        switch (SkillTree.check(def, owned, skillId, eco.skillsPerTier())) {
            case UNKNOWN -> { return Chat.error("No " + def.name() + " skill called " + skillId + "."); }
            case OWNED -> { return Chat.info("You already know that."); }
            case TIER_LOCKED -> {
                return Chat.error("Learn " + eco.skillsPerTier() + " skills from each tier below to open that tier.");
            }
            case OK -> { }
        }
        int needLevel = eco.tierLevel(def.skill(skillId).tier());
        if (r.level < needLevel) {
            return Chat.error("Tier " + def.skill(skillId).tier() + " skills open at Lv " + needLevel + " (you're Lv " + r.level + ").");
        }
        int cost = SkillTree.cost(def, owned, skillId, eco.tierCosts());
        if (!Coins.spend(player, cost)) return Chat.error("That costs " + cost + " coins. You have " + Coins.balance(player.server, player.getUUID()) + ".");
        ClassDefinition.Skill skill = def.skill(skillId);
        owned.add(skillId);
        SpinOffs.syncFamily(r, def.id());
        SkillTree.autoEquip(r.slotsFor(def.id()), skill);
        data.setDirty();
        Passives.refresh(player);
        player.serverLevel().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 1f, 1.2f);
        return Component.literal("Learned " + skill.name() + "!" + (cost > 0 ? " (-" + cost + " coins)" : " (free)")).withStyle(ChatFormatting.GOLD);
    }

    public static Component equip(ServerPlayer player, String skillId, int slot) {
        ClassDefinition def = classOf(player);
        if (def == null) return Chat.error("Pick a class at the Class Master first.");
        if (DungeonManager.isInRun(player.getUUID()) || DungeonManager.inCombat(player)) {
            return Chat.error("You can't change skills in combat or in a dungeon.");
        }
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord r = data.player(player.getUUID());
        if (!SkillTree.equip(def, r.skillsFor(def.id()), r.slotsFor(def.id()), slot, skillId)) {
            return Chat.error("You can only put skills you know, and only actives, in a key.");
        }
        data.setDirty();
        return Chat.info(def.skill(skillId).name() + " is on key " + KEYS[slot] + ".");
    }

    // ------------------------------------------------------------ menus

    /** The skill tree for the player's class, with buy and key buttons. */
    public static Component tree(ServerPlayer player) {
        ClassDefinition def = classOf(player);
        if (def == null) return Chat.error("Pick a class at the Class Master first.");
        PlayerRecord r = record(player);
        Set<String> owned = r.skillsFor(def.id());
        String[] slots = r.slotsFor(def.id());
        EconomySettings eco = Definitions.economy();
        boolean atMaster = NpcManager.isNear(player, NpcManager.Role.CLASS_MASTER);

        MutableComponent msg = Component.literal(def.name() + " skill tree").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal("  " + Coins.balance(player.server, player.getUUID()) + " coins\n").withStyle(ChatFormatting.YELLOW));
        for (int tier = 1; tier <= ClassDefinition.MAX_TIER; tier++) {
            boolean bySkills = SkillTree.tierOpen(def, owned, tier, eco.skillsPerTier());
            boolean byLevel = r.level >= eco.tierLevel(tier);
            boolean open = bySkills && byLevel;
            String lock = !byLevel ? " (opens at Lv " + eco.tierLevel(tier) + ")"
                    : !bySkills ? " (locked: learn " + (tier - 1) * eco.skillsPerTier() + " lower skills)" : "";
            msg.append(Component.literal("Tier " + tier + lock + "\n")
                    .withStyle(open ? ChatFormatting.YELLOW : ChatFormatting.DARK_GRAY));
            for (ClassDefinition.Skill s : def.skills()) {
                if (s.tier() != tier) continue;
                boolean has = owned.contains(s.id());
                String hover = s.description() + (s.active() ? "\nCooldown: " + s.cooldownSeconds() + "s" : "\nPassive: always on");
                msg.append(Component.literal("  " + (has ? "✔ " : "• ") + s.name()).withStyle(style -> style
                        .withColor(has ? ChatFormatting.GREEN : open ? ChatFormatting.WHITE : ChatFormatting.DARK_GRAY)
                        .withHoverEvent(new net.minecraft.network.chat.HoverEvent(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT, Component.literal(hover)))));
                msg.append(Component.literal(s.active() ? " " : " (passive) ").withStyle(ChatFormatting.GRAY));
                if (!has && open) {
                    int cost = SkillTree.cost(def, owned, s.id(), eco.tierCosts());
                    msg.append(atMaster
                            ? Chat.button(cost == 0 ? "Learn (free)" : "Learn " + cost, "/kingdom skills buy " + s.id(), hover, ChatFormatting.AQUA)
                            : Component.literal(cost + " coins at the Class Master").withStyle(ChatFormatting.DARK_AQUA));
                } else if (has && s.active()) {
                    for (int i = 0; i < SkillTree.SLOTS; i++) {
                        boolean here = s.id().equals(slots[i]);
                        msg.append(Chat.button(KEYS[i], "/kingdom skills equip " + s.id() + " " + (i + 1),
                                here ? "On key " + KEYS[i] : "Put on key " + KEYS[i], here ? ChatFormatting.GOLD : ChatFormatting.DARK_GRAY));
                    }
                }
                msg.append("\n");
            }
        }
        msg.append(Component.literal("Keys: ").withStyle(ChatFormatting.GRAY));
        for (int i = 0; i < SkillTree.SLOTS; i++) {
            ClassDefinition.Skill s = slots[i] == null ? null : def.skill(slots[i]);
            msg.append(Component.literal(KEYS[i] + " " + (s != null ? s.name() : "-") + (i < SkillTree.SLOTS - 1 ? "  |  " : "")).withStyle(ChatFormatting.WHITE));
        }
        return msg;
    }

    // ------------------------------------------------------------ use

    /** Called when the player presses key slot {@code slot} (0 to 3). */
    public static void useSlot(ServerPlayer player, int slot) {
        if (player.isSpectator() || !player.isAlive() || slot < 0 || slot >= SkillTree.SLOTS) return;
        if (com.dominiontrademarketing.kingdomcore.curse.Curses.inWolfForm(player)
                && !com.dominiontrademarketing.kingdomcore.curse.Curses.masters(player)) {
            player.displayClientMessage(Component.literal("Wolves can't use class skills").withStyle(ChatFormatting.RED), true);
            return;
        }
        ClassDefinition def = classOf(player);
        if (def == null) {
            player.displayClientMessage(Component.literal("Pick a class at the Class Master").withStyle(ChatFormatting.YELLOW), true);
            return;
        }
        PlayerRecord r = record(player);
        String skillId = r.slotsFor(def.id())[slot];
        ClassDefinition.Skill skill = skillId == null || skillId.isEmpty() ? null : def.skill(skillId);
        if (skill == null || !r.skillsFor(def.id()).contains(skillId)) {
            player.displayClientMessage(Component.literal("No skill on " + KEYS[slot] + ". Learn skills at the Class Master").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        SkillRegistry.Active active = SkillRegistry.active(skill.key(def.id()));
        if (active == null) {
            player.displayClientMessage(Component.literal(skill.name() + " isn't built yet").withStyle(ChatFormatting.RED), true);
            return;
        }
        Cooldowns cooldowns = COOLDOWNS.computeIfAbsent(player.getUUID(), k -> new Cooldowns());
        long now = player.server.overworld().getGameTime();
        if (!cooldowns.isReady(skill.id(), now)) {
            long secs = Cooldowns.ticksToSeconds(cooldowns.remaining(skill.id(), now));
            player.displayClientMessage(Component.literal(skill.name() + " ready in " + secs + "s").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        if (!Abilities.asSkill(skill.id(), () -> active.use(player))) return;
        com.dominiontrademarketing.kingdomcore.anim.SkillAnims.play(player, skill.codeClass(def.id()), skill.id());
        double scale = r.has("mage", "mana_flow") ? 0.85 : 1.0;
        cooldowns.tryUse(skill.id(), now, Math.round(skill.cooldownSeconds() * 20L * scale * ClassStatHooks.cooldownScale(player)));
        com.dominiontrademarketing.kingdomcore.accessory.Accessories.afterUse(player, def.id(), skill.id());
        player.displayClientMessage(Component.literal(skill.name() + "!").withStyle(ChatFormatting.GOLD), true);
    }

    @Nullable
    public static Cooldowns cooldowns(UUID player) {
        return COOLDOWNS.get(player);
    }

    static void resetCooldown(ServerPlayer player, String skillId) {
        Cooldowns c = COOLDOWNS.get(player.getUUID());
        if (c != null) c.reset(skillId);
    }

    public static void forget(UUID player) {
        COOLDOWNS.remove(player);
        AssassinSkills.POISON_HITS.remove(player);
    }
}
