package com.dominiontrademarketing.kingdomcore.anim;

import static java.lang.Math.*;

/** Continuous caster choreography in blocks (left, up, forward). No world or target simulation. */
final class MagePatterns {
    private static final int AMBER = 0xff9226, FLAME = 0xff4218, SUN = 0xffed96;
    private static final int FROST = 0x48dfff, WHITE = 0xd9ffff, INDIGO = 0x7150ff;
    private static final int ARC = 0x599cff, ROSE = 0xff79e7, JADE = 0x2dffc5;

    record Point(double x, double y, double z) {
        Point add(double dx, double dy, double dz) {
            return new Point(x + dx, y + dy, z + dz);
        }
    }

    interface Stroke {
        void draw(Point a, Point b, double startWidth, double endWidth, int color, double opacity);
    }

    private final double t;
    private final Stroke pen;

    private MagePatterns(double time, Stroke pen) {
        this.t = time;
        this.pen = pen;
    }

    static int duration(String name) {
        return switch (name) {
            case "mage_staff_bolt" -> 9;
            case "mage_fireball" -> 14;
            case "mage_frost_nova" -> 19;
            case "mage_blink" -> 12;
            case "mage_chain_lightning" -> 16;
            case "mage_meteor" -> 39;
            case "mage_arcane_barrier" -> 23;
            case "mage_blizzard" -> 31;
            default -> 0;
        };
    }

    static void draw(String name, double tick, Stroke pen) {
        if (tick < 0 || tick >= duration(name)) return;
        MagePatterns fx = new MagePatterns(tick, pen);
        switch (name) {
            case "mage_staff_bolt" -> fx.glint(new Point(-.28, 1.43, 1.22), .21, ROSE, fx.pulse(0, 4, 9));
            case "mage_fireball" -> fx.fire();
            case "mage_frost_nova" -> fx.nova();
            case "mage_blink" -> fx.blink();
            case "mage_chain_lightning" -> fx.lightning();
            case "mage_meteor" -> fx.meteor();
            case "mage_arcane_barrier" -> fx.barrier();
            case "mage_blizzard" -> fx.blizzard();
        }
    }

    private double ease(double start, double end) {
        double u = clamp((t - start) / (end - start), 0, 1);
        return u * u * (3 - 2 * u);
    }

    private double pulse(double start, double peak, double end) {
        return ease(start, peak) * (1 - ease(peak, end));
    }

    private interface Path { Point at(double u); }

    /** Taper both ends so a trail reads as one brush stroke. Width is a half-width. */
    private void sweep(int n, Path path, double width, int color, double alpha) {
        if (alpha < .01) return;
        Point last = path.at(0);
        double w = 0;
        for (int i = 1; i <= n; i++) {
            double u = (double) i / n;
            Point p = path.at(u);
            double next = width * sin(PI * u);
            pen.draw(last, p, w, next, color, alpha);
            last = p;
            w = next;
        }
    }

    private void glint(Point p, double r, int color, double alpha) {
        if (alpha < .01) return;
        for (int sign = -1; sign <= 1; sign += 2) {
            pen.draw(p, p.add(0, sign * r, 0), r * .15, 0, color, alpha);
            pen.draw(p, p.add(sign * r * .65, 0, 0), r * .11, 0, color, alpha);
        }
    }

    private void fire() {
        double flare = pulse(1, 5, 11);
        double z = .6 + ease(1, 5) * 1.06 + ease(5, 11) * .54;
        Point tip = new Point(-.69 + .81 * ease(2, 5), 1.55 + .22 * pulse(1, 3, 5), z);
        for (int i = 0; i < 3; i++) {
            double phase = i * TAU / 3 + t * .38;
            sweep(18, u -> {
                double a = phase + 3.8 * u, r = (.47 - .32 * u) * flare;
                return tip.add(r * cos(a), r * sin(a), (u - 1) * .83);
            }, .058, i == 0 ? SUN : FLAME, flare);
        }
        glint(tip, .47 * flare, SUN, flare);
        double burst = ease(4, 14);
        for (int i = 0; i < 13; i++) {
            double a = i * 2.4;
            double r = (.27 + .52 * burst) * (.77 + .26 * sin(7 * a));
            Point p = tip.add(r * cos(a), r * sin(a) - burst * burst * .4, .24 * cos(a * 4));
            pen.draw(p, p.add(.18 * cos(a), .18 * sin(a), .14), .022, 0, AMBER, pulse(4, 6, 14));
        }
    }

    private void nova() {
        double bloom = ease(5, 13), fade = pulse(5, 9, 19);
        for (int i = 0; i < 6; i++) {
            double a = i * TAU / 6 + .23;
            double r = .36 + bloom * 1.16;
            sweep(12, u -> {
                double b = a + (u - .5) * 1.12;
                return new Point(r * cos(b), .09 + .08 * sin(PI * u), r * sin(b));
            }, .028, FROST, fade);
            Point root = new Point(.32 * cos(a), .1, .32 * sin(a));
            Point edge = new Point(r * cos(a), .13, r * sin(a));
            pen.draw(root, edge, .012, .035, WHITE, fade);
            double h = pulse(6 + i % 3, 11 + i % 3, 19);
            for (int d = -1; d <= 1; d++) {
                double b = a + d * .76;
                Point shard = edge.add(.32 * h * cos(b), h * (d == 0 ? .63 : .31), .32 * h * sin(b));
                pen.draw(edge, shard, .072, 0, FROST, h);
                pen.draw(edge, shard, .022, 0, WHITE, h);
            }
        }
    }

    private void blink() {
        // The packet arrives at the destination. The curved slit zips shut behind the shoulder.
        double open = pulse(0, 2, 10);
        for (int side = -1; side <= 1; side += 2) {
            double x = side * .78 * open;
            sweep(24, u -> new Point(x * sin(PI * u) + .48 * (u - .5), .03 + u * 2.28,
                    -.46 + .26 * sin(PI * u)), .066, INDIGO, open);
            sweep(24, u -> new Point(x * .94 * sin(PI * u) + .48 * (u - .5), .03 + u * 2.28,
                    -.44 + .26 * sin(PI * u)), .017, ROSE, open);
        }
        for (int i = 0; i < 9; i++) {
            double h = .24 + .175 * i, x = (i % 2 == 0 ? -1 : 1) * (.38 + .28 * sin(i));
            double z = ease(0, 10) * 1.26 - .43;
            pen.draw(new Point(x, h, z - 1.1), new Point(x + .17, h - .22, z),
                    0, .022, i % 3 == 0 ? ROSE : INDIGO, pulse(i % 3, 4, 12));
        }
    }

    private void bolt(Point a, Point b, double seed, double fade) {
        Point prev = a;
        for (int i = 1; i <= 11; i++) {
            double u = i / 11.0;
            double k = seed + i * 17.7;
            double r = .17 * sin(PI * u);
            Point p = new Point(a.x + (b.x - a.x) * u + r * sin(k), a.y + (b.y - a.y) * u + r * cos(k * 3),
                    a.z + (b.z - a.z) * u + r * sin(k * 4));
            pen.draw(prev, p, .041, .032, ARC, fade * .6);
            pen.draw(prev, p, .016, .009, WHITE, fade);
            if (i == 3 || i == 7) {
                Point fork = p.add(.23 * sin(k), .26 * cos(k), .09);
                pen.draw(p, fork, .016, .009, WHITE, fade);
                pen.draw(fork, fork.add(.19 * sin(k), -.07, .16), .009, 0, ARC, fade);
            }
            prev = p;
        }
    }

    private void lightning() {
        Point palm = new Point(-.05, 1.41, 1.04);
        double flash = max(pulse(2, 5, 9), pulse(8, 11, 16));
        double seed = floor(t / 1.6) * .77;
        bolt(new Point(-1.32 + .25 * ease(6, 10), 1.8, .03), palm, seed, flash);
        bolt(palm, palm.add(.13, .08, 1.46), seed + .6, flash);
        glint(palm, .32, WHITE, flash);
    }

    private void meteor() {
        double gather = ease(5, 19), collapse = ease(24, 29), flare = pulse(4, 18, 30);
        double y = 1.44 + gather * 1.17 - collapse * .5;
        double radius = (.82 - gather * .29) * (1 - collapse);
        for (int i = 0; i < 3; i++) {
            double plane = TAU * i / 3 + t * .085;
            sweep(36, u -> {
                double a = TAU * u + plane;
                double x = radius * cos(a), z = radius * sin(a);
                return new Point(x * cos(plane) - .42 * z * sin(plane), y + .86 * z,
                        x * sin(plane) + .42 * z * cos(plane));
            }, .022, i == 1 ? SUN : AMBER, flare);
        }
        glint(new Point(0, y, 0), .46 * flare, SUN, flare);
        for (int i = 0; i < 12; i++) {
            double a = i * TAU / 12 + .06 * t;
            double r = .61 + .17 * cos(a * 3);
            pen.draw(new Point(r * cos(a), .1, r * sin(a)), new Point(.06 * cos(a), y, .06 * sin(a)),
                    .018, 0, FLAME, pulse(6, 13, 21) * .64);
            double b = ease(29, 39);
            Point p = new Point(.22, .15, 1.04);
            pen.draw(p.add(.36 * cos(a), 0, .36 * sin(a)),
                    p.add(b * 1.29 * cos(a), b * (.47 + .36 * sin(5 * a)), b * 1.29 * sin(a)),
                    .063, 0, AMBER, pulse(29, 31, 39));
        }
    }

    /** A low, breathing orbit tracks the actual absorption pool and folds inward as it expires. */
    static void ward(double age, Stroke pen) {
        if (age < 14 || age >= 200) return;
        MagePatterns fx = new MagePatterns(age, pen);
        double fade = fx.ease(14, 24) * (1 - fx.ease(187, 200));
        for (int i = 0; i < 3; i++) {
            double phase = i * TAU / 3 + age * .052;
            double r = .64 + .21 * fade;
            fx.sweep(10, u -> {
                double a = phase + u * 1.33;
                return new Point(r * cos(a), .74 + .16 * sin(a * 2 + age * .041), r * sin(a));
            }, .012, JADE, fade * .46);
            fx.glint(new Point(r * cos(phase), .74 + .16 * sin(phase * 2 + age * .041), r * sin(phase)),
                    .067, JADE, fade * .71);
        }
    }

    private void barrier() {
        double alpha = pulse(2, 8, 23);
        double size = .19 + .72 * ease(2, 9) - .11 * pulse(9, 12, 16);
        double z = .62 + .61 * ease(2, 9);
        for (int i = 0; i < 6; i++) {
            double a = TAU * i / 6 + .38 * (1 - ease(4, 13));
            Point p = seal(a, size, z);
            pen.draw(p, seal(a + TAU / 6, size, z), .021, .021, JADE, alpha);
            pen.draw(seal(a, .81 * size, z), seal(a + TAU / 3, .81 * size, z), .009, .009, JADE, alpha * .64);
            glint(p, .105, WHITE, alpha);
            double phase = a - .087 * t;
            sweep(9, u -> seal(phase + .88 * u, size * 1.1, z), .016, WHITE, alpha);
        }
    }

    private static Point seal(double a, double r, double z) {
        return new Point(r * cos(a), 1.12 + r * sin(a), z);
    }

    private void blizzard() {
        double rise = ease(2, 22);
        for (int i = 0; i < 4; i++) {
            double angle = TAU * i / 4 - t * .33;
            double fade = pulse(i * 1.6, 13 + i, 28 + i);
            sweep(27, u -> {
                double a = angle - 3.7 * u;
                double r = .81 + .5 * u;
                return new Point(r * cos(a), .1 + rise * 1.5 + .91 * u,
                        r * sin(a) + ease(19, 31) * 1.18);
            }, i % 2 == 0 ? .052 : .018, i % 2 == 0 ? FROST : WHITE, fade);
            glint(new Point(1.37 * cos(angle), .51 + rise * 1.78, 1.37 * sin(angle)), .145, WHITE, fade);
        }
    }
}
