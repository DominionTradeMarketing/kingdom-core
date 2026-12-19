package com.dominiontrademarketing.kingdomcore.client;

import java.nio.file.Files;
import java.nio.file.Path;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.client.Minecraft;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: the game starts on Brightness "Bright" instead of Minecraft's 50% ("hard to actually see things",
 * 2026-12-18). Done once per game folder, so a player who turns it down afterwards keeps their choice.
 * <p>
 * It matters with shaders too: Complementary reads this slider for its cave, night and rain light (about 1.8x the light in
 * an unlit cave at Bright compared to 50%). The pack's shader settings (tools/clientpack/files/shaderpacks) do the rest.
 */
public final class Brightness {
    /** Options, Video Settings, Brightness: 1.0 is "Bright". */
    public static final double BRIGHT = 1.0;
    /**
     * Without shaders: the least light any place gets, as a share of full light (the Nether has 0.1). Enough to tell the
     * floor from the walls in an unlit cave, still clearly dark, and well under what a held torch gives (0.07 measured
     * brighter than the torch: 43 of 255 against 47 with it). See mixin/client/LightTextureMixin.
     */
    public static final float FLOOR = 0.03F;
    private static final String MARKER = "kingdom_core/brightness-v1";
    private static boolean done;

    private Brightness() {}

    public static void init() {
        NeoForge.EVENT_BUS.addListener(Brightness::onTick);
    }

    private static void onTick(ClientTickEvent.Post event) {
        if (done) return;
        done = true;
        raiseOnce(Minecraft.getInstance(), FMLPaths.CONFIGDIR.get().resolve(MARKER));
    }

    /** Raises the brightness to Bright unless {@code marker} says it was done before. Returns true when it changed it. */
    static boolean raiseOnce(Minecraft mc, Path marker) {
        if (Files.exists(marker)) return false;
        boolean changed = false;
        if (mc.options.gamma().get() < BRIGHT) {
            mc.options.gamma().set(BRIGHT);
            mc.options.save();
            changed = true;
            KingdomCore.LOGGER.info("Brightness set to Bright (once; change it any time in Video Settings)");
        }
        try {
            Files.createDirectories(marker.getParent());
            Files.writeString(marker, "Kingdom Core set the brightness to Bright once. Delete this file to have it done again.\n");
        } catch (java.io.IOException e) {
            KingdomCore.LOGGER.warn("Couldn't remember that the brightness was set", e);
        }
        return changed;
    }
}
