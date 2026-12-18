package com.dominiontrademarketing.kingdomcore.registry;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Status effects from world enemies. */
public final class ModEffects {
    private static final DeferredRegister<MobEffect> EFFECTS = DeferredRegister.create(Registries.MOB_EFFECT, KingdomCore.MODID);

    /** From werewolf claws: 1 damage a second (more per level). Milk cures it. */
    public static final DeferredHolder<MobEffect, MobEffect> BLEEDING = EFFECTS.register("bleeding", Bleeding::new);

    /**
     * Staggered: a player broke this enemy's stagger bar. It can barely move, its attacks miss and it takes extra
     * damage from players (see combat/Stagger). Short, and an enemy can't be staggered again for a while.
     */
    public static final DeferredHolder<MobEffect, MobEffect> STAGGERED = EFFECTS.register("staggered", () ->
            new MobEffect(MobEffectCategory.HARMFUL, 0xf2c94c) {}
                    .addAttributeModifier(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED,
                            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "effect.staggered"),
                            -0.9, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));

    /**
     * Searing: the burn from player fire (mage skills, fire weapon rolls). While vanilla fire is lit it does nothing
     * extra; once rain or water puts the fire out it keeps burning for the rest of its time, 1 fire damage a second,
     * the same as vanilla burning. So fire skills still work in the rain. (Person 2026-12-18: "Rain makes mage fire
     * attacks useless".)
     */
    public static final DeferredHolder<MobEffect, MobEffect> SEARING = EFFECTS.register("searing", Searing::new);

    private ModEffects() {}

    /** Sets a target on fire for {@code seconds}, in a way rain and water can't put out. */
    public static void burn(LivingEntity target, int seconds, @javax.annotation.Nullable net.minecraft.world.entity.Entity source) {
        target.igniteForSeconds(seconds);
        net.minecraft.world.effect.MobEffectInstance now = target.getEffect(SEARING);
        if (now == null || now.getDuration() < seconds * 20) {
            target.addEffect(new net.minecraft.world.effect.MobEffectInstance(SEARING, seconds * 20, 0, false, false, true), source);
        }
    }

    /** True while the target burns, by vanilla fire or by Searing. */
    public static boolean burning(LivingEntity target) {
        return target.isOnFire() || target.hasEffect(SEARING);
    }

    public static void register(IEventBus modBus) {
        EFFECTS.register(modBus);
    }

    static final class Searing extends MobEffect {
        Searing() {
            super(MobEffectCategory.HARMFUL, 0xff7a1a);
        }

        @Override
        public boolean applyEffectTick(LivingEntity entity, int amplifier) {
            if (entity.isOnFire() || entity.fireImmune()) return true; // vanilla fire is doing the burning
            entity.hurt(entity.damageSources().onFire(), 1.0f + amplifier);
            if (entity.level() instanceof net.minecraft.server.level.ServerLevel level) {
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.FLAME, entity.getX(), entity.getY(0.5), entity.getZ(),
                        8, entity.getBbWidth() * 0.4, entity.getBbHeight() * 0.3, entity.getBbWidth() * 0.4, 0.01);
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.SMOKE, entity.getX(), entity.getY(0.8), entity.getZ(),
                        4, 0.2, 0.2, 0.2, 0.01);
            }
            return true;
        }

        @Override
        public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
            return duration % 20 == 0;
        }
    }

    static final class Bleeding extends MobEffect {
        Bleeding() {
            super(MobEffectCategory.HARMFUL, 0x8a0303);
        }

        @Override
        public boolean applyEffectTick(LivingEntity entity, int amplifier) {
            entity.hurt(entity.damageSources().magic(), 1.0f + amplifier);
            return true;
        }

        @Override
        public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
            return duration % 20 == 0;
        }
    }
}
