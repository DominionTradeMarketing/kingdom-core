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

    /**
     * Screen pixels per font pixel for the in-game HUD: 2 at 1080p (letters 16 px tall, about the size of WoW's and
     * FFXIV's HUD text), 3 at 1440p, 4 at 4K. GUI scale "Auto" picks 4 at 1080p, which made the tracker, chat, titles and
     * bars twice that size and covered the world.
     */
    static int hudScale() {
        var win = Minecraft.getInstance().getWindow();
        return Math.max(2, (int) Math.round(win.getHeight() / 540.0));
    }

    /**
     * How much bigger the bottom cluster (hotbar, health, level bar, coins, skill slots) is drawn than the rest of the
     * HUD: it is what the player reads mid-fight, so it gets one screen pixel per font pixel more (3 at 1080p, 1.5x the
     * tracker and chat), but never more than the player's own GUI scale. Always a whole number of screen pixels per
     * font pixel, so nothing smears. Person, 2026-12-18, on the half-size HUD: "This section is too small".
     */
    static float bottomScale() {
        Minecraft mc = Minecraft.getInstance();
        var win = mc.getWindow();
        int own = win.calculateScale(mc.options.guiScale().get(), mc.isEnforceUnicode());
        int want = Math.min(own, hudScale() + 1);
        return Math.max(1f, want / (float) win.getGuiScale());
    }

    /** Starts drawing the bottom cluster: scaled by {@link #bottomScale()} around the bottom middle of the screen. */
    static void pushBottom(net.minecraft.client.gui.GuiGraphics g) {
        float s = bottomScale();
        g.pose().pushPose();
        g.pose().translate(g.guiWidth() / 2f, g.guiHeight(), 0);
        g.pose().scale(s, s, 1);
        g.pose().translate(-g.guiWidth() / 2f, -g.guiHeight(), 0);
    }

    /** The same size-up for what hangs from the top middle of the screen (the Tab player list). */
    static void pushTop(net.minecraft.client.gui.GuiGraphics g) {
        float s = bottomScale();
        g.pose().pushPose();
        g.pose().translate(g.guiWidth() / 2f, 0, 0);
        g.pose().scale(s, s, 1);
        g.pose().translate(-g.guiWidth() / 2f, 0, 0);
    }

    /**
     * The GUI scale for what is on show. Our screens: the player's scale, but never under 3 (XAG 101 asks 18 px letters at
     * least). Playing (no screen, or chat): the player's scale, but no bigger than {@link #hudScale()}, so the HUD stays a
     * thin frame round the world like other RPGs. Vanilla screens (inventory, options): the player's own scale.
     */
    static int wantedScale(Screen screen) {
        Minecraft mc = Minecraft.getInstance();
        var win = mc.getWindow();
        int own = win.calculateScale(mc.options.guiScale().get(), mc.isEnforceUnicode());
        if (screen != null && ours(screen)) return Math.max(own, Math.min(MIN_SCALE, win.calculateScale(0, mc.isEnforceUnicode())));
        if (screen == null || screen instanceof net.minecraft.client.gui.screens.ChatScreen) return Math.min(own, hudScale());
        return own;
    }

    /** Puts the GUI scale for {@code screen} in place. Returns true when it changed. */
    private static boolean applyScale(Screen screen) {
        var win = Minecraft.getInstance().getWindow();
        int want = wantedScale(screen);
        if (win.getGuiScale() == want) return false;
        win.setGuiScale(want);
        return true;
    }

    private static void onOpening(ScreenEvent.Opening event) {
        Screen next = event.getNewScreen();
        applyScale(next);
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
        // a window resize or the options screen puts the player's own scale back: set ours again and lay the screen out anew
        if (applyScale(mc.screen) && mc.screen != null) mc.screen.resize(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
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
