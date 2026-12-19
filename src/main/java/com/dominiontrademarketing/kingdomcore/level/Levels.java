package com.dominiontrademarketing.kingdomcore.level;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.companion.CompanionEntity;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.gear.WeaponRolls;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.party.PartyManager;
import com.dominiontrademarketing.kingdomcore.rules.ClassDefinition;
import com.dominiontrademarketing.kingdomcore.rules.EnemyRings;
import com.dominiontrademarketing.kingdomcore.rules.LevelSettings;
import com.dominiontrademarketing.kingdomcore.rules.LevelSettings.Milestone;

import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Player levels without skill points (person 2026-12-17, option "Milestone levels"). XP comes from what players
 * already do: kills (more the farther from town), bosses, quests, contracts, world events and finding new biomes and
 * gates. Every level adds a little damage and every few levels a heart, on their own. Milestones hand out coins,
 * a rolled weapon for the player's class and powers (Second Wind, Lifesteal, Executioner, Battle Fury, Heroic Leap,
 * auras), like Diablo III's and FFXIV's level unlocks. All numbers in kingdom_settings/levels.json (Draft).
 */
public final class Levels {
    private Levels() {}

    static final ResourceLocation HEARTS = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "level_hearts");
    static final ResourceLocation SPEED = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "level_speed");
    private static final Random RANDOM = new Random();

    /** Game time when a player's Second Wind / Heroic Leap is ready again. */
    private static final Map<UUID, Long> SECOND_WIND_READY = new HashMap<>();
    private static final Map<UUID, Long> LEAP_READY = new HashMap<>();
    /** Players in the air from a Heroic Leap, with the game time they took off. */
    private static final Map<UUID, Long> LEAPING = new HashMap<>();
    /** Game time until which a player who just landed a leap takes no fall damage. */
    private static final Map<UUID, Long> SAFE_LANDING = new HashMap<>();

    static LevelSettings settings() {
        return Definitions.levels();
    }

    static PlayerRecord record(ServerPlayer p) {
        return KingdomData.get(p.server).player(p.getUUID());
    }

    public static int level(ServerPlayer p) {
        return record(p).level;
    }

    public static boolean has(ServerPlayer p, String power) {
        PlayerRecord r = record(p);
        return settings().hasPower(r.level, power) && !r.powersOff.contains(power);
    }

    public static void register(IEventBus bus) {
        bus.addListener(Levels::onKill);
        bus.addListener(EventPriority.HIGHEST, Levels::onPlayerDeath);
        bus.addListener(EventPriority.LOW, Levels::onIncomingDamage);
        bus.addListener(Levels::onDamagePost);
        bus.addListener(Levels::onJump);
        bus.addListener(Levels::onFall);
        bus.addListener(Levels::onRespawn);
        bus.addListener(Levels::onTick);
        bus.addListener(Levels::onStopped);
        bus.addListener(LevelCommands::onCommands);
    }

    private static void onStopped(ServerStoppedEvent event) {
        SECOND_WIND_READY.clear();
        LEAP_READY.clear();
        LEAPING.clear();
        SAFE_LANDING.clear();
    }

    // ------------------------------------------------------------ XP

    /**
     * The boot check turns XP off while it tests other features, so their exact coin checks don't pick up level-up
     * coins; the level part turns it back on for itself. Never set on a real server.
     */
    public static boolean holdForTest = false;

    /**
     * Gives XP and levels the player up as far as it reaches. {@code reason} shows on a small top banner ("Swamp
     * found +40 XP", or a chip on the quest banner being built), or nothing when null. Returns the levels gained.
     */
    public static int addXp(ServerPlayer p, long amount, @Nullable String reason) {
        if (amount <= 0 || p.isSpectator() || holdForTest) return 0;
        KingdomData data = KingdomData.get(p.server);
        PlayerRecord r = data.player(p.getUUID());
        LevelSettings s = settings();
        r.xp += amount;
        int gained = 0;
        while (r.xp >= s.need(r.level)) {
            r.xp -= s.need(r.level);
            r.level++;
            gained++;
            levelUp(p, r.level);
        }
        data.setDirty();
        if (reason != null) {
            com.dominiontrademarketing.kingdomcore.network.Toasts.reward(p, "+" + amount + " XP", reason);
        }
        if (gained > 0) {
            refreshStats(p);
            p.setHealth(p.getMaxHealth());
            p.refreshDisplayName();
            p.refreshTabListName();
            ClientSync.sync(p, true);
        }
        return gained;
    }

    /** Gives {@code amount} XP to the player and their party members close by (the same amount each). */
    public static void addXpShared(ServerPlayer p, long amount, @Nullable String reason) {
        double radius = settings().xp("party_radius", 48);
        for (UUID id : PartyManager.members(p.getUUID())) {
            ServerPlayer m = p.server.getPlayerList().getPlayer(id);
            if (m == null) continue;
            if (m != p && (m.level() != p.level() || m.distanceToSqr(p) > radius * radius)) continue;
            addXp(m, amount, reason);
        }
    }

    /** XP for killing {@code dead}: by its max health, more in the farther rings. 0 for non-monsters and spawner mobs. */
    public static long killXp(LivingEntity dead) {
        if (!(dead instanceof Enemy) || Coins.fromSpawner(dead)) return 0;
        LevelSettings s = settings();
        double base = Math.max(s.xp("kill_min", 2), Math.min(s.xp("kill_max", 60), com.dominiontrademarketing.kingdomcore.enemy.ai.EnemyBrain.xpHealth(dead) * s.xp("kill_per_health", 0.5)));
        int tier = dead.level().dimension() == Level.OVERWORLD && dead.level().getServer() != null
                ? EnemySpawns.tierAt(dead.level().getServer(), dead.blockPosition()) : 2;
        return Math.round(base * (1 + s.xp("kill_ring_bonus", 0.25) * tier));
    }

    private static void onKill(LivingDeathEvent event) {
        ServerPlayer player = null;
        Entity src = event.getSource().getEntity();
        if (src instanceof ServerPlayer p) player = p;
        else if (src instanceof CompanionEntity c) player = c.owner();
        if (player == null || event.getEntity() instanceof Player) return;
        long xp = Math.round(killXp(event.getEntity()) * (1 + com.dominiontrademarketing.kingdomcore.accessory.Accessories.charmValue(player, "hunters_charm", "hunter_xp", 0)));
        if (xp > 0) addXpShared(player, xp, null);
        if (xp > 0 && src == player && has(player, "battle_fury")) {
            int ticks = (int) (settings().power("battle_fury_seconds", 4) * 20);
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, ticks, 1, false, false, true));
            player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, ticks, 0, false, false, true));
        }
    }

    /** A gate boss beaten (DungeonManager). */
    public static void onBossClear(ServerPlayer p, String bossName, boolean first) {
        addXp(p, Math.round(settings().xp(first ? "boss_first" : "boss_repeat", first ? 600 : 200)), bossName + " defeated");
    }

    public static void onRareBoss(ServerPlayer p, String bossName) {
        addXp(p, Math.round(settings().xp("rare_boss", 400)), bossName + " defeated");
    }

    public static void onQuest(ServerPlayer p, String questName, int rewardCoins) {
        LevelSettings s = settings();
        addXp(p, Math.round(Math.max(s.xp("quest_min", 50), rewardCoins * s.xp("quest_per_coin", 1.5))), questName);
    }

    public static void onContract(ServerPlayer p) {
        addXp(p, Math.round(settings().xp("contract", 60)), "Daily contract");
    }

    public static void onDailyChest(ServerPlayer p) {
        addXp(p, Math.round(settings().xp("daily_chest", 100)), "Daily Chest earned");
    }

    public static void onWorldEvent(ServerPlayer p, String eventName, int tier) {
        LevelSettings s = settings();
        addXp(p, Math.round(s.xp("world_event", 150) + s.xp("world_event_per_tier", 40) * tier), eventName);
    }

    public static void onGateFound(ServerPlayer p, String name) {
        addXp(p, Math.round(settings().xp("gate_found", 75)), name + " found");
    }

    /** First survey from a watchtower (wild/Watchtowers): a bit more than finding a boss gate, less than a world event. */
    public static void onTowerSurveyed(ServerPlayer p, String name) {
        addXp(p, Math.round(settings().xp("tower_survey", 120)), name + " surveyed");
    }

    public static void onCollectionTier(ServerPlayer p, String name) {
        addXp(p, Math.round(settings().xp("collection_tier", 60)), name + " collection");
    }

    public static void onStarterStep(ServerPlayer p) {
        addXp(p, Math.round(settings().xp("starter_step", 60)), "Getting started");
    }

    /** First time in a biome: XP once per biome, checked every few seconds. */
    static void checkBiome(ServerPlayer p) {
        if (p.isSpectator() || p.isCreative() || !p.level().dimension().equals(Level.OVERWORLD) && !p.level().dimension().location().getNamespace().equals("twilightforest")) return;
        Holder<Biome> biome = p.level().getBiome(p.blockPosition());
        String id = biome.unwrapKey().map(k -> k.location().toString()).orElse(null);
        if (id == null) return;
        PlayerRecord r = record(p);
        if (!r.biomes.add(id)) return;
        KingdomData.get(p.server).setDirty();
        if (r.biomes.size() == 1 && r.level == 1 && r.xp == 0) return; // the biome you start in is free
        addXp(p, Math.round(settings().xp("biome_found", 40)), "Discovered " + biomeName(id));
    }

    static String biomeName(String id) {
        String path = id.substring(id.indexOf(':') + 1);
        StringBuilder out = new StringBuilder();
        for (String w : path.split("[_/]")) {
            if (w.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return out.toString();
    }

    // ------------------------------------------------------------ level up

    private static void levelUp(ServerPlayer p, int level) {
        LevelSettings s = settings();
        Milestone m = s.milestone(level);
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.8f, 1.0f);
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 1.0f, 0.8f);
        if (p.level() instanceof ServerLevel level0) {
            level0.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, p.getX(), p.getY(1.0), p.getZ(), 60, 0.6, 0.9, 0.6, 0.35);
            level0.sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY(0.5), p.getZ(), 20, 0.4, 0.8, 0.4, 0.05);
        }
        Component name = Component.literal(p.getGameProfile().getName()).withStyle(ChatFormatting.WHITE);
        Component line = Component.literal("★ ").withStyle(ChatFormatting.GOLD).append(name)
                .append(Component.literal(" reached level " + level + (m != null ? " and unlocked " + m.name() : "") + "!").withStyle(ChatFormatting.GOLD));
        // everyone else hears about it in chat; the player already has the banner
        for (ServerPlayer other : p.server.getPlayerList().getPlayers()) if (other != p) other.sendSystemMessage(line);
        // one banner with the level, what it gave and any coins as chips, not a screen-filling title and four chat
        // lines (play test 2026-12-18: "so much shit on my screen"). A milestone keeps one chat line saying what it does.
        java.util.List<String> chips;
        com.dominiontrademarketing.kingdomcore.network.Toasts.begin(p);
        try {
            if (m != null) {
                p.sendSystemMessage(Component.literal("Unlocked " + m.name() + ": " + m.desc()).withStyle(ChatFormatting.LIGHT_PURPLE));
                if (!m.weapon().isEmpty()) giveWeapon(p, m.weapon());
                if (m.coins() > 0) Coins.give(p, m.coins(), "level " + level);
            } else if (level > s.statCap() && (level - s.statCap()) % s.postCapEvery() == 0 && s.postCapCoins() > 0) {
                Coins.give(p, s.postCapCoins(), "level " + level);
            }
        } finally {
            chips = com.dominiontrademarketing.kingdomcore.network.Toasts.end(p);
        }
        com.dominiontrademarketing.kingdomcore.network.Toasts.show(p, "level", "Level up", "Level " + level,
                m != null ? "Unlocked: " + m.name() : perLevelLine(level), chips);
    }

    static String perLevelLine(int level) {
        LevelSettings s = settings();
        if (level > s.statCap()) return "Past level " + s.statCap() + ": coin purses every " + s.postCapEvery() + " levels";
        String hearts = s.bonusHearts(level) > s.bonusHearts(level - 1) ? " and +1 heart" : "";
        return "+" + Math.round(s.damagePerLevel() * 100) + "% damage, faster walking" + hearts + " (now +"
                + Math.round((s.damageMultiplier(level) - 1) * 100) + "% damage, +" + Math.round(s.speedBonus(level) * 100) + "% speed, +"
                + s.bonusHearts(level) + " hearts)";
    }

    /**
     * A rolled weapon of the player's class at least {@code rarity}: the class weapon of the highest gear tier the
     * player may use (gear/GearTiers), so a milestone keeps up with the ladder without skipping it. Without a class
     * set, the starter kit's weapon.
     */
    static ItemStack giveWeapon(ServerPlayer p, String rarity) {
        Item tiered = com.dominiontrademarketing.kingdomcore.gear.GearTiers.classWeapon(record(p).classId,
                com.dominiontrademarketing.kingdomcore.gear.GearTiers.allowed(p));
        ItemStack w = new ItemStack(tiered != Items.AIR ? tiered : classWeapon(record(p).classId));
        WeaponRolls.rollIfNew(w, RANDOM, rarity);
        Component name = w.getHoverName();
        if (!p.getInventory().add(w)) p.drop(w, false);
        p.sendSystemMessage(Component.literal("  Reward: ").withStyle(ChatFormatting.GOLD).append(name));
        return w;
    }

    static Item classWeapon(String classId) {
        ClassDefinition def = classId.isEmpty() ? null : Definitions.classes().get(Definitions.family(classId));
        if (def != null) {
            for (String id : def.starterKit().keySet()) {
                Item item = BuiltInRegistries.ITEM.get(ResourceLocation.tryParse(id));
                if (item != Items.AIR && WeaponRolls.isWeapon(item)) return item;
            }
        }
        return Items.IRON_SWORD;
    }

    // ------------------------------------------------------------ stats and powers

    /** Bonus hearts and walking speed as attribute modifiers. Transient, so they're put back every couple of seconds (respawns). */
    public static void refreshStats(ServerPlayer p) {
        int lv = record(p).level;
        setModifier(p.getAttribute(Attributes.MAX_HEALTH), HEARTS, settings().bonusHearts(lv) * 2.0, AttributeModifier.Operation.ADD_VALUE);
        setModifier(p.getAttribute(Attributes.MOVEMENT_SPEED), SPEED, settings().speedBonus(lv), AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
        if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
    }

    private static void setModifier(@Nullable AttributeInstance inst, ResourceLocation id, double amount, AttributeModifier.Operation op) {
        if (inst == null) return;
        if (amount <= 0) {
            if (inst.hasModifier(id)) inst.removeModifier(id);
            return;
        }
        AttributeModifier cur = inst.getModifier(id);
        if (cur == null || Math.abs(cur.amount() - amount) > 1e-9) inst.addOrUpdateTransientModifier(new AttributeModifier(id, amount, op));
    }

    private static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            refreshStats(p);
            p.setHealth(p.getMaxHealth());
        }
    }

    static boolean isBoss(LivingEntity e) {
        return e.getType().is(Tags.EntityTypes.BOSSES);
    }

    /** Level damage bonus and Executioner, on everything a player hurts except other players. */
    private static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (!(event.getSource().getEntity() instanceof ServerPlayer p) || victim == p || victim instanceof Player) return;
        LevelSettings s = settings();
        float mult = (float) s.damageMultiplier(record(p).level);
        if (has(p, "executioner") && victim.getHealth() <= victim.getMaxHealth() * s.power("executioner_below", 0.2)) {
            mult *= (float) (isBoss(victim) ? s.power("executioner_boss_mult", 1.5) : s.power("executioner_mult", 2.0));
        }
        if (mult != 1f) event.setAmount(event.getAmount() * mult);
    }

    /** Lifesteal on hits; Second Wind when a player drops low. */
    private static void onDamagePost(LivingDamageEvent.Post event) {
        LivingEntity victim = event.getEntity();
        LevelSettings s = settings();
        if (event.getSource().getEntity() instanceof ServerPlayer p && victim != p && !(victim instanceof Player)
                && event.getNewDamage() > 0 && has(p, "lifesteal") && p.isAlive()) {
            p.heal((float) Math.min(s.power("lifesteal_max", 4), event.getNewDamage() * s.power("lifesteal", 0.05)));
        }
        if (victim instanceof ServerPlayer v && v.isAlive() && v.getHealth() <= v.getMaxHealth() * s.power("second_wind_below", 0.3)) {
            secondWind(v);
        }
    }

    /** A blow that would kill: Second Wind saves the player instead, if it's ready. /kill and the void still kill. */
    private static void onPlayerDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        if (secondWind(p)) event.setCanceled(true);
    }

    /** Heals the player if Second Wind is theirs and ready. Returns true if it fired. */
    static boolean secondWind(ServerPlayer p) {
        if (!has(p, "second_wind")) return false;
        long now = p.server.overworld().getGameTime();
        if (SECOND_WIND_READY.getOrDefault(p.getUUID(), 0L) > now) return false;
        LevelSettings s = settings();
        SECOND_WIND_READY.put(p.getUUID(), now + (long) (s.power("second_wind_cooldown", 120) * 20));
        p.setHealth(Math.min(p.getMaxHealth(), Math.max(p.getHealth(), 0) + (float) s.power("second_wind_heal", 12)));
        p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 60, 1));
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.TOTEM_USE, SoundSource.PLAYERS, 0.5f, 1.4f);
        if (p.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.HEART, p.getX(), p.getY(1.2), p.getZ(), 8, 0.5, 0.4, 0.5, 0.1);
        }
        p.displayClientMessage(Component.literal("Second Wind!").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD), true);
        return true;
    }

    /** Seconds until Second Wind is ready (0 when ready). */
    static long secondWindWait(ServerPlayer p) {
        long left = SECOND_WIND_READY.getOrDefault(p.getUUID(), 0L) - p.server.overworld().getGameTime();
        return Math.max(0, (left + 19) / 20);
    }

    /** Heroic Leap: a jump while sneaking launches the player; landing slams enemies nearby. */
    private static void onJump(LivingEvent.LivingJumpEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !p.isShiftKeyDown() || p.isPassenger() || p.isFallFlying()) return;
        if (!has(p, "heroic_leap")) return;
        long now = p.server.overworld().getGameTime();
        if (LEAP_READY.getOrDefault(p.getUUID(), 0L) > now) return;
        leap(p);
    }

    static void leap(ServerPlayer p) {
        long now = p.server.overworld().getGameTime();
        LEAP_READY.put(p.getUUID(), now + (long) (settings().power("heroic_leap_cooldown", 8) * 20));
        LEAPING.put(p.getUUID(), now);
        Vec3 look = p.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0, look.z);
        if (flat.lengthSqr() > 1.0E-4) flat = flat.normalize().scale(0.9);
        p.setDeltaMovement(flat.x, 1.15, flat.z);
        p.hurtMarked = true;
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ENDER_DRAGON_FLAP, SoundSource.PLAYERS, 0.8f, 0.9f);
        if (p.level() instanceof ServerLevel level) level.sendParticles(ParticleTypes.CLOUD, p.getX(), p.getY(), p.getZ(), 16, 0.4, 0.1, 0.4, 0.05);
    }

    /** Landing a leap: damage and knock back enemies around. Returns how many were hit. */
    static int slam(ServerPlayer p) {
        LevelSettings s = settings();
        double r = s.power("heroic_leap_radius", 4);
        float dmg = (float) s.power("heroic_leap_damage", 8);
        int hit = 0;
        for (LivingEntity e : p.level().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(r, 2, r))) {
            if (e == p || !(e instanceof Enemy) || !e.isAlive()) continue;
            e.hurt(p.damageSources().playerAttack(p), dmg);
            Vec3 away = e.position().subtract(p.position());
            Vec3 push = away.lengthSqr() < 1.0E-4 ? new Vec3(0, 0, 0) : new Vec3(away.x, 0, away.z).normalize().scale(0.8);
            e.push(push.x, 0.45, push.z);
            hit++;
        }
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.MACE_SMASH_GROUND_HEAVY, SoundSource.PLAYERS, 1.0f, 0.9f);
        if (p.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.EXPLOSION, p.getX(), p.getY(), p.getZ(), 2, 0.5, 0, 0.5, 0);
            level.sendParticles(ParticleTypes.CRIT, p.getX(), p.getY() + 0.2, p.getZ(), 30, r / 2, 0.2, r / 2, 0.3);
        }
        return hit;
    }

    private static void onFall(LivingFallEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        long now = p.server.overworld().getGameTime();
        if (LEAPING.containsKey(p.getUUID()) || SAFE_LANDING.getOrDefault(p.getUUID(), 0L) >= now) event.setDamageMultiplier(0);
    }

    private static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        long now = server.overworld().getGameTime();
        // leaps: land after the first few ticks, or give up after 6 seconds
        for (Iterator<Map.Entry<UUID, Long>> it = LEAPING.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Long> e = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            long airborne = now - e.getValue();
            if (p == null || airborne > 120) {
                it.remove();
                continue;
            }
            if (airborne > 4 && (p.onGround() || p.isInWater())) {
                it.remove();
                SAFE_LANDING.put(p.getUUID(), now + 20);
                slam(p);
            }
        }
        int t = server.getTickCount();
        if (t % 40 == 0) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) refreshStats(p);
        }
        if (t % 100 == 0) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) checkBiome(p);
        }
        if (t % 10 == 0) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) aura(p);
        }
    }

    /** Hero's Aura (Lv 25): a few sparkles; Legend (Lv 50): golden. Others see it too. */
    static void aura(ServerPlayer p) {
        if (p.isSpectator() || p.isInvisible() || !(p.level() instanceof ServerLevel level)) return;
        if (has(p, "gold_aura") && !record(p).powersOff.contains("aura")) {
            level.sendParticles(ParticleTypes.WAX_ON, p.getX(), p.getY(0.6), p.getZ(), 2, 0.35, 0.5, 0.35, 0.0);
            level.sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY(0.1), p.getZ(), 1, 0.3, 0.05, 0.3, 0.0);
        } else if (has(p, "aura")) {
            level.sendParticles(ParticleTypes.ENCHANT, p.getX(), p.getY(0.8), p.getZ(), 3, 0.4, 0.5, 0.4, 0.2);
        }
    }

    /** Where to go for a level: the ring tier and how far from town it starts. */
    static String whereToGo(int level) {
        int tier = settings().tierFor(level);
        return "Tier " + tier + " lands (" + EnemyRings.start(tier) + "+ blocks from town)";
    }

    public static void forget(UUID id) {
        LEAPING.remove(id);
        SAFE_LANDING.remove(id);
    }
}
