package com.dominiontrademarketing.kingdomcore.accessory;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.gear.GearTiers;
import com.dominiontrademarketing.kingdomcore.mining.Jeweler;
import com.dominiontrademarketing.kingdomcore.mining.MiningContent;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.rules.AccessorySettings;
import com.dominiontrademarketing.kingdomcore.rules.GearLadder;
import com.dominiontrademarketing.kingdomcore.rules.MiningSettings;
import com.dominiontrademarketing.kingdomcore.skills.Skills;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Where accessories come from, so the town NPCs get more use:
 * the Jeweler makes class rings and gem rings (and upgrades a gem ring's gem), the Blacksmith makes and raises the
 * Valor Amulet with the gear ladder, and the Banker, Jeweler, Alchemist, Stablemaster and Bounty Master each sell one
 * charm. Commands: /kingdom accessory ring | gemring &lt;gem&gt; | upgrade | amulet | charm &lt;id&gt;.
 */
public final class AccessoryShop {
    private AccessoryShop() {}

    static AccessorySettings s() {
        return Accessories.settings();
    }

    static final String SILVER = "kingdom_core:silver_ingot";

    static Component sound(ServerPlayer p, Component msg) {
        p.level().playSound(null, p.blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1f, 1.2f);
        return msg;
    }

    static Component tooFar(NpcManager.Role role) {
        return Chat.error("Stand next to the " + role.title() + ".");
    }

    static Component give(ServerPlayer p, ItemStack stack, String what) {
        p.getInventory().placeItemBackInInventory(stack);
        return sound(p, Component.literal(what + " Wear it from the Curios tab of your inventory.").withStyle(ChatFormatting.GREEN));
    }

    /** The first stack of our accessory kind in hand or bag (main hand first), or empty. */
    static int find(ServerPlayer p, java.util.function.Predicate<ItemStack> want) {
        Inventory inv = p.getInventory();
        if (want.test(inv.getItem(inv.selected))) return inv.selected;
        for (int i = 0; i < 36; i++) if (want.test(inv.getItem(i))) return i;
        return -1;
    }

    // ------------------------------------------------------------ Jeweler

    /** Jeweler rows: class ring, gem rings (make + upgrade) and the Prospector's Charm. */
    public static void jewelerRows(ServerPlayer p, ClientSync.Dialog d) {
        d.section("Rings");
        var cls = Skills.classOf(p);
        AccessorySettings.ClassRing cr = cls == null ? null : s().classRings().get(cls.id());
        if (cr != null) {
            String gem = "kingdom_core:flawless_" + cr.gem();
            AccessorySettings.ClassRingCost c = s().classRing();
            // what the ring does is its own line: a row's detail has room for three lines at most
            String need = Jeweler.name(gem) + " " + Math.min(1, Jeweler.count(p, gem)) + "/1 · Silver Ingot "
                    + Math.min(c.silver(), Jeweler.count(p, SILVER)) + "/" + c.silver() + " · " + c.coins() + " coins";
            if (Accessories.record(p).level < c.level()) need = "From Lv " + c.level() + " · " + need;
            d.line("Your class ring: " + cr.text());
            d.action(cr.item(), "Make my class ring", need, "kingdom accessory ring");
        }
        AccessorySettings.GemRing g = s().gemRing();
        int ringSlot = find(p, st -> Accessories.gemOf(st) != null);
        if (ringSlot >= 0) {
            ItemStack ring = p.getInventory().getItem(ringSlot);
            int q = Accessories.quality(ring);
            if (q + 1 < AccessorySettings.RING_QUALITIES.size()) {
                String gem = Accessories.gemOf(ring);
                String next = MiningSettings.gemId(gem, AccessorySettings.RING_QUALITIES.get(q + 1));
                d.action(next, "Upgrade my " + ring.getHoverName().getString(),
                        "To " + Accessories.gemStatText(gem, Accessories.gemValue(gem, q + 1)) + " · 1 " + Jeweler.name(next)
                                + " (have " + Jeweler.count(p, next) + ") · " + g.coins(q + 1) + " coins", "kingdom accessory upgrade");
            }
        }
        for (String gem : MiningSettings.GEMS) {
            String polished = MiningSettings.gemId(gem, "polished");
            if (Jeweler.count(p, polished) <= 0) continue;
            d.action("kingdom_core:" + gem + "_ring", "Make a " + cap(gem) + " Ring",
                    Accessories.gemStatText(gem, Accessories.gemValue(gem, 0)) + " · 1 " + Jeweler.name(polished) + ", " + g.silver()
                            + " Silver Ingot, " + g.coins(0) + " coins", "kingdom accessory gemring " + gem);
        }
        if (ringSlot < 0 && (cr == null)) d.line("Bring a polished gem and a silver ingot and I'll set it in a ring.");
        charmRow(p, NpcManager.Role.JEWELER, d);
    }

    static String cap(String s) {
        return s.substring(0, 1).toUpperCase() + s.substring(1);
    }

    /** Makes the player's class ring. */
    public static Component classRing(ServerPlayer p) {
        if (!NpcManager.isNear(p, NpcManager.Role.JEWELER)) return tooFar(NpcManager.Role.JEWELER);
        var cls = Skills.classOf(p);
        AccessorySettings.ClassRing r = cls == null ? null : s().classRings().get(cls.id());
        if (r == null) return Chat.error("Pick a class at the Class Master first.");
        Item item = Accessories.item(r.item());
        if (item == null) return Chat.error("That ring isn't made yet.");
        AccessorySettings.ClassRingCost c = s().classRing();
        PlayerRecord rec = Accessories.record(p);
        String gem = "kingdom_core:flawless_" + r.gem();
        if (rec.level < c.level()) return Chat.error("Class rings are made from Lv " + c.level() + ". You are Lv " + rec.level + ".");
        if (Jeweler.count(p, gem) < 1) return Chat.error("It needs a " + Jeweler.name(gem) + ". I cut 3 polished gems into a flawless one.");
        if (Jeweler.count(p, SILVER) < c.silver()) return Chat.error("It needs " + c.silver() + " Silver Ingots. Smelt silver ore.");
        if (!Coins.spend(p, c.coins())) return Chat.error("It costs " + c.coins() + " coins. You have " + Coins.balance(p.server, p.getUUID()) + ".");
        Jeweler.take(p, gem, 1);
        Jeweler.take(p, SILVER, c.silver());
        return give(p, Accessories.make(item, 0, 1), "Made your " + item.getDescription().getString() + ": " + r.text());
    }

    /** Makes a polished gem ring. */
    public static Component gemRing(ServerPlayer p, String gem) {
        if (!NpcManager.isNear(p, NpcManager.Role.JEWELER)) return tooFar(NpcManager.Role.JEWELER);
        var item = AccessoryItems.GEM_RINGS.get(gem);
        if (item == null) return Chat.error("No such gem: " + gem);
        AccessorySettings.GemRing g = s().gemRing();
        String polished = MiningSettings.gemId(gem, "polished");
        if (Jeweler.count(p, polished) < 1) return Chat.error("A " + cap(gem) + " Ring needs a " + Jeweler.name(polished) + ".");
        if (Jeweler.count(p, SILVER) < g.silver()) return Chat.error("A ring needs " + g.silver() + " Silver Ingot. Smelt silver ore.");
        if (!Coins.spend(p, g.coins(0))) return Chat.error("A ring costs " + g.coins(0) + " coins.");
        Jeweler.take(p, polished, 1);
        Jeweler.take(p, SILVER, g.silver());
        return give(p, Accessories.make(item.get(), 0, 1), "Made a " + cap(gem) + " Ring (" + Accessories.gemStatText(gem, Accessories.gemValue(gem, 0)) + ").");
    }

    /** Swaps a better gem into the gem ring in hand (or the first one in the bag). */
    public static Component upgrade(ServerPlayer p) {
        if (!NpcManager.isNear(p, NpcManager.Role.JEWELER)) return tooFar(NpcManager.Role.JEWELER);
        int slot = find(p, st -> Accessories.gemOf(st) != null);
        if (slot < 0) return Chat.error("Take the gem ring off and carry it, then I can upgrade it.");
        ItemStack ring = p.getInventory().getItem(slot);
        String gem = Accessories.gemOf(ring);
        int q = Accessories.quality(ring);
        if (q + 1 >= AccessorySettings.RING_QUALITIES.size()) return Chat.info("That ring already holds a royal gem.");
        String next = MiningSettings.gemId(gem, AccessorySettings.RING_QUALITIES.get(q + 1));
        int coins = s().gemRing().coins(q + 1);
        if (Jeweler.count(p, next) < 1) return Chat.error("Upgrading needs a " + Jeweler.name(next) + ".");
        if (!Coins.spend(p, coins)) return Chat.error("Upgrading costs " + coins + " coins.");
        Jeweler.take(p, next, 1);
        net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA, ring,
                t -> t.putInt(Accessories.QUALITY_TAG, q + 1));
        Accessories.describe(ring);
        return sound(p, Component.literal("Your " + cap(gem) + " Ring now holds a " + Jeweler.name(next) + ": "
                + Accessories.gemStatText(gem, Accessories.gemValue(gem, q + 1)) + ".").withStyle(ChatFormatting.GREEN));
    }

    // ------------------------------------------------------------ Blacksmith

    /** Blacksmith row: make the Valor Amulet, or raise it a tier. */
    public static void blacksmithRows(ServerPlayer p, ClientSync.Dialog d) {
        AccessorySettings.Amulet a = s().amulet();
        int slot = find(p, st -> Accessories.id(st).equals(a.item()));
        boolean worn = Accessories.worn(p).stream().anyMatch(st -> Accessories.id(st).equals(a.item()));
        if (slot < 0 && !worn) {
            d.action(a.item(), "Make a Valor Amulet", "Amulet slot · +" + Accessories.fmt(a.healthPerTier()) + " max health and +"
                    + Math.round(a.damagePerTier() * 100) + "% damage per tier · I raise it with your gear · " + a.makeCoins() + " coins",
                    "kingdom accessory amulet");
            return;
        }
        if (slot < 0) {
            d.line("Take your Valor Amulet off and carry it, and I'll raise its tier.");
            return;
        }
        int t = Accessories.tier(p.getInventory().getItem(slot));
        GearLadder.Tier next = nextTier(t);
        if (next == null) {
            d.locked(a.item(), "Valor Amulet", "Tier " + t + ": the best there is");
            return;
        }
        String lock = GearTiers.lock(p, next.tier());
        String cost = a.parts() + " " + partName(next) + " (have " + (next.part() == null ? 0 : Jeweler.count(p, next.part())) + ") · "
                + a.coinsPerTier() * next.tier() + " coins";
        if (lock != null) d.locked(a.item(), "Raise my Valor Amulet to tier " + next.tier(), lock + " · " + cost);
        else d.action(a.item(), "Raise my Valor Amulet to tier " + next.tier(), cost, "kingdom accessory amulet");
    }

    static GearLadder.Tier nextTier(int t) {
        for (GearLadder.Tier tier : GearTiers.ladder().tiers()) if (tier.tier() == t + 1) return tier;
        return null;
    }

    static String partName(GearLadder.Tier t) {
        return t.part() == null || t.part().isEmpty() ? "parts" : Jeweler.name(t.part());
    }

    /** Makes the Valor Amulet, or raises the one carried a tier. */
    public static Component amulet(ServerPlayer p) {
        if (!NpcManager.isNear(p, NpcManager.Role.BLACKSMITH)) return tooFar(NpcManager.Role.BLACKSMITH);
        AccessorySettings.Amulet a = s().amulet();
        Item item = Accessories.item(a.item());
        if (item == null) return Chat.error("The amulet isn't made yet.");
        int slot = find(p, st -> Accessories.id(st).equals(a.item()));
        if (slot < 0) {
            if (Accessories.worn(p).stream().anyMatch(st -> Accessories.id(st).equals(a.item()))) {
                return Chat.error("Take your Valor Amulet off and carry it, and I'll raise its tier.");
            }
            if (!Coins.spend(p, a.makeCoins())) return Chat.error("A Valor Amulet costs " + a.makeCoins() + " coins.");
            return give(p, Accessories.make(item, 0, 1), "Made your Valor Amulet (tier 1).");
        }
        ItemStack amulet = p.getInventory().getItem(slot);
        int t = Accessories.tier(amulet);
        GearLadder.Tier next = nextTier(t);
        if (next == null) return Chat.info("Your Valor Amulet is already at the top tier.");
        String lock = GearTiers.lock(p, next.tier());
        if (lock != null) return Chat.error("Tier " + next.tier() + ": " + lock + ".");
        int coins = a.coinsPerTier() * next.tier();
        boolean needsPart = next.part() != null && !next.part().isEmpty();
        if (needsPart && Jeweler.count(p, next.part()) < a.parts()) return Chat.error("Tier " + next.tier() + " needs " + a.parts() + " " + partName(next) + ".");
        if (!Coins.spend(p, coins)) return Chat.error("Tier " + next.tier() + " costs " + coins + " coins.");
        if (needsPart) Jeweler.take(p, next.part(), a.parts());
        net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA, amulet,
                t2 -> t2.putInt(Accessories.TIER_TAG, next.tier()));
        Accessories.describe(amulet);
        return sound(p, Component.literal("Your Valor Amulet is now tier " + next.tier() + ".").withStyle(ChatFormatting.GREEN));
    }

    // ------------------------------------------------------------ charms

    /** The charm this NPC sells, as a dialog row (nothing if they sell none). */
    public static void charmRow(ServerPlayer p, NpcManager.Role role, ClientSync.Dialog d) {
        for (AccessorySettings.Charm c : s().charms().values()) {
            if (!c.npc().equals(role.id())) continue;
            boolean have = Accessories.charm(p, c.id()) || find(p, st -> Accessories.path(st).equals(c.id())) >= 0;
            if (have) d.locked("kingdom_core:" + c.id(), c.name(), "You have one · " + c.text());
            else d.action("kingdom_core:" + c.id(), "Buy a " + c.name(), c.text() + " · charm slot · " + c.coins() + " coins",
                    "kingdom accessory charm " + c.id());
        }
    }

    /** Buys a charm from the NPC that sells it. */
    public static Component buyCharm(ServerPlayer p, String id) {
        AccessorySettings.Charm c = s().charms().get(id);
        Item item = c == null ? null : Accessories.item("kingdom_core:" + id);
        if (c == null || item == null) return Chat.error("No such charm: " + id);
        NpcManager.Role role = NpcManager.Role.byId(c.npc());
        if (role == null) return Chat.error("Nobody sells that charm.");
        if (!NpcManager.isNear(p, role)) return tooFar(role);
        if (!Coins.spend(p, c.coins())) return Chat.error("A " + c.name() + " costs " + c.coins() + " coins.");
        return give(p, new ItemStack(item), "Bought a " + c.name() + ": " + c.text());
    }

    // ------------------------------------------------------------ commands

    static void onCommands(net.neoforged.neoforge.event.RegisterCommandsEvent event) {
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("kingdom")
                .then(net.minecraft.commands.Commands.literal("accessory")
                        .then(net.minecraft.commands.Commands.literal("ring").executes(c -> reply(c, AccessoryShop::classRing)))
                        .then(net.minecraft.commands.Commands.literal("upgrade").executes(c -> reply(c, AccessoryShop::upgrade)))
                        .then(net.minecraft.commands.Commands.literal("amulet").executes(c -> reply(c, AccessoryShop::amulet)))
                        .then(net.minecraft.commands.Commands.literal("gemring")
                                .then(net.minecraft.commands.Commands.argument("gem", com.mojang.brigadier.arguments.StringArgumentType.word())
                                        .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(MiningSettings.GEMS, b))
                                        .executes(c -> reply(c, p -> gemRing(p, com.mojang.brigadier.arguments.StringArgumentType.getString(c, "gem"))))))
                        .then(net.minecraft.commands.Commands.literal("charm")
                                .then(net.minecraft.commands.Commands.argument("id", com.mojang.brigadier.arguments.StringArgumentType.word())
                                        .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(s().charms().keySet(), b))
                                        .executes(c -> reply(c, p -> buyCharm(p, com.mojang.brigadier.arguments.StringArgumentType.getString(c, "id"))))))));
    }

    private static int reply(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> c,
            java.util.function.Function<ServerPlayer, Component> action) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        Component msg = action.apply(player);
        if (msg != null && !msg.getString().isEmpty()) c.getSource().sendSuccess(() -> msg, false);
        return 1;
    }

    // ------------------------------------------------------------ self test

    /** Boot check: settings and items line up, stats only count when worn, charms and the class ring hook work, prices. */
    public static List<String> selfTest(ServerPlayer hero) {
        List<String> bad = new ArrayList<>(s().problems());
        // accessories are kept on death like the rest of your gear (Ash lost his to a boss, 2026-12-19)
        for (String slot : List.of("ring", "necklace", "charm")) {
            var type = top.theillusivec4.curios.api.CuriosApi.getSlot(slot, hero.level()).orElse(null);
            if (type == null) bad.add("no Curios slot " + slot);
            else if (type.getDropRule() != top.theillusivec4.curios.api.type.capability.ICurio.DropRule.ALWAYS_KEEP)
                bad.add("the " + slot + " slot drops its accessory on death (" + type.getDropRule() + ")");
        }
        for (var r : s().classRings().values()) {
            if (Accessories.item(r.item()) == null) bad.add("class ring item missing: " + r.item());
            var cd = com.dominiontrademarketing.kingdomcore.data.Definitions.classes().get(r.classId());
            if (cd == null) continue;
            if (cd.skill(r.trigger()) == null) bad.add(r.item() + ": no skill " + r.trigger());
            for (String b : r.boosted()) if (cd.skill(b) == null) bad.add(r.item() + ": no skill " + b);
            if (!r.cutSkill().isEmpty() && !"*".equals(r.cutSkill()) && cd.skill(r.cutSkill()) == null) bad.add(r.item() + ": no skill " + r.cutSkill());
        }
        for (String id : s().charms().keySet()) {
            if (Accessories.item("kingdom_core:" + id) == null) bad.add("charm item missing: " + id);
            if (NpcManager.Role.byId(s().charms().get(id).npc()) == null) bad.add("charm " + id + ": no NPC " + s().charms().get(id).npc());
        }
        if (Accessories.item(s().amulet().item()) == null) bad.add("amulet item missing");
        if (!bad.isEmpty()) return bad;
        PlayerRecord rec = Accessories.record(hero);
        String savedClass = rec.classId;
        int savedLevel = rec.level;
        long savedCoins = rec.coins;
        try {
            hero.getInventory().clearContent();
            rec.classId = "warrior";
            double baseHealth = hero.getAttributeBaseValue(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
            Accessories.apply(hero);
            double before = hero.getMaxHealth();
            // worn: royal ruby ring + tier 3 amulet + warrior ring + miser's charm
            ItemStack ruby = Accessories.make(AccessoryItems.GEM_RINGS.get("ruby").get(), 2, 1);
            ItemStack amulet = Accessories.make(Accessories.item(s().amulet().item()), 0, 3);
            ItemStack band = new ItemStack(Accessories.item(s().classRings().get("warrior").item()));
            ItemStack miser = new ItemStack(Accessories.item("kingdom_core:misers_charm"));
            Accessories.TEST_WORN.put(hero.getUUID(), List.of(ruby, amulet, band, miser));
            Accessories.apply(hero);
            double want = Accessories.gemValue("ruby", 2) + s().amulet().healthPerTier() * 3;
            if (Math.abs(hero.getMaxHealth() - before - want) > 1e-3) bad.add("worn health +" + (hero.getMaxHealth() - before) + ", want +" + want);
            if (!Accessories.charm(hero, "misers_charm") || Accessories.charm(hero, "riders_charm")) bad.add("charm check wrong");
            if (Accessories.skillMultiplier(hero, "cleave") <= 1f) bad.add("Warlord's Band didn't boost Cleave");
            if (Accessories.skillMultiplier(hero, null) != 1f) bad.add("class ring boosted a plain hit");
            if (ruby.get(net.minecraft.core.component.DataComponents.LORE) == null) bad.add("gem ring has no stat line");
            Accessories.TEST_WORN.remove(hero.getUUID());
            Accessories.apply(hero);
            if (Math.abs(hero.getMaxHealth() - before) > 1e-3) bad.add("stats stayed after taking accessories off");
            if (Math.abs(hero.getAttributeBaseValue(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH) - baseHealth) > 1e-6) {
                bad.add("accessories changed base health");
            }
            // prices (the caller stands the hero next to the Jeweler)
            rec.level = s().classRing().level();
            rec.coins = s().classRing().coins() + s().gemRing().coins(0) + s().gemRing().coins(1);
            Item flawless = MiningContent.GEMS.get("flawless_ruby").get();
            Item polished = MiningContent.GEMS.get("polished_ruby").get();
            hero.getInventory().add(new ItemStack(flawless, 2));
            hero.getInventory().add(new ItemStack(polished, 1));
            hero.getInventory().add(new ItemStack(MiningContent.SILVER_INGOT.get(), s().classRing().silver() + s().gemRing().silver()));
            classRing(hero);
            if (hero.getInventory().countItem(band.getItem()) != 1) bad.add("class ring not made");
            gemRing(hero, "ruby");
            if (hero.getInventory().countItem(AccessoryItems.GEM_RINGS.get("ruby").get()) != 1) bad.add("ruby ring not made");
            upgrade(hero);
            int slot = find(hero, st -> Accessories.gemOf(st) != null);
            if (slot < 0 || Accessories.quality(hero.getInventory().getItem(slot)) != 1) bad.add("ruby ring not upgraded to flawless");
            if (rec.coins != 0) bad.add("rings cost " + (s().classRing().coins() + s().gemRing().coins(0) + s().gemRing().coins(1) - rec.coins) + " coins, wrong");
            if (hero.getInventory().countItem(flawless) != 0 || hero.getInventory().countItem(polished) != 0
                    || hero.getInventory().countItem(MiningContent.SILVER_INGOT.get()) != 0) bad.add("rings didn't use up the gems and silver");
            rec.coins = s().charms().get("prospectors_charm").coins();
            buyCharm(hero, "prospectors_charm");
            if (find(hero, st -> Accessories.path(st).equals("prospectors_charm")) < 0) bad.add("Prospector's Charm not sold");
            if (rec.coins != 0) bad.add("Prospector's Charm price wrong");
        } finally {
            Accessories.TEST_WORN.remove(hero.getUUID());
            rec.classId = savedClass;
            rec.level = savedLevel;
            rec.coins = savedCoins;
            hero.getInventory().clearContent();
            Accessories.apply(hero);
        }
        return bad;
    }
}
