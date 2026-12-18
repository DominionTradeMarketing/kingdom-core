package com.dominiontrademarketing.kingdomcore.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector4f;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.math.Axis;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client only: makes party and clan mates easy to find (after Open Parties and Claims, which puts allies on Xaero's
 * maps at any distance, and MMO party markers like WoW's: a coloured outline and a marker over a mate's head).
 * <ul>
 * <li>A coloured outline (party blue, clan violet) on a mate you can't plainly see: behind a wall or more than
 * {@link #OUTLINE_FROM} blocks away. It shows through walls, like the Glowing effect, but only on your screen.</li>
 * <li>A marker over a mate's head with their face, name and distance, when they are far, hidden or past render
 * distance. A mate off screen gets the marker at the screen edge with an arrow pointing their way.</li>
 * <li>Their faces and names on Xaero's minimap and world map (client/map/MapMates), at any distance.</li>
 * </ul>
 * Positions come from the server twice a second (party/MatesSync); a mate close enough to be loaded uses their real,
 * smooth position instead.
 */
public final class MatesClient {
    public static final int PARTY = 0x7FD4FF;
    public static final int CLAN = 0xC890FF;
    /** Draft: a mate this far away or more gets the outline even in plain view, blocks. */
    static final double OUTLINE_FROM = 12;
    /** Draft: a mate in plain view closer than this needs no marker (their name tag says it), blocks. */
    static final double MARKER_FROM = 24;

    private static final int TEXT = 0xFFF0ECE4;
    private static final int MUTED = 0xFFA8A298;
    private static final int OUTLINE_DARK = 0xFF15120E;

    /** One mate from the last update. */
    public static final class Mate {
        public final UUID id;
        public final String name, kind, dim;
        public final boolean leader, dead;
        public final double hp;
        double fromX, fromY, fromZ, x, y, z;
        long at;
        /** Set each client tick: whether they get the outline or a marker on screen. */
        boolean outline, marker;

        Mate(UUID id, String name, String kind, String dim, boolean leader, boolean dead, double hp) {
            this.id = id;
            this.name = name;
            this.kind = kind;
            this.dim = dim;
            this.leader = leader;
            this.dead = dead;
            this.hp = hp;
        }

        public boolean party() {
            return kind.equals("party");
        }

        public int color() {
            return party() ? PARTY : CLAN;
        }

        /** Glides from the last drawn spot to the new one over one update (0.5 s, party/MatesSync). */
        double[] lerped(long now) {
            double t = Math.min(1, (now - at) / 500_000_000.0);
            return new double[] {fromX + (x - fromX) * t, fromY + (y - fromY) * t, fromZ + (z - fromZ) * t};
        }
    }

    private static List<Mate> mates = List.of();
    private static final Map<UUID, Mate> BY_ID = new HashMap<>();
    /** Mate ids that get the outline right now (read by the glow mixins every frame). */
    private static volatile Set<UUID> outlined = Set.of();

    private static Matrix4f projection;
    private static int lastMarkers, lastEdge;

    private MatesClient() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(MatesClient::onRegisterGuiLayers);
        NeoForge.EVENT_BUS.addListener(MatesClient::onClientTick);
        NeoForge.EVENT_BUS.addListener(MatesClient::onRenderLevel);
        NeoForge.EVENT_BUS.addListener(MatesClient::onLoggingOut);
        NeoForge.EVENT_BUS.addListener(MatesClient::onNameTag);
        com.dominiontrademarketing.kingdomcore.client.map.MapMates.init();
    }

    // ------------------------------------------------------------ data

    /** A new list from the server (party/MatesSync). */
    public static void receive(String json) {
        List<Mate> out = new ArrayList<>();
        long now = System.nanoTime();
        try {
            for (JsonElement e : JsonParser.parseString(json).getAsJsonArray()) {
                JsonObject o = e.getAsJsonObject();
                UUID id = UUID.fromString(o.get("id").getAsString());
                Mate m = new Mate(id, ClientState.str(o, "name"), ClientState.str(o, "kind"), ClientState.str(o, "dim"),
                        ClientState.bool(o, "leader"), ClientState.bool(o, "dead"), o.has("hp") ? o.get("hp").getAsDouble() : 1);
                m.x = o.get("x").getAsDouble();
                m.y = o.get("y").getAsDouble();
                m.z = o.get("z").getAsDouble();
                Mate old = BY_ID.get(id);
                if (old != null && old.dim.equals(m.dim)) {
                    // glide from where they were drawn to the new spot over the next update
                    double[] p = old.lerped(now);
                    m.fromX = p[0];
                    m.fromY = p[1];
                    m.fromZ = p[2];
                    m.outline = old.outline;
                    m.marker = old.marker;
                } else {
                    m.fromX = m.x;
                    m.fromY = m.y;
                    m.fromZ = m.z;
                }
                m.at = now;
                out.add(m);
            }
        } catch (RuntimeException ex) {
            KingdomCore.LOGGER.warn("Kingdom Core: bad mates update", ex);
            return;
        }
        BY_ID.clear();
        for (Mate m : out) BY_ID.put(m.id, m);
        mates = List.copyOf(out);
    }

    /** Every mate from the last update (any dimension). */
    public static List<Mate> all() {
        return mates;
    }

    /** Mates in the dimension the player is in. */
    public static List<Mate> here() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mates.isEmpty()) return List.of();
        String dim = mc.level.dimension().location().toString();
        List<Mate> out = new ArrayList<>();
        for (Mate m : mates) if (m.dim.equals(dim)) out.add(m);
        return out;
    }

    /** Where to draw a mate this frame: their loaded entity if there is one, else the glide between updates. */
    public static Vec3 position(Mate m, float partial) {
        Entity e = entity(m);
        if (e != null) return e.getPosition(partial);
        double[] p = m.lerped(System.nanoTime());
        return new Vec3(p[0], p[1], p[2]);
    }

    /** Outline colour for an entity that's a hidden or far mate, else -1 (mixin on Entity.getTeamColor). */
    public static int outlineColor(Entity e) {
        if (!outlined.contains(e.getUUID()) || !e.level().isClientSide()) return -1;
        Mate m = BY_ID.get(e.getUUID());
        return m == null ? -1 : m.color();
    }

    /** True for a mate that gets the outline right now (mixin on Minecraft.shouldEntityAppearGlowing). */
    public static boolean outlined(Entity e) {
        return !outlined.isEmpty() && outlined.contains(e.getUUID()) && e.level().isClientSide();
    }

    private static final ResourceLocation ICON_FONT = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "icons");

    /** Crossed swords for a party mate, a banner for a clan mate, then a space; null for anyone else. */
    @Nullable
    public static Component icon(UUID player) {
        Mate m = BY_ID.get(player);
        if (m == null) return null;
        return Component.literal(m.party() ? "\ue000" : "\ue001").withStyle(st -> st.withFont(ICON_FONT))
                .append(Component.literal(" "));
    }

    /**
     * Name tags over players: the same "Lv 12 [Adventurer] Name" the player list shows (the server sets it there),
     * with the party or clan icon in front for your mates.
     */
    private static void onNameTag(RenderNameTagEvent event) {
        if (!(event.getEntity() instanceof net.minecraft.world.entity.player.Player p)) return;
        Minecraft mc = Minecraft.getInstance();
        PlayerInfo info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(p.getUUID());
        Component name = info != null && info.getTabListDisplayName() != null ? info.getTabListDisplayName() : event.getContent();
        Component icon = icon(p.getUUID());
        if (icon == null && name == event.getContent()) return;
        event.setContent(icon == null ? name : Component.empty().append(icon).append(name));
    }

    /** Play test: mates in the last update, outlined now, markers drawn last frame, of them at the screen edge. */
    public static int[] counts() {
        return new int[] {mates.size(), outlined.size(), lastMarkers, lastEdge};
    }

    @Nullable
    private static Entity entity(Mate m) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !m.dim.equals(mc.level.dimension().location().toString())) return null;
        Entity p = mc.level.getPlayerByUUID(m.id);
        if (p != null) return p;
        // made-up mates in the play test stand in for a player with another entity
        for (Entity e : mc.level.entitiesForRendering()) if (e.getUUID().equals(m.id)) return e;
        return null;
    }

    // ------------------------------------------------------------ tick

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (mc.player.tickCount % 2 != 0) return;
        if (mates.isEmpty()) {
            if (!outlined.isEmpty()) outlined = Set.of();
            return;
        }
        Vec3 eye = mc.player.getEyePosition();
        Set<UUID> glow = new HashSet<>();
        String dim = mc.level.dimension().location().toString();
        for (Mate m : mates) {
            m.outline = false;
            m.marker = false;
            if (!m.dim.equals(dim)) continue;
            Entity e = entity(m);
            if (e == null) {
                m.marker = true; // past render distance: only the marker can show them
                continue;
            }
            double dist = e.position().distanceTo(mc.player.position());
            boolean seen = canSee(mc, eye, e);
            m.outline = !seen || dist >= OUTLINE_FROM;
            m.marker = !seen || dist >= MARKER_FROM;
            if (m.outline) glow.add(m.id);
        }
        outlined = Set.copyOf(glow);
    }

    /** True if nothing solid is between the eye and the mate's head or middle. */
    private static boolean canSee(Minecraft mc, Vec3 eye, Entity e) {
        Vec3 head = e.getEyePosition();
        Vec3 mid = e.position().add(0, e.getBbHeight() * 0.5, 0);
        for (Vec3 to : new Vec3[] {head, mid}) {
            var hit = mc.level.clip(new ClipContext(eye, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() == HitResult.Type.MISS) return true;
        }
        return false;
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        mates = List.of();
        BY_ID.clear();
        outlined = Set.of();
    }

    // ------------------------------------------------------------ first-person markers

    private static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        projection = new Matrix4f(event.getProjectionMatrix());
    }

    private static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.CROSSHAIR, ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "mate_markers"), MatesClient::render);
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        lastMarkers = 0;
        lastEdge = 0;
        if (mc.player == null || mc.level == null || projection == null || mc.options.hideGui || mates.isEmpty()) return;
        float partial = delta.getGameTimeDeltaPartialTick(false);
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 cam = camera.getPosition();
        Matrix4f view = new Matrix4f().rotation(camera.rotation().conjugate(new Quaternionf()));
        Matrix4f clip = new Matrix4f(projection).mul(view);
        int w = g.guiWidth(), h = g.guiHeight();
        for (Mate m : here()) {
            if (!m.marker) continue;
            Vec3 at = position(m, partial).add(0, 2.35, 0);
            Vector4f v = new Vector4f((float) (at.x - cam.x), (float) (at.y - cam.y), (float) (at.z - cam.z), 1f);
            clip.transform(v);
            double dist = at.distanceTo(cam);
            boolean behind = v.w <= 0.05f;
            float nx = v.x / Math.abs(v.w), ny = v.y / Math.abs(v.w);
            if (behind) {
                nx = -nx;
                ny = -ny;
            }
            float sx = (nx * 0.5f + 0.5f) * w, sy = (1 - (ny * 0.5f + 0.5f)) * h;
            int margin = 18;
            boolean onScreen = !behind && sx >= margin && sx <= w - margin && sy >= margin && sy <= h - margin;
            if (onScreen) {
                drawMarker(g, mc.font, m, Math.round(sx), Math.round(sy), dist);
            } else {
                drawEdge(g, mc.font, m, w, h, nx, ny, behind, margin, dist);
                lastEdge++;
            }
            lastMarkers++;
        }
    }

    /** Face with a coloured frame, a small health bar for party mates, and "Name 120m" under it. */
    private static void drawMarker(GuiGraphics g, Font font, Mate m, int cx, int cy, double dist) {
        int size = 10;
        int fx = cx - size / 2, fy = cy - size;
        face(g, m, fx, fy, size);
        String text = (m.leader ? "★ " : "") + m.name;
        String d = distance(dist);
        g.pose().pushPose();
        g.pose().translate(cx, fy + size + 3, 0);
        g.pose().scale(0.75f, 0.75f, 1);
        int tw = font.width(text), dw = font.width(d), total = tw + 4 + dw;
        int left = -total / 2;
        g.fill(left - 3, -2, left + total + 3, font.lineHeight, 0x90000000);
        g.drawString(font, text, left, 0, m.dead ? 0xFFE05050 : 0xFF000000 | m.color(), true);
        g.drawString(font, d, left + tw + 4, 0, MUTED, true);
        g.pose().popPose();
    }

    /** At the screen edge: the face and an arrow pointing toward the mate, and the distance. */
    private static void drawEdge(GuiGraphics g, Font font, Mate m, int w, int h, float nx, float ny, boolean behind, int margin, double dist) {
        // direction from screen centre, pushed out to the edge of a box inset by margin
        float dx = nx * w / 2f, dy = -ny * h / 2f;
        if (Math.abs(dx) < 1e-4f && Math.abs(dy) < 1e-4f) dy = 1; // straight behind: show at the bottom
        float hw = w / 2f - margin, hh = h / 2f - margin;
        float k = Math.min(hw / Math.max(1e-4f, Math.abs(dx)), hh / Math.max(1e-4f, Math.abs(dy)));
        float ex = w / 2f + dx * k, ey = h / 2f + dy * k;
        int size = 10;
        int fx = Math.round(ex) - size / 2, fy = Math.round(ey) - size / 2;
        face(g, m, fx, fy, size);
        // arrow just outside the face, pointing away from the centre
        float ang = (float) Math.atan2(dy, dx);
        g.pose().pushPose();
        g.pose().translate(ex + Math.cos(ang) * 10, ey + Math.sin(ang) * 10, 0);
        g.pose().mulPose(Axis.ZP.rotation(ang + (float) Math.PI / 2));
        g.drawString(font, "▲", -font.width("▲") / 2, -4, 0xFF000000 | m.color(), true);
        g.pose().popPose();
        String d = distance(dist);
        g.pose().pushPose();
        float ty = ey - size / 2f - 8 < 2 ? ey + size / 2f + 2 : ey - size / 2f - 8;
        g.pose().translate(ex, ty, 0);
        g.pose().scale(0.75f, 0.75f, 1);
        g.drawString(font, d, -font.width(d) / 2, 0, TEXT, true);
        g.pose().popPose();
    }

    /** A player's face with a dark rim and a coloured frame; red-tinted when they're down. */
    public static void face(GuiGraphics g, Mate m, int x, int y, int size) {
        g.fill(x - 2, y - 2, x + size + 2, y + size + 2, OUTLINE_DARK);
        g.fill(x - 1, y - 1, x + size + 1, y + size + 1, 0xFF000000 | m.color());
        PlayerFaceRenderer.draw(g, skin(m.id), x, y, size);
        if (m.dead) g.fill(x, y, x + size, y + size, 0x90C02020);
        if (m.party() && !m.dead) {
            int bw = size + 2;
            g.fill(x - 1, y + size + 1, x - 1 + bw, y + size + 3, 0xFF301010);
            int fill = (int) Math.round(bw * Math.max(0, Math.min(1, m.hp)));
            int c = m.hp > 0.5 ? 0xFF3CC83C : m.hp > 0.25 ? 0xFFE0B040 : 0xFFE03C3C;
            g.fill(x - 1, y + size + 1, x - 1 + fill, y + size + 3, c);
        }
    }

    public static PlayerSkin skin(UUID id) {
        Minecraft mc = Minecraft.getInstance();
        PlayerInfo info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(id);
        return info != null ? info.getSkin() : DefaultPlayerSkin.get(id);
    }

    public static String distance(double blocks) {
        return blocks >= 1000 ? String.format(java.util.Locale.ROOT, "%.1fkm", blocks / 1000) : Math.round(blocks) + "m";
    }
}
