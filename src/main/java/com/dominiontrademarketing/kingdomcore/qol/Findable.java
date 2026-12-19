package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.gear.GearUpgradeRecipe;
import com.dominiontrademarketing.kingdomcore.kingdom.ModuleBlocks;
import com.dominiontrademarketing.kingdomcore.npc.GearPath;
import com.dominiontrademarketing.kingdomcore.registry.ModEnemies;
import com.dominiontrademarketing.kingdomcore.rules.BestiaryEntry;
import com.dominiontrademarketing.kingdomcore.rules.ModuleDefinition;
import com.dominiontrademarketing.kingdomcore.rules.RaidSettings;
import com.dominiontrademarketing.kingdomcore.rules.ShopDefinition;
import com.dominiontrademarketing.kingdomcore.rules.ThemeDefinition;
import com.dominiontrademarketing.kingdomcore.rules.StationRecipe;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * Boot check: nothing a player needs may be hidden or left to luck. A mage once spent an hour looking for Gloom
 * Gel (2026-12-18): its slime only lived in unlit caves below Y 40 and dropped nothing a third of the time, and
 * the game never said where. The person's rule after that: "make sure this never happens again with any mob or quest".
 * <ul>
 * <li><b>Every world enemy can be met:</b> it has wild spawn rules, sits on some biome's spawn list, and has a
 * bestiary page that says where it lives.</li>
 * <li><b>Every enemy drop that a recipe needs is reliable:</b> some wild enemy drops it on every kill by a player
 * (unless it can also be crafted or bought), and the gear path can say who drops it and where they live.
 * Recipes here means crafting, gear upgrades, kingdom station recipes, building costs at every level and
 * kingdom tier upgrades (hiring costs coins only).</li>
 * <li><b>Kingdom data is real:</b> every raid creature and raid reward exists.</li>
 * </ul>
 * Quest and contract targets have their own check (the "quest guidance" part of the gameplay self test), and quest
 * hand-ins always drop while a player still needs them (quest/QuestManager).
 */
public final class Findable {
    /** Kills rolled per enemy. A needed drop must show up in every one. */
    public static final int ROLLS = 40;

    private Findable() {}

    public static String selfTest(ServerLevel level, ServerPlayer hero) {
        List<String> bad = new ArrayList<>();
        var server = level.getServer();

        // Our enemies on any biome's spawn list.
        Set<EntityType<?>> listed = new LinkedHashSet<>();
        for (var biome : server.registryAccess().registryOrThrow(Registries.BIOME)) {
            for (var d : biome.getMobSettings().getMobs(MobCategory.MONSTER).unwrap()) {
                if (d.getWeight().asInt() > 0) listed.add(d.type);
            }
        }
        Map<String, BestiaryEntry> pages = new HashMap<>();
        for (BestiaryEntry e : Definitions.creatures().values()) pages.put(e.entity(), e);

        // How many of ROLLS kills by a player drop each item, per wild enemy.
        Map<Item, Map<String, Integer>> rates = new LinkedHashMap<>();
        int enemies = 0;
        for (var holder : ModEnemies.all()) {
            EntityType<?> type = holder.get();
            ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            String id = key.getPath();
            enemies++;
            if (EnemySpawns.info(type) == null) bad.add(id + " has no wild spawn rules");
            if (!listed.contains(type)) bad.add(id + " is on no biome's spawn list");
            BestiaryEntry page = pages.get(key.toString());
            if (page == null || page.where().isBlank()) bad.add(id + " has no bestiary page that says where it lives");
            LootTable table = server.reloadableRegistries().getLootTable(type.getDefaultLootTable());
            for (int i = 0; i < ROLLS; i++) {
                Set<Item> got = new LinkedHashSet<>();
                try {
                    for (ItemStack s : table.getRandomItems(LeanLoot.params(level, hero, true))) got.add(s.getItem());
                } catch (RuntimeException e) {
                    bad.add(id + " loot can't roll: " + e.getMessage());
                    break;
                }
                for (Item item : got) rates.computeIfAbsent(item, k -> new LinkedHashMap<>()).merge(id, 1, Integer::sum);
            }
        }

        // What recipes take, and what can be made or bought instead of hunted.
        Map<Item, String> needed = new LinkedHashMap<>();
        Set<Item> made = new LinkedHashSet<>();
        for (RecipeHolder<?> holder : server.getRecipeManager().getRecipes()) {
            if (!holder.id().getNamespace().equals(KingdomCore.MODID)) continue;
            Recipe<?> r = holder.value();
            made.add(r.getResultItem(server.registryAccess()).getItem());
            String name = holder.id().getPath();
            if (r instanceof GearUpgradeRecipe up) {
                need(needed, up.base(), name);
                need(needed, up.addition(), name);
                need(needed, up.template(), name);
            } else {
                for (Ingredient ing : r.getIngredients()) need(needed, ing, name);
            }
        }
        for (StationRecipe r : Definitions.recipes().values()) {
            made.add(item(r.output()));
            for (String in : r.inputs().keySet()) needed.putIfAbsent(item(in), r.id());
        }
        for (ShopDefinition shop : Definitions.shops().values()) {
            for (ShopDefinition.Entry e : shop.entries()) made.add(item(e.item()));
        }
        // Kingdom costs: what buildings take at every level (hiring costs coins only), and what raids bring and pay.

        List<ThemeDefinition> themes = new ArrayList<>(Definitions.themes().values());
        themes.add(null); // plain item ids, no theme roles
        for (ThemeDefinition theme : themes) {
            for (ModuleDefinition m : Definitions.modules().values()) {
                for (ModuleDefinition.Cost c : m.costs()) {
                    for (String id : ModuleBlocks.materials(c.materials(), theme).keySet()) needed.putIfAbsent(item(id), "building " + m.id());
                }
            }
        }
        for (int tier = 0; tier <= 5; tier++) {
            for (String id : ModuleBlocks.materials(Definitions.kingdom().materialsFor(tier), null).keySet()) needed.putIfAbsent(item(id), "kingdom tier " + tier);
        }
        for (RaidSettings.Raiders r : Definitions.raids().raiders().values()) {
            List<String> mobs = new ArrayList<>(r.wave().keySet());
            if (!r.captain().isEmpty()) mobs.add(r.captain());
            for (String id : mobs) {
                ResourceLocation rl = ResourceLocation.tryParse(id);
                if (rl == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) bad.add("raid " + r.theme() + " sends " + id + ", which isn't a creature");
            }
            for (String id : r.loot().keySet()) {
                if (item(id) == Items.AIR) bad.add("raid " + r.theme() + " pays " + id + ", which isn't an item");
            }
        }
        needed.remove(Items.AIR);

        int parts = 0;
        for (Map.Entry<Item, String> e : needed.entrySet()) {
            Item item = e.getKey();
            Map<String, Integer> from = rates.get(item);
            if (from == null || made.contains(item)) continue; // not an enemy drop, or it can be made or bought
            if (!BuiltInRegistries.ITEM.getKey(item).getNamespace().equals(KingdomCore.MODID)) continue; // bones, string: many sources
            parts++;
            String name = GearPath.name(item);
            if (from.values().stream().noneMatch(n -> n == ROLLS)) {
                bad.add(name + " (for " + e.getValue() + ") is left to luck: of " + ROLLS + " kills it dropped " + from);
            }
            String where = GearPath.where(item);
            if (where.isBlank()) bad.add(name + " (for " + e.getValue() + "): the gear path can't say who drops it");
            else if (GearPath.dropper(item) != null && !where.contains("blocks from town")) bad.add(name + ": '" + where + "' doesn't say where to look");
        }
        if (enemies < 30) bad.add("only " + enemies + " enemies checked");
        if (parts < 5) bad.add("only " + parts + " needed enemy drops checked");
        return bad.isEmpty() ? "OK " + enemies + " enemies, " + parts + " needed drops, " + ROLLS + " kills each"
                : "FAIL " + bad.subList(0, Math.min(25, bad.size()));
    }

    private static void need(Map<Item, String> needed, Ingredient ing, String recipe) {
        if (ing.isEmpty()) return;
        ItemStack[] options = ing.getItems();
        // Only single-item ingredients: a tag (any plank) is never one rare drop.
        if (options.length == 1) needed.putIfAbsent(options[0].getItem(), recipe);
    }

    private static Item item(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? Items.AIR : BuiltInRegistries.ITEM.getOptional(rl).orElse(Items.AIR);
    }
}
