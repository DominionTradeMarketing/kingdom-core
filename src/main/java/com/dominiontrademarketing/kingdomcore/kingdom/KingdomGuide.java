package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.rules.KingdomTiers;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.google.gson.JsonObject;

import net.minecraft.ChatFormatting;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;

/**
 * "Start your kingdom": the first steps from beating the Naga to a working Keep, one at a time, like an RPG's
 * quest tracker. The same step shows on the HUD's next-step box, at the top of the Kingdom Book (with the button
 * to press glowing) and in the guide dialog (/kingdom clan start). Beating the Naga for the first time opens the
 * guide once the player is back in the overworld, so the moment kingdoms unlock is the moment they're explained.
 */
public final class KingdomGuide {
    /** Kingdom land grows to this many blocks across, and must stay this far from town, spawn and boss gates. */
    static final int ROOM = (KingdomTiers.CELL * KingdomTiers.CELLS.get(KingdomTiers.MAX_TIER) / 2 + KingdomTiers.ZONE_BUFFER + 9) / 10 * 10;

    /** Players who just beat the Naga and get the guide when they're back from the arena (not saved: the HUD keeps showing the step). */
    private static final Set<UUID> PENDING = new HashSet<>();

    private KingdomGuide() {}

    /**
     * One step. {@code id}: naga, clan, heart, theme, keep, steward. {@code command} is what the step's button runs
     * (without the slash, "" for none; a trailing space means "type the rest in chat").
     */
    public record Step(int number, String id, String text, String detail, String button, String command, @Nullable GlobalPos where, String how) {}

    public static final int STEPS = 6;

    /** The step the player is on, or null once the kingdom is started (a Keep and a hired worker). */
    @Nullable
    public static Step step(ServerPlayer player) {
        MinecraftServer server = player.server;
        Clan clan = Kingdoms.clanOf(player);
        PlayerRecord r = KingdomData.get(server).player(player.getUUID());
        boolean naga = r.bossClears.contains("naga") || (clan != null && Kingdoms.bossBeaten(server, clan, "naga"));
        if (!naga) {
            return new Step(1, "naga", "Beat the Naga", "Kingdoms unlock once you or a clan mate beats the Naga at its boss gate.", "", "", null, "at its boss gate");
        }
        if (clan == null) {
            return new Step(2, "clan", "Found a clan", "Type a name in chat: /kingdom clan create <name>. Or ask a friend to invite you to theirs.",
                    "Found a clan", "kingdom clan create ", null, "/kingdom clan create <name>");
        }
        boolean king = Kingdoms.isKing(clan, player);
        String kingName = kingName(server, clan);
        if (!clan.hasHeart()) {
            return king
                    ? new Step(3, "heart", "Plant your Kingdom Heart",
                            "Walk out to open ground about " + ROOM + " blocks from town, spawn and boss gates, then press the button or type /kingdom clan heart. Your land is built around it.",
                            "Plant it here", "kingdom clan heart", null, "/kingdom clan heart, " + ROOM + "+ blocks from town")
                    : new Step(3, "heart", "Ask " + kingName + " to plant the Heart",
                            "Only the clan's King can plant the Kingdom Heart, out in the wild about " + ROOM + " blocks from town.", "", "", null, "only the King can");
        }
        GlobalPos heart = heartPos(clan);
        if (clan.themes.isEmpty()) {
            return king
                    ? new Step(4, "theme", "Choose your free theme",
                            "Press I for the Kingdom Book, open the Kingdom tab and click Choose under the look you like. More themes can be bought later.",
                            "Open the Kingdom tab", "kingdom clan book kingdom", heart, "press I, Kingdom tab")
                    : new Step(4, "theme", "Ask " + kingName + " to choose a theme",
                            "Only the King picks the clan's free starting theme, in the Kingdom Book's Kingdom tab.", "", "", heart, "in the Kingdom Book");
        }
        if (!clan.has("keep")) {
            String theme = clan.themes.iterator().next();
            return new Step(5, "keep", "Build the Keep on your Heart (free)",
                    "Press the button for a Keep blueprint and hold it: a green ghost shows where it goes. Right-click to set it down, slide it with the arrow keys if you like (the Heart moves with it), then right-click again to build.",
                    "Get the Keep blueprint", "kingdom clan blueprint keep " + theme, heart, "press I, Build tab, Keep");
        }
        if (ClanNpcs.slotsUsed(clan) == 0 && !clan.has("farm") && !clan.has("lumber_yard") && !clan.has("watchtower")) {
            // workers live in their building: without one, the Steward has nobody to offer (play test 2026-12-18)
            return new Step(6, "steward", "Build a Farm, then hire its Farmer",
                    "Workers need a building to work in. Press I, Build tab, and put a Farm (or a Lumber Yard or Watchtower) next to your Keep. Then the Steward can hire its worker.",
                    "Open the Build tab", "kingdom clan book build", heart, "press I, Build tab");
        }
        if (ClanNpcs.slotsUsed(clan) == 0) {
            return new Step(6, "steward", "Hire a worker from the Steward",
                    "Talk to the Steward in your Keep. Guards fight raids, a Farmer and a Miner fill the clan stock while you're away.",
                    "", "", heart, "in your Keep");
        }
        return null;
    }

    static String kingName(MinecraftServer server, Clan clan) {
        ServerPlayer k = server.getPlayerList().getPlayer(clan.king);
        if (k != null) return k.getGameProfile().getName();
        var profile = server.getProfileCache() == null ? null : server.getProfileCache().get(clan.king).orElse(null);
        return profile == null ? "your King" : profile.getName();
    }

    @Nullable
    static GlobalPos heartPos(Clan clan) {
        if (clan.heart == null) return null;
        ResourceLocation dim = ResourceLocation.tryParse(clan.heartDim);
        ResourceKey<Level> key = dim == null ? Level.OVERWORLD : ResourceKey.create(Registries.DIMENSION, dim);
        return GlobalPos.of(key, clan.heart);
    }

    /** The HUD's next step while the player is starting a kingdom (after the Naga), or null. */
    @Nullable
    public static JsonObject goal(ServerPlayer player) {
        Step s = step(player);
        if (s == null || s.id().equals("naga")) return null;
        JsonObject o = ClientSync.goalJson(s.text() + ": " + s.how(), s.where(), player);
        // "Your kingdom 3/6" with a progress bar above the step, like the Getting started path
        o.addProperty("path", "Your kingdom");
        o.addProperty("pathStep", s.number() - 1);
        o.addProperty("pathSteps", STEPS);
        return o;
    }

    /** The HUD's grey second line while another guide holds the HUD, like "Kingdom 3/6: Plant your Kingdom Heart", or null. */
    @Nullable
    public static String alsoLine(ServerPlayer player) {
        Step s = step(player);
        if (s == null || s.id().equals("naga")) return null;
        return "Kingdom " + s.number() + "/" + STEPS + ": " + s.text();
    }

    /** For the Kingdom Book: {"step", "number", "of", "text", "detail", "button", "command"}, or null when done. */
    @Nullable
    public static JsonObject json(ServerPlayer player) {
        Step s = step(player);
        if (s == null) return null;
        JsonObject o = new JsonObject();
        o.addProperty("step", s.id());
        o.addProperty("number", s.number());
        o.addProperty("of", STEPS);
        o.addProperty("text", s.text());
        o.addProperty("detail", s.detail());
        o.addProperty("button", s.button());
        o.addProperty("command", s.command());
        return o;
    }

    /** The guide: every step, done ones ticked, the current one as a button, later ones greyed out. */
    public static void open(ServerPlayer player) {
        Step now = step(player);
        ClientSync.Dialog d = new ClientSync.Dialog("Start your kingdom", "minecraft:white_banner");
        d.subtitle("A home base for your clan");
        if (now == null) {
            d.chip("Kingdom started", "good");
            d.greet("Your kingdom is up and running. Press I for the Kingdom Book to build more. Every building, upgrade and new tier costs clan coins only.");
        } else {
            d.chip("Step " + now.number() + " of " + STEPS, "info");
            d.greet(now.id().equals("naga") ? "Beat the Naga, and you can found a kingdom with your clan."
                    : "You beat the Naga, so your clan can found a kingdom! Here's how.");
        }
        String[][] all = {
                {"naga", "minecraft:iron_sword", "Beat the Naga"},
                {"clan", "minecraft:writable_book", "Found or join a clan"},
                {"heart", "minecraft:lodestone", "Plant the Kingdom Heart"},
                {"theme", "minecraft:white_banner", "Choose a free theme"},
                {"keep", "minecraft:stone_bricks", "Build the Keep"},
                {"steward", "minecraft:emerald", "Hire a worker from the Steward"}};
        d.section("Steps");
        int current = now == null ? STEPS + 1 : now.number();
        for (int i = 0; i < all.length; i++) {
            int n = i + 1;
            if (n < current) {
                d.info(all[i][1], n + ". " + all[i][2], "Done.");
                d.tag("\u2714");
            } else if (n == current) {
                if (now.command().isEmpty()) d.info(all[i][1], n + ". " + now.text(), now.detail());
                else d.action(all[i][1], n + ". " + now.text(), now.detail(), now.command());
                d.tag("Now");
            } else {
                d.locked(all[i][1], n + ". " + all[i][2], "After step " + (n - 1) + ".");
            }
        }
        d.after("Building costs coins only, no blocks or boss drops. The clan bank pays first and the builder covers the rest; "
                + "anyone can chip in from the Kingdom Book's Treasury tab. "
                + "The box on the right of your screen shows the current step too. Press I any time for the Kingdom Book.");
        d.close("Close");
        ClientSync.openDialog(player, d);
    }

    /** Called when a player's boss clear counts. The first Naga clear unlocks kingdoms: say so now, explain at home. */
    public static void onBossClear(ServerPlayer player, String bossId, boolean first) {
        if (!first || !bossId.equals("naga")) return;
        Clan clan = Kingdoms.clanOf(player);
        if (clan != null && clan.hasHeart()) return;
        player.sendSystemMessage(Component.literal("\uD83C\uDFF0 Kingdoms unlocked! Your clan can now plant a Kingdom Heart. ")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Chat.button("Show me how", "/kingdom clan start", "The steps to start your kingdom", ChatFormatting.GREEN)));
        PENDING.add(player.getUUID());
    }

    /** Opens the guide for players who beat the Naga, once they're back in the overworld and not in a screen fight. */
    public static void tick(MinecraftServer server) {
        if (PENDING.isEmpty() || server.getTickCount() % 20 != 0) return;
        PENDING.removeIf(id -> {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) return true;
            if (!p.level().dimension().equals(Level.OVERWORLD) || !p.isAlive()) return false;
            p.playNotifySound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.8f, 1.1f);
            open(p);
            return true;
        });
    }

    /** For the boot check: players waiting for the guide. */
    static boolean pending(UUID id) {
        return PENDING.contains(id);
    }
}
