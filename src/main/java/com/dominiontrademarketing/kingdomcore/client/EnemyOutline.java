package com.dominiontrademarketing.kingdomcore.client;

import java.util.HashSet;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: a red outline on every enemy near you, so you always know what's hostile, like the red target
 * highlight of WoW, Diablo or Path of Exile (person 2026-12-18: red outline on enemies; play test: "There's no red
 * outline. Sometimes a white one's there"). The white one was the vanilla Glowing effect that skills (Hunter's
 * Instinct, Mark) and dungeon elites put on an enemy: Glowing takes the entity's team colour, and enemies have no
 * team, so it was white. Now any enemy outline, ours or from a skill, is red.
 *
 * <p>Uses the game's own outline pass (the Glowing effect's), on your screen only, through the two client mixins
 * (Minecraft.shouldEntityAppearGlowing and Entity.getTeamColor) that party and clan mates use too
 * (client/MatesClient). It shows through walls within {@link #RANGE} blocks.
 */
public final class EnemyOutline {
    /** Draft: enemies this close (blocks) get the red outline. */
    static final double RANGE = 32;
    /** The outline colour (RGB), a strong red that reads on grass, stone, snow and at night. */
    public static final int RED = 0xFF2A22;

    /** Entity ids that get the outline now (read by the glow mixins every frame). */
    private static volatile Set<Integer> outlined = Set.of();
    private static boolean enabled = true;

    private EnemyOutline() {}

    static void init() {
        NeoForge.EVENT_BUS.addListener(EnemyOutline::onClientTick);
        NeoForge.EVENT_BUS.addListener(EnemyOutline::onLoggingOut);
        NeoForge.EVENT_BUS.addListener(EnemyOutline::onCommands);
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !enabled) {
            if (!outlined.isEmpty()) outlined = Set.of();
            return;
        }
        if (mc.player.tickCount % 2 != 0) return;
        Vec3 me = mc.player.position();
        double r2 = RANGE * RANGE;
        Set<Integer> ids = new HashSet<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (isEnemy(e) && e.position().distanceToSqr(me) <= r2) ids.add(e.getId());
        }
        outlined = ids.isEmpty() ? Set.of() : Set.copyOf(ids);
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        outlined = Set.of();
    }

    /** "/outlines on|off": a player who finds them busy can switch them off (Draft QoL; on by default, not saved). */
    private static void onCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("outlines")
                .then(net.minecraft.commands.Commands.literal("on").executes(c -> set(true)))
                .then(net.minecraft.commands.Commands.literal("off").executes(c -> set(false))));
    }

    private static int set(boolean on) {
        enabled = on;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                on ? "Red enemy outlines on." : "Red enemy outlines off. /outlines on to bring them back."), false);
        return 1;
    }

    /** Play test: switch the outline off and on. */
    static void setEnabled(boolean on) {
        enabled = on;
    }

    static boolean isEnemy(Entity e) {
        return e instanceof Enemy && e instanceof LivingEntity l && l.isAlive() && !e.isInvisible() && !e.isSpectator();
    }

    /** True for an enemy that gets the outline right now (mixin on Minecraft.shouldEntityAppearGlowing). */
    public static boolean outlined(Entity e) {
        return !outlined.isEmpty() && outlined.contains(e.getId()) && e.level().isClientSide();
    }

    /**
     * Outline colour for an enemy: red when it has our outline or a Glowing effect from a skill or the server, else
     * -1 (mixin on Entity.getTeamColor, client side only, so teams and the server are untouched).
     */
    public static int color(Entity e) {
        if (!(e instanceof Enemy) || !e.level().isClientSide()) return -1;
        return outlined.contains(e.getId()) || e.isCurrentlyGlowing() ? RED : -1;
    }

    /** Play test: enemies outlined now. */
    public static int count() {
        return outlined.size();
    }
}
