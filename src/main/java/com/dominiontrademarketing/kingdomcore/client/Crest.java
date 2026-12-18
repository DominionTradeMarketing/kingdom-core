package com.dominiontrademarketing.kingdomcore.client;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.google.gson.JsonObject;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * Client only: clan crests (the painted shields a King picks in the Kingdom Book) wherever a clan or its members are
 * shown: party frames, name tags over heads, profiles, and the kingdom's icon on the maps. The HUD sync carries who
 * flies which crest ("crests": player name to crest, "clanCrests": clan name to crest).
 */
public final class Crest {
    /** Same order as Kingdoms.CRESTS: crest i is glyph U+E010 + i in the kingdom_core:icons font (font/icons.json). */
    private static final java.util.List<String> ORDER = java.util.List.of("lion", "wolf", "dragon", "griffin", "eagle", "stag", "bear", "serpent",
            "raven", "tower", "swords", "anvil", "tree", "sun", "moon", "skull");
    private static final ResourceLocation ICON_FONT = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "icons");

    private Crest() {}

    /** The crest as a letter-sized picture for a line of text (name tags, the player list), or null for none. */
    public static net.minecraft.network.chat.Component glyph(String crest) {
        int i = ORDER.indexOf(crest);
        if (i < 0) return null;
        return net.minecraft.network.chat.Component.literal(String.valueOf((char) (0xE010 + i))).withStyle(st -> st.withFont(ICON_FONT).withColor(0xFFFFFF))
                .append(net.minecraft.network.chat.Component.literal(" ").withStyle(st -> st.withFont(net.minecraft.network.chat.Style.DEFAULT_FONT)));
    }

    /** The crest of the clan this online player is in, or "" (no clan, or the clan hasn't picked one). */
    public static String of(String playerName) {
        return lookup("crests", playerName);
    }

    /** The crest of the clan with this name, or "". */
    public static String ofClan(String clanName) {
        return lookup("clanCrests", clanName);
    }

    private static String lookup(String map, String key) {
        if (!ClientState.hasData() || key == null) return "";
        JsonObject state = ClientState.get();
        if (!state.has(map)) return "";
        JsonObject m = state.getAsJsonObject(map);
        return m.has(key) ? m.get(key).getAsString() : "";
    }

    public static ResourceLocation texture(String crest) {
        return ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "textures/gui/kingdom/crest/" + crest + ".png");
    }

    /** Draws the 32x32 crest painting {@code size} GUI pixels big with its top left at {@code x, y}. */
    public static void draw(GuiGraphics g, String crest, int x, int y, int size) {
        if (crest.isEmpty()) return;
        g.blit(texture(crest), x, y, size, size, 0f, 0f, 32, 32, 32, 32);
    }

    /** Draws the crest centred on {@code cx, cy} in the current pose, {@code size} units big (map icons). */
    public static void drawCentered(GuiGraphics g, String crest, float cx, float cy, float size) {
        if (crest.isEmpty()) return;
        var pose = g.pose();
        pose.pushPose();
        pose.translate(cx, cy, 0);
        pose.scale(size / 32f, size / 32f, 1);
        g.blit(texture(crest), -16, -16, 0f, 0f, 32, 32, 32, 32);
        pose.popPose();
    }
}
