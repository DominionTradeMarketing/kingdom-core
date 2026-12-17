package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.combat.CombatFx;
import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Draws damage numbers and combat call-outs (SHATTER!, STAGGER!, DODGED!) that float up and fade, and gives a small
 * camera kick on the player's own heavy hits, combos and staggers. The server decides what to show (combat/CombatFx).
 */
public final class CombatFxClient {
    private static final int LIFE = 22;
    private static final int MAX = 40;

    private record Pop(Vec3 at, double driftX, double driftZ, String text, int color, float scale, long born) {}

    private static final List<Pop> POPS = new ArrayList<>();
    /** Counts for the agent play test: numbers shown, and heavy hits shown. */
    private static int shown = 0, heavyShown = 0;
    private static float kick = 0;
    private static long kickAt = 0;

    private CombatFxClient() {}

    static void init() {
        NeoForge.EVENT_BUS.addListener(CombatFxClient::onRenderLevel);
        NeoForge.EVENT_BUS.addListener(CombatFxClient::onCameraAngles);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> POPS.clear());
    }

    public static void receive(KingdomPayloads.CombatFx fx) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        long now = mc.level.getGameTime();
        int kind = fx.kind() & 15;
        boolean mine = (fx.kind() & CombatFx.MINE) != 0;
        java.util.Random r = new java.util.Random();
        Vec3 at = new Vec3(fx.x(), fx.y(), fx.z());
        if (fx.amount() >= 0 || !fx.label().isEmpty()) shown++;
        if (kind == CombatFx.HEAVY && mine) heavyShown++;
        if (fx.amount() >= 0) {
            float scale = switch (kind) {
                case CombatFx.CRIT, CombatFx.HEAVY -> 1.35f;
                case CombatFx.COMBO, CombatFx.STAGGER -> 1.5f;
                default -> 1.0f;
            };
            add(new Pop(at, (r.nextDouble() - 0.5) * 0.6, (r.nextDouble() - 0.5) * 0.6, number(fx.amount()) + (kind == CombatFx.CRIT ? "!" : ""),
                    color(kind), scale, now));
        }
        if (!fx.label().isEmpty()) {
            add(new Pop(at.add(0, 0.45, 0), 0, 0, fx.label(), labelColor(fx.label()), 1.6f, now));
        }
        if (mine && (kind == CombatFx.HEAVY || kind == CombatFx.COMBO || kind == CombatFx.STAGGER)) {
            kick = kind == CombatFx.HEAVY ? 1.2f : 1.8f;
            kickAt = now;
        }
    }

    public static int shown() {
        return shown;
    }

    public static int heavyShown() {
        return heavyShown;
    }

    private static void add(Pop pop) {
        POPS.add(pop);
        while (POPS.size() > MAX) POPS.remove(0);
    }

    private static String number(float amount) {
        // half hearts read oddly; one decimal only under 10
        return amount >= 10 || Math.abs(amount - Math.round(amount)) < 0.05f ? Integer.toString(Math.round(amount))
                : String.format(java.util.Locale.ROOT, "%.1f", amount);
    }

    private static int color(int kind) {
        return switch (kind) {
            case CombatFx.CRIT -> 0xFFD34E;
            case CombatFx.SKILL -> 0x6FE3FF;
            case CombatFx.HEAVY -> 0xFF9A3C;
            case CombatFx.COMBO -> 0xFF5ED1;
            case CombatFx.STAGGER -> 0xFFE066;
            default -> 0xFFFFFF;
        };
    }

    private static int labelColor(String label) {
        return switch (label) {
            case "STAGGER!" -> 0xFFE066;
            case "DODGED!" -> 0x8CFF9E;
            case "COUNTER!" -> 0x7FD8FF;
            default -> 0xFF5ED1;
        };
    }

    private static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || POPS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            POPS.clear();
            return;
        }
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        long now = mc.level.getGameTime();
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        PoseStack ps = event.getPoseStack();
        Font font = mc.font;
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        Iterator<Pop> it = POPS.iterator();
        while (it.hasNext()) {
            Pop pop = it.next();
            float age = now - pop.born() + partial;
            if (age >= LIFE || age < -2) {
                it.remove();
                continue;
            }
            float t = age / LIFE;
            // pops up fast, then slows; a little "punch" in size for the first ticks
            double rise = 0.9 * (1 - (1 - t) * (1 - t));
            float punch = age < 3 ? 1 + (3 - age) * 0.12f : 1;
            float alpha = t < 0.65f ? 1 : 1 - (t - 0.65f) / 0.35f;
            int a = Math.max(8, Math.min(255, (int) (alpha * 255)));
            double x = pop.at().x + pop.driftX() * t, y = pop.at().y + rise, z = pop.at().z + pop.driftZ() * t;
            ps.pushPose();
            ps.translate(x - cam.x, y - cam.y, z - cam.z);
            ps.mulPose(camera.rotation());
            float s = 0.027f * pop.scale() * punch;
            ps.scale(s, -s, s);
            float w = -font.width(pop.text()) / 2f;
            font.drawInBatch(pop.text(), w, 0, (a << 24) | pop.color(), true, ps.last().pose(), buffers,
                    Font.DisplayMode.SEE_THROUGH, 0, LightTexture.FULL_BRIGHT);
            ps.popPose();
        }
        buffers.endBatch();
    }

    /** A short dip of the view on big hits: fades over 4 ticks. */
    private static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (kick <= 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !mc.options.getCameraType().isFirstPerson()) return;
        float age = (float) (mc.level.getGameTime() - kickAt + event.getPartialTick());
        if (age > 4) {
            kick = 0;
            return;
        }
        float k = kick * (1 - age / 4f);
        event.setPitch(event.getPitch() + k);
        event.setRoll(event.getRoll() + k * 0.4f * ((kickAt & 1) == 0 ? 1 : -1));
    }
}
