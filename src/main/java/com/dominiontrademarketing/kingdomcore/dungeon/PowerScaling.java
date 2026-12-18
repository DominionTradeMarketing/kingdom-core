package com.dominiontrademarketing.kingdomcore.dungeon;

import java.util.Collection;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.level.Levels;
import com.dominiontrademarketing.kingdomcore.rules.BossPower;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * Puts {@link BossPower} on a dungeon's boss and hall enemies: health as an attribute modifier, damage as a
 * multiplier saved on the mob and applied to everything it (or its projectiles) deals to players.
 */
public final class PowerScaling {
    private PowerScaling() {}

    static final ResourceLocation POWER_HEALTH = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "power_health");
    /** Persistent-data key with the damage multiplier. */
    public static final String DAMAGE_KEY = KingdomCore.MODID + ":power_damage";
    /** Persistent-data key with the power level (shown in the self test and the boss's name). */
    public static final String LEVEL_KEY = KingdomCore.MODID + ":power_level";

    /** The strongest online fighter's level (0 if none is online). */
    public static int strongest(MinecraftServer server, Collection<UUID> ids) {
        int best = 0;
        for (UUID id : ids) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) best = Math.max(best, Levels.level(p));
        }
        return best;
    }

    public static int strongestOf(Collection<ServerPlayer> players) {
        int best = 0;
        for (ServerPlayer p : players) best = Math.max(best, Levels.level(p));
        return best;
    }

    /** A gate boss at a power level (before party scaling). */
    public static void boss(Entity e, DungeonDefinition def, int power) {
        if (!(e instanceof LivingEntity le)) return;
        AttributeInstance health = le.getAttribute(Attributes.MAX_HEALTH);
        if (health != null) {
            double own = health.getBaseValue();
            double target = BossPower.bossHealth(def.id(), def.tier(), own, power);
            setMultiplier(health, target / own);
            le.setHealth(le.getMaxHealth());
        }
        le.getPersistentData().putDouble(DAMAGE_KEY, BossPower.bossDamage(def.id(), def.tier(), power));
        le.getPersistentData().putInt(LEVEL_KEY, power);
    }

    /** A hall enemy (before elite or guardian boosts). */
    public static void hall(LivingEntity le, int power) {
        AttributeInstance health = le.getAttribute(Attributes.MAX_HEALTH);
        if (health != null) {
            setMultiplier(health, BossPower.hallHealth(power));
            le.setHealth(le.getMaxHealth());
        }
        le.getPersistentData().putDouble(DAMAGE_KEY, BossPower.hallDamage(power));
        le.getPersistentData().putInt(LEVEL_KEY, power);
    }

    private static void setMultiplier(AttributeInstance inst, double times) {
        if (times <= 1.0001) return;
        inst.addOrReplacePermanentModifier(new AttributeModifier(POWER_HEALTH, times - 1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    /** The saved damage multiplier of whoever is behind a hit (the shooter, for projectiles), or 1. */
    public static double damageOf(Entity attacker) {
        if (attacker == null) return 1;
        Entity owner = attacker instanceof net.neoforged.neoforge.entity.PartEntity<?> part ? part.getParent() : attacker;
        return owner.getPersistentData().contains(DAMAGE_KEY) ? owner.getPersistentData().getDouble(DAMAGE_KEY) : 1;
    }

    /** Players take the attacker's power multiplier. */
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof Player) || event.getEntity().level().isClientSide()) return;
        double times = damageOf(event.getSource().getEntity());
        if (times != 1) event.setAmount((float) (event.getAmount() * times));
    }
}
