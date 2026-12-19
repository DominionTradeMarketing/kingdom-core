package com.dominiontrademarketing.kingdomcore.gear;

import java.util.List;
import java.util.Locale;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/** Client only: gear tooltips and the bow's draw animation. */
final class GearClient {
    private GearClient() {}

    static void init(IEventBus modBus) {
        modBus.addListener(GearClient::onSetup);
        NeoForge.EVENT_BUS.addListener(GearClient::onTooltip);
    }

    private static void onSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            for (Item item : Gear.items()) {
                if (!(item instanceof GearWeapons.Bow)) continue;
                ItemProperties.register(item, ResourceLocation.withDefaultNamespace("pull"), (stack, level, entity, seed) ->
                        entity == null || entity.getUseItem() != stack ? 0f : entity instanceof net.minecraft.world.entity.player.Player pl
                                ? com.dominiontrademarketing.kingdomcore.client.RangedFeelClient.pull(pl, stack.getUseDuration(entity) - entity.getUseItemRemainingTicks())
                                : (stack.getUseDuration(entity) - entity.getUseItemRemainingTicks()) / 20f);
                ItemProperties.register(item, ResourceLocation.withDefaultNamespace("pulling"), (stack, level, entity, seed) ->
                        entity != null && entity.isUsingItem() && entity.getUseItem() == stack ? 1f : 0f);
            }
        });
    }

    private static void onTooltip(ItemTooltipEvent event) {
        GearDefinition def = Gear.of(event.getItemStack());
        if (def == null) return;
        String cls = def.classId().substring(0, 1).toUpperCase(Locale.ROOT) + def.classId().substring(1);
        List<Component> lines = new java.util.ArrayList<>();
        var ladder = GearTiers.ladder();
        lines.add(Component.literal(cls + " gear · Tier " + def.tier() + " of " + ladder.top()).withStyle(ChatFormatting.GOLD));
        var tier = ladder.tier(def.tier());
        if (tier != null && def.tier() > 1) {
            String need = "Needs Lv " + tier.level() + (tier.bossName().isEmpty() ? "" : " and " + tier.bossName() + " beaten");
            int mine = com.dominiontrademarketing.kingdomcore.client.ClientState.gearTier();
            boolean ok = mine >= def.tier();
            lines.add(Component.literal((ok ? "\u2714 " : "\u2716 ") + need + (ok ? "" : event.getItemStack().getItem() instanceof ArmorItem
                    ? " (can't be worn yet)" : " (hits like your tier " + Math.max(1, mine) + " until then)"))
                    .withStyle(ok ? ChatFormatting.DARK_GREEN : ChatFormatting.RED));
        }
        if (event.getItemStack().getItem() instanceof ArmorItem) {
            int worn = event.getEntity() == null ? 0 : Gear.worn(event.getEntity(), def);
            lines.add(Component.literal("Full set (" + worn + "/4), " + cls + " only:").withStyle(ChatFormatting.GRAY));
            lines.add(Component.literal(" " + def.bonus().text()).withStyle(worn == 4 ? ChatFormatting.GREEN : ChatFormatting.DARK_GRAY));
        } else {
            GearDefinition.Weapon w = def.weapon();
            if (w.boltDamage() > 0) lines.add(Component.literal("Right-click (hold to keep casting): magic bolt, " + number(w.boltDamage()) + " damage, every 4th hit bursts (" + cls + " only)").withStyle(ChatFormatting.GRAY));
            if (w.skillBonus() > 0) lines.add(Component.literal("+" + percent(w.skillBonus()) + " skill damage (" + cls + " only)").withStyle(ChatFormatting.GRAY));
            if (w.arrowBonus() > 0) lines.add(Component.literal("+" + percent(w.arrowBonus()) + " arrow damage").withStyle(ChatFormatting.GRAY));
        }
        upgradeHint(event.getItemStack(), lines);
        event.getToolTip().addAll(Math.min(1, event.getToolTip().size()), lines);
    }

    /** Smithing upgrades aren't in the recipe book, so the item itself says what it can become. */
    private static void upgradeHint(ItemStack stack, List<Component> lines) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        for (var holder : level.getRecipeManager().getAllRecipesFor(RecipeType.SMITHING)) {
            if (!(holder.value() instanceof GearUpgradeRecipe r) || !r.base().test(stack)) continue;
            lines.add(Component.literal("Next tier, forged by the Blacksmith:").withStyle(ChatFormatting.GRAY));
            lines.add(Component.literal(" ").append(name(r.template())).append(" + ").append(name(r.addition()))
                    .append(" = ").append(r.result().getHoverName()).withStyle(ChatFormatting.DARK_GRAY));
            return;
        }
    }

    private static Component name(Ingredient ingredient) {
        ItemStack[] items = ingredient.getItems();
        return items.length == 0 ? Component.literal("?") : items[0].getHoverName();
    }

    private static String percent(float share) {
        return Math.round(share * 100) + "%";
    }

    private static String number(float f) {
        return f == Math.round(f) ? String.valueOf(Math.round(f)) : String.valueOf(f);
    }
}
