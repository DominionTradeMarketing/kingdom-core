package com.dominiontrademarketing.kingdomcore.anim;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class MagePatternsTest {
    @Test
    void allEightEffectsStayLocalAndBoundedAtFractionalTicks() {
        for (String id : List.of("staff_bolt", "fireball", "frost_nova", "blink", "chain_lightning", "meteor", "arcane_barrier", "blizzard")) {
            String name = "mage_" + id;
            int end = MagePatterns.duration(name);
            assertTrue(end > 0 && end < 48, name);
            int peak = 0;
            for (double tick = 0; tick < end; tick += .25) {
                int[] count = {0};
                MagePatterns.draw(name, tick, (a, b, w0, w1, rgb, opacity) -> {
                    for (var p : List.of(a, b)) {
                        assertTrue(Math.hypot(p.x(), p.z()) < 3 && p.y() >= 0 && p.y() < 3.5, name + p);
                    }
                    assertTrue(w0 >= 0 && w1 >= 0 && w0 < .15 && w1 < .15, name);
                    assertTrue(opacity >= 0 && opacity <= 1, name);
                    if (opacity > .01) count[0]++;
                });
                peak = Math.max(peak, count[0]);
            }
            assertTrue(peak > 0 && peak <= 160, name);
            MagePatterns.draw(name, end, (a, b, w0, w1, rgb, opacity) -> fail());
        }
        assertEquals(0, MagePatterns.duration(""));
    }

    @Test
    void wardFadesInAfterSealAndExpiresAtTenSeconds() {
        for (double age = 0; age <= 201; age += .5) {
            int[] visible = {0};
            MagePatterns.ward(age, (a, b, w0, w1, rgb, alpha) -> {
                assertTrue(alpha >= 0 && alpha <= 1);
                for (var p : List.of(a, b)) {
                    assertTrue(Math.hypot(p.x(), p.z()) < 1.5 && p.y() > 0 && p.y() < 2);
                }
                if (alpha > 0) visible[0]++;
            });
            if (age <= 14 || age >= 200) assertEquals(0, visible[0]);
            if (age >= 24 && age <= 187) assertTrue(visible[0] > 0);
        }
    }
}
