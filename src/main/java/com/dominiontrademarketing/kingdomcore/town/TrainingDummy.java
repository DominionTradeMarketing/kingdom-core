package com.dominiontrademarketing.kingdomcore.town;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.util.Skinned;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

/**
 * Straw training dummy for the town's Training Yard (WoW capitals and FFXIV's striking dummies are the reference):
 * hit it with anything, see your damage per second. It can't die, can't be pushed, never fights back and only
 * players hurt it (no fire, falls or stray monsters). Every hit shows the usual damage number, and the hitter's
 * action bar shows their DPS over the current burst; after a few seconds without hits it heals and the burst ends
 * with a summary. Not an enemy: no XP, coins, loot, quest kills or red outline.
 */
public class TrainingDummy extends PathfinderMob implements Skinned {
    public static final String SKIN = "kingdom_core:textures/entity/training_dummy.png";
    /** A burst ends this long (ticks) after the last hit. */
    static final int BURST_GAP = 80;
    /** Health stays topped up and never drops below 1; 1000 is under the game's 1024 cap on max health. */
    private static final float HEALTH = 1_000f;

    /** Each player's current burst on this dummy. */
    private final Map<UUID, Burst> bursts = new HashMap<>();
    private long lastHit = -1000;

    /** One player's run of hits: first and last hit times (ticks), damage so far, hits. */
    static final class Burst {
        long start, last;
        float total, biggest;
        int hits;

        /** Damage per second, counting at least one second so a single hit doesn't read as huge. */
        float dps() {
            return total / Math.max(1f, (last - start) / 20f);
        }
    }

    public TrainingDummy(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        setCustomName(Component.literal("Training Dummy"));
        setCustomNameVisible(true);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, HEALTH)
                .add(Attributes.MOVEMENT_SPEED, 0.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
                .add(Attributes.ARMOR, 0.0);
    }

    @Override
    public String skin() {
        return SKIN;
    }

    /** Only players hurt it (their swings, arrows and skills): no fire, falls or stray monsters. */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!(source.getEntity() instanceof ServerPlayer)) return false;
        // the usual half-second hurt window applies, as on any enemy, so the DPS matches a real fight
        return super.hurt(source, amount);
    }

    /** Never dies: health doesn't go below 1 (it heals between bursts). */
    @Override
    public void setHealth(float health) {
        super.setHealth(Math.max(1f, health));
    }

    @Override
    public void knockback(double strength, double x, double z) {
        // stays put
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void pushEntities() {
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public boolean isPersistenceRequired() {
        return true;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide()) return;
        long now = level().getGameTime();
        if (now - lastHit < BURST_GAP) return;
        if (!bursts.isEmpty()) {
            for (Map.Entry<UUID, Burst> e : bursts.entrySet()) {
                if (level().getPlayerByUUID(e.getKey()) instanceof ServerPlayer p) {
                    Burst b = e.getValue();
                    p.displayClientMessage(Component.literal(String.format("Training Dummy: %.1f DPS over %.1f s, %d hits, %.0f damage, biggest hit %.1f",
                            b.dps(), Math.max(1f, (b.last - b.start) / 20f), b.hits, b.total, b.biggest)).withStyle(ChatFormatting.GOLD), true);
                }
            }
            bursts.clear();
        }
        if (getHealth() < getMaxHealth()) setHealth(getMaxHealth());
    }

    /** A hit landed (after armor and every bonus): add it to the hitter's burst and show their DPS. */
    void record(ServerPlayer p, float dealt) {
        long now = level().getGameTime();
        lastHit = now;
        Burst b = bursts.computeIfAbsent(p.getUUID(), k -> {
            Burst n = new Burst();
            n.start = now;
            return n;
        });
        b.last = now;
        b.total += dealt;
        b.hits++;
        b.biggest = Math.max(b.biggest, dealt);
        p.displayClientMessage(Component.literal(String.format("Training Dummy: %.1f DPS  (%d hits, %.0f damage)", b.dps(), b.hits, b.total))
                .withStyle(ChatFormatting.YELLOW), true);
    }

    /** The current burst for a player (self test). */
    Burst burst(UUID player) {
        return bursts.get(player);
    }

    /** Counts hits on dummies (lowest priority: the damage actually taken). */
    public static void onDamaged(LivingDamageEvent.Post event) {
        if (event.getEntity() instanceof TrainingDummy d && event.getSource().getEntity() instanceof ServerPlayer p
                && event.getNewDamage() > 0) {
            d.record(p, event.getNewDamage());
        }
    }

    /**
     * Boot check: a player's hits count toward their burst (the damage really taken), a huge hit doesn't kill it,
     * a monster's hit and fall damage do nothing, knockback doesn't move it, and it heals once the burst ends.
     */
    public static String selfTest(net.minecraft.server.level.ServerLevel level, ServerPlayer hero, net.minecraft.core.BlockPos center) {
        java.util.List<String> bad = new java.util.ArrayList<>();
        TrainingDummy d = com.dominiontrademarketing.kingdomcore.registry.ModEntities.TRAINING_DUMMY.get().create(level);
        if (d == null) return "FAIL no dummy";
        d.moveTo(center.getX() + 0.5, center.getY(), center.getZ() + 3.5, 0, 0);
        level.addFreshEntity(d);
        try {
            float full = d.getHealth();
            if (full < HEALTH) bad.add("starts at " + full + " health");
            if (!d.hurt(level.damageSources().playerAttack(hero), 6f)) bad.add("player hit didn't land");
            Burst b = d.burst(hero.getUUID());
            if (b == null || b.hits != 1 || b.total <= 0) bad.add("hit not counted: " + (b == null ? "no burst" : b.hits + " hits " + b.total));
            d.invulnerableTime = 0;
            d.hurt(level.damageSources().playerAttack(hero), 50_000f);
            if (!d.isAlive() || d.getHealth() < 1f) bad.add("a huge hit killed it");
            float before = d.getHealth();
            d.invulnerableTime = 0;
            net.minecraft.world.entity.monster.Zombie z = EntityType.ZOMBIE.create(level);
            if (z != null && d.hurt(level.damageSources().mobAttack(z), 5f)) bad.add("a monster hurt it");
            d.invulnerableTime = 0;
            if (d.hurt(level.damageSources().fall(), 5f)) bad.add("fall damage hurt it");
            if (d.getHealth() != before) bad.add("health changed from non-player damage");
            net.minecraft.world.phys.Vec3 pos = d.position();
            d.knockback(5, 1, 1);
            if (!d.getDeltaMovement().equals(net.minecraft.world.phys.Vec3.ZERO) && d.getDeltaMovement().horizontalDistanceSqr() > 0.01) bad.add("knockback moved it");
            // end the burst: it heals to full
            d.lastHit = level.getGameTime() - BURST_GAP;
            d.tick();
            if (d.getHealth() < d.getMaxHealth()) bad.add("didn't heal after the burst (" + d.getHealth() + ")");
            if (d.burst(hero.getUUID()) != null) bad.add("burst not cleared");
            if (pos.distanceToSqr(d.position()) > 0.01) bad.add("moved");
            return (bad.isEmpty() ? "OK" : "FAIL " + bad) + String.format(" firstHit=%.1f", b == null ? 0f : b.total);
        } finally {
            d.discard();
        }
    }
}
