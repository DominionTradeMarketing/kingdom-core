package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

class EconomyTest {
    @Test
    void firstClassIsFreeSwitchingCosts() {
        EconomySettings e = EconomySettings.DEFAULTS;
        assertEquals(0, e.classCost("", "warrior"));
        assertEquals(100, e.classCost("warrior", "mage"));
        assertEquals(0, e.classCost("mage", "mage"));
    }

    @Test
    void parsesSettings() {
        EconomySettings e = EconomySettings.fromJson("economy",
                JsonParser.parseString("{\"class_switch_cost\": 250, \"first_class_free\": false}").getAsJsonObject());
        assertEquals(250, e.classCost("", "warrior"));
        assertEquals(1, e.mobKillCoins());
    }

    @Test
    void skillTiersFollowLevels() {
        EconomySettings e = EconomySettings.DEFAULTS;
        assertEquals(1, e.tierLevel(1));
        assertEquals(10, e.tierLevel(2));
        assertEquals(30, e.tierLevel(4));
        assertEquals(30, e.tierLevel(9));
        EconomySettings parsed = EconomySettings.fromJson("economy",
                JsonParser.parseString("{\"skill_tier_levels\": [1, 5]}").getAsJsonObject());
        assertEquals(5, parsed.tierLevel(2));
        assertEquals(5, parsed.tierLevel(3));
    }

    @Test
    void walletNeverGoesNegative() {
        assertEquals(-1, Wallet.spend(50, 100));
        assertEquals(0, Wallet.spend(100, 100));
        assertEquals(150, Wallet.add(100, 50));
        assertEquals(Long.MAX_VALUE, Wallet.add(Long.MAX_VALUE, 1));
    }
}
