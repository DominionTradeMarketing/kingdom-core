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

    @Test
    void spinOffKeepsParentSkillsFromTheParentFile() throws java.io.IOException {
        java.util.Map<String, String> parents = new java.util.LinkedHashMap<>();
        parents.put("werewolf", "warrior");
        parents.put("berserker", "warrior");
        parents.put("vampire", "assassin");
        parents.put("hexblade", "assassin");
        parents.put("witch", "mage");
        parents.put("necromancer", "mage");
        parents.put("beastmaster", "archer");
        parents.put("spirit_hunter", "archer");
        parents.put("paladin", "bastion");
        parents.put("grave_knight", "bastion");
        java.util.Map<String, ClassDefinition> all = new java.util.LinkedHashMap<>();
        for (String cls : new String[] {"warrior", "assassin", "mage", "werewolf", "berserker", "vampire", "hexblade", "witch", "necromancer", "archer", "beastmaster", "spirit_hunter", "bastion", "paladin", "grave_knight"}) {
            String json = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/data/kingdom_core/kingdom_classes/" + cls + ".json"));
            all.put(cls, ClassDefinition.fromJson(cls, JsonParser.parseString(json).getAsJsonObject()));
        }
        java.util.List<String> errors = new java.util.ArrayList<>();
        var resolved = ClassDefinition.resolve(all, errors::add);
        assertTrue(errors.isEmpty(), errors.toString());
        java.util.Set<Integer> orders = new java.util.HashSet<>();
        for (var entry : parents.entrySet()) {
            String id = entry.getKey();
            String parentId = entry.getValue();
            ClassDefinition parent = resolved.get(parentId);
            ClassDefinition c = resolved.get(id);
            assertTrue(c.spinOff());
            assertEquals(parentId, c.family());
            assertTrue(orders.add(c.order()), id + " shares its order with another spin-off");
            assertEquals(11, c.skills().size(), id);
            assertFalse(c.traitName().isEmpty(), id + " trait");
            assertFalse(c.unlock().hint().isEmpty(), id + " hint");
            long kept = c.skills().stream().filter(s -> !s.from().isEmpty()).count();
            assertEquals(6, kept, id + " keeps 6 " + parentId + " skills");
            for (ClassDefinition.Skill s : c.skills()) {
                if (s.from().isEmpty()) {
                    assertEquals(id + ":" + s.id(), s.key(id));
                    assertNull(parent.skill(s.id()), id + ":" + s.id() + " clashes with a " + parentId + " skill id");
                } else {
                    ClassDefinition.Skill w = parent.skill(s.id());
                    assertEquals(w.name(), s.name());
                    assertEquals(w.tier(), s.tier());
                    assertEquals(w.active(), s.active());
                    assertEquals(parentId + ":" + s.id(), s.key(id));
                }
            }
            // every tier has a skill, and tier 1 can be opened
            for (int t = 1; t <= ClassDefinition.MAX_TIER; t++) {
                int tier = t;
                assertTrue(c.skills().stream().anyMatch(s -> s.tier() == tier), id + " tier " + t);
            }
            // a key can't be left without an active to put on it
            assertTrue(c.skills().stream().filter(ClassDefinition.Skill::active).count() >= 4, id + " has fewer than 4 actives");
        }
        assertEquals(15, resolved.get("berserker").unlock().level());
        assertEquals(15, resolved.get("hexblade").unlock().level());
        assertEquals("werewolf", resolved.get("werewolf").unlock().curse());
        assertEquals("vampire", resolved.get("vampire").unlock().curse());
    }

    @Test
    void spinOffMustNameAParentSkill() {
        var parent = warrior();
        var bad = ClassDefinition.fromJson("odd", JsonParser.parseString("""
                {"name": "Odd", "parent": "warrior", "skills": [{"id": "fly", "from": "warrior"}]}""").getAsJsonObject());
        assertThrows(IllegalArgumentException.class, () -> bad.withParent(parent));
        assertThrows(IllegalArgumentException.class, () -> ClassDefinition.fromJson("odd2", JsonParser.parseString("""
                {"name": "Odd", "parent": "warrior", "skills": [{"id": "charge", "from": "mage"}]}""").getAsJsonObject()));
    }

    @Test
    void familySwitchIsFree() {
        EconomySettings eco = EconomySettings.DEFAULTS;
        assertEquals(0, eco.classCost("", "warrior", false));
        assertEquals(0, eco.classCost("warrior", "werewolf", true));
        assertEquals(100, eco.classCost("mage", "werewolf", false));
    }

    @Test
    void cooldownsShorten() {
        Cooldowns c = new Cooldowns();
        c.tryUse("a", 0, 100);
        c.tryUse("b", 0, 30);
        c.shorten(40, 10);
        assertEquals(50, c.remaining("a", 10));
        assertEquals(0, c.remaining("b", 10));
    }
}
