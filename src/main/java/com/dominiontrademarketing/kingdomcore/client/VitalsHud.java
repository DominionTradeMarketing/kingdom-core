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
 * Above the hotbar: one wide red health bar with numbers, a thin XP bar with the level, and small chips for
 * armor and air. There is no hunger (food heals instead, see qol.NoHunger), so no food bar. Vanilla's own
 * versions are hidden while this draws.
 */
public final class VitalsHud {
    private static final Set<ResourceLocation> REPLACED = Set.of(
            VanillaGuiLayers.PLAYER_HEALTH, VanillaGuiLayers.FOOD_LEVEL, VanillaGuiLayers.ARMOR_LEVEL,
            VanillaGuiLayers.AIR_LEVEL, VanillaGuiLayers.EXPERIENCE_BAR, VanillaGuiLayers.EXPERIENCE_LEVEL,
            // riding: the mount's health, jump charge and wings are one row of ours above the chips (mountRow)
            VanillaGuiLayers.VEHICLE_HEALTH, VanillaGuiLayers.JUMP_METER);

    /** Bar size on screen; the art is 192x36 (health) and 256x32 (XP). The health bar spans the hotbar. */
    private static final int BAR_W = 182;
    private static final int BAR_H = 17;
    private static final int XP_H = 9;
    /** The health art's ends that keep their shape when the bar stretches (heart cap, right rim), in texture pixels. */
    private static final int CAP_L = 27, CAP_R = 8;
    /** Where the fill sits on screen in the stretched bar, as fractions of its width. */
    private static final float FILL_FROM = Math.round(CAP_L * 17f / 36) / (float) 182, FILL_TO = 1f - Math.round(CAP_R * 17f / 36) / (float) 182;
    private static final float XP_FILL_FROM = 0.05f, XP_FILL_TO = 0.95f;
    private static final int TRIM = 0xFF8A6A3A;

    /** Health eased toward the real value, so damage shows as a fading strip. */
    private static float shownHealth = -1;

    private VitalsHud() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(VitalsHud::onRegisterGuiLayers);
        NeoForge.EVENT_BUS.addListener(VitalsHud::onRenderLayer);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, false, RenderGuiLayerEvent.Pre.class, VitalsHud::onHotbarPre);
        NeoForge.EVENT_BUS.addListener(RenderGuiLayerEvent.Post.class, VitalsHud::onHotbarPost);
        NeoForge.EVENT_BUS.addListener(VitalsHud::onTooltip);
        NeoForge.EVENT_BUS.addListener(VitalsHud::onChat);
    }

    /** Top of everything this HUD draws above the hotbar (chips, coin purse), in GUI pixels from the bottom. */
    static final int HUD_TOP_FROM_BOTTOM = 74;

    /**
     * Chat lifts above these bars when the two would overlap, so death messages and rewards never cover health
     * or coins (play test 2026-12-17: "the chat blocks the UI"). Only the faded, unfocused chat moves; the open
     * chat window stays where vanilla puts it. Wide screens where chat ends left of the bars keep vanilla's spot.
     */
    private static void onChat(net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent.Chat event) {
        Minecraft mc = Minecraft.getInstance();
        if (!active(mc)) return;
        int h = event.getGuiGraphics().guiHeight();
        int hudLeft = event.getGuiGraphics().guiWidth() / 2 - (int) Math.ceil(91 * Nav.bottomScale());
        var chat = mc.gui.getChat();
        int chatRight = event.getPosX() + (int) Math.ceil(chat.getWidth() * chat.getScale()) + 12;
        if (chatRight > hudLeft) event.setPosY(Math.min(event.getPosY(), chatY(h)));
    }

    /** Where the bottom of the chat goes when it has to clear the bars. */
    static int chatY(int guiHeight) {
        var p = Minecraft.getInstance().player;
        int top = HUD_TOP_FROM_BOTTOM + 12 + (p != null && p.getVehicle() instanceof LivingEntity ? MOUNT_ROW_SPACE : 0);
        return guiHeight - (int) Math.ceil(top * Nav.bottomScale());
    }

    /** Food tooltips say how much they heal, since food heals instead of filling hunger. */
    private static void onTooltip(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent event) {
        var food = event.getItemStack().get(net.minecraft.core.component.DataComponents.FOOD);
        if (food == null || food.nutrition() <= 0) return;
        int pct = Math.round(Math.min(1f, food.nutrition() * com.dominiontrademarketing.kingdomcore.qol.NoHunger.HEAL_PER_NUTRITION) * 100);
        event.getToolTip().add(1, net.minecraft.network.chat.Component.literal("Heals " + pct + "% of your health")
                .withStyle(net.minecraft.ChatFormatting.RED));
    }

    private static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.PLAYER_HEALTH, ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "vitals"), VitalsHud::render);
    }

    private static void onRenderLayer(RenderGuiLayerEvent.Pre event) {
        if (REPLACED.contains(event.getName()) && active(Minecraft.getInstance())) event.setCanceled(true);
    }

    /** Vanilla's hotbar, held item name and Tab player list grow with our bars (Nav.bottomScale). */
    private static final Set<ResourceLocation> WITH_BARS = Set.of(VanillaGuiLayers.HOTBAR, VanillaGuiLayers.SELECTED_ITEM_NAME,
            VanillaGuiLayers.TAB_LIST);
    private static boolean pushed;

    private static void onHotbarPre(RenderGuiLayerEvent.Pre event) {
        if (event.isCanceled() || pushed || !WITH_BARS.contains(event.getName())) return;
        // the Tab player list hangs from the top; the person found its rows too small as well
        if (event.getName().equals(VanillaGuiLayers.TAB_LIST)) Nav.pushTop(event.getGuiGraphics());
        else Nav.pushBottom(event.getGuiGraphics());
        // vanilla puts the held item's name where our counter and coin chips are: lift it clear above them
        // (person, 2026-12-18: "Hungry Tollbreaker Maul" ran across the coin box)
        if (event.getName().equals(VanillaGuiLayers.SELECTED_ITEM_NAME) && active(Minecraft.getInstance())) {
            var p = Minecraft.getInstance().player;
            int lift = HUD_TOP_FROM_BOTTOM + 3 - 59 + (p != null && p.getVehicle() instanceof LivingEntity ? MOUNT_ROW_SPACE : 0);
            event.getGuiGraphics().pose().translate(0, -lift, 0);
        }
        pushed = true;
    }

    private static void onHotbarPost(RenderGuiLayerEvent.Post event) {
        if (!pushed || !WITH_BARS.contains(event.getName())) return;
        event.getGuiGraphics().pose().popPose();
        pushed = false;
    }

    /**
     * Only in survival or adventure, like vanilla's bars. Also while riding: vanilla's hearts, armor and mount icon rows
     * used to come back then and sit under the Wings bar (person, 2026-12-18: "UI bug").
     */
    private static boolean active(Minecraft mc) {
        LocalPlayer p = mc.player;
        return p != null && mc.gameMode != null && mc.gameMode.canHurtPlayer() && !mc.options.hideGui;
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Nav.pushBottom(g);
        draw(g);
        g.pose().popPose();
    }

    private static void draw(GuiGraphics g) {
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

        // XP: the painted gem bar right above the hotbar. It shows the player level (gold number on the gem) once the
        // server has sent one (empty until then). Vanilla XP isn't shown: it has no use (qol/LeanLoot).
        int xpY = h - 31;
        HudArt.draw(g, "xp_empty", left, xpY, 182, XP_H, 256, 32);
        int playerLevel = ClientState.level();
        float xp = playerLevel > 0 ? Mth.clamp(ClientState.levelProgress(), 0, 1) : 0;
        HudArt.part(g, "xp_full", left, xpY, 182, XP_H, 256, 32, XP_FILL_FROM + xp * (XP_FILL_TO - XP_FILL_FROM));
        g.pose().pushPose();
        g.pose().translate(0, 0, 50);
        if (playerLevel > 0) {
            String lvl = "Lv " + playerLevel;
            outlined(g, font, lvl, w / 2 - font.width(lvl) / 2, xpY + 1, 0xFFFFD34A);
        }
        // no green vanilla XP number: vanilla XP has no use since enchanting was cut (qol/LeanLoot)
        g.pose().popPose();

        // Health: painted frame with the heart; the red fill is the "full" art cut at the right place.
        int barY = xpY - BAR_H - 1;
        float max = Math.max(1, p.getMaxHealth());
        float hp = Mth.clamp(p.getHealth(), 0, max);
        float absorb = p.getAbsorptionAmount();
        if (shownHealth < 0 || shownHealth < hp) shownHealth = hp;
        else shownHealth = Math.max(hp, shownHealth - max * 0.01f);
        HudArt.bar(g, "health_empty", left, barY, BAR_W, BAR_H, 192, 36, CAP_L, CAP_R, 1f);
        // Recent damage: a pale copy of the fill that fades down to the real value.
        HudArt.tint(1f, 0.85f, 0.7f, 0.55f);
        HudArt.bar(g, "health_full", left, barY, BAR_W, BAR_H, 192, 36, CAP_L, CAP_R, fill(shownHealth / max));
        boolean wither = p.hasEffect(MobEffects.WITHER), poison = p.hasEffect(MobEffects.POISON), frozen = p.isFullyFrozen();
        if (wither) HudArt.tint(0.35f, 0.3f, 0.4f, 1f);
        else if (poison) HudArt.tint(0.55f, 1f, 0.35f, 1f);
        else if (frozen) HudArt.tint(0.6f, 0.85f, 1.3f, 1f);
        else HudArt.tint(1f, 1f, 1f, 1f);
        HudArt.bar(g, "health_full", left, barY, BAR_W, BAR_H, 192, 36, CAP_L, CAP_R, fill(hp / max));
        HudArt.tint(1f, 1f, 1f, 1f);
        int innerTop = barY + Math.round(BAR_H * 0.28f);
        int innerBottom = barY + Math.round(BAR_H * 0.75f);
        if (absorb > 0) {
            int x0 = left + Math.round(BAR_W * FILL_FROM);
            int aw = Math.round(BAR_W * (FILL_TO - FILL_FROM) * Math.min(1, absorb / max));
            g.fill(x0, innerBottom - 2, x0 + aw, innerBottom, 0xFFF0C030);
            HudArt.icon(g, "heart_absorb", left + BAR_W - 9, barY - 4, 8);
        }
        if (wither) HudArt.icon(g, "wither", left - 1, barY + 1, BAR_H - 2);
        else if (poison) HudArt.icon(g, "poison", left, barY + 1, BAR_H - 2);
        String hpText = fmt(hp) + (absorb > 0 ? "+" + fmt(absorb) : "") + " / " + fmt(max);
        int textY = (innerTop + innerBottom) / 2 - 4;
        outlined(g, font, hpText, left + Math.round(BAR_W * FILL_TO) - 2 - font.width(hpText), textY, 0xFFFFFFFF);

        // Chips above the bars: armor and air (only while it's running out) on the left, coins on the right.
        int chipY = barY - 13; // chip plates have a 2 px rim
        int chipX = left;
        int armor = p.getArmorValue();
        if (armor > 0) {
            String text = "   " + armor;
            chip(g, font, text, chipX, chipY, 0xFFD0D8E0);
            HudArt.icon(g, "armor", chipX + 1, chipY + 1, 8);
            chipX += font.width(text) + 10;
        }
        int air = p.getAirSupply();
        int maxAir = p.getMaxAirSupply();
        if (p.isEyeInFluid(net.minecraft.tags.FluidTags.WATER) || air < maxAir) {
            String text = "   " + Math.max(0, Math.round(100f * air / maxAir)) + "%";
            chip(g, font, text, chipX, chipY, air < maxAir / 4 ? 0xFFFF6060 : 0xFF8FD8FF);
            HudArt.icon(g, "air", chipX + 1, chipY + 1, 8);
        }
        coins(g, font, left + BAR_W, chipY);
        lastChipsBox = new int[] {left - 2, chipY - 2, left + BAR_W + 2, chipY + 12};
        if (p.getVehicle() instanceof LivingEntity mount) mountRow(g, font, p, mount, left, chipY);
        else lastMountBox = null;
    }

    /** Height of the riding plate's inside; the plate's rim adds 2 px on each side. */
    private static final int MOUNT_ROW_H = 11;
    /** GUI pixels the riding plate takes above the chips, gap included (chips' rim 2, gap 3, plate rim 2 + 11 + 2). */
    static final int MOUNT_ROW_SPACE = 20;
    /** Where the riding plate and the chips were last drawn (x0, y0, x1, y1 in GUI pixels, rims included), for the play test. */
    public static int[] lastMountBox = null, lastChipsBox = null;

    /**
     * While riding: one framed plate above the chips, in the chips' look. Left half: the mount's health (horseshoe icon,
     * bevelled bar, "18 / 20"); right half: its wings (flying mounts) or the jump charge (the others). Replaces
     * vanilla's mount hearts and jump meter. Person 2026-12-19: the old row (plain "Mount"/"Jump" words, flat bars,
     * touching the chips) "looks awful".
     */
    private static void mountRow(GuiGraphics g, Font font, LocalPlayer p, LivingEntity mount, int left, int chipY) {
        int y = chipY - MOUNT_ROW_SPACE + 2;
        String rightIcon = null;
        float rightFill = 0;
        int rightColor = 0;
        String rightText = null;
        if (mount instanceof com.dominiontrademarketing.kingdomcore.mount.MountEntity m && m.flies()) {
            int max = Math.max(1, m.maxWingStamina());
            rightFill = (m.wingStamina < 0 ? max : m.wingStamina) / (float) max;
            rightIcon = "wings";
            rightColor = rightFill <= 0.2f ? 0xFFE04A3A : 0xFFF0B040;
            if (rightFill <= 0) rightText = "Gliding";
        } else if (p.jumpableVehicle() != null) {
            rightIcon = "jump";
            rightFill = p.getJumpRidingScale();
            rightColor = 0xFF6AB8F0;
        }
        int w = rightIcon == null ? BAR_W / 2 - 2 : BAR_W;
        HudStyle.plate(g, left, y, w, MOUNT_ROW_H);
        lastMountBox = new int[] {left - 2, y - 2, left + w + 2, y + MOUNT_ROW_H + 2};
        int half = rightIcon == null ? w : (BAR_W - 1) / 2;
        float health = Mth.clamp(mount.getHealth() / Math.max(1f, mount.getMaxHealth()), 0, 1);
        String hpText = fmt(Math.max(0, mount.getHealth())) + " / " + fmt(mount.getMaxHealth());
        meter(g, font, "mount", left, y, half, health, health <= 0.25f ? 0xFFF05A40 : 0xFFD8423A, hpText);
        if (rightIcon != null) {
            int mid = left + half;
            g.fill(mid, y + 1, mid + 1, y + MOUNT_ROW_H - 1, HudStyle.TRIM);
            meter(g, font, rightIcon, mid + 1, y, left + BAR_W - mid - 1, rightFill, rightColor, rightText);
        }
    }

    /** One meter inside the riding plate: an icon, then a bevelled bar to the end of {@code w}, with optional text on it. */
    private static void meter(GuiGraphics g, Font font, String icon, int x, int y, int w, float fill, int color, String text) {
        HudArt.icon(g, icon, x + 2, y + 1, 9);
        int bx = x + 14, bx1 = x + w - 3;
        int by = y + 2, by1 = y + MOUNT_ROW_H - 2;
        g.fill(bx - 1, by - 1, bx1 + 1, by1 + 1, HudStyle.OUTLINE);
        g.fill(bx, by, bx1, by1, HudStyle.BAR);
        g.fill(bx, by1 - 1, bx1, by1, 0x40000000);
        int fx = bx + Math.round((bx1 - bx) * Mth.clamp(fill, 0, 1));
        if (fx > bx) {
            g.fill(bx, by, fx, by1, color);
            g.fill(bx, by, fx, by + 1, lighter(color));
            g.fill(bx, by1 - 2, fx, by1, darker(color));
            if (fx - bx > 2) g.fill(fx - 1, by, fx, by1, lighter(color));
        }
        if (text != null && font.width(text) <= bx1 - bx - 2) {
            HudStyle.outlined(g, font, text, bx1 - 2 - font.width(text), by - 1 + (by1 - by - 7) / 2 + 1, 0xFFFFFFFF);
        }
    }

    private static int lighter(int c) {
        int r = Math.min(255, ((c >> 16) & 255) + 60), gr = Math.min(255, ((c >> 8) & 255) + 60), b = Math.min(255, (c & 255) + 60);
        return 0xFF000000 | r << 16 | gr << 8 | b;
    }

    private static int darker(int c) {
        int r = ((c >> 16) & 255) * 7 / 10, gr = ((c >> 8) & 255) * 7 / 10, b = (c & 255) * 7 / 10;
        return 0xFF000000 | r << 16 | gr << 8 | b;
    }

    /** Coins the HUD last saw, and a "+N" that floats up from the purse for a moment after earning. */
    private static long lastCoins = -1;
    private static long gained;
    private static long gainedAt;

    /** The purse: always-visible coin count right-aligned at {@code rightEdge}, like the gold counter of an RPG HUD. */
    private static void coins(GuiGraphics g, Font font, int rightEdge, int y) {
        if (!ClientState.hasData()) return;
        long coins = ClientState.coins();
        long now = net.minecraft.Util.getMillis();
        if (lastCoins >= 0 && coins > lastCoins) {
            gained = now - gainedAt < POPUP_MS ? gained + (coins - lastCoins) : coins - lastCoins;
            gainedAt = now;
        }
        lastCoins = coins;
        String text = "    " + String.format(java.util.Locale.ROOT, "%,d", coins);
        int x = rightEdge - font.width(text) - 6;
        chip(g, font, text, x, y, 0xFFFFD84A);
        HudArt.icon(g, "coin", x + 2, y, 10);
        long age = now - gainedAt;
        if (gained > 0 && age < POPUP_MS) {
            float t = age / (float) POPUP_MS;
            int alpha = (int) (255 * Math.min(1f, 2f * (1f - t)));
            if (alpha > 8) {
                String plus = "+" + gained + " coin" + (gained == 1 ? "" : "s");
                int py = y - 10 - Math.round(8 * t);
                g.drawString(font, plus, rightEdge - font.width(plus) - 3, py, (alpha << 24) | 0xFFE060, true);
            }
        }
    }

    private static final long POPUP_MS = 2000;

    /** Fraction of the bar texture to show for a fill of {@code f} (the fill starts after the icon). */
    private static float fill(float f) {
        f = Mth.clamp(f, 0, 1);
        return f <= 0 ? 0 : FILL_FROM + f * (FILL_TO - FILL_FROM);
    }

    private static void chip(GuiGraphics g, Font font, String text, int x, int y, int color) {
        HudStyle.chip(g, font, text, x, y, color);
    }

    private static void outlined(GuiGraphics g, Font font, String text, int x, int y, int color) {
        for (int[] o : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) g.drawString(font, text, x + o[0], y + o[1], 0xFF000000, false);
        g.drawString(font, text, x, y, color, false);
    }

    private static String fmt(float v) {
        return v == Math.floor(v) ? String.valueOf((int) v) : String.format(java.util.Locale.ROOT, "%.1f", v);
    }

}
