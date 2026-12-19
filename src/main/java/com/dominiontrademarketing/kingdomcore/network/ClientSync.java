package com.dominiontrademarketing.kingdomcore.network;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.npc.Waypoints;
import com.dominiontrademarketing.kingdomcore.party.PartyManager;
import com.dominiontrademarketing.kingdomcore.quest.QuestManager;
import com.dominiontrademarketing.kingdomcore.rules.ClassDefinition;
import com.dominiontrademarketing.kingdomcore.rules.Cooldowns;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;
import com.dominiontrademarketing.kingdomcore.rules.EconomySettings;
import com.dominiontrademarketing.kingdomcore.rules.Progression;
import com.dominiontrademarketing.kingdomcore.rules.QuestDefinition;
import com.dominiontrademarketing.kingdomcore.rules.SkillTree;
import com.dominiontrademarketing.kingdomcore.skills.Skills;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Keeps each player's HUD and screens up to date. Twice a second it builds the player's state as JSON
 * and sends it only if something changed. Also opens screens on the client.
 */
public final class ClientSync {
    private static final Map<UUID, String> LAST_SENT = new HashMap<>();
    private static final Set<UUID> GUIDE_SHOWN = new HashSet<>();

    private ClientSync() {}

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 10 != 0) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sync(player, false);
            PlayerRecord r = KingdomData.get(server).player(player.getUUID());
            if (!r.guideSeen && player.tickCount > 60 && GUIDE_SHOWN.add(player.getUUID())) {
                r.guideSeen = true;
                KingdomData.get(server).setDirty();
                openGuide(player);
            }
        }
    }

    public static void sync(ServerPlayer player, boolean force) {
        String json = state(player).toString();
        if (!force && json.equals(LAST_SENT.get(player.getUUID()))) return;
        LAST_SENT.put(player.getUUID(), json);
        KingdomPayloads.send(player, new KingdomPayloads.Sync(json));
    }

    /** The HUD sync JSON for a player, as sent to their client (the boot check measures it). */
    public static String json(ServerPlayer player) {
        return state(player).toString();
    }

    public static void forget(UUID player) {
        LAST_SENT.remove(player);
        GUIDE_SHOWN.remove(player);
    }

    // ------------------------------------------------------------ screens

    /** Opens the skill tree. {@code atMaster} is true when opened by talking to the Class Master, so buying is allowed. */
    public static void openSkills(ServerPlayer player, boolean atMaster) {
        sync(player, true);
        JsonObject o = new JsonObject();
        o.addProperty("master", atMaster && NpcManager.isNear(player, NpcManager.Role.CLASS_MASTER));
        KingdomPayloads.send(player, new KingdomPayloads.OpenScreen("skills", o.toString()));
    }

    /** Opens a client screen by name with its data (ClientState.create knows the names). */
    public static void openScreen(ServerPlayer player, String screen, JsonObject data) {
        sync(player, true);
        KingdomPayloads.send(player, new KingdomPayloads.OpenScreen(screen, data.toString()));
    }

    public static void openDialog(ServerPlayer player, Dialog dialog) {
        sync(player, true);
        KingdomPayloads.send(player, new KingdomPayloads.OpenScreen("dialog", dialog.json.toString()));
    }

    /** The painted raid banner across the top of the player's screen: victory or defeat, a title and one line. */
    public static void raidBanner(ServerPlayer player, boolean won, String title, String line) {
        JsonObject o = new JsonObject();
        o.addProperty("won", won);
        o.addProperty("title", title);
        o.addProperty("line", line);
        KingdomPayloads.send(player, new KingdomPayloads.OpenScreen("raid_banner", o.toString()));
    }

    public static void openGuide(ServerPlayer player) {
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        Dialog d = new Dialog("Welcome to the Kingdom", "minecraft:filled_map");
        d.tab("guide");
        d.subtitle("A traveler, newly arrived in " + com.dominiontrademarketing.kingdomcore.data.Definitions.wild().realm());
        boolean onPath = !com.dominiontrademarketing.kingdomcore.quest.StarterPath.finished(r);
        d.greet(onPath ? "Follow the gold box on the right. It shows your next step and pays coins."
                : "The box on the right always shows your next step, with an arrow.");
        d.chip("Menu: ` key", "good").chip("Mount: Alt+R", "info");
        java.util.List<com.dominiontrademarketing.kingdomcore.rules.StarterSteps.Step> steps = com.dominiontrademarketing.kingdomcore.rules.StarterSteps.STEPS;
        // A short checklist (done steps ticked, the current one marked, later ones grey), then the step to do now as
        // a row you can click, like the quest tracker of an MMO. Rewards are shown only for the step at hand.
        d.line(com.dominiontrademarketing.kingdomcore.data.Definitions.wild().realm()
                + "'s throne is empty. Make a name, beat the gate guardians, raise your own kingdom.");
        if (onPath) {
            d.line("");
            d.line("## Getting started  " + Math.min(r.starterStep, steps.size()) + "/" + steps.size());
            for (int i = 0; i < steps.size(); i++) {
                var st = steps.get(i);
                if (i < r.starterStep) d.line("§a\u2714 §7" + st.text());
                else if (i == r.starterStep) d.line("§e\u25B6 §f" + st.text());
                else d.line("§8" + (i + 1) + ". " + st.text());
            }
        }
        if (onPath) {
            var now = steps.get(r.starterStep);
            d.section("Do this now");
            d.action(stepIcon(now.kind()), now.text(), "Reward: "
                    + com.dominiontrademarketing.kingdomcore.rules.StarterSteps.reward(now, itemName(now.item())) + " · click for an arrow", stepCommand(now.kind()));
        }
        d.section("Good to know");
        d.action("minecraft:anvil", "Get stronger", "Blacksmith: gear for your class · Class Master: skills · bosses: parts for the best gear", "kingdom stronger");
        d.action("minecraft:writable_book", "Bounties", "Bounty Master in the market pays coins, again and again", "kingdom town track npc quest_board");
        d.action("minecraft:gold_ingot", "Bank your coins", "Dying drops a few carried coins · the Banker keeps them safe and pays interest", "kingdom town track npc banker");
        d.action("minecraft:iron_sword", "Fight smart", "Alt to dodge · sneak + full swing for a heavy hit", "kingdom combat");
        d.action("minecraft:totem_of_undying", "Team up", "Party members nearby share XP, coins and quest kills", "kingdom party");
        d.action("minecraft:written_book", "Wild sites and your journal", "Ruins, camps and shrines out in the wilds, each with your own loot", "kingdom journal");
        d.action("minecraft:dragon_head", "Bosses", "Walk into a boss gate. The Dungeon Scout knows where", "kingdom town track npc dungeon_scout");
        d.after("## Shortcuts");
        d.after("The menu (` key or the buttons by your inventory) has quests, skills, maps, travel, your journal and party.");
        d.after("");
        d.after("Go to someone: /quest /bounty /classmaster /blacksmith /market /alchemist /king /registrar /scout /stable");
        d.after("");
        d.after("Home: /sethome saves a spot, /home takes you back, /hub goes to town");
        if (onPath) {
            d.after("");
            d.after("§8Played before? /kingdom starter skip hides the steps.");
        }
        d.close("Let's go");
        openDialog(player, d);
    }

    private static String itemName(String id) {
        if (id.isEmpty()) return "";
        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(net.minecraft.resources.ResourceLocation.tryParse(id));
        return item.map(it -> it.getDescription().getString()).orElse(id);
    }

    private static String stepIcon(com.dominiontrademarketing.kingdomcore.rules.StarterSteps.Kind kind) {
        return switch (kind) {
            case CLASS -> "minecraft:iron_sword";
            case SKILL -> "minecraft:enchanted_book";
            case HUNT -> "minecraft:bow";
            case BOUNTY -> "minecraft:writable_book";
            case STORY -> "minecraft:honey_bottle";
            case SCOUT_GATE -> "minecraft:spyglass";
        };
    }

    /** Clicking the current step puts the HUD arrow on where it happens. */
    private static String stepCommand(com.dominiontrademarketing.kingdomcore.rules.StarterSteps.Kind kind) {
        return switch (kind) {
            case CLASS, SKILL -> "kingdom town track npc class_master";
            case HUNT -> "kingdom town track npc gate_guard";
            case BOUNTY -> "kingdom town track npc quest_board";
            case STORY -> "kingdom town track npc tavern";
            case SCOUT_GATE -> "kingdom town track gate " + com.dominiontrademarketing.kingdomcore.rules.StarterSteps.FIRST_BOSS;
        };
    }

    /** An NPC (or guide) screen: a title, lines of text and buttons that run /kingdom commands. */
    public static final class Dialog {
        final JsonObject json = new JsonObject();
        private final JsonArray lines = new JsonArray();
        private final JsonArray buttons = new JsonArray();

        public Dialog(String title, String icon) {
            json.addProperty("title", title);
            json.addProperty("icon", icon);
            json.add("lines", lines);
            json.add("buttons", buttons);
        }

        /** A painted portrait (a texture path like kingdom_core:textures/gui/kingdom/portrait/guard.png) instead of the item icon. */
        public Dialog portrait(String texture) {
            json.addProperty("portrait", texture);
            return this;
        }

        /**
         * A painted picture at the top of the text (a texture path), drawn at most {@code maxW} x {@code maxH} GUI pixels
         * and shrunk to fit the dialog. {@code texW} x {@code texH} is the texture file's size.
         */
        public Dialog picture(String texture, int texW, int texH) {
            JsonObject p = new JsonObject();
            p.addProperty("texture", texture);
            p.addProperty("w", texW);
            p.addProperty("h", texH);
            json.add("picture", p);
            return this;
        }

        /** A marked spot on the picture: {@code x}, {@code y} are 0..1 across and down it. Lit pins are gold, others grey. */
        public Dialog pin(double x, double y, String label, String hint, boolean lit) {
            JsonArray pins = json.has("pins") ? json.getAsJsonArray("pins") : new JsonArray();
            JsonObject p = new JsonObject();
            p.addProperty("x", x);
            p.addProperty("y", y);
            p.addProperty("label", label);
            p.addProperty("hint", hint);
            p.addProperty("lit", lit);
            pins.add(p);
            json.add("pins", pins);
            return this;
        }

        public Dialog line(String text) {
            lines.add(text);
            return this;
        }

        /** A button that runs {@code command} (without the slash) and then closes the screen. */
        public Dialog button(String label, String command, String hint) {
            JsonObject b = new JsonObject();
            b.addProperty("label", label);
            b.addProperty("command", command);
            b.addProperty("hint", hint);
            buttons.add(b);
            return this;
        }

        public Dialog close(String label) {
            json.addProperty("close", label);
            return this;
        }

        /** Shows the player's own character beside the dialog (the Wardrobe), when the window has room. */
        public Dialog preview() {
            json.addProperty("preview", true);
            return this;
        }

        /** Marks the dialog as a tab of the Kingdom menu ("party", "guide", "kingdom"), so it gets the menu's tab bar. */
        public Dialog tab(String tab) {
            json.addProperty("tab", tab);
            return this;
        }

        /** A short role line under the NPC's name, like "Repairs and gear". */
        public Dialog subtitle(String text) {
            json.addProperty("subtitle", text);
            return this;
        }

        /** What the NPC says: ONE short sentence, shown in quotes under the name. */
        public Dialog greet(String text) {
            json.addProperty("greeting", text.replaceAll("^\"|\"$", ""));
            return this;
        }

        /** A small status pill (tone: good, bad, warn, info), like "Party: none" or "Naga: beaten". */
        public Dialog chip(String text, String tone) {
            if (!json.has("chips")) json.add("chips", new JsonArray());
            JsonObject c = new JsonObject();
            c.addProperty("text", text);
            c.addProperty("tone", tone);
            json.getAsJsonArray("chips").add(c);
            return this;
        }

        /** A clickable row: item icon, label, a short detail (wraps onto up to 3 lines), and the command it runs. */
        public Dialog action(String icon, String label, String detail, String command) {
            JsonObject b = new JsonObject();
            b.addProperty("label", label);
            b.addProperty("command", command);
            b.addProperty("hint", detail);
            b.addProperty("icon", icon);
            buttons.add(b);
            return this;
        }

        /** A greyed out row that says why it can't be used yet, like "Beat the Naga first". */
        public Dialog locked(String icon, String label, String reason) {
            JsonObject b = new JsonObject();
            b.addProperty("label", label);
            b.addProperty("command", "");
            b.addProperty("hint", reason);
            b.addProperty("icon", icon);
            b.addProperty("locked", true);
            buttons.add(b);
            return this;
        }

        /** A row that only tells something (not clickable, not greyed out), like "Kill monsters: XP for every kill". */
        public Dialog info(String icon, String label, String detail) {
            JsonObject b = new JsonObject();
            b.addProperty("label", label);
            b.addProperty("command", "");
            b.addProperty("hint", detail);
            b.addProperty("icon", icon);
            b.addProperty("info", true);
            buttons.add(b);
            return this;
        }

        /** A short tag on the right of the last row, in place of its number or "Locked": "Lv 5", "\u2714", "Active". */
        public Dialog tag(String text) {
            if (!buttons.isEmpty()) buttons.get(buttons.size() - 1).getAsJsonObject().addProperty("tag", text);
            return this;
        }

        /** Small print under the rows (key tips, commands). "## Title" makes a heading, "" a paragraph gap. */
        public Dialog after(String text) {
            if (!json.has("after")) json.add("after", new JsonArray());
            json.getAsJsonArray("after").add(text);
            return this;
        }

        /** A heading between groups of rows, like "Boss gates". */
        public Dialog section(String text) {
            JsonObject b = new JsonObject();
            b.addProperty("section", text);
            buttons.add(b);
            return this;
        }

        /** The dialog as data ("buttons", "lines", ...), for a screen that lays the same rows out another way. */
        public JsonObject data() {
            return json;
        }

        public boolean hasButtons() {
            return !buttons.isEmpty();
        }
    }

    // ------------------------------------------------------------ state

    @Nullable
    private static net.minecraft.core.BlockPos townCacheOrigin;
    @Nullable
    private static JsonObject townCache;

    /** Where the main town is and its buildings, for the town map (P). Null before the town is placed. */
    @javax.annotation.Nullable
    private static JsonObject townJson(MinecraftServer server) {
        KingdomData data = KingdomData.get(server);
        if (data.townOrigin() == null) return null;
        // town.json is big: read it once per town placement, not every sync
        if (data.townOrigin().equals(townCacheOrigin) && townCache != null) return townCache;
        townCacheOrigin = data.townOrigin();
        townCache = null;
        var meta = com.dominiontrademarketing.kingdomcore.town.TownBuilder.loadMeta(server);
        if (meta == null) return null;
        JsonObject t = new JsonObject();
        t.addProperty("x", data.townOrigin().getX());
        t.addProperty("z", data.townOrigin().getZ());
        t.addProperty("y", data.townOrigin().getY());
        t.addProperty("w", meta.sizeX());
        t.addProperty("d", meta.sizeZ());
        JsonArray places = new JsonArray();
        for (var l : meta.labels()) {
            JsonObject p = new JsonObject();
            p.addProperty("name", l.name());
            p.addProperty("x", l.ground().getX());
            p.addProperty("y", l.ground().getY());
            p.addProperty("z", l.ground().getZ());
            places.add(p);
        }
        t.add("places", places);
        townCache = t;
        return t;
    }

    private static JsonObject state(ServerPlayer player) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord r = data.player(player.getUUID());
        EconomySettings eco = Definitions.economy();
        JsonObject o = new JsonObject();
        o.addProperty("coins", r.coins);
        o.addProperty("bank", r.bank);
        o.addProperty("level", r.level);
        o.addProperty("xp", r.xp);
        o.addProperty("xpNeed", Definitions.levels().need(r.level));
        o.addProperty("gearTier", com.dominiontrademarketing.kingdomcore.gear.GearTiers.allowed(player));
        JsonObject town = townJson(player.server);
        if (town != null) o.add("town", town);
        // named places for Xaero's minimap and world map (client/map)
        o.add("landmarks", com.dominiontrademarketing.kingdomcore.travel.Landmarks.forPlayer(player, town));
        o.addProperty("class", r.classId);
        o.addProperty("family", Definitions.family(r.classId));
        o.addProperty("inDungeon", DungeonManager.isInRun(player.getUUID()));

        JsonArray classes = new JsonArray();
        for (ClassDefinition def : Definitions.classes().values()) {
            JsonObject c = new JsonObject();
            c.addProperty("id", def.id());
            c.add("stats", com.dominiontrademarketing.kingdomcore.skills.ClassStatHooks.json(def.id()));
            c.addProperty("name", def.name());
            c.addProperty("role", def.role());
            c.addProperty("icon", def.icon());
            c.addProperty("switchCost", def.id().equals(r.classId) ? 0 : Skills.switchCost(r, def));
            if (def.spinOff()) {
                // spin-off classes: shown under their base class, locked with how to unlock them
                c.addProperty("parent", def.parent());
                boolean open = com.dominiontrademarketing.kingdomcore.skills.SpinOffs.unlocked(r, def);
                c.addProperty("unlocked", open);
                if (!open) {
                    c.addProperty("hint", def.unlock().hint());
                    JsonArray reqs = new JsonArray();
                    for (var q : com.dominiontrademarketing.kingdomcore.skills.SpinOffs.requirements(player, def)) {
                        JsonObject j = new JsonObject();
                        j.addProperty("text", q.text());
                        j.addProperty("done", q.done());
                        if (q.need() > 0) {
                            j.addProperty("have", q.have());
                            j.addProperty("need", q.need());
                        }
                        reqs.add(j);
                    }
                    c.add("reqs", reqs);
                }
            }
            if (!def.traitName().isEmpty()) {
                c.addProperty("trait", def.traitName());
                c.addProperty("traitText", def.traitDescription());
            }
            Set<String> owned = r.skillsFor(def.id());
            JsonArray tiers = new JsonArray();
            JsonArray tierWhy = new JsonArray();
            for (int t = 1; t <= ClassDefinition.MAX_TIER; t++) {
                boolean bySkills = SkillTree.tierOpen(def, owned, t, eco.skillsPerTier());
                boolean byLevel = r.level >= eco.tierLevel(t);
                tiers.add(bySkills && byLevel);
                tierWhy.add(!byLevel ? "Opens at Lv " + eco.tierLevel(t) + " (you're Lv " + r.level + ")."
                        : !bySkills ? "Learn " + eco.skillsPerTier() + " skills from each tier below first." : "");
            }
            c.add("tierOpen", tiers);
            c.add("tierWhy", tierWhy);
            JsonArray skills = new JsonArray();
            for (ClassDefinition.Skill s : def.skills()) {
                JsonObject k = new JsonObject();
                k.addProperty("id", s.id());
                k.addProperty("name", s.name());
                k.addProperty("tier", s.tier());
                k.addProperty("active", s.active());
                k.addProperty("cooldown", s.cooldownSeconds());
                k.addProperty("description", s.description());
                k.addProperty("icon", s.icon());
                if (!s.from().isEmpty()) k.addProperty("kept", true);
                boolean has = owned.contains(s.id());
                k.addProperty("owned", has);
                if (!has) k.addProperty("cost", SkillTree.cost(def, owned, s.id(), eco.tierCosts()));
                skills.add(k);
            }
            c.add("skills", skills);
            JsonArray slots = new JsonArray();
            for (String id : r.slotsFor(def.id())) slots.add(id == null ? "" : id);
            c.add("slots", slots);
            classes.add(c);
        }
        o.add("classes", classes);
        o.addProperty("skillsPerTier", eco.skillsPerTier());

        JsonObject cds = new JsonObject();
        Cooldowns cooldowns = Skills.cooldowns(player.getUUID());
        ClassDefinition current = Skills.classOf(player);
        if (cooldowns != null && current != null) {
            for (ClassDefinition.Skill s : current.skills()) {
                long ready = cooldowns.readyAt(s.id());
                if (ready <= 0) continue;
                JsonArray a = new JsonArray();
                a.add(ready);
                a.add(cooldowns.length(s.id()));
                cds.add(s.id(), a);
            }
        }
        o.add("cooldowns", cds);

        // Every quest with where the player stands on it, for the quest log (J) and the HUD tracker.
        JsonArray quests = new JsonArray();
        // Main story parts first (pinned on top of the quest log and the tracker), then everything else.
        java.util.List<QuestDefinition> ordered = new java.util.ArrayList<>();
        for (var chain : com.dominiontrademarketing.kingdomcore.quest.StoryChains.chains()) {
            for (String id : chain.quests()) {
                QuestDefinition q = Definitions.quests().get(id);
                if (q != null && !ordered.contains(q)) ordered.add(q);
            }
        }
        for (QuestDefinition q : Definitions.quests().values()) if (!ordered.contains(q)) ordered.add(q);
        for (QuestDefinition quest : ordered) {
            QuestDefinition.Status status = QuestManager.status(player, r, quest);
            // Discover quests show only once a tip started them
            if (com.dominiontrademarketing.kingdomcore.quest.QuestGuide.discover(quest)
                    && (status == QuestDefinition.Status.AVAILABLE || status == QuestDefinition.Status.LOCKED)) continue;
            int[] counts = r.activeQuests.get(quest.id());
            JsonObject q = new JsonObject();
            q.addProperty("id", quest.id());
            q.addProperty("name", quest.name());
            q.addProperty("status", status.name().toLowerCase(java.util.Locale.ROOT));
            q.addProperty("description", quest.description());
            q.addProperty("giver", giverTitle(quest));
            q.addProperty("repeatable", quest.repeatable());
            q.addProperty("field", QuestManager.fieldTurnIn(quest));
            q.addProperty("category", com.dominiontrademarketing.kingdomcore.quest.QuestGuide.category(quest));
            q.addProperty("area", com.dominiontrademarketing.kingdomcore.quest.QuestGuide.area(quest));
            var place = com.dominiontrademarketing.kingdomcore.quest.StoryChains.place(quest.id());
            if (place != null) {
                q.addProperty("story", place.chain().title());
                q.addProperty("part", place.part());
                q.addProperty("parts", place.chain().parts());
                // the whole chain, for the quest log: done, now (this one) or later
                JsonArray chain = new JsonArray();
                for (String id : place.chain().quests()) {
                    QuestDefinition part = Definitions.quests().get(id);
                    JsonObject c = new JsonObject();
                    c.addProperty("name", part != null ? part.name() : id);
                    c.addProperty("state", r.completedQuests.contains(id) ? "done" : id.equals(quest.id()) ? "now" : "later");
                    chain.add(c);
                }
                q.add("chain", chain);
            }
            q.addProperty("rewardCoins", quest.rewardCoins());
            if (!quest.rewardCompanion().isEmpty()) {
                var c = Definitions.companions().get(quest.rewardCompanion());
                q.addProperty("rewardCompanion", c != null ? c.name() : quest.rewardCompanion());
            }
            if (status == QuestDefinition.Status.COOLDOWN) q.addProperty("readyAt", r.questReadyAt.getOrDefault(quest.id(), 0L));
            if (status == QuestDefinition.Status.LOCKED) q.addProperty("locked", QuestManager.lockedReason(quest));
            boolean done = counts != null;
            JsonArray objs = new JsonArray();
            for (int i = 0; i < quest.objectives().size(); i++) {
                QuestDefinition.Objective ob = quest.objectives().get(i);
                int have = 0;
                if (counts != null) have = QuestManager.have(player, ob, i < counts.length ? counts[i] : 0);
                if (have < ob.count()) done = false;
                JsonObject j = new JsonObject();
                j.addProperty("text", ob.text());
                j.addProperty("have", have);
                j.addProperty("count", ob.count());
                objs.add(j);
            }
            q.add("objectives", objs);
            q.addProperty("ready", done);
            if (status == QuestDefinition.Status.ACTIVE) q.add("step", questStep(player, data, quest, counts));
            quests.add(q);
        }
        o.add("quests", quests);
        // The one quest the quest log highlights as "do this next" (play test: "idk what's important or not").
        var next = com.dominiontrademarketing.kingdomcore.quest.QuestGuide.next(player, r);
        if (next != null) {
            JsonObject n = new JsonObject();
            n.addProperty("id", next.id());
            n.addProperty("why", next.why());
            o.add("questNext", n);
        }
        o.add("goal", goal(player, r, data));
        // In a raid the tracker line follows the run: the rooms, the boss by name, the win, a fall.
        String raidGoal = DungeonManager.goalFor(player.getUUID());
        if (raidGoal != null && o.get("goal") instanceof JsonObject raidLine) raidLine.addProperty("text", raidGoal);
        // a second, quieter pointer into the wild: the nearest tower to survey or marked site to visit (wild/Watchtowers)
        JsonObject explore = DungeonManager.isInRun(player.getUUID()) ? null
                : com.dominiontrademarketing.kingdomcore.wild.Watchtowers.explorePointer(player, r);
        if (explore != null) o.add("explore", explore);
        JsonArray prey = new JsonArray();
        for (int id : com.dominiontrademarketing.kingdomcore.quest.QuestHunt.marked(player)) prey.add(id);
        o.add("prey", prey);
        o.add("contracts", com.dominiontrademarketing.kingdomcore.qol.Contracts.json(player));
        JsonArray partyHud = PartyManager.hud(player);
        JsonObject companionHud = com.dominiontrademarketing.kingdomcore.companion.CompanionManager.hud(player);
        if (companionHud != null) partyHud.add(companionHud);
        o.add("party", partyHud);
        com.dominiontrademarketing.kingdomcore.data.Clan clan = data.clanOf(player.getUUID());
        if (clan != null) {
            JsonObject c = new JsonObject();
            c.addProperty("name", clan.name);
            c.addProperty("tier", com.dominiontrademarketing.kingdomcore.rules.KingdomTiers.name(clan.tier));
            c.addProperty("members", clan.members.size());
            c.addProperty("king", player.getUUID().equals(clan.king));
            c.addProperty("crest", clan.crest);
            o.add("clan", c);
        }
        // who flies which crest, so it shows on party frames, name tags, profiles and the maps (client/Crest)
        JsonObject crests = new JsonObject();
        JsonObject clanCrests = new JsonObject();
        for (ServerPlayer other : player.server.getPlayerList().getPlayers()) {
            com.dominiontrademarketing.kingdomcore.data.Clan theirs = data.clanOf(other.getUUID());
            if (theirs == null || theirs.crest.isEmpty()) continue;
            crests.addProperty(other.getGameProfile().getName(), theirs.crest);
            clanCrests.addProperty(theirs.name, theirs.crest);
        }
        if (clan != null && !clan.crest.isEmpty()) clanCrests.addProperty(clan.name, clan.crest);
        // what every online player shows instead of their armor (look/WardrobeClient)
        o.add("looks", com.dominiontrademarketing.kingdomcore.look.Wardrobe.looksJson(player.server));
        o.add("crests", crests);
        o.add("clanCrests", clanCrests);
        return o;
    }

    private static String giverTitle(QuestDefinition quest) {
        NpcManager.Role role = NpcManager.Role.byId(quest.giver());
        return role != null ? role.title() : "quest giver";
    }

    /**
     * The one thing the player should do next, and where, for the HUD. While the story (or any quest or boss goal)
     * holds the HUD after the Naga, the next kingdom step rides along as the grey second line, so the kingdom guide
     * is never hidden (fix #8). Fights, graves, events and the Getting started path keep the HUD to themselves.
     */
    private static JsonObject goal(ServerPlayer player, PlayerRecord r, KingdomData data) {
        JsonObject g = mainGoal(player, r, data);
        if (g == null || g.has("path") || g.has("also") || g.has("quiet")) return g;
        String also = com.dominiontrademarketing.kingdomcore.kingdom.KingdomGuide.alsoLine(player);
        if (also != null) g.addProperty("also", also);
        return g;
    }

    private static JsonObject quiet(JsonObject g) {
        g.addProperty("quiet", true);
        return g;
    }

    /** What kind of step this is, for the tracker card's header and icon (HudLayer.Kind): fight, grave, event, waypoint. */
    private static JsonObject kind(JsonObject g, String kind) {
        g.addProperty("kind", kind);
        return g;
    }

    private static JsonObject mainGoal(ServerPlayer player, PlayerRecord r, KingdomData data) {
        if (DungeonManager.isInRun(player.getUUID())) return kind(quiet(goalJson("Defeat the boss!", null, player)), "fight");
        // Just died: point the way back to the grave for a while (the Grave Compass keeps pointing after that).
        var grave = com.dominiontrademarketing.kingdomcore.qol.Graves.nearest(player);
        if (grave != null && System.currentTimeMillis() - grave.createdAt < 30 * 60_000L) {
            return kind(quiet(goalJson("Get your things back from your grave", grave.pos, player)), "grave");
        }
        // A world event nearby, for players who turned them on
        var event = com.dominiontrademarketing.kingdomcore.qol.WorldEvents.goal(player);
        if (event != null) return kind(quiet(goalJson(event.text(), event.pos(), player)), "event");
        Waypoints.Waypoint waypoint = Waypoints.get(player);
        if (waypoint != null) return kind(goalJson(waypoint.label(), waypoint.pos(), player), "waypoint");
        // New players: the "Getting started" path, one step at a time with a reward each (quest/StarterPath).
        JsonObject starter = com.dominiontrademarketing.kingdomcore.quest.StarterPath.goal(player, r, data);
        if (starter != null) return starter;
        ClassDefinition def = Definitions.classes().get(r.classId);
        if (def == null) return goalJson("Pick a class at the Class Master", npc(data, NpcManager.Role.CLASS_MASTER), player);
        if (r.skillsFor(def.id()).isEmpty()) {
            return goalJson("Learn your first skill (free) at the Class Master", npc(data, NpcManager.Role.CLASS_MASTER), player);
        }
        // The main story comes first (quest/StoryChains): its current part, or where to start it.
        QuestDefinition story = com.dominiontrademarketing.kingdomcore.quest.StoryChains.current(r);
        if (story != null) {
            var place = com.dominiontrademarketing.kingdomcore.quest.StoryChains.place(story.id());
            String label = place != null ? place.label() + ": " : "";
            QuestDefinition.Status st = QuestManager.status(player, r, story);
            if (st == QuestDefinition.Status.ACTIVE) {
                JsonObject step = questStep(player, data, story, r.activeQuests.get(story.id()));
                step.addProperty("text", label + step.get("text").getAsString());
                step.addProperty("quest", story.id());
                step.addProperty("story", true);
                return step;
            }
            if (st == QuestDefinition.Status.AVAILABLE) {
                NpcManager.Role role = NpcManager.Role.byId(story.giver());
                JsonObject g = goalJson(label + "start " + story.name() + " at the " + (role != null ? role.title() : "quest giver"),
                        role != null ? npc(data, role) : null, player);
                g.addProperty("story", true);
                return g;
            }
        }
        // Quests the player is on come first, story quests before bounties (the HUD swaps in the tracked quest's step):
        // the next step of the quest, with how and where, like the objective line of an RPG quest tracker.
        QuestDefinition onQuest = null;
        for (String id : r.activeQuests.keySet()) {
            QuestDefinition quest = Definitions.quests().get(id);
            if (quest == null) continue;
            if (onQuest == null || (onQuest.repeatable() && !quest.repeatable())) onQuest = quest;
            if (QuestManager.canTurnIn(player, quest, new com.dominiontrademarketing.kingdomcore.rules.QuestProgress(r.activeQuests.get(id)))) {
                onQuest = quest;
                break;
            }
        }
        if (onQuest != null) {
            JsonObject step = questStep(player, data, onQuest, r.activeQuests.get(onQuest.id()));
            step.addProperty("quest", onQuest.id());
            return step;
        }
        // After the Naga: starting the clan kingdom, one step at a time (Heart, theme, Keep, Steward)
        JsonObject kingdom = com.dominiontrademarketing.kingdomcore.kingdom.KingdomGuide.goal(player);
        if (kingdom != null) return kingdom;
        for (QuestDefinition quest : Definitions.quests().values()) {
            if (quest.repeatable() || QuestManager.status(player, r, quest) != QuestDefinition.Status.AVAILABLE) continue;
            if (com.dominiontrademarketing.kingdomcore.quest.QuestGuide.discover(quest)) continue;
            // The Tavern Keeper is the main quest giver; the Bounty Master's jobs are optional farming (person 2026-12-18).
            if (quest.giver().equals(NpcManager.Role.QUEST_BOARD.id())) continue;
            NpcManager.Role role = NpcManager.Role.byId(quest.giver());
            if (role == null) continue;
            return goalJson("The " + role.title() + " has a quest for you", npc(data, role), player);
        }
        for (DungeonDefinition dungeon : Definitions.dungeons().values()) {
            if (r.bossClears.contains(dungeon.id())) continue;
            if (!Progression.clearCounts(dungeon.requires(), r.bossClears)) continue;
            // A boss with a story chain leading up to it (the Naga) is pointed at by that chain's last quest, not before.
            if (storyLeadsTo(r, dungeon.id())) continue;
            GlobalPos gate = data.gates().get(dungeon.id());
            if (gate == null) continue;
            // Under the boss's ready level: level up first (bounties), with the boss as the second line (fix #10)
            int ready = com.dominiontrademarketing.kingdomcore.quest.BossPath.readyLevel(dungeon.id());
            GlobalPos board = npc(data, NpcManager.Role.QUEST_BOARD);
            if (ready > r.level && board != null) {
                JsonObject g = goalJson("Get to Lv " + ready + " for the " + dungeon.name() + " (you're Lv " + r.level + "): take bounties", board, player);
                g.addProperty("also", "Then: the " + dungeon.name() + " at its gate");
                return g;
            }
            return goalJson("Defeat the " + dungeon.name() + " at its gate", gate, player);
        }
        if (r.activeQuests.isEmpty() && npc(data, NpcManager.Role.QUEST_BOARD) != null) {
            return goalJson("Earn coins: take a bounty from the Bounty Master", npc(data, NpcManager.Role.QUEST_BOARD), player);
        }
        return goalJson("Earn coins and learn new skills", npc(data, NpcManager.Role.CLASS_MASTER), player);
    }

    /** True while a story quest the player hasn't finished ends in beating {@code dungeonId}. */
    private static boolean storyLeadsTo(PlayerRecord r, String dungeonId) {
        for (QuestDefinition quest : Definitions.quests().values()) {
            if (quest.repeatable() || r.completedQuests.contains(quest.id())) continue;
            for (QuestDefinition.Objective ob : quest.objectives()) {
                if (ob.type() == QuestDefinition.ObjectiveType.BOSS && ob.target().equals(dungeonId)) return true;
            }
        }
        return false;
    }

    /**
     * What to do next on an active quest, for the HUD: the first unfinished objective as a plain instruction (its
     * "hint" from the quest file, else one made from the target), with a place when there is one (boss gate, quest giver).
     */
    static JsonObject questStep(ServerPlayer player, KingdomData data, QuestDefinition quest, @Nullable int[] counts) {
        NpcManager.Role giver = NpcManager.Role.byId(quest.giver());
        for (int i = 0; i < quest.objectives().size(); i++) {
            QuestDefinition.Objective ob = quest.objectives().get(i);
            int have = QuestManager.have(player, ob, counts != null && i < counts.length ? counts[i] : 0);
            if (have >= ob.count()) continue;
            String hint = ob.hint();
            switch (ob.type()) {
                case BOSS -> {
                    DungeonDefinition dungeon = Definitions.dungeons().get(ob.target());
                    String name = dungeon != null ? dungeon.name() : ob.target();
                    JsonObject g = guide(goalJson(hint.isEmpty() ? "Defeat the " + name + " at its gate" : hint, data.gates().get(ob.target()), player),
                            "The " + name + "'s gate", "Boss fight: bring your best gear");
                    g.addProperty("where", "The " + name + "'s gate" + (data.gates().get(ob.target()) == null ? " (Travel menu)" : ""));
                    return g;
                }
                case KILL, DELIVER -> {
                    if (hint.isEmpty()) {
                        if (ob.type() == QuestDefinition.ObjectiveType.KILL) {
                            var type = com.dominiontrademarketing.kingdomcore.quest.QuestHunt.type(ob.target());
                            hint = "Hunt: " + (type != null ? type.getDescription().getString() : ob.text());
                        } else {
                            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(net.minecraft.resources.ResourceLocation.tryParse(ob.target()));
                            hint = "Get " + (ob.count() - have) + " " + item.map(it -> it.getDescription().getString()).orElse(ob.text());
                        }
                    }
                    return whereStep(player, data, quest.id() + "#" + i, ob, hint);
                }
                case VISIT -> {
                    NpcManager.Role role = NpcManager.Role.byId(ob.target());
                    String who = role != null ? role.title() : ob.target();
                    JsonObject g = guide(goalJson(hint.isEmpty() ? "Talk to the " + who : hint, role != null ? npc(data, role) : null, player),
                            "The " + who, hint.isEmpty() ? "Talk to them" : hint);
                    g.addProperty("where", "In town: the " + who);
                    return g;
                }
            }
        }
        if (QuestManager.fieldTurnIn(quest)) return goalJson((quest.repeatable() ? "Bounty" : "Quest") + " done! Hand it in from the quest log (J)", null, player);
        return guide(goalJson("Turn in " + quest.name() + " at the " + giverTitle(quest), giver == null ? null : npc(data, giver), player),
                "The " + giverTitle(quest), "Hand in for your reward");
    }

    /**
     * A kill or hand-in step with a place (quest/QuestWhere): creatures and their drops point at the prey or out to
     * its ring, shop items at the NPC who sells them, ore and logs at the nearest block. Every step also carries a
     * short "where" line, which the HUD shows whenever there's no arrow yet.
     */
    public static JsonObject whereStep(ServerPlayer player, KingdomData data, String key, QuestDefinition.Objective ob, String hint) {
        var plan = com.dominiontrademarketing.kingdomcore.quest.QuestWhere.plan(ob);
        JsonObject g;
        if (plan == null) {
            g = goalJson(hint, null, player);
        } else {
            switch (plan.kind()) {
                case NPC -> {
                    String buy = hint.startsWith("Get ") ? "Buy" + hint.substring(3) : "Buy " + ob.text();
                    g = guide(goalJson(buy + " from the " + plan.npc().title(), npc(data, plan.npc()), player), plan.npc().title(), buy);
                }
                case BLOCK -> {
                    net.minecraft.core.BlockPos at = player.level().dimension() == net.minecraft.world.level.Level.OVERWORLD
                            ? com.dominiontrademarketing.kingdomcore.quest.QuestWhere.nearestBlock(player, key, plan.blocks()) : null;
                    if (at != null) {
                        int dy = at.getY() - player.getBlockY();
                        String vert = dy < -3 ? -dy + " blocks down" : dy > 3 ? dy + " blocks up" : "";
                        g = guide(goalJson(hint + (vert.isEmpty() ? "" : " (" + vert + ")"), GlobalPos.of(player.level().dimension(), at), player),
                                player.level().getBlockState(at).getBlock().getName().getString(), vert);
                    } else {
                        g = guide(goalJson(hint, null, player), ob.text(), "");
                    }
                }
                default -> g = huntStep(player, ob, hint);
            }
            g.addProperty("where", plan.where());
        }
        return g;
    }

    /**
     * A hunt step with a place (quest/QuestHunt): the arrow points at the nearest prey; too near town for that
     * creature's tier it points out to its lands; otherwise just the hint (the hunt helper brings prey near).
     */
    public static JsonObject huntStep(ServerPlayer player, QuestDefinition.Objective ob, String hint) {
        var type = com.dominiontrademarketing.kingdomcore.quest.QuestHunt.type(ob.hunt());
        if (type == null) return goalJson(hint, null, player);
        net.minecraft.core.BlockPos seen = com.dominiontrademarketing.kingdomcore.quest.QuestHunt.lastSeen(player, type);
        String name = type.getDescription().getString();
        if (seen != null) {
            JsonObject g = guide(goalJson(hint, GlobalPos.of(player.level().dimension(), seen), player), name, "");
            g.addProperty("prey", true);
            return g;
        }
        var info = com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns.info(type);
        if (info == null && com.dominiontrademarketing.kingdomcore.quest.QuestWhere.huntable(type)
                && player.level().dimension() == net.minecraft.world.level.Level.OVERWORLD
                && com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns.tierAt(player.server, player.blockPosition()) == 0) {
            // Animals: none in sight inside town, so point out past the walls where they graze (and the helper brings some).
            net.minecraft.core.BlockPos out = com.dominiontrademarketing.kingdomcore.quest.QuestHunt.outward(player.serverLevel(), player.blockPosition(), 1);
            return guide(goalJson("Leave town: " + name + " graze outside the walls", GlobalPos.of(net.minecraft.world.level.Level.OVERWORLD, out), player),
                    name, "Head out of town");
        }
        if (info != null && player.level().dimension() == net.minecraft.world.level.Level.OVERWORLD) {
            // deep cave enemies live one ring closer (the deep layers are a tier harder): compare the ring alone
            boolean deepOnly = info.caves() && info.maxY() <= com.dominiontrademarketing.kingdomcore.rules.DepthLayers.Layer.DEEPROCK.top;
            int need = deepOnly ? Math.max(1, info.tier() - 1) : info.tier();
            int tier = deepOnly ? com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns.ringTierAt(player.server, player.blockPosition())
                    : com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns.tierAt(player.server, player.blockPosition());
            // Night creatures by day: nothing to hunt yet, so say so and when (play test 2026-12-18: the Lich story's
            // arrow led to an empty spot at noon). Sleeping skips to night.
            boolean waitForNight = info.night() && player.level().isDay();
            String nightNote = "";
            if (waitForNight) {
                long t = player.level().getDayTime() % 24000L;
                long mins = Math.max(1, (13000L - t + 1199L) / 1200L);
                nightNote = "Night only: " + mins + " min to dusk";
            }
            if (tier < need) {
                String text = tier == 0 ? "Leave town: " + name + " live past the safe ring" : "Head out: " + name + " live in tier " + need + " lands"
                        + (deepOnly ? ", deep underground" : "");
                net.minecraft.core.BlockPos out = com.dominiontrademarketing.kingdomcore.quest.QuestHunt.outward(player.serverLevel(), player.blockPosition(), need);
                return guide(goalJson(text, GlobalPos.of(net.minecraft.world.level.Level.OVERWORLD, out), player),
                        name, waitForNight ? nightNote + ". Head out meanwhile" : tier == 0 ? "Head out of town" : "Head farther from town");
            }
            if (info.caves() && player.getBlockY() > info.maxY()) {
                return guide(goalJson("Go deeper: " + name + " live " + info.depthHint(), null, player), name, "Find a cave entrance and go down");
            }
            if (waitForNight) {
                return guide(goalJson("Wait for nightfall: " + name + " come out at night", null, player), name,
                        "You're in their lands. " + nightNote);
            }
            return guide(goalJson("Search nearby: " + name, null, player), name, "You're here. More come to you: look for the yellow !");
        }
        return guide(goalJson(hint, null, player), name, "");
    }

    /** Adds the tracker's short guidance: what you're heading for and a muted note under it (HudLayer.guidance). */
    static JsonObject guide(JsonObject g, String target, String note) {
        g.addProperty("target", target);
        if (!note.isEmpty()) g.addProperty("note", note);
        return g;
    }

    @Nullable
    private static GlobalPos npc(KingdomData data, NpcManager.Role role) {
        return data.npcs().get(role.id());
    }

    public static JsonObject goalJson(String text, @Nullable GlobalPos where, ServerPlayer player) {
        JsonObject g = new JsonObject();
        g.addProperty("text", text);
        if (where != null) {
            if (where.dimension().equals(player.level().dimension())) {
                g.addProperty("x", where.pos().getX() + 0.5);
                g.addProperty("y", where.pos().getY());
                g.addProperty("z", where.pos().getZ() + 0.5);
            } else {
                g.addProperty("elsewhere", true);
            }
        }
        return g;
    }
}
