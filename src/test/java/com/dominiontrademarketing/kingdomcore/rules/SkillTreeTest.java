package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

class SkillTreeTest {
    static ClassDefinition warrior() {
        return ClassDefinition.fromJson("warrior", JsonParser.parseString("""
                {"name": "Warrior", "skills": [
                  {"id": "charge", "tier": 1, "type": "active", "cooldown": 8},
                  {"id": "cleave", "tier": 1, "type": "active", "cooldown": 6},
                  {"id": "war_cry", "tier": 2, "type": "active", "cooldown": 30},
                  {"id": "toughness", "tier": 2, "type": "passive"},
                  {"id": "rage", "tier": 3, "type": "active", "cooldown": 45}
                ]}""").getAsJsonObject());
    }

    final int[] costs = {25, 75, 150, 300};

    @Test
    void firstSkillIsFreeThenTiersCost() {
        ClassDefinition w = warrior();
        Set<String> owned = new HashSet<>();
        assertEquals(0, SkillTree.cost(w, owned, "charge", costs));
        owned.add("charge");
        assertEquals(25, SkillTree.cost(w, owned, "cleave", costs));
        assertEquals(75, SkillTree.cost(w, owned, "war_cry", costs));
    }

    @Test
    void tiersOpenWithTwoSkillsBelow() {
        ClassDefinition w = warrior();
        Set<String> owned = new HashSet<>(Set.of("charge"));
        assertEquals(SkillTree.BuyCheck.TIER_LOCKED, SkillTree.check(w, owned, "war_cry", 2));
        owned.add("cleave");
        assertEquals(SkillTree.BuyCheck.OK, SkillTree.check(w, owned, "war_cry", 2));
        assertEquals(SkillTree.BuyCheck.TIER_LOCKED, SkillTree.check(w, owned, "rage", 2));
        owned.add("toughness");
        owned.add("war_cry");
        assertEquals(SkillTree.BuyCheck.OK, SkillTree.check(w, owned, "rage", 2));
        assertEquals(SkillTree.BuyCheck.OWNED, SkillTree.check(w, owned, "charge", 2));
        assertEquals(SkillTree.BuyCheck.UNKNOWN, SkillTree.check(w, owned, "fly", 2));
    }

    @Test
    void equipSwapsAndRejectsPassives() {
        ClassDefinition w = warrior();
        Set<String> owned = Set.of("charge", "cleave", "toughness");
        String[] slots = {"charge", "cleave", "", ""};
        assertFalse(SkillTree.equip(w, owned, slots, 2, "toughness"));
        assertFalse(SkillTree.equip(w, owned, slots, 2, "rage"));
        assertTrue(SkillTree.equip(w, owned, slots, 0, "cleave"));
        assertArrayEquals(new String[] {"cleave", "charge", "", ""}, slots);
    }

    @Test
    void autoEquipFillsFirstEmptySlot() {
        ClassDefinition w = warrior();
        String[] slots = {"charge", "", "", ""};
        SkillTree.autoEquip(slots, w.skill("cleave"));
        SkillTree.autoEquip(slots, w.skill("toughness"));
        assertArrayEquals(new String[] {"charge", "cleave", "", ""}, slots);
    }

    @org.junit.jupiter.api.Test
    void everyClassHasAStarterKit() throws java.io.IOException {
        for (String cls : new String[] {"warrior", "assassin", "archer", "bastion", "mage"}) {
            String json = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/data/kingdom_core/kingdom_classes/" + cls + ".json"));
            ClassDefinition def = ClassDefinition.fromJson(cls, JsonParser.parseString(json).getAsJsonObject());
            org.junit.jupiter.api.Assertions.assertFalse(def.starterKit().isEmpty(), cls + " has no starter kit");
            def.starterKit().forEach((id, n) -> org.junit.jupiter.api.Assertions.assertTrue(id.contains(":") && n > 0, cls + ": " + id));
        }
    }
}
