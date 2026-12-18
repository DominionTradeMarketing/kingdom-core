package com.dominiontrademarketing.kingdomcore.look;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;

/**
 * The costume list (data/kingdom_core/kingdom_settings/costumes.json), the same on the server and on every client.
 * A costume is a look worn instead of the armor: four Fantasy Armor pieces (possibly from different sets) and a dye.
 * It never changes stats. Like {@link GearLooks}, the pieces are borrowed by item id and never copied.
 *
 * <p>Besides the named costumes there is one plain "look" per Fantasy Armor set that class gear wears
 * ({@code look:<set>}): {@link Wardrobe} unlocks those with the gear tiers, so an armor look you liked can be kept on
 * over stronger armor.
 */
public final class Costumes {
    private static final String FILE = "/data/" + KingdomCore.MODID + "/kingdom_settings/costumes.json";
    /** Prefix of the id of a plain gear look ("look:silver_knight"). */
    public static final String LOOK = "look:";

    /** Where a costume comes from; {@link Wardrobe} knows how each is earned. GEAR is a plain class armor look. */
    public enum Source { SHOP, BOSS, LEVEL, KILL, TITLE, MINING, QUESTS, COMPANIONS, MOUNTS, CLAN, SIEGES, GEAR }

    /**
     * @param sets the Fantasy Armor set of the helmet, chestplate, leggings and boots, in {@link #SLOTS} order
     * @param dye RRGGBB, or -1 for the set's own colours
     * @param target what a boss, kill or title costume asks for (dungeon, entity or title id); the class id for {@link Source#GEAR}
     * @param level how much a counted source asks for (player level, mining rank, quests done, ...); the gear tier for {@link Source#GEAR}
     */
    public record Costume(String id, String name, String[] sets, int dye, Source source, int coins, String target, int level) {
        /** The Fantasy Armor item this costume shows in {@code slot}, or null for a slot that isn't armor. */
        @Nullable
        public ResourceLocation piece(EquipmentSlot slot) {
            int i = index(slot);
            return i < 0 ? null : ResourceLocation.fromNamespaceAndPath(GearLooks.ARMOR_MOD, sets[i] + "_" + PIECES[i]);
        }
    }

    public static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final String[] PIECES = {"helmet", "chestplate", "leggings", "boots"};

    private static final Map<String, Costume> NAMED = new LinkedHashMap<>();
    private static final Map<String, Costume> LOOKS = new LinkedHashMap<>();
    private static final int TRY_SECONDS;

    static {
        try (InputStream in = Costumes.class.getResourceAsStream(FILE)) {
            if (in == null) throw new IllegalStateException("Missing " + FILE);
            JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            TRY_SECONDS = json.has("try_seconds") ? json.get("try_seconds").getAsInt() : 30;
            for (JsonElement e : json.getAsJsonArray("costumes")) {
                JsonObject o = e.getAsJsonObject();
                String set = o.get("set").getAsString();
                String[] sets = new String[PIECES.length];
                for (int i = 0; i < PIECES.length; i++) sets[i] = o.has(PIECES[i]) ? o.get(PIECES[i]).getAsString() : set;
                int dye = o.has("dye") ? Integer.parseInt(o.get("dye").getAsString(), 16) : -1;
                Source source = Source.valueOf(o.get("source").getAsString().toUpperCase(Locale.ROOT));
                Costume c = new Costume(o.get("id").getAsString(), o.get("name").getAsString(), sets, dye, source,
                        o.has("coins") ? o.get("coins").getAsInt() : 0, o.has("target") ? o.get("target").getAsString() : "",
                        o.has("level") ? o.get("level").getAsInt() : 0);
                if (NAMED.put(c.id(), c) != null) throw new IllegalStateException(FILE + ": two costumes called " + c.id());
            }
        } catch (IOException e) {
            throw new IllegalStateException("Can't read " + FILE, e);
        }
        GearLooks.eachArmorLook((classId, tier, set) -> LOOKS.putIfAbsent(LOOK + set,
                new Costume(LOOK + set, title(set), new String[] {set, set, set, set}, -1, Source.GEAR, 0, classId, tier)));
    }

    private Costumes() {}

    /** "silver_knight" as "Silver Knight". */
    static String title(String set) {
        StringBuilder out = new StringBuilder();
        for (String word : set.split("_")) {
            if (word.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return out.toString();
    }

    /** The named costumes, in Wardrobe order. */
    public static java.util.Collection<Costume> named() {
        return NAMED.values();
    }

    /** The plain gear looks, by class and tier. */
    public static java.util.Collection<Costume> looks() {
        return LOOKS.values();
    }

    /** A costume or gear look by id, or null. */
    @Nullable
    public static Costume get(@Nullable String id) {
        if (id == null || id.isEmpty()) return null;
        Costume c = NAMED.get(id);
        return c != null ? c : LOOKS.get(id);
    }

    /** How long a costume you don't own stays on after "Try on". */
    public static int trySeconds() {
        return TRY_SECONDS;
    }

    public static int index(EquipmentSlot slot) {
        for (int i = 0; i < SLOTS.length; i++) if (SLOTS[i] == slot) return i;
        return -1;
    }

    /**
     * Boot check: every piece of every costume is a real Fantasy Armor item, every boss, creature, title, rank and level
     * a costume asks for exists, shop costumes have a price, names fit the Wardrobe rows and no two costumes look the same.
     */
    public static String selfTest() {
        List<String> bad = new ArrayList<>();
        Map<String, String> seen = new LinkedHashMap<>();
        int shop = 0, earned = 0;
        for (Costume c : NAMED.values()) {
            if (c.id().startsWith(LOOK) || !c.id().matches("[a-z0-9_]+")) bad.add("bad costume id " + c.id());
            if (c.name().isBlank() || c.name().length() > 24) bad.add(c.id() + ": name must be 1 to 24 letters");
            for (EquipmentSlot slot : SLOTS) {
                ResourceLocation piece = c.piece(slot);
                if (piece == null || !BuiltInRegistries.ITEM.containsKey(piece)) bad.add(c.id() + ": no item " + piece);
            }
            String same = seen.putIfAbsent(String.join(",", c.sets()) + "#" + c.dye(), c.id());
            if (same != null) bad.add(c.id() + " looks exactly like " + same);
            if (c.dye() < 0 && c.sets()[0].equals(c.sets()[1]) && c.sets()[1].equals(c.sets()[2]) && c.sets()[2].equals(c.sets()[3])) {
                bad.add(c.id() + " is just the " + c.sets()[0] + " gear look: give it a dye or mix its pieces");
            }
            switch (c.source()) {
                case SHOP -> {
                    shop++;
                    if (c.coins() <= 0) bad.add(c.id() + ": a shop costume needs a price");
                }
                case BOSS -> {
                    if (Definitions.dungeon(c.target()) == null) bad.add(c.id() + ": no boss " + c.target());
                }
                case LEVEL -> {
                    if (c.level() < 2 || c.level() > Definitions.levels().statCap()) bad.add(c.id() + ": level " + c.level() + " can't be reached");
                }
                case KILL -> {
                    ResourceLocation type = ResourceLocation.tryParse(c.target());
                    if (type == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(type)) bad.add(c.id() + ": no creature " + c.target());
                }
                case TITLE -> {
                    if (Definitions.titles().title(c.target()) == null) bad.add(c.id() + ": no title " + c.target());
                }
                case MINING -> {
                    if (c.level() < 1 || c.level() >= Definitions.mining().perks().ranks().size()) bad.add(c.id() + ": no mining rank " + c.level());
                }
                case CLAN -> {
                    if (c.level() < 0 || c.level() > 5) bad.add(c.id() + ": no clan kingdom tier " + c.level());
                }
                case QUESTS, COMPANIONS, MOUNTS, SIEGES -> {
                    if (c.level() < 1) bad.add(c.id() + ": needs a count (level) of 1 or more");
                }
                case GEAR -> bad.add(c.id() + ": gear looks are made from gear_looks.json, not listed here");
            }
            if (c.source() != Source.SHOP) earned++;
        }
        if (NAMED.isEmpty()) bad.add("no costumes");
        if (LOOKS.isEmpty()) bad.add("no gear looks");
        if (!bad.isEmpty()) return "FAIL " + bad;
        return "OK " + NAMED.size() + " costumes (" + shop + " for coins, " + earned + " earned by playing) and " + LOOKS.size() + " gear looks";
    }
}
