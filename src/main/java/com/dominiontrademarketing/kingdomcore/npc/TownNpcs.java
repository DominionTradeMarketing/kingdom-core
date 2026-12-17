package com.dominiontrademarketing.kingdomcore.npc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.dominiontrademarketing.kingdomcore.bestiary.Bestiary;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.party.PartyManager;
import com.dominiontrademarketing.kingdomcore.rules.BestiaryEntry;
import com.dominiontrademarketing.kingdomcore.rules.DungeonDefinition;
import com.dominiontrademarketing.kingdomcore.rules.TownSettings;
import com.dominiontrademarketing.kingdomcore.shop.ShopManager;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/**
 * The town NPCs beyond the Tavern Keeper and Class Master, each with one real job:
 * <ul>
 * <li>Market Trader: coin shop (gear, potions, supplies)</li>
 * <li>Alchemist: potion shop, and removes bad effects for coins</li>
 * <li>Blacksmith: repairs your held item or worn armor for coins, and sells class gear sets</li>
 * <li>King: pays a one-time royal bounty for each boss you've beaten</li>
 * <li>Dungeon Scout: boss gates (with a HUD arrow to each) and the bestiary</li>
 * <li>Clan Registrar: parties and clan kingdoms (Blueprint book)</li>
 * <li>Gate Guard: points the HUD arrow at any town NPC</li>
 * </ul>
 * Every button runs a /kingdom command that checks the player is still next to the NPC.
 */
public final class TownNpcs {
    private TownNpcs() {}

    /**
     * What each NPC might say when you walk up, one picked at random. The first line of each comes from the
     * Gemini character sheet (Draft); add more freely.
     */
    private static final Map<NpcManager.Role, List<String>> GREETINGS = Map.of(
            NpcManager.Role.KING, List.of(
                    "Keep our walls secure, champions. The Naga stirs beyond the hedges.",
                    "The crown rewards those who slay the beasts that plague my realm."),
            NpcManager.Role.CLAN_REGISTRAR, List.of(
                    "Register your clan banners. Honor awaits the worthy.",
                    "Names, sworn members, banner colours. In ink, please."),
            NpcManager.Role.CLASS_MASTER, List.of(
                    "Sharpen your steel! The dungeon shows no mercy.",
                    "Every hero starts somewhere. Pick your path."),
            NpcManager.Role.TAVERN, List.of(
                    "A warm hearth and a cold brew for weary travelers!",
                    "Pull up a chair. Word travels fast in here."),
            NpcManager.Role.BLACKSMITH, List.of(
                    "Armor patched, weapons honed. Ready for the hunt?",
                    "Bent, chipped, cracked? Hand it over."),
            NpcManager.Role.ALCHEMIST, List.of(
                    "Need poison cure? The Naga venom is potent...",
                    "Bubbling, fizzing, mostly safe. What ails you?"),
            NpcManager.Role.DUNGEON_SCOUT, List.of(
                    "I've scouted the woods. The Naga is restless tonight.",
                    "I've mapped every boss gate I could find. Pick one and I'll point the way."),
            NpcManager.Role.GATE_GUARD, List.of(
                    "Welcome, traveller. Lost? Tell me who you're looking for.",
                    "Keep your blade sheathed inside the walls."));

    /** A random greeting for this NPC, in quotes, or an empty string if it has none. */
    public static String greeting(NpcManager.Role role, ServerPlayer player) {
        List<String> lines = GREETINGS.get(role);
        if (lines == null || lines.isEmpty()) return "";
        return "\"" + lines.get(player.getRandom().nextInt(lines.size())) + "\"";
    }

    public static void talk(ServerPlayer player, NpcManager.Role role) {
        switch (role) {
            case MARKET_TRADER -> {
                if (!ShopManager.openFor(player, role)) player.sendSystemMessage(Chat.npc(role.title(), "My stalls are empty today."));
            }
            case ALCHEMIST -> alchemist(player);
            case BLACKSMITH -> blacksmith(player);
            case KING -> king(player);
            case DUNGEON_SCOUT -> scout(player);
            case CLAN_REGISTRAR -> registrar(player);
            case GATE_GUARD -> guard(player);
            default -> { }
        }
    }

    private static Component tooFar(NpcManager.Role role) {
        return Chat.error("Stand next to the " + role.title() + ".");
    }

    // ------------------------------------------------------------ Alchemist

    private static void alchemist(ServerPlayer player) {
        ClientSync.Dialog d = new ClientSync.Dialog(NpcManager.Role.ALCHEMIST.title(), "minecraft:brewing_stand");
        d.line(greeting(NpcManager.Role.ALCHEMIST, player));
        d.line("");
        int bad = harmful(player).size();
        int cost = Definitions.town().cleanseCost();
        if (bad > 0) {
            d.line("You have §c" + bad + "§r bad effect" + (bad == 1 ? "" : "s") + " on you.");
            d.button("Cleanse me (" + cost + " coins)", "kingdom town cleanse", "Removes poison, weakness, slowness and every other bad effect");
        } else {
            d.line("§7You have no bad effects right now. Come back if you're poisoned, slowed or cursed.");
        }
        String curse = com.dominiontrademarketing.kingdomcore.curse.Curses.curseOf(player);
        if (!curse.isEmpty()) {
            d.line("§4You carry the " + com.dominiontrademarketing.kingdomcore.curse.Curses.title(curse).toLowerCase() + " curse.§r I can brew the cure.");
            d.button("Lift my curse (" + com.dominiontrademarketing.kingdomcore.curse.Curses.CURE_COST + " coins)", "kingdom town curecurse", "Ends the " + com.dominiontrademarketing.kingdomcore.curse.Curses.title(curse).toLowerCase() + " curse for good (you can catch it again)");
        }
        if (Definitions.shops().containsKey("alchemist")) d.button("Buy potions", "kingdom shop open alchemist", "See the potion shelf");
        d.close("Goodbye");
        ClientSync.openDialog(player, d);
    }

    private static List<Holder<MobEffect>> harmful(ServerPlayer player) {
        List<Holder<MobEffect>> out = new ArrayList<>();
        for (MobEffectInstance e : player.getActiveEffects()) {
            if (e.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) out.add(e.getEffect());
        }
        return out;
    }

    public static Component cleanse(ServerPlayer player) {
        if (!NpcManager.isNear(player, NpcManager.Role.ALCHEMIST)) return tooFar(NpcManager.Role.ALCHEMIST);
        List<Holder<MobEffect>> bad = harmful(player);
        if (bad.isEmpty()) return Chat.info("You have no bad effects to remove.");
        int cost = Definitions.town().cleanseCost();
        if (!Coins.spend(player, cost)) return Chat.error("You need " + cost + " coins.");
        bad.forEach(player::removeEffect);
        player.level().playSound(null, player.blockPosition(), SoundEvents.BREWING_STAND_BREW, SoundSource.NEUTRAL, 0.8f, 1.2f);
        return Component.literal("Cleansed for " + cost + " coins. You feel better.").withStyle(ChatFormatting.GREEN);
    }

    public static Component cureCurse(ServerPlayer player) {
        if (!NpcManager.isNear(player, NpcManager.Role.ALCHEMIST)) return tooFar(NpcManager.Role.ALCHEMIST);
        return com.dominiontrademarketing.kingdomcore.curse.Curses.cure(player);
    }

    // ------------------------------------------------------------ Blacksmith

    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private static int cost(ItemStack stack) {
        if (stack.isEmpty() || !stack.isDamageableItem()) return 0;
        return Definitions.town().repairCost(stack.getDamageValue(), stack.getMaxDamage(), stack.isEnchanted());
    }

    private static int armorCost(ServerPlayer player) {
        int total = 0;
        for (EquipmentSlot slot : ARMOR) total += cost(player.getItemBySlot(slot));
        return total;
    }

    private static void blacksmith(ServerPlayer player) {
        ClientSync.Dialog d = new ClientSync.Dialog(NpcManager.Role.BLACKSMITH.title(), "minecraft:anvil");
        d.line(greeting(NpcManager.Role.BLACKSMITH, player));
        d.line("");
        TownSettings t = Definitions.town();
        ItemStack held = player.getMainHandItem();
        int heldCost = cost(held);
        int armor = armorCost(player);
        if (heldCost > 0) {
            d.button("Repair " + held.getHoverName().getString() + " (" + heldCost + " coins)", "kingdom town repair hand", "Fully repairs the item in your main hand");
        } else {
            d.line("§7Hold a damaged weapon or tool to repair it.");
        }
        if (armor > 0) {
            d.button("Repair worn armor (" + armor + " coins)", "kingdom town repair armor", "Fully repairs every armor piece you're wearing");
        } else {
            d.line("§7Your armor is in good shape.");
        }
        d.line("");
        if (Definitions.shops().containsKey("blacksmith")) {
            d.button("Buy gear", "kingdom shop open blacksmith", "Class weapons and armor sets for coins");
        }
        d.line("§7Price: " + t.repairBase() + " coins + " + t.repairPerPercent() + " per % of damage, x"
                + t.enchantedRepairX() + " for enchanted items.");
        d.close("Goodbye");
        ClientSync.openDialog(player, d);
    }

    public static Component repair(ServerPlayer player, boolean armor) {
        if (!NpcManager.isNear(player, NpcManager.Role.BLACKSMITH)) return tooFar(NpcManager.Role.BLACKSMITH);
        int cost = armor ? armorCost(player) : cost(player.getMainHandItem());
        if (cost <= 0) return Chat.info(armor ? "Your armor doesn't need repairs." : "That item doesn't need repairs.");
        if (!Coins.spend(player, cost)) return Chat.error("You need " + cost + " coins.");
        if (armor) {
            for (EquipmentSlot slot : ARMOR) {
                ItemStack s = player.getItemBySlot(slot);
                if (s.isDamageableItem()) s.setDamageValue(0);
            }
        } else {
            player.getMainHandItem().setDamageValue(0);
        }
        player.level().playSound(null, player.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.NEUTRAL, 0.6f, 1.0f);
        return Component.literal("Repaired for " + cost + " coins.").withStyle(ChatFormatting.GREEN);
    }

    // ------------------------------------------------------------ King

    private static void king(ServerPlayer player) {
        ClientSync.Dialog d = new ClientSync.Dialog(NpcManager.Role.KING.title(), "minecraft:golden_helmet");
        Set<String> claimed = TownRecords.get(player.server).bounties(player.getUUID());
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        d.line(greeting(NpcManager.Role.KING, player));
        d.line("");
        int unclaimed = 0;
        int beaten = 0;
        for (BestiaryEntry e : Definitions.bestiary().values()) {
            if (e.kingBounty() <= 0 || e.dungeon().isEmpty()) continue;
            boolean done = r.bossClears.contains(e.dungeon());
            if (done) beaten++;
            if (done && !claimed.contains(e.id())) {
                unclaimed++;
                d.button("Claim bounty: " + e.name() + " (" + e.kingBounty() + " coins)", "kingdom town bounty " + e.id(), "A one-time royal reward");
            }
        }
        d.line("Bosses you've beaten: §e" + beaten + "§r of " + Definitions.bestiary().size() + ".");
        if (unclaimed == 0) {
            BestiaryEntry next = nextBoss(player);
            d.line(next == null ? "\"You've done all I could ask. The realm is in your debt.\""
                    : "\"Bring me news of the " + next.name() + "'s defeat and you'll be paid " + next.kingBounty() + " coins.\"");
        }
        d.button("Open the bestiary", "kingdom bestiary", "Every boss in the realm");
        d.close("Bow and leave");
        ClientSync.openDialog(player, d);
    }

    private static BestiaryEntry nextBoss(ServerPlayer player) {
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        for (BestiaryEntry e : Definitions.bestiary().values()) {
            if (e.kingBounty() > 0 && !e.dungeon().isEmpty() && !r.bossClears.contains(e.dungeon())) return e;
        }
        return null;
    }

    public static Component claimBounty(ServerPlayer player, String id) {
        if (!NpcManager.isNear(player, NpcManager.Role.KING)) return tooFar(NpcManager.Role.KING);
        BestiaryEntry e = Definitions.bestiary().get(id);
        if (e == null || e.kingBounty() <= 0) return Chat.error("There's no bounty on that.");
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        if (e.dungeon().isEmpty() || !r.bossClears.contains(e.dungeon())) return Chat.error("You haven't beaten the " + e.name() + " yet.");
        TownRecords records = TownRecords.get(player.server);
        if (!records.bounties(player.getUUID()).add(id)) return Chat.info("You already claimed that bounty.");
        records.setDirty();
        Coins.give(player, e.kingBounty(), "royal bounty: " + e.name());
        player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.NEUTRAL, 0.7f, 1.0f);
        return Component.empty();
    }

    // ------------------------------------------------------------ Dungeon Scout

    private static void scout(ServerPlayer player) {
        ClientSync.Dialog d = new ClientSync.Dialog(NpcManager.Role.DUNGEON_SCOUT.title(), "minecraft:compass");
        d.line(greeting(NpcManager.Role.DUNGEON_SCOUT, player));
        d.line("");
        KingdomData data = KingdomData.get(player.server);
        boolean any = false;
        for (BestiaryEntry e : Definitions.bestiary().values()) {
            Bestiary.Status status = Bestiary.status(player, e);
            if (status == Bestiary.Status.COMING) continue;
            any = true;
            DungeonDefinition dungeon = Definitions.dungeon(e.dungeon());
            String extra = status == Bestiary.Status.LOCKED ? " §7(beat the " + Bestiary.requiresText(dungeon.requires()) + " first)" : "";
            var gate = data.gates().get(dungeon.id());
            String away = gate == null ? "" : com.dominiontrademarketing.kingdomcore.dungeon.BossGates.describe(player.server, gate);
            d.line("• " + e.name() + ": " + (status == Bestiary.Status.BEATEN ? "§abeaten" : status == Bestiary.Status.OPEN ? "§egate open" : "§7locked") + extra
                    + (away.isEmpty() ? "" : " §7- " + away));
            if (gate != null) {
                d.button("Show me the " + e.name() + " gate", "kingdom town track gate " + dungeon.id(), "The arrow on the right will point there");
            }
        }
        if (!any) d.line("§7No boss gates are set up yet.");
        d.button("Open the bestiary (N)", "kingdom bestiary", "Every boss: where it is, how to fight it, what it drops");
        d.close("Goodbye");
        ClientSync.openDialog(player, d);
    }

    // ------------------------------------------------------------ Clan Registrar

    private static void registrar(ServerPlayer player) {
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        List<String> intro = new ArrayList<>();
        intro.add(greeting(NpcManager.Role.CLAN_REGISTRAR, player));
        intro.add("");
        intro.add("\"Clans and their kingdoms are signed here. Plant your Heart, then open the "
                + "Blueprint book (I, or click your Heart) to build. I can also put you in a party.\"");
        intro.add("");
        intro.add(r.bossClears.contains("naga")
                ? "§aYou've beaten the Naga, so you'll be able to found a clan kingdom."
                : "§7To found a clan kingdom you'll need to beat the Naga first.");
        intro.add("");
        PartyManager.openScreen(player, NpcManager.Role.CLAN_REGISTRAR.title(), "minecraft:writable_book", intro);
    }

    // ------------------------------------------------------------ Gate Guard

    private static void guard(ServerPlayer player) {
        ClientSync.Dialog d = new ClientSync.Dialog(NpcManager.Role.GATE_GUARD.title(), "minecraft:iron_helmet");
        d.line(greeting(NpcManager.Role.GATE_GUARD, player));
        d.line("");
        Map<String, GlobalPos> npcs = KingdomData.get(player.server).npcs();
        for (NpcManager.Role role : NpcManager.Role.values()) {
            if (role == NpcManager.Role.GATE_GUARD || !npcs.containsKey(role.id())) continue;
            d.button(role.title() + ": " + role.job(), "kingdom town track npc " + role.id(), "The arrow on the right will point to the " + role.title());
        }
        d.close("Thanks");
        ClientSync.openDialog(player, d);
    }

    /** Points the HUD arrow at a town NPC (anyone can do this once they've asked the guard; it's harmless). */
    public static Component trackNpc(ServerPlayer player, String roleId) {
        NpcManager.Role role = NpcManager.Role.byId(roleId);
        GlobalPos pos = role == null ? null : KingdomData.get(player.server).npcs().get(role.id());
        if (pos == null) return Chat.error("Nobody by that name in town.");
        Waypoints.set(player, "Go to the " + role.title(), pos);
        ClientSync.sync(player, true);
        return Chat.info("Follow the arrow on the right to the " + role.title() + ".");
    }

    /** Waypoint to a building of the main town, by its index in town.json "labels" (the town map uses this). */
    public static Component trackPlace(ServerPlayer player, int index) {
        KingdomData data = KingdomData.get(player.server);
        var meta = com.dominiontrademarketing.kingdomcore.town.TownBuilder.loadMeta(player.server);
        if (meta == null || data.townOrigin() == null || index < 0 || index >= meta.labels().size()) {
            return Chat.error("That place isn't in town.");
        }
        var label = meta.labels().get(index);
        GlobalPos pos = GlobalPos.of(net.minecraft.world.level.Level.OVERWORLD, data.townOrigin().offset(label.ground()));
        Waypoints.set(player, "Go to the " + label.name(), pos);
        ClientSync.sync(player, true);
        return Chat.info("Follow the arrow on the right to the " + label.name() + ".");
    }

    public static Component trackGate(ServerPlayer player, String dungeonId) {
        DungeonDefinition d = Definitions.dungeon(dungeonId);
        GlobalPos pos = d == null ? null : KingdomData.get(player.server).gates().get(d.id());
        if (pos == null) return Chat.error("That gate isn't set up.");
        Waypoints.set(player, "Go to the " + d.name() + " gate", pos);
        ClientSync.sync(player, true);
        return Chat.info("Follow the arrow on the right to the " + d.name() + " gate.");
    }
}
