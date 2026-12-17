package com.dominiontrademarketing.kingdomcore.gear;

import java.util.stream.Stream;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.kingdom.KingdomStations;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Smithing table upgrade to the next gear tier; same JSON fields as minecraft:smithing_transform. A socketed rune stores
 * the item's stats on the stack, so the vanilla recipe would leave an upgraded piece with its old stats. This one keeps
 * enchantments, wear, name and rune, and takes the stats from the new item.
 */
public record GearUpgradeRecipe(Ingredient template, Ingredient base, Ingredient addition, ItemStack result) implements SmithingRecipe {
    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS = DeferredRegister.create(Registries.RECIPE_SERIALIZER, KingdomCore.MODID);
    private static final DeferredHolder<RecipeSerializer<?>, Serializer> SERIALIZER = SERIALIZERS.register("gear_upgrade", Serializer::new);

    static void register(IEventBus modBus) {
        SERIALIZERS.register(modBus);
    }

    @Override
    public boolean matches(SmithingRecipeInput input, Level level) {
        return template.test(input.template()) && base.test(input.base()) && addition.test(input.addition());
    }

    @Override
    public ItemStack assemble(SmithingRecipeInput input, HolderLookup.Provider registries) {
        ItemStack out = input.base().transmuteCopy(result.getItem(), result.getCount());
        out.applyComponents(result.getComponentsPatch());
        String rune = KingdomStations.socketedRune(out);
        if (rune != null) {
            out.set(DataComponents.ATTRIBUTE_MODIFIERS,
                    out.getItem().components().getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY));
            KingdomStations.applyRune(out, rune);
        }
        // a rolled weapon keeps its roll, but its name must follow the new item
        WeaponRolls.refreshName(out);
        return out;
    }

    @Override
    public ItemStack getResultItem(HolderLookup.Provider registries) {
        return result;
    }

    @Override
    public boolean isTemplateIngredient(ItemStack stack) {
        return template.test(stack);
    }

    @Override
    public boolean isBaseIngredient(ItemStack stack) {
        return base.test(stack);
    }

    @Override
    public boolean isAdditionIngredient(ItemStack stack) {
        return addition.test(stack);
    }

    @Override
    public boolean isIncomplete() {
        return Stream.of(template, base, addition).anyMatch(Ingredient::hasNoItems);
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return SERIALIZER.get();
    }

    public static final class Serializer implements RecipeSerializer<GearUpgradeRecipe> {
        private static final MapCodec<GearUpgradeRecipe> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Ingredient.CODEC.fieldOf("template").forGetter(GearUpgradeRecipe::template),
                Ingredient.CODEC.fieldOf("base").forGetter(GearUpgradeRecipe::base),
                Ingredient.CODEC.fieldOf("addition").forGetter(GearUpgradeRecipe::addition),
                ItemStack.STRICT_CODEC.fieldOf("result").forGetter(GearUpgradeRecipe::result)).apply(i, GearUpgradeRecipe::new));
        private static final StreamCodec<RegistryFriendlyByteBuf, GearUpgradeRecipe> STREAM_CODEC = StreamCodec.composite(
                Ingredient.CONTENTS_STREAM_CODEC, GearUpgradeRecipe::template,
                Ingredient.CONTENTS_STREAM_CODEC, GearUpgradeRecipe::base,
                Ingredient.CONTENTS_STREAM_CODEC, GearUpgradeRecipe::addition,
                ItemStack.STREAM_CODEC, GearUpgradeRecipe::result, GearUpgradeRecipe::new);

        @Override
        public MapCodec<GearUpgradeRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, GearUpgradeRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }
}
