package com.dominiontrademarketing.kingdomcore.client;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * CI only (client started with -Dkingdom_core.layoutTest=&lt;screens.jsonl&gt;): lays out every screen the server's boot
 * check really sent (every NPC dialog, shop, skill tree, quest log, bestiary, kingdom book, station) at common window
 * sizes and GUI scales, and fails if a panel or button goes off screen, a button leaves its panel, two buttons overlap, or a screen reports text it would have to cut (bounty notices).
 * Each screen is also drawn once, so a crash in drawing code fails too. Logs KINGDOM_CORE_LAYOUT_TEST: PASS or FAIL, then quits.
 */
public final class LayoutTest {
    public static final String PREFIX = "KINGDOM_CORE_LAYOUT_TEST: ";

    /** GUI sizes (window size / GUI scale) to check. 427x240 is the smallest Minecraft allows. */
    static final int[][] SIZES = {
            {960, 540}, // 1920x1080, scale 2
            {640, 360}, // 1920x1080, scale 3
            {480, 270}, // 1920x1080, Auto (4)
            {427, 240}, // 854x480 window, Auto (2); also 2560x1440 Auto (6)
            {455, 256}, // 1366x768, Auto (3)
            {533, 300}, // 1600x900, Auto (3)
            {640, 400}, // 2560x1600, Auto (4)
    };

    private static boolean done;
    private static int waitTicks;

    private LayoutTest() {}

    public static void register() {
        if (System.getProperty("kingdom_core.layoutTest") == null) return;
        NeoForge.EVENT_BUS.addListener(LayoutTest::onTick);
    }

    private static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (done || mc.getOverlay() != null || mc.screen == null) return;
        if (waitTicks++ < 40) return; // let the title screen settle
        done = true;
        boolean pass;
        try {
            pass = run(mc, Path.of(System.getProperty("kingdom_core.layoutTest")));
        } catch (Exception e) {
            KingdomCore.LOGGER.error("Layout test threw", e);
            pass = false;
        }
        KingdomCore.LOGGER.info("{}{}", PREFIX, pass ? "PASS" : "FAIL");
        mc.stop();
    }

    private static boolean run(Minecraft mc, Path file) throws Exception {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        List<String> problems = new ArrayList<>();
        java.util.Map<String, Integer> kinds = new java.util.TreeMap<>();
        int checked = 0;
        int same = 0;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String raw : lines) {
            if (raw.isBlank()) continue;
            JsonObject rec = JsonParser.parseString(raw).getAsJsonObject();
            String kind = ClientState.str(rec, "screen");
            String label = kind + ":" + ClientState.str(rec, "name");
            // the same screen with the same data and HUD state lays out and draws exactly the same: check it once
            if (!seen.add(kind + "\n" + ClientState.str(rec, "sync") + "\n" + ClientState.str(rec, "json"))) {
                same++;
                continue;
            }
            ClientState.receive(ClientState.str(rec, "sync"));
            JsonObject data = JsonParser.parseString(ClientState.str(rec, "json")).getAsJsonObject();
            kinds.merge(kind, 1, Integer::sum);
            if (kind.equals("toast")) {
                // the top banner for rewards is HUD, not a screen: check its text fits and draw it once
                for (int[] size : SIZES) {
                    for (String t : RewardToasts.problems(data, size[0])) problems.add(label + " @" + size[0] + "x" + size[1] + ": " + t);
                    checked++;
                }
                try {
                    GuiGraphics g = new GuiGraphics(mc, mc.renderBuffers().bufferSource());
                    RewardToasts.draw(g, mc.font, RewardToasts.parse(data), 6, 20f);
                    g.flush();
                } catch (RuntimeException e) {
                    KingdomCore.LOGGER.error("Drawing {} threw", label, e);
                    problems.add(label + " draw threw " + e);
                }
                continue;
            }
            for (int[] size : SIZES) {
                Screen screen = ClientState.create(kind, data);
                if (screen == null) {
                    problems.add(label + " unknown screen");
                    break;
                }
                try {
                    screen.init(mc, size[0], size[1]);
                    check(screen, label, size[0], size[1], problems);
                } catch (RuntimeException e) {
                    KingdomCore.LOGGER.error("Layout of {} at {}x{} threw", label, size[0], size[1], e);
                    problems.add(label + " @" + size[0] + "x" + size[1] + " threw " + e);
                }
                checked++;
            }
            // draw it for real at GUI scale 2, 3 and 4 and check it reads well (client/Readability): a crash in drawing
            // code fails too, and each picture is saved in layout-shots/
            Screen screen = ClientState.create(kind, data);
            if (screen != null) {
                for (int scale : Readability.SCALES) {
                    Readability.Result r = Readability.check(mc, screen, label, scale, Path.of("layout-shots"));
                    if (Readability.strict(screen)) problems.addAll(r.problems());
                    else r.problems().forEach(p -> KingdomCore.LOGGER.warn("{}readability (not yet strict): {}", PREFIX, p));
                    r.notes().forEach(p -> KingdomCore.LOGGER.warn("{}readability: {}", PREFIX, p));
                }
            }
        }
        Readability.awaitPictures();
        KingdomCore.LOGGER.info("{}screens={} layouts={} repeats skipped={} problems={}", PREFIX, kinds, checked, same, problems.size());
        for (String p : problems) KingdomCore.LOGGER.error("{}{}", PREFIX, p);
        return !kinds.isEmpty() && problems.isEmpty();
    }

    static void check(Screen screen, String label, int w, int h, List<String> problems) {
        String at = label + " @" + w + "x" + h + ": ";
        int[] panel = screen instanceof LayoutCheck lc ? lc.layoutPanel() : new int[] {0, 0, w, h};
        int px = panel[0], py = panel[1], pw = panel[2], ph = panel[3];
        if (px < 2 || py < 2 || px + pw > w - 2 || py + ph > h - 2) {
            problems.add(at + "panel " + px + "," + py + " " + pw + "x" + ph + " goes off screen");
        }
        if (screen instanceof LayoutCheck lc) for (String t : lc.textProblems()) problems.add(at + t);
        List<AbstractWidget> widgets = new ArrayList<>();
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractWidget wd && wd.visible) widgets.add(wd);
        }
        for (AbstractWidget wd : widgets) {
            String name = "'" + wd.getMessage().getString() + "'";
            if (wd.getX() < 0 || wd.getY() < 0 || wd.getX() + wd.getWidth() > w || wd.getY() + wd.getHeight() > h) {
                problems.add(at + "button " + name + " off screen at " + wd.getX() + "," + wd.getY());
            } else if (KingdomMenu.isTab(wd)) {
                // the menu's tab row sits above the panel, by design
                if (wd.getY() + wd.getHeight() > py) problems.add(at + "menu tab " + name + " runs into the panel");
            } else if (wd.getX() < px || wd.getY() < py || wd.getX() + wd.getWidth() > px + pw || wd.getY() + wd.getHeight() > py + ph) {
                problems.add(at + "button " + name + " sticks out of the panel at " + wd.getX() + "," + wd.getY());
            }
        }
        for (int i = 0; i < widgets.size(); i++) {
            for (int j = i + 1; j < widgets.size(); j++) {
                AbstractWidget a = widgets.get(i);
                AbstractWidget b = widgets.get(j);
                boolean overlap = a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth()
                        && a.getY() < b.getY() + b.getHeight() && b.getY() < a.getY() + a.getHeight();
                if (overlap) problems.add(at + "buttons '" + a.getMessage().getString() + "' and '" + b.getMessage().getString() + "' overlap");
            }
        }
    }
}
