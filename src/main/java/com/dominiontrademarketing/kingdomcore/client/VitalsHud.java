package com.dominiontrademarketing.kingdomcore.client;

import java.util.Set;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: RPG style bars in place of vanilla's hearts, drumsticks, armor and air icons and the XP bar.
 * Above the hotbar: a red health bar (left) and an orange food bar (right), each with numbers, a thin XP
 * bar with the level, and small chips for armor and air. Vanilla's own versions are hidden while this draws.
 */
public final class VitalsHud {
    private static final Set<ResourceLocation> REPLACED = Set.of(
            VanillaGuiLayers.PLAYER_HEALTH, VanillaGuiLayers.FOOD_LEVEL, VanillaGuiLayers.ARMOR_LEVEL,
            VanillaGuiLayers.AIR_LEVEL, VanillaGuiLayers.EXPERIENCE_BAR, VanillaGuiLayers.EXPERIENCE_LEVEL);

    private static final int HALF = 89;
    private static final int BAR_H = 9;
    private static final int FRAME = 0xFF1A1410;
    private static final int TRIM = 0xFF8A6A3A;
    private static final net.minecraft.world.item.ItemStack FOOD_ICON = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COOKED_BEEF);
    private static final net.minecraft.world.item.ItemStack ARMOR_ICON = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_CHESTPLATE);

    /** Health eased toward the real value, so damage shows as a fading strip. */
    private static float shownHealth = -1;

    private VitalsHud() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(VitalsHud::onRegisterGuiLayers);
        NeoForge.EVENT_BUS.addListener(VitalsHud::onRenderLayer);
    }

    private static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.PLAYER_HEALTH, ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "vitals"), VitalsHud::render);
    }

    private static void onRenderLayer(RenderGuiLayerEvent.Pre event) {
        if (REPLACED.contains(event.getName()) && active(Minecraft.getInstance())) event.setCanceled(true);
    }

    /** Only in survival or adventure, like vanilla's bars, and not while riding something with its own bars. */
    private static boolean active(Minecraft mc) {
        LocalPlayer p = mc.player;
        return p != null && mc.gameMode != null && mc.gameMode.canHurtPlayer() && !mc.options.hideGui
                && !(p.getVehicle() instanceof LivingEntity);
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (!active(mc)) {
            shownHealth = -1;
            return;
        }
        LocalPlayer p = mc.player;
        Font font = mc.font;
        int w = g.guiWidth();
        int h = g.guiHeight();
        int left = w / 2 - 91;
        int right = w / 2 + 1;

        // XP: a thin bar right above the hotbar with the level in the middle.
        int xpY = h - 28;
        frame(g, left, xpY, 182, 4);
        g.fill(left, xpY, left + Math.round(182 * Mth.clamp(p.experienceProgress, 0, 1)), xpY + 4, 0xFF5FD35F);
        g.fill(left, xpY, left + Math.round(182 * Mth.clamp(p.experienceProgress, 0, 1)), xpY + 1, 0xFF9CF09C);
        if (p.experienceLevel > 0) {
            String lvl = String.valueOf(p.experienceLevel);
            int lx = w / 2 - font.width(lvl) / 2;
            g.pose().pushPose();
            g.pose().translate(0, 0, 50);
            outlined(g, font, lvl, lx, xpY - 5, 0xFF80FF20);
            g.pose().popPose();
        }

        // Health.
        int barY = h - 40;
        float max = Math.max(1, p.getMaxHealth());
        float hp = Mth.clamp(p.getHealth(), 0, max);
        float absorb = p.getAbsorptionAmount();
        if (shownHealth < 0 || shownHealth < hp) shownHealth = hp;
        else shownHealth = Math.max(hp, shownHealth - max * 0.01f);
        int hpColor = p.hasEffect(MobEffects.WITHER) ? 0xFF3A3A3A : p.hasEffect(MobEffects.POISON) ? 0xFF6E9A2A
                : p.isFullyFrozen() ? 0xFF7FB8E0 : 0xFFC8282D;
        frame(g, left, barY, HALF, BAR_H);
        g.fill(left, barY, left + Math.round(HALF * shownHealth / max), barY + BAR_H, 0xFFE8D8B0);
        fillBar(g, left, barY, Math.round(HALF * hp / max), hpColor);
        if (absorb > 0) {
            int aw = Math.round(HALF * Math.min(1, absorb / max));
            g.fill(left, barY + BAR_H - 3, left + aw, barY + BAR_H, 0xFFF0C030);
        }
        String hpText = fmt(hp) + (absorb > 0 ? "+" + fmt(absorb) : "") + " / " + fmt(max);
        outlined(g, font, "♥", left + 2, barY + 1, 0xFFFFB0B0);
        outlined(g, font, hpText, left + HALF - 2 - font.width(hpText), barY + 1, 0xFFFFFFFF);

        // Food.
        int food = p.getFoodData().getFoodLevel();
        float sat = p.getFoodData().getSaturationLevel();
        int foodColor = p.hasEffect(MobEffects.HUNGER) ? 0xFF7A8A30 : 0xFFD9822B;
        frame(g, right, barY, HALF, BAR_H);
        fillBar(g, right, barY, Math.round(HALF * food / 20f), foodColor);
        if (sat > 0) g.fill(right, barY + BAR_H - 2, right + Math.round(HALF * Math.min(1, sat / 20f)), barY + BAR_H, 0xFFFFE08A);
        String foodText = food + " / 20";
        smallItem(g, FOOD_ICON, right + 1, barY);
        outlined(g, font, foodText, right + HALF - 2 - font.width(foodText), barY + 1, 0xFFFFFFFF);

        // Chips above the bars: armor on the left, air on the right (only while it's running out).
        int chipY = barY - 11;
        int armor = p.getArmorValue();
        if (armor > 0) {
            chip(g, font, "   " + armor, left, chipY, 0xFFD0D8E0);
            smallItem(g, ARMOR_ICON, left + 2, chipY + 1);
        }
        int air = p.getAirSupply();
        int maxAir = p.getMaxAirSupply();
        if (p.isEyeInFluid(net.minecraft.tags.FluidTags.WATER) || air < maxAir) {
            String text = "Air " + Math.max(0, Math.round(100f * air / maxAir)) + "%";
            chip(g, font, text, right + HALF - font.width(text) - 6, chipY, air < maxAir / 4 ? 0xFFFF6060 : 0xFF8FD8FF);
        }
    }

    /** An item icon at half size (8x8), drawn above the bars. */
    private static void smallItem(GuiGraphics g, net.minecraft.world.item.ItemStack stack, int x, int y) {
        g.pose().pushPose();
        g.pose().translate(x, y, 100);
        g.pose().scale(0.5f, 0.5f, 1);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
    }

    private static void frame(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x - 2, y - 2, x + w + 2, y + h + 2, TRIM);
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, FRAME);
    }

    /** A bar fill with a lighter top line and darker bottom, so it reads as a rounded bar. */
    private static void fillBar(GuiGraphics g, int x, int y, int width, int color) {
        if (width <= 0) return;
        g.fill(x, y, x + width, y + BAR_H, color);
        g.fill(x, y, x + width, y + 2, lighten(color));
        g.fill(x, y + BAR_H - 2, x + width, y + BAR_H, darken(color));
    }

    private static void chip(GuiGraphics g, Font font, String text, int x, int y, int color) {
        int w = font.width(text) + 6;
        g.fill(x, y, x + w, y + 10, 0xA0000000);
        g.fill(x, y + 9, x + w, y + 10, TRIM);
        g.drawString(font, text, x + 3, y + 1, color, true);
    }

    private static void outlined(GuiGraphics g, Font font, String text, int x, int y, int color) {
        for (int[] o : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) g.drawString(font, text, x + o[0], y + o[1], 0xFF000000, false);
        g.drawString(font, text, x, y, color, false);
    }

    private static String fmt(float v) {
        return v == Math.floor(v) ? String.valueOf((int) v) : String.format(java.util.Locale.ROOT, "%.1f", v);
    }

    private static int lighten(int c) {
        int r = Math.min(255, ((c >> 16) & 0xFF) + 50), gg = Math.min(255, ((c >> 8) & 0xFF) + 50), b = Math.min(255, (c & 0xFF) + 50);
        return 0xFF000000 | r << 16 | gg << 8 | b;
    }

    private static int darken(int c) {
        int r = ((c >> 16) & 0xFF) * 3 / 4, gg = ((c >> 8) & 0xFF) * 3 / 4, b = (c & 0xFF) * 3 / 4;
        return 0xFF000000 | r << 16 | gg << 8 | b;
    }
}
