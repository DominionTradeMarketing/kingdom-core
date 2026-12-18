package com.dominiontrademarketing.kingdomcore.mining;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.skills.Abilities;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The Gemforged set (mining part 3): Deepsteel armor and pickaxe set with polished gems, made for miners but with a
 * combat trick so it's never dead weight in a fight (person, 2026-12-17). Any class can wear it. Numbers Draft.
 * <ul>
 * <li>Each piece: +5% mining speed. Tier 5 armor on the gear ladder (3/7/6/3 = 19, toughness 1.5 in all; kingdom_settings/gear_tiers.json).</li>
 * <li>Full set, mining: geodes twice as often, Ore Sense reaches 4 blocks further.</li>
 * <li>Full set, Crystal Charge: every ore you mine stores a charge (up to 20). Your next melee hit spends up to 5,
 * +1.5 damage each, and crystal shards hit enemies around the target for half.</li>
 * <li>Full set, Crystal Shell: dropping below 30% health turns every stored charge into a point of absorption
 * for 30 seconds (once a minute).</li>
 * </ul>
 */
public final class Gemforged {
    private Gemforged() {}

    private static final DeferredRegister<ArmorMaterial> MATERIALS = DeferredRegister.create(Registries.ARMOR_MATERIAL, KingdomCore.MODID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(KingdomCore.MODID);

    public static final int MAX_CHARGES = 20;
    static final int SPEND = 5;
    static final float DAMAGE_PER_CHARGE = 1.5f;
    static final double SHARD_RADIUS = 3.0;
    static final float SHELL_BELOW = 0.3f;
    static final int SHELL_COOLDOWN_TICKS = 60 * 20;
    /** How long Crystal Shell's absorption lasts. */
    static final int SHELL_SECONDS = 30;
    static final double MINING_SPEED_PER_PIECE = 0.05;
    public static final int SENSE_BONUS = 4;

    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> MATERIAL = MATERIALS.register("gemforged", () -> {
        Map<ArmorItem.Type, Integer> defense = new EnumMap<>(ArmorItem.Type.class);
        defense.put(ArmorItem.Type.HELMET, 3);
        defense.put(ArmorItem.Type.CHESTPLATE, 7);
        defense.put(ArmorItem.Type.LEGGINGS, 6);
        defense.put(ArmorItem.Type.BOOTS, 3);
        defense.put(ArmorItem.Type.BODY, 7);
        return new ArmorMaterial(defense, 12, SoundEvents.ARMOR_EQUIP_IRON, () -> Ingredient.of(MiningContent.DEEPSTEEL_INGOT.get()),
                List.of(new ArmorMaterial.Layer(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "gemforged"))), 0.375f, 0f);
    });

    public static final DeferredItem<ArmorItem> HELMET = armor("helmet", ArmorItem.Type.HELMET);
    public static final DeferredItem<ArmorItem> CHESTPLATE = armor("chestplate", ArmorItem.Type.CHESTPLATE);
    public static final DeferredItem<ArmorItem> LEGGINGS = armor("leggings", ArmorItem.Type.LEGGINGS);
    public static final DeferredItem<ArmorItem> BOOTS = armor("boots", ArmorItem.Type.BOOTS);

    /** Diamond-level pickaxe, a bit faster than netherite. */
    static final Tier TIER = new Tier() {
        @Override public int getUses() { return 2000; }
        @Override public float getSpeed() { return 10f; }
        @Override public float getAttackDamageBonus() { return 3f; }
        @Override public TagKey<Block> getIncorrectBlocksForDrops() { return BlockTags.INCORRECT_FOR_DIAMOND_TOOL; }
        @Override public int getEnchantmentValue() { return 12; }
        @Override public Ingredient getRepairIngredient() { return Ingredient.of(MiningContent.DEEPSTEEL_INGOT.get()); }
    };

    public static final DeferredItem<PickaxeItem> PICKAXE = ITEMS.register("gemforged_pickaxe", () -> new PickaxeItem(TIER,
            new Item.Properties().rarity(Rarity.RARE).attributes(PickaxeItem.createAttributes(TIER, 1.0f, -2.8f))));

    private static DeferredItem<ArmorItem> armor(String slot, ArmorItem.Type type) {
        return ITEMS.register("gemforged_" + slot, () -> new ArmorItem(MATERIAL, type,
                new Item.Properties().rarity(Rarity.RARE).durability(type.getDurability(30))));
    }

    /** Set while shards hit, so a shard hit doesn't spend charges again. */
    private static boolean shards = false;
    /** Stored Crystal Charges and when each player's Crystal Shell is ready (game time). */
    private static final Map<UUID, Integer> CHARGES = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> SHELL_READY = new ConcurrentHashMap<>();

    public static void registerContent(IEventBus modBus) {
        MATERIALS.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(Gemforged::onCreativeTabs);
    }

    public static void registerEvents(IEventBus bus) {
        bus.addListener(Gemforged::onAttributes);
        bus.addListener(EventPriority.LOW, Gemforged::onIncomingDamage);
        bus.addListener(EventPriority.LOWEST, Gemforged::onDamaged);
        bus.addListener(Gemforged::onTooltip);
    }

    private static void onCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.COMBAT) {
            event.accept(HELMET.get());
            event.accept(CHESTPLATE.get());
            event.accept(LEGGINGS.get());
            event.accept(BOOTS.get());
        }
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) event.accept(PICKAXE.get());
    }

    // ------------------------------------------------------------ the set

    public static boolean isPiece(ItemStack stack) {
        return stack.is(HELMET.get()) || stack.is(CHESTPLATE.get()) || stack.is(LEGGINGS.get()) || stack.is(BOOTS.get());
    }

    /** All four pieces worn. */
    public static boolean fullSet(LivingEntity e) {
        return e.getItemBySlot(EquipmentSlot.HEAD).is(HELMET.get()) && e.getItemBySlot(EquipmentSlot.CHEST).is(CHESTPLATE.get())
                && e.getItemBySlot(EquipmentSlot.LEGS).is(LEGGINGS.get()) && e.getItemBySlot(EquipmentSlot.FEET).is(BOOTS.get());
    }

    public static int charges(ServerPlayer p) {
        return CHARGES.getOrDefault(p.getUUID(), 0);
    }

    /** An ore was mined (MiningPerks.countOre): full-set wearers store charges. */
    static void onOre(ServerPlayer p, int n) {
        if (!fullSet(p)) return;
        int now = Math.min(MAX_CHARGES, charges(p) + n);
        CHARGES.put(p.getUUID(), now);
        p.displayClientMessage(Component.literal("Crystal Charge " + now + "/" + MAX_CHARGES).withStyle(ChatFormatting.AQUA), true);
    }

    public static void forget(UUID id) {
        CHARGES.remove(id);
        SHELL_READY.remove(id);
    }

    public static void reset() {
        CHARGES.clear();
        SHELL_READY.clear();
    }

    private static void onAttributes(ItemAttributeModifierEvent event) {
        ItemStack stack = event.getItemStack();
        if (!isPiece(stack)) return;
        EquipmentSlot slot = ((ArmorItem) stack.getItem()).getEquipmentSlot();
        event.addModifier(Attributes.BLOCK_BREAK_SPEED, new AttributeModifier(
                ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "gemforged_mining_" + slot.getName()), MINING_SPEED_PER_PIECE,
                AttributeModifier.Operation.ADD_MULTIPLIED_BASE), EquipmentSlotGroup.bySlot(slot));
    }

    /** Crystal Charge: the next melee hit spends charges for extra damage and shards. */
    private static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (shards || victim.level().isClientSide() || !(event.getSource().getEntity() instanceof ServerPlayer p)) return;
        if (event.getSource().getDirectEntity() != p || Abilities.isSkillHit() || !Abilities.isEnemy(victim, p) || !fullSet(p)) return;
        int have = charges(p);
        if (have <= 0) return;
        int spend = Math.min(SPEND, have);
        CHARGES.put(p.getUUID(), have - spend);
        float bonus = spend * DAMAGE_PER_CHARGE;
        event.setAmount(event.getAmount() + bonus);
        ServerLevel level = p.serverLevel();
        Vec3 at = victim.position().add(0, victim.getBbHeight() / 2, 0);
        Abilities.particles(level, ParticleTypes.END_ROD, at, 10 + spend * 3, 0.4, 0.08);
        level.playSound(null, victim.getX(), victim.getY(), victim.getZ(), SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.PLAYERS, 1f, 1.2f);
        shards = true;
        try {
            for (LivingEntity near : level.getEntitiesOfClass(LivingEntity.class, victim.getBoundingBox().inflate(SHARD_RADIUS),
                    e -> e != victim && e != p && e.isAlive() && Abilities.isEnemy(e, p))) {
                near.hurt(level.damageSources().magic(), bonus / 2);
            }
        } finally {
            shards = false;
        }
    }

    /** Crystal Shell: low health turns stored charges into absorption. */
    private static void onDamaged(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.isDeadOrDying() || !fullSet(p)) return;
        shell(p);
    }

    /** Fires Crystal Shell if the player is low, has charges and it's ready. Returns the absorption given. */
    static int shell(ServerPlayer p) {
        if (p.getHealth() >= p.getMaxHealth() * SHELL_BELOW) return 0;
        int have = charges(p);
        long now = p.serverLevel().getGameTime();
        if (have <= 0 || now < SHELL_READY.getOrDefault(p.getUUID(), 0L)) return 0;
        CHARGES.put(p.getUUID(), 0);
        SHELL_READY.put(p.getUUID(), now + SHELL_COOLDOWN_TICKS);
        // Absorption is capped by the max_absorption attribute (0 for players), so the shell rides on the Absorption
        // effect (4 per level, lasts SHELL_SECONDS) and is then trimmed to exactly one point per charge.
        float before = p.getAbsorptionAmount();
        p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.ABSORPTION,
                SHELL_SECONDS * 20, Math.max(0, (have + 3) / 4 - 1), false, true, true));
        p.setAbsorptionAmount(Math.max(before, have));
        p.level().playSound(null, p.blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1f, 0.8f);
        Abilities.particles(p.serverLevel(), ParticleTypes.END_ROD, p.position().add(0, 1, 0), 24, 0.6, 0.05);
        p.displayClientMessage(Component.literal("Crystal Shell! +" + have + " absorption").withStyle(ChatFormatting.AQUA), true);
        return have;
    }

    private static void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (!isPiece(stack) && !stack.is(PICKAXE.get())) return;
        List<Component> tip = event.getToolTip();
        tip.add(Component.literal("Gemforged set (all 4 pieces):").withStyle(ChatFormatting.AQUA));
        tip.add(Component.literal(" Geodes twice as often, Ore Sense +" + SENSE_BONUS + " blocks").withStyle(ChatFormatting.GRAY));
        tip.add(Component.literal(" Crystal Charge: ores store charges; your next hit spends " + SPEND + " for +"
                + DAMAGE_PER_CHARGE + " damage each, with shards").withStyle(ChatFormatting.GRAY));
        tip.add(Component.literal(" Crystal Shell: below 30% health, charges become absorption").withStyle(ChatFormatting.GRAY));
    }
}
