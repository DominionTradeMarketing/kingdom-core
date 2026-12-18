package com.dominiontrademarketing.kingdomcore.relic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.combat.HeavyAttacks;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.gear.Gear;
import com.dominiontrademarketing.kingdomcore.gear.GearDefinition;
import com.dominiontrademarketing.kingdomcore.gear.GearTiers;
import com.dominiontrademarketing.kingdomcore.rules.MiningSettings;
import com.dominiontrademarketing.kingdomcore.rules.RelicSettings.Relic;
import com.dominiontrademarketing.kingdomcore.skills.Abilities;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * What each relic does (numbers in kingdom_settings/relics.json, Draft). Sideways power, like New World's
 * artifacts: one new trick each, on a cooldown, never bigger numbers than the gear ladder.
 * <ul>
 * <li><b>Golden Fleece</b>: the holder's party earns more coins ({@link Relics#coinBonus}).</li>
 * <li><b>Excalibur</b>, <b>Mjölnir</b>: weapons any class can swing, whose damage is that of the longsword or
 * hammer of the holder's own top gear tier. Excalibur hurts the undead more and its heavy attack sends a wave of
 * light; Mjölnir is thrown (right-click) and lightning jumps on.</li>
 * <li><b>Holy Grail</b>: heal yourself and allies nearby.</li>
 * <li><b>Pandora's Box</b>: once a day, a gift or an ambush.</li>
 * <li><b>Philosopher's Stone</b>: once a day, a gem up a grade or common ore into coins.</li>
 * <li><b>Gjallarhorn</b>: three ghost warriors fight beside you for a while.</li>
 * </ul>
 */
public final class RelicPowers {
    private RelicPowers() {}

    private static final ResourceLocation BLADE = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "relic_blade");
    /** Excalibur's extra damage: #minecraft:undead plus our own undead. */
    public static final TagKey<EntityType<?>> UNDEAD = TagKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "relic_undead"));
    /** What the Philosopher's Stone turns into coins. */
    public static final TagKey<Item> STONE_ORE = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "philosophers_stone_ore"));
    static final String GHOST_TAG = "kc_relic_ghost";
    static final String AMBUSH_TAG = "kc_relic_ambush";
    /** Who jumps out of Pandora's Box, by enemy ring (1..). */
    static final String[] AMBUSH = {"kingdom_core:road_bandit", "kingdom_core:carrion_ghoul", "kingdom_core:grave_knight", "kingdom_core:duskblade"};

    private static final Map<UUID, Long> WAVE_READY = new HashMap<>();
    private static boolean inWave = false;
    /** Ghost warriors out now, by their caller. */
    private static final Map<UUID, List<UUID>> GHOSTS = new HashMap<>();

    /** A Pandora's Box ambush in progress. */
    private record Ambush(UUID player, List<UUID> mobs, long endsAt, int coins) {}

    private static final List<Ambush> AMBUSHES = new ArrayList<>();

    // ------------------------------------------------------------ using a relic

    /** Right-click with a relic in hand. */
    static void use(ServerPlayer p, String id, ItemStack stack) {
        if (!Relics.isReal(p, stack)) {
            note(p, "It lies dead in your hands.");
            return;
        }
        Relic r = Relics.settings().relic(id);
        if (r == null) return;
        switch (id) {
            case "holy_grail" -> grail(p, r);
            case "pandoras_box" -> box(p, r);
            case "philosophers_stone" -> stone(p, r, stack);
            case "gjallarhorn" -> horn(p, r);
            case "mjolnir" -> hammer(p, r, stack);
            case "golden_fleece" -> note(p, "The Fleece works while you carry it: more coins for you and your party.");
            default -> { }
        }
    }

    private static void note(ServerPlayer p, String text) {
        p.displayClientMessage(Component.literal(text).withStyle(ChatFormatting.LIGHT_PURPLE), true);
    }

    /** Seconds until this relic's power is ready (0 = ready). */
    public static long waitSeconds(MinecraftServer server, String id) {
        return Math.max(0, (Relics.state(server).entry(id).readyAt - Relics.now() + 999) / 1000);
    }

    private static boolean ready(ServerPlayer p, Relic r) {
        long wait = waitSeconds(p.server, r.id());
        if (wait <= 0) return true;
        note(p, r.name() + " is resting: " + time(wait) + " left.");
        return false;
    }

    static String time(long seconds) {
        if (seconds >= 3600) return (seconds / 3600) + " h " + (seconds % 3600 / 60) + " min";
        if (seconds >= 60) return (seconds / 60) + " min " + (seconds % 60) + " s";
        return seconds + " s";
    }

    private static void rest(ServerPlayer p, Relic r, double seconds) {
        RelicState st = Relics.state(p.server);
        st.entry(r.id()).readyAt = Relics.now() + (long) (seconds * 1000);
        st.setDirty();
        p.getCooldowns().addCooldown(RelicItems.item(r.id()), (int) Math.min(seconds * 20, 20 * 60 * 10));
    }

    // ------------------------------------------------------------ Holy Grail

    private static void grail(ServerPlayer p, Relic r) {
        if (!ready(p, r)) return;
        double range = r.num("range", 12);
        ServerLevel level = p.serverLevel();
        int healed = 0;
        java.util.Set<LivingEntity> allies = new java.util.LinkedHashSet<>();
        allies.add(p);
        allies.addAll(Abilities.alliesNear(p, p.position(), range));
        for (LivingEntity e : allies) {
            e.setHealth(e.getMaxHealth());
            for (MobEffectInstance fx : List.copyOf(e.getActiveEffects())) {
                var key = BuiltInRegistries.MOB_EFFECT.getKey(fx.getEffect().value());
                if (fx.getEffect().value().getCategory() == MobEffectCategory.HARMFUL && key != null && "minecraft".equals(key.getNamespace())) {
                    e.removeEffect(fx.getEffect());
                }
            }
            e.clearFire();
            level.sendParticles(ParticleTypes.HEART, e.getX(), e.getY() + e.getBbHeight() + 0.3, e.getZ(), 6, 0.3, 0.2, 0.3, 0.02);
            if (e instanceof ServerPlayer other && other != p) note(other, p.getGameProfile().getName() + " shares the Holy Grail: you are healed.");
            healed++;
        }
        Abilities.ring(level, ParticleTypes.END_ROD, p.position().add(0, 0.2, 0), range, 48);
        level.playSound(null, p.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.8f, 1.6f);
        note(p, healed > 1 ? "The Grail heals you and " + (healed - 1) + " beside you." : "The Grail heals you.");
        rest(p, r, r.num("cooldown_seconds", 300));
    }

    // ------------------------------------------------------------ Pandora's Box

    private static void box(ServerPlayer p, Relic r) {
        ServerLevel level = p.serverLevel();
        if (level.dimension() != Level.OVERWORLD || EnemySpawns.tierAt(p.server, p.blockPosition()) < 1) {
            note(p, "The Box won't open here. Take it out into the wilds.");
            return;
        }
        if (!ready(p, r)) return;
        rest(p, r, r.num("cooldown_hours", 20) * 3600);
        level.playSound(null, p.blockPosition(), SoundEvents.CHEST_OPEN, SoundSource.PLAYERS, 1f, 0.6f);
        if (p.getRandom().nextDouble() < r.num("ambush_chance", 0.3)) ambush(p, r);
        else gift(p, r, p.getRandom().nextInt(4));
    }

    /** A gift: coins (two in four), a gem, or a blessing. */
    static void gift(ServerPlayer p, Relic r, int kind) {
        ServerLevel level = p.serverLevel();
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, p.getX(), p.getY() + 1, p.getZ(), 40, 0.5, 0.6, 0.5, 0.3);
        if (kind <= 1) {
            int min = (int) r.num("coins_min", 150), max = (int) Math.max(min, r.num("coins_max", 400));
            Coins.give(p, min + p.getRandom().nextInt(max - min + 1), "Pandora's Box");
            note(p, "Pandora's Box: a gift of coins.");
        } else if (kind == 2) {
            String gem = MiningSettings.GEMS.get(p.getRandom().nextInt(MiningSettings.GEMS.size()));
            ItemStack stack = stackOf(MiningSettings.gemId(gem, p.getRandom().nextBoolean() ? "polished" : "flawless"));
            if (stack.isEmpty()) {
                gift(p, r, 0);
                return;
            }
            String name = stack.getHoverName().getString();
            give(p, stack);
            note(p, "Pandora's Box: a gift, " + name + ".");
        } else {
            int ticks = (int) (r.num("blessing_minutes", 10) * 60 * 20);
            p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, ticks, 0, false, true));
            p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, ticks, 0, false, true));
            note(p, "Pandora's Box: a blessing. You feel light and whole.");
        }
    }

    /** An ambush: three enemies of this ring jump out. Beat them all for a rich reward. */
    static int ambush(ServerPlayer p, Relic r) {
        ServerLevel level = p.serverLevel();
        int tier = Math.max(1, EnemySpawns.tierAt(p.server, p.blockPosition()));
        String id = AMBUSH[Math.min(tier, AMBUSH.length) - 1];
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(id)).orElse(null);
        List<UUID> mobs = new ArrayList<>();
        for (int i = 0; type != null && i < 3; i++) {
            Entity e = type.create(level);
            if (!(e instanceof Mob mob)) {
                if (e != null) e.discard();
                continue;
            }
            BlockPos at = RelicSites.spot(level, p.blockPosition(), 4, 4);
            mob.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, p.getRandom().nextFloat() * 360f, 0f);
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(at), MobSpawnType.EVENT, null);
            mob.addTag(AMBUSH_TAG);
            mob.setPersistenceRequired();
            mob.setTarget(p);
            if (level.addFreshEntity(mob)) mobs.add(mob.getUUID());
            level.sendParticles(ParticleTypes.LARGE_SMOKE, at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 12, 0.3, 0.5, 0.3, 0.02);
        }
        if (mobs.isEmpty()) {
            gift(p, r, 0);
            return 0;
        }
        AMBUSHES.add(new Ambush(p.getUUID(), mobs, p.server.getTickCount() + 20L * 180, (int) r.num("ambush_coins", 500)));
        level.playSound(null, p.blockPosition(), SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 0.4f, 1.4f);
        note(p, "Pandora's Box: an ambush! Beat them all for the prize.");
        return mobs.size();
    }

    // ------------------------------------------------------------ Philosopher's Stone

    private static void stone(ServerPlayer p, Relic r, ItemStack stone) {
        ItemStack other = p.getMainHandItem() == stone ? p.getOffhandItem() : p.getMainHandItem();
        String otherId = other.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(other.getItem()).toString();
        String[] gem = MiningSettings.parseGem(otherId);
        boolean ore = !other.isEmpty() && other.is(STONE_ORE);
        if (gem == null && !ore) {
            note(p, "Hold a gem or a stack of common ore in your other hand, then use the Stone.");
            return;
        }
        if (gem != null && MiningSettings.nextQuality(gem[1]) == null) {
            note(p, "That gem is already perfect.");
            return;
        }
        if (!ready(p, r)) return;
        ServerLevel level = p.serverLevel();
        if (gem != null) {
            ItemStack better = stackOf(MiningSettings.gemId(gem[0], MiningSettings.nextQuality(gem[1])));
            if (better.isEmpty()) return;
            other.shrink(1);
            String name = better.getHoverName().getString();
            give(p, better);
            note(p, "The Stone works: " + name + ".");
        } else {
            int count = other.getCount();
            long coins = Math.round(count * r.num("ore_coins", 4));
            other.shrink(count);
            Coins.give(p, coins, "Philosopher's Stone");
            note(p, "The Stone turns " + count + " ore to gold: +" + coins + " coins.");
        }
        level.sendParticles(ParticleTypes.ENCHANT, p.getX(), p.getY() + 1.2, p.getZ(), 40, 0.4, 0.4, 0.4, 0.6);
        level.playSound(null, p.blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 1f, 1.2f);
        rest(p, r, r.num("cooldown_hours", 20) * 3600);
    }

    private static ItemStack stackOf(String itemId) {
        ResourceLocation rl = ResourceLocation.tryParse(itemId);
        return rl != null && BuiltInRegistries.ITEM.containsKey(rl) ? new ItemStack(BuiltInRegistries.ITEM.get(rl)) : ItemStack.EMPTY;
    }

    private static void give(ServerPlayer p, ItemStack stack) {
        if (!p.getInventory().add(stack)) p.drop(stack, false);
    }

    // ------------------------------------------------------------ Gjallarhorn

    private static void horn(ServerPlayer p, Relic r) {
        if (!ready(p, r)) return;
        rest(p, r, r.num("cooldown_seconds", 600));
        String who = p.getGameProfile().getName();
        for (ServerPlayer all : p.server.getPlayerList().getPlayers()) {
            all.playNotifySound(SoundEvents.RAID_HORN.value(), SoundSource.PLAYERS, all == p ? 1f : 0.5f, 0.8f);
            if (all != p) all.displayClientMessage(Component.literal("📯 Gjallarhorn sounds: " + who + " calls the dead to battle.")
                    .withStyle(ChatFormatting.LIGHT_PURPLE), true);
        }
        callGhosts(p, r);
        note(p, "The watch answers. Three ghost warriors fight beside you.");
    }

    /** Puts the ghost warriors out and has them strike once a second. Returns how many came. */
    static int callGhosts(ServerPlayer p, Relic r) {
        dismissGhosts(p.server, p.getUUID());
        ServerLevel level = p.serverLevel();
        int count = (int) r.num("warriors", 3), seconds = (int) r.num("seconds", 20);
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Vec3 at = around(p, i, count, 1.6);
            Entity ghost = ghost(level, at);
            if (ghost != null) ids.add(ghost.getUUID());
            level.sendParticles(ParticleTypes.SOUL, at.x, at.y + 1, at.z, 14, 0.2, 0.6, 0.2, 0.02);
        }
        GHOSTS.put(p.getUUID(), ids);
        UUID caller = p.getUUID();
        for (int s = 1; s <= seconds; s++) {
            Abilities.later(p.server, s * 20, () -> {
                ServerPlayer owner = Relics.online(p.server, caller);
                if (owner != null && GHOSTS.get(caller) == ids) strike(owner, r, ids);
            });
        }
        Abilities.later(p.server, seconds * 20 + 5, () -> {
            if (GHOSTS.get(caller) == ids) dismissGhosts(p.server, caller);
        });
        return ids.size();
    }

    private static Vec3 around(ServerPlayer p, int i, int count, double radius) {
        double a = Math.toRadians(p.getYRot()) + Math.PI * 2 * i / Math.max(1, count);
        return p.position().add(Math.cos(a) * radius, 0, Math.sin(a) * radius);
    }

    /** A ghost warrior: an unseen figure in armor that can't be touched. It strikes through {@link #strike}. */
    @Nullable
    private static Entity ghost(ServerLevel level, Vec3 at) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:armor_stand");
        tag.putBoolean("Invisible", true);
        tag.putBoolean("NoGravity", true);
        tag.putBoolean("Invulnerable", true);
        tag.putBoolean("ShowArms", true);
        tag.putBoolean("NoBasePlate", true);
        tag.putBoolean("Marker", true);
        tag.putBoolean("Glowing", true);
        ListTag armor = new ListTag();
        armor.add(new CompoundTag());
        armor.add(new CompoundTag());
        armor.add(new ItemStack(Items.CHAINMAIL_CHESTPLATE).save(level.registryAccess()));
        armor.add(new ItemStack(Items.IRON_HELMET).save(level.registryAccess()));
        tag.put("ArmorItems", armor);
        ListTag hands = new ListTag();
        hands.add(new ItemStack(Items.IRON_SWORD).save(level.registryAccess()));
        hands.add(new ItemStack(Items.SHIELD).save(level.registryAccess()));
        tag.put("HandItems", hands);
        ListTag tags = new ListTag();
        tags.add(StringTag.valueOf(GHOST_TAG));
        tag.put("Tags", tags);
        Entity e = EntityType.loadEntityRecursive(tag, level, made -> {
            made.moveTo(at.x, at.y, at.z, level.getRandom().nextFloat() * 360f, 0f);
            return made;
        });
        if (e == null) return null;
        level.addFreshEntity(e);
        return level.getEntity(e.getUUID()) != null ? e : null;
    }

    /** Each ghost steps to an enemy near its caller and strikes it. Damage grows a little with the caller's gear tier. */
    static int strike(ServerPlayer p, Relic r, List<UUID> ids) {
        ServerLevel level = p.serverLevel();
        List<LivingEntity> enemies = new ArrayList<>(Abilities.enemiesNear(p, p.position(), r.num("strike_range", 10)));
        enemies.sort(Comparator.comparingDouble(e -> e.distanceToSqr(p)));
        float damage = (float) (r.num("strike_damage", 6) * (1 + 0.1 * (GearTiers.allowed(p) - 1)));
        int hits = 0;
        for (int i = 0; i < ids.size(); i++) {
            Entity ghost = level.getEntity(ids.get(i));
            if (ghost == null) continue;
            if (enemies.isEmpty()) {
                Vec3 at = around(p, i, ids.size(), 1.6);
                ghost.moveTo(at.x, at.y, at.z, p.getYRot(), 0f);
                continue;
            }
            LivingEntity target = enemies.get(i % enemies.size());
            if (!target.isAlive()) continue;
            Vec3 dir = target.position().subtract(p.position());
            Vec3 flat = new Vec3(dir.x, 0, dir.z);
            Vec3 side = flat.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : flat.normalize();
            Vec3 at = target.position().subtract(side.scale(target.getBbWidth() / 2 + 0.8));
            float yaw = (float) (Math.toDegrees(Math.atan2(-side.x, side.z)));
            ghost.moveTo(at.x, at.y, at.z, yaw, 0f);
            if (Abilities.hit(p, target, damage)) hits++;
            level.sendParticles(ParticleTypes.SWEEP_ATTACK, target.getX(), target.getY() + target.getBbHeight() / 2, target.getZ(), 1, 0, 0, 0, 0);
            level.sendParticles(ParticleTypes.SOUL, at.x, at.y + 1, at.z, 4, 0.2, 0.5, 0.2, 0.01);
            level.playSound(null, target.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.5f, 0.7f);
        }
        return hits;
    }

    static void dismissGhosts(MinecraftServer server, UUID caller) {
        List<UUID> ids = GHOSTS.remove(caller);
        if (ids == null) return;
        for (ServerLevel level : server.getAllLevels()) {
            for (UUID id : ids) {
                Entity e = level.getEntity(id);
                if (e == null) continue;
                level.sendParticles(ParticleTypes.SOUL, e.getX(), e.getY() + 1, e.getZ(), 10, 0.2, 0.6, 0.2, 0.02);
                e.discard();
            }
        }
    }

    /** True for a ghost warrior that belongs to a call still running (others are leftovers and fade). */
    static boolean liveGhost(UUID id) {
        for (List<UUID> ids : GHOSTS.values()) if (ids.contains(id)) return true;
        return false;
    }

    static boolean liveAmbusher(UUID id) {
        for (Ambush a : AMBUSHES) if (a.mobs().contains(id)) return true;
        return false;
    }

    // ------------------------------------------------------------ Mjölnir

    private static void hammer(ServerPlayer p, Relic r, ItemStack stack) {
        if (p.getCooldowns().isOnCooldown(stack.getItem())) return;
        ServerLevel level = p.serverLevel();
        double range = r.num("throw_range", 16);
        LivingEntity target = Abilities.lookTarget(p, range);
        Vec3 from = p.getEyePosition().subtract(0, 0.3, 0);
        Vec3 to = target != null ? target.position().add(0, target.getBbHeight() / 2, 0) : Abilities.lookPoint(p, range);
        Abilities.line(level, ParticleTypes.ELECTRIC_SPARK, from, to, 0.4);
        Abilities.line(level, ParticleTypes.CRIT, from, to, 0.8);
        level.playSound(null, p.blockPosition(), SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, 1f, 0.6f);
        p.getCooldowns().addCooldown(stack.getItem(), (int) (r.num("throw_cooldown_seconds", 8) * 20));
        Abilities.later(p.server, 8, () -> level.playSound(null, p.blockPosition(), SoundEvents.ANVIL_PLACE, SoundSource.PLAYERS, 0.3f, 1.6f));
        if (target == null) return;
        float damage = (float) p.getAttributeValue(Attributes.ATTACK_DAMAGE);
        Abilities.hit(p, target, damage);
        bolt(level, target.position());
        int left = (int) r.num("chain_targets", 3);
        List<LivingEntity> near = new ArrayList<>(Abilities.enemiesNear(p, target.position(), r.num("chain_range", 5)));
        near.sort(Comparator.comparingDouble(e -> e.distanceToSqr(target)));
        for (LivingEntity e : near) {
            if (e == target || left <= 0) continue;
            left--;
            Abilities.line(level, ParticleTypes.ELECTRIC_SPARK, to, e.position().add(0, e.getBbHeight() / 2, 0), 0.4);
            Abilities.hit(p, e, (float) (damage * r.num("chain_share", 0.5)));
        }
    }

    /** Lightning to look at: no fire, no damage. */
    static void bolt(ServerLevel level, Vec3 at) {
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt == null) return;
        bolt.moveTo(at);
        bolt.setVisualOnly(true);
        level.addFreshEntity(bolt);
    }

    // ------------------------------------------------------------ the relic weapons

    /** The melee damage a relic weapon should show for this player: their top tier's longsword or hammer. */
    static double bladeDamage(ServerPlayer p, RelicItems.RelicBlade blade) {
        GearDefinition.WeaponType type = "mjolnir".equals(blade.relicId()) ? GearDefinition.WeaponType.HAMMER : GearDefinition.WeaponType.LONGSWORD;
        int allowed = GearTiers.allowed(p);
        GearDefinition best = null;
        for (GearDefinition d : Gear.definitions()) {
            if (d.weapon() != null && d.weapon().type() == type && d.tier() <= allowed && (best == null || d.tier() > best.tier())) best = d;
        }
        return best == null ? blade.baseDamage : Math.max(blade.baseDamage, best.weapon().damage());
    }

    /** Twice a second: a held relic weapon hits like the holder's own top gear tier. */
    static void passive(ServerPlayer p) {
        AttributeInstance attack = p.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attack == null) return;
        ItemStack held = p.getMainHandItem();
        if (held.getItem() instanceof RelicItems.RelicBlade blade && Relics.isReal(p, held)) {
            double extra = bladeDamage(p, blade) - blade.baseDamage;
            if (extra > 0) attack.addOrUpdateTransientModifier(new AttributeModifier(BLADE, extra, AttributeModifier.Operation.ADD_VALUE));
            else attack.removeModifier(BLADE);
        } else if (attack.hasModifier(BLADE)) {
            attack.removeModifier(BLADE);
        }
    }

    static void clear(ServerPlayer p) {
        AttributeInstance attack = p.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attack != null) attack.removeModifier(BLADE);
        dismissGhosts(p.server, p.getUUID());
    }

    /** Excalibur: more damage to the undead, and a heavy attack sends out a wave of light. */
    static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (inWave || victim.level().isClientSide() || !(event.getSource().getEntity() instanceof ServerPlayer p) || p == victim) return;
        if (event.getSource().getDirectEntity() != p || Abilities.isSkillHit()) return;
        ItemStack held = p.getMainHandItem();
        if (!"excalibur".equals(RelicItems.relicOf(held)) || !Relics.isReal(p, held)) return;
        Relic r = Relics.settings().relic("excalibur");
        if (r == null) return;
        if (victim.getType().is(UNDEAD)) event.setAmount((float) (event.getAmount() * (1 + r.num("undead_bonus", 0.25))));
        long now = p.server.getTickCount();
        if (HeavyAttacks.isHeavyNow(p) && now >= WAVE_READY.getOrDefault(p.getUUID(), 0L)) {
            WAVE_READY.put(p.getUUID(), now + (long) (r.num("wave_cooldown_seconds", 4) * 20));
            lightWave(p, victim, (float) (event.getAmount() * r.num("wave_share", 0.5)), r.num("wave_range", 7));
        }
    }

    /** The wave of light: hits every other enemy in front of the player. Returns how many. */
    static int lightWave(ServerPlayer p, @Nullable LivingEntity first, float damage, double range) {
        ServerLevel level = p.serverLevel();
        Vec3 from = p.position().add(0, 1.0, 0);
        Vec3 look = Abilities.flatLook(p);
        Vec3 side = new Vec3(-look.z, 0, look.x);
        for (double off = -1.5; off <= 1.5; off += 0.75) {
            Abilities.line(level, ParticleTypes.END_ROD, from.add(side.scale(off * 0.3)), from.add(look.scale(range)).add(side.scale(off)), 0.6);
        }
        level.playSound(null, p.blockPosition(), SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 0.7f, 1.8f);
        int hits = 0;
        inWave = true;
        try {
            for (LivingEntity e : Abilities.enemiesInFront(p, range, 0.6)) {
                if (e == first) continue;
                if (Abilities.hit(p, e, damage)) hits++;
            }
        } finally {
            inWave = false;
        }
        return hits;
    }

    // ------------------------------------------------------------ upkeep

    static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 13 || AMBUSHES.isEmpty()) return;
        Iterator<Ambush> it = AMBUSHES.iterator();
        while (it.hasNext()) {
            Ambush a = it.next();
            ServerPlayer p = Relics.online(server, a.player());
            int alive = 0;
            if (p != null) {
                for (UUID id : a.mobs()) {
                    Entity e = p.serverLevel().getEntity(id);
                    if (e instanceof LivingEntity l && l.isAlive()) alive++;
                }
            }
            boolean over = p == null || server.getTickCount() > a.endsAt();
            if (alive == 0 && p != null && !over) {
                Coins.give(p, a.coins(), "Pandora's ambush beaten");
                ItemStack gem = stackOf(MiningSettings.gemId(MiningSettings.GEMS.get(p.getRandom().nextInt(MiningSettings.GEMS.size())), "flawless"));
                if (!gem.isEmpty()) give(p, gem);
                note(p, "The ambush is beaten. Pandora pays her debts.");
                it.remove();
            } else if (over) {
                for (ServerLevel level : server.getAllLevels()) {
                    for (UUID id : a.mobs()) {
                        Entity e = level.getEntity(id);
                        if (e != null) e.discard();
                    }
                }
                it.remove();
            }
        }
    }

    /** For tests. */
    static void reset(MinecraftServer server) {
        for (UUID caller : List.copyOf(GHOSTS.keySet())) dismissGhosts(server, caller);
        for (Ambush a : AMBUSHES) {
            for (ServerLevel level : server.getAllLevels()) {
                for (UUID id : a.mobs()) {
                    Entity e = level.getEntity(id);
                    if (e != null) e.discard();
                }
            }
        }
        AMBUSHES.clear();
        WAVE_READY.clear();
    }

    /** Coins a stack of ore is worth to the Stone (for the boot check). */
    static long oreCoins(Relic r, int count) {
        return Math.round(count * r.num("ore_coins", 4));
    }
}
