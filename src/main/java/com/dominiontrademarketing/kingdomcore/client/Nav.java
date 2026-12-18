package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;

import org.lwjgl.glfw.GLFW;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: moving back through Kingdom Core screens, like the Back of an RPG menu (Skyrim's Tab, FFXIV's cancel).
 *
 * <p>When one Kingdom screen leads to another (an NPC's "Buy gear" opens the shop, the King's "Open the bestiary" opens the
 * bestiary), the first one is remembered. The new screen shows "Blacksmith > Buy gear" in its header and a Back button;
 * Back, Backspace or the mouse's back button return to the NPC, while Esc still closes everything. Switching menu tabs
 * doesn't stack (tabs are side by side, not inside each other), and a screen opened fresh (by a key or a click on an NPC)
 * starts a new trail. The trail is forgotten a few seconds after all screens are closed.
 */
public final class Nav {
    private static final int MAX = 8;
    /** How long after a choice its new screen counts as coming from it (the server answers in well under a second). */
    private static final long LINK_MS = 4000;

    private record Entry(Screen screen, String title) {}

    private static final Deque<Entry> stack = new ArrayDeque<>();
    private static Screen leaving;
    private static long leavingAt;
    private static long closedAt = -1;
    private static boolean goingBack;

    private Nav() {}

    public static void init() {
        NeoForge.EVENT_BUS.addListener(Nav::onOpening);
        NeoForge.EVENT_BUS.addListener(Nav::onTick);
        NeoForge.EVENT_BUS.addListener(Nav::onKey);
        NeoForge.EVENT_BUS.addListener(Nav::onMouse);
    }

    /** A Kingdom screen ran a choice that asks the server for another screen: that screen will come from {@code from}. */
    public static void leaving(Screen from) {
        leaving = from;
        leavingAt = System.currentTimeMillis();
    }

    /** True for Kingdom Core's own screens. */
    public static boolean ours(Screen screen) {
        return screen instanceof LayoutCheck || KingdomMenu.tabOf(screen) != null;
    }

    /** True when the screen on show can go back to an earlier one. */
    public static boolean canBack() {
        return !stack.isEmpty();
    }

    /** Titles of the screens behind the current one, oldest first, for the breadcrumb. */
    public static List<String> trail() {
        List<String> out = new ArrayList<>();
        for (Iterator<Entry> it = stack.descendingIterator(); it.hasNext(); ) out.add(it.next().title());
        return out;
    }

    /** Goes back one screen. Returns false when there is nothing to go back to. */
    public static boolean back() {
        Entry e = stack.poll();
        if (e == null) return false;
        Minecraft mc = Minecraft.getInstance();
        goingBack = true;
        try {
            mc.setScreen(e.screen());
        } finally {
            goingBack = false;
        }
        return true;
    }

    private static void click() {
        Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 0.8f));
    }

    // ------------------------------------------------------------ minimum text size

    /** GUI scale our screens use at least (3 screen px per font px), when the window has room for it. */
    static final int MIN_SCALE = 3;
    private static boolean scaled;

    /**
     * Our screens never draw smaller than GUI scale 3 (letters 24 px tall at 1080p; XAG 101 asks 18 px at least). A player
     * on GUI scale 2 or 1 gets scale 3 while a Kingdom screen is open, if the window is big enough; the HUD and vanilla
     * screens keep their setting. Returns true when it changed the scale.
     */
    private static boolean raiseScale() {
        Minecraft mc = Minecraft.getInstance();
        var win = mc.getWindow();
        int fits = win.calculateScale(0, mc.isEnforceUnicode());
        int target = Math.min(MIN_SCALE, fits);
        if (win.getGuiScale() >= target) return false;
        win.setGuiScale(target);
        scaled = true;
        return true;
    }

    private static void restoreScale() {
        if (!scaled) return;
        scaled = false;
        Minecraft.getInstance().resizeDisplay();
    }

    private static void onOpening(ScreenEvent.Opening event) {
        Screen next = event.getNewScreen();
        if (next != null && ours(next)) raiseScale();
        if (goingBack || next == null || !ours(next)) return;
        Screen current = event.getCurrentScreen();
        Screen parent = null;
        if (current != null && ours(current) && current != next) parent = current;
        else if (leaving != null && System.currentTimeMillis() - leavingAt < LINK_MS) parent = leaving;
        leaving = null;
        closedAt = -1;
        if (parent == null) {
            stack.clear(); // opened fresh: a new trail
            return;
        }
        // tabs of the Kingdom menu sit side by side: switching between them isn't "going into" one
        if (KingdomMenu.tabOf(parent) != null && KingdomMenu.tabOf(next) != null) {
            stack.clear();
            return;
        }
        // the same screen sent again (after buying, say) replaces itself
        if (parent.getClass() == next.getClass() && parent.getTitle().getString().equals(next.getTitle().getString())) return;
        stack.push(new Entry(parent, parent.getTitle().getString()));
        while (stack.size() > MAX) stack.removeLast();
    }

    private static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null && ours(mc.screen)) {
            // a window resize puts the player's own scale back: raise it again and lay the screen out anew
            if (raiseScale()) mc.screen.resize(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        } else {
            restoreScale();
        }
        if (mc.screen != null) {
            closedAt = -1;
            return;
        }
        long now = System.currentTimeMillis();
        if (closedAt < 0) closedAt = now;
        else if (now - closedAt > LINK_MS && (leaving == null || now - leavingAt > LINK_MS)) {
            stack.clear();
            leaving = null;
        }
    }

    private static void onKey(ScreenEvent.KeyPressed.Pre event) {
        Screen screen = event.getScreen();
        if (event.getKeyCode() != GLFW.GLFW_KEY_BACKSPACE || !ours(screen) || screen.getFocused() instanceof EditBox) return;
        if (back()) {
            click();
            event.setCanceled(true);
        }
    }

    private static void onMouse(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_4 && ours(event.getScreen()) && back()) {
            click();
            event.setCanceled(true);
        }
    }

    /** The "< Back" button for a screen's header. Screens add it only when {@link #canBack()}. */
    public static AbstractWidget backButton(int x, int y) {
        return new BackButton(x, y);
    }

    /** Width of the Back button, for laying out the header. */
    public static int backWidth() {
        return Minecraft.getInstance().font.width("< Back") + 12;
    }

    private static final class BackButton extends AbstractWidget {
        BackButton(int x, int y) {
            super(x, y, backWidth(), 14, Component.literal("< Back"));
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            HudStyle.button(g, Minecraft.getInstance().font, "< Back", getX(), getY(), getWidth(), getHeight(), false, isHoveredOrFocused(), true);
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            back();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }
    }
}
