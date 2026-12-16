package com.dominiontrademarketing.kingdomcore.data;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.Consumer;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.rules.CompanionDefinition;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;
import com.dominiontrademarketing.kingdomcore.rules.QuestDefinition;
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

    private Definitions() {}

    public static Map<String, QuestDefinition> quests() { return quests; }
    public static Map<String, DungeonDefinition> dungeons() { return dungeons; }
    public static Map<String, CompanionDefinition> companions() { return companions; }

    /** Dungeon whose boss is {@code bossId} (a dungeon id like "naga"), if any. */
    public static DungeonDefinition dungeon(String id) { return dungeons.get(id); }

    public static void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new Loader<>("kingdom_quests", QuestDefinition::fromJson, m -> quests = m));
        event.addListener(new Loader<>("kingdom_dungeons", DungeonDefinition::fromJson, m -> dungeons = m));
        event.addListener(new Loader<>("kingdom_companions", CompanionDefinition::fromJson, m -> companions = m));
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
                    result.put(id, parser.apply(id, e.getValue().getAsJsonObject()));
                } catch (RuntimeException ex) {
                    KingdomCore.LOGGER.error("Bad Kingdom Core file {}/{}: {}", folder, e.getKey(), ex.getMessage());
                }
            }
            sink.accept(Collections.unmodifiableMap(result));
            KingdomCore.LOGGER.info("Kingdom Core loaded {} {}: {}", result.size(), folder, result.keySet());
        }
    }
}
