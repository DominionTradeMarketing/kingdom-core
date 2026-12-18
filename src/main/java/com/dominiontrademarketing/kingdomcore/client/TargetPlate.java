package com.dominiontrademarketing.kingdomcore.client;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: look at an enemy and its name, a health bar and its health numbers ("18 / 24") show over its head (person 2026-12-18: "make sure the name of
 * enemies is shown when you look at them"). After Neat and Mob Plaques (a name and slim health bar over the mob you
 * look at) and MMO target plates. Works past melee reach (up to {@link #RANGE} blocks, not through walls) and stays
 * {@link #HOLD_TICKS} after you look away, so it doesn't flicker mid-fight. Drawn as HUD art over the enemy's head,
 * so shader packs can't smear it, on top of the red enemy outline (client/EnemyOutline). Bosses' names are gold.
 */
public final class TargetPlate {
    /** Draft: how far you can look at an enemy to see its plate, blocks. */
    static final double RANGE = 40;
    /** Draft: how long the plate stays after you look away, ticks (2 s). */
    static final int HOLD_TICKS = 40;
    /** Enemies with this much health or more are bosses here (gold name), like the minimap's skulls. */
    static final float BOSS_HEALTH = 100;

    @Nullable
    private static LivingEntity target;
    private static int lastSeen;
    private static int ticks;
    /** Plates drawn last frame and the name on it (play test). */
    private static volatile String lastName = "";
    private static volatile int lastDrawnTick = -100;
    private static int[] lastPlate = new int[8];
    /** Draft: the plate is full size this close (blocks), then shrinks... */
    static final double FULL_SIZE_WITHIN = 12;
    /** Screen pixels per font pixel up close (at 1080p: 16 px letters). */
    static final int NEAR_PX = 2;
    /** The health bar's "just lost" part, for the enemy it was last drawn on. */
    private static float ghost = 1;
    @Nullable
    private static LivingEntity ghostOf;
    static final int PLATE_H = 23;
    static final int MIN_W = 64;

    private TargetPlate() {}

    public static void init(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener(TargetPlate::onClientTick);
        NeoForge.EVENT_BUS.addListener(TargetPlate::onNameTag);
        modBus.addListener(TargetPlate::onRegisterGuiLayers);
    }

    private static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.CROSSHAIR, ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "target_plate"), TargetPlate::render);
    }

    /** Play test: the name on the plate drawn last frame, or "" for none. */
    public static String lastName() {
        return ticks - lastDrawnTick <= 2 ? lastName : "";
    }

    /** Play test: the enemy the plate is on now, or "none". */
    public static String targetName() {
        LivingEntity t = target;
        return t == null ? "none" : t.getName().getString() + " at " + t.blockPosition().toShortString();
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ticks++;
        if (mc.player == null || mc.level == null) {
            target = null;
            return;
        }
        LivingEntity looked = pick(mc);
        if (looked != null) {
            target = looked;
            lastSeen = ticks;
        } else if (target != null && (ticks - lastSeen > HOLD_TICKS || !target.isAlive() || target.isRemoved()
                || target.level() != mc.level || target.distanceTo(mc.player) > RANGE + 8)) {
            target = null;
        }
    }

    /** The living enemy under the crosshair within RANGE, not behind a block, or null. */
    @Nullable
    static LivingEntity pick(Minecraft mc) {
        Entity cam = mc.getCameraEntity() != null ? mc.getCameraEntity() : mc.player;
        Vec3 eye = cam.getEyePosition();
        Vec3 look = cam.getViewVector(1f);
        Vec3 end = eye.add(look.scale(RANGE));
        HitResult block = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, cam));
        double reach = block.getType() == HitResult.Type.MISS ? RANGE : block.getLocation().distanceTo(eye);
        Vec3 to = eye.add(look.scale(reach));
        AABB box = cam.getBoundingBox().expandTowards(look.scale(reach)).inflate(1);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(cam, eye, to, box,
                e -> e instanceof Enemy && e instanceof LivingEntity l && l.isAlive() && !e.isInvisible(), reach * reach);
        return hit != null && hit.getEntity() instanceof LivingEntity l ? l : null;
    }

    /**
     * Drawn as HUD art over the enemy's head (client/WorldToScreen), not in the world: in-world text went through the
     * shader pack and came out smeared and cut ("Road B…", play test 2026-12-18 with Complementary). Same size at any
     * distance, the full name always fits, and the health numbers sit inside a thick bar, like MMO nameplates.
     */
    private static void render(GuiGraphics g, DeltaTracker delta) {
        LivingEntity e = target;
        Minecraft mc = Minecraft.getInstance();
        if (e == null || mc.level == null || mc.options.hideGui || !e.isAlive() || e.level() != mc.level) return;
        float partial = delta.getGameTimeDeltaPartialTick(false);
        Vec3 head = e.getPosition(partial).add(0, e.getBbHeight() + 0.3, 0);
        float[] at = WorldToScreen.project(head, g.guiWidth(), g.guiHeight());
        // only over an enemy that's on screen: never parked on the screen edge after it walks out of view
        if (at == null || !onScreen(at, g.guiWidth(), g.guiHeight())) return;
        Font font = mc.font;
        boolean boss = e.getMaxHealth() >= BOSS_HEALTH;
        String name = e.getDisplayName().getString();
        float frac = Math.max(0, Math.min(1, e.getHealth() / Math.max(1, e.getMaxHealth())));
        String hp = Math.max(0, (int) Math.ceil(e.getHealth())) + " / " + Math.round(e.getMaxHealth());
        // the "just lost" part of the bar drains after a hit, so you see how hard it landed
        if (e != ghostOf || frac > ghost) {
            ghostOf = e;
            ghost = frac;
        } else {
            ghost = Math.max(frac, ghost - 0.6f * delta.getRealtimeDeltaTicks() / 20f);
        }
        double dist = head.distanceTo(mc.gameRenderer.getMainCamera().getPosition());
        float sc = scale(dist, mc.getWindow().getGuiScale());
        int[] box = layout(font, name, hp, at[0], at[1], g.guiWidth(), g.guiHeight(), sc);
        // drawn around (0, 0) at the plate's top-left, then moved to the head and shrunk with distance
        int x = 0, y = 0, w = box[2];
        g.pose().pushPose();
        g.pose().translate(box[0], box[1], 0);
        g.pose().scale(sc, sc, 1f);
        HudStyle.plate(g, x, y, w, PLATE_H);
        g.drawString(font, name, x + (w - font.width(name)) / 2, y + 2, boss ? HudStyle.GOLD : HudStyle.TEXT, true);
        int bx0 = x + 3, bx1 = x + w - 3, by0 = y + 12, by1 = y + PLATE_H - 2;
        g.fill(bx0 - 1, by0 - 1, bx1 + 1, by1 + 1, 0xFF050406);
        g.fill(bx0, by0, bx1, by1, 0xFF2A0C0C);
        int fill = bx0 + Math.round((bx1 - bx0) * frac);
        int ghostX = bx0 + Math.round((bx1 - bx0) * ghost);
        if (ghostX > fill) g.fill(fill, by0, ghostX, by1, 0xFFE8D2A8);
        if (fill > bx0) {
            g.fill(bx0, by0, fill, by1, boss ? 0xFFD89A28 : 0xFFC8302C);
            g.fill(bx0, by0, fill, by0 + 2, boss ? 0xFFF2C860 : 0xFFE86A5A);
        }
        HudStyle.outlined(g, font, hp, x + (w - font.width(hp)) / 2, by0 + 1, HudStyle.TEXT);
        g.pose().popPose();
        lastName = name;
        lastPlate = new int[] {box[0], box[1], Math.round(w * sc), Math.round(PLATE_H * sc), g.guiWidth(), g.guiHeight(), w, Math.round(sc * 100)};
        lastDrawnTick = ticks;
    }

    /** The plate already shows the name: no second, vanilla name tag over the same enemy (play test 2026-12-18). */
    private static void onNameTag(RenderNameTagEvent event) {
        if (event.getEntity() == target && ticks - lastDrawnTick <= 2) event.setCanRender(TriState.FALSE);
    }

    /** True when a head spot is on screen (a little past the top is fine: the plate is pushed down to fit). */
    static boolean onScreen(float[] at, int w, int h) {
        return at[0] >= 0 && at[0] <= w && at[1] >= -PLATE_H && at[1] <= h;
    }

    /**
     * How big the plate is drawn, as a factor on the GUI scale. Sized in screen pixels per font pixel, so it's the same
     * size whatever GUI scale the player uses: {@link #NEAR_PX} up close (16 px letters, about WoW nameplate size),
     * shrinking with distance like a name tag in the world down to 1 px per font pixel far off (play test 2026-12-18:
     * plates "too big", and "they would stay the same size as the enemy moved"). Whole screen pixels only, so the pixel
     * font never smears.
     */
    static float scale(double dist, double guiScale) {
        double want = Math.min(1.0, FULL_SIZE_WITHIN / Math.max(1.0, dist));
        long px = Math.max(1, Math.min(NEAR_PX, Math.round(NEAR_PX * want)));
        return (float) Math.min(1.0, px / guiScale);
    }

    /** Plate box {x, y, width} for a name and health text over a head at (sx, sy), drawn at {@code sc}: kept on screen. */
    static int[] layout(Font font, String name, String hp, float sx, float sy, int screenW, int screenH, float sc) {
        int w = Math.max(MIN_W, Math.max(font.width(name) + 10, font.width(hp) + 14));
        float sw = w * sc, sh = PLATE_H * sc;
        int x = Math.round(sx - sw / 2f);
        int y = Math.round(sy - sh - 4 * sc);
        x = Math.max(4, Math.min(Math.round(screenW - sw - 4), x));
        y = Math.max(4, Math.min(Math.round(screenH - sh - 4), y));
        return new int[] {x, y, w};
    }

    /** Play test: the last plate drawn, {x, y, w, h (on screen), screen w, screen h, layout width, size %}. */
    public static int[] lastPlate() {
        return lastPlate.clone();
    }

    /** Play test / quest marker: the plate's top on screen when it's over {@code e} this frame, else -1. */
    static int plateTop(LivingEntity e) {
        return e == target && ticks - lastDrawnTick <= 2 ? lastPlate[1] : -1;
    }
}
