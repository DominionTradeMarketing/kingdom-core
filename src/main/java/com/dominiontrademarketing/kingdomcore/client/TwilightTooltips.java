package com.dominiontrademarketing.kingdomcore.client;

import java.util.Map;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * Client only: says what each Twilight Forest item that still drops is for, so boss loot never looks like junk
 * (person 2026-12-18: "tons of items from it that are useless"). See dungeon/TwilightTrim for what drops.
 */
public final class TwilightTooltips {
    private TwilightTooltips() {}

    private static final String ALLOY = "The Blacksmith or your kingdom's Forge makes it.";

    /** Item path (twilightforest namespace) -> what it's for. */
    private static final Map<String, String> USES = Map.ofEntries(
            Map.entry("naga_scale", "Alloy part: Naga Steel (gear tier 3). " + ALLOY),
            Map.entry("exanimate_essence", "Alloy part: Lichbound Silver (gear tier 4). " + ALLOY),
            Map.entry("fiery_blood", "Alloy part: Hydrafire Bronze (gear tier 6). " + ALLOY + " Or craft with an iron ingot into a Fiery Ingot."),
            Map.entry("fiery_ingot", "Alloy part: Hydrafire Bronze (gear tier 6). " + ALLOY),
            Map.entry("carminite", "Alloy part: Ghastglass Steel (gear tier 8). " + ALLOY),
            Map.entry("fiery_tears", "Alloy part: Ghastglass Steel (gear tier 8). " + ALLOY),
            Map.entry("alpha_yeti_fur", "Alloy part: Frostforged Steel (gear tier 9). " + ALLOY),
            Map.entry("arctic_fur", "Apothecary: Frost Ward."),
            Map.entry("torchberries", "Apothecary: Fire Ward."),
            Map.entry("liveroot", "Apothecary: Poison Ward."),
            Map.entry("raven_feather", "Apothecary: Shadow Ward."),
            Map.entry("hydra_chop", "Food: heals you."),
            Map.entry("meef_stroganoff", "Food: heals you."));

    public static void init() {
        NeoForge.EVENT_BUS.addListener(TwilightTooltips::onTooltip);
    }

    private static void onTooltip(ItemTooltipEvent event) {
        var id = BuiltInRegistries.ITEM.getKey(event.getItemStack().getItem());
        if (!id.getNamespace().equals("twilightforest")) return;
        String use = USES.get(id.getPath());
        if (use == null && id.getPath().endsWith("_trophy")) {
            use = "Boss trophy, one per first clear. Place it, or craft it with paper into a banner pattern for your clan banner.";
        }
        if (use == null) return;
        event.getToolTip().add(Math.min(1, event.getToolTip().size()), Component.literal(use).withStyle(ChatFormatting.GOLD));
    }
}
