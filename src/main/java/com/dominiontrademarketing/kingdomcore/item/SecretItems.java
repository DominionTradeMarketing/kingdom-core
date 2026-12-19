package com.dominiontrademarketing.kingdomcore.item;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Secret items from the rare roaming bosses. Novelty, not overpowered (Draft): one fun trick each, iron-ish stats,
 * can't be crafted. Deep weapon/armor balance comes in the later gear pass.
 */
public final class SecretItems {
    private static final DeferredRegister<ArmorMaterial> MATERIALS = DeferredRegister.create(Registries.ARMOR_MATERIAL, KingdomCore.MODID);

    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> GELHEART = material("gelheart", 6, Items.SLIME_BALL);
    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> MOONHIDE = material("moonhide", 2, Items.LEATHER);
    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> VEILSTEP = material("veilstep", 6, Items.PHANTOM_MEMBRANE);


    /** Gelheart chestplate: one blocked hit every 30 seconds. */
    private static final int GEL_COOLDOWN_TICKS = 30 * 20;
    private static final Map<UUID, Long> gelReadyAt = new HashMap<>();
    private static final Map<UUID, Integer> maulHits = new HashMap<>();

    private SecretItems() {}

    private static DeferredHolder<ArmorMaterial, ArmorMaterial> material(String id, int chestDefense, net.minecraft.world.item.Item repair) {
        return MATERIALS.register(id, () -> {
            Map<ArmorItem.Type, Integer> defense = new EnumMap<>(ArmorItem.Type.class);
            defense.put(ArmorItem.Type.HELMET, 2);
            defense.put(ArmorItem.Type.CHESTPLATE, chestDefense);
            defense.put(ArmorItem.Type.LEGGINGS, 4);
            defense.put(ArmorItem.Type.BOOTS, 2);
            defense.put(ArmorItem.Type.BODY, 4);
            return new ArmorMaterial(defense, 15, SoundEvents.ARMOR_EQUIP_LEATHER, () -> Ingredient.of(repair),
                    List.of(new ArmorMaterial.Layer(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, id))), 0.0f, 0.0f);
        });
    }

    public static void register(IEventBus modBus) {
        MATERIALS.register(modBus);
    }

    public static net.minecraft.world.item.Item.Properties props() {
        return new net.minecraft.world.item.Item.Properties().rarity(Rarity.EPIC).fireResistant();
    }

    /** Grimtooth's maul: slow and heavy; every third hit sends a shockwave that knocks back the mobs around. */
    public static class TollbreakerMaul extends SwordItem {
        public TollbreakerMaul() {
            super(Tiers.IRON, props().durability(900).attributes(SwordItem.createAttributes(Tiers.IRON, 6, -3.2f)));
        }

        @Override
        public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            if (attacker.level() instanceof ServerLevel level) {
                int hits = maulHits.merge(attacker.getUUID(), 1, Integer::sum);
                if (hits >= 3) {
                    maulHits.put(attacker.getUUID(), 0);
                    level.playSound(null, target.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), attacker.getSoundSource(), 0.6f, 1.4f);
                    level.sendParticles(ParticleTypes.EXPLOSION, target.getX(), target.getY() + 0.5, target.getZ(), 1, 0, 0, 0, 0);
                    for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, target.getBoundingBox().inflate(4),
                            e -> e != attacker && !(e instanceof Player))) {
                        double dx = e.getX() - attacker.getX(), dz = e.getZ() - attacker.getZ();
                        e.knockback(1.2, -dx, -dz);
                    }
                }
            }
            return super.hurtEnemy(stack, target, attacker);
        }
    }

    /** The Crimson Countess's rapier: quick, and every hit heals you a little (more at night). */
    public static class CrimsonKiss extends SwordItem {
        public CrimsonKiss() {
            super(Tiers.IRON, props().durability(700).attributes(SwordItem.createAttributes(Tiers.IRON, 4, -2.2f)));
        }

        @Override
        public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            if (!attacker.level().isClientSide) attacker.heal(attacker.level().isNight() ? 2.0f : 1.0f);
            return super.hurtEnemy(stack, target, attacker);
        }
    }

    public static ArmorItem gelheart() {
        return new ArmorItem(GELHEART, ArmorItem.Type.CHESTPLATE, props().durability(ArmorItem.Type.CHESTPLATE.getDurability(20)));
    }

    public static ArmorItem moonhide() {
        return new ArmorItem(MOONHIDE, ArmorItem.Type.HELMET, props().durability(ArmorItem.Type.HELMET.getDurability(20)));
    }

    public static ArmorItem veilstep() {
        return new ArmorItem(VEILSTEP, ArmorItem.Type.BOOTS, props().durability(ArmorItem.Type.BOOTS.getDurability(20)));
    }

    /** Veilstep boots: the double-jump air dash itself runs on the client (client/VeilstepDash). */
    public static boolean isVeilstep(ItemStack stack) {
        return stack.getItem() instanceof ArmorItem a && a.getMaterial().value() == VEILSTEP.value();
    }

    /**
     * The Hollow Stag's antler bow: a normal bow, but every arrow brings two ghost arrows that curve toward the
     * nearest monster. Ghost arrows can't be picked up and fade after 3 seconds.
     */
    public static class Hollowhorn extends net.minecraft.world.item.BowItem {
        /** Ghost arrows per shot, and their base damage as a share of the real arrow's (the tooltip reads both). */
        public static final int GHOST_ARROWS = 2;
        public static final double GHOST_SHARE = 0.6;
        /** On the ghost arrows: their hits skip Minecraft's "hit again too soon" wait, so all three land on one target. */
        public static final String GHOST_TAG = "kingdom_core_ghost_arrow";

        public Hollowhorn() {
            super(props().durability(500));
        }

        @Override
        protected void shootProjectile(LivingEntity shooter, net.minecraft.world.entity.projectile.Projectile projectile, int index,
                float velocity, float inaccuracy, float angle, @javax.annotation.Nullable LivingEntity target) {
            super.shootProjectile(shooter, projectile, index, velocity, inaccuracy, angle, target);
            if (index != 0 || !(shooter.level() instanceof ServerLevel level)) return;
            double damage = projectile instanceof net.minecraft.world.entity.projectile.AbstractArrow a ? a.getBaseDamage() * GHOST_SHARE : 2.0 * GHOST_SHARE;
            for (int g = 0; g < GHOST_ARROWS; g++) {
                float spread = (g % 2 == 0 ? -12.0f : 12.0f) * (1 + g / 2);
                GhostArrow ghost = new GhostArrow(level, shooter);
                ghost.addTag(GHOST_TAG);
                ghost.setBaseDamage(damage);
                ghost.pickup = net.minecraft.world.entity.projectile.AbstractArrow.Pickup.DISALLOWED;
                ghost.shootFromRotation(shooter, shooter.getXRot(), shooter.getYRot() + angle + spread, 0.0f, velocity, 1.0f);
                level.addFreshEntity(ghost);
            }
        }
    }

    /** A pale arrow that bends toward the nearest monster in front of it. */
    static class GhostArrow extends net.minecraft.world.entity.projectile.Arrow {
        GhostArrow(net.minecraft.world.level.Level level, LivingEntity owner) {
            super(level, owner, new ItemStack(Items.ARROW), null);
        }

        @Override
        public void tick() {
            super.tick();
            if (!(level() instanceof ServerLevel level)) return;
            if (tickCount > 60) {
                discard();
                return;
            }
            net.minecraft.world.phys.Vec3 vel = getDeltaMovement();
            double speed = vel.length();
            if (speed < 0.3) return; // stuck or spent
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, getX(), getY(), getZ(), 1, 0, 0, 0, 0);
            LivingEntity aim = null;
            double best = 14 * 14;
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(14),
                    e -> e.isAlive() && e instanceof net.minecraft.world.entity.monster.Enemy && e != getOwner())) {
                net.minecraft.world.phys.Vec3 to = e.getBoundingBox().getCenter().subtract(position());
                if (to.dot(vel) <= 0) continue; // only what's ahead
                double d = to.lengthSqr();
                if (d < best) {
                    best = d;
                    aim = e;
                }
            }
            if (aim == null) return;
            net.minecraft.world.phys.Vec3 to = aim.getBoundingBox().getCenter().subtract(position()).normalize();
            setDeltaMovement(vel.normalize().scale(0.7).add(to.scale(0.3)).normalize().scale(speed));
        }
    }

    /** Cinderwing's scale shield: a normal shield, and fire can't touch you while you hold it up. */
    public static class WyrmscaleShield extends net.minecraft.world.item.ShieldItem {
        public WyrmscaleShield() {
            super(props().durability(600));
        }

        @Override
        public net.minecraft.network.chat.Component getName(ItemStack stack) {
            return net.minecraft.network.chat.Component.translatable(getDescriptionId(stack));
        }
    }

    private static boolean wearing(LivingEntity e, EquipmentSlot slot, Holder<ArmorMaterial> material) {
        return e.getItemBySlot(slot).getItem() instanceof ArmorItem a && a.getMaterial().value() == material.value();
    }

    /** Gelheart: no fall damage, and it soaks one hit every 30 seconds. */
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !wearing(player, EquipmentSlot.CHEST, GELHEART)) return;
        if (event.getSource().is(DamageTypes.FALL)) {
            event.setCanceled(true);
            return;
        }
        if (event.getSource().getEntity() == null) return; // only blocks hits from something
        long now = player.level().getGameTime();
        if (now < gelReadyAt.getOrDefault(player.getUUID(), 0L)) return;
        gelReadyAt.put(player.getUUID(), now + GEL_COOLDOWN_TICKS);
        event.setCanceled(true);
        player.level().playSound(null, player.blockPosition(), SoundEvents.SLIME_SQUISH, player.getSoundSource(), 1.0f, 0.8f);
        ((ServerLevel) player.level()).sendParticles(ParticleTypes.ITEM_SLIME, player.getX(), player.getY() + 1, player.getZ(), 16, 0.4, 0.5, 0.4, 0.05);
    }

    /**
     * Moonhide hood: night vision and a little speed at night. Wyrmscale shield: fire resistance while blocking,
     * and fireballs flying at you bounce back the way they came.
     */
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.level().isClientSide) return;
        if (player.tickCount % 10 == 0) {
            if (player.isBlocking() && player.getUseItem().getItem() instanceof WyrmscaleShield) {
                player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 30, 0, true, false, true));
            }
        }
        if (player.isBlocking() && player.getUseItem().getItem() instanceof WyrmscaleShield) reflectFire(player);
        if (player.tickCount % 40 != 0) return;
        if (!wearing(player, EquipmentSlot.HEAD, MOONHIDE) || !player.level().isNight()) return;
        player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 300, 0, true, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 60, 0, true, false, true));
    }

    private static void reflectFire(Player player) {
        ServerLevel level = (ServerLevel) player.level();
        for (net.minecraft.world.entity.projectile.Fireball ball : level.getEntitiesOfClass(net.minecraft.world.entity.projectile.Fireball.class,
                player.getBoundingBox().inflate(2.5), b -> b.getOwner() != player)) {
            net.minecraft.world.phys.Vec3 vel = ball.getDeltaMovement();
            if (vel.dot(player.position().subtract(ball.position())) <= 0) continue; // not coming at us
            ball.setDeltaMovement(vel.scale(-1));
            ball.setOwner(player);
            level.playSound(null, player.blockPosition(), SoundEvents.SHIELD_BLOCK, player.getSoundSource(), 1.0f, 0.7f);
            level.sendParticles(ParticleTypes.FLAME, ball.getX(), ball.getY(), ball.getZ(), 8, 0.2, 0.2, 0.2, 0.05);
        }
    }

    public static void forget(UUID player) {
        gelReadyAt.remove(player);
        maulHits.remove(player);
    }
}
