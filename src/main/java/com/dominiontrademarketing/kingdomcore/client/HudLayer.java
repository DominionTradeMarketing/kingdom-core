package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Client only: the Kingdom Core HUD. A skill bar with cooldowns next to the hotbar, and a tracker in the
 * top left with coins, the next step (with an arrow pointing the way) and active quests.
 */
public final class HudLayer {
    private static final int SLOT = 20;
    private static final int GAP = 3;
    private static final int TRACKER_WIDTH = 150;
    private static final ItemStack COIN = new ItemStack(Items.GOLD_NUGGET);

    private HudLayer() {}

    public static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.getDebugOverlay().showDebugScreen() || !ClientState.hasData()) return;
        renderSkillBar(g, mc);
        renderTracker(g, mc);
    }

    // ------------------------------------------------------------ skill bar

    private static void renderSkillBar(GuiGraphics g, Minecraft mc) {
        JsonObject cls = ClientState.currentClass();
        if (cls == null) return;
        int w = g.guiWidth();
        int h = g.guiHeight();
        int barWidth = 4 * SLOT + 3 * GAP;
        int x0 = w / 2 + 91 + 8;
        int y0 = h - SLOT - 1;
        if (x0 + barWidth > w - 2) {
            // Narrow window: sit above the hotbar on the right instead.
            x0 = w - barWidth - 4;
            y0 = h - SLOT - 52;
        }
        Font font = mc.font;
        JsonArray slots = cls.getAsJsonArray("slots");
        for (int i = 0; i < 4; i++) {
            int x = x0 + i * (SLOT + GAP);
            String skillId = i < slots.size() ? slots.get(i).getAsString() : "";
            JsonObject skill = ClientState.skill(cls, skillId);
            long[] cd = skill == null ? null : ClientState.cooldown(skillId);
            int border = skill == null ? 0xFF3A3A3A : cd == null ? 0xFFE0B040 : 0xFF6A6A6A;
            g.fill(x - 1, y0 - 1, x + SLOT + 1, y0 + SLOT + 1, border);
            g.fill(x, y0, x + SLOT, y0 + SLOT, 0xCC101018);
            if (skill != null) {
                g.renderItem(ClientState.icon(ClientState.str(skill, "icon")), x + 2, y0 + 2);
                if (cd != null) {
                    int shade = (int) Math.ceil(SLOT * (double) cd[0] / cd[1]);
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 200);
                    g.fill(x, y0 + SLOT - shade, x + SLOT, y0 + SLOT, 0xB0000000);
                    String secs = String.valueOf((cd[0] + 19) / 20);
                    g.drawString(font, secs, x + (SLOT - font.width(secs)) / 2 + 1, y0 + 6, 0xFFFFFFFF, true);
                    g.pose().popPose();
                }
            }
            String key = KingdomClient.keyName(i);
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            g.drawString(font, key, x + SLOT - font.width(key), y0 - 9, skill == null ? 0xFF808080 : 0xFFFFE080, true);
            g.pose().popPose();
        }
    }

    // ------------------------------------------------------------ tracker

    private static void renderTracker(GuiGraphics g, Minecraft mc) {
        Font font = mc.font;
        int x = 4;
        int y = 4;
        int inner = TRACKER_WIDTH - 8;
        List<Runnable> draw = new ArrayList<>();
        int[] cy = {y + 4};

        // Coins and class
        JsonObject cls = ClientState.currentClass();
        String coins = ClientState.coins() + " coins";
        String clsName = cls == null ? "No class" : ClientState.str(cls, "name");
        int coinY = cy[0];
        draw.add(() -> {
            g.pose().pushPose();
            g.pose().translate(x + 4, coinY - 1, 0);
            g.pose().scale(0.625f, 0.625f, 1);
            g.renderItem(COIN, 0, 0);
            g.pose().popPose();
            g.drawString(font, coins, x + 16, coinY, 0xFFFFD84A, true);
            g.drawString(font, clsName, x + TRACKER_WIDTH - 4 - font.width(clsName), coinY, 0xFFB0B0B0, true);
        });
        cy[0] += 12;

        // Next step
        JsonObject goal = ClientState.goal();
        if (goal != null) {
            int headY = cy[0];
            draw.add(() -> g.drawString(font, "NEXT STEP", x + 4, headY, 0xFF7FD4FF, true));
            cy[0] += 10;
            boolean hasTarget = goal.has("x");
            List<FormattedCharSequence> lines = font.split(Component.literal(ClientState.str(goal, "text")), inner - (hasTarget ? 14 : 0));
            int textY = cy[0];
            for (int i = 0; i < lines.size(); i++) {
                FormattedCharSequence line = lines.get(i);
                int ly = textY + i * 10;
                draw.add(() -> g.drawString(font, line, x + 4 + (hasTarget ? 14 : 0), ly, 0xFFFFFFFF, true));
            }
            cy[0] += lines.size() * 10;
            if (hasTarget) {
                Vec3 target = new Vec3(goal.get("x").getAsDouble(), goal.get("y").getAsDouble(), goal.get("z").getAsDouble());
                Vec3 me = mc.player.position();
                double dx = target.x - me.x;
                double dz = target.z - me.z;
                int dist = (int) Math.sqrt(dx * dx + dz * dz);
                float targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                float rel = Mth.wrapDegrees(targetYaw - mc.player.getYRot());
                String distText = dist < 4 ? "You're here" : dist + " m";
                int ay = textY + 3;
                int dy = cy[0];
                draw.add(() -> drawArrow(g, x + 9, ay + 2, rel, dist < 4 ? 0xFF7CFC7C : 0xFFFFD84A));
                draw.add(() -> g.drawString(font, distText, x + 18, dy, 0xFFB0B0B0, true));
                cy[0] += 10;
            } else if (ClientState.bool(goal, "elsewhere")) {
                int dy = cy[0];
                draw.add(() -> g.drawString(font, "(in another world)", x + 4, dy, 0xFFB0B0B0, true));
                cy[0] += 10;
            }
        }

        // Quests
        List<JsonObject> quests = new ArrayList<>(ClientState.activeQuests());
        String tracked = ClientState.tracked();
        if (quests.stream().anyMatch(q -> ClientState.str(q, "id").equals(tracked))) {
            quests.removeIf(q -> !ClientState.str(q, "id").equals(tracked));
        }
        if (!quests.isEmpty()) {
            cy[0] += 3;
            int headY = cy[0];
            draw.add(() -> g.drawString(font, "QUESTS", x + 4, headY, 0xFF7FD4FF, true));
            draw.add(() -> g.drawString(font, "J: log", x + TRACKER_WIDTH - 4 - font.width("J: log"), headY, 0xFF707070, false));
            cy[0] += 10;
            for (JsonObject q : quests) {
                boolean ready = ClientState.bool(q, "ready");
                String name = ClientState.str(q, "name");
                int ny = cy[0];
                draw.add(() -> g.drawString(font, name, x + 4, ny, ready ? 0xFF7CFC7C : 0xFFFFE080, true));
                cy[0] += 10;
                if (ready) {
                    for (FormattedCharSequence line : font.split(Component.literal("Return to the " + ClientState.str(q, "giver")), inner - 6)) {
                        int ly = cy[0];
                        draw.add(() -> g.drawString(font, line, x + 10, ly, 0xFF7CFC7C, true));
                        cy[0] += 10;
                    }
                    continue;
                }
                for (JsonElement oe : q.getAsJsonArray("objectives")) {
                    JsonObject o = oe.getAsJsonObject();
                    int have = ClientState.integer(o, "have");
                    int count = ClientState.integer(o, "count");
                    boolean done = have >= count;
                    String text = (done ? "✔ " : "• ") + ClientState.str(o, "text") + " " + have + "/" + count;
                    for (FormattedCharSequence line : font.split(Component.literal(text), inner - 6)) {
                        int ly = cy[0];
                        draw.add(() -> g.drawString(font, line, x + 10, ly, done ? 0xFF7CFC7C : 0xFFE0E0E0, true));
                        cy[0] += 10;
                    }
                }
            }
        }

        int bottom = cy[0] + 2;
        g.fill(x, y, x + TRACKER_WIDTH, bottom, 0x90000000);
        g.fill(x, y, x + TRACKER_WIDTH, y + 1, 0xFFE0B040);
        draw.forEach(Runnable::run);
    }

    /** A small arrow pointing {@code degrees} clockwise from straight up (up = the way the player faces). */
    static void drawArrow(GuiGraphics g, int cx, int cy, float degrees, int color) {
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(cx, cy, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(degrees));
        g.fill(-1, -1, 1, 5, color);
        for (int i = 0; i < 4; i++) g.fill(-i - 1, -5 + i, i + 1, -4 + i, color);
        pose.popPose();
    }
}
