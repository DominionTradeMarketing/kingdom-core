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

    private ModEffects() {}

    public static void register(IEventBus modBus) {
        EFFECTS.register(modBus);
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
