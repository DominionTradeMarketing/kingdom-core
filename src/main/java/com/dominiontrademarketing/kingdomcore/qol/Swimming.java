package com.dominiontrademarketing.kingdomcore.qol;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Strong swimmer: every player swims {@link #SWIM_BONUS} faster than vanilla (Draft), so a river or lake on foot is a
 * short swim, not a slog. Mounted players don't need it: mounts trot over water (MountEntity#canStandOnFluid).
 * A transient attribute modifier (synced to the client, which moves the player), put back every 2 seconds so it
 * survives respawns and dimension changes.
 */
public final class Swimming {
    /** +75% swim speed (NeoForge swim_speed, base 1.0). */
    public static final double SWIM_BONUS = 0.75;
    static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "strong_swimmer");

    private Swimming() {}

    public static void register(IEventBus bus) {
        bus.addListener(Swimming::onPlayerTick);
    }

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player && player.tickCount % 40 == 0) apply(player);
    }

    /** Puts the swim bonus on the player if it's missing. */
    public static void apply(ServerPlayer player) {
        AttributeInstance swim = player.getAttribute(NeoForgeMod.SWIM_SPEED);
        if (swim == null || swim.hasModifier(ID)) return;
        swim.addOrUpdateTransientModifier(new AttributeModifier(ID, SWIM_BONUS, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
    }

    /** The player's swim speed multiplier (1.0 = vanilla). */
    public static double speed(ServerPlayer player) {
        AttributeInstance swim = player.getAttribute(NeoForgeMod.SWIM_SPEED);
        return swim == null ? 1.0 : swim.getValue();
    }
}
