package com.dominiontrademarketing.kingdomcore.npc;

import java.util.List;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.gear.GearDefinition;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.rules.ClassDefinition;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;

/**
 * The Blacksmith's screen (client/WorkbenchScreen): every job he does is a tab, so nothing hides at the bottom of one
 * long list (person, 2026-12-18: "Why is this all at the bottom?", "This is hidden", "remake the blacksmith menu").
 * Upgrade is the first tab and opens on the first piece that is ready; the ten tiers are a strip of pips on top.
 * The rows other systems add to the Blacksmith (Valor Amulet, Silver Edge, alloys) are taken as they write them, as
 * dialog rows, and shown under Extras and Alloys, so those systems need no change.
 */
public final class BlacksmithMenu {
    private static final String[] SLOTS = {"Weapon", "Head", "Chest", "Legs", "Feet"};

    private BlacksmithMenu() {}

    public static void open(ServerPlayer player, ClassDefinition cls) {
        JsonObject o = new JsonObject();
        o.addProperty("key", "blacksmith");
        o.addProperty("title", NpcManager.Role.BLACKSMITH.title());
        o.addProperty("subtitle", cls.name() + " gear");
        o.addProperty("icon", "minecraft:anvil");
        long coins = Coins.balance(player.server, player.getUUID());
        o.addProperty("coins", coins);

        List<GearDefinition> sets = GearPath.sets(cls.id());
        int goal = GearPath.goalTier(player, sets);
        JsonObject strip = new JsonObject();
        JsonArray pips = new JsonArray();
        String working = "Best gear: done";
        for (GearDefinition set : sets) {
            int have = GearPath.owned(player, set);
            JsonObject pip = new JsonObject();
            pip.addProperty("label", String.valueOf(set.tier()));
            pip.addProperty("state", have >= GearPath.PIECES.length ? "done" : set.tier() == goal ? "now" : "todo");
            pips.add(pip);
            if (set.tier() == goal) working = "Working on tier " + set.tier() + " of " + sets.size() + ": " + set.name() + " " + have + "/" + GearPath.PIECES.length;
        }
        strip.addProperty("text", working);
        strip.add("pips", pips);
        o.add("strip", strip);

        JsonArray tabs = new JsonArray();
        List<GearPath.Step> next = GearPath.next(player, cls);
        tabs.add(upgradeTab(next, coins));

        ClientSync.Dialog alloys = new ClientSync.Dialog("", "");
        TownNpcs.alloyRows(player, next, alloys);
        tabs.add(tab("Alloys", rows(alloys, "No alloys needed", "Your next pieces need no alloy right now. When one does, I smelt it here for a fee.")));

        if (player.server.getCommands().getDispatcher().findNode(List.of("kingdom", "town", "reforge")) != null) {
            tabs.add(link("Reforge", "kingdom town reforge"));
        }

        ClientSync.Dialog extras = new ClientSync.Dialog("", "");
        com.dominiontrademarketing.kingdomcore.accessory.AccessoryShop.blacksmithRows(player, extras);
        com.dominiontrademarketing.kingdomcore.enemy.SilverBane.blacksmithRow(player, extras);
        tabs.add(tab("Extras", rows(extras, "Nothing extra", "Nothing else to make right now.")));

        tabs.add(link("Salvage", "kingdom town salvage"));
        if (Definitions.shops().containsKey(GearPath.SHOP)) tabs.add(link("Shop", "kingdom shop open " + GearPath.SHOP));
        o.add("tabs", tabs);
        ClientSync.openScreen(player, "workbench", o);
    }

    /** The next piece for each slot: bought (tier 1), ready to upgrade, missing parts, or locked by level or boss. */
    private static JsonObject upgradeTab(List<GearPath.Step> next, long coins) {
        JsonArray rows = new JsonArray();
        JsonArray all = new JsonArray();
        int ready = 0;
        for (GearPath.Step s : next) {
            String id = BuiltInRegistries.ITEM.getKey(s.item()).toString();
            JsonObject r = new JsonObject();
            r.addProperty("icon", id);
            r.addProperty("label", s.name());
            r.addProperty("sub", SLOTS[Math.max(0, Math.min(SLOTS.length - 1, s.piece()))] + " · tier " + s.set().tier());
            JsonArray stats = new JsonArray();
            stats.add("Tier " + s.set().tier() + " " + s.set().name() + " set");
            stats.add("Full set: " + s.set().bonus().text());
            r.add("stats", stats);
            if (s.bought()) {
                r.addProperty("about", "Costs " + s.price() + " coins");
                r.addProperty("tag", s.price() + " coins");
                if (coins >= s.price()) {
                    r.addProperty("tone", "gold");
                    r.addProperty("button", "Buy");
                    r.addProperty("command", "kingdom town gear buy " + s.shopIndex());
                    r.addProperty("stay", true);
                } else {
                    r.addProperty("tone", "bad");
                    r.addProperty("reason", "You have " + coins + " coins. Bounties and mining pay well.");
                }
            } else {
                JsonArray needs = new JsonArray();
                for (GearPath.Need n : s.needs()) {
                    JsonObject need = new JsonObject();
                    need.addProperty("name", GearPath.name(n.item()));
                    need.addProperty("have", Math.min(n.have(), n.need()));
                    need.addProperty("need", n.need());
                    need.addProperty("met", n.met());
                    need.addProperty("where", n.where());
                    needs.add(need);
                }
                r.add("needs", needs);
                if (s.lock() != null) {
                    r.addProperty("tag", "Locked");
                    r.addProperty("reason", "Tier " + s.set().tier() + " " + s.lock());
                } else if (s.ready()) {
                    ready++;
                    r.addProperty("about", "I make it from your old piece, so it keeps its perks.");
                    r.addProperty("tag", "Ready");
                    r.addProperty("tone", "good");
                    r.addProperty("button", "Upgrade");
                    r.addProperty("command", "kingdom town gear forge " + id);
                    r.addProperty("stay", true);
                    all.add("kingdom town gear forge " + id);
                } else {
                    r.addProperty("about", "Bring me what is missing and I make it.");
                    r.addProperty("tag", "Missing");
                }
            }
            rows.add(r);
        }
        if (rows.isEmpty()) {
            JsonObject r = new JsonObject();
            r.addProperty("icon", "minecraft:nether_star");
            r.addProperty("label", "Best gear: done");
            r.addProperty("about", "You wear the best I can make. Reforge a weapon or make an amulet in the other tabs.");
            rows.add(r);
        }
        JsonObject tab = tab("Upgrade", rows);
        if (ready > 0) tab.addProperty("badge", String.valueOf(ready));
        if (all.size() > 1) {
            tab.add("all", all);
            tab.addProperty("allLabel", "All " + all.size() + " ready");
        }
        return tab;
    }

    private static JsonObject tab(String name, JsonArray rows) {
        JsonObject t = new JsonObject();
        t.addProperty("name", name);
        t.add("rows", rows);
        return t;
    }

    /** A tab that opens another screen (the shop, salvage, reforge) instead of listing rows. */
    private static JsonObject link(String name, String command) {
        JsonObject t = new JsonObject();
        t.addProperty("name", name);
        t.addProperty("command", command);
        return t;
    }

    /** Dialog rows (as other systems write them for the Blacksmith) as workbench rows; lines become plain notes. */
    private static JsonArray rows(ClientSync.Dialog dialog, String emptyLabel, String emptyAbout) {
        JsonArray out = new JsonArray();
        JsonObject data = dialog.data();
        for (JsonElement e : data.getAsJsonArray("buttons")) {
            JsonObject b = e.getAsJsonObject();
            if (b.has("section")) continue;
            JsonObject r = new JsonObject();
            String label = str(b, "label");
            String command = str(b, "command");
            boolean locked = b.has("locked") && b.get("locked").getAsBoolean();
            r.addProperty("icon", str(b, "icon"));
            r.addProperty("label", label);
            r.addProperty(locked ? "reason" : "about", str(b, "hint"));
            String tag = str(b, "tag");
            if (locked && tag.isEmpty()) tag = "Locked";
            if (!tag.isEmpty()) {
                r.addProperty("tag", tag);
                if (tag.equals("Ready")) r.addProperty("tone", "good");
            }
            if (!locked && !command.isEmpty()) {
                // a long row name doesn't fit a button: its verb does ("Raise my Valor Amulet to tier 3" -> "Raise")
                String verb = label.contains(" ") ? label.substring(0, label.indexOf(' ')) : label;
                r.addProperty("button", label.length() <= 22 ? label : List.of("Make", "Raise", "Buy", "Upgrade").contains(verb) ? verb : "Choose");
                r.addProperty("command", command);
                // the gear commands send this screen again when they are done, so it refreshes in place
                if (command.startsWith("kingdom town gear ")) r.addProperty("stay", true);
            }
            out.add(r);
        }
        for (JsonElement e : data.getAsJsonArray("lines")) {
            JsonObject r = new JsonObject();
            r.addProperty("icon", "minecraft:paper");
            r.addProperty("label", "Note");
            r.addProperty("about", e.getAsString());
            out.add(r);
        }
        if (out.isEmpty()) {
            JsonObject r = new JsonObject();
            r.addProperty("icon", "minecraft:paper");
            r.addProperty("label", emptyLabel);
            r.addProperty("about", emptyAbout);
            out.add(r);
        }
        return out;
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsString() : "";
    }
}
