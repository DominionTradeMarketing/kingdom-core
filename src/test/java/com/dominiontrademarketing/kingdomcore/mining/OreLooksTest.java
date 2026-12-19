package com.dominiontrademarketing.kingdomcore.mining;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

/**
 * Players must be able to tell our ores apart at a glance (a friend couldn't, 2026-12-19: every ore was the same
 * scatter of dots in another colour). Each ore texture has its own shape; this fails the build when two of them are
 * close in both shape and colour, or one is too faint. The textures come from tools/mining/make_mining.py.
 */
class OreLooksTest {
    private static final String[] ORES = {"silver", "deepsteel", "ruby", "sapphire", "topaz", "jade", "onyx", "moonstone"};

    private static BufferedImage overlay(String ore) throws IOException {
        String path = "assets/kingdom_core/textures/block/" + ore + "_ore_overlay.png";
        try (InputStream in = OreLooksTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, path + " is missing");
            return ImageIO.read(in);
        }
    }

    private static boolean[] mask(BufferedImage im) {
        boolean[] m = new boolean[256];
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) m[y * 16 + x] = (im.getRGB(x, y) >>> 24) > 0;
        return m;
    }

    private static double[] colour(BufferedImage im) {
        double[] sum = new double[3];
        int n = 0;
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int p = im.getRGB(x, y);
                if ((p >>> 24) == 0) continue;
                sum[0] += p >> 16 & 0xFF;
                sum[1] += p >> 8 & 0xFF;
                sum[2] += p & 0xFF;
                n++;
            }
        }
        for (int i = 0; i < 3; i++) sum[i] /= Math.max(1, n);
        return sum;
    }

    @Test
    void everyOreHasItsOwnLook() throws IOException {
        Map<String, BufferedImage> all = new LinkedHashMap<>();
        for (String ore : ORES) {
            BufferedImage im = overlay(ore);
            assertTrue(im.getWidth() == 16 && im.getHeight() == 16, ore + " ore texture must be 16x16");
            int drawn = 0;
            for (boolean b : mask(im)) if (b) drawn++;
            assertTrue(drawn >= 40, ore + " ore is too faint to notice: only " + drawn + " of 256 pixels drawn");
            all.put(ore, im);
        }
        for (int i = 0; i < ORES.length; i++) {
            for (int j = i + 1; j < ORES.length; j++) {
                boolean[] a = mask(all.get(ORES[i])), b = mask(all.get(ORES[j]));
                int both = 0, either = 0;
                for (int k = 0; k < 256; k++) {
                    if (a[k] && b[k]) both++;
                    if (a[k] || b[k]) either++;
                }
                double same = (double) both / either;
                double[] ca = colour(all.get(ORES[i])), cb = colour(all.get(ORES[j]));
                double far = Math.sqrt(Math.pow(ca[0] - cb[0], 2) + Math.pow(ca[1] - cb[1], 2) + Math.pow(ca[2] - cb[2], 2));
                assertTrue(same <= 0.55 && !(same > 0.35 && far < 80), String.format(
                        "%s ore and %s ore look alike: %.0f%% of their pixels are the same, colours %.0f apart",
                        ORES[i], ORES[j], same * 100, far));
            }
        }
    }
}
