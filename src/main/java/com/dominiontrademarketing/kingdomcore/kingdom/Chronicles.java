package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.Map;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.rules.Chronicle;
import com.dominiontrademarketing.kingdomcore.rules.ThemeDefinition;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/**
 * Theme chronicles: a short story chain for each theme the clan has unlocked (kingdom_chronicles/&lt;theme&gt;.json).
 * Steps ask the clan to build in that theme, fill the stock or win raids, and pay clan coins and theme components.
 * The Steward shows them.
 */
public final class Chronicles {
    private Chronicles() {}

    /** Highest level of a module built in a theme. */
    static int themedLevel(Clan clan, String module, String theme) {
        int best = 0;
        for (Clan.PlacedModule m : clan.modules) if (m.module.equals(module) && m.theme.equals(theme)) best = Math.max(best, m.level);
        return best;
    }

    public static boolean met(Clan clan, Chronicle c, Chronicle.Step step) {
        return Chronicle.met(step, themedLevel(clan, step.target(), c.theme()), clan.stock.getOrDefault(step.target(), 0), clan.raidsWon);
    }

    static String progress(Clan clan, Chronicle c, Chronicle.Step step) {
        return switch (step.type()) {
            case BUILD -> {
                int lv = themedLevel(clan, step.target(), c.theme());
                yield lv >= step.level() ? "built" : lv > 0 ? "level " + Kingdoms.roman(lv) + " of " + Kingdoms.roman(step.level()) : "not built";
            }
            case STOCK -> Math.min(step.count(), clan.stock.getOrDefault(step.target(), 0)) + "/" + step.count() + " in stock";
            case RAIDS -> Math.min(step.count(), clan.raidsWon) + "/" + step.count() + " raids won";
        };
    }

    /** Finishes the current step of a theme's chronicle. Returns why it can't, or null. */
    public static String complete(MinecraftServer server, Clan clan, String theme) {
        Chronicle c = Definitions.chronicles().get(theme);
        if (c == null) return "There's no chronicle for " + theme + ".";
        if (!clan.themes.contains(theme)) return "Unlock the " + themeName(theme) + " theme first.";
        int done = clan.chronicles.getOrDefault(theme, 0);
        Chronicle.Step step = c.current(done);
        if (step == null) return "The " + c.name() + " is already complete.";
        if (!met(clan, c, step)) return "Not yet: " + step.text() + " (" + progress(clan, c, step) + ")";
        if (step.type() == Chronicle.Type.STOCK) {
            int left = clan.stock.getOrDefault(step.target(), 0) - step.count();
            if (left > 0) clan.stock.put(step.target(), left);
            else clan.stock.remove(step.target());
        }
        clan.bank += step.coins();
        for (Map.Entry<String, Integer> e : step.stock().entrySet()) clan.stock.merge(e.getKey(), e.getValue(), Integer::sum);
        clan.chronicles.put(theme, done + 1);
        KingdomData.get(server).setDirty();
        boolean finished = c.current(done + 1) == null;
        Kingdoms.tell(server, clan, Component.literal("📜 " + c.name() + ": \"" + step.name() + "\" done! +" + step.coins() + " clan coins"
                + (step.stock().isEmpty() ? "" : " and " + Kingdoms.describe(step.stock()) + " for the stock") + "."
                + (finished ? " The chronicle is complete!" : "")).withStyle(ChatFormatting.GOLD));
        return null;
    }

    public static Component complete(ServerPlayer player, String theme) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        String problem = complete(player.server, clan, theme);
        if (problem != null) return Chat.error(problem);
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.7f, 1f);
        return Component.empty();
    }

    static String themeName(String theme) {
        ThemeDefinition t = Definitions.themes().get(theme);
        return t == null ? theme : t.name();
    }

    /** The chronicle screen: each unlocked theme's current step, with a button when it's ready. */
    public static void open(ServerPlayer player) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) {
            player.sendSystemMessage(Chat.error("You're not in a clan."));
            return;
        }
        ClientSync.Dialog d = new ClientSync.Dialog("Kingdom Chronicles", "minecraft:writable_book");
        d.line("Each theme you unlock has a story for your kingdom. Finish its steps for clan coins and theme components.");
        int buttons = 0;
        for (String theme : clan.themes) {
            Chronicle c = Definitions.chronicles().get(theme);
            if (c == null) continue;
            int done = clan.chronicles.getOrDefault(theme, 0);
            Chronicle.Step step = c.current(done);
            if (step == null) {
                d.line("§6" + c.name() + "§r §a(complete)");
                continue;
            }
            d.line("§6" + c.name() + "§r §7(" + themeName(theme) + ", step " + (done + 1) + "/" + c.steps().size() + ")");
            if (done == 0 && !c.intro().isEmpty() && clan.themes.size() <= 2) d.line("§7§o" + c.intro());
            boolean ready = met(clan, c, step);
            d.line((ready ? "§a" : "§f") + step.name() + ": §r" + step.text() + " §7(" + progress(clan, c, step) + ")");
            if (ready && buttons < 5) {
                d.button("Complete \"" + step.name() + "\" (+" + step.coins() + " coins)", "kingdom clan chronicle " + theme, "");
                buttons++;
            }
        }
        if (clan.themes.isEmpty()) d.line("Unlock a theme in the Blueprint book to start one.");
        d.close("Close");
        ClientSync.openDialog(player, d);
    }
}
