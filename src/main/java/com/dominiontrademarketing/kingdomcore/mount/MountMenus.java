package com.dominiontrademarketing.kingdomcore.mount;

import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.npc.TownNpcs;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/**
 * The Stablemaster's screen and the Mount Journal. Both list every mount; the Stablemaster also sells mounts and
 * patches up knocked-out ones. Choosing a mount and changing its coat work from either.
 */
public final class MountMenus {
    private MountMenus() {}

    public static boolean atStable(ServerPlayer player) {
        return NpcManager.isNear(player, NpcManager.Role.STABLEMASTER);
    }

    /** Opens the Stablemaster's screen (when next to them) or the Mount Journal. */
    public static void open(ServerPlayer player) {
        Mounts.syncRoost(player);
        boolean stable = atStable(player);
        ClientSync.Dialog d = new ClientSync.Dialog(stable ? NpcManager.Role.STABLEMASTER.title() : "Mount Journal", "minecraft:saddle");
        if (!stable) d.tab("mounts"); // the Mounts tab of the Kingdom menu
        MountData.Stable s = Mounts.stable(player);
        MountDefinition active = Mounts.get(s.active);
        long coins = Coins.balance(player.server, player.getUUID());
        if (stable) {
            d.subtitle("Mounts, coats and care");
            d.greet(TownNpcs.greeting(NpcManager.Role.STABLEMASTER, player));
        } else {
            d.subtitle("Every mount, and how to get it");
        }
        d.chip(active != null ? "Whistle calls: " + active.name() : "No mount yet", active != null ? "good" : "bad");
        int wait = Mounts.recoverySeconds(player);
        if (wait > 0) d.chip("Resting " + wait + "s", "bad");
        d.chip(coins + " coins", "info");

        MountDefinition starter = Mounts.all().values().stream().filter(MountDefinition::starter).findFirst().orElse(null);
        if (starter != null && !s.owned.contains(starter.id())) {
            if (stable) d.action(starter.icon(), "Claim your " + starter.name(), "Free · " + stats(starter), "kingdom mount claim");
            else d.locked(starter.icon(), "Free " + starter.name(), "Ask the Stablemaster in town (/stable)");
        }
        if (wait > 0 && active != null) {
            int cost = Mounts.settings().healCost();
            d.action("minecraft:golden_carrot", "Revive your " + active.name() + " now", cost + " coins · or wait " + wait + "s for free", "kingdom mount heal");
        }

        if (!s.owned.isEmpty()) {
            d.section("Your mounts");
            for (MountDefinition def : Mounts.all().values()) {
                if (!s.owned.contains(def.id())) continue;
                String stats = MountProgress.levelText(def, s) + " · " + stats(def);
                if (def.id().equals(s.active)) d.action(def.icon(), "Whistle your " + def.name(), stats, "kingdom mount whistle");
                else d.action(def.icon(), "Ride the " + def.name(), stats, "kingdom mount choose " + def.id());
            }
            if (active != null && active.coats().size() > 1) {
                d.section(active.name() + " coats");
                String current = s.coat(active);
                for (MountDefinition.Coat coat : active.coats().values()) {
                    if (coat.id().equals(current)) d.info("minecraft:leather_horse_armor", coat.name(), "Your " + active.name() + " wears this now").tag("Wearing");
                    else d.action("minecraft:leather_horse_armor", coat.name(), "Free · change any time", "kingdom mount coat " + coat.id());
                }
            }
        }

        if (!s.owned.isEmpty()) upgrades(d, s, stable);

        boolean anyForSale = false;
        for (MountDefinition def : Mounts.all().values()) {
            if (s.owned.contains(def.id()) || !def.soldAtStable()) continue;
            if (!anyForSale) d.section(stable ? "Ready to claim" : "At the Stable");
            anyForSale = true;
            String detail = (def.price() > 0 ? def.price() + " coins" : "Free") + " · " + stats(def);
            String needs = questNeeded(player, def);
            if (needs != null) d.locked(def.icon(), def.name(), "First finish the bounty '" + needs + "' (Bounty Board) · " + stats(def));
            else if (stable) d.action(def.icon(), (def.price() > 0 ? "Buy a " : "Claim a ") + def.name(), detail, "kingdom mount buy " + def.id());
            else d.locked(def.icon(), def.name(), detail + " · claim it from the Stablemaster");
        }
        boolean anyElse = false;
        for (MountDefinition def : Mounts.all().values()) {
            if (s.owned.contains(def.id()) || def.soldAtStable() || def.starter()) continue;
            if (!anyElse) d.section("Found elsewhere");
            anyElse = true;
            d.locked(def.icon(), def.name(), def.how().isEmpty() ? stats(def) : def.how());
        }
        d.after("Alt+R whistles your mount · Ctrl+R opens this journal");
        if (!s.owned.isEmpty()) {
            d.section("Settings");
            if (s.stay) d.action("minecraft:lead", "Mount stays put: ON", "It waits where you step off. Tap to send it home " + Mounts.settings().leaveSeconds() + "s after you step off", "kingdom mount stay off");
            else d.action("minecraft:lead", "Mount stays put: OFF", "It goes home " + Mounts.settings().leaveSeconds() + "s after you step off. Tap to make it wait for you", "kingdom mount stay on");
        }
        d.after(s.stay ? "Your mount waits where you leave it. It still goes home if you go far away or log off, so it is never lost."
                : "Your mount goes home " + Mounts.settings().leaveSeconds() + "s after you step off, so it is never lost.");
        if (stable) com.dominiontrademarketing.kingdomcore.accessory.AccessoryShop.charmRow(player, NpcManager.Role.STABLEMASTER, d);
        d.close(stable ? "Goodbye" : "Close");
        ClientSync.openDialog(player, d);
    }

    /** Stable upgrades (bought here, used by every mount) and the saddlebags button. */
    private static void upgrades(ClientSync.Dialog d, MountData.Stable s, boolean stable) {
        MountSettings set = Mounts.settings();
        d.section("Stable upgrades (all your mounts)");
        for (MountUpgrade u : MountUpgrade.values()) {
            int rank = s.upgrade(u);
            int max = u.maxRank(set);
            String now = rank > 0 ? "Rank " + rank + "/" + max + ": " + u.effect(set, rank) : "Not bought yet";
            if (rank >= max) {
                d.action(u.icon(), u.title() + " (max)", now, u == MountUpgrade.SADDLEBAGS ? "kingdom mount bags" : "kingdom mount journal");
                continue;
            }
            int cost = u.costs(set).get(rank);
            String next = "Rank " + (rank + 1) + ": " + u.effect(set, rank + 1) + " for " + cost + " coins";
            if (stable) d.action(u.icon(), (rank == 0 ? "Buy " : "Upgrade ") + u.title(), next + " · " + now, "kingdom mount upgrade " + u.id());
            else d.info(u.icon(), u.title(), now + " · next: " + next + " at the Stablemaster");
        }
        int bagRank = s.upgrade(MountUpgrade.SADDLEBAGS);
        if (bagRank > 0) {
            d.action("minecraft:chest", "Open saddlebags", MountBags.used(s) + "/" + bagRank * 9 + " slots used · or sneak + right-click your mount", "kingdom mount bags");
        }
    }

    /** The name of the quest the player must finish before buying {@code def} (without a "Stable: " prefix), or null. */
    @javax.annotation.Nullable
    static String questNeeded(ServerPlayer player, MountDefinition def) {
        if (def.requiresQuest().isEmpty()) return null;
        var record = com.dominiontrademarketing.kingdomcore.data.KingdomData.get(player.server).player(player.getUUID());
        if (record.completedQuests.contains(def.requiresQuest())) return null;
        var q = com.dominiontrademarketing.kingdomcore.data.Definitions.quests().get(def.requiresQuest());
        String name = q != null ? q.name() : def.requiresQuest();
        int colon = name.indexOf(": ");
        return colon >= 0 ? name.substring(colon + 2) : name;
    }

    /** "8 blocks/s · jumps 3 · 30 health", for menus. */
    static String stats(MountDefinition def) {
        double j = def.jumpBlocks();
        String jump = j == Math.floor(j) ? Integer.toString((int) j) : Double.toString(j);
        String armor = def.armor() > 0 ? " · " + (int) def.armor() + " armor" : "";
        String perks = def.perks().isEmpty() ? "" : " · " + String.join(", ", def.perks().stream().map(MountPerks::describe).map(t -> t.substring(0, t.indexOf(':') > 0 ? t.indexOf(':') : t.length())).toList());
        return def.blocksPerSecond() + " blocks/s · jumps " + jump + " · " + (int) def.health() + " health" + armor + perks;
    }

    // ------------------------------------------------------------ actions (from the buttons)

    public static Component claim(ServerPlayer player) {
        if (!atStable(player)) return Chat.error("Stand next to the Stablemaster.");
        MountDefinition starter = Mounts.all().values().stream().filter(MountDefinition::starter).findFirst().orElse(null);
        if (starter == null) return Chat.error("The Stablemaster has no starter mount (data file missing).");
        if (Mounts.stable(player).owned.contains(starter.id())) return Chat.info("You already have your " + starter.name() + ".");
        Mounts.give(player, starter.id());
        Mounts.stable(player).active = starter.id();
        MountData.get(player.server).setDirty();
        swapOut(player, starter.id());
        player.level().playSound(null, player.blockPosition(), SoundEvents.HORSE_SADDLE, SoundSource.PLAYERS, 1.0f, 1.0f);
        open(player);
        return Component.literal("The " + starter.name() + " is yours! Press Alt+R anywhere to whistle for it. It trots right over lakes and rivers. ").withStyle(ChatFormatting.GREEN)
                .append(Chat.button("Whistle now", "/kingdom mount whistle", "Call your mount", ChatFormatting.AQUA));
    }

    public static Component buy(ServerPlayer player, String id) {
        if (!atStable(player)) return Chat.error("Stand next to the Stablemaster.");
        MountDefinition def = Mounts.get(id);
        if (def == null || !def.soldAtStable()) return Chat.error("The Stablemaster doesn't sell that.");
        if (Mounts.stable(player).owned.contains(id)) return Chat.info("You already own a " + def.name() + ".");
        String needs = questNeeded(player, def);
        if (needs != null) return Chat.error("First finish the bounty '" + needs + "' from the Bounty Board.");
        if (!Coins.spend(player, def.price())) return Chat.error("A " + def.name() + " costs " + def.price() + " coins.");
        Mounts.give(player, id);
        Mounts.stable(player).active = id;
        MountData.get(player.server).setDirty();
        swapOut(player, id);
        player.level().playSound(null, player.blockPosition(), SoundEvents.HORSE_SADDLE, SoundSource.PLAYERS, 1.0f, 1.0f);
        open(player);
        String got = def.price() > 0 ? "You bought a " + def.name() + " for " + def.price() + " coins." : "The " + def.name() + " is yours!";
        return Component.literal(got + " Your whistle now calls it.").withStyle(ChatFormatting.GREEN);
    }

    public static Component choose(ServerPlayer player, String id) {
        MountDefinition def = Mounts.get(id);
        MountData.Stable s = Mounts.stable(player);
        if (def == null || !s.owned.contains(id)) return Chat.error("You don't own that mount.");
        s.active = id;
        MountData.get(player.server).setDirty();
        swapOut(player, id);
        open(player);
        return Component.literal("Your whistle now calls the " + def.name() + ".").withStyle(ChatFormatting.AQUA);
    }

    /** If a different mount is out, sends it home, and if the player was riding it, puts them on {@code id} instead. */
    private static void swapOut(ServerPlayer player, String id) {
        MountEntity out = Mounts.outFor(player);
        if (out == null || id.equals(out.mountId())) return;
        // the one that's out goes home and the new pick comes straight over
        Mounts.sendHome(player, true);
        player.sendSystemMessage(Mounts.summon(player));
    }

    /** The "stays put" setting: on = the mount waits where you step off; off = it goes home after leave_seconds. */
    public static Component stay(ServerPlayer player, boolean on) {
        MountData.Stable s = Mounts.stable(player);
        s.stay = on;
        MountEntity out = Mounts.outFor(player);
        if (out != null) out.lastRidden = player.serverLevel().getGameTime(); // the timer starts fresh either way
        MountData.get(player.server).setDirty();
        open(player);
        return Chat.info(on ? "Your mount will wait where you step off." : "Your mount will go home " + Mounts.settings().leaveSeconds() + "s after you step off.");
    }

    public static Component coat(ServerPlayer player, String coatId) {
        MountData.Stable s = Mounts.stable(player);
        MountDefinition def = Mounts.get(s.active);
        if (def == null) return Chat.error("You don't have a mount yet.");
        MountDefinition.Coat coat = def.coats().get(coatId);
        if (coat == null) return Chat.error("The " + def.name() + " has no coat called " + coatId + ".");
        s.coats.put(def.id(), coatId);
        MountData.get(player.server).setDirty();
        Mounts.refreshCoat(player, def, coatId);
        open(player);
        return Component.literal("Your " + def.name() + " now has the " + coat.name() + " coat.").withStyle(ChatFormatting.AQUA);
    }

    public static Component upgrade(ServerPlayer player, String id) {
        if (!atStable(player)) return Chat.error("Stand next to the Stablemaster.");
        MountUpgrade u = MountUpgrade.byId(id);
        if (u == null) return Chat.error("The Stablemaster has no upgrade called " + id + ".");
        MountData.Stable s = Mounts.stable(player);
        if (s.owned.isEmpty()) return Chat.error("Claim a mount first.");
        MountSettings set = Mounts.settings();
        int rank = s.upgrade(u);
        if (rank >= u.maxRank(set)) return Chat.info("Your " + u.title().toLowerCase(java.util.Locale.ROOT) + " are already the best the Stable makes.");
        int cost = u.costs(set).get(rank);
        if (!Coins.spend(player, cost)) return Chat.error(u.title() + " rank " + (rank + 1) + " costs " + cost + " coins.");
        s.upgrades.put(u.id(), rank + 1);
        MountData.get(player.server).setDirty();
        MountEntity out = Mounts.outFor(player);
        MountDefinition def = out != null ? Mounts.get(out.mountId()) : null;
        if (out != null && def != null) MountProgress.apply(out, def, s);
        player.level().playSound(null, player.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.PLAYERS, 0.5f, 1.3f);
        open(player);
        return Component.literal(u.title() + " rank " + (rank + 1) + " fitted for " + cost + " coins: " + u.effect(set, rank + 1) + " on every mount you own.")
                .withStyle(ChatFormatting.GREEN);
    }

    /** Revives a knocked-out mount right away, from anywhere. Waiting out the rest is always free. */
    public static Component heal(ServerPlayer player) {
        if (Mounts.recoverySeconds(player) <= 0) return Chat.info("Your mount is fit and ready.");
        int cost = Mounts.settings().healCost();
        if (!Coins.spend(player, cost)) return Chat.error("Reviving now costs " + cost + " coins. Or wait " + Mounts.recoverySeconds(player) + "s for free.");
        Mounts.stable(player).readyAt = 0;
        MountData.get(player.server).setDirty();
        player.level().playSound(null, player.blockPosition(), SoundEvents.HORSE_EAT, SoundSource.NEUTRAL, 1.0f, 1.0f);
        return Component.literal("Revived for " + cost + " coins. Your mount is ready to ride. ").withStyle(ChatFormatting.GREEN)
                .append(Chat.button("Whistle now", "/kingdom mount whistle", "Call your mount", ChatFormatting.AQUA));
    }
}
