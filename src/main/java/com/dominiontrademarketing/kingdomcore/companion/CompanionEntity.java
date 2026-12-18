package com.dominiontrademarketing.kingdomcore.companion;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.rules.CompanionDefinition;
import com.dominiontrademarketing.kingdomcore.skills.Abilities;

import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A companion that follows its owner and fights beside them, like a Skyrim follower, a Diablo mercenary or an FFXIV
 * Trust: every companion attacks what you attack (or what attacks you), and has a role it plays on its own.
 * <ul>
 * <li>Healer (Cleric): a quick heal on anyone near under 90% health, a big heal on anyone under 40%, a blessing when a
 * fight starts (shield, regen, cleanse), and a smite between heals (double on undead).</li>
 * <li>Tank (Vanguard): pulls monsters off you onto itself and gives everyone near Resistance.</li>
 * <li>Damage (Berserker, Stormcaller): hits hard; leaps or calls lightning every few seconds.</li>
 * <li>Support (Alchemist): Strength on everyone near; flasks weaken monsters.</li>
 * </ul>
 * It says what it's doing (short lines on the owner's action bar, and its status on the party frame), so players can see
 * it working. Never saved to disk: the owner's saved data says whether it should be out, and it is re-created near them.
 *
 * <p>Play test 2026-12-18: "I have a cleric and he's doing nothing". Before this, companions never attacked and the
 * Cleric only healed 2 hearts every 5 seconds when someone was hurt, with two small heart particles.
 */
public class CompanionEntity extends PathfinderMob implements com.dominiontrademarketing.kingdomcore.util.Skinned {
    private static final EntityDataAccessor<String> COMPANION_ID = SynchedEntityData.defineId(CompanionEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> SKIN = SynchedEntityData.defineId(CompanionEntity.class, EntityDataSerializers.STRING);

    /** Monsters further than this from the owner are left alone; the companion stays with its owner. */
    static final double LEASH = 16.0;
    /** Ticks between barks, so the action bar isn't spammed. */
    private static final int BARK_GAP = 20 * 8;
    /** Healer: under this share of health gets the quick heal, under SAVE_AT the big one. */
    static final float HEAL_AT = 0.9f, SAVE_AT = 0.4f;
    static final int SAVE_COOLDOWN = 20 * 15, BLESS_COOLDOWN = 20 * 30;

    @Nullable
    private UUID ownerId;
    /** The boot check's fake owner (fake players aren't in the player list). Null for real players. */
    @Nullable
    private ServerPlayer fakeOwner;
    @Nullable
    private LivingEntity foe;
    private int abilityCooldown;
    private int attackCooldown;
    private int healCooldown;
    private int saveCooldown;
    private int blessCooldown;
    private int barkCooldown;
    private int lastFightTick = -1000;
    /** Ability strength and reach from clan training (1 = untrained), and how its attacks grow with the owner's level. */
    private float power = 1f;
    private double reach = 1.0;
    private float levelScale = 1f;
    /** What it's doing right now, for the party frame ("Healing H0rizin"), until {@link #doingUntil}. */
    private String doing = "";
    private int doingUntil;

    public CompanionEntity(EntityType<? extends CompanionEntity> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.32)
                .add(Attributes.FOLLOW_RANGE, 32.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.5);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(COMPANION_ID, "");
        builder.define(SKIN, "minecraft:textures/entity/player/wide/steve.png");
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new FollowOwnerGoal(this));
        this.goalSelector.addGoal(2, new FightGoal(this));
        this.goalSelector.addGoal(3, new LookAtPlayerGoal(this, Player.class, 8.0f));
        this.goalSelector.addGoal(4, new RandomLookAroundGoal(this));
    }

    void setup(CompanionDefinition def, ServerPlayer owner) {
        this.ownerId = owner.getUUID();
        this.fakeOwner = owner instanceof net.neoforged.neoforge.common.util.FakePlayer ? owner : null;
        this.entityData.set(COMPANION_ID, def.id());
        this.entityData.set(SKIN, def.skin());
        // clan training: more health and a stronger ability per level, a wider one once empowered
        int trained = KingdomData.get(owner.server).player(owner.getUUID()).companionLevel(def.id());
        var training = Definitions.clanNpcs().training();
        this.power = (float) training.power(trained);
        this.reach = trained >= training.empoweredLevel() ? 1.5 : 1.0;
        // keeps up with the owner: +3% damage and +4% health per player level (Lv 45: about x2.3 / x2.8)
        int lv = Math.max(1, com.dominiontrademarketing.kingdomcore.level.Levels.level(owner));
        this.levelScale = 1f + 0.03f * (lv - 1);
        this.setCustomName(Component.literal(owner.getGameProfile().getName() + "'s " + def.name()
                + (trained > 1 ? " (Lv " + trained + ")" : "")).append(Component.literal(" · " + def.role()).withStyle(ChatFormatting.GRAY)));
        this.setCustomNameVisible(true);
        float health = (float) (def.maxHealth() * training.health(trained) * (1 + 0.04 * (lv - 1)));
        this.getAttribute(Attributes.MAX_HEALTH).setBaseValue(health);
        this.setHealth(health);
        equip(EquipmentSlot.MAINHAND, def.hand());
        equip(EquipmentSlot.OFFHAND, def.offhand());
        this.abilityCooldown = 20;
        this.attackCooldown = 10;
    }

    private void equip(EquipmentSlot slot, String item) {
        if (item.isEmpty()) return;
        var rl = ResourceLocation.tryParse(item);
        if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) return;
        setItemSlot(slot, new ItemStack(BuiltInRegistries.ITEM.get(rl)));
        setDropChance(slot, 0f);
    }

    public String companionId() {
        return this.entityData.get(COMPANION_ID);
    }

    @Nullable
    public CompanionDefinition definition() {
        return Definitions.companions().get(companionId());
    }

    @Override
    public String skin() {
        return this.entityData.get(SKIN);
    }

    @Nullable
    public UUID ownerId() {
        return ownerId;
    }

    @Nullable
    public ServerPlayer owner() {
        if (ownerId == null || !(level() instanceof ServerLevel sl)) return null;
        ServerPlayer p = sl.getServer().getPlayerList().getPlayer(ownerId);
        if (p == null && fakeOwner != null && !fakeOwner.isRemoved()) return fakeOwner;
        return p;
    }

    /** The monster it is fighting, or null. */
    @Nullable
    public LivingEntity foe() {
        return foe;
    }

    /** Short status for the party frame: what it just did, else "Fighting" or "Following". */
    public String status() {
        if (tickCount < doingUntil && !doing.isEmpty()) return doing;
        return foe != null ? "Fighting" : "Following";
    }

    private void doing(String what) {
        doing = what;
        doingUntil = tickCount + 40;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) return;
        ServerPlayer owner = owner();
        if (owner == null || owner.level() != level() || owner.isSpectator() || !CompanionManager.isCurrent(this)) {
            // CompanionManager re-creates it next to the owner if it should still be out. A copy that isn't the
            // owner's current companion (play test 2026-12-18: two Clerics side by side) removes itself.
            discard();
            return;
        }
        if (distanceToSqr(owner) > 24 * 24 && owner.onGround()) {
            moveTo(owner.getX(), owner.getY(), owner.getZ(), getYRot(), getXRot());
            getNavigation().stop();
            foe = null;
        }
        CompanionDefinition def = definition();
        if (def == null) return;
        if (tickCount % 10 == 0) pickFoe(owner);
        if (foe != null) {
            if (lastFightTick < tickCount - 200) bark(owner, def, "fight", false);
            lastFightTick = tickCount;
        }
        if (barkCooldown > 0) barkCooldown--;
        if (healCooldown > 0) healCooldown--;
        if (saveCooldown > 0) saveCooldown--;
        if (blessCooldown > 0) blessCooldown--;
        if (attackCooldown > 0) attackCooldown--;
        if ("heal".equals(def.ability()) && tickCount % 5 == 0) healerTick(def, owner);
        if (--abilityCooldown <= 0) {
            abilityCooldown = def.intervalSeconds() * 20;
            useAbility(def, owner, false);
        }
        // catches its breath out of a fight: 1 health a second
        if (foe == null && tickCount - lastFightTick > 100 && tickCount % 20 == 0 && getHealth() < getMaxHealth()) heal(1f);
    }

    // ------------------------------------------------------------ who to fight

    /** Whether a monster is in a fight with us: after a player or companion, or one the owner hit or was hit by lately. */
    boolean inFight(LivingEntity e, ServerPlayer owner) {
        if (!(e instanceof Mob m) || !Abilities.isEnemy(e, owner)) return false;
        if (e instanceof com.dominiontrademarketing.kingdomcore.mount.MountEntity) return false;
        if (m.getTarget() instanceof Player p && !p.isSpectator() || m.getTarget() instanceof CompanionEntity) return true;
        if (owner.getLastHurtMob() == e && owner.tickCount - owner.getLastHurtMobTimestamp() < 200) return true;
        return owner.getLastHurtByMob() == e || getLastHurtByMob() == e;
    }

    /**
     * Picks the monster to fight, like a pet's assist: first what the owner is hitting, then what is hitting the owner,
     * then the nearest monster in the fight. Only monsters within {@link #LEASH} blocks of the owner, so it never runs off.
     * Neutral monsters nobody upset (Greenwood elves, Grimtooth waiting for his toll) are left alone.
     */
    private void pickFoe(ServerPlayer owner) {
        if (foe != null && (!foe.isAlive() || foe.distanceToSqr(owner) > LEASH * LEASH * 1.4 || !inFight(foe, owner))) foe = null;
        LivingEntity hit = owner.getLastHurtMob();
        if (hit != null && hit != foe && hit.isAlive() && hit.distanceToSqr(owner) < LEASH * LEASH && inFight(hit, owner)
                && owner.tickCount - owner.getLastHurtMobTimestamp() < 60) {
            foe = hit;
            return;
        }
        if (foe != null) return;
        LivingEntity by = owner.getLastHurtByMob();
        if (by != null && by.isAlive() && by.distanceToSqr(owner) < LEASH * LEASH && inFight(by, owner)) {
            foe = by;
            return;
        }
        LivingEntity best = null;
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, owner.getBoundingBox().inflate(LEASH),
                x -> x.isAlive() && inFight(x, owner))) {
            if (best == null || distanceToSqr(e) < distanceToSqr(best)) best = e;
        }
        foe = best;
    }

    /** Players (not spectators) and companions near the companion. */
    private List<LivingEntity> allies(double radius, ServerPlayer owner) {
        var area = getBoundingBox().inflate(radius * reach);
        List<LivingEntity> out = new ArrayList<>(level().getEntitiesOfClass(LivingEntity.class, area, Abilities::isAlly));
        // the owner always counts when in reach (also covers owners the area search can't see, like the boot check's fake player)
        if (!out.contains(owner) && owner.isAlive() && !owner.isSpectator() && area.intersects(owner.getBoundingBox())) out.add(owner);
        return out;
    }

    // ------------------------------------------------------------ basic attack

    private float attackDamage(CompanionDefinition def) {
        return def.attackDamage() * power * levelScale;
    }

    /** Melee swing, or a bolt for ranged companions. Called by {@link FightGoal} when in range and ready. */
    void attack(CompanionDefinition def, LivingEntity target) {
        ServerLevel level = (ServerLevel) level();
        float dmg = attackDamage(def);
        attackCooldown = Math.round(def.attackSeconds() * 20);
        swing(InteractionHand.MAIN_HAND);
        if (!def.ranged()) {
            target.hurt(level.damageSources().mobAttack(this), dmg);
            level.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY(0.6), target.getZ(), 6, 0.3, 0.3, 0.3, 0.1);
            sound(SoundEvents.PLAYER_ATTACK_STRONG, 0.7f, 1.0f);
            return;
        }
        ServerPlayer owner = owner();
        DamageSource src = level.damageSources().indirectMagic(this, owner != null ? owner : this);
        switch (def.ability()) {
            case "heal" -> {
                // Smite: holy light, double on undead
                if (target.getType().is(EntityTypeTags.UNDEAD)) dmg *= 2;
                beam(target, ParticleTypes.END_ROD);
                level.sendParticles(ParticleTypes.FLASH, target.getX(), target.getY(0.6), target.getZ(), 1, 0, 0, 0, 0);
                sound(SoundEvents.AMETHYST_BLOCK_RESONATE, 0.8f, 1.6f);
                doing("Smiting");
            }
            case "strength" -> {
                // a flask: weakens the monster so it hits softer
                beam(target, ParticleTypes.WITCH);
                level.sendParticles(ParticleTypes.SPLASH, target.getX(), target.getY(0.8), target.getZ(), 20, 0.4, 0.3, 0.4, 0.1);
                target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 20 * 5, 0), this);
                sound(SoundEvents.SPLASH_POTION_BREAK, 0.7f, 1.0f);
                doing("Weakening");
            }
            default -> {
                beam(target, ParticleTypes.ELECTRIC_SPARK);
                sound(SoundEvents.BLAZE_SHOOT, 0.5f, 1.6f);
            }
        }
        target.hurt(src, dmg);
    }

    /** A line of particles from its hands to the target, so you see who it hit or healed. */
    private void beam(LivingEntity target, ParticleOptions particle) {
        ServerLevel level = (ServerLevel) level();
        Vec3 from = position().add(0, getBbHeight() * 0.75, 0);
        Vec3 to = target.position().add(0, target.getBbHeight() * 0.55, 0);
        Vec3 step = to.subtract(from);
        int n = Math.max(3, (int) (step.length() * 2.5));
        for (int i = 1; i <= n; i++) {
            Vec3 p = from.add(step.scale(i / (double) n));
            level.sendParticles(particle, p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0);
        }
    }

    private void sound(SoundEvent sound, float volume, float pitch) {
        level().playSound(null, getX(), getY(), getZ(), sound, SoundSource.NEUTRAL, volume, pitch);
    }

    // ------------------------------------------------------------ role abilities

    /** Uses the role ability right now (boot check; its fake players aren't in the player list, so the owner is passed in). */
    public void useAbilityNow(ServerPlayer owner) {
        CompanionDefinition def = definition();
        if (def == null) return;
        if (foe == null) pickFoe(owner);
        useAbility(def, owner, true);
    }

    private void useAbility(CompanionDefinition def, ServerPlayer owner, boolean now) {
        switch (def.ability()) {
            case "heal" -> {
                if (now) {
                    healCooldown = 0;
                    healerTick(def, owner);
                }
            }
            case "strength" -> buffAllies(def, owner, MobEffects.DAMAGE_BOOST, ParticleTypes.ANGRY_VILLAGER, SoundEvents.BREWING_STAND_BREW);
            case "resistance" -> buffAllies(def, owner, MobEffects.DAMAGE_RESISTANCE, ParticleTypes.ENCHANTED_HIT, SoundEvents.ARMOR_EQUIP_NETHERITE.value());
            case "taunt" -> {
                buffAllies(def, owner, MobEffects.DAMAGE_RESISTANCE, ParticleTypes.ENCHANTED_HIT, SoundEvents.ARMOR_EQUIP_NETHERITE.value());
                taunt(def, owner);
            }
            case "lightning" -> lightning(def, owner);
            case "burst" -> burst(def, owner);
            default -> { }
        }
    }

    /** Alchemist and Vanguard: a potion effect on everyone near, a little longer than the interval so it never drops. */
    private void buffAllies(CompanionDefinition def, ServerPlayer owner, Holder<MobEffect> effect, SimpleParticleType particle, SoundEvent sound) {
        ServerLevel level = (ServerLevel) level();
        int amplifier = Math.max(0, Math.round(def.amount() * power) - 1);
        int ticks = (def.intervalSeconds() + 2) * 20;
        List<LivingEntity> allies = allies(def.radius(), owner);
        for (LivingEntity ally : allies) {
            ally.addEffect(new MobEffectInstance(effect, ticks, amplifier, true, true), this);
            level.sendParticles(particle, ally.getX(), ally.getY(1.0) + 0.3, ally.getZ(), 3, 0.3, 0.2, 0.3, 0);
        }
        if (!allies.isEmpty()) sound(sound, 0.6f, 1.2f);
    }

    /** Vanguard: monsters near that are after a player or another companion turn on the Vanguard instead. */
    private int taunt(CompanionDefinition def, ServerPlayer owner) {
        ServerLevel level = (ServerLevel) level();
        int pulled = 0;
        for (Mob m : level.getEntitiesOfClass(Mob.class, getBoundingBox().inflate(def.radius() * reach),
                x -> x.isAlive() && inFight(x, owner) && x.getTarget() != this)) {
            m.setTarget(this);
            m.setLastHurtByMob(this);
            level.sendParticles(ParticleTypes.ANGRY_VILLAGER, m.getX(), m.getY(1.0) + 0.4, m.getZ(), 2, 0.2, 0.1, 0.2, 0);
            pulled++;
        }
        if (pulled > 0) {
            swing(InteractionHand.OFF_HAND);
            sound(SoundEvents.SHIELD_BLOCK, 1f, 0.8f);
            level.sendParticles(ParticleTypes.ENCHANTED_HIT, getX(), getY(0.6), getZ(), 20, 0.6, 0.4, 0.6, 0.2);
            doing("Taunting " + pulled);
            bark(owner, def, "taunt", false);
        }
        return pulled;
    }

    /** Stormcaller: calls a lightning strike (no fire, no harm to friends) on the monster it fights. */
    private void lightning(CompanionDefinition def, ServerPlayer owner) {
        LivingEntity target = foe != null && foe.distanceToSqr(this) < def.radius() * def.radius() * reach * reach ? foe : null;
        if (target == null) return;
        ServerLevel level = (ServerLevel) level();
        net.minecraft.world.entity.LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt != null) {
            bolt.moveTo(target.getX(), target.getY(), target.getZ());
            bolt.setVisualOnly(true);
            level.addFreshEntity(bolt);
        }
        target.hurt(level.damageSources().indirectMagic(this, owner), def.amount() * power * levelScale);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, target.getX(), target.getY(0.5), target.getZ(), 20, 0.4, 0.6, 0.4, 0.1);
        doing("Lightning!");
    }

    /** Berserker: leaps at the monster it fights and hits it hard, splashing a little onto monsters next to it. */
    private void burst(CompanionDefinition def, ServerPlayer owner) {
        LivingEntity target = foe != null && foe.distanceToSqr(this) < def.radius() * def.radius() * reach * reach ? foe : null;
        if (target == null) return;
        ServerLevel level = (ServerLevel) level();
        var dir = target.position().subtract(position());
        if (dir.lengthSqr() > 4) {
            var to = target.position().subtract(dir.normalize().scale(1.2));
            teleportTo(to.x, target.getY(), to.z);
        }
        getLookControl().setLookAt(target);
        swing(InteractionHand.MAIN_HAND);
        float damage = def.amount() * power * levelScale;
        target.hurt(level.damageSources().mobAttack(this), damage);
        for (LivingEntity near : level.getEntitiesOfClass(LivingEntity.class, target.getBoundingBox().inflate(2.0),
                e -> e != target && e.isAlive() && inFight(e, owner))) {
            near.hurt(level.damageSources().mobAttack(this), damage * 0.4f);
        }
        level.sendParticles(ParticleTypes.SWEEP_ATTACK, target.getX(), target.getY(0.5), target.getZ(), 3, 0.5, 0.2, 0.5, 0);
        sound(SoundEvents.PLAYER_ATTACK_STRONG, 1f, 0.9f);
        doing("Leap strike!");
    }

    // ------------------------------------------------------------ healer

    /**
     * Cleric, checked 4 times a second. Like a healer in an FFXIV duty: save whoever is about to fall, keep everyone
     * topped up, and bless the group as a fight starts. Heals are a share of the target's max health, so they keep up as
     * players level.
     */
    private void healerTick(CompanionDefinition def, ServerPlayer owner) {
        ServerLevel level = (ServerLevel) level();
        List<LivingEntity> allies = allies(def.radius(), owner);
        boolean fighting = foe != null || owner.getLastHurtByMob() != null;
        if (fighting && blessCooldown <= 0 && !allies.isEmpty()) {
            blessCooldown = BLESS_COOLDOWN;
            for (LivingEntity a : allies) {
                a.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 20 * 8, 0, false, true), this);
                a.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 20 * 12, 0, false, true), this);
                for (Holder<MobEffect> bad : List.of(MobEffects.POISON, MobEffects.WITHER, MobEffects.BLINDNESS, MobEffects.DARKNESS)) a.removeEffect(bad);
                level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, a.getX(), a.getY(0.6), a.getZ(), 16, 0.4, 0.6, 0.4, 0.2);
            }
            swing(InteractionHand.OFF_HAND);
            sound(SoundEvents.BEACON_POWER_SELECT, 0.8f, 1.4f);
            doing("Blessing");
            bark(owner, def, "bless", false);
        }
        LivingEntity worst = null;
        for (LivingEntity a : allies) {
            if (a.isDeadOrDying() || a.getHealth() >= a.getMaxHealth() * HEAL_AT) continue;
            if (worst == null || a.getHealth() / a.getMaxHealth() < worst.getHealth() / worst.getMaxHealth()) worst = a;
        }
        if (worst == null) return;
        boolean save = worst.getHealth() < worst.getMaxHealth() * SAVE_AT && saveCooldown <= 0;
        if (!save && healCooldown > 0) return;
        float share = (save ? 0.30f : def.amount() / 100f) * power;
        float amount = Math.max(3f, worst.getMaxHealth() * share);
        worst.heal(amount);
        if (save) {
            saveCooldown = SAVE_COOLDOWN;
            worst.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 20 * 5, 1, false, true), this);
        }
        healCooldown = def.intervalSeconds() * 20;
        getLookControl().setLookAt(worst);
        swing(InteractionHand.MAIN_HAND);
        if (worst != this) beam(worst, ParticleTypes.END_ROD);
        level.sendParticles(ParticleTypes.HEART, worst.getX(), worst.getY(1.0) + 0.3, worst.getZ(), save ? 8 : 4, 0.4, 0.3, 0.4, 0);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, worst.getX(), worst.getY(0.5), worst.getZ(), 10, 0.4, 0.6, 0.4, 0);
        sound(save ? SoundEvents.TOTEM_USE : SoundEvents.AMETHYST_BLOCK_CHIME, save ? 0.5f : 1.0f, save ? 1.5f : 1.2f);
        String who = worst == owner ? "you" : worst instanceof Player p ? p.getGameProfile().getName() : worst.getName().getString();
        doing((save ? "Saving " : "Healing ") + who);
        if (save) bark(owner, def, "save", true);
        else bark(owner, def, "heal", false);
    }

    // ------------------------------------------------------------ barks

    /** A short line on the owner's action bar, at most every 8 seconds unless {@code always}. */
    void bark(ServerPlayer owner, CompanionDefinition def, String kind, boolean always) {
        List<String> lines = def.barks(kind);
        if (lines.isEmpty() || (!always && barkCooldown > 0)) return;
        barkCooldown = BARK_GAP;
        String line = lines.get(getRandom().nextInt(lines.size()));
        owner.displayClientMessage(Component.literal(def.name() + ": ").withStyle(ChatFormatting.AQUA)
                .append(Component.literal(line).withStyle(ChatFormatting.WHITE)), true);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        // No friendly fire from players.
        if (source.getEntity() instanceof Player) return false;
        return super.hurt(source, amount);
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (!level().isClientSide) {
            ServerPlayer owner = owner();
            CompanionDefinition def = definition();
            if (owner != null && def != null) bark(owner, def, "down", true);
            CompanionManager.onKnockedOut(this);
        }
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    protected boolean shouldDropLoot() {
        return false;
    }

    /** Walks after the owner when more than 4 blocks away and not fighting, or more than 12 away even in a fight. */
    private static final class FollowOwnerGoal extends Goal {
        private final CompanionEntity companion;
        private int repath;

        FollowOwnerGoal(CompanionEntity companion) {
            this.companion = companion;
            setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        private double startAt() {
            return companion.foe != null ? 12 * 12 : 16;
        }

        @Override
        public boolean canUse() {
            ServerPlayer owner = companion.owner();
            return owner != null && companion.distanceToSqr(owner) > startAt();
        }

        @Override
        public boolean canContinueToUse() {
            ServerPlayer owner = companion.owner();
            return owner != null && companion.distanceToSqr(owner) > (companion.foe != null ? 8 * 8 : 6) && !companion.getNavigation().isDone();
        }

        @Override
        public void start() {
            repath = 0;
        }

        @Override
        public void stop() {
            companion.getNavigation().stop();
        }

        @Override
        public void tick() {
            ServerPlayer owner = companion.owner();
            if (owner == null) return;
            companion.getLookControl().setLookAt(owner, 10.0f, companion.getMaxHeadXRot());
            if (--repath <= 0) {
                repath = 10;
                companion.getNavigation().moveTo(owner, 1.2);
            }
        }
    }

    /** Goes after its foe: melee companions close in and swing; ranged ones keep 4 to 10 blocks away and cast. */
    private static final class FightGoal extends Goal {
        private final CompanionEntity companion;
        private int repath;

        FightGoal(CompanionEntity companion) {
            this.companion = companion;
            setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return companion.foe != null && companion.foe.isAlive() && companion.definition() != null;
        }

        @Override
        public void start() {
            repath = 0;
        }

        @Override
        public void stop() {
            companion.getNavigation().stop();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            LivingEntity foe = companion.foe;
            CompanionDefinition def = companion.definition();
            if (foe == null || def == null) return;
            companion.getLookControl().setLookAt(foe, 30.0f, 30.0f);
            double d2 = companion.distanceToSqr(foe);
            boolean sees = companion.hasLineOfSight(foe);
            if (def.ranged()) {
                boolean inRange = d2 <= 10 * 10 && sees;
                if (!inRange) {
                    if (--repath <= 0) {
                        repath = 10;
                        companion.getNavigation().moveTo(foe, 1.15);
                    }
                } else {
                    companion.getNavigation().stop();
                }
                if (d2 <= 12 * 12 && sees && companion.attackCooldown <= 0) companion.attack(def, foe);
            } else {
                double reach = companion.getBbWidth() * 2 + foe.getBbWidth() + 0.6;
                if (d2 > reach * reach) {
                    if (--repath <= 0) {
                        repath = 5;
                        companion.getNavigation().moveTo(foe, 1.3);
                    }
                } else if (companion.attackCooldown <= 0) {
                    companion.attack(def, foe);
                }
            }
        }
    }
}
