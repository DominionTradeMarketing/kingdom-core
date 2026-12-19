package com.dominiontrademarketing.kingdomcore.gear;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.combat.RangedFeel;
import com.dominiontrademarketing.kingdomcore.skills.Abilities;

import net.minecraft.ChatFormatting;
import com.dominiontrademarketing.kingdomcore.anim.MageEffect;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;
import net.neoforged.neoforge.common.SimpleTier;

/** The weapon items. Their numbers come from the set's data file. */
final class GearWeapons {
    /** Staff bolt range in blocks, and ticks between bolts. Draft. */
    static final double BOLT_RANGE = 20;
    static final int BOLT_COOLDOWN = 12;
    /**
     * Bolts come every 0.6 s instead of 0.8 s for a smoother hold-to-cast; each does 75% of the staff's bolt number so
     * damage over time stays the same (person 2026-12-19: "satisfying and smooth"). Draft.
     */
    static final float BOLT_SHARE = 0.75f;
    /** Arcane Burst (every {@link RangedFeel#BURST_EVERY}th bolt hit): radius, and extra damage as a share of the bolt. Draft. */
    static final double BURST_RADIUS = 2.5;
    static final float BURST_SHARE = 1.0f;

    private GearWeapons() {}

    private static Item.Properties properties(GearDefinition def) {
        GearDefinition.Weapon w = def.weapon();
        Item.Properties p = new Item.Properties().durability(w.durability());
        if (w.type() == GearDefinition.WeaponType.BOW) return p;
        // Players start with 1 attack damage and 4 attack speed, so store the difference.
        return p.attributes(ItemAttributeModifiers.builder()
                .add(Attributes.ATTACK_DAMAGE, new AttributeModifier(Item.BASE_ATTACK_DAMAGE_ID, w.damage() - 1,
                        AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
                .add(Attributes.ATTACK_SPEED, new AttributeModifier(Item.BASE_ATTACK_SPEED_ID, w.speed() - 4,
                        AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
                .build());
    }

    /** Longsword, dagger and hammer. Only the longsword sweeps. */
    static final class Melee extends SwordItem {
        private final boolean sweeps;

        Melee(GearDefinition def) {
            super(new SimpleTier(BlockTags.INCORRECT_FOR_IRON_TOOL, def.weapon().durability(), 6f, 0f,
                    def.armor().enchantability(), () -> Gear.repair(def)), properties(def));
            this.sweeps = def.weapon().type() == GearDefinition.WeaponType.LONGSWORD;
        }

        @Override
        public boolean canPerformAction(ItemStack stack, ItemAbility ability) {
            return (sweeps || ability != ItemAbilities.SWORD_SWEEP) && super.canPerformAction(stack, ability);
        }
    }

    /** A bow. Its extra arrow damage is added in {@link GearBonuses}. */
    static final class Bow extends BowItem {
        private final GearDefinition def;

        Bow(GearDefinition def) {
            super(properties(def));
            this.def = def;
        }

        @Override
        public boolean isValidRepairItem(ItemStack stack, ItemStack repair) {
            return Gear.repair(def).test(repair);
        }

        @Override
        public int getEnchantmentValue() {
            return def.armor().enchantability();
        }
    }

    /** Right-click fires a short bolt. Only the set's class can use it. */
    static final class Staff extends Item {
        private final GearDefinition def;

        Staff(GearDefinition def) {
            super(properties(def));
            this.def = def;
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (player instanceof ServerPlayer p) {
                if (!GearBonuses.isClass(p, def)) {
                    p.displayClientMessage(Component.literal("Only a " + GearBonuses.className(def) + " can cast with this")
                            .withStyle(ChatFormatting.GRAY), true);
                    return InteractionResultHolder.fail(stack);
                }
                bolt(p, stack);
                com.dominiontrademarketing.kingdomcore.anim.SkillAnims.play(p, "mage", "staff_bolt");
            }
            player.getCooldowns().addCooldown(this, BOLT_COOLDOWN);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
        }

        private void bolt(ServerPlayer p, ItemStack staff) {
            LivingEntity target = Abilities.assistTarget(p, BOLT_RANGE);
            Vec3 from = p.getEyePosition().subtract(0, 0.2, 0);
            Vec3 to = target != null ? target.position().add(0, target.getBbHeight() / 2, 0) : Abilities.lookPoint(p, BOLT_RANGE);
            ServerLevel level = p.serverLevel();
            MageEffect.send(level, MageEffect.Kind.BOLT, from, to);

            level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1f, 1.4f);
            if (target == null) return;
            float damage = def.weapon().boltDamage() * BOLT_SHARE * WeaponRolls.damageMultiplier(staff);
            boolean burst = RangedFeel.arcaneCharge(p);
            GearBonuses.boltHit(p, target, burst ? damage * (1 + BURST_SHARE) : damage);
            level.sendParticles(ParticleTypes.WITCH, to.x, to.y, to.z, 6, 0.2, 0.2, 0.2, 0.02);
            RangedFeel.hitConfirm(p, burst);
            if (burst) arcaneBurst(p, target, to, damage * BURST_SHARE);
        }

        /** Every 4th bolt hit: a burst that also hits every enemy around the target. */
        static void arcaneBurst(ServerPlayer p, LivingEntity target, Vec3 at, float damage) {
            ServerLevel level = p.serverLevel();
            for (LivingEntity e : Abilities.enemiesNear(p, at, BURST_RADIUS)) {
                if (e != target) GearBonuses.boltHit(p, e, damage);
            }
            MageEffect.send(level, MageEffect.Kind.BURST, at);
            Abilities.ring(level, ParticleTypes.WITCH, at, BURST_RADIUS, 24);
            level.sendParticles(ParticleTypes.ENCHANT, at.x, at.y, at.z, 30, 0.6, 0.6, 0.6, 0.6);
            level.playSound(null, at.x, at.y, at.z, SoundEvents.EVOKER_CAST_SPELL, SoundSource.PLAYERS, 1f, 1.4f);
        }

        @Override
        public boolean isValidRepairItem(ItemStack stack, ItemStack repair) {
            return Gear.repair(def).test(repair);
        }

        @Override
        public int getEnchantmentValue() {
            return def.armor().enchantability();
        }
    }

    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, path);
    }
}
