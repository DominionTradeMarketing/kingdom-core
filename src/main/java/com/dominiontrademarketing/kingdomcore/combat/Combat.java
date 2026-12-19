package com.dominiontrademarketing.kingdomcore.combat;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.gear.Gear;
import com.dominiontrademarketing.kingdomcore.gear.GearDefinition;
import com.dominiontrademarketing.kingdomcore.item.SecretItems;
import com.dominiontrademarketing.kingdomcore.registry.ModEffects;
import com.dominiontrademarketing.kingdomcore.rules.CombatSettings;
import com.dominiontrademarketing.kingdomcore.skills.Abilities;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Combat feel on top of Better Combat's swings: dodge for everyone ({@link Dodge}), enemy stagger bars ({@link Stagger}),
 * sneak heavy attacks ({@link HeavyAttacks}), skill combos ({@link Combos}) and damage numbers ({@link CombatFx}).
 * Numbers live in kingdom_settings/combat.json (Draft).
 *
 * <p>How a player's hit flows: the incoming-damage event works out the bonus (stagger, counter, heavy, combos) and
 * remembers what kind of hit it was; the damage-dealt event then fills the stagger bar and shows the number.
 */
public final class Combat {
    /** What a hit was, from the incoming-damage event to the damage-dealt event of the same hit. */
    record HitInfo(UUID attacker, String kind, boolean heavy, boolean crit, @Nullable String label, int fx) {}

    private static final Map<UUID, HitInfo> PENDING = new HashMap<>();
    /** Players whose attack this tick was a vanilla critical hit (gold numbers). */
    private static final Map<UUID, Long> CRIT_TICK = new HashMap<>();

    private Combat() {}

    public static CombatSettings settings() {
        return Definitions.combat();
    }

    public static void register(IEventBus bus) {
        bus.addListener(EventPriority.LOW, Combat::onIncomingDamage);
        bus.addListener(Combat::onDamageDealt);
        bus.addListener(Combat::onAttack);
        bus.addListener(Combat::onCrit);
        bus.addListener(Combat::onArrowJoin);
        bus.addListener(Combat::onTick);
        bus.addListener(Combat::onLogout);
        bus.addListener(CombatFx::onCommands);
        RangedFeel.register(bus);
    }

    // ------------------------------------------------------------ weapon kinds

    /** blade, heavy, light, ranged, staff or fists: what the held item swings like. */
    public static String kind(ItemStack stack) {
        if (stack.isEmpty()) return "fists";
        GearDefinition.Weapon w = Gear.weapon(stack);
        if (w != null) {
            return switch (w.type()) {
                case DAGGER -> "light";
                case HAMMER -> "heavy";
                case LONGSWORD -> "blade";
                case BOW -> "ranged";
                case STAFF -> "staff";
            };
        }
        if (stack.getItem() instanceof SecretItems.TollbreakerMaul) return "heavy";
        if (stack.getItem() instanceof AxeItem || stack.getItem() instanceof MaceItem) return "heavy";
        if (stack.getItem() instanceof SwordItem || stack.getItem() instanceof TridentItem) return "blade";
        if (stack.getItem() instanceof ProjectileWeaponItem) return "ranged";
        return "fists";
    }

    // ------------------------------------------------------------ events

    private static void onAttack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) HeavyAttacks.onSwing(p, event.getTarget());
    }

    private static void onCrit(CriticalHitEvent event) {
        if (event.isCriticalHit() && event.getEntity() instanceof ServerPlayer p) CRIT_TICK.put(p.getUUID(), p.server.getTickCount() * 1L);
    }

    private static void onArrowJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || event.loadedFromDisk()) return;
        if (event.getEntity() instanceof AbstractArrow arrow && arrow.getOwner() instanceof ServerPlayer p) HeavyAttacks.onArrow(p, arrow);
    }

    /** Works out the bonus for a player's hit, and dodges and staggered enemies' misses. */
    static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (!(victim.level() instanceof ServerLevel)) return;
        DamageSource source = event.getSource();
        Entity attacker = source.getEntity();
        Entity direct = source.getDirectEntity();

        // A staggered enemy's swings miss.
        if (attacker instanceof LivingEntity a && direct == a && a.hasEffect(ModEffects.STAGGERED)) {
            event.setCanceled(true);
            return;
        }
        if (victim instanceof ServerPlayer v && Dodge.avoids(v, source)) {
            event.setCanceled(true);
            return;
        }
        if (!(attacker instanceof ServerPlayer p) || !Abilities.isEnemy(victim, p)) return;

        CombatSettings s = settings();
        boolean skillHit = Abilities.isSkillHit() || direct != null && direct.getTags().contains(Abilities.SKILL_PROJECTILE);
        String skill = Abilities.currentSkill();
        String kind;
        if (skillHit) kind = s.heavySkill(skill) ? "heavy_skill" : "skill";
        else if (direct instanceof Projectile) kind = "ranged";
        else kind = kind(p.getMainHandItem());

        long now = p.server.getTickCount();
        boolean heavy = !skillHit && (direct == p ? HeavyAttacks.isHeavyNow(p) : direct != null && direct.getTags().contains(HeavyAttacks.HEAVY_ARROW));
        boolean crit = direct == p && !skillHit && Long.valueOf(now).equals(CRIT_TICK.get(p.getUUID()));

        double bonus = 0;
        String label = null;
        int fx = skillHit ? CombatFx.SKILL : crit ? CombatFx.CRIT : CombatFx.NORMAL;
        if (victim.hasEffect(ModEffects.STAGGERED)) bonus += s.stagger().bonus();
        if (Dodge.useCounter(p)) {
            bonus += s.dodge().counterBonus();
            label = "COUNTER!";
            fx = CombatFx.COMBO;
        }
        if (heavy && direct == p) {
            bonus += s.heavyBonus(kind);
            fx = CombatFx.HEAVY;
        } else if (heavy) {
            fx = CombatFx.HEAVY;
        }
        Combos.Result combo = Combos.check(p, victim, kind, heavy, skill);
        if (combo != null) {
            bonus += combo.bonus();
            if (combo.label() != null) {
                label = combo.label();
                fx = CombatFx.COMBO;
            }
        }
        if (!skillHit && direct instanceof AbstractArrow arrow && RangedFeel.headshot(arrow, victim)) {
            bonus += RangedFeel.HEADSHOT_BONUS;
            if (label == null) label = "HEADSHOT!";
            if (fx == CombatFx.NORMAL) fx = CombatFx.CRIT;
            RangedFeel.headshotFx(p);
            arrow.addTag(RangedFeel.HEADSHOT_TAG);
        }
        event.setAmount((float) (event.getAmount() * (1 + bonus)));
        PENDING.put(victim.getUUID(), new HitInfo(p.getUUID(), kind, heavy, crit, label, fx));
    }

    /** After the hit lands: stagger bar, heavy follow-ups, the number. */
    private static void onDamageDealt(LivingDamageEvent.Post event) {
        LivingEntity victim = event.getEntity();
        HitInfo info = PENDING.remove(victim.getUUID());
        if (info == null || !(event.getSource().getEntity() instanceof ServerPlayer p) || !p.getUUID().equals(info.attacker())) return;
        float dealt = event.getNewDamage();
        if (dealt <= 0) return;
        CombatSettings s = settings();
        boolean staggered = Stagger.add(p, victim, s.staggerFill(info.kind(), dealt, info.heavy()));
        CombatFx.hit(p, victim, dealt, info.fx(), staggered ? "STAGGER!" : info.label());
        if (info.heavy() && event.getSource().getDirectEntity() == p) HeavyAttacks.followUp(p, victim, info.kind());
    }

    private static void onTick(ServerTickEvent.Post event) {
        PENDING.clear();
        long now = event.getServer().getTickCount();
        if (now % 200 == 0) {
            CRIT_TICK.values().removeIf(t -> t < now - 20);
            Stagger.sweep(now);
        }
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        CRIT_TICK.remove(id);
        Dodge.forget(id);
        HeavyAttacks.forget(id);
    }

    /** True if a hit from this source is one a dodge can avoid: anything from a creature, projectile or blast. */
    static boolean dodgeable(DamageSource source) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return false;
        return source.getEntity() != null || source.getDirectEntity() != null || source.is(DamageTypeTags.IS_PROJECTILE)
                || source.is(DamageTypeTags.IS_EXPLOSION);
    }

    /** Clears everything (server stop, self test). */
    public static void reset() {
        PENDING.clear();
        CRIT_TICK.clear();
        Stagger.reset();
        Dodge.reset();
        HeavyAttacks.reset();
        RangedFeel.reset();
    }
}
