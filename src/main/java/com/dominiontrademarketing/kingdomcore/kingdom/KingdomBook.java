package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.List;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.dominiontrademarketing.kingdomcore.rules.KingdomSettings;
import com.dominiontrademarketing.kingdomcore.rules.KingdomTiers;
import com.dominiontrademarketing.kingdomcore.rules.ModuleDefinition;
import com.dominiontrademarketing.kingdomcore.rules.ThemeDefinition;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.server.level.ServerPlayer;

/**
 * The Blueprint book: the clan kingdom screen. Tabs: Build (blueprints), Buildings (upgrade, move, re-theme,
 * demolish), Treasury (clan bank and stock) and Kingdom (tier and themes). The server sends everything as JSON.
 */
public final class KingdomBook {
    private KingdomBook() {}

    /** What the last Build press did, shown on the book's Build tab, with the plot and building still picked. */
    public record Notice(String text, boolean ok, int i, int j, String module, int rot) {}

    public static void open(ServerPlayer player, String tab) {
        open(player, tab, null);
    }

    public static void open(ServerPlayer player, String tab, Notice notice) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) {
            // The Kingdom tab of the menu without a clan: what a kingdom is and how to start one.
            ClientSync.Dialog d = new ClientSync.Dialog("Your Kingdom", "minecraft:white_banner");
            d.tab("kingdom");
            d.subtitle("Build a home base with your friends");
            d.chip("No clan yet", "warn");
            d.greet("Start a clan, beat the Naga, then plant your kingdom's Heart out in the world.");
            d.section("Get started");
            d.action("minecraft:white_banner", "How to start a kingdom", "The steps, one at a time", "kingdom clan start");
            d.action("minecraft:writable_book", "Found a clan", "Free · type the name in chat", "kingdom clan create ");
            d.action("minecraft:compass", "Find the Clan Registrar", "In town · clans, parties and invites", "kingdom town track npc clan_registrar");
            d.section("What a kingdom gives you");
            d.info("minecraft:anvil", "Workshops", "Craft gear and potions you can't get anywhere else");
            d.info("minecraft:iron_sword", "Guards and sieges", "Hire NPCs and defend your Heart from monster sieges");
            d.close("Close");
            ClientSync.openDialog(player, d);
            return;
        }
        ClientSync.sync(player, true);
        KingdomPayloads.send(player, new KingdomPayloads.OpenScreen("kingdom", json(player, clan, tab, notice).toString()));
    }

    static JsonObject json(ServerPlayer player, Clan clan, String tab) {
        return json(player, clan, tab, null);
    }

    static JsonObject json(ServerPlayer player, Clan clan, String tab, Notice notice) {
        KingdomSettings k = Definitions.kingdom();
        JsonObject o = new JsonObject();
        o.addProperty("tab", tab);
        o.addProperty("clan", clan.name);
        o.addProperty("king", Kingdoms.isKing(clan, player));
        o.addProperty("tier", clan.tier);
        o.addProperty("tierName", KingdomTiers.name(clan.tier));
        o.addProperty("bank", clan.bank);
        o.addProperty("crest", clan.crest);
        JsonArray crests = new JsonArray();
        Kingdoms.CRESTS.forEach(crests::add);
        o.add("crests", crests);
        o.addProperty("npcUsed", ClanNpcs.slotsUsed(clan));
        o.addProperty("npcSlots", k.npcSlots(clan.tier));
        o.addProperty("wages", ClanNpcs.wages(clan));
        o.addProperty("unpaid", clan.unpaid);
        o.addProperty("coins", com.dominiontrademarketing.kingdomcore.economy.Coins.balance(player.server, player.getUUID()));
        o.addProperty("carried", KingdomData.get(player.server).player(player.getUUID()).coins);
        o.addProperty("banked", KingdomData.get(player.server).player(player.getUUID()).bank);
        o.addProperty("heart", clan.hasHeart());
        // the kingdom's next first step (Heart, theme, Keep, Steward), shown at the top of the book with its button glowing
        JsonObject guideStep = KingdomGuide.json(player);
        if (guideStep != null) o.add("guide", guideStep);
        o.addProperty("maxLevel", k.maxLevelAt(clan.tier));
        if (clan.territory() != null) o.addProperty("land", clan.territory().describe());
        JsonObject plots = KingdomPlots.json(player.serverLevel(), clan);
        if (plots != null) o.add("plots", plots);
        if (notice != null) {
            JsonObject n = new JsonObject();
            n.addProperty("text", notice.text());
            n.addProperty("ok", notice.ok());
            n.addProperty("i", notice.i());
            n.addProperty("j", notice.j());
            n.addProperty("module", notice.module());
            n.addProperty("rot", notice.rot());
            o.add("notice", n);
        }

        JsonArray themes = new JsonArray();
        for (ThemeDefinition t : Definitions.themes().values()) {
            JsonObject j = new JsonObject();
            j.addProperty("id", t.id());
            j.addProperty("name", t.name());
            j.addProperty("about", t.about());
            j.addProperty("icon", t.icon());
            boolean have = clan.themes.contains(t.id());
            j.addProperty("unlocked", have);
            if (!have) {
                j.addProperty("cost", clan.themes.isEmpty() ? 0 : k.themeCost());
                if (!clan.themes.isEmpty() && clan.tier < k.themeUnlockTier()) j.addProperty("locked", "Unlocks at " + KingdomTiers.name(k.themeUnlockTier()));
            }
            themes.add(j);
        }
        o.add("themes", themes);

        JsonArray modules = new JsonArray();
        for (ModuleDefinition def : Definitions.modules().values()) {
            JsonObject j = new JsonObject();
            j.addProperty("id", def.id());
            j.addProperty("name", def.name());
            j.addProperty("about", def.about());
            j.addProperty("kind", def.kind());
            j.addProperty("snap", def.snap().name().toLowerCase(java.util.Locale.ROOT));
            j.addProperty("tier", def.tier());
            j.addProperty("tierName", KingdomTiers.name(def.tier()));
            j.addProperty("size", Kingdoms.sizeText(def));
            j.addProperty("sx", def.sizeX());
            j.addProperty("sz", def.sizeZ());
            j.addProperty("themeOnly", def.themeOnly());
            JsonObject names = new JsonObject();
            def.themeNames().forEach((a, b) -> names.addProperty(a, b));
            j.add("names", names);
            j.addProperty("coins", def.cost(1).coins());
            JsonObject mats = new JsonObject();
            for (String themeId : Definitions.themes().keySet()) {
                mats.addProperty(themeId, Kingdoms.describe(ModuleBlocks.materials(def.cost(1).materials(), Definitions.themes().get(themeId))));
            }
            j.add("materials", mats);
            JsonObject locked = new JsonObject();
            for (String themeId : Definitions.themes().keySet()) {
                String why = Kingdoms.lockedReason(clan, def, themeId, 1);
                if (why != null) locked.addProperty(themeId, why);
            }
            j.add("locked", locked);
            int count = 0;
            for (Clan.PlacedModule m : clan.modules) if (m.module.equals(def.id())) count++;
            j.addProperty("built", count);
            modules.add(j);
        }
        o.add("modules", modules);

        JsonArray built = new JsonArray();
        for (Clan.PlacedModule m : clan.modules) {
            ModuleDefinition def = Definitions.modules().get(m.module);
            if (def == null) continue;
            JsonObject j = new JsonObject();
            j.addProperty("uid", m.uid);
            j.addProperty("module", m.module);
            j.addProperty("name", def.nameIn(m.theme));
            j.addProperty("theme", m.theme);
            ThemeDefinition t = Definitions.themes().get(m.theme);
            j.addProperty("themeName", t == null ? m.theme : t.name());
            j.addProperty("level", m.level);
            j.addProperty("x", m.origin.getX());
            j.addProperty("z", m.origin.getZ());
            j.addProperty("core", def.isCore());
            j.addProperty("decor", def.isDecor());
            j.addProperty("rot", m.rot);
            int[] cell = KingdomPlots.cellOf(clan, m, def);
            if (cell != null) {
                JsonArray c = new JsonArray();
                for (int v : cell) c.add(v);
                j.add("cell", c);
            }
            j.addProperty("signature", !def.themeOnly().isEmpty());
            j.addProperty("station", KingdomStations.isStation(m.module) || m.module.equals("barracks") || m.module.equals("training_grounds"));
            String makes = Production.describe(clan, m);
            if (!makes.isEmpty()) j.addProperty("makes", makes);
            if (!def.isCore() && m.level < def.maxLevel()) {
                int next = m.level + 1;
                int need = k.tierForLevel(next);
                ModuleDefinition.Cost c = def.cost(next);
                j.addProperty("upgradeCost", Kingdoms.costText(c.coins(), ModuleBlocks.materials(c.materials(), t)).getString());
                j.addProperty("upgradeCoins", c.coins());
                if (clan.tier < need) j.addProperty("upgradeLocked", "Level " + Kingdoms.roman(next) + " at " + KingdomTiers.name(need));
            }
            j.addProperty("rethemeCost", (long) Math.ceil(m.paidCoins * k.rethemeShare()));
            long minutes = (player.serverLevel().getGameTime() - m.placedAt) / 1200L;
            j.addProperty("refund", (int) Math.round(k.refundShare(minutes) * 100));
            built.add(j);
        }
        o.add("built", built);

        JsonArray stock = new JsonArray();
        for (Map.Entry<String, Integer> e : clan.stock.entrySet()) {
            JsonObject j = new JsonObject();
            j.addProperty("item", e.getKey());
            j.addProperty("count", e.getValue());
            stock.add(j);
        }
        o.add("stock", stock);
        o.addProperty("stockCap", Definitions.production().cap(clan.levelOf("storehouse")));

        if (clan.tier < KingdomTiers.MAX_TIER) {
            int next = clan.tier + 1;
            JsonObject n = new JsonObject();
            n.addProperty("name", KingdomTiers.name(next));
            String boss = k.bossFor(next);
            n.addProperty("boss", Kingdoms.bossName(boss));
            n.addProperty("bossBeaten", boss.isEmpty() || Kingdoms.bossBeaten(player.server, clan, boss));
            if (Kingdoms.isAllGates(boss)) {
                List<String> left = Kingdoms.gatesLeft(player.server, clan);
                n.addProperty("bossTip", left.isEmpty() ? "Your clan has beaten every boss gate."
                        : "Clan members must beat every boss gate. Still to go: " + String.join(", ", left) + ".");
            }
            n.addProperty("cost", Kingdoms.costText(k.coinsFor(next), ModuleBlocks.materials(k.materialsFor(next), null)).getString());
            // the same cost as icons for the Kingdom tab: coins, then each material with what the clan stock holds
            n.addProperty("coins", k.coinsFor(next));
            JsonArray items = new JsonArray();
            for (Map.Entry<String, Integer> e : ModuleBlocks.materials(k.materialsFor(next), null).entrySet()) {
                JsonObject j = new JsonObject();
                j.addProperty("item", e.getKey());
                j.addProperty("count", e.getValue());
                j.addProperty("have", clan.stock.getOrDefault(e.getKey(), 0));
                items.add(j);
            }
            n.add("items", items);
            n.addProperty("cells", KingdomTiers.cells(next));
            String problem = Kingdoms.tierUpProblem(player.server, clan);
            if (problem != null) n.addProperty("problem", problem);
            o.add("next", n);
        }
        o.addProperty("cells", KingdomTiers.cells(clan.tier));
        return o;
    }
}
