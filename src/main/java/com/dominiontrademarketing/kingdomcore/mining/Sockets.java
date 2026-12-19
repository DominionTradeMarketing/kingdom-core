package com.dominiontrademarketing.kingdomcore.mining;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.gear.WeaponRolls;
import com.dominiontrademarketing.kingdomcore.rules.MiningSettings;
import com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings;
import com.dominiontrademarketing.kingdomcore.skills.Abilities;

import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Gem sockets (mining part 3, Diablo-style): the Jeweler sets gems into weapons and armor, and takes them out again
 * for free. Each gem does one thing in a weapon and another in armor, stronger the better its quality (medium power,
 * numbers in mining.json "sockets", Draft). Gems are stored in the item's custom data ("kingdom_gems", a list of gem
 * item ids), so they stay with the item when it's dropped, traded or upgraded.
 * <p>Weapon: ruby +damage, sapphire chance to slow, topaz +attack speed, jade life steal, onyx +damage to bosses,
 * moonstone +damage at night. Armor (each piece): ruby +max health, sapphire +armor, topaz +move speed,
 * jade health regen, onyx +toughness, moonstone +mining speed.
 */
public final class Sockets {
    private Sockets() {}

    public static final String TAG = "kingdom_gems";
    /** Ticks between Jade regen pulses. */
    static final int REGEN_TICKS = 100;
    private static final int SLOW_TICKS = 40;

    public static void register(IEventBus bus) {
        bus.addListener(Sockets::onAttributes);
        bus.addListener(EventPriority.LOW, Sockets::onIncomingDamage);
        bus.addListener(Sockets::onPlayerTick);
        bus.addListener(Sockets::onTooltip);
    }

    static MiningSettings.Sockets settings() {
        return Definitions.mining().sockets();
    }

    // ------------------------------------------------------------ which items, how many sockets

    public static boolean isArmor(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof ArmorItem;
    }

    /** How many sockets an item has: weapons 1 (Epic and Legendary 2), armor pieces 1, anything else 0. */
    public static int slots(ItemStack stack) {
        if (isArmor(stack)) return settings().armorSlots();
        if (!WeaponRolls.isWeapon(stack)) return 0;
        WeaponRollSettings.Roll r = WeaponRolls.roll(stack);
        boolean big = r != null && (r.rarity().equals("epic") || r.rarity().equals("legendary"));
        return big ? settings().bigWeaponSlots() : settings().weaponSlots();
    }

    /** The gem item ids set in an item, in socket order. */
    @SuppressWarnings("deprecation")
    public static List<String> gems(ItemStack stack) {
        List<String> out = new ArrayList<>();
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return out;
        CompoundTag root = data.getUnsafe();
        if (!root.contains(TAG, Tag.TAG_LIST)) return out;
        ListTag list = root.getList(TAG, Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            String id = list.getString(i);
            if (MiningSettings.parseGem(id) != null) out.add(id);
        }
        return out;
    }

    static void setGems(ItemStack stack, List<String> gems) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            if (gems.isEmpty()) {
                tag.remove(TAG);
                return;
            }
            ListTag list = new ListTag();
            for (String g : gems) list.add(StringTag.valueOf(g));
            tag.put(TAG, list);
        });
    }

    /** Sets a gem in the first free socket. False if the item has no free socket or the id isn't a gem. */
    public static boolean add(ItemStack stack, String gem) {
        if (MiningSettings.parseGem(gem) == null) return false;
        List<String> g = gems(stack);
        if (g.size() >= slots(stack)) return false;
        g.add(gem);
        setGems(stack, g);
        return true;
    }

    /** Takes the gem out of socket {@code index}. Returns its id, or null if there was none. */
    public static String remove(ItemStack stack, int index) {
        List<String> g = gems(stack);
        if (index < 0 || index >= g.size()) return null;
        String out = g.remove(index);
        setGems(stack, g);
        return out;
    }

    /** Total value of one gem type across the gems in an item. */
    static double sum(ItemStack stack, String gemType, boolean inWeapon) {
        double t = 0;
        for (String g : gems(stack)) {
            String[] p = MiningSettings.parseGem(g);
            if (p != null && p[0].equals(gemType)) t += settings().value(g, inWeapon);
        }
        return t;
    }

    /** What a gem does, in a weapon or in armor, as a short line ("+8% damage"). */
    public static String effect(String gem, boolean inWeapon) {
        String[] p = MiningSettings.parseGem(gem);
        if (p == null) return "";
        double v = settings().value(gem, inWeapon);
        String pct = Math.round(v * 100) + "%";
        String pts = v == Math.floor(v) ? String.valueOf((int) v) : String.valueOf(v);
        if (inWeapon) {
            return switch (p[0]) {
                case "ruby" -> "+" + pct + " damage";
                case "sapphire" -> pct + " chance to slow";
                case "topaz" -> "+" + pct + " attack speed";
                case "jade" -> pct + " life steal";
                case "onyx" -> "+" + pct + " damage to bosses";
                case "moonstone" -> "+" + pct + " damage at night";
                default -> "";
            };
        }
        return switch (p[0]) {
            case "ruby" -> "+" + pts + " max health";
            case "sapphire" -> "+" + pts + " armor";
            case "topaz" -> "+" + pct + " move speed";
            case "jade" -> "heals " + pts + " health every " + (REGEN_TICKS / 20) + "s";
            case "onyx" -> "+" + pts + " armor toughness";
            case "moonstone" -> "+" + pct + " mining speed";
            default -> "";
        };
    }

    // ------------------------------------------------------------ what gems do

    private static ResourceLocation modId(String gem, String slot) {
        return ResourceLocation.fromNamespaceAndPath("kingdom_core", "gem_" + gem + "_" + slot);
    }

    /** Stat gems show up as the item's own attribute lines. */
    private static void onAttributes(ItemAttributeModifierEvent event) {
        ItemStack stack = event.getItemStack();
        if (gems(stack).isEmpty()) return;
        if (isArmor(stack)) {
            EquipmentSlot slot = ((ArmorItem) stack.getItem()).getEquipmentSlot();
            EquipmentSlotGroup group = EquipmentSlotGroup.bySlot(slot);
            String name = slot.getName();
            add(event, stack, "ruby", false, Attributes.MAX_HEALTH, AttributeModifier.Operation.ADD_VALUE, group, name);
            add(event, stack, "sapphire", false, Attributes.ARMOR, AttributeModifier.Operation.ADD_VALUE, group, name);
            add(event, stack, "topaz", false, Attributes.MOVEMENT_SPEED, AttributeModifier.Operation.ADD_MULTIPLIED_BASE, group, name);
            add(event, stack, "onyx", false, Attributes.ARMOR_TOUGHNESS, AttributeModifier.Operation.ADD_VALUE, group, name);
            add(event, stack, "moonstone", false, Attributes.BLOCK_BREAK_SPEED, AttributeModifier.Operation.ADD_MULTIPLIED_BASE, group, name);
        } else if (WeaponRolls.isWeapon(stack)) {
            add(event, stack, "topaz", true, Attributes.ATTACK_SPEED, AttributeModifier.Operation.ADD_MULTIPLIED_BASE,
                    EquipmentSlotGroup.MAINHAND, "mainhand");
        }
    }

    private static void add(ItemAttributeModifierEvent event, ItemStack stack, String gem, boolean inWeapon, Holder<Attribute> attribute,
                            AttributeModifier.Operation op, EquipmentSlotGroup group, String slotName) {
        double v = sum(stack, gem, inWeapon);
        if (v > 0) event.addModifier(attribute, new AttributeModifier(modId(gem, slotName), v, op), group);
    }

    /** Weapon gems on hits: melee and arrows, not skills. */
    private static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide()) return;
        DamageSource source = event.getSource();
        if (!(source.getEntity() instanceof ServerPlayer p) || !Abilities.isEnemy(victim, p) || Abilities.isSkillHit()) return;
        ItemStack weapon;
        if (source.getDirectEntity() instanceof AbstractArrow arrow) weapon = arrow.getWeaponItem();
        else if (source.getDirectEntity() == p) weapon = p.getMainHandItem();
        else return;
        if (weapon == null || gems(weapon).isEmpty()) return;
        event.setAmount((float) (event.getAmount() * hitMultiplier(weapon, victim)));
        double slow = sum(weapon, "sapphire", true);
        if (slow > 0 && p.getRandom().nextDouble() < slow) {
            victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, SLOW_TICKS, 1), p);
            Abilities.particles(p.serverLevel(), ParticleTypes.SNOWFLAKE, victim.position().add(0, victim.getBbHeight() / 2, 0), 8, 0.3, 0.02);
        }
        double leech = sum(weapon, "jade", true);
        if (leech > 0) p.heal((float) (event.getAmount() * leech));
    }

    /** A weapon's ruby damage bonus (0.05 = +5%), for its tooltip. */
    public static double rubyDamage(ItemStack weapon) {
        return sum(weapon, "ruby", true);
    }

    /** Damage multiplier from ruby, onyx (bosses) and moonstone (night) gems in a weapon. */
    static double hitMultiplier(ItemStack weapon, LivingEntity victim) {
        double m = 1 + sum(weapon, "ruby", true);
        if (WeaponRolls.isBoss(victim)) m += sum(weapon, "onyx", true);
        if (victim.level().isNight()) m += sum(weapon, "moonstone", true);
        return m;
    }

    /** Jade in armor: a little health every few seconds. */
    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.tickCount % REGEN_TICKS != 0 || p.isDeadOrDying()) return;
        if (p.getHealth() >= p.getMaxHealth()) return;
        float heal = (float) armorJade(p);
        if (heal > 0) p.heal(heal);
    }

    static double armorJade(ServerPlayer p) {
        double t = 0;
        for (EquipmentSlot s : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            t += sum(p.getItemBySlot(s), "jade", false);
        }
        return t;
    }

    private static void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        int slots = slots(stack);
        if (slots <= 0) return;
        List<Component> tip = event.getToolTip();
        boolean weapon = !isArmor(stack);
        List<String> gems = gems(stack);
        int at = Math.min(tip.size(), 1);
        List<Component> lines = new ArrayList<>();
        for (int i = 0; i < slots; i++) {
            if (i < gems.size()) {
                String g = gems.get(i);
                lines.add(Component.literal("◆ " + Jeweler.name(g) + ": " + effect(g, weapon)).withStyle(color(g)));
            } else {
                lines.add(Component.literal("◇ Empty gem socket (the Jeweler sets gems)").withStyle(ChatFormatting.DARK_GRAY));
            }
        }
        tip.addAll(at, lines);
    }

    static ChatFormatting color(String gem) {
        String[] p = MiningSettings.parseGem(gem);
        if (p == null) return ChatFormatting.GRAY;
        return switch (p[0]) {
            case "ruby" -> ChatFormatting.RED;
            case "sapphire" -> ChatFormatting.BLUE;
            case "topaz" -> ChatFormatting.GOLD;
            case "jade" -> ChatFormatting.GREEN;
            case "onyx" -> ChatFormatting.DARK_PURPLE;
            case "moonstone" -> ChatFormatting.AQUA;
            default -> ChatFormatting.GRAY;
        };
    }

    /** The best gem of each type a player owns, best quality first: gem item id -> how many. For the Jeweler. */
    static Map<String, Long> owned(ServerPlayer p) {
        Map<String, Long> out = new LinkedHashMap<>();
        List<String> qualities = new ArrayList<>(MiningSettings.QUALITIES);
        java.util.Collections.reverse(qualities);
        for (String gem : MiningSettings.GEMS) {
            for (String q : qualities) {
                String id = MiningSettings.gemId(gem, q);
                long n = Jeweler.count(p, id);
                if (n > 0) {
                    out.put(id, n);
                    break;
                }
            }
        }
        return out;
    }
}
