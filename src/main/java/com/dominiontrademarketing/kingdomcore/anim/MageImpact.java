package com.dominiontrademarketing.kingdomcore.anim;

import static java.lang.Math.*;

import com.dominiontrademarketing.kingdomcore.anim.MagePatterns.Point;
import com.dominiontrademarketing.kingdomcore.anim.MagePatterns.Stroke;
import net.minecraft.world.phys.Vec3;

/** World-space effects use the server's resolved positions. All times below are game ticks. */
final class MageImpact {
    private static final int HOT = 0xff5918, GOLD = 0xffc347, SUN = 0xfff2ad, ROSE = 0xf167ff;
    private static final int ICE = 0x49caff, SNOW = 0xddffff, ARC = 0x6485ff, VIOLET = 0x9050ff;
    private final double t;
    private final int detail;
    private final Stroke pen;

    MageImpact(double age, int detail, Stroke pen) {
        this.t = age;
        this.detail = detail;
        this.pen = pen;
    }

    void draw(MageEffect effect, Vec3 eye) {
        var points = effect.points();
        Vec3 start = points.getFirst();
        switch (effect.kind()) {
            case FIRE, BOLT -> {
                Vec3 end = points.getLast();
                boolean fire = effect.kind() == MageEffect.Kind.FIRE;
                Vec3 dir = end.subtract(start).normalize();
                Vec3 side = dir.cross(new Vec3(0, 1, 0)).normalize();
                if (side.lengthSqr() < .01) side = new Vec3(1, 0, 0);
                // Both attacks are hitscan. Show the entire path on receipt, then fade the trail.
                Vec3 up = side.cross(dir);
                double life = fire ? 7 : 5;
                Vec3 origin = source(start, end, eye);
                Point p = point(origin);
                int count = 8 + detail * 5;
                double fade = 1 - smooth(t / life);
                if (fade > 0) {
                    for (int i = 1; i <= count; i++) {
                        double u = (double) i / count;
                        double a = u * TAU * 2 + t * .52;
                        double r = sin(PI * u) * (.06 + .14 * u);
                        Vec3 center = origin.lerp(end, u);
                        Point q = point(center.add(side.scale(r * cos(a))).add(up.scale(r * sin(a))));
                        pen.draw(p, q, fire ? .048 : .021, fire ? .04 : .018, fire ? HOT : VIOLET, fade);
                        if (detail > 0) pen.draw(p, q, .012, .01, fire ? SUN : SNOW, fade);
                        p = q;
                    }
                }
                double f = t / effect.kind().ticks;
                Point impact = point(end.subtract(dir.scale(.04)));
                burst(impact, f, fire ? 1.05 : .54, fire ? GOLD : ROSE);
                if (detail > 0) {
                    Point last = null;
                    for (int i = 0; i <= 24; i++) {
                        double a = TAU * i / 24;
                        double r = (.16 + .7 * sqrt(f)) * (fire ? 1 : .47);
                        Point next = point(end.subtract(dir.scale(.05)).add(side.scale(r * cos(a))).add(up.scale(r * sin(a))));
                        if (last != null) pen.draw(last, next, .025, .025, fire ? HOT : VIOLET, 1 - f);
                        last = next;
                    }
                }
            }
            case CHAIN -> {
                for (int i = 1; i < points.size(); i++) {
                    Vec3 from = points.get(i - 1), to = points.get(i);
                    if (i == 1) from = source(from, to, eye);
                    double fade = (1 - t / 9) * (.65 + .35 * cos(t * 2 - i));
                    arc(from, to, i * 17 + floor(t / 1.6), fade);
                    if (detail > 0) burst(point(to), t / 9, .46, SNOW);
                }
            }
            case NOVA -> {
                double f = t / 15;
                ring(point(start), .4 + 5.6 * (1 - pow(1 - f, 3)), .09, .054 * (1 - f), ICE, 1 - f);
                if (detail > 0) ring(point(start), 6, .12, .018, SNOW, .65 * (1 - f));
                // Shards break through just behind the moving rim. Stagger the six
                // sectors and fold each tip into the ground before the ring expires.
                int count = 6 * (detail + 1);
                for (int i = 0; i < count; i++) {
                    double a = TAU * i / count + .08 * sin(i * 11);
                    double delay = .07 + .42 * (.5 + .5 * sin(i * 3.7));
                    double phase = (f - delay) / .5;
                    if (phase <= 0 || phase >= 1) continue;
                    double r = .4 + 5.6 * (1 - pow(1 - delay, 3));
                    double dx = cos(a), dz = sin(a);
                    double lift = smooth(phase * 3) * (1 - smooth((phase - .4) / .6));
                    double h = (.64 + .27 * cos(i * 5)) * lift;
                    Point foot = point(start).add(dx * r, .055, dz * r);
                    Point tip = foot.add(h * .55 * dx, h, h * .55 * dz);
                    pen.draw(foot, tip, .125 * lift, 0, ICE, .82 * lift);
                    if (detail > 0) {
                        pen.draw(foot.add(-dz * .06, 0, dx * .06), tip, .039 * lift, 0, SNOW, lift);
                        pen.draw(foot, foot.add(-dz * h * .4, h * .48, dx * h * .4), .067 * lift, 0, ICE, lift);
                    }
                }
            }
            case BLINK -> {
                // Leave the departure point in the world, even if the player immediately changes heading.
                double f = t / 10;
                for (int i = 0; i < 3 + detail; i++) {
                    double a = i * 2.4 + t * .23;
                    Point p = point(start).add(.47 * cos(a), .12, .47 * sin(a));
                    pen.draw(p, point(start).add(.13 * sin(a), 2.14 * (1 - f), .13 * cos(a)),
                            .047, 0, i % 2 == 0 ? ROSE : VIOLET, 1 - f);
                }
                ring(point(start), .8 * (1 - f), .09, .035, ROSE, 1 - f);
                ring(point(points.getLast()), .4 + .8 * sqrt(f), .09, .031, VIOLET, 1 - f);
            }
            case FALL -> {
                Point center = point(start);
                double f = t / 30;
                ring(center, 4, .09, .028, HOT, .68 + .31 * f);
                if (detail > 0) ring(center, 4 * (1 - f), .12, .018, GOLD, .67);
                double y = 8.3 * (1 - f * f * f);
                double size = .13 + .77 * smooth(t / 21);
                for (int i = 0; i < 5 + detail * 3; i++) {
                    double a = i * 2.4 + t * .26;
                    Point p = center.add(size * cos(a), y + size * sin(2 * a) * .6, size * sin(a));
                    pen.draw(p, center.add(0, y, 0), .09, .25, i % 2 == 0 ? HOT : GOLD, .94);
                    pen.draw(p, p.add(.3 * cos(a), .48 + 2.8 * f * f, .3 * sin(a)), .085, 0, HOT, .85);
                }
            }
            case CRATER, BURST -> {
                boolean meteor = effect.kind() == MageEffect.Kind.CRATER;
                double f = t / effect.kind().ticks;
                Point p = point(start);
                double radius = meteor ? 4 : 2.5;
                burst(p, f, radius, meteor ? GOLD : ROSE);
                ring(p, radius * (1 - pow(1 - f, 3)), .12, .084 * (1 - f), meteor ? HOT : VIOLET, 1 - f);
                if (detail >= 2) ring(p, radius * sqrt(f), .24, .026, meteor ? SUN : ROSE, 1 - f);
            }
            case STORM -> {
                // The storm persists without the caster. A pulse every 10 ticks matches the damage schedule.
                Point c = point(start);
                double fade = 1 - smooth((t - 110) / 10);
                double beat = 1 - (t % 10) / 10;
                ring(c, 5, .085, .016 + .021 * beat, ICE, fade * (.49 + .36 * beat));
                for (int i = 0; i < 3 + detail * 2; i++) {
                    double phase = 2.4 * i - t * .097;
                    Point last = null;
                    int n = 7 + detail * 3;
                    double rise = (i * .38 + .012 * t) % 1;
                    double alpha = fade * .72 * smooth(rise * 8) * smooth((1 - rise) * 8);
                    for (int j = 0; j <= n; j++) {
                        double f = (double) j / n, a = phase - 1.49 * f;
                        double y = .24 + 4.3 * rise;
                        double r = 4.26 - .68 * cos(phase) + .28 * sin(3 * f);
                        Point q = c.add(r * cos(a), y + f * .92, r * sin(a));
                        if (last != null) pen.draw(last, q, .035 * sin(PI * (j - 1) / n),
                                .035 * sin(PI * f), i % 2 == 0 ? ICE : SNOW, alpha);
                        last = q;
                    }
                }
            }
        }
    }

    private static Vec3 source(Vec3 start, Vec3 end, Vec3 eye) {
        if (eye.distanceToSqr(start) > .65) return start;
        Vec3 dir = end.subtract(start);
        Vec3 right = dir.cross(new Vec3(0, 1, 0)).normalize();
        return start.lerp(end, min(.42, .82 / max(1, dir.length()))).add(right.scale(.31)).add(0, -.13, 0);
    }

    private static double smooth(double f) {
        f = clamp(f, 0, 1);
        return f * f * (3 - 2 * f);
    }

    private static Point point(Vec3 p) { return new Point(p.x, p.y, p.z); }

    private void ring(Point c, double r, double h, double width, int rgb, double alpha) {
        int n = 24 + detail * 12;
        Point last = c.add(r, h, 0);
        for (int i = 1; i <= n; i++) {
            double a = TAU * i / n;
            Point p = c.add(r * cos(a), h, r * sin(a));
            pen.draw(last, p, width, width, rgb, alpha);
            last = p;
        }
    }

    private void burst(Point center, double f, double radius, int color) {
        for (int i = 0; i < 6 + detail * 4; i++) {
            double a = i * 2.4;
            double r = radius * (.35 + .64 * sqrt(f)) * (.83 + .17 * sin(i * 7));
            double y = radius * (.33 + .31 * sin(a * 3)) * sin(PI * f);
            Point tip = center.add(r * cos(a), y, r * sin(a));
            double l = .17 + .51 * (1 - f);
            pen.draw(tip, tip.add(-l * r * cos(a), -y * l, -l * r * sin(a)), .044 * (1 - f), 0, color, 1 - f);
        }
    }

    private void arc(Vec3 from, Vec3 to, double seed, double fade) {
        int n = 6 + detail * 4;
        double scatter = min(.32, from.distanceTo(to) * .09);
        Point last = point(from);
        for (int i = 1; i <= n; i++) {
            double u = (double) i / n, k = seed + 4.79 * i;
            double r = sin(PI * u) * scatter;
            Point p = point(from.lerp(to, u)).add(r * sin(k), r * cos(k * 3), r * cos(k));
            pen.draw(last, p, .044, .042, ARC, .64 * fade);
            pen.draw(last, p, .017, .014, SNOW, fade);
            if (detail > 0 && i % 4 == 2) pen.draw(p, p.add(.33 * cos(k), .41 * sin(k), .27), .019, 0, ARC, fade);
            last = p;
        }
    }
}
