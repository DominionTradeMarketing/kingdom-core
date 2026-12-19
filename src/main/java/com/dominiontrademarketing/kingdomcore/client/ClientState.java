package com.dominiontrademarketing.kingdomcore.client;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Client only: the last state the server sent (class, coins, skills, quests, goal), read by the HUD and screens. */
public final class ClientState {
    private static JsonObject state = new JsonObject();
    /** Quest the player chose to show on the HUD, or empty to show all active quests. Client side only. */
    private static String tracked = "";

    private ClientState() {}

    public static void receive(String json) {
        java.util.Set<String> before = new java.util.HashSet<>();
        for (JsonObject q : activeQuests()) before.add(str(q, "id"));
        boolean first = !hasData();
        try {
            state = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            KingdomCore.LOGGER.warn("Bad Kingdom Core state from server", e);
            return;
        }
        // A quest just taken becomes the tracked one, like most RPGs, except that a new bounty doesn't push the main
        // story off the screen (play test 2026-12-17: "all it's doing is having me do bounty quests").
        if (!first) {
            JsonObject current = null;
            for (JsonObject q : activeQuests()) if (str(q, "id").equals(tracked)) current = q;
            boolean onStory = current != null && current.has("story");
            for (JsonObject q : activeQuests()) {
                if (before.contains(str(q, "id"))) continue;
                if (q.has("story") || !onStory) tracked = str(q, "id");
            }
        }
        if (Minecraft.getInstance().screen instanceof SkillScreen screen) screen.refresh();
        if (Minecraft.getInstance().screen instanceof QuestLogScreen screen) screen.refresh();
    }

    public static void open(String screen, String json) {
        JsonObject o;
        try {
            o = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            KingdomCore.LOGGER.warn("Bad Kingdom Core screen from server", e);
            return;
        }
        if (screen.equals("toast")) {
            RewardToasts.show(o);
            return;
        }
        if (screen.equals("raid_banner")) {
            RaidBanner.show(o);
            return;
        }
        // biome names for Xaero's world map (world/BiomeRegions), sent once per login: not a screen
        if (screen.equals("biome_regions")) {
            com.dominiontrademarketing.kingdomcore.client.map.BiomeLabels.receive(o);
            return;
        }
        if (screen.equals("pouch") && Minecraft.getInstance().screen instanceof PouchScreen open) {
            open.update(o);
            return;
        }
        if (screen.equals("wardrobe") && Minecraft.getInstance().screen instanceof WardrobeScreen open) {
            open.update(o);
            return;
        }
        // a dialog action with nothing left to show (network/StayOpen): close it, as buttons used to
        if (screen.equals("close")) {
            if (Minecraft.getInstance().screen instanceof DialogScreen) Minecraft.getInstance().setScreen(null);
            return;
        }
        if (screen.equals("vault") && Minecraft.getInstance().screen instanceof VaultScreen open) {
            open.update(o);
            return;
        }
        if (screen.equals("clan_storage") && Minecraft.getInstance().screen instanceof ClanStorageScreen open) {
            open.update(o);
            return;
        }
        net.minecraft.client.gui.screens.Screen s = create(screen, o);
        if (s != null) Minecraft.getInstance().setScreen(s);
        else KingdomCore.LOGGER.warn("Unknown Kingdom Core screen {}", screen);
    }

    /** The screen the server asked for, or null if this client doesn't know it. */
    @javax.annotation.Nullable
    static net.minecraft.client.gui.screens.Screen create(String screen, JsonObject o) {
        return switch (screen) {
            case "skills" -> new SkillScreen(bool(o, "master"));
            case "dialog" -> new DialogScreen(o);
            case "workbench" -> new WorkbenchScreen(o);
            case "wardrobe" -> new WardrobeScreen(o);
            case "board" -> new BountyBoardScreen(o);
            case "shop" -> new ShopScreen(o);
            case "bestiary" -> new BestiaryScreen(o);
            case "kingdom" -> new KingdomScreen(o);
            case "station" -> new StationScreen(o);
            case "questlog" -> new QuestLogScreen();
            case "bosses" -> new BossPathScreen(o);
            case "travel" -> new TravelScreen(o);
            case "pouch" -> new PouchScreen(o);
            case "vault" -> new VaultScreen(o);
            case "clan_storage" -> new ClanStorageScreen(o);
            default -> null;
        };
    }

    public static void clear() {
        state = new JsonObject();
        tracked = "";
    }

    public static String tracked() {
        return tracked;
    }

    public static void track(String questId) {
        tracked = questId;
    }

    /** The one quest the HUD shows: the tracked one if it is still active, otherwise the first active one (main story parts come first). */
    @Nullable
    public static JsonObject shownQuest() {
        java.util.List<JsonObject> active = activeQuests();
        for (JsonObject q : active) if (str(q, "id").equals(tracked)) return q;
        return active.isEmpty() ? null : active.get(0);
    }

    /** Active quests, in order. */
    public static java.util.List<JsonObject> activeQuests() {
        java.util.List<JsonObject> out = new java.util.ArrayList<>();
        for (JsonElement e : quests()) {
            if (str(e.getAsJsonObject(), "status").equals("active")) out.add(e.getAsJsonObject());
        }
        return out;
    }

    public static JsonObject get() {
        return state;
    }

    public static boolean hasData() {
        return state.has("classes");
    }

    public static long coins() {
        return state.has("coins") ? state.get("coins").getAsLong() : 0;
    }

    /** Player level (0 before the server has sent one). */
    public static int level() {
        return state.has("level") ? state.get("level").getAsInt() : 0;
    }

    /** The highest gear tier the player may use (level and bosses, gear/GearTiers); 0 before the server has sent one. */
    public static int gearTier() {
        return state.has("gearTier") ? state.get("gearTier").getAsInt() : 0;
    }

    /** Share of the way to the next level, 0..1. */
    public static float levelProgress() {
        if (!state.has("xp") || !state.has("xpNeed")) return 0;
        long need = Math.max(1, state.get("xpNeed").getAsLong());
        return Math.min(1f, Math.max(0f, state.get("xp").getAsLong() / (float) need));
    }

    public static String classId() {
        return str(state, "class");
    }

    /** The base class of the player's class (a spin-off's parent, or the class itself). */
    public static String family() {
        String f = str(state, "family");
        return f.isEmpty() ? classId() : f;
    }

    public static JsonArray classes() {
        return state.has("classes") ? state.getAsJsonArray("classes") : new JsonArray();
    }

    @Nullable
    public static JsonObject classDef(String id) {
        for (JsonElement e : classes()) {
            if (str(e.getAsJsonObject(), "id").equals(id)) return e.getAsJsonObject();
        }
        return null;
    }

    @Nullable
    public static JsonObject currentClass() {
        return classDef(classId());
    }

    @Nullable
    public static JsonObject skill(JsonObject classDef, String skillId) {
        if (skillId.isEmpty()) return null;
        for (JsonElement e : classDef.getAsJsonArray("skills")) {
            if (str(e.getAsJsonObject(), "id").equals(skillId)) return e.getAsJsonObject();
        }
        return null;
    }

    /** Cooldown left for a skill of the current class, as {remaining ticks, total ticks}, or null if ready. */
    @Nullable
    public static long[] cooldown(String skillId) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !state.has("cooldowns")) return null;
        JsonObject cds = state.getAsJsonObject("cooldowns");
        if (!cds.has(skillId)) return null;
        JsonArray a = cds.getAsJsonArray(skillId);
        long left = a.get(0).getAsLong() - mc.level.getGameTime();
        long total = Math.max(1, a.get(1).getAsLong());
        return left > 0 ? new long[] {left, total} : null;
    }

    public static JsonArray quests() {
        return state.has("quests") ? state.getAsJsonArray("quests") : new JsonArray();
    }

    /** The quest the log highlights as "do this next": {"id","why"}, or null. */
    @Nullable
    public static JsonObject questNext() {
        return state.has("questNext") && state.get("questNext").isJsonObject() ? state.getAsJsonObject("questNext") : null;
    }

    /** Today's daily contracts: {"list":[{text, have, count, coins, done}], "resetIn", "chest", "chestCoins"}, or null. */
    @Nullable
    public static JsonObject contracts() {
        return state.has("contracts") && state.get("contracts").isJsonObject() ? state.getAsJsonObject("contracts") : null;
    }

    @Nullable
    public static JsonObject goal() {
        return state.has("goal") ? state.getAsJsonObject("goal") : null;
    }

    /** The HUD's "Explore" pointer: the nearest tower to survey or marked site to visit, {text, x, y, z}, or null. */
    @Nullable
    public static JsonObject explore() {
        return state.has("explore") && state.get("explore").isJsonObject() ? state.getAsJsonObject("explore") : null;
    }

    public static String str(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
    }

    public static boolean bool(JsonObject o, String key) {
        return o.has(key) && o.get(key).getAsBoolean();
    }

    public static int integer(JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsInt() : 0;
    }

    public static ItemStack icon(String itemId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        return id == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(id));
    }

    private static final java.util.Map<String, Boolean> SKILL_TEXTURES = new java.util.HashMap<>();

    /** The painted skill icon (textures/gui/skill/<id>.png) at 16x16, or the skill's item icon if it has none. */
    public static void drawSkillIcon(GuiGraphics g, JsonObject skill, int x, int y) {
        String id = str(skill, "id");
        ResourceLocation tex = ResourceLocation.tryBuild(KingdomCore.MODID, "textures/gui/skill/" + id + ".png");
        boolean painted = tex != null && SKILL_TEXTURES.computeIfAbsent(id,
                k -> Minecraft.getInstance().getResourceManager().getResource(tex).isPresent());
        if (painted) {
            g.blit(tex, x, y, 16, 16, 0, 0, 32, 32, 32, 32);
        } else {
            g.renderItem(icon(str(skill, "icon")), x, y);
        }
    }
}
