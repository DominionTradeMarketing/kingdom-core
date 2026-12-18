package com.dominiontrademarketing.kingdomcore.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;


import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * A class and its skill tree, loaded from data/kingdom_core/kingdom_classes/<id>.json.
 */
/** {@code icon} is an item id shown in menus, like "minecraft:bow". */
/** {@code starterKit} maps item ids to counts, handed out the first time a player takes the class. */
public record ClassDefinition(String id, String name, String role, String icon, int order, List<Skill> skills,
                              java.util.Map<String, Integer> starterKit, String parent, Unlock unlock, String traitName, String traitDescription) {

    /**
     * Spin-off classes (person 2026-12-17/18): a class with a {@code parent} keeps the parent's core skills (marked
     * {@code "from": "<parent>"} in its skill list, sharing their code and what the player bought) and adds its own.
     * It uses the parent's gear and starter weapon, is picked at the Class Master once unlocked, and its own
     * {@code trait} is always on. Base classes have parent "" and need no unlock.
     */
    public boolean spinOff() {
        return !parent.isEmpty();
    }

    /** The base class this one belongs to: the parent for a spin-off, itself otherwise. Gear and kits go by this. */
    public String family() {
        return parent.isEmpty() ? id : parent;
    }

    /**
     * What unlocks a spin-off. Every part that is set must be met: {@code level} (player level), {@code curse}
     * (carry it when the rest is done), {@code boss} (an entity id the player has slain or helped slay), and a
     * {@code trialKills} trial (enemies finished with the parent class's skills, counted once the level is reached).
     * {@code hint} is shown at the Class Master while it is locked.
     */
    public record Unlock(int level, String curse, String boss, String bossName, int trialKills, String trialText, String hint) {
        public static final Unlock NONE = new Unlock(0, "", "", "", 0, "", "");
    }

    /**
     * One skill. Actives go in a key slot and have a cooldown; passives are always on once bought.
     * Cooldown is in seconds and only matters for actives.
     */
    public record Skill(String id, String name, int tier, boolean active, int cooldownSeconds, String description, String icon, String from) {
        public Skill(String id, String name, int tier, boolean active, int cooldownSeconds, String description, String icon) {
            this(id, name, tier, active, cooldownSeconds, description, icon, "");
        }

        /** The class whose code runs this skill: {@code from} for a skill a spin-off keeps from its parent. */
        public String codeClass(String classId) {
            return from.isEmpty() ? classId : from;
        }

        /** Registry key used by the code that runs the skill, such as "warrior:charge". */
        public String key(String classId) {
            return codeClass(classId) + ":" + id;
        }
    }

    public static final int MAX_TIER = 4;


    /**
     * Fills in the skills a spin-off keeps from {@code p} (its parent): name, type, cooldown, text and icon come from
     * the parent so the two never drift apart; the tier is the parent's unless the spin-off file sets one.
     */
    public ClassDefinition withParent(ClassDefinition p) {
        if (!p.id().equals(parent)) throw new IllegalArgumentException("Class " + id + ": parent is " + parent + ", not " + p.id());
        if (p.spinOff()) throw new IllegalArgumentException("Class " + id + ": parent " + p.id() + " is itself a spin-off");
        List<Skill> out = new ArrayList<>();
        for (Skill s : skills) {
            if (s.from().isEmpty()) {
                out.add(s);
                continue;
            }
            Skill ps = p.skill(s.id());
            if (ps == null) throw new IllegalArgumentException("Class " + id + ": " + p.id() + " has no skill " + s.id());
            out.add(new Skill(s.id(), ps.name(), s.tier() > 0 ? s.tier() : ps.tier(), ps.active(), ps.cooldownSeconds(),
                    ps.description(), ps.icon(), s.from()));
        }
        return new ClassDefinition(id, name, role, icon, order, List.copyOf(out), starterKit, parent, unlock, traitName, traitDescription);
    }

    /** Resolves every spin-off against its parent; spin-offs whose parent is missing are dropped with an error. */
    public static java.util.Map<String, ClassDefinition> resolve(java.util.Map<String, ClassDefinition> all, java.util.function.Consumer<String> error) {
        java.util.Map<String, ClassDefinition> out = new java.util.LinkedHashMap<>();
        for (ClassDefinition c : all.values()) {
            if (!c.spinOff()) {
                out.put(c.id(), c);
                continue;
            }
            ClassDefinition p = all.get(c.parent());
            try {
                if (p == null) throw new IllegalArgumentException("Class " + c.id() + ": no parent class " + c.parent());
                out.put(c.id(), c.withParent(p));
            } catch (IllegalArgumentException e) {
                error.accept(e.getMessage());
            }
        }
        return out;
    }

    public Skill skill(String skillId) {
        for (Skill s : skills) if (s.id().equals(skillId)) return s;
        return null;
    }

    public static ClassDefinition fromJson(String id, JsonObject json) {
        List<Skill> skills = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray("skills")) {
            JsonObject o = e.getAsJsonObject();
            String type = QuestDefinition.string(o, "type", "active").toLowerCase(Locale.ROOT);
            boolean kept = o.has("from");
            // a kept parent skill only names its id (and maybe a new tier); the rest is copied in withParent
            int tier = o.has("tier") ? o.get("tier").getAsInt() : kept ? 0 : -1;
            if (!kept && (tier < 1 || tier > MAX_TIER) || kept && tier != 0 && (tier < 1 || tier > MAX_TIER)) {
                throw new IllegalArgumentException("Class " + id + ": tier must be 1 to " + MAX_TIER);
            }
            boolean active = type.equals("active");
            if (!active && !type.equals("passive")) throw new IllegalArgumentException("Class " + id + ": type must be active or passive");
            skills.add(new Skill(o.get("id").getAsString(), QuestDefinition.string(o, "name", o.get("id").getAsString()), tier, active,
                    o.has("cooldown") ? o.get("cooldown").getAsInt() : 0, QuestDefinition.string(o, "description", ""),
                    QuestDefinition.string(o, "icon", "minecraft:book"), QuestDefinition.string(o, "from", "")));
        }
        String parent = QuestDefinition.string(json, "parent", "");
        for (Skill s : skills) {
            if (!s.from().isEmpty() && !s.from().equals(parent)) {
                throw new IllegalArgumentException("Class " + id + ": skill " + s.id() + " can only come from the parent class");
            }
        }
        JsonObject trait = json.has("trait") ? json.getAsJsonObject("trait") : new JsonObject();
        return new ClassDefinition(id, QuestDefinition.string(json, "name", id), QuestDefinition.string(json, "role", ""),
                QuestDefinition.string(json, "icon", "minecraft:book"),
                json.has("order") ? json.get("order").getAsInt() : 99, List.copyOf(skills), starterKit(json),
                parent, unlock(json), QuestDefinition.string(trait, "name", ""), QuestDefinition.string(trait, "description", ""));
    }

    private static Unlock unlock(JsonObject json) {
        if (!json.has("unlock")) return Unlock.NONE;
        JsonObject u = json.getAsJsonObject("unlock");
        JsonObject trial = u.has("trial") ? u.getAsJsonObject("trial") : new JsonObject();
        return new Unlock(u.has("level") ? Math.max(0, u.get("level").getAsInt()) : 0, QuestDefinition.string(u, "curse", ""),
                QuestDefinition.string(u, "boss", ""), QuestDefinition.string(u, "boss_name", ""),
                trial.has("kills") ? Math.max(0, trial.get("kills").getAsInt()) : 0, QuestDefinition.string(trial, "text", ""),
                QuestDefinition.string(u, "hint", ""));
    }

    private static java.util.Map<String, Integer> starterKit(JsonObject json) {
        java.util.Map<String, Integer> kit = new java.util.LinkedHashMap<>();
        if (json.has("starter_kit")) {
            for (var e : json.getAsJsonObject("starter_kit").entrySet()) kit.put(e.getKey(), Math.max(1, e.getValue().getAsInt()));
        }
        return java.util.Collections.unmodifiableMap(kit);
    }
}
