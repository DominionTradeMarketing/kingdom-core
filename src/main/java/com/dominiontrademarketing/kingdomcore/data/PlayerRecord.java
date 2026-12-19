package com.dominiontrademarketing.kingdomcore.data;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/** Everything Kingdom Core remembers about one player. Stored in {@link KingdomData}. */
public final class PlayerRecord {
    public String classId = "";
    public long coins = 0;
    /** Coins in the town bank: safe on death, earn interest. */
    public long bank = 0;
    /** Last day (contracts day number) bank interest was paid for; -1 before the first bank visit. */
    public long bankDay = -1;
    /** Pocket money picked at the Banker: carried coins above it go to the bank in town; -1 = the default. */
    public long pocket = -1;
    /** Skills bought, per class id. Kept when switching class. */
    public final Map<String, Set<String>> skills = new LinkedHashMap<>();
    /** Active skill in each key slot (Z, X, C, V), per class id. Empty string = nothing. */
    public final Map<String, String[]> slots = new LinkedHashMap<>();
    public final Set<String> bossClears = new LinkedHashSet<>();
    public final Set<String> companions = new LinkedHashSet<>();
    public String activeCompanion = "";
    /** True while the active companion should be out with the player. */
    public boolean companionOut = false;
    /** Game time when a knocked-out companion can be called again. */
    public long companionReadyAt = 0;
    /** Companion training level per companion id (missing = level 1). */
    public final Map<String, Integer> companionLevels = new LinkedHashMap<>();
    /** The name the player gave a companion, per companion id (missing = its own name, like "Cleric"). */
    public final Map<String, String> companionNames = new LinkedHashMap<>();
    /** The look the player picked for a companion, per companion id (missing = its starting look). */
    public final Map<String, String> companionLooks = new LinkedHashMap<>();
    /** Companion being trained at a clan Barracks or Training Grounds, or empty. */
    public String training = "";
    /** Real time (ms) the training ends. */
    public long trainingDoneAt = 0;
    /** Day (contracts clock) of the player's last Barracks drill, -1 = never. One drill a day gives XP (fix #15). */
    public long drillDay = -1;
    /** Active quests: quest id to per-objective counts. */
    public final Map<String, int[]> activeQuests = new LinkedHashMap<>();
    public final Set<String> completedQuests = new LinkedHashSet<>();
    /** Classes whose starter kit this player already got, so switching back doesn't hand out another. */
    public final Set<String> starterKits = new LinkedHashSet<>();
    /** Repeatable quest id to the game tick it can be taken again. */
    public final Map<String, Long> questReadyAt = new LinkedHashMap<>();
    /** True once the welcome guide has been shown. */
    public boolean guideSeen = false;
    /** Step of the "Getting started" path (quest/StarterPath); StarterSteps.STEPS.size() once finished or skipped. */
    public int starterStep = 0;
    /** Monsters hunted while on the path's hunt step. */
    public int starterKills = 0;
    /** True once the town's map waypoints were sent to this player. */
    public boolean mapShared = false;
    /** "", "werewolf" or "vampire" (curse/Curses). */
    public String curse = "";
    /** Fast travel points this player has unlocked by walking to them, like "gate:naga" (travel/FastTravel). */
    public final Set<String> travelSpots = new LinkedHashSet<>();
    /** Wild sites marked on the map from a watchtower survey, "siteId|x|y|z" (wild/Watchtowers). */
    public final Set<String> sitesRevealed = new LinkedHashSet<>();
    /** Where to send the player back to after a dungeon. Kept until they are home, so a disconnect or restart still returns them. */
    @Nullable
    public ReturnPoint returnPoint;
    /** Where /home goes; set with /sethome. */
    public ReturnPoint home;
    /** Loot pouch (qol/Pouch): item id to how many are stored. Plain items only, so an id says everything. */
    public final Map<String, Long> pouch = new LinkedHashMap<>();
    /** Pouch-able items go straight into the pouch when picked up. */
    public boolean pouchAuto = true;
    /** Junk blocks (tag kingdom_core:pouch_junk: cobblestone, dirt, gravel, seeds...) are auto-collected too. */
    public boolean pouchJunk = true;
    /** Loose items nearby drift to the player (qol/Magnet). */
    public boolean magnet = true;
    /** Optional world events (qol/WorldEvents). Off until the player turns them on (person 2026-12-17: must be optional). */
    public boolean worldEvents = false;
    /** Titles and collections (qol/Titles): items collected per collection, titles earned, the one worn ("" for none). */
    public final Map<String, Long> collected = new LinkedHashMap<>();
    public final Set<String> titles = new LinkedHashSet<>();
    public String title = "";
    /** Wardrobe (look/Wardrobe): costumes bought or earned, the one worn ("" = show the armor), hidden armor slots (bit per look/Costumes.SLOTS). */
    public final Set<String> costumes = new LinkedHashSet<>();
    public String costume = "";
    public int hiddenArmor = 0;
    /** World events won and Daily Chests earned, for titles. */
    public int eventsWon = 0;
    /** Wild sites found and looted, and the journal pages found (ids in kingdom_settings/wild.json). */
    public int sitesFound = 0;
    /** Wild sites this player found, for their map: "siteId|x|y|z" (overworld). */
    public final Set<String> sitesMapped = new LinkedHashSet<>();
    public int sitesLooted = 0;
    /** Mining (mining/MiningPerks): ores mined with a pickaxe (not silk touch), the best mining rank paid out, geodes cracked. */
    public long oresMined = 0;
    public int miningRank = 0;
    public int geodesCracked = 0;
    public final Set<String> lore = new LinkedHashSet<>();
    public int chestsEarned = 0;
    /** Daily contracts (qol/Contracts): the day the progress below is for, progress per contract, which were paid, and the chest. */
    public long contractDay = -1;
    public int[] contractProgress = new int[0];
    public int contractPaid = 0;
    public boolean contractChest = false;
    /** Silver Edge bought at the Blacksmith (enemy/SilverBane), and whether the "silver burns them" hint was shown. */
    public boolean silverEdge = false;
    public boolean silverHinted = false;
    /** Player level (1 and up) and XP toward the next level. */
    public int level = 1;
    public long xp = 0;
    /** Biomes this player has found (each pays XP once). */
    public final Set<String> biomes = new LinkedHashSet<>();
    /** Level powers the player switched off: "aura", "heroic_leap". */
    public final Set<String> powersOff = new LinkedHashSet<>();
    /** Spin-off classes this player has unlocked (skills/SpinOffs). Kept forever. */
    public final Set<String> classUnlocks = new LinkedHashSet<>();
    /** Spin-off trial progress: enemies finished with the parent class's skills, per spin-off id. */
    public final Map<String, Integer> trialKills = new LinkedHashMap<>();
    /** Rare world bosses this player slew or helped slay, as entity ids (for spin-off unlocks). */
    public final Set<String> rareKills = new LinkedHashSet<>();

    public record ReturnPoint(String dimension, double x, double y, double z, float yaw, float pitch) {
        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("dim", dimension);
            t.putDouble("x", x);
            t.putDouble("y", y);
            t.putDouble("z", z);
            t.putFloat("yaw", yaw);
            t.putFloat("pitch", pitch);
            return t;
        }

        static ReturnPoint load(CompoundTag t) {
            return new ReturnPoint(t.getString("dim"), t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getFloat("yaw"), t.getFloat("pitch"));
        }
    }

    public Set<String> skillsFor(String classId) {
        return skills.computeIfAbsent(classId, k -> new LinkedHashSet<>());
    }

    /** A companion's training level, 1 if never trained. */
    public int companionLevel(String id) {
        return Math.max(1, companionLevels.getOrDefault(id, 1));
    }

    public String[] slotsFor(String classId) {
        return slots.computeIfAbsent(classId, k -> new String[] {"", "", "", ""});
    }

    /** True if the player's current class has this skill bought. */
    public boolean has(String classId, String skillId) {
        if (classId.equals(this.classId)) return skills.getOrDefault(classId, Set.of()).contains(skillId);
        // a spin-off runs the skills it keeps from its parent: "warrior:toughness" counts for a Werewolf who owns it
        var current = Definitions.classes().get(this.classId);
        if (current == null || !current.spinOff()) return false;
        var skill = current.skill(skillId);
        return skill != null && classId.equals(skill.from()) && skills.getOrDefault(this.classId, Set.of()).contains(skillId);
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("class", classId);
        t.putLong("coins", coins);
        t.putLong("bank", bank);
        t.putLong("bankDay", bankDay);
        t.putLong("pocket", pocket);
        CompoundTag sk = new CompoundTag();
        skills.forEach((cls, set) -> sk.put(cls, strings(set)));
        t.put("skills", sk);
        CompoundTag sl = new CompoundTag();
        slots.forEach((cls, arr) -> {
            ListTag list = new ListTag();
            for (String v : arr) list.add(StringTag.valueOf(v == null ? "" : v));
            sl.put(cls, list);
        });
        t.put("slots", sl);
        t.put("clears", strings(bossClears));
        t.put("companions", strings(companions));
        t.putString("activeCompanion", activeCompanion);
        t.putBoolean("companionOut", companionOut);
        t.putLong("companionReadyAt", companionReadyAt);
        CompoundTag cl = new CompoundTag();
        companionLevels.forEach(cl::putInt);
        t.put("companionLevels", cl);
        CompoundTag cn = new CompoundTag();
        companionNames.forEach(cn::putString);
        t.put("companionNames", cn);
        CompoundTag clk = new CompoundTag();
        companionLooks.forEach(clk::putString);
        t.put("companionLooks", clk);
        t.putString("training", training);
        t.putLong("trainingDoneAt", trainingDoneAt);
        CompoundTag quests = new CompoundTag();
        activeQuests.forEach((id, counts) -> quests.putIntArray(id, counts));
        t.put("activeQuests", quests);
        t.put("completedQuests", strings(completedQuests));
        t.put("starterKits", strings(starterKits));
        if (returnPoint != null) t.put("return", returnPoint.save());
        if (home != null) t.put("home", home.save());
        t.putBoolean("guideSeen", guideSeen);
        t.putInt("starterStep", starterStep);
        t.putInt("starterKills", starterKills);
        t.putBoolean("mapShared", mapShared);
        t.putString("curse", curse);
        t.put("travelSpots", strings(travelSpots));
        t.put("sitesRevealed", strings(sitesRevealed));
        CompoundTag ready = new CompoundTag();
        questReadyAt.forEach(ready::putLong);
        t.put("questReadyAt", ready);
        CompoundTag pouchTag = new CompoundTag();
        pouch.forEach(pouchTag::putLong);
        t.put("pouch", pouchTag);
        t.putBoolean("pouchOff", !pouchAuto);
        t.putBoolean("pouchJunkOff", !pouchJunk);
        t.putBoolean("magnetOff", !magnet);
        t.putBoolean("worldEvents", worldEvents);
        CompoundTag collectedTag = new CompoundTag();
        collected.forEach(collectedTag::putLong);
        t.put("collected", collectedTag);
        t.put("titles", strings(titles));
        t.putString("title", title);
        t.put("costumes", strings(costumes));
        t.putString("costume", costume);
        t.putInt("hiddenArmor", hiddenArmor);
        t.putInt("eventsWon", eventsWon);
        t.putInt("sitesFound", sitesFound);
        t.put("sitesMapped", strings(sitesMapped));
        t.putInt("sitesLooted", sitesLooted);
        t.putLong("oresMined", oresMined);
        t.putInt("miningRank", miningRank);
        t.putInt("geodesCracked", geodesCracked);
        t.put("lore", strings(lore));
        t.putInt("chestsEarned", chestsEarned);
        t.putLong("contractDay", contractDay);
        t.putLong("drillDay", drillDay);
        t.putIntArray("contractProgress", contractProgress);
        t.putInt("contractPaid", contractPaid);
        t.putBoolean("contractChest", contractChest);
        t.putBoolean("silverEdge", silverEdge);
        t.putBoolean("silverHinted", silverHinted);
        t.putInt("level", level);
        t.putLong("xp", xp);
        t.put("biomes", strings(biomes));
        t.put("powersOff", strings(powersOff));
        t.put("classUnlocks", strings(classUnlocks));
        t.put("rareKills", strings(rareKills));
        CompoundTag trials = new CompoundTag();
        trialKills.forEach(trials::putInt);
        t.put("trialKills", trials);
        return t;
    }

    static PlayerRecord load(CompoundTag t) {
        PlayerRecord r = new PlayerRecord();
        r.classId = t.getString("class");
        r.coins = t.getLong("coins");
        r.bank = Math.max(0, t.getLong("bank"));
        r.bankDay = t.contains("bankDay") ? t.getLong("bankDay") : -1;
        r.pocket = t.contains("pocket") ? t.getLong("pocket") : -1;
        CompoundTag sk = t.getCompound("skills");
        for (String cls : sk.getAllKeys()) readStrings(sk.getList(cls, Tag.TAG_STRING), r.skillsFor(cls));
        CompoundTag sl = t.getCompound("slots");
        for (String cls : sl.getAllKeys()) {
            ListTag list = sl.getList(cls, Tag.TAG_STRING);
            String[] arr = r.slotsFor(cls);
            for (int i = 0; i < arr.length && i < list.size(); i++) arr[i] = list.getString(i);
        }
        readStrings(t.getList("clears", Tag.TAG_STRING), r.bossClears);
        readStrings(t.getList("companions", Tag.TAG_STRING), r.companions);
        r.activeCompanion = t.getString("activeCompanion");
        r.companionOut = t.getBoolean("companionOut");
        r.companionReadyAt = t.getLong("companionReadyAt");
        CompoundTag cl = t.getCompound("companionLevels");
        for (String id : cl.getAllKeys()) r.companionLevels.put(id, cl.getInt(id));
        CompoundTag cn = t.getCompound("companionNames");
        for (String id : cn.getAllKeys()) r.companionNames.put(id, cn.getString(id));
        CompoundTag clk = t.getCompound("companionLooks");
        for (String id : clk.getAllKeys()) r.companionLooks.put(id, clk.getString(id));
        r.training = t.getString("training");
        r.trainingDoneAt = t.getLong("trainingDoneAt");
        CompoundTag quests = t.getCompound("activeQuests");
        for (String id : quests.getAllKeys()) r.activeQuests.put(id, quests.getIntArray(id));
        readStrings(t.getList("completedQuests", Tag.TAG_STRING), r.completedQuests);
        readStrings(t.getList("starterKits", Tag.TAG_STRING), r.starterKits);
        if (t.contains("return", Tag.TAG_COMPOUND)) r.returnPoint = ReturnPoint.load(t.getCompound("return"));
        if (t.contains("home", Tag.TAG_COMPOUND)) r.home = ReturnPoint.load(t.getCompound("home"));
        r.guideSeen = t.getBoolean("guideSeen");
        r.starterStep = t.getInt("starterStep");
        r.starterKills = t.getInt("starterKills");
        r.mapShared = t.getBoolean("mapShared");
        r.curse = t.getString("curse");
        readStrings(t.getList("travelSpots", Tag.TAG_STRING), r.travelSpots);
        readStrings(t.getList("sitesRevealed", Tag.TAG_STRING), r.sitesRevealed);
        CompoundTag ready = t.getCompound("questReadyAt");
        for (String id : ready.getAllKeys()) r.questReadyAt.put(id, ready.getLong(id));
        CompoundTag pouchTag = t.getCompound("pouch");
        for (String id : pouchTag.getAllKeys()) {
            long n = pouchTag.getLong(id);
            if (n > 0) r.pouch.put(id, n);
        }
        r.pouchAuto = !t.getBoolean("pouchOff");
        r.pouchJunk = !t.getBoolean("pouchJunkOff");
        r.magnet = !t.getBoolean("magnetOff");
        r.worldEvents = t.getBoolean("worldEvents");
        CompoundTag collectedTag = t.getCompound("collected");
        for (String id : collectedTag.getAllKeys()) r.collected.put(id, collectedTag.getLong(id));
        readStrings(t.getList("titles", Tag.TAG_STRING), r.titles);
        r.title = t.getString("title");
        readStrings(t.getList("costumes", Tag.TAG_STRING), r.costumes);
        r.costume = t.getString("costume");
        r.hiddenArmor = t.getInt("hiddenArmor");
        r.eventsWon = t.getInt("eventsWon");
        r.sitesFound = t.getInt("sitesFound");
        readStrings(t.getList("sitesMapped", Tag.TAG_STRING), r.sitesMapped);
        r.sitesLooted = t.getInt("sitesLooted");
        r.oresMined = t.getLong("oresMined");
        r.miningRank = t.getInt("miningRank");
        r.geodesCracked = t.getInt("geodesCracked");
        readStrings(t.getList("lore", Tag.TAG_STRING), r.lore);
        r.chestsEarned = t.getInt("chestsEarned");
        r.contractDay = t.contains("contractDay") ? t.getLong("contractDay") : -1;
        r.drillDay = t.contains("drillDay") ? t.getLong("drillDay") : -1;
        r.contractProgress = t.getIntArray("contractProgress");
        r.contractPaid = t.getInt("contractPaid");
        r.contractChest = t.getBoolean("contractChest");
        r.silverEdge = t.getBoolean("silverEdge");
        r.silverHinted = t.getBoolean("silverHinted");
        r.level = Math.max(1, t.getInt("level"));
        r.xp = Math.max(0, t.getLong("xp"));
        readStrings(t.getList("biomes", Tag.TAG_STRING), r.biomes);
        readStrings(t.getList("powersOff", Tag.TAG_STRING), r.powersOff);
        readStrings(t.getList("classUnlocks", Tag.TAG_STRING), r.classUnlocks);
        readStrings(t.getList("rareKills", Tag.TAG_STRING), r.rareKills);
        CompoundTag trials = t.getCompound("trialKills");
        for (String k : trials.getAllKeys()) r.trialKills.put(k, trials.getInt(k));
        return r;
    }

    private static ListTag strings(Set<String> values) {
        ListTag list = new ListTag();
        for (String v : values) list.add(StringTag.valueOf(v));
        return list;
    }

    private static void readStrings(ListTag list, Set<String> into) {
        for (int i = 0; i < list.size(); i++) into.add(list.getString(i));
    }
}
