package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class GateSitesTest {
    @Test
    void northIsMinusZ() {
        assertArrayEquals(new int[] {0, -500}, GateSites.target(0, 0, 500, 0));
        assertArrayEquals(new int[] {500, 0}, GateSites.target(0, 0, 500, 90));
        assertArrayEquals(new int[] {-1232, -636}, GateSites.target(-1232, -1136, 500, 180));
    }

    @Test
    void bearingRoundTrips() {
        int[] p = GateSites.target(-1232, -1136, 1300, 225);
        assertEquals(225, GateSites.bearing(-1232, -1136, p[0], p[1]), 0.1);
        assertEquals("south-west", GateSites.compass(225));
        assertEquals("north", GateSites.compass(350));
        assertEquals("north-west", GateSites.compass(-45));
    }

    @Test
    void describesDistanceAndDirection() {
        assertEquals("about 1,200 blocks north-west of town", GateSites.describe(0, 0, -849, -849));
        assertEquals("in town", GateSites.describe(0, 0, 10, 10));
        assertEquals("about 400 blocks east of town", GateSites.describe(0, 0, 410, 0));
    }
}
