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
 * <li>Blacksmith: sells class gear sets and reforges weapons (gear never wears out, so there's nothing to repair)</li>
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
    private static final Map<NpcManager.Role, List<String>> GREETINGS = withMore(Map.of(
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
            NpcManager.Role.STABLEMASTER, List.of(
                    "Every hero needs a good horse. Let's find you one.",
                    "Whistle and they come running. Well, trotting."),
            NpcManager.Role.JEWELER, List.of(
                    "Every stone has a story. Show me yours.",
                    "Rough gems, raw silver, deep metal. I buy it all."),
            NpcManager.Role.GATE_GUARD, List.of(
                    "Welcome, traveller. Lost? Tell me who you're looking for.",
                    "Keep your blade sheathed inside the walls.")));

    /** Map.of takes at most 10 pairs, so the newer NPCs' lines go here. */
    private static Map<NpcManager.Role, List<String>> withMore(Map<NpcManager.Role, List<String>> first) {
        Map<NpcManager.Role, List<String>> all = new java.util.EnumMap<>(first);
        all.put(NpcManager.Role.BANKER, List.of(
                "Coins in your pocket are coins at risk. Coins in my vault grow.",
                "Deposits, withdrawals, sending coin to friends or your clan. All counted twice."));
        return java.util.Collections.unmodifiableMap(all);
    }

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
            case STABLEMASTER -> com.dominiontrademarketing.kingdomcore.mount.MountMenus.open(player);
            case JEWELER -> com.dominiontrademarketing.kingdomcore.mining.Jeweler.open(player);
            case BANKER -> com.dominiontrademarketing.kingdomcore.economy.Bank.menu(player);
            default -> { }
        }
    }

    private static Component tooFar(NpcManager.Role role) {
        return Chat.error("Stand next to the " + role.title() + ".");
    }

    // ------------------------------------------------------------ Alchemist

    private static void alchemist(ServerPlayer player) {
        ClientSync.Dialog d = new ClientSync.Dialog(NpcManager.Role.ALCHEMIST.title(), "minecraft:brewing_stand");
        d.subtitle("Potions, cures and curse-breaking");
        d.greet(greeting(NpcManager.Role.ALCHEMIST, player));
        int bad = harmful(player).size();
        int cost = Definitions.town().cleanseCost();
        String curse = com.dominiontrademarketing.kingdomcore.curse.Curses.curseOf(player);
        String curseName = curse.isEmpty() ? "" : com.dominiontrademarketing.kingdomcore.curse.Curses.title(curse);
        d.chip(bad > 0 ? bad + " bad effect" + (bad == 1 ? "" : "s") : "No bad effects", bad > 0 ? "bad" : "good");
        if (!curse.isEmpty()) d.chip(curseName, "bad");
        if (Definitions.shops().containsKey("alchemist")) d.action("minecraft:potion", "Buy potions", "Browse the potion shelf", "kingdom shop open alchemist");
        if (bad > 0) d.action("minecraft:milk_bucket", "Cleanse me", cost + " coins · removes every bad effect", "kingdom town cleanse");
        else d.locked("minecraft:milk_bucket", "Cleanse me", "You have no bad effects");
        if (!curse.isEmpty()) {
            d.action("minecraft:golden_apple", "Lift my curse", com.dominiontrademarketing.kingdomcore.curse.Curses.CURE_COST + " coins · ends the " + curseName.toLowerCase() + " curse", "kingdom town curecurse");
        }
        com.dominiontrademarketing.kingdomcore.accessory.AccessoryShop.charmRow(player, NpcManager.Role.ALCHEMIST, d);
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
        d.subtitle("Stronger gear for your class");
        d.greet(greeting(NpcManager.Role.BLACKSMITH, player));
        var cls = com.dominiontrademarketing.kingdomcore.skills.Skills.classOf(player);
        if (cls != null) {
            // with a class the Blacksmith is a tabbed screen: upgrades first, every other job one tab away
            BlacksmithMenu.open(player, cls);
            return;
        }
        if (cls == null) {
            d.chip("No class yet", "warn");
            d.action("minecraft:iron_sword", "Pick a class first", "The Class Master is next door. Then I'll show you your gear", "kingdom town track npc class_master");
        } else {
            gearPath(player, cls, d);
        }
        if (Definitions.shops().containsKey("blacksmith")) {
            d.section("More");
            d.action("minecraft:iron_sword", "Browse every class's gear", "All tier 1 weapons and armor for coins", "kingdom shop open blacksmith");
        }
        com.dominiontrademarketing.kingdomcore.accessory.AccessoryShop.blacksmithRows(player, d);
        if (cls != null) com.dominiontrademarketing.kingdomcore.enemy.SilverBane.blacksmithRow(player, d);
        d.action("minecraft:anvil", "Reforge a weapon", "New perks or a higher rarity for coins · you see it before you choose", "kingdom town reforge");
        d.action("minecraft:grindstone", "Salvage weapons and armor", "Coins for what you don't want · armor from tier 3 gives a part back", "kingdom town salvage");
        d.close("Goodbye");
        ClientSync.openDialog(player, d);
    }

    /**
     * The class gear ladder (ten tiers, where you are, what each needs and gives) and the next pieces as rows you can
     * click: tier 1 is bought on the spot, later tiers are forged here once you have the level, the boss and the parts.
     */
    private static void gearPath(ServerPlayer player, com.dominiontrademarketing.kingdomcore.rules.ClassDefinition cls, ClientSync.Dialog d) {
        List<com.dominiontrademarketing.kingdomcore.gear.GearDefinition> sets = GearPath.sets(cls.id());
        int goal = GearPath.goalTier(player, sets);
        d.chip(cls.name(), "info");
        d.chip(goal == 0 ? "Best gear: done" : "Working on: tier " + goal, goal == 0 ? "good" : "warn");
        List<GearPath.Step> next = GearPath.next(player, cls);
        // what you can do now comes first: it is why you opened the Blacksmith (person, 2026-12-18: "Why is this all
        // at the bottom?"). The ten-tier ladder is the overview below it.
        if (!next.isEmpty()) {
            d.section(next.get(0).bought() ? "Buy your next pieces" : "Your next pieces");
            long coins = Coins.balance(player.server, player.getUUID());
            for (GearPath.Step s : next) {
                String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.item()).toString();
                if (s.bought()) {
                    if (coins >= s.price()) {
                        d.action(id, "Buy " + s.name(), s.price() + " coins", "kingdom town gear buy " + s.shopIndex());
                    } else {
                        d.locked(id, s.name(), s.price() + " coins · you have " + coins + ". Bounties and mining pay well");
                    }
                } else if (s.lock() != null) {
                    d.locked(id, s.name(), "Tier " + s.set().tier() + " " + s.lock());
                } else if (s.ready()) {
                    d.action(id, "Upgrade to " + s.name(), "Uses " + GearPath.strip(GearPath.needText(s.needs())), "kingdom town gear forge " + id);
                    d.tag("Ready");
                } else {
                    d.info(id, s.name(), "Need: " + GearPath.needText(s.needs()));
                }
            }
            alloyRows(player, next, d);
        }
        d.section("Your " + cls.name() + " gear: " + sets.size() + " tiers");
        for (var set : sets) {
            int have = GearPath.owned(player, set);
            d.info(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(GearPath.item(set, 2)).toString(),
                    "Tier " + set.tier() + " · " + set.name() + "  " + have + "/" + GearPath.PIECES.length,
                    // where each part comes from is on the next-piece rows above; here it would wrap past 3 lines
                    GearPath.howTo(set).replaceAll(" \\([^)]*\\)", "") + " · full set: " + set.bonus().text());
            d.tag(GearPath.tag(player, set, goal));
        }
    }

    /**
     * Alloys the next pieces still need, as rows: the Blacksmith smelts them from the same parts as a clan Forge, for
     * a fee, so players without a kingdom (or without a Forge yet) are never stuck on the gear ladder.
     */
    static void alloyRows(ServerPlayer player, List<GearPath.Step> next, ClientSync.Dialog d) {
        java.util.Set<net.minecraft.world.item.Item> shown = new java.util.HashSet<>();
        for (GearPath.Step s : next) {
            if (s.lock() != null) continue;
            for (GearPath.Need n : s.needs()) {
                if (n.met() || GearPath.alloyFee(n.item()) < 0 || !shown.add(n.item())) continue;
                if (shown.size() == 1) d.section("Alloys · the Blacksmith smelts them for a fee");
                String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(n.item()).toString();
                String name = GearPath.name(n.item());
                int fee = GearPath.alloyFee(n.item());
                String lock = GearPath.alloyLock(player, n.item());
                List<GearPath.Need> parts = GearPath.alloyNeeds(player, n.item());
                if (lock != null) {
                    d.locked(id, name, "Unlocks with the gear tier that uses it");
                } else if (parts.stream().allMatch(GearPath.Need::met)) {
                    d.action(id, "Make " + name, fee + " coins · uses " + GearPath.strip(GearPath.needText(parts)), "kingdom town gear alloy " + id);
                    d.tag("Ready");
                } else {
                    d.info(id, name, fee + " coins · need: " + GearPath.needText(parts) + " · free at a clan Forge");
                }
            }
        }
    }

    public static Component buyGear(ServerPlayer player, int index) {
        Component out = ShopManager.buy(player, GearPath.SHOP, index, 1);
        if (out.getStyle().getColor() != null && out.getStyle().getColor().getValue() == ChatFormatting.GREEN.getColor()) {
            player.sendSystemMessage(out);
            talk(player, NpcManager.Role.BLACKSMITH);
            return Component.empty();
        }
        return out;
    }

    public static Component repair(ServerPlayer player, boolean armor) {
        if (!NpcManager.isNear(player, NpcManager.Role.BLACKSMITH)) return tooFar(NpcManager.Role.BLACKSMITH);
        // Gear never wears out (gear/WeaponRolls), so this only matters for another mod's item that still can.
        int cost = armor ? armorCost(player) : cost(player.getMainHandItem());
        if (cost <= 0) return Chat.info("Gear never wears out here, so nothing needs repairs.");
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
        d.subtitle("Royal bounties for slain bosses");
        d.greet(greeting(NpcManager.Role.KING, player));
        int unclaimed = 0;
        int beaten = 0;
        for (BestiaryEntry e : Definitions.bestiary().values()) {
            if (e.kingBounty() <= 0 || e.dungeon().isEmpty()) continue;
            boolean done = r.bossClears.contains(e.dungeon());
            if (done) beaten++;
            if (done && !claimed.contains(e.id())) {
                unclaimed++;
                d.action("minecraft:gold_ingot", "Claim bounty: " + e.name(), e.kingBounty() + " coins · one-time royal reward", "kingdom town bounty " + e.id());
            }
        }
        d.chip("Bosses beaten: " + beaten + " / " + Definitions.bestiary().size(), beaten > 0 ? "good" : "info");
        if (unclaimed == 0) {
            BestiaryEntry next = nextBoss(player);
            if (next == null) d.chip("All bounties claimed", "good");
            else d.info("minecraft:gold_ingot", "Next bounty: " + next.name(), "Slay it for " + next.kingBounty() + " coins");
        }
        d.action("minecraft:writable_book", "Open the bestiary", "Every boss: where, how to fight, drops", "kingdom bestiary");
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
        d.subtitle("Boss gates and the way there");
        d.greet(greeting(NpcManager.Role.DUNGEON_SCOUT, player));
        d.action("minecraft:writable_book", "Open the bestiary", "Every boss: where, how to fight, drops", "kingdom bestiary");
        d.section("Boss gates");
        KingdomData data = KingdomData.get(player.server);
        boolean any = false;
        for (BestiaryEntry e : Definitions.bestiary().values()) {
            Bestiary.Status status = Bestiary.status(player, e);
            if (status == Bestiary.Status.COMING) continue;
            any = true;
            DungeonDefinition dungeon = Definitions.dungeon(e.dungeon());
            var gate = data.gates().get(dungeon.id());
            String away = gate == null ? "not set up yet" : com.dominiontrademarketing.kingdomcore.dungeon.BossGates.describe(player.server, gate);
            String icon = status == Bestiary.Status.BEATEN ? "minecraft:emerald" : "minecraft:compass";
            if (status == Bestiary.Status.LOCKED) {
                d.locked("minecraft:compass", e.name(), "Beat the " + Bestiary.requiresText(dungeon.requires()) + " first");
            } else if (gate == null) {
                d.locked(icon, e.name(), "Gate not set up yet");
            } else {
                d.action(icon, e.name() + (status == Bestiary.Status.BEATEN ? "  (beaten)" : ""), "Point the arrow there · " + away, "kingdom town track gate " + dungeon.id());
            }
        }
        if (!any) d.chip("No boss gates yet", "warn");
        com.dominiontrademarketing.kingdomcore.accessory.AccessoryShop.charmRow(player, NpcManager.Role.DUNGEON_SCOUT, d);
        d.close("Goodbye");
        ClientSync.openDialog(player, d);
    }

    // ------------------------------------------------------------ Clan Registrar

    private static void registrar(ServerPlayer player) {
        PartyManager.openRegistrar(player, greeting(NpcManager.Role.CLAN_REGISTRAR, player));
    }

    // ------------------------------------------------------------ Gate Guard

    private static void guard(ServerPlayer player) {
        ClientSync.Dialog d = new ClientSync.Dialog(NpcManager.Role.GATE_GUARD.title(), "minecraft:iron_helmet");
        d.subtitle("Directions around town");
        d.greet(greeting(NpcManager.Role.GATE_GUARD, player));
        d.section("Who are you looking for?");
        Map<String, GlobalPos> npcs = KingdomData.get(player.server).npcs();
        for (NpcManager.Role role : NpcManager.Role.values()) {
            if (role == NpcManager.Role.GATE_GUARD || !npcs.containsKey(role.id())) continue;
            d.action(role.icon(), role.title(), role.job(), "kingdom town track npc " + role.id());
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
