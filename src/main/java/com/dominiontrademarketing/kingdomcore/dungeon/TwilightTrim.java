package com.dominiontrademarketing.kingdomcore.dungeon;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * Twilight Forest is only here for its bosses (person 2026-12-18: "tons of items from it that are useless ... find a
 * use for whatever is in the mod, or trim it down into just the bosses"). Its boss loot tables are overridden in
 * data/twilightforest/loot_table/entities so each boss gives the alloy part for its gear tier, a little food and its
 * trophy; every Twilight Forest gear recipe is switched off (data/twilightforest/recipe/equipment) so our gear ladder
 * is the only gear path. This class keeps trophies a keepsake: one per boss per player, on the first clear.
 */
public final class TwilightTrim {
    private TwilightTrim() {}

    /** Whether a boss loot item is a trophy (the placeable boss head). */
    public static boolean isTrophy(ItemStack stack) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return (id.getNamespace().equals("twilightforest") || id.getNamespace().equals("kingdom_core")) && id.getPath().endsWith("_trophy");
    }

    /** Drops the trophy from a repeat clear, so bags don't fill with heads. */
    public static List<ItemStack> forClear(List<ItemStack> loot, boolean firstClear) {
        if (firstClear) return loot;
        List<ItemStack> out = new ArrayList<>(loot.size());
        for (ItemStack s : loot) if (!isTrophy(s)) out.add(s);
        return out;
    }

    /** Twilight Forest gear: anything of theirs that wears out (armor, tools, scepters, bows, shields). */
    static boolean isTwilightGear(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals("twilightforest")
                && stack.has(DataComponents.MAX_DAMAGE);
    }

    /**
     * Boot check: no gate boss drops Twilight Forest gear, every boss still drops something and its trophy, repeat
     * clears drop no trophy, and no recipe makes Twilight Forest gear.
     */
    public static String selfTest(MinecraftServer server) {
        ServerLevel level = server.overworld();
        var fake = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        List<String> bad = new ArrayList<>();
        int bosses = 0;
        for (DungeonDefinition def : Definitions.dungeons().values()) {
            EntityType<?> type = EntityType.byString(def.boss()).orElse(null);
            if (type == null) { bad.add(def.id() + " boss type missing"); continue; }
            Entity e = type.create(level);
            if (!(e instanceof LivingEntity boss)) { bad.add(def.id() + " boss not living"); continue; }
            bosses++;
            for (int i = 0; i < 20; i++) {
                List<ItemStack> loot = BossLoot.roll(level, boss, level.damageSources().playerAttack(fake), fake, def.bossCount());
                if (loot.isEmpty()) bad.add(def.id() + " dropped nothing");
                if (loot.stream().noneMatch(TwilightTrim::isTrophy)) bad.add(def.id() + " no trophy");
                if (forClear(loot, false).stream().anyMatch(TwilightTrim::isTrophy)) bad.add(def.id() + " trophy on a repeat clear");
                if (forClear(loot, false).isEmpty()) bad.add(def.id() + " repeat clear gives nothing");
                for (ItemStack s : loot) if (isTwilightGear(s)) bad.add(def.id() + " dropped " + BuiltInRegistries.ITEM.getKey(s.getItem()));
                int total = loot.stream().mapToInt(ItemStack::getCount).sum();
                if (total > 24) bad.add(def.id() + " dropped " + total + " items (too many)");
                if (!bad.isEmpty()) break;
            }
            e.discard();
        }
        int gearRecipes = 0;
        for (var holder : server.getRecipeManager().getRecipes()) {
            // Crafting is how gear is made from parts; Twilight's smithing recipes only re-tune gear you'd already have.
            if (holder.value().getType() != net.minecraft.world.item.crafting.RecipeType.CRAFTING) continue;
            ItemStack out;
            try {
                out = holder.value().getResultItem(server.registryAccess());
            } catch (RuntimeException ex) {
                continue; // special recipes (repairs, map cloning) have no fixed result
            }
            if (!out.isEmpty() && isTwilightGear(out)) {
                gearRecipes++;
                if (gearRecipes <= 3) bad.add("recipe " + holder.id() + " makes " + BuiltInRegistries.ITEM.getKey(out.getItem()));
            }
        }
        boolean fieryIngot = server.getRecipeManager().byKey(ResourceLocation.fromNamespaceAndPath("twilightforest", "equipment/fiery_ingot_crafting")).isPresent();
        if (!fieryIngot) bad.add("fiery ingot recipe (alloy part) is gone");
        if (bosses < 8) bad.add("only " + bosses + " gate bosses");
        return bad.isEmpty() ? "OK " + bosses + " bosses, no Twilight gear in loot or recipes" : "FAIL " + String.join("; ", bad);
    }
}
