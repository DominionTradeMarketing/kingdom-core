package com.dominiontrademarketing.kingdomcore.enemy;

import com.dominiontrademarketing.kingdomcore.land.Land;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.EventHooks;

/**
 * Slimes with a twist, drawn with the vanilla slime model and their own skins. They split when killed like
 * vanilla slimes. {@link #healthScale()} and {@link #damageScale()} make the higher tier ones tougher.
 */
public abstract class KingdomSlime extends Slime {
    protected KingdomSlime(EntityType<? extends Slime> type, Level level) {
        super(type, level);
    }

    protected double healthScale() {
        return 1.0;
    }

    protected double damageScale() {
        return 1.0;
    }

    @Override
    public void setSize(int size, boolean resetHealth) {
        super.setSize(size, resetHealth);
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(size * size * healthScale());
        getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(size * damageScale());
        if (resetHealth) setHealth(getMaxHealth());
    }

    /** T1 swamp slime: murky and see-through. Leaves poison puddles behind while it chases you. */
    public static class Bog extends KingdomSlime {
        public Bog(EntityType<? extends Slime> type, Level level) {
            super(type, level);
        }

        @Override
        public void tick() {
            super.tick();
            if (level().isClientSide || tickCount % 40 != 0 || getSize() < 2 || getTarget() == null || !onGround()) return;
            AreaEffectCloud puddle = new AreaEffectCloud(level(), getX(), getY(), getZ());
            puddle.setOwner(this);
            puddle.setRadius(0.4f * getSize());
            puddle.setDuration(80);
            puddle.setRadiusPerTick(-puddle.getRadius() / 80f);
            puddle.setWaitTime(0);
            puddle.addEffect(new MobEffectInstance(MobEffects.POISON, 60));
            level().addFreshEntity(puddle);
        }

        @Override
        public boolean canBeAffected(MobEffectInstance effect) {
            return !effect.is(MobEffects.POISON) && super.canBeAffected(effect);
        }
    }

    /** T2 cave slime: pitch black with purple eyes. Eats torches and lanterns near you, then fights in the dark. */
    public static class Gloom extends KingdomSlime {
        private static final Block[] LIGHTS = {Blocks.TORCH, Blocks.WALL_TORCH, Blocks.SOUL_TORCH, Blocks.SOUL_WALL_TORCH,
                Blocks.LANTERN, Blocks.SOUL_LANTERN, Blocks.REDSTONE_TORCH, Blocks.REDSTONE_WALL_TORCH};

        public Gloom(EntityType<? extends Slime> type, Level level) {
            super(type, level);
        }

        @Override
        protected double healthScale() {
            return 1.5;
        }

        @Override
        protected double damageScale() {
            return 1.3;
        }

        @Override
        protected ParticleOptions getParticleType() {
            return ParticleTypes.SQUID_INK;
        }

        @Override
        public void tick() {
            super.tick();
            if (tickCount % 40 != 0 || !(level() instanceof ServerLevel level) || getTarget() == null || distanceTo(getTarget()) > 12) return;
            if (!EventHooks.canEntityGrief(level, this)) return;
            int eaten = 0;
            for (BlockPos p : BlockPos.betweenClosed(blockPosition().offset(-5, -3, -5), blockPosition().offset(5, 3, 5))) {
                if (eaten >= 2) break;
                var state = level.getBlockState(p);
                boolean light = false;
                for (Block b : LIGHTS) if (state.is(b)) light = true;
                if (!light || Land.ownerAt(level.getServer(), level.dimension(), p) != null) continue;
                level.destroyBlock(p, true, this);
                level.sendParticles(ParticleTypes.SQUID_INK, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 8, 0.2, 0.2, 0.2, 0.02);
                eaten++;
            }
        }

        @Override
        public void playerTouch(net.minecraft.world.entity.player.Player player) {
            super.playerTouch(player);
            if (isDealsDamage() && !level().isClientSide && random.nextInt(20) == 0) {
                player.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 80), this);
            }
        }
    }

    /** T2 mountain slime: looks like a cobblestone block. Hard shell: only picks and maces hurt it well. */
    public static class Shale extends KingdomSlime {
        public Shale(EntityType<? extends Slime> type, Level level) {
            super(type, level);
        }

        @Override
        protected double healthScale() {
            return 1.5;
        }

        @Override
        protected double damageScale() {
            return 1.2;
        }

        @Override
        protected ParticleOptions getParticleType() {
            return new BlockParticleOption(ParticleTypes.BLOCK, Blocks.COBBLESTONE.defaultBlockState());
        }

        @Override
        public boolean hurt(DamageSource source, float amount) {
            if (!source.is(DamageTypeTags.BYPASSES_ARMOR) && !source.is(DamageTypeTags.IS_EXPLOSION)) {
                ItemStack weapon = source.getDirectEntity() instanceof LivingEntity attacker ? attacker.getMainHandItem() : ItemStack.EMPTY;
                boolean crusher = weapon.getItem() instanceof PickaxeItem || weapon.getItem() instanceof MaceItem;
                amount *= crusher ? 1.5f : 0.35f;
            }
            return super.hurt(source, amount);
        }
    }

    /** T1 desert slime: a sandy cube. Getting touched throws sand in your eyes (a moment of blindness). */
    public static class Sand extends KingdomSlime {
        public Sand(EntityType<? extends Slime> type, Level level) {
            super(type, level);
        }

        @Override
        public void playerTouch(net.minecraft.world.entity.player.Player player) {
            super.playerTouch(player);
            if (isDealsDamage() && !level().isClientSide && random.nextInt(25) == 0) {
                player.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 40), this);
            }
        }
    }
}
