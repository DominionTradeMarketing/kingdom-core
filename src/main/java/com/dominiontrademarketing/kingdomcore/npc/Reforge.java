package com.dominiontrademarketing.kingdomcore.npc;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.gear.WeaponRolls;
import com.dominiontrademarketing.kingdomcore.kingdom.ClanNpcs;
import com.dominiontrademarketing.kingdomcore.level.Levels;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings;
import com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings.Roll;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;

/**
 * Weapon reforging at the town Blacksmith and at a clan's own Blacksmith (owner ask 2026-12-18: the old reforge "doesn't
 * make sense": it was clan only, once a day, and a blind re-roll that could make a weapon worse with no way back).
 *
 * <p>Two clear jobs, both shown before anything changes:
 * <ul>
 * <li><b>Reforge</b>: pay coins and the Blacksmith makes new versions of the weapon at the same rarity. They sit next
 * to the weapon as it is now; the player takes one or keeps their own. The offers are saved on the weapon, so closing
 * the screen never wastes what was paid. A clan Blacksmith does the first one each day for free.</li>
 * <li><b>Raise rarity</b>: a sure upgrade for coins once the player has the level. It keeps everything the weapon has
 * and adds the next rarity's extras, and the row says exactly what that will be.</li>
 * </ul>
 * Numbers are Draft, in kingdom_settings/weapon_rolls.json ("reforge"). Each row carries the weapon's slot and a
 * fingerprint, so a stale screen can never change the wrong weapon.
 */
public final class Reforge {
    private Reforge() {}

    private static final int OFFHAND = Inventory.SLOT_OFFHAND;
    private static final int MAX_ROWS = 12;
    private static final String UP = " \u25B2", DOWN = " \u25BC";

    /** Which Blacksmith the player is standing at. A clan's own Blacksmith gives one free reforge a day. */
    enum Smith { TOWN, CLAN }

    @Nullable
    static Smith smith(ServerPlayer p) {
        if (ClanNpcs.atBlacksmith(p)) return Smith.CLAN;
        return NpcManager.isNear(p, NpcManager.Role.BLACKSMITH) ? Smith.TOWN : null;
    }

    private static Component tooFar() {
        return Chat.error("Stand next to a Blacksmith to reforge a weapon.");
    }

    static int check(ItemStack stack) {
        return Math.floorMod(ItemStack.hashItemAndComponents(stack), 1_000_000);
    }

    private static WeaponRollSettings settings() {
        return Definitions.weaponRolls();
    }

    private static boolean melee(ItemStack stack) {
        return WeaponRolls.isMelee(stack.getItem());
    }

    /**
     * A weapon's name as the player reads it, with {@code roll}'s prefix and title. Built here because a dedicated
     * server can't translate the mod's item names in text it sends ({@link GearPath#name}).
     */
    static String name(ItemStack stack, Roll roll) {
        return (roll.prefix().isEmpty() ? "" : roll.prefix() + " ") + GearPath.name(stack.getItem()) + (roll.title().isEmpty() ? "" : " " + roll.title());
    }

    private static String name(ItemStack stack) {
        return name(stack, WeaponRolls.roll(stack));
    }

    /** The weapon in a bag slot (0-35) or the off hand, rolled if it somehow wasn't yet. Null when it isn't a weapon. */
    @Nullable
    private static ItemStack weapon(ServerPlayer p, int slot) {
        if (slot < 0 || (slot >= 36 && slot != OFFHAND)) return null;
        ItemStack stack = p.getInventory().getItem(slot);
        if (!WeaponRolls.isWeapon(stack)) return null;
        if (!WeaponRolls.isRolled(stack)) WeaponRolls.rollIfNew(stack, new Random(p.getRandom().nextLong()), null);
        return WeaponRolls.isRolled(stack) ? stack : null;
    }

    private static List<Integer> weaponSlots(ServerPlayer p) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < 36; i++) if (weapon(p, i) != null) out.add(i);
        if (weapon(p, OFFHAND) != null) out.add(OFFHAND);
        int held = p.getInventory().selected;
        // the weapon in hand first, then the rarest
        out.sort(Comparator.<Integer>comparingInt(i -> i == held ? 0 : 1)
                .thenComparingInt(i -> -settings().rank(WeaponRolls.roll(p.getInventory().getItem(i)).rarity())));
        return out;
    }

    private static String icon(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private static String rarityName(String rarity) {
        WeaponRollSettings.Rarity r = settings().rarity(rarity);
        return r == null ? rarity : r.name();
    }

    // ------------------------------------------------------------ words

    private static String perkText(String id, double v) {
        return switch (id) {
            case "speed" -> "+" + WeaponRolls.pct(v) + " attack speed";
            case "crit" -> WeaponRolls.pct(v) + " crit chance";
            case "leech" -> WeaponRolls.pct(v) + " life steal";
            case "reach" -> "+" + String.format(Locale.ROOT, "%.1f", v) + " reach";
            default -> id + " " + v;
        };
    }

    private static String perkName(String id) {
        return switch (id) {
            case "speed" -> "attack speed";
            case "crit" -> "crit chance";
            case "leech" -> "life steal";
            default -> id;
        };
    }

    private static String elementName(String id) {
        return id.isEmpty() ? "" : id.substring(0, 1).toUpperCase(Locale.ROOT) + id.substring(1);
    }

    private static String elementText(Roll r) {
        return elementName(r.element()) + " " + WeaponRolls.pct(r.elementChance());
    }

    /** "+12% damage · 8% crit chance · Fire 22%": everything a roll gives, in one line. */
    static String stats(Roll r) {
        List<String> parts = new ArrayList<>();
        parts.add("+" + WeaponRolls.pct(r.damage()) + " damage");
        r.perks().forEach((id, v) -> parts.add(perkText(id, v)));
        if (!r.element().isEmpty()) parts.add(elementText(r));
        return String.join(" · ", parts);
    }

    private static String mark(double offer, double mine) {
        return offer > mine ? UP : offer < mine ? DOWN : "";
    }

    /** An offer's line, marked against the weapon as it is now: up or down arrows, "(new)", and what taking it would lose. */
    static String offerText(Roll mine, Roll offer) {
        List<String> parts = new ArrayList<>();
        parts.add("+" + WeaponRolls.pct(offer.damage()) + " damage" + mark(offer.damage(), mine.damage()));
        offer.perks().forEach((id, v) -> {
            Double had = mine.perks().get(id);
            parts.add(perkText(id, v) + (had == null ? " (new)" : mark(v, had)));
        });
        if (!offer.element().isEmpty()) {
            parts.add(elementText(offer) + (offer.element().equals(mine.element()) ? mark(offer.elementChance(), mine.elementChance()) : " (new)"));
        }
        List<String> lost = new ArrayList<>();
        for (String id : mine.perks().keySet()) if (!offer.perks().containsKey(id)) lost.add(perkName(id));
        if (!mine.element().isEmpty() && !mine.element().equals(offer.element())) lost.add(elementName(mine.element()));
        return String.join(" · ", parts) + (lost.isEmpty() ? "" : " · loses " + String.join(", ", lost));
    }

    /** What raising the rarity changes, exactly: the damage step and whatever is added. */
    static String raiseText(Roll mine, Roll up) {
        List<String> parts = new ArrayList<>();
        parts.add("+" + WeaponRolls.pct(mine.damage()) + " to +" + WeaponRolls.pct(up.damage()) + " damage");
        up.perks().forEach((id, v) -> {
            if (!mine.perks().containsKey(id)) parts.add("adds " + perkText(id, v));
        });
        if (mine.element().isEmpty() && !up.element().isEmpty()) parts.add("adds " + elementText(up));
        return String.join(" · ", parts) + " · keeps everything else";
    }

    // ------------------------------------------------------------ screens

    private static ClientSync.Dialog dialog(ServerPlayer p, String subtitle) {
        ClientSync.Dialog d = new ClientSync.Dialog(NpcManager.Role.BLACKSMITH.title(), "minecraft:anvil");
        d.subtitle(subtitle);
        d.chip(Coins.balance(p.server, p.getUUID()) + " coins", "info");
        return d;
    }

    /** The list of weapons the player carries. With only one, it goes straight to that weapon. */
    public static Component open(ServerPlayer p) {
        if (smith(p) == null) return tooFar();
        List<Integer> slots = weaponSlots(p);
        if (slots.size() == 1) return page(p, slots.get(0), check(p.getInventory().getItem(slots.get(0))));
        ClientSync.Dialog d = dialog(p, "Reforge a weapon");
        if (slots.isEmpty()) {
            d.greet("You've no weapon on you. Bring me one and I'll rework it.");
            d.close("Goodbye");
            ClientSync.openDialog(p, d);
            return Component.empty();
        }
        d.greet("Which one? You'll see my work before you choose.");
        d.section("Your weapons");
        int shown = 0;
        for (int slot : slots) {
            if (shown++ >= MAX_ROWS) break;
            ItemStack stack = p.getInventory().getItem(slot);
            Roll roll = WeaponRolls.roll(stack);
            String where = slot == p.getInventory().selected ? "In your hand · " : slot == OFFHAND ? "Off hand · " : "";
            d.action(icon(stack), name(stack, roll), where + rarityName(roll.rarity()) + " · " + stats(roll),
                    "kingdom town reforge " + slot + " " + check(stack));
            if (!WeaponRolls.offers(stack).isEmpty()) d.tag("Pick");
        }
        if (slots.size() > MAX_ROWS) d.line((slots.size() - MAX_ROWS) + " more in your bag. Hold the one you want and come back.");
        d.close("Done");
        ClientSync.openDialog(p, d);
        return Component.empty();
    }

    /** The weapon checked against a row's fingerprint, or null (and the list again) when it moved or changed. */
    @Nullable
    private static ItemStack checked(ServerPlayer p, int slot, int check) {
        ItemStack stack = weapon(p, slot);
        if (stack != null && check(stack) == check) return stack;
        p.sendSystemMessage(Chat.error("That weapon moved or changed. Here are your weapons again."));
        open(p);
        return null;
    }

    /** One weapon: what it has now, then either the offers to pick from, or the Reforge and Raise rarity rows. */
    public static Component page(ServerPlayer p, int slot, int check) {
        Smith smith = smith(p);
        if (smith == null) return tooFar();
        ItemStack stack = checked(p, slot, check);
        if (stack == null) return Component.empty();
        WeaponRollSettings s = settings();
        Roll mine = WeaponRolls.roll(stack);
        List<Roll> offers = WeaponRolls.offers(stack);
        String at = "kingdom town reforge " + slot + " " + check(stack);
        long coins = Coins.balance(p.server, p.getUUID());

        ClientSync.Dialog d = dialog(p, "Reforge a weapon");
        d.chip(rarityName(mine.rarity()), "info");
        d.section("Your weapon now");
        d.info(icon(stack), name(stack, mine), rarityName(mine.rarity()) + " · " + stats(mine));

        if (!offers.isEmpty()) {
            d.greet("Here's what I made. Take one, or keep yours as it is.");
            d.section("Pick one · already paid");
            for (int i = 0; i < offers.size(); i++) {
                d.action(icon(stack), "Take " + name(stack, offers.get(i)), offerText(mine, offers.get(i)), at + " take " + i);
            }
            d.action("minecraft:shield", "Keep mine", "Nothing changes · the new versions are thrown away", at + " keep");
        } else {
            d.greet("Nothing changes until you say so.");
            d.section("Reforge · new perks, same rarity");
            int cost = s.reforge().cost(mine.rarity());
            String free = smith == Smith.CLAN ? WeaponRolls.reforgeWait(p) : "";
            String what = "I make " + s.reforge().offers() + " new versions · take one or keep yours";
            if (mine.perks().isEmpty() && mine.element().isEmpty()) what += " · " + rarityName(mine.rarity()) + " has no perks: raise its rarity for those";
            if (free == null) {
                d.action("minecraft:anvil", "Reforge · free today", what, at + " roll");
                d.tag("Free");
            } else if (coins >= cost) {
                d.action("minecraft:anvil", "Reforge · " + cost + " coins", what + (free.isEmpty() ? "" : " · free again in " + free), at + " roll");
            } else {
                d.locked("minecraft:anvil", "Reforge · " + cost + " coins", "You have " + coins + " coins. Bounties and mining pay well");
            }

            d.section("Raise rarity · a sure upgrade");
            Roll up = s.raise(mine, new Random(check(stack)), melee(stack));
            WeaponRollSettings.Raise price = up == null ? null : s.reforge().raise().get(up.rarity());
            if (up == null) {
                d.info("minecraft:nether_star", rarityName(mine.rarity()) + " is the highest rarity", "Reforge it to change its perks");
            } else if (price == null) {
                d.info("minecraft:nether_star", rarityName(up.rarity()) + " can't be bought", "Bosses and rare enemies drop them");
            } else if (Levels.level(p) < price.level()) {
                d.locked("minecraft:nether_star", "Raise to " + rarityName(up.rarity()) + " · " + price.coins() + " coins",
                        "Needs level " + price.level() + " · you are level " + Levels.level(p));
                d.tag("Lv " + price.level());
            } else if (coins < price.coins()) {
                d.locked("minecraft:nether_star", "Raise to " + rarityName(up.rarity()) + " · " + price.coins() + " coins",
                        raiseText(mine, up) + " · you have " + coins + " coins");
            } else {
                d.action("minecraft:nether_star", "Raise to " + rarityName(up.rarity()) + " · " + price.coins() + " coins", raiseText(mine, up), at + " raise");
            }
        }
        if (weaponSlots(p).size() > 1 && offers.isEmpty()) {
            d.section("More");
            d.action("minecraft:iron_sword", "Pick another weapon", "Back to your weapons", "kingdom town reforge");
        }
        d.close("Done");
        ClientSync.openDialog(p, d);
        return Component.empty();
    }

    // ------------------------------------------------------------ actions

    /** Pays for a reforge (or uses the clan's free one) and saves the new versions on the weapon to pick from. */
    public static Component roll(ServerPlayer p, int slot, int check) {
        Smith smith = smith(p);
        if (smith == null) return tooFar();
        ItemStack stack = checked(p, slot, check);
        if (stack == null) return Component.empty();
        if (!WeaponRolls.offers(stack).isEmpty()) return page(p, slot, check);
        WeaponRollSettings s = settings();
        Roll mine = WeaponRolls.roll(stack);
        boolean free = smith == Smith.CLAN && WeaponRolls.reforgeWait(p) == null;
        int cost = s.reforge().cost(mine.rarity());
        if (!free && !Coins.spend(p, cost)) return Chat.error("A reforge costs " + cost + " coins.");
        if (free) WeaponRolls.freeReforgeUsed(p, true);
        WeaponRolls.setOffers(stack, s.offers(mine, new Random(p.getRandom().nextLong()), melee(stack)));
        p.serverLevel().playSound(null, p.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.NEUTRAL, 0.8f, 1.1f);
        return page(p, slot, check(stack));
    }

    /** Takes one of the waiting offers: the weapon becomes that version. */
    public static Component take(ServerPlayer p, int slot, int check, int offer) {
        if (smith(p) == null) return tooFar();
        ItemStack stack = checked(p, slot, check);
        if (stack == null) return Component.empty();
        List<Roll> offers = WeaponRolls.offers(stack);
        if (offer < 0 || offer >= offers.size()) return page(p, slot, check);
        WeaponRolls.setOffers(stack, List.of());
        WeaponRolls.write(stack, offers.get(offer));
        p.serverLevel().playSound(null, p.blockPosition(), SoundEvents.SMITHING_TABLE_USE, SoundSource.NEUTRAL, 0.9f, 1.0f);
        p.sendSystemMessage(Component.literal("Reforged: ").withStyle(ChatFormatting.GREEN).append(name(stack)));
        return page(p, slot, check(stack));
    }

    /** Keeps the weapon as it is and throws the waiting offers away. */
    public static Component keep(ServerPlayer p, int slot, int check) {
        if (smith(p) == null) return tooFar();
        ItemStack stack = checked(p, slot, check);
        if (stack == null) return Component.empty();
        if (WeaponRolls.offers(stack).isEmpty()) return page(p, slot, check);
        WeaponRolls.setOffers(stack, List.of());
        p.sendSystemMessage(Component.literal("Kept as it was: ").withStyle(ChatFormatting.YELLOW).append(name(stack)));
        return page(p, slot, check(stack));
    }

    /** Raises the weapon one rarity for coins: exactly the upgrade its page showed. */
    public static Component raise(ServerPlayer p, int slot, int check) {
        if (smith(p) == null) return tooFar();
        ItemStack stack = checked(p, slot, check);
        if (stack == null) return Component.empty();
        if (!WeaponRolls.offers(stack).isEmpty()) return Chat.error("Take one of the new versions or keep yours first.");
        WeaponRollSettings s = settings();
        Roll mine = WeaponRolls.roll(stack);
        Roll up = s.raise(mine, new Random(check), melee(stack));
        WeaponRollSettings.Raise price = up == null ? null : s.reforge().raise().get(up.rarity());
        if (price == null) return Chat.error("This weapon's rarity can't be raised any further here.");
        if (Levels.level(p) < price.level()) return Chat.error(rarityName(up.rarity()) + " needs level " + price.level() + ".");
        if (!Coins.spend(p, price.coins())) return Chat.error("Raising it to " + rarityName(up.rarity()) + " costs " + price.coins() + " coins.");
        WeaponRolls.write(stack, up);
        p.serverLevel().playSound(null, p.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.NEUTRAL, 0.8f, 0.9f);
        p.serverLevel().playSound(null, p.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6f, 1.2f);
        p.sendSystemMessage(Component.literal("Now " + rarityName(up.rarity()) + ": ").withStyle(ChatFormatting.GREEN).append(name(stack)));
        return page(p, slot, check(stack));
    }

    // ------------------------------------------------------------ self test

    /** {@code hero} must stand next to the town Blacksmith. Returns problems, empty when fine. */
    public static List<String> selfTest(ServerPlayer hero) {
        List<String> bad = new ArrayList<>();
        var data = com.dominiontrademarketing.kingdomcore.data.KingdomData.get(hero.server);
        var r = data.player(hero.getUUID());
        long coinsBefore = r.coins;
        int levelBefore = r.level;
        Inventory inv = hero.getInventory();
        inv.clearContent();
        inv.selected = 0;
        WeaponRollSettings s = settings();
        try {
            if (smith(hero) != Smith.TOWN) {
                bad.add("reforge: the hero is not at the town Blacksmith");
                return bad;
            }
            ItemStack sword = new ItemStack(net.minecraft.world.item.Items.IRON_SWORD);
            inv.setItem(0, sword);
            Roll rare = new Roll("rare", 0.10, Map.of("crit", 0.10), "", 0, "Keen", "");
            WeaponRolls.write(sword, rare);
            ItemStack bow = new ItemStack(net.minecraft.world.item.Items.BOW);
            inv.setItem(4, bow);
            WeaponRolls.write(bow, new Roll("common", 0.02, Map.of(), "", 0, "Trusty", ""));
            r.level = 1;
            r.coins = 10_000;
            open(hero);
            page(hero, 0, check(sword));

            // no coins: nothing happens
            r.coins = 0;
            roll(hero, 0, check(sword));
            if (!WeaponRolls.offers(sword).isEmpty()) bad.add("reforge: made offers without coins");

            // a reforge costs coins once, shows offers and leaves the weapon alone
            r.coins = 10_000;
            roll(hero, 0, check(sword));
            List<Roll> offers = WeaponRolls.offers(sword);
            if (offers.size() != s.reforge().offers()) bad.add("reforge: " + offers.size() + " offers, expected " + s.reforge().offers());
            if (r.coins != 10_000 - s.reforge().cost("rare")) bad.add("reforge: paid " + (10_000 - r.coins) + ", expected " + s.reforge().cost("rare"));
            if (!rare.equals(WeaponRolls.roll(sword))) bad.add("reforge: the weapon changed before the player chose");
            for (Roll o : offers) if (!o.rarity().equals("rare")) bad.add("reforge: an offer is " + o.rarity() + ", not rare");
            long paid = r.coins;
            roll(hero, 0, check(sword));
            if (r.coins != paid || !offers.equals(WeaponRolls.offers(sword))) bad.add("reforge: charged or re-rolled while offers were waiting");
            raise(hero, 0, check(sword));
            if (!rare.equals(WeaponRolls.roll(sword))) bad.add("reforge: raised rarity while offers were waiting");

            // a stale fingerprint changes nothing
            take(hero, 0, check(sword) + 1, 0);
            if (!rare.equals(WeaponRolls.roll(sword)) || WeaponRolls.offers(sword).isEmpty()) bad.add("reforge: a stale click went through");

            // keep: offers gone, weapon as it was
            keep(hero, 0, check(sword));
            if (!WeaponRolls.offers(sword).isEmpty() || !rare.equals(WeaponRolls.roll(sword))) bad.add("reforge: Keep mine changed the weapon or left offers");

            // take: the weapon becomes the offer
            roll(hero, 0, check(sword));
            offers = WeaponRolls.offers(sword);
            if (offers.size() > 1) {
                take(hero, 0, check(sword), 1);
                if (!offers.get(1).equals(WeaponRolls.roll(sword)) || !WeaponRolls.offers(sword).isEmpty()) bad.add("reforge: taking an offer didn't apply it");
            }

            // raise rarity: level gate, then exactly the upgrade the page showed, for the listed price
            Roll before = WeaponRolls.roll(sword);
            WeaponRollSettings.Raise price = s.reforge().raise().get("epic");
            if (price != null) {
                Roll shown = s.raise(before, new Random(check(sword)), true);
                if (price.level() > 1) {
                    raise(hero, 0, check(sword));
                    if (!before.equals(WeaponRolls.roll(sword))) bad.add("reforge: raised to epic below level " + price.level());
                }
                r.level = price.level();
                paid = r.coins;
                raise(hero, 0, check(sword));
                Roll after = WeaponRolls.roll(sword);
                if (!shown.equals(after)) bad.add("reforge: raise gave " + after + ", the page showed " + shown);
                if (paid - r.coins != price.coins()) bad.add("reforge: raise cost " + (paid - r.coins) + ", expected " + price.coins());
                if (after.damage() < before.damage() || !after.perks().keySet().containsAll(before.perks().keySet())) bad.add("reforge: raise lost something: " + before + " -> " + after);
            }

            // a bow never gets melee perks from a raise, and the words never come out empty
            Roll bowUp = s.raise(WeaponRolls.roll(bow), new Random(check(bow)), melee(bow));
            if (bowUp != null && (bowUp.perks().containsKey("speed") || bowUp.perks().containsKey("reach"))) bad.add("reforge: a bow would get a melee perk");
            if (bowUp != null && raiseText(WeaponRolls.roll(bow), bowUp).isBlank()) bad.add("reforge: empty raise text");
            String text = offerText(rare, new Roll("rare", 0.12, Map.of("leech", 0.05), "fire", 0.2, "Searing", ""));
            if (!text.contains("loses crit chance") || !text.contains("(new)") || !text.contains(UP.trim())) bad.add("reforge: offer text is missing its marks: " + text);
        } finally {
            r.coins = coinsBefore;
            r.level = levelBefore;
            data.setDirty();
            inv.clearContent();
        }
        return bad;
    }
}
