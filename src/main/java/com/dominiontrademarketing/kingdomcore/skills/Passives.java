package com.dominiontrademarketing.kingdomcore.skills;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;

import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * Passive skills, plus the hooks that make some actives work (Poison Blade, Death Mark, Guardian Link,
 * Explosive Arrow). Numbers are Draft.
 */
public final class Passives {
    /** Every passive this code knows how to run, keyed "class:skill". The boot check compares this with the data files. */
    public static final java.util.Set<String> KNOWN = union(SpinOffSkills.PASSIVES,
            "warrior:toughness", "warrior:bloodlust", "warrior:last_stand", "warrior:weapon_master",
            "assassin:light_feet", "assassin:evasion", "assassin:vanish", "assassin:assassins_focus",
            "archer:eagle_eye", "archer:full_quiver", "archer:wind_step", "archer:hunters_instinct",
            "bastion:fortitude", "bastion:thorns", "bastion:bulwark", "bastion:second_wind",
            "mage:mana_flow", "mage:ignite", "mage:frostbite", "mage:arcane_mastery");

    private static java.util.Set<String> union(java.util.Set<String> extra, String... base) {
        java.util.Set<String> all = new java.util.HashSet<>(java.util.Set.of(base));
        all.addAll(extra);
        return java.util.Set.copyOf(all);
    }

    private Passives() {}

    private record StatPassive(String classId, String skillId, Holder<Attribute> attribute, double amount, AttributeModifier.Operation op) {
        ResourceLocation id() {
            return ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "passive_" + skillId);
        }
    }

    private static final StatPassive[] STATS = {
            new StatPassive("warrior", "toughness", Attributes.MAX_HEALTH, 4, AttributeModifier.Operation.ADD_VALUE),
            new StatPassive("warrior", "weapon_master", Attributes.ATTACK_DAMAGE, 0.15, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),
            new StatPassive("assassin", "light_feet", Attributes.MOVEMENT_SPEED, 0.2, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
            new StatPassive("bastion", "fortitude", Attributes.MAX_HEALTH, 6, AttributeModifier.Operation.ADD_VALUE),
            new StatPassive("bastion", "bulwark", Attributes.KNOCKBACK_RESISTANCE, 1.0, AttributeModifier.Operation.ADD_VALUE),
    };

    /** Applies or removes stat passives to match what the player owns in their current class. */
    public static void refresh(ServerPlayer player) {
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        for (StatPassive s : STATS) {
            AttributeInstance inst = player.getAttribute(s.attribute());
            if (inst == null) continue;
            if (r.has(s.classId(), s.skillId())) {
                inst.addOrUpdateTransientModifier(new AttributeModifier(s.id(), s.amount(), s.op()));
            } else if (inst.hasModifier(s.id())) {
                inst.removeModifier(s.id());
            }
        }
        if (player.getHealth() > player.getMaxHealth()) player.setHealth(player.getMaxHealth());
    }

    /** Every 2 seconds, so stat passives survive respawns and dimension changes. */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 40 != 0) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) refresh(p);
    }

    private static boolean has(ServerPlayer p, String classId, String skillId) {
        return Abilities.hasPassive(p, classId, skillId);
    }

    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (!(victim.level() instanceof ServerLevel level)) return;
        DamageSource source = event.getSource();
        Entity direct = source.getDirectEntity();
        Entity attacker = source.getEntity();

        // Skill projectiles never hurt friends.
        if (direct != null && direct.getTags().contains(Abilities.SKILL_PROJECTILE) && attacker instanceof Player owner && !Abilities.isEnemy(victim, owner)) {
            event.setCanceled(true);
            return;
        }

        float amount = event.getAmount();

        if (attacker instanceof ServerPlayer p && victim != p) {
            float mult = 1f;
            boolean skillHit = Abilities.isSkillHit();
            if (direct == p && !skillHit) {
                Integer hits = AssassinSkills.POISON_HITS.get(p.getUUID());
                if (hits != null && hits > 0) {
                    victim.addEffect(new MobEffectInstance(MobEffects.POISON, 100, 1), p);
                    if (hits == 1) AssassinSkills.POISON_HITS.remove(p.getUUID());
                    else AssassinSkills.POISON_HITS.put(p.getUUID(), hits - 1);
                }
            }
            if (has(p, "assassin", "assassins_focus") && Abilities.isBehind(p, victim)) mult *= 1.25f;
            if (AssassinSkills.markedBy(victim, p)) mult *= 1.5f;
            if (direct instanceof AbstractArrow) {
                if (has(p, "archer", "eagle_eye")) mult *= 1.2f;
                if (has(p, "archer", "hunters_instinct")) victim.addEffect(new MobEffectInstance(MobEffects.GLOWING, 120, 0), p);
                if (!skillHit) ricochet(p, victim, (AbstractArrow) direct);
            }
            if (has(p, "mage", "frostbite") && victim.getTicksFrozen() > 0) mult *= 1.2f;
            if (skillHit && has(p, "mage", "arcane_mastery")) mult *= 1.15f;
            amount *= mult;
            boolean arrow = direct instanceof AbstractArrow;
            if (arrow) amount = SpinOffSkills.onArrow(p, victim, amount);
            // own hits only: a companion's spell is credited to its owner, but is never the owner's arrow, swing or skill
            amount = SpinOffSkills.onAttack(p, victim, amount, direct == p || skillHit || arrow);
            if (skillHit && has(p, "warrior", "bloodlust")) p.heal(amount * 0.15f);
        }

        // Guardian Link: a Bastion takes half of what a linked ally would take.
        if (!source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) amount = BastionSkills.shareDamage(victim, amount);

        if (victim instanceof ServerPlayer v) {
            if (SpinOffSkills.untouchable(v) && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
                event.setCanceled(true);
                return;
            }
            amount = SpinOffSkills.onHurt(v, attacker, amount);
            if (attacker instanceof LivingEntity && attacker != v && has(v, "assassin", "evasion") && v.getRandom().nextFloat() < 0.15f) {
                level.sendParticles(ParticleTypes.CLOUD, v.getX(), v.getY(1.0), v.getZ(), 8, 0.3, 0.3, 0.3, 0.02);
                v.displayClientMessage(net.minecraft.network.chat.Component.literal("Dodged!"), true);
                event.setCanceled(true);
                return;
            }
            if (attacker instanceof LivingEntity a && a != v && !source.is(net.minecraft.world.damagesource.DamageTypes.THORNS) && has(v, "bastion", "thorns")) {
                a.hurt(v.damageSources().thorns(v), amount * 0.2f);
            }
            long now = v.server.getTickCount();
            if (has(v, "warrior", "last_stand") && v.getHealth() - amount < v.getMaxHealth() * 0.25f
                    && !Abilities.Timers.active("last_stand_cooldown", v.getUUID(), now)) {
                Abilities.Timers.set("last_stand_cooldown", v.getUUID(), now + 1200);
                v.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100, 1));
                level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, v.getX(), v.getY(0.6), v.getZ(), 20, 0.4, 0.6, 0.4, 0.2);
                level.playSound(null, v.getX(), v.getY(), v.getZ(), SoundEvents.ANVIL_PLACE, SoundSource.PLAYERS, 0.6f, 0.7f);
            }
        }
        event.setAmount(amount);
    }

    public static void onHeal(LivingHealEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && has(p, "bastion", "second_wind")) event.setAmount(event.getAmount() * 1.25f);
    }

    /** Vanish: an Assassin's kill resets Shadow Step. */
    public static void onDeath(LivingDeathEvent event) {
        if (event.getSource().getEntity() instanceof ServerPlayer killer && event.getEntity() != killer) SpinOffSkills.onKill(killer, event.getEntity());
        if (event.getSource().getEntity() instanceof ServerPlayer p && has(p, "assassin", "vanish")) {
            Skills.resetCooldown(p, "shadow_step");
        }
    }

    /** Explosive Arrow bursts where it lands. */
    public static void onProjectileImpact(ProjectileImpactEvent event) {
        Entity proj = event.getProjectile();
        if (!proj.getTags().contains(ArcherSkills.EXPLOSIVE) || !(proj.level() instanceof ServerLevel)) return;
        if (event.getRayTraceResult().getType() == HitResult.Type.MISS) return;
        proj.removeTag(ArcherSkills.EXPLOSIVE);
        if (proj instanceof AbstractArrow arrow && arrow.getOwner() instanceof ServerPlayer p) {
            Abilities.asSkill("explosive_arrow", () -> {
                ArcherSkills.explode(p, event.getRayTraceResult().getLocation());
                return true;
            });
        }
    }

    public static final String RICOCHET = "kingdom_ricochet";

    /**
     * Ricochet (Archer passive, id full_quiver): a fully drawn bow hit bounces a second arrow into the nearest other enemy
     * within 8 blocks for 70% of the damage. The bounce can't bounce again. Skill arrows (Barrage, Arrow Rain) don't bounce.
     */
    public static void ricochet(ServerPlayer p, LivingEntity victim, AbstractArrow arrow) {
        if (!arrow.isCritArrow() || arrow.getTags().contains(RICOCHET) || arrow.getTags().contains(Abilities.SKILL_PROJECTILE)) return;
        if (!has(p, "archer", "full_quiver")) return;
        ServerLevel level = (ServerLevel) victim.level();
        net.minecraft.world.phys.Vec3 from = victim.getEyePosition();
        LivingEntity next = null;
        double best = Double.MAX_VALUE;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, victim.getBoundingBox().inflate(8))) {
            if (e == victim || !Abilities.isEnemy(e, p) || !victim.hasLineOfSight(e)) continue;
            double d = e.distanceToSqr(victim);
            if (d < best) {
                best = d;
                next = e;
            }
        }
        if (next == null) return;
        net.minecraft.world.phys.Vec3 to = next.getBoundingBox().getCenter();
        net.minecraft.world.phys.Vec3 dir = to.subtract(from).normalize();
        net.minecraft.world.phys.Vec3 start = from.add(dir.scale(victim.getBbWidth() * 0.5 + 0.6));
        net.minecraft.world.entity.projectile.Arrow bounce = new net.minecraft.world.entity.projectile.Arrow(level, start.x, start.y, start.z,
                new ItemStack(Items.ARROW), null);
        bounce.setOwner(p);
        bounce.pickup = AbstractArrow.Pickup.DISALLOWED;
        // An Archer's arrow carries less base damage because it flies faster (RangedFeel.aim); the bounce is slower, so undo that.
        double base = arrow.getBaseDamage() * (arrow.getTags().contains(com.dominiontrademarketing.kingdomcore.combat.RangedFeel.AIMED)
                ? com.dominiontrademarketing.kingdomcore.combat.RangedFeel.ARROW_SPEED : 1);
        bounce.setBaseDamage(base * 0.7);
        bounce.addTag(RICOCHET);
        bounce.shoot(dir.x, dir.y, dir.z, 2.5f, 0f);
        level.addFreshEntity(bounce);
        level.sendParticles(ParticleTypes.CRIT, start.x, start.y, start.z, 8, 0.15, 0.15, 0.15, 0.2);
        level.playSound(null, start.x, start.y, start.z, SoundEvents.ARROW_HIT, SoundSource.PLAYERS, 0.7f, 1.6f);
    }
}
