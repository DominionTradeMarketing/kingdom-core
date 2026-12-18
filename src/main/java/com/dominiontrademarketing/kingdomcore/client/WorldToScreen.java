package com.dominiontrademarketing.kingdomcore.client;

import javax.annotation.Nullable;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector4f;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: turns a spot in the world into a spot on the HUD, so labels over enemies (name plate, quest "!") are
 * drawn as flat HUD art instead of in the world. In-world text goes through the shader pack (Iris + Complementary):
 * fog, clouds and bloom smeared and cut it ("Road B…", play test 2026-12-18). HUD art is drawn after the shader pack,
 * always crisp, at the player's GUI scale, like the nameplates of WoW or Guild Wars 2.
 */
public final class WorldToScreen {
    @Nullable
    private static Matrix4f projection;

    private WorldToScreen() {}

    static void init() {
        NeoForge.EVENT_BUS.addListener(WorldToScreen::onRenderLevel);
    }

    private static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        projection = new Matrix4f(event.getProjectionMatrix());
    }

    /** Where {@code at} shows on a {@code w} x {@code h} HUD, as {x, y}, or null when it's behind the camera. */
    @Nullable
    public static float[] project(Vec3 at, int w, int h) {
        Matrix4f proj = projection;
        if (proj == null) return null;
        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        Vec3 cam = camera.getPosition();
        Matrix4f view = new Matrix4f().rotation(camera.rotation().conjugate(new Quaternionf()));
        Vector4f v = new Vector4f((float) (at.x - cam.x), (float) (at.y - cam.y), (float) (at.z - cam.z), 1f);
        new Matrix4f(proj).mul(view).transform(v);
        if (v.w <= 0.05f) return null;
        float nx = v.x / v.w, ny = v.y / v.w;
        return new float[] {(nx * 0.5f + 0.5f) * w, (1 - (ny * 0.5f + 0.5f)) * h};
    }
}
