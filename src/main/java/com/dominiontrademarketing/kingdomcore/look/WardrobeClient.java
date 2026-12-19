package com.dominiontrademarketing.kingdomcore.look;

import java.util.HashMap;
import java.util.Map;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.client.ClientState;
import com.dominiontrademarketing.kingdomcore.look.Costumes.Costume;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;

/**
 * Client half of {@link Wardrobe}: what each player shows instead of their armor. The HUD sync carries everyone's
 * choice ("looks": player name to "costume id|hidden bits"); the armor layer asks {@link #override} before it draws a
 * piece (mixin/client/ArmorLayerWardrobeMixin), so a hidden piece is skipped and a costume piece is drawn in its
 * place, with or without armor under it. Costume pieces are drawn the way {@link GearLookClient} draws gear looks.
 */
public final class WardrobeClient {
    /** What one player shows: a costume (or null for their armor) and which pieces are hidden. */
    public record Look(@Nullable Costume costume, int hidden) {
        public boolean hides(EquipmentSlot slot) {
            int i = Costumes.index(slot);
            return i >= 0 && (hidden & (1 << i)) != 0;
        }
    }

    private static final Map<String, Look> PARSED = new HashMap<>();
    private static final Map<String, ItemStack> STAND_INS = new HashMap<>();
    /** For the agent play test: costume pieces drawn and armor pieces skipped as hidden since the game started. */
    private static int costumeDrawn = 0;
    private static int hiddenSkipped = 0;

    /** While the Wardrobe screen draws its "this is you" pane: the look to show on the local player instead. */
    @Nullable
    private static Look preview;

    private WardrobeClient() {}

    /**
     * Draws the local player as they would look with this costume (null = their armor) and these pieces hidden, for the
     * Wardrobe screen's preview: picking a costume shows it at once, with no trip to the server.
     */
    public static void drawPreview(@Nullable Costume costume, int hidden, Runnable draw) {
        preview = new Look(costume, hidden);
        try {
            draw.run();
        } finally {
            preview = null;
        }
    }

    public static int costumeDrawn() {
        return costumeDrawn;
    }

    public static int hiddenSkipped() {
        return hiddenSkipped;
    }

    /** What this entity shows, or null if it is not a player or shows its plain armor. */
    @Nullable
    public static Look of(LivingEntity entity) {
        if (!(entity instanceof Player player)) return null;
        if (preview != null && player == net.minecraft.client.Minecraft.getInstance().player) return preview;
        if (!ClientState.hasData()) return null;
        JsonObject state = ClientState.get();
        if (!state.has("looks")) return null;
        JsonObject looks = state.getAsJsonObject("looks");
        String name = player.getGameProfile().getName();
        if (!looks.has(name)) return null;
        return PARSED.computeIfAbsent(looks.get(name).getAsString(), WardrobeClient::parse);
    }

    private static Look parse(String text) {
        int bar = text.lastIndexOf('|');
        int hidden = 0;
        try {
            if (bar >= 0) hidden = Integer.parseInt(text.substring(bar + 1));
        } catch (NumberFormatException e) {
            hidden = 0;
        }
        return new Look(Costumes.get(bar >= 0 ? text.substring(0, bar) : text), hidden);
    }

    /** The costume's own item for a slot, dyed, or null if this client doesn't have it. */
    @Nullable
    private static ItemStack standIn(Costume costume, EquipmentSlot slot) {
        ResourceLocation id = costume.piece(slot);
        if (id == null) return null;
        ItemStack stack = STAND_INS.computeIfAbsent(id + "#" + costume.dye(), k -> {
            Item item = BuiltInRegistries.ITEM.get(id);
            if (item == Items.AIR) return ItemStack.EMPTY;
            ItemStack made = item.getDefaultInstance();
            if (costume.dye() >= 0) made.set(DataComponents.DYED_COLOR, new DyedItemColor(costume.dye(), false));
            return made;
        });
        return stack.isEmpty() ? null : stack;
    }

    /**
     * Called by the armor layer before it draws the piece in {@code slot}. Returns true when the piece was taken care
     * of here (hidden, or a costume piece was drawn instead), so the layer must not draw the armor.
     * {@code model} is the layer's armor model, already posed like the body with only this slot's parts showing.
     */
    public static boolean override(PoseStack pose, LivingEntity entity, EquipmentSlot slot, HumanoidModel<?> model, int light) {
        Look look = of(entity);
        if (look == null) return false;
        if (look.hides(slot)) {
            hiddenSkipped++;
            return true;
        }
        if (look.costume() == null) return false;
        ItemStack standIn = standIn(look.costume(), slot);
        if (standIn == null || !GearLookClient.drawStandIn(pose, entity, standIn, slot, model, light)) return false;
        costumeDrawn++;
        return true;
    }

    /**
     * Whether the chest slot shows a 3D look with its own sleeves (the bare arms are hidden under those): true for a
     * costume, false for a hidden chest piece, null when the Wardrobe changes nothing and the worn armor decides.
     */
    @Nullable
    static Boolean sleeved(Player player) {
        Look look = of(player);
        if (look == null) return null;
        if (look.hides(EquipmentSlot.CHEST)) return Boolean.FALSE;
        if (look.costume() != null && standIn(look.costume(), EquipmentSlot.CHEST) != null) return Boolean.TRUE;
        return null;
    }
}
