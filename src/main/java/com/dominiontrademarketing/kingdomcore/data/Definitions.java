package com.dominiontrademarketing.kingdomcore.data;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.Consumer;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.rules.BestiaryEntry;
import com.dominiontrademarketing.kingdomcore.rules.Chronicle;
import com.dominiontrademarketing.kingdomcore.rules.ClanNpcSettings;
import com.dominiontrademarketing.kingdomcore.rules.RaidSettings;
import com.dominiontrademarketing.kingdomcore.rules.ClassDefinition;
import com.dominiontrademarketing.kingdomcore.rules.CompanionDefinition;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;
import com.dominiontrademarketing.kingdomcore.rules.EconomySettings;
import com.dominiontrademarketing.kingdomcore.rules.GearMagicSettings;
import com.dominiontrademarketing.kingdomcore.rules.ProductionSettings;
import com.dominiontrademarketing.kingdomcore.rules.StationRecipe;
import com.dominiontrademarketing.kingdomcore.rules.KingdomSettings;
import com.dominiontrademarketing.kingdomcore.rules.ModuleDefinition;
import com.dominiontrademarketing.kingdomcore.rules.ThemeDefinition;
import com.dominiontrademarketing.kingdomcore.rules.QuestDefinition;
import com.dominiontrademarketing.kingdomcore.rules.ShopDefinition;
import com.dominiontrademarketing.kingdomcore.rules.TownSettings;
import com.dominiontrademarketing.kingdomcore.rules.TravelSettings;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

/**
 * Quests, dungeons and companions come from data files, so they can be changed without touching code:
 * data/kingdom_core/kingdom_quests, kingdom_dungeons and kingdom_companions.
 * They reload with /reload. Ids are the file names (cleric.json is "cleric").
 */
public final class Definitions {
    private static Map<String, QuestDefinition> quests = Map.of();
    private static Map<String, DungeonDefinition> dungeons = Map.of();
    private static Map<String, CompanionDefinition> companions = Map.of();
    private static EconomySettings economy = EconomySettings.DEFAULTS;
    private static Map<String, ClassDefinition> classes = Map.of();
    private static Map<String, ShopDefinition> shops = Map.of();
    private static Map<String, BestiaryEntry> bestiary = Map.of();
    private static Map<String, BestiaryEntry> creatures = Map.of();
    private static TownSettings town = TownSettings.DEFAULTS;
    private static KingdomSettings kingdom = KingdomSettings.DEFAULTS;
    private static Map<String, ModuleDefinition> modules = Map.of();
    private static Map<String, ThemeDefinition> themes = Map.of();
    private static Map<String, StationRecipe> recipes = Map.of();
    private static ProductionSettings production = ProductionSettings.DEFAULTS;
    private static GearMagicSettings gearMagic = GearMagicSettings.DEFAULTS;
    private static ClanNpcSettings clanNpcs = ClanNpcSettings.DEFAULTS;
    private static RaidSettings raids = RaidSettings.DEFAULTS;
    private static TravelSettings travel = TravelSettings.DEFAULTS;
    private static com.dominiontrademarketing.kingdomcore.rules.ContractSettings contracts = com.dominiontrademarketing.kingdomcore.rules.ContractSettings.DEFAULTS;
    private static com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings weaponRolls = com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings.DEFAULTS;
    private static com.dominiontrademarketing.kingdomcore.rules.SalvageSettings salvage = com.dominiontrademarketing.kingdomcore.rules.SalvageSettings.DEFAULTS;
    private static com.dominiontrademarketing.kingdomcore.rules.WorldEventSettings worldEvents = com.dominiontrademarketing.kingdomcore.rules.WorldEventSettings.DEFAULTS;
    private static com.dominiontrademarketing.kingdomcore.rules.ChatterSettings chatter = com.dominiontrademarketing.kingdomcore.rules.ChatterSettings.DEFAULTS;
    private static com.dominiontrademarketing.kingdomcore.rules.TitleSettings titles = com.dominiontrademarketing.kingdomcore.rules.TitleSettings.DEFAULTS;
    private static com.dominiontrademarketing.kingdomcore.rules.MiningSettings mining = com.dominiontrademarketing.kingdomcore.rules.MiningSettings.DEFAULTS;
    private static com.dominiontrademarketing.kingdomcore.rules.BankSettings bank = com.dominiontrademarketing.kingdomcore.rules.BankSettings.DEFAULTS;
    private static com.dominiontrademarketing.kingdomcore.rules.WildSettings wild = com.dominiontrademarketing.kingdomcore.rules.WildSettings.DEFAULTS;
    private static com.dominiontrademarketing.kingdomcore.rules.CombatSettings combat = com.dominiontrademarketing.kingdomcore.rules.CombatSettings.DEFAULTS;
    private static com.dominiontrademarketing.kingdomcore.rules.LevelSettings levels = com.dominiontrademarketing.kingdomcore.rules.LevelSettings.DEFAULTS;
    private static Map<String, Chronicle> chronicles = Map.of();
    private static Map<String, com.dominiontrademarketing.kingdomcore.rules.CampLayout> camps = Map.of();

    private Definitions() {}

    public static Map<String, QuestDefinition> quests() { return quests; }
    public static Map<String, DungeonDefinition> dungeons() { return dungeons; }
    public static Map<String, CompanionDefinition> companions() { return companions; }
    /** Coin amounts from kingdom_settings/economy.json. */
    public static EconomySettings economy() { return economy; }
    /** Classes and their skill trees, in display order. */
    public static Map<String, ClassDefinition> classes() { return classes; }

    /** The base class {@code classId} belongs to (a spin-off's parent, or itself); "" stays "". Gear and kits go by this. */
    public static String family(String classId) {
        ClassDefinition c = classes.get(classId);
        return c == null ? classId : c.family();
    }

    /** Coin shops (kingdom_shops), by id. */
    public static Map<String, ShopDefinition> shops() { return shops; }
    /** Bosses for the bestiary (kingdom_bestiary), in display order. */
    public static Map<String, BestiaryEntry> bestiary() { return bestiary; }

    /** Rare bosses and world enemies for the bestiary (kingdom_bestiary with a category), in display order. */
    public static Map<String, BestiaryEntry> creatures() { return creatures; }
    /** Town service prices and party rules from kingdom_settings/town.json. */
    public static TownSettings town() { return town; }

    /** Clan kingdom prices and rules from kingdom_settings/kingdom.json. */
    public static KingdomSettings kingdom() { return kingdom; }
    /** Clan kingdom modules (kingdom_modules), in catalog order. */
    public static Map<String, ModuleDefinition> modules() { return modules; }
    /** Clan kingdom themes (kingdom_themes), in display order. */
    public static Map<String, ThemeDefinition> themes() { return themes; }
    /** Kingdom station recipes (kingdom_recipes), by id, in file order. */
    public static Map<String, StationRecipe> recipes() { return recipes; }
    /** What kingdom buildings produce, from kingdom_settings/production.json. */
    public static ProductionSettings production() { return production; }
    /** Rune and ward numbers, from kingdom_settings/gear_magic.json. */
    public static GearMagicSettings gearMagic() { return gearMagic; }
    /** Clan NPCs, wages, expeditions and training, from kingdom_settings/clan_npcs.json. */
    public static ClanNpcSettings clanNpcs() { return clanNpcs; }
    /** Monster raids on kingdoms, from kingdom_settings/raids.json. */
    public static RaidSettings raids() { return raids; }
    /** Fast travel costs, cooldown and warm-up, from kingdom_settings/travel.json. */
    public static TravelSettings travel() { return travel; }

    /** Daily contracts, from kingdom_settings/contracts.json. */
    public static com.dominiontrademarketing.kingdomcore.rules.ContractSettings contracts() { return contracts; }
    /** Random weapon rarities, perks and elements, from kingdom_settings/weapon_rolls.json. */
    public static com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings weaponRolls() { return weaponRolls; }
    /** Weapon salvage prices at the Blacksmith, from kingdom_settings/salvage.json. */
    public static com.dominiontrademarketing.kingdomcore.rules.SalvageSettings salvage() { return salvage; }
    /** Optional world events, from kingdom_settings/world_events.json. */
    public static com.dominiontrademarketing.kingdomcore.rules.WorldEventSettings worldEvents() { return worldEvents; }
    /** Townsfolk chatter lines, from kingdom_settings/chatter.json. */
    public static com.dominiontrademarketing.kingdomcore.rules.ChatterSettings chatter() { return chatter; }
    /** Titles and collections, from kingdom_settings/titles.json. */
    public static com.dominiontrademarketing.kingdomcore.rules.TitleSettings titles() { return titles; }
    /** Mining: Jeweler prices, gem cutting and the daily wanted list, from kingdom_settings/mining.json. */
    public static com.dominiontrademarketing.kingdomcore.rules.MiningSettings mining() { return mining; }
    /** The town bank: death coin loss, interest, Banker buttons, from kingdom_settings/bank.json. */
    public static com.dominiontrademarketing.kingdomcore.rules.BankSettings bank() { return bank; }
    /** Wild sites, their guards and loot, and the journal's pages, from kingdom_settings/wild.json. */
    public static com.dominiontrademarketing.kingdomcore.rules.WildSettings wild() { return wild; }
    /** Dodge, stagger, heavy attacks, skill combos and damage numbers, from kingdom_settings/combat.json. */
    public static com.dominiontrademarketing.kingdomcore.rules.CombatSettings combat() { return combat; }

    /** Player levels, from kingdom_settings/levels.json. */
    public static com.dominiontrademarketing.kingdomcore.rules.LevelSettings levels() { return levels; }
    /** Theme story chains for kingdoms (kingdom_chronicles), by theme id. */
    public static Map<String, Chronicle> chronicles() { return chronicles; }
    /** Raid war camps (kingdom_camps), by theme id. */
    public static Map<String, com.dominiontrademarketing.kingdomcore.rules.CampLayout> camps() { return camps; }

    /** Dungeon whose boss is {@code bossId} (a dungeon id like "naga"), if any. */
    public static DungeonDefinition dungeon(String id) { return dungeons.get(id); }

    public static void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new Loader<>("kingdom_quests", QuestDefinition::fromJson, m -> quests = m));
        event.addListener(new Loader<>("kingdom_dungeons", DungeonDefinition::fromJson, m -> dungeons = m));
        event.addListener(new Loader<>("kingdom_companions", CompanionDefinition::fromJson, m -> companions = m));
        event.addListener(new Loader<>("kingdom_classes", ClassDefinition::fromJson, m -> {
            Map<String, ClassDefinition> sorted = new LinkedHashMap<>();
            Map<String, ClassDefinition> resolved = ClassDefinition.resolve(m, msg -> KingdomCore.LOGGER.error("Bad class file: {}", msg));
            resolved.values().stream().sorted(java.util.Comparator.comparingInt(ClassDefinition::order)).forEach(c -> sorted.put(c.id(), c));
            classes = Collections.unmodifiableMap(sorted);
        }));
        event.addListener(new Loader<Object>("kingdom_settings", (id, json) -> switch (id) {
            case "economy" -> EconomySettings.fromJson(id, json);
            case "town" -> TownSettings.fromJson(id, json);
            case "kingdom" -> KingdomSettings.fromJson(id, json);
            case "production" -> ProductionSettings.fromJson(id, json);
            case "gear_magic" -> GearMagicSettings.fromJson(id, json);
            case "clan_npcs" -> ClanNpcSettings.fromJson(id, json);
            case "raids" -> RaidSettings.fromJson(id, json);
            case "travel" -> TravelSettings.fromJson(id, json);
            case "contracts" -> com.dominiontrademarketing.kingdomcore.rules.ContractSettings.fromJson(id, json);
            case "weapon_rolls" -> com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings.fromJson(id, json);
            case "salvage" -> com.dominiontrademarketing.kingdomcore.rules.SalvageSettings.fromJson(id, json);
            case "world_events" -> com.dominiontrademarketing.kingdomcore.rules.WorldEventSettings.fromJson(id, json);
            case "chatter" -> com.dominiontrademarketing.kingdomcore.rules.ChatterSettings.fromJson(id, json);
            case "titles" -> com.dominiontrademarketing.kingdomcore.rules.TitleSettings.fromJson(id, json);
            case "wild" -> com.dominiontrademarketing.kingdomcore.rules.WildSettings.fromJson(id, json);
            case "combat" -> com.dominiontrademarketing.kingdomcore.rules.CombatSettings.fromJson(id, json);
            case "levels" -> com.dominiontrademarketing.kingdomcore.rules.LevelSettings.fromJson(id, json);
            case "mining" -> com.dominiontrademarketing.kingdomcore.rules.MiningSettings.fromJson(id, json);
            case "bank" -> com.dominiontrademarketing.kingdomcore.rules.BankSettings.fromJson(id, json);
            default -> null;
        }, m -> {
            economy = m.get("economy") instanceof EconomySettings e ? e : EconomySettings.DEFAULTS;
            town = m.get("town") instanceof TownSettings t ? t : TownSettings.DEFAULTS;
            kingdom = m.get("kingdom") instanceof KingdomSettings k ? k : KingdomSettings.DEFAULTS;
            production = m.get("production") instanceof ProductionSettings p ? p : ProductionSettings.DEFAULTS;
            gearMagic = m.get("gear_magic") instanceof GearMagicSettings g ? g : GearMagicSettings.DEFAULTS;
            clanNpcs = m.get("clan_npcs") instanceof ClanNpcSettings n ? n : ClanNpcSettings.DEFAULTS;
            raids = m.get("raids") instanceof RaidSettings r ? r : RaidSettings.DEFAULTS;
            travel = m.get("travel") instanceof TravelSettings v ? v : TravelSettings.DEFAULTS;
            contracts = m.get("contracts") instanceof com.dominiontrademarketing.kingdomcore.rules.ContractSettings c
                    ? c : com.dominiontrademarketing.kingdomcore.rules.ContractSettings.DEFAULTS;
            weaponRolls = m.get("weapon_rolls") instanceof com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings w ? w
                    : com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings.DEFAULTS;
            salvage = m.get("salvage") instanceof com.dominiontrademarketing.kingdomcore.rules.SalvageSettings sv ? sv : com.dominiontrademarketing.kingdomcore.rules.SalvageSettings.DEFAULTS;
            worldEvents = m.get("world_events") instanceof com.dominiontrademarketing.kingdomcore.rules.WorldEventSettings we ? we : com.dominiontrademarketing.kingdomcore.rules.WorldEventSettings.DEFAULTS;
            chatter = m.get("chatter") instanceof com.dominiontrademarketing.kingdomcore.rules.ChatterSettings ch ? ch : com.dominiontrademarketing.kingdomcore.rules.ChatterSettings.DEFAULTS;
            titles = m.get("titles") instanceof com.dominiontrademarketing.kingdomcore.rules.TitleSettings ti ? ti : com.dominiontrademarketing.kingdomcore.rules.TitleSettings.DEFAULTS;
            wild = m.get("wild") instanceof com.dominiontrademarketing.kingdomcore.rules.WildSettings wi ? wi : com.dominiontrademarketing.kingdomcore.rules.WildSettings.DEFAULTS;
            combat = m.get("combat") instanceof com.dominiontrademarketing.kingdomcore.rules.CombatSettings cb ? cb : com.dominiontrademarketing.kingdomcore.rules.CombatSettings.DEFAULTS;
            levels = m.get("levels") instanceof com.dominiontrademarketing.kingdomcore.rules.LevelSettings lv ? lv : com.dominiontrademarketing.kingdomcore.rules.LevelSettings.DEFAULTS;
            mining = m.get("mining") instanceof com.dominiontrademarketing.kingdomcore.rules.MiningSettings mn ? mn : com.dominiontrademarketing.kingdomcore.rules.MiningSettings.DEFAULTS;
            bank = m.get("bank") instanceof com.dominiontrademarketing.kingdomcore.rules.BankSettings bk ? bk : com.dominiontrademarketing.kingdomcore.rules.BankSettings.DEFAULTS;
        }));
        event.addListener(new Loader<>("kingdom_chronicles", Chronicle::fromJson, m -> chronicles = m));
        event.addListener(new Loader<>("kingdom_camps", com.dominiontrademarketing.kingdomcore.rules.CampLayout::fromJson, m -> camps = m));
        event.addListener(new Loader<>("kingdom_recipes", StationRecipe::listFromJson, m -> {
            Map<String, StationRecipe> all = new LinkedHashMap<>();
            m.keySet().stream().sorted().forEach(file -> m.get(file).forEach(r -> all.put(r.id(), r)));
            recipes = Collections.unmodifiableMap(all);
        }));
        event.addListener(new Loader<>("kingdom_modules", ModuleDefinition::fromJson, m -> {
            Map<String, ModuleDefinition> sorted = new LinkedHashMap<>();
            m.values().stream().sorted(java.util.Comparator.comparingInt(ModuleDefinition::order)).forEach(d -> sorted.put(d.id(), d));
            modules = Collections.unmodifiableMap(sorted);
        }));
        event.addListener(new Loader<>("kingdom_themes", ThemeDefinition::fromJson, m -> {
            Map<String, ThemeDefinition> sorted = new LinkedHashMap<>();
            m.values().stream().sorted(java.util.Comparator.comparingInt(ThemeDefinition::order)).forEach(d -> sorted.put(d.id(), d));
            themes = Collections.unmodifiableMap(sorted);
        }));
        event.addListener(new Loader<>("kingdom_shops", ShopDefinition::fromJson, m -> shops = m));
        event.addListener(new Loader<>("kingdom_bestiary", BestiaryEntry::fromJson, m -> {
            Map<String, BestiaryEntry> bosses = new LinkedHashMap<>();
            Map<String, BestiaryEntry> others = new LinkedHashMap<>();
            m.values().stream().sorted(java.util.Comparator.comparingInt(BestiaryEntry::order))
                    .forEach(b -> (b.isBoss() ? bosses : others).put(b.id(), b));
            bestiary = Collections.unmodifiableMap(bosses);
            creatures = Collections.unmodifiableMap(others);
        }));
    }

    private static final class Loader<T> extends SimpleJsonResourceReloadListener {
        private final String folder;
        private final BiFunction<String, JsonObject, T> parser;
        private final Consumer<Map<String, T>> sink;

        Loader(String folder, BiFunction<String, JsonObject, T> parser, Consumer<Map<String, T>> sink) {
            super(new Gson(), folder);
            this.folder = folder;
            this.parser = parser;
            this.sink = sink;
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager resourceManager, ProfilerFiller profiler) {
            Map<String, T> result = new LinkedHashMap<>();
            for (Map.Entry<ResourceLocation, JsonElement> e : new TreeMap<>(files).entrySet()) {
                String id = e.getKey().getPath();
                try {
                    T parsed = parser.apply(id, e.getValue().getAsJsonObject());
                    if (parsed != null) result.put(id, parsed);
                } catch (RuntimeException ex) {
                    KingdomCore.LOGGER.error("Bad Kingdom Core file {}/{}: {}", folder, e.getKey(), ex.getMessage());
                }
            }
            sink.accept(Collections.unmodifiableMap(result));
            KingdomCore.LOGGER.info("Kingdom Core loaded {} {}: {}", result.size(), folder, result.keySet());
        }
    }
}
