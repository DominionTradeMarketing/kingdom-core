package com.dominiontrademarketing.kingdomcore.gear;

import java.util.List;
import java.util.Locale;

import com.dominiontrademarketing.kingdomcore.rules.StatCompare;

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
        // lowest: runs after every other tooltip line is in, so the stats sit right under the name
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, GearClient::onStatsTooltip);
        NeoForge.EVENT_BUS.addListener(GearClient::onSkipAttributes);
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
            // the numbers (bolt, skill and arrow damage) are in the stat block above
            if (w.boltDamage() > 0) lines.add(Component.literal("Right-click (hold to keep casting): magic bolt, every 4th hit bursts (" + cls + " only)").withStyle(ChatFormatting.GRAY));
        }
        upgradeHint(event.getItemStack(), lines);
        event.getToolTip().addAll(Math.min(1, event.getToolTip().size()), lines);
    }

    // ------------------------------------------------------------ real stats and the better/worse check

    /** The viewer for tooltip numbers: this player's class family and top gear tier. */
    static ItemStats.Viewer viewer() {
        return new ItemStats.Viewer(com.dominiontrademarketing.kingdomcore.client.ClientState.family(),
                Math.max(1, com.dominiontrademarketing.kingdomcore.client.ClientState.gearTier()));
    }

    /** Our stat block replaces vanilla's "When in Main Hand: ..." lines (it lists every attribute too). */
    private static void onSkipAttributes(net.neoforged.neoforge.client.event.GatherSkippedAttributeTooltipsEvent event) {
        if (ItemStats.kind(event.getStack()) != ItemStats.Kind.NONE) event.setSkipAll(true);
    }

    /**
     * Every weapon and armor piece: a verdict line against the item it would replace ("▲ Upgrade: +22% damage per
     * second vs your Greenwood Longbow"), then each stat with a green ▲ or red ▼ change, like Diablo 4 and Borderlands.
     */
    private static void onStatsTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (ItemStats.kind(stack) == ItemStats.Kind.NONE) return;
        net.minecraft.world.entity.player.Player player = event.getEntity();
        ItemStats.Viewer v = viewer();
        List<StatCompare.Stat> mine = ItemStats.stats(stack, v);
        if (mine.isEmpty()) return;
        // the item you use right now is what others are measured against, so it gets no arrows of its own
        ItemStack rival = ItemStats.inUse(stack, player) ? ItemStack.EMPTY : ItemStats.rival(stack, player, v);
        StatCompare.Result r = StatCompare.compare(mine, rival.isEmpty() ? null : ItemStats.stats(rival, v));
        List<Component> lines = new java.util.ArrayList<>();
        if (ItemStats.inUse(stack, player)) {
            lines.add(Component.literal("\u2714 " + (stack.getItem() instanceof ArmorItem ? "Wearing this" : "Your current " + ItemStats.kindName(stack)))
                    .withStyle(ChatFormatting.GRAY));
        } else if (r.verdict() != StatCompare.Verdict.NOTHING_TO_COMPARE) {
            lines.add(Component.literal(StatCompare.verdictText(r, rival.getHoverName().getString())).withStyle(switch (r.verdict()) {
                case UPGRADE -> ChatFormatting.GREEN;
                case DOWNGRADE -> ChatFormatting.RED;
                default -> ChatFormatting.YELLOW;
            }));
        } else if (player != null) {
            lines.add(Component.literal("No " + ItemStats.kindName(stack) + " of yours to compare with").withStyle(ChatFormatting.DARK_GRAY));
        }
        for (StatCompare.Line l : r.lines()) lines.add(statLine(l));
        if (GearTiers.scale(v.allowedTier(), stack) < 1) {
            lines.add(Component.literal(" Numbers are what it does for you now (your tier " + v.allowedTier() + " cap)")
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
        hideRollNumbers(stack, event.getToolTip());
        event.getToolTip().addAll(Math.min(1, event.getToolTip().size()), lines);
    }

    private static Component statLine(StatCompare.Line l) {
        StatCompare.Stat st = l.stat();
        var line = Component.literal(" " + st.label() + ": ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(st.shown()).withStyle(st.main() ? ChatFormatting.GOLD : ChatFormatting.WHITE));
        String arrow = StatCompare.arrow(l);
        if (!arrow.isEmpty()) {
            line.append(Component.literal("  " + arrow).withStyle(l.better() ? ChatFormatting.GREEN : ChatFormatting.RED));
        }
        return line;
    }

    /** A roll's "+12% damage", crit and life steal lore lines are in the stat block now; its rarity and element stay. */
    private static void hideRollNumbers(ItemStack stack, List<Component> tip) {
        if (WeaponRolls.roll(stack) == null) return;
        tip.removeIf(c -> WeaponRolls.isNumberLore(c.getString()));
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
}
