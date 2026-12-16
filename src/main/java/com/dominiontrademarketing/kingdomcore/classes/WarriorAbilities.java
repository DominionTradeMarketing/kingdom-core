package com.dominiontrademarketing.kingdomcore.classes;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.companion.CompanionEntity;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Warrior abilities (Draft numbers, easy to tune here):
 * <ul>
 *   <li><b>Charge</b>: dash forward about 8 blocks. Enemies you run through take 6 damage and are knocked aside.</li>
 *   <li><b>Cleave</b>: hit every enemy in front of you within 4 blocks for 4 + your attack damage.</li>
 *   <li><b>War Cry</b>: Strength I for 10 s to you, players within 10 blocks, and companions.</li>
 *   <li><b>Rage</b>: Strength II and Speed I for 8 s.</li>
 * </ul>
 */
public final class WarriorAbilities {
    private static final int CHARGE_TICKS = 10;
    private static final float CHARGE_DAMAGE = 6f;
    private static final double CLEAVE_RANGE = 4.0;
    private static final float CLEAVE_BONUS = 4f;
    private static final double WAR_CRY_RANGE = 10.0;

    /** Players mid-charge: ticks left, and who they already hit. */
    private static final Map<UUID, ChargeState> CHARGES = new HashMap<>();

    private static final class ChargeState {
        int ticksLeft = CHARGE_TICKS;
        final Set<Integer> hit = new HashSet<>();
    }

    private WarriorAbilities() {}

    public static void use(ServerPlayer player, String abilityId) {
        switch (abilityId) {
            case "charge" -> charge(player);
            case "cleave" -> cleave(player);
            case "war_cry" -> warCry(player);
            case "rage" -> rage(player);
            default -> { }
        }
    }

    /** True for things a Warrior's abilities should hurt: hostile or neutral mobs, never players, pets, companions or NPCs. */
    public static boolean isEnemy(LivingEntity target, Player attacker) {
        if (target == attacker || !target.isAlive() || target instanceof Player) return false;
        if (target instanceof CompanionEntity) return false;
        if (target instanceof TamableAnimal pet && pet.isTame()) return false;
        if (NpcManager.isNpc(target)) return false;
        return target instanceof Mob;
    }

    private static void charge(ServerPlayer player) {
        Vec3 look = player.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0, look.z);
        if (flat.lengthSqr() < 1.0E-4) flat = Vec3.directionFromRotation(0, player.getYRot());
        Vec3 dir = flat.normalize();
        player.setDeltaMovement(dir.x * 1.8, 0.25, dir.z * 1.8);
        player.hurtMarked = true;
        CHARGES.put(player.getUUID(), new ChargeState());
        ServerLevel level = player.serverLevel();
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.RAVAGER_ROAR, SoundSource.PLAYERS, 0.6f, 1.4f);
        level.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 0.2, player.getZ(), 12, 0.3, 0.1, 0.3, 0.02);
    }

    /** Runs every server tick to apply charge hits. */
    public static void tick(MinecraftServer server) {
        Iterator<Map.Entry<UUID, ChargeState>> it = CHARGES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, ChargeState> e = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            ChargeState state = e.getValue();
            if (player == null || !player.isAlive() || --state.ticksLeft <= 0) {
                it.remove();
                continue;
            }
            ServerLevel level = player.serverLevel();
            level.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 0.2, player.getZ(), 2, 0.2, 0.05, 0.2, 0.0);
            AABB box = player.getBoundingBox().inflate(1.0);
            List<LivingEntity> targets = level.getEntitiesOfClass(LivingEntity.class, box, t -> isEnemy(t, player));
            for (LivingEntity target : targets) {
                if (!state.hit.add(target.getId())) continue;
                target.hurt(player.damageSources().playerAttack(player), CHARGE_DAMAGE);
                Vec3 push = target.position().subtract(player.position());
                target.knockback(1.2, -push.x, -push.z);
                level.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY(0.5), target.getZ(), 10, 0.3, 0.3, 0.3, 0.2);
            }
        }
    }

    private static void cleave(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        Vec3 look = player.getLookAngle();
        Vec3 flatLook = new Vec3(look.x, 0, look.z).normalize();
        float damage = CLEAVE_BONUS + (float) player.getAttributeValue(Attributes.ATTACK_DAMAGE);
        List<LivingEntity> targets = level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(CLEAVE_RANGE), t -> isEnemy(t, player));
        for (LivingEntity target : targets) {
            Vec3 to = target.position().subtract(player.position());
            Vec3 flatTo = new Vec3(to.x, 0, to.z);
            if (flatTo.length() > CLEAVE_RANGE + target.getBbWidth() / 2) continue;
            if (flatTo.lengthSqr() > 0.01 && flatTo.normalize().dot(flatLook) < 0.3) continue;
            target.hurt(player.damageSources().playerAttack(player), damage);
            target.knockback(0.5, -flatTo.x, -flatTo.z);
        }
        for (int i = -2; i <= 2; i++) {
            Vec3 arc = flatLook.yRot(i * 0.35f).scale(2.0);
            level.sendParticles(ParticleTypes.SWEEP_ATTACK, player.getX() + arc.x, player.getY(0.6), player.getZ() + arc.z, 1, 0, 0, 0, 0);
        }
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.0f, 0.8f);
    }

    private static void warCry(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        AABB area = player.getBoundingBox().inflate(WAR_CRY_RANGE);
        List<LivingEntity> allies = level.getEntitiesOfClass(LivingEntity.class, area,
                e -> e.isAlive() && (e instanceof Player || e instanceof CompanionEntity));
        for (LivingEntity ally : allies) {
            ally.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 200, 0), player);
            level.sendParticles(ParticleTypes.ANGRY_VILLAGER, ally.getX(), ally.getY(1.0) + 0.3, ally.getZ(), 3, 0.3, 0.2, 0.3, 0);
        }
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.EVOKER_PREPARE_ATTACK, SoundSource.PLAYERS, 1.0f, 0.7f);
    }

    private static void rage(ServerPlayer player) {
        player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 160, 1));
        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 160, 0));
        ServerLevel level = player.serverLevel();
        level.sendParticles(ParticleTypes.LAVA, player.getX(), player.getY(1.0), player.getZ(), 10, 0.4, 0.4, 0.4, 0);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.RAVAGER_ROAR, SoundSource.PLAYERS, 1.0f, 0.9f);
    }
}
