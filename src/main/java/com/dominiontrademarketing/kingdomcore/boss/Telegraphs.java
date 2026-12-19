package com.dominiontrademarketing.kingdomcore.boss;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * The warning shapes rare bosses draw before a big move (play test 2026-12-19: "attacks sucked and didn't make
 * sense"): a red ring for "get out of this circle", a red lane for "get out of this line", and a line on the action
 * bar for everyone near. Same language as the gate bosses' fight rules.
 */
public final class Telegraphs {
    public static final DustParticleOptions RED = new DustParticleOptions(new Vector3f(0.95f, 0.12f, 0.08f), 1.8f);

    private Telegraphs() {}

    /** A flat ring of {@code particle} on the ground, {@code r} blocks out. */
    public static void ring(ServerLevel level, Vec3 at, double r, ParticleOptions particle) {
        int n = Math.max(12, (int) (r * 7));
        for (int i = 0; i < n; i++) {
            double a = i * Math.PI * 2 / n;
            level.sendParticles(particle, at.x + Math.cos(a) * r, at.y + 0.15, at.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
        }
    }

    /** A red lane 3 blocks wide from {@code from} along flat {@code dir} for {@code length} blocks. */
    public static void lane(ServerLevel level, Vec3 from, Vec3 dir, double length) {
        Vec3 side = new Vec3(-dir.z, 0, dir.x);
        for (double s = 1; s <= length; s += 1.2) {
            for (double o : new double[] {-1, 0, 1}) {
                Vec3 p = from.add(dir.scale(s)).add(side.scale(o));
                level.sendParticles(RED, p.x, p.y + 0.15, p.z, 1, 0.1, 0, 0.1, 0);
            }
        }
    }

    /** Tells everyone within 40 blocks of {@code boss} on the action bar. */
    public static void tell(ServerLevel level, Entity boss, Component text) {
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(boss) < 40 * 40) p.displayClientMessage(text, true);
        }
    }
}
