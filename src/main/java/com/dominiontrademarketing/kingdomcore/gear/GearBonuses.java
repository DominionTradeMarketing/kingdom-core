package com.dominiontrademarketing.kingdomcore.gear;

import java.util.LinkedHashMap;
import java.util.Map;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.gear.GearDefinition.BonusType;
import com.dominiontrademarketing.kingdomcore.rules.ClassDefinition;
import com.dominiontrademarketing.kingdomcore.skills.Abilities;
import com.google.gson.Gson;
import com.google.gson.JsonElement;

import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Set bonuses (all four armor pieces, matching class) and the weapon bonuses that aren't plain attributes. */
public final class GearBonuses {
    private static final ResourceLocation MODIFIER = GearWeapons.id("gear_set");
    /** Set bonuses by set id as of the last /reload. */
    private static Map<String, GearDefinition.SetBonus> bonuses = Map.of();

    /** True while a staff bolt lands: its damage is the staff's own number, so the skill bonus must not be added again. */
    private static boolean bolt;

    private GearBonuses() {}

    /** True while a staff bolt is landing. */
    static boolean inBolt() {
        return bolt;
    }

    static void boltHit(ServerPlayer player, LivingEntity target, float damage) {
        bolt = true;
        try {
            Abilities.hit(player, target, damage);
        } finally {
            bolt = false;
        }
    }

    static void register(IEventBus bus) {
        bus.addListener(GearBonuses::onAddReloadListeners);
        bus.addListener(GearBonuses::onPlayerTick);
        bus.addListener(GearBonuses::onIncomingDamage);
        bus.addListener(GearBonuses::onLivingDeath);
    }

    static Map<String, GearDefinition.SetBonus> loaded() {
        return bonuses;
    }

    static boolean isClass(ServerPlayer player, GearDefinition def) {
        // a spin-off (Werewolf, Berserker...) gets its base class's set bonuses
        return def.classId().equals(Definitions.family(KingdomData.get(player.server).player(player.getUUID()).classId));
    }

    static String className(GearDefinition def) {
        ClassDefinition c = Definitions.classes().get(def.classId());
        return c == null ? def.classId() : c.name();
    }

    /** The bonus a player has from a full set of their own class, or null. */
    @Nullable
    static GearDefinition.SetBonus active(ServerPlayer player) {
        GearDefinition set = Gear.fullSet(player);
        return set == null || !isClass(player, set) ? null : bonuses.getOrDefault(set.id(), set.bonus());
    }

    private static double amount(ServerPlayer player, BonusType type) {
        GearDefinition.SetBonus b = active(player);
        return b != null && b.type() == type ? b.amount() : 0;
    }

    /** Twice a second, so the bonus follows armor, class and /reload changes. */
    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer p && p.tickCount % 10 == 0) refresh(p);
    }

    static void refresh(ServerPlayer p) {
        GearDefinition.SetBonus b = active(p);
        apply(p, Attributes.MOVEMENT_SPEED, b, BonusType.SPEED, AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
        apply(p, Attributes.MAX_HEALTH, b, BonusType.HEALTH, AttributeModifier.Operation.ADD_VALUE);
        if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
    }

    private static void apply(ServerPlayer p, Holder<Attribute> attribute, @Nullable GearDefinition.SetBonus b, BonusType type,
            AttributeModifier.Operation op) {
        AttributeInstance inst = p.getAttribute(attribute);
        if (inst == null) return;
        if (b != null && b.type() == type) {
            // Saved with the player, so logging out doesn't cost a Bastion their extra hearts. refresh() removes it when the set comes off.
            inst.addOrReplacePermanentModifier(new AttributeModifier(MODIFIER, b.amount(), op));
        } else if (inst.hasModifier(MODIFIER)) inst.removeModifier(MODIFIER);
    }

    private static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide()) return;
        DamageSource source = event.getSource();
        float amount = event.getAmount();

        if (source.getEntity() instanceof ServerPlayer p && p != victim) {
            if (source.getDirectEntity() instanceof AbstractArrow arrow) {
                // Skill arrows don't know their bow, so those use the one in hand.
                ItemStack bow = arrow.getWeaponItem();
                GearDefinition.Weapon w = Gear.weapon(bow == null || bow.isEmpty() ? p.getMainHandItem() : bow);
                if (w != null) amount *= 1 + w.arrowBonus();
                double slow = amount(p, BonusType.ARROW_SLOW);
                if (slow > 0 && Abilities.isEnemy(victim, p) && p.getRandom().nextFloat() < slow) {
                    victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 0), p);
                }
            }
            if (Abilities.isSkillHit() && !bolt) {
                GearDefinition held = Gear.of(p.getMainHandItem());
                GearDefinition.Weapon w = Gear.weapon(p.getMainHandItem());
                if (w != null && w.skillBonus() > 0 && isClass(p, held)) amount *= 1 + w.skillBonus();
            }
        }

        if (victim instanceof ServerPlayer v
                && (source.is(DamageTypeTags.IS_FIRE) || source.is(Tags.DamageTypes.IS_MAGIC))
                && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            amount *= (float) (1 - amount(v, BonusType.MAGIC_RESIST));
        }
        event.setAmount(amount);
    }

    private static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof Enemy && event.getSource().getEntity() instanceof ServerPlayer p && p.isAlive()) {
            double heal = amount(p, BonusType.KILL_HEAL);
            if (heal > 0) p.heal((float) heal);
        }
    }

    private static void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new SimpleJsonResourceReloadListener(new Gson(), "kingdom_gear") {
            @Override
            protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
                Map<String, GearDefinition.SetBonus> out = new LinkedHashMap<>();
                files.forEach((id, json) -> {
                    try {
                        out.put(id.getPath(), GearDefinition.fromJson(id.getPath(), json.getAsJsonObject()).bonus());
                    } catch (RuntimeException e) {
                        KingdomCore.LOGGER.error("Bad Kingdom Core file kingdom_gear/{}: {}", id, e.getMessage());
                    }
                });
                bonuses = Map.copyOf(out);
                KingdomCore.LOGGER.info("Kingdom Core loaded {} kingdom_gear: {}", out.size(), out.keySet());
            }
        });
    }
}
