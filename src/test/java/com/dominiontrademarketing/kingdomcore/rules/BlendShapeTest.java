package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class BlendShapeTest {
    @Test
    void meetsTheTownAtTheWallAndTheWildAtTheEdge() {
        for (int x = -200; x < 200; x += 7) {
            assertEquals(70, BlendShape.target(x, 0, 0, 70, 90));
            assertTrue(Math.abs(BlendShape.target(x, 0, 2, 70, 90) - 70) <= 1, "near the wall at " + x);
            assertEquals(90, BlendShape.target(x, 0, BlendShape.RING, 70, 90));
        }
    }

    @Test
    void contoursAreNotStraightLinesAlongTheWall() {
        // same distance from a straight wall, different places along it: the height must vary
        java.util.Set<Integer> heights = new java.util.HashSet<>();
        for (int x = 0; x < 300; x += 5) heights.add(BlendShape.target(x, 0, 15, 60, 90));
        assertTrue(heights.size() >= 5, "heights along the wall at 15 blocks out: " + heights);
    }

    @Test
    void neverOvershoots() {
        for (int x = 0; x < 300; x += 3) {
            for (int d = 0; d <= BlendShape.RING; d++) {
                int h = BlendShape.target(x, d * 7, d, 64, 40);
                assertTrue(h <= 64 && h >= 40);
            }
        }
    }

    @Test
    void highLandSlopesGentlyNotAsATrench() {
        // wild land 24 blocks above the town: no step steeper than 2 blocks between neighbours,
        // and still mostly low within 6 blocks of the wall (meets the town's ground)
        for (int x = 0; x < 300; x += 3) {
            int prev = BlendShape.target(x, 0, 0, 64, 88);
            for (int d = 1; d <= BlendShape.RING; d++) {
                int h = BlendShape.target(x, 0, d, 64, 88);
                assertTrue(Math.abs(h - prev) <= 2, "step at x=" + x + " d=" + d + ": " + prev + " -> " + h);
                prev = h;
            }
            assertEquals(88, prev, "reaches the wild land by the ring's edge at x=" + x);
            assertTrue(BlendShape.target(x, 0, 3, 64, 88) <= 65, "near the wall at x=" + x);
        }
    }

    @Test
    void noiseIsSmoothAndBounded() {
        for (int i = 0; i < 1000; i++) {
            double a = BlendShape.noise(i, i * 0.5, 20, 1), b = BlendShape.noise(i + 1, i * 0.5, 20, 1);
            assertTrue(a >= -1 && a <= 1);
            assertTrue(Math.abs(a - b) < 0.2);
        }
    }
}
