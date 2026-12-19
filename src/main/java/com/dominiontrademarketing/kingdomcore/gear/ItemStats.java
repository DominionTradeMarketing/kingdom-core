package com.dominiontrademarketing.kingdomcore.gear;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.combat.RangedFeel;
import com.dominiontrademarketing.kingdomcore.item.SecretItems;
import com.dominiontrademarketing.kingdomcore.mining.Sockets;
import com.dominiontrademarketing.kingdomcore.rules.StatCompare;
import com.dominiontrademarketing.kingdomcore.rules.StatCompare.Stat;
import com.dominiontrademarketing.kingdomcore.rules.StatCompare.Unit;
import com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings;

import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;

/**
 * The real numbers of any weapon or armor piece, for its tooltip and the Vault's compare pane, and which item of the
 * player's it should be compared with. Every class and spin-off uses the same numbers: a spin-off counts as its base
 * class (Berserker = Warrior). Damage includes the weapon's roll, ruby gems and the tier cap (a weapon above your tier
 * hits like your own tier's); class traits that change every weapon of a kind alike (Warrior -25% bow) are left out,
 * so they don't change the comparison. See {@link StatCompare} for the references.
 */
public final class ItemStats {
    /** Vanilla arrow: base damage 2, full-draw bow speed 3, crossbow 3.15, crossbow charge 25 ticks. */
    static final double ARROW_BASE = 2.0, BOW_SPEED = 3.0, CROSSBOW_SPEED = 3.15, CROSSBOW_CHARGE_SECONDS = 1.25;
    /** Staff bolt: seconds between casts. */
    static final double BOLT_SECONDS = GearWeapons.BOLT_COOLDOWN / 20.0;

    public enum Kind { MELEE, RANGED, STAFF, ARMOR, NONE }

    /** Whose numbers: the class family ("archer", spin-offs as their base class, "" for none) and the top gear tier allowed. */
    public record Viewer(String family, int allowedTier) {}

    private ItemStats() {}

    public static Kind kind(ItemStack s) {
        if (s.isEmpty()) return Kind.NONE;
        if (s.getItem() instanceof ArmorItem) return Kind.ARMOR;
        if (s.getItem() instanceof GearWeapons.Staff) return Kind.STAFF;
        if (s.getItem() instanceof ProjectileWeaponItem) return Kind.RANGED;
        if (WeaponRolls.isWeapon(s)) return Kind.MELEE;
        return Kind.NONE;
    }

    /** "bow", "crossbow", "staff", "weapon" or the armor slot, for "vs your ...". */
    public static String kindName(ItemStack s) {
        return switch (kind(s)) {
            case RANGED -> s.getItem() instanceof CrossbowItem ? "crossbow" : "bow";
            case STAFF -> "staff";
            case ARMOR -> ((ArmorItem) s.getItem()).getType().getName();
            case MELEE -> "weapon";
            case NONE -> "item";
        };
    }

    /**
     * The item {@code s} would replace: the armor worn in its slot; for weapons, the same kind held in the main hand,
     * else the best of that kind on the hotbar. EMPTY when there is none (or {@code s} is that item itself).
     */
    public static ItemStack rival(ItemStack s, @Nullable Player player, Viewer v) {
        Kind k = kind(s);
        if (player == null || k == Kind.NONE) return ItemStack.EMPTY;
        if (k == Kind.ARMOR) {
            ItemStack worn = player.getItemBySlot(((ArmorItem) s.getItem()).getEquipmentSlot());
            return worn == s ? ItemStack.EMPTY : worn;
        }
        ItemStack held = player.getMainHandItem();
        if (held != s && kind(held) == k) return held;
        ItemStack best = ItemStack.EMPTY;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 9; i++) {
            ItemStack h = player.getInventory().getItem(i);
            if (h == s || kind(h) != k) continue;
            double score = main(stats(h, v));
            if (score > bestScore) {
                best = h;
                bestScore = score;
            }
        }
        return best;
    }

    /** True when {@code s} is the item the player uses for its kind right now (main hand, or worn). */
    public static boolean inUse(ItemStack s, @Nullable Player player) {
        if (player == null || s.isEmpty()) return false;
        if (s.getItem() instanceof ArmorItem a) return player.getItemBySlot(a.getEquipmentSlot()) == s;
        return player.getMainHandItem() == s;
    }

    private static double main(List<Stat> stats) {
        for (Stat s : stats) if (s.main()) return s.value();
        return 0;
    }

    /** The stat lines of {@code s} for viewer {@code v}; empty for items that are neither weapon nor armor. */
    public static List<Stat> stats(ItemStack s, Viewer v) {
        return switch (kind(s)) {
            case MELEE -> melee(s, v, true);
            case RANGED -> ranged(s, v);
            case STAFF -> staff(s, v);
            case ARMOR -> armor(s, v);
            case NONE -> List.of();
        };
    }

    // ------------------------------------------------------------ weapons

    private static List<Stat> melee(ItemStack s, Viewer v, boolean main) {
        Attrs a = Attrs.of(s, EquipmentSlot.MAINHAND);
        double scale = GearTiers.scale(v.allowedTier(), s);
        double damage = a.total(Attributes.ATTACK_DAMAGE, 1) * (1 + Sockets.rubyDamage(s)) * scale;
        double speed = a.total(Attributes.ATTACK_SPEED, 4);
        List<Stat> out = new ArrayList<>();
        Stat dps = new Stat("dps", "Damage per second", damage * speed, Unit.NUMBER);
        out.add(main ? dps.asMain() : dps);
        out.add(new Stat("damage", "Damage per hit", damage, Unit.NUMBER));
        out.add(new Stat("speed", "Attacks per second", speed, Unit.NUMBER));
        double reach = a.adds(Attributes.ENTITY_INTERACTION_RANGE);
        if (reach != 0) out.add(new Stat("reach", "Extra reach", reach, Unit.BLOCKS));
        skillBonus(s, v, out);
        perks(s, out);
        a.others(out, Attributes.ATTACK_DAMAGE, Attributes.ATTACK_SPEED, Attributes.ENTITY_INTERACTION_RANGE);
        return out;
    }

    private static List<Stat> ranged(ItemStack s, Viewer v) {
        boolean crossbow = s.getItem() instanceof CrossbowItem;
        boolean archer = "archer".equals(v.family());
        double shot = archer ? RangedFeel.SHOT_DAMAGE : 1;
        // vanilla: ceil(speed x base damage), and a full-power arrow is a crit for up to half that + 1 more
        int hit = (int) Math.ceil((crossbow ? CROSSBOW_SPEED : BOW_SPEED) * ARROW_BASE * shot - 1e-9);
        int critMax = hit / 2 + 1;
        GearDefinition.Weapon w = Gear.weapon(s);
        WeaponRollSettings.Roll roll = WeaponRolls.roll(s);
        double mult = (1 + (w == null ? 0 : w.arrowBonus())) * (1 + (roll == null ? 0 : roll.damage()))
                * (1 + Sockets.rubyDamage(s)) * GearTiers.scale(v.allowedTier(), s);
        double low = hit * mult, high = (hit + critMax) * mult, avg = (hit + critMax / 2.0) * mult;
        double draw = crossbow ? CROSSBOW_CHARGE_SECONDS : archer ? RangedFeel.FULL_DRAW_TICKS / 20.0 : 1.0;
        // the Hollowhorn's ghosts: plain arrows (no bow bonus, no crit) that home in and land on the same target too
        int ghost = 0, ghosts = 0;
        if (s.getItem() instanceof SecretItems.Hollowhorn) {
            ghost = (int) Math.ceil(BOW_SPEED * ARROW_BASE * SecretItems.Hollowhorn.GHOST_SHARE * shot - 1e-9);
            ghosts = SecretItems.Hollowhorn.GHOST_ARROWS;
        }
        List<Stat> out = new ArrayList<>();
        out.add(new Stat("dps", "Damage per second", (avg + ghosts * ghost) / draw, Unit.NUMBER).asMain());
        out.add(new Stat("arrow", "Arrow damage", avg, Unit.NUMBER).withText(StatCompare.number(low) + "-" + StatCompare.number(high)));
        if (ghosts > 0) out.add(new Stat("extra_arrows", "Homing ghost arrows", ghosts * ghost, Unit.NUMBER).withText(ghosts + " x " + ghost));
        out.add(new Stat("draw", crossbow ? "Reload time" : "Full draw", draw, Unit.SECONDS).lowerBetter());
        perks(s, out);
        Attrs.of(s, EquipmentSlot.MAINHAND).others(out);
        return out;
    }

    private static List<Stat> staff(ItemStack s, Viewer v) {
        GearDefinition def = Gear.of(s);
        if (def == null || !def.classId().equals(v.family())) {
            List<Stat> out = melee(s, v, true);
            out.add(new Stat("bolt", "Magic bolt (" + (def == null ? "?" : GearBonuses.className(def)) + " only)", 0, Unit.NUMBER).withText("can't cast"));
            return out;
        }
        WeaponRollSettings.Roll roll = WeaponRolls.roll(s);
        double bolt = def.weapon().boltDamage() * (1 + (roll == null ? 0 : roll.damage())) * GearTiers.scale(v.allowedTier(), s);
        // every 4th bolt hit bursts for one more bolt's damage
        double perCast = bolt * (1 + GearWeapons.BURST_SHARE / RangedFeel.BURST_EVERY);
        List<Stat> out = new ArrayList<>();
        out.add(new Stat("dps", "Damage per second", perCast / BOLT_SECONDS, Unit.NUMBER).asMain());
        out.add(new Stat("bolt", "Bolt damage", bolt, Unit.NUMBER));
        out.add(new Stat("cast", "Time between bolts", BOLT_SECONDS, Unit.SECONDS).lowerBetter());
        for (Stat m : melee(s, v, false)) {
            if (m.key().equals("damage")) out.add(new Stat("melee", "Melee hit", m.value(), Unit.NUMBER));
            else if (!m.key().equals("dps") && !m.key().equals("speed") && out.stream().noneMatch(o -> o.key().equals(m.key()))) out.add(m);
        }
        return out;
    }

    /** Class gear's "+X% skill damage", which only works for its own class. */
    private static void skillBonus(ItemStack s, Viewer v, List<Stat> out) {
        GearDefinition def = Gear.of(s);
        if (def == null || def.weapon().skillBonus() <= 0) return;
        if (def.classId().equals(v.family())) out.add(new Stat("skill", "Skill damage", def.weapon().skillBonus(), Unit.PERCENT));
        else out.add(new Stat("skill", "Skill damage (" + GearBonuses.className(def) + " only)", 0, Unit.PERCENT)
                .withText("+" + StatCompare.format(def.weapon().skillBonus(), Unit.PERCENT)));
    }

    /** A roll's crit chance and life steal (its damage and attack speed are already in the numbers above). */
    private static void perks(ItemStack s, List<Stat> out) {
        WeaponRollSettings.Roll r = WeaponRolls.roll(s);
        if (r == null) return;
        double crit = r.perks().getOrDefault("crit", 0.0);
        if (crit > 0) out.add(new Stat("crit", "Crit chance", crit, Unit.PERCENT));
        double leech = r.perks().getOrDefault("leech", 0.0);
        if (leech > 0) out.add(new Stat("leech", "Life steal", leech, Unit.PERCENT));
        if (!r.element().isEmpty()) {
            String e = r.element().substring(0, 1).toUpperCase(java.util.Locale.ROOT) + r.element().substring(1);
            out.add(new Stat("element_" + r.element(), e + " chance", r.elementChance(), Unit.PERCENT)); // fire vs shock: not the same stat
        }
    }

    // ------------------------------------------------------------ armor

    private static List<Stat> armor(ItemStack s, Viewer v) {
        EquipmentSlot slot = ((ArmorItem) s.getItem()).getEquipmentSlot();
        Attrs a = Attrs.of(s, slot);
        double armor = a.adds(Attributes.ARMOR);
        double tough = a.adds(Attributes.ARMOR_TOUGHNESS);
        double health = a.adds(Attributes.MAX_HEALTH);
        GearDefinition def = Gear.of(s);
        if (def != null) health += def.armor().health() / 4.0;
        double kb = a.adds(Attributes.KNOCKBACK_RESISTANCE);
        List<Stat> out = new ArrayList<>();
        out.add(new Stat("defense", "Defense rating", defense(armor, tough, health), Unit.NUMBER).asMain());
        out.add(new Stat("armor", "Armor", armor, Unit.NUMBER));
        if (tough != 0) out.add(new Stat("toughness", "Toughness", tough, Unit.NUMBER));
        if (health != 0) out.add(new Stat("health", "Health", health, Unit.NUMBER));
        if (kb != 0) out.add(new Stat("knockback", "Knockback resist", kb, Unit.PERCENT));
        a.others(out, Attributes.ARMOR, Attributes.ARMOR_TOUGHNESS, Attributes.MAX_HEALTH, Attributes.KNOCKBACK_RESISTANCE);
        return out;
    }

    /**
     * One number for "how well does this piece protect": armor points, plus half of toughness and of extra health
     * (2 health = 1 heart). Draft weights: an armor point cuts about 4% of a hit, toughness only matters against big
     * hits, and a heart is worth about what 2 armor points save over a fight.
     */
    public static double defense(double armor, double toughness, double health) {
        return armor + toughness / 2 + health / 2;
    }

    // ------------------------------------------------------------ attribute sums

    /** An item's attribute modifiers for one slot (with rolls and gems, through NeoForge's attribute event). */
    private static final class Attrs {
        private final Map<Holder<Attribute>, double[]> sums = new LinkedHashMap<>();

        static Attrs of(ItemStack s, EquipmentSlot slot) {
            Attrs a = new Attrs();
            s.getAttributeModifiers().forEach(slot, (attr, mod) -> {
                double[] t = a.sums.computeIfAbsent(attr, k -> new double[] {0, 0, 1});
                switch (mod.operation()) {
                    case ADD_VALUE -> t[0] += mod.amount();
                    case ADD_MULTIPLIED_BASE -> t[1] += mod.amount();
                    case ADD_MULTIPLIED_TOTAL -> t[2] *= 1 + mod.amount();
                }
            });
            return a;
        }

        @Nullable
        private double[] find(Holder<Attribute> attr) {
            for (Map.Entry<Holder<Attribute>, double[]> e : sums.entrySet()) if (e.getKey().is(attr)) return e.getValue();
            return null;
        }

        double adds(Holder<Attribute> attr) {
            double[] t = find(attr);
            return t == null ? 0 : t[0];
        }

        /** Like the player's own number would come out: (base + adds) x (1 + base shares) x total shares. */
        double total(Holder<Attribute> attr, double base) {
            double[] t = find(attr);
            return t == null ? base : (base + t[0]) * (1 + t[1]) * t[2];
        }

        /** Every other attribute as its own line ("Movement Speed +5%"), so nothing on the item goes unshown. */
        @SafeVarargs
        final void others(List<Stat> out, Holder<Attribute>... skip) {
            sums.forEach((attr, t) -> {
                for (Holder<Attribute> k : skip) if (k.is(attr)) return;
                String name = Component.translatable(attr.value().getDescriptionId()).getString();
                String key = attr.getRegisteredName();
                if (t[0] != 0) out.add(new Stat(key, name, t[0], Unit.NUMBER));
                double pct = (1 + t[1]) * t[2] - 1;
                if (Math.abs(pct) > 1e-6) out.add(new Stat(key + "%", name, pct, Unit.PERCENT));
            });
        }
    }
}
