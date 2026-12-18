package com.dominiontrademarketing.kingdomcore.boss.gate;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.registry.ModGateBosses;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

/**
 * Boot check for the Act 2 gate bosses (the dungeon arena check already spawns each one with its home point and
 * rolls its loot). This checks the fight rules: punish windows double the damage, wards cut it, the Drowned Bishop's
 * wave hits only on its front, his tide brings servants and wards him until they fall.
 */
public final class GateBossSelfTest {
    private GateBossSelfTest() {}

    public static String run(MinecraftServer server) {
        ServerLevel level = server.overworld();
        List<String> bad = new ArrayList<>();
        if (GateBoss.BAR_HEALTH * 4 > 1024) bad.add("bar health x4 party scaling passes Minecraft's 1024 cap");
        if (GateBoss.takenDamage(10, true, false) != 20f || GateBoss.takenDamage(10, false, true) != 3f || GateBoss.takenDamage(10, false, false) != 10f) {
            bad.add("stun/ward damage rule");
        }
        if (!DrownedBishop.onWaveFront(5.0, 5.2) || DrownedBishop.onWaveFront(2.0, 5.2) || DrownedBishop.onWaveFront(9.0, 5.2)) bad.add("wave front");
        if (DrownedBishop.tideAt(0) <= DrownedBishop.tideAt(1) || DrownedBishop.tideAt(2) != 0f) bad.add("tide thresholds");
        if (DrownedBishop.servantsFor(1) < 3 || DrownedBishop.servantsFor(4) <= DrownedBishop.servantsFor(1)) bad.add("tide servants by party size");

        BlockPos at = level.getSharedSpawnPos().offset(-300, 0, -300).atY(210);
        for (int x = -12; x <= 12; x++) for (int z = -12; z <= 12; z++) level.setBlock(at.offset(x, -1, z), Blocks.STONE.defaultBlockState(), 2);
        DrownedBishop bishop = ModGateBosses.DROWNED_BISHOP.get().create(level);
        try {
            if (bishop == null) return "FAIL drowned bishop didn't create";
            bishop.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
            level.addFreshEntity(bishop);
            float plain = hit(level, bishop);
            if (bishop.getMaxHealth() > 1024 || bishop.hitShare() > 0.2f || plain > 10f * bishop.hitShare() + 0.01f) {
                bad.add("bishop health " + bishop.getMaxHealth() + " share " + bishop.hitShare() + " plain hit " + plain);
            }
            bishop.stun(40);
            float stunned = hit(level, bishop);
            if (!bishop.isStunned()) bad.add("stun didn't take");
            if (plain <= 0 || stunned < plain * 1.8f) bad.add("stunned hit " + stunned + " vs plain " + plain);
            for (int i = 0; i < 45; i++) bishop.tick();
            if (bishop.isStunned()) bad.add("stun didn't end");
            int tide = bishop.testTide(level);
            if (tide < 3) bad.add("tide brought " + tide + " servants");
            if (!bishop.warded()) bad.add("tide didn't ward him");
            float warded = hit(level, bishop);
            if (warded > plain * 0.5f) bad.add("warded hit " + warded + " vs plain " + plain);
            bishop.killServants(level);
            bishop.tick();
            if (bishop.warded()) bad.add("ward stayed after the servants fell");
        } finally {
            if (bishop != null) {
                bishop.killServants(level);
                bishop.discard();
            }
            for (int x = -12; x <= 12; x++) for (int z = -12; z <= 12; z++) level.setBlock(at.offset(x, -1, z), Blocks.AIR.defaultBlockState(), 2);
        }
        return bad.isEmpty() ? "OK drowned bishop: stun x2, ward x0.3, wave front, tide servants + ward" : "FAIL " + String.join("; ", bad);
    }

    /** One 10-damage hit with invulnerability frames cleared; returns the health it took off (healed back after). */
    private static float hit(ServerLevel level, GateBoss boss) {
        boss.invulnerableTime = 0;
        float before = boss.getHealth();
        boss.hurt(level.damageSources().generic(), 10f);
        float lost = before - boss.getHealth();
        boss.setHealth(boss.getMaxHealth());
        return lost;
    }
}
