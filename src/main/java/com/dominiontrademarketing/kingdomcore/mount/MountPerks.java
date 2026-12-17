package com.dominiontrademarketing.kingdomcore.mount;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Passive perks a mount gives while you ride it (data file "perks"). All numbers Draft.
 * <ul>
 *   <li>night_vision: you see in the dark while riding.</li>
 *   <li>trample: monsters you run into at speed take damage and are knocked aside (you get the kill).</li>
 *   <li>mountain_stride: 30% faster on stone, gravel and snow.</li>
 *   <li>sand_stride: 40% faster on sand, sandstone and terracotta.</li>
 *   <li>fire_proof: the mount ignores fire and lava, and you get fire resistance while riding.</li>
 * </ul>
 */
public final class MountPerks {
    private MountPerks() {}

    static final ResourceLocation TERRAIN = ResourceLocation.fromNamespaceAndPath("kingdom_core", "mount_terrain");
    private static final float TRAMPLE_DAMAGE = 6f;

    public static String describe(String perk) {
        return switch (perk) {
            case "night_vision" -> "Night eyes: see in the dark while riding";
            case "trample" -> "Trample: run into monsters to knock them aside";
            case "mountain_stride" -> "Sure-footed: faster on stone and snow, climbs 2 blocks";
            case "sand_stride" -> "Dune runner: much faster on sand";
            case "fire_proof" -> "Fireproof: shrugs off fire and lava";
            default -> perk;
        };
    }

    /** Runs on the server every 5 ticks for a mount that has its owner on it. */
    static void tick(MountEntity mount, MountDefinition def, ServerPlayer rider, Map<UUID, Long> trampled) {
        ServerLevel level = (ServerLevel) mount.level();
        if (def.hasPerk("night_vision")) refresh(rider, new MobEffectInstance(MobEffects.NIGHT_VISION, 300, 0, true, false, false), 220);
        if (def.hasPerk("fire_proof")) refresh(rider, new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 100, 0, true, false, false), 60);
        double bonus = 0;
        if (def.hasPerk("mountain_stride") || def.hasPerk("sand_stride")) {
            BlockState below = level.getBlockState(mount.getBlockPosBelowThatAffectsMyMovement());
            if (def.hasPerk("mountain_stride") && (below.is(BlockTags.BASE_STONE_OVERWORLD) || below.is(BlockTags.SNOW)
                    || below.is(Blocks.GRAVEL) || below.is(Blocks.SNOW_BLOCK) || below.is(Blocks.PACKED_ICE) || below.is(BlockTags.STONE_BRICKS))) {
                bonus = 0.3;
            }
            if (def.hasPerk("sand_stride") && (below.is(BlockTags.SAND) || below.is(BlockTags.TERRACOTTA)
                    || below.is(Blocks.SANDSTONE) || below.is(Blocks.RED_SANDSTONE) || below.is(Blocks.SMOOTH_SANDSTONE))) {
                bonus = 0.4;
            }
        }
        setTerrainBonus(mount, bonus);
        if (def.hasPerk("trample")) {
            Vec3 v = mount.getDeltaMovement();
            if (v.horizontalDistanceSqr() < 0.12 * 0.12) return;
            long now = level.getGameTime();
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, mount.getBoundingBox().inflate(0.6),
                    e -> e instanceof Enemy && e.isAlive() && e != rider)) {
                Long last = trampled.get(e.getUUID());
                if (last != null && now - last < 20) continue;
                trampled.put(e.getUUID(), now);
                e.hurt(level.damageSources().playerAttack(rider), TRAMPLE_DAMAGE);
                Vec3 push = e.position().subtract(mount.position()).multiply(1, 0, 1).normalize().scale(1.1);
                e.push(push.x, 0.35, push.z);
                e.hurtMarked = true;
                level.playSound(null, e.blockPosition(), SoundEvents.RAVAGER_ATTACK, SoundSource.PLAYERS, 0.6f, 1.3f);
            }
            if (trampled.size() > 64) trampled.entrySet().removeIf(en -> now - en.getValue() > 40);
        }
    }

    static void setTerrainBonus(MountEntity mount, double bonus) {
        AttributeInstance speed = mount.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return;
        AttributeModifier current = speed.getModifier(TERRAIN);
        if (bonus <= 0) {
            if (current != null) speed.removeModifier(TERRAIN);
            return;
        }
        if (current != null && current.amount() == bonus) return;
        speed.addOrUpdateTransientModifier(new AttributeModifier(TERRAIN, bonus, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
    }

    private static void refresh(ServerPlayer rider, MobEffectInstance effect, int below) {
        MobEffectInstance has = rider.getEffect(effect.getEffect());
        if (has == null || has.getDuration() < below) rider.addEffect(effect);
    }

    /** Cleared when the owner gets off: no leftover terrain speed. */
    static void clear(MountEntity mount) {
        setTerrainBonus(mount, 0);
    }

    static Map<UUID, Long> newTrampleMemory() {
        return new HashMap<>();
    }
}
