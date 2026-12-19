package com.dominiontrademarketing.kingdomcore.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * The answer to an action taken in a menu that stays open (network/StayOpen): chat is hidden behind a menu, so the
 * last system message after the action ("Bought ...", "You need 40 coins") shows in the menu's footer for a few
 * seconds instead of the key hints.
 */
public final class Notice {
    private static final long LISTEN_MS = 3000, SHOW_MS = 5000;
    private static long actedAt;
    private static long shownAt;
    private static String text = "";

    private Notice() {}

    public static void init() {
        NeoForge.EVENT_BUS.addListener(Notice::onChat);
    }

    /** An action was just sent from this screen: answers in the next few seconds show in its footer. */
    static void acting(Screen screen) {
        actedAt = System.currentTimeMillis();
        text = "";
    }

    private static void onChat(ClientChatReceivedEvent event) {
        if (!event.isSystem() || System.currentTimeMillis() - actedAt > LISTEN_MS) return;
        Screen s = Minecraft.getInstance().screen;
        if (!(s instanceof DialogScreen) && !(s instanceof WorkbenchScreen) && !(s instanceof WardrobeScreen)) return;
        String t = event.getMessage().getString().strip();
        if (t.isEmpty()) return;
        text = t;
        shownAt = System.currentTimeMillis();
    }

    /** Draws the notice in a footer row; false when there is none, so the key hints show instead. */
    static boolean draw(GuiGraphics g, Font font, int x, int y, int right) {
        if (text.isEmpty() || System.currentTimeMillis() - shownAt > SHOW_MS) return false;
        g.drawString(font, HudStyle.fit(font, text, right - x), x, y + 2, HudStyle.TEXT, false);
        return true;
    }
}
