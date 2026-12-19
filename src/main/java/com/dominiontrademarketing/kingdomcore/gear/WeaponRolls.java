package com.dominiontrademarketing.kingdomcore.gear;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.boss.RareBosses;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings;
import com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings.Roll;
import com.dominiontrademarketing.kingdomcore.skills.Abilities;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;
import net.neoforged.neoforge.event.ModifyDefaultComponentsEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Nothing wears out (weapons, tools, armor), and every weapon is one of a kind (loot-shooter style): the first time a player carries it,
 * it rolls a rarity, a damage bonus, perks and maybe an element, and gets a name to match ("Searing Levy Longsword").
 * Numbers are in kingdom_settings/weapon_rolls.json (Draft). Rolls are stored in the item's custom data, so they
 * survive trading, dropping, dying and gear upgrades.
 */
public final class WeaponRolls {
    public static final String TAG = "kingdom_roll";
    private static final ResourceLocation REACH_ID = GearWeapons.id("roll_reach");
    /** Ticks between bag checks for new weapons. */
    private static final int SCAN_TICKS = 10;
    /** Effect lengths in ticks. Draft. */
    private static final int BURN_SECONDS = 4, FROST_TICKS = 60, VENOM_TICKS = 80;

    /** True while a shock arc is landing, so arcs don't set off more arcs. */
    private static boolean arcing;

    private WeaponRolls() {}

    static void register(IEventBus modBus, IEventBus bus) {
        modBus.addListener(EventPriority.LOWEST, WeaponRolls::onDefaultComponents);
        bus.addListener(WeaponRolls::onAttributes);
        bus.addListener(WeaponRolls::onPlayerTick);
        bus.addListener(EventPriority.HIGH, WeaponRolls::onDrops);
        bus.addListener(EventPriority.LOW, WeaponRolls::onIncomingDamage);
        bus.addListener(WeaponRolls::onTooltip);
        bus.addListener(WeaponRolls::onCommands);
    }

    // ------------------------------------------------------------ which items

    /** Swords, axes, bows, crossbows, tridents, maces, and our class hammers, daggers, bows and staffs. */
    public static boolean isWeapon(Item item) {
        // legendary relics are one of a kind: no random roll, no salvage, no reforge
        if (item instanceof com.dominiontrademarketing.kingdomcore.relic.RelicItems.Marker) return false;
        return item instanceof SwordItem || item instanceof AxeItem || item instanceof ProjectileWeaponItem
                || item instanceof TridentItem || item instanceof MaceItem || item instanceof GearWeapons.Staff;
    }

    public static boolean isWeapon(ItemStack stack) {
        return !stack.isEmpty() && isWeapon(stack.getItem());
    }

    /** Bows, crossbows and staffs can't roll melee-only perks (attack speed, reach). */
    public static boolean isMelee(Item item) {
        return !(item instanceof ProjectileWeaponItem) && !(item instanceof GearWeapons.Staff);
    }

    /**
     * No durability on anything: every weapon, tool, piece of armor, shield and elytra is unbreakable from the start,
     * so old gear in chests is too. Lowest priority, so items other mods make breakable are caught as well.
     */
    private static void onDefaultComponents(ModifyDefaultComponentsEvent event) {
        event.modifyMatching(item -> item.components().has(DataComponents.MAX_DAMAGE),
                patch -> patch.set(DataComponents.UNBREAKABLE, new Unbreakable(true)));
    }

    // ------------------------------------------------------------ reading and writing rolls

    @SuppressWarnings("deprecation")
    @Nullable
    public static Roll roll(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag root = data.getUnsafe();
        if (!root.contains(TAG)) return null;
        return fromTag(root.getCompound(TAG));
    }

    public static boolean isRolled(ItemStack stack) {
        return roll(stack) != null;
    }

    /** Damage multiplier from the roll, 1 when unrolled. Used for staff bolts and arrows. */
    public static float damageMultiplier(ItemStack stack) {
        Roll r = roll(stack);
        return r == null ? 1f : (float) (1 + r.damage());
    }

    /** Rolls a weapon that has no roll yet. {@code floor} is the lowest rarity allowed, or null. Returns the roll. */
    @Nullable
    public static Roll rollIfNew(ItemStack stack, Random random, @Nullable String floor) {
        if (!isWeapon(stack) || isRolled(stack)) return null;
        WeaponRollSettings s = Definitions.weaponRolls();
        String itemFloor = stack.getRarity() == Rarity.EPIC && s.rarity("epic") != null ? "epic" : null;
        String use = floor == null ? itemFloor : itemFloor == null ? floor : s.rank(itemFloor) > s.rank(floor) ? itemFloor : floor;
        Roll r = s.roll(random, use, isMelee(stack.getItem()));
        write(stack, r);
        return r;
    }

    /** Stores a roll on a weapon and gives it the matching name and lore. Replaces any older roll. */
    public static void write(ItemStack stack, Roll r) {
        CompoundTag t = toTag(r);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.put(TAG, t));
        refreshName(stack);
    }

    private static CompoundTag toTag(Roll r) {
        CompoundTag t = new CompoundTag();
        t.putString("rarity", r.rarity());
        t.putDouble("damage", r.damage());
        CompoundTag perks = new CompoundTag();
        r.perks().forEach(perks::putDouble);
        t.put("perks", perks);
        t.putString("element", r.element());
        t.putDouble("element_chance", r.elementChance());
        t.putString("prefix", r.prefix());
        t.putString("title", r.title());
        return t;
    }

    private static Roll fromTag(CompoundTag t) {
        Map<String, Double> perks = new LinkedHashMap<>();
        CompoundTag p = t.getCompound("perks");
        for (String k : p.getAllKeys()) perks.put(k, p.getDouble(k));
        return new Roll(t.getString("rarity"), t.getDouble("damage"), perks, t.getString("element"), t.getDouble("element_chance"),
                t.getString("prefix"), t.getString("title"));
    }

    // ------------------------------------------------------------ reforge offers

    /** Where a weapon keeps the new versions a Blacksmith made for it, until the player takes one or keeps their own. */
    public static final String OFFERS_TAG = "kingdom_reforge";

    /** The reforge offers waiting on this weapon (paid for, not yet chosen). Empty when there are none. */
    @SuppressWarnings("deprecation")
    public static List<Roll> offers(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || !data.getUnsafe().contains(OFFERS_TAG)) return List.of();
        List<Roll> out = new ArrayList<>();
        net.minecraft.nbt.ListTag list = data.getUnsafe().getList(OFFERS_TAG, net.minecraft.nbt.Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) out.add(fromTag(list.getCompound(i)));
        return out;
    }

    /** Saves reforge offers on the weapon, so closing the Blacksmith's screen never wastes what was paid. Empty clears them. */
    public static void setOffers(ItemStack stack, List<Roll> offers) {
        if (offers.isEmpty()) {
            if (stack.get(DataComponents.CUSTOM_DATA) == null) return;
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.remove(OFFERS_TAG));
            return;
        }
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        for (Roll r : offers) list.add(toTag(r));
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.put(OFFERS_TAG, list));
    }

    /** Rebuilds a rolled weapon's name and lore, e.g. after a smithing upgrade changed the base item. */
    public static void refreshName(ItemStack stack) {
        Roll r = roll(stack);
        if (r == null) return;
        WeaponRollSettings s = Definitions.weaponRolls();
        WeaponRollSettings.Rarity rarity = s.rarity(r.rarity());
        ChatFormatting color = rarity == null ? ChatFormatting.WHITE : color(rarity.color());
        Item item = stack.getItem();
        Component base = item.getName(item.getDefaultInstance());
        MutableComponent name = Component.empty();
        if (!r.prefix().isEmpty()) name.append(Component.literal(r.prefix() + " ").withStyle(color));
        name.append(base.copy().withStyle(color));
        if (!r.title().isEmpty()) name.append(Component.literal(" " + r.title()).withStyle(color));
        stack.set(DataComponents.ITEM_NAME, name);
        stack.set(DataComponents.LORE, new ItemLore(lore(r, rarity, color, s)));
    }

    private static List<Component> lore(Roll r, @Nullable WeaponRollSettings.Rarity rarity, ChatFormatting color, WeaponRollSettings s) {
        List<Component> out = new ArrayList<>();
        String rname = rarity == null ? r.rarity() : rarity.name();
        out.add(line((r.title().isEmpty() ? "" : "★ ") + rname + " weapon", color));
        if (r.damage() > 0) out.add(line("+" + pct(r.damage()) + " damage", ChatFormatting.GRAY));
        r.perks().forEach((id, v) -> out.add(line(switch (id) {
            case "speed" -> "+" + pct(v) + " attack speed";
            case "crit" -> pct(v) + " chance to crit for +" + pct(s.critMultiplier() - 1) + " damage";
            case "leech" -> "Heals you for " + pct(v) + " of damage dealt";
            case "reach" -> "+" + String.format(Locale.ROOT, "%.1f", v) + " blocks reach";
            default -> id + " " + v;
        }, ChatFormatting.GRAY)));
        if (!r.element().isEmpty()) {
            String c = pct(r.elementChance()) + " chance per hit to ";
            out.add(switch (r.element()) {
                case "fire" -> line("Fire: " + c + "set foes alight", ChatFormatting.GOLD);
                case "frost" -> line("Frost: " + c + "slow foes", ChatFormatting.AQUA);
                case "venom" -> line("Venom: " + c + "poison foes", ChatFormatting.DARK_GREEN);
                case "shock" -> line("Shock: " + c + "arc to " + s.shockTargets() + " nearby foes", ChatFormatting.YELLOW);
                default -> line(r.element(), ChatFormatting.GRAY);
            });
        }
        return out;
    }

    /**
     * True for a roll's number lines ("+12% damage", attack speed, crit, life steal, reach): tooltips and the Vault
     * show those as stats with a compare arrow instead (see {@link ItemStats}), so the lore line would be a repeat.
     */
    public static boolean isNumberLore(String text) {
        return text.matches("\\+\\d+% (damage|attack speed)") || text.contains("chance to crit") || text.startsWith("Heals you for ")
                || text.endsWith(" blocks reach");
    }

    private static Component line(String text, ChatFormatting color) {
        return Component.literal(text).setStyle(Style.EMPTY.withItalic(false).withColor(color));
    }

    public static String pct(double share) {
        return Math.round(share * 100) + "%";
    }

    private static ChatFormatting color(String name) {
        ChatFormatting f = ChatFormatting.getByName(name);
        return f == null || !f.isColor() ? ChatFormatting.WHITE : f;
    }

    // ------------------------------------------------------------ when weapons roll

    /** Any unrolled weapon a player carries rolls within half a second: crafted, bought, looted, starter kits, old ones. */
    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.tickCount % SCAN_TICKS != 0) return;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (isWeapon(stack) && !isRolled(stack)) rollIfNew(stack, new Random(p.getRandom().nextLong()), null);
        }
    }

    /** Boss drops roll at least the boss floor (Rare by default). */
    private static void onDrops(LivingDropsEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead.level().isClientSide() || !isBoss(dead)) return;
        String floor = Definitions.weaponRolls().bossFloor();
        for (ItemEntity drop : event.getDrops()) rollIfNew(drop.getItem(), new Random(dead.getRandom().nextLong()), floor);
    }

    public static boolean isBoss(LivingEntity e) {
        if (e.getType().is(Tags.EntityTypes.BOSSES)) return true;
        for (RareBosses.Boss b : RareBosses.BOSSES) if (b.type().get() == e.getType()) return true;
        return false;
    }

    // ------------------------------------------------------------ what rolls do

    /** Melee damage, attack speed and reach show up as the weapon's own numbers in the tooltip. */
    private static void onAttributes(ItemAttributeModifierEvent event) {
        Roll r = roll(event.getItemStack());
        if (r == null) return;
        double speed = r.perks().getOrDefault("speed", 0.0);
        for (ItemAttributeModifiers.Entry e : List.copyOf(event.getModifiers())) {
            AttributeModifier m = e.modifier();
            if (e.attribute().is(Attributes.ATTACK_DAMAGE) && m.id().equals(Item.BASE_ATTACK_DAMAGE_ID) && r.damage() > 0) {
                // the player's own 1 point counts toward the weapon's damage in the tooltip
                double amount = (m.amount() + 1) * (1 + r.damage()) - 1;
                event.replaceModifier(e.attribute(), new AttributeModifier(m.id(), amount, m.operation()), e.slot());
            } else if (e.attribute().is(Attributes.ATTACK_SPEED) && m.id().equals(Item.BASE_ATTACK_SPEED_ID) && speed > 0) {
                double amount = (m.amount() + 4) * (1 + speed) - 4;
                event.replaceModifier(e.attribute(), new AttributeModifier(m.id(), amount, m.operation()), e.slot());
            }
        }
        double reach = r.perks().getOrDefault("reach", 0.0);
        if (reach > 0) {
            event.addModifier(Attributes.ENTITY_INTERACTION_RANGE, new AttributeModifier(REACH_ID, reach, AttributeModifier.Operation.ADD_VALUE),
                    net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND);
        }
    }

    /** Arrow damage, crits, elements and life steal. Only weapon hits count: melee, arrows, thrown tridents and staff bolts. */
    private static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (arcing || victim.level().isClientSide()) return;
        DamageSource source = event.getSource();
        if (!(source.getEntity() instanceof ServerPlayer p) || !Abilities.isEnemy(victim, p)) return;
        ItemStack weapon;
        boolean projectile = false;
        if (source.getDirectEntity() instanceof AbstractArrow arrow) {
            weapon = arrow.getWeaponItem();
            projectile = true;
        } else if (source.getDirectEntity() == p && (!Abilities.isSkillHit() || GearBonuses.inBolt())) {
            weapon = p.getMainHandItem();
        } else return;
        Roll r = weapon == null ? null : roll(weapon);
        if (r == null) return;

        WeaponRollSettings s = Definitions.weaponRolls();
        float amount = event.getAmount();
        // melee damage is already in the weapon's attack number, and bolts are scaled when cast
        if (projectile) amount *= (float) (1 + r.damage());
        ServerLevel level = p.serverLevel();
        Vec3 at = victim.position().add(0, victim.getBbHeight() / 2, 0);
        if (p.getRandom().nextDouble() < r.perks().getOrDefault("crit", 0.0)) {
            amount *= (float) s.critMultiplier();
            Abilities.particles(level, ParticleTypes.CRIT, at, 12, 0.3, 0.3);
            level.playSound(null, victim.getX(), victim.getY(), victim.getZ(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 1f, 1.1f);
        }
        if (!r.element().isEmpty() && p.getRandom().nextDouble() < r.elementChance()) element(p, victim, r.element(), amount, s, at);
        event.setAmount(amount);
        double leech = r.perks().getOrDefault("leech", 0.0);
        if (leech > 0) p.heal((float) (amount * leech));
    }

    private static void element(ServerPlayer p, LivingEntity victim, String element, float amount, WeaponRollSettings s, Vec3 at) {
        ServerLevel level = p.serverLevel();
        switch (element) {
            case "fire" -> {
                com.dominiontrademarketing.kingdomcore.registry.ModEffects.burn(victim, BURN_SECONDS, p);
                Abilities.particles(level, ParticleTypes.FLAME, at, 10, 0.3, 0.02);
            }
            case "frost" -> {
                victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, FROST_TICKS, 1), p);
                Abilities.particles(level, ParticleTypes.SNOWFLAKE, at, 12, 0.4, 0.02);
            }
            case "venom" -> {
                victim.addEffect(new MobEffectInstance(MobEffects.POISON, VENOM_TICKS, 0), p);
                Abilities.particles(level, ParticleTypes.ITEM_SLIME, at, 10, 0.3, 0.05);
            }
            case "shock" -> {
                List<LivingEntity> near = new ArrayList<>(Abilities.enemiesNear(p, victim.position(), s.shockRadius()));
                near.remove(victim);
                near.sort(java.util.Comparator.comparingDouble(e -> e.distanceToSqr(victim)));
                arcing = true;
                try {
                    for (LivingEntity e : near.subList(0, Math.min(s.shockTargets(), near.size()))) {
                        Abilities.line(level, ParticleTypes.ELECTRIC_SPARK, at, e.position().add(0, e.getBbHeight() / 2, 0), 0.4);
                        e.hurt(p.damageSources().indirectMagic(p, p), (float) (amount * s.shockShare()));
                    }
                } finally {
                    arcing = false;
                }
                level.playSound(null, victim.getX(), victim.getY(), victim.getZ(), SoundEvents.TRIDENT_THUNDER, SoundSource.PLAYERS, 0.4f, 1.8f);
            }
            default -> {}
        }
    }

    // ------------------------------------------------------------ clan Blacksmith's free reforge

    private static final String REFORGE_KEY = "kingdom_core_reforge_at";
    /** Real time between a clan Blacksmith's free reforges per player. Draft: once a day. */
    static final long REFORGE_COOLDOWN_MS = 20L * 60 * 60 * 1000;

    /** How long until this player's next free reforge at their clan Blacksmith ("3h 20m"), or null if it's ready. */
    @Nullable
    public static String reforgeWait(ServerPlayer p) {
        long next = p.getPersistentData().getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG).getLong(REFORGE_KEY);
        long left = next - System.currentTimeMillis();
        if (left <= 0) return null;
        long mins = (left + 59_999) / 60_000;
        return mins >= 60 ? (mins / 60) + "h " + (mins % 60) + "m" : mins + "m";
    }

    /** Uses up today's free clan reforge ({@code used} false gives it back, for tests). The reforge itself is npc/Reforge. */
    public static void freeReforgeUsed(ServerPlayer p, boolean used) {
        CompoundTag persisted = p.getPersistentData().getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
        if (used) persisted.putLong(REFORGE_KEY, System.currentTimeMillis() + REFORGE_COOLDOWN_MS);
        else persisted.remove(REFORGE_KEY);
        p.getPersistentData().put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG, persisted);
    }

    // ------------------------------------------------------------ tooltip and admin

    /** Weapons in chests and shops haven't rolled yet; say so, Borderlands-style, instead of leaving it a mystery. */
    private static void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (isWeapon(stack) && !isRolled(stack)) {
            event.getToolTip().add(Math.min(1, event.getToolTip().size()),
                    Component.literal("Unrevealed: rolls its rarity and perks when you carry it").withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    /** /kingdom admin weapon roll [rarity]: re-rolls the held weapon, for testing and for making amends. */
    private static void onCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("kingdom").then(Commands.literal("admin").requires(s -> s.hasPermission(2))
                .then(Commands.literal("weapon").requires(s -> s.hasPermission(2)).then(Commands.literal("roll")
                        .executes(c -> reroll(c, null))
                        .then(Commands.argument("rarity", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(Definitions.weaponRolls().rarityOrder(), b))
                                .executes(c -> reroll(c, StringArgumentType.getString(c, "rarity"))))))));
    }

    private static int reroll(CommandContext<CommandSourceStack> c, @Nullable String rarity) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        ItemStack held = p.getMainHandItem();
        if (!isWeapon(held)) {
            c.getSource().sendFailure(Component.literal("Hold a weapon first."));
            return 0;
        }
        WeaponRollSettings s = Definitions.weaponRolls();
        if (rarity != null && s.rarity(rarity) == null) {
            c.getSource().sendFailure(Component.literal("Unknown rarity. Try: " + String.join(", ", s.rarityOrder())));
            return 0;
        }
        Roll r = s.roll(new Random(p.getRandom().nextLong()), rarity, isMelee(held.getItem()));
        if (rarity != null && !r.rarity().equals(rarity)) {
            // the floor can land higher; keep rolling until it lands exactly
            for (int i = 0; i < 200 && !r.rarity().equals(rarity); i++) r = s.roll(new Random(p.getRandom().nextLong()), rarity, isMelee(held.getItem()));
        }
        write(held, r);
        c.getSource().sendSuccess(() -> Component.literal("Re-rolled: ").append(held.getHoverName()), false);
        return 1;
    }
}
