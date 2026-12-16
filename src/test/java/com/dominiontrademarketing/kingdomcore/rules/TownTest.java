package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

class TownTest {
    @Test
    void repairCostScalesWithDamage() {
        TownSettings t = TownSettings.DEFAULTS;
        assertEquals(0, t.repairCost(0, 250, false));
        assertEquals(30, t.repairCost(125, 250, false));   // 5 + 50% x 0.5
        assertEquals(55, t.repairCost(250, 250, false));
        assertEquals(110, t.repairCost(250, 250, true));
        assertEquals(6, t.repairCost(1, 1561, false));     // any damage costs at least the base, rounded up
    }

    @Test
    void parsesShop() {
        ShopDefinition s = ShopDefinition.fromJson("market", JsonParser.parseString("""
                {"title": "Market", "npc": "market_trader", "items": [
                  {"item": "minecraft:bread", "count": 8, "price": 6, "category": "Supplies"},
                  {"item": "minecraft:potion", "potion": "minecraft:healing", "price": 15}
                ]}""").getAsJsonObject());
        assertEquals("market_trader", s.npc());
        assertEquals(2, s.entries().size());
        assertEquals(8, s.entry(0).count());
        assertEquals("minecraft:healing", s.entry(1).potion());
        assertEquals(1, s.entry(1).count());
        assertNull(s.entry(2));
        assertNull(s.entry(-1));
    }

    @Test
    void rejectsBadShop() {
        assertThrows(IllegalArgumentException.class, () -> ShopDefinition.fromJson("x",
                JsonParser.parseString("{\"items\": [{\"item\": \"minecraft:bread\", \"price\": -1}]}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class, () -> ShopDefinition.fromJson("x",
                JsonParser.parseString("{\"items\": []}").getAsJsonObject()));
    }

    @Test
    void parsesBestiaryEntry() {
        BestiaryEntry b = BestiaryEntry.fromJson("naga", JsonParser.parseString("""
                {"name": "Naga", "dungeon": "naga", "tips": ["dodge"], "king_bounty": 50}""").getAsJsonObject());
        assertEquals("Naga", b.name());
        assertEquals(1, b.tips().size());
        assertTrue(b.drops().isEmpty());
        assertEquals(50, b.kingBounty());
    }
}
