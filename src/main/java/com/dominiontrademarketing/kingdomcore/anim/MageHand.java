package com.dominiontrademarketing.kingdomcore.anim;

import com.dominiontrademarketing.kingdomcore.gear.Gear;
import com.dominiontrademarketing.kingdomcore.gear.GearDefinition;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/** Small staff-only motions in camera space. Vanilla still owns equipping, use and offhand. */
final class MageHand implements IClientItemExtensions {
    private static final MageHand INSTANCE = new MageHand();
    private int ownerId;
    private int started, duration;
    private String clip = "";

    static void register(RegisterClientExtensionsEvent event) {
        for (var item : Gear.items()) {
            var weapon = Gear.weapon(item.getDefaultInstance());
            if (weapon != null && weapon.type() == GearDefinition.WeaponType.STAFF && !event.isItemRegistered(item)) {
                event.registerItem(INSTANCE, item);
            }
        }
    }

    static void play(LocalPlayer player, String animation) {
        INSTANCE.ownerId = player.getId();
        INSTANCE.started = player.tickCount;
        INSTANCE.clip = animation;
        INSTANCE.duration = switch (animation) {
            case "mage_staff_bolt" -> 10;
            case "mage_fireball" -> 16;
            case "mage_frost_nova" -> 19;
            case "mage_blink" -> 12;
            case "mage_chain_lightning" -> 17;
            case "mage_meteor" -> 41;
            case "mage_arcane_barrier" -> 22;
            case "mage_blizzard" -> 31;
            default -> 0;
        };
    }

    private static float smooth(float t, float a, float b) {
        float u = Mth.clamp((t - a) / (b - a), 0, 1);
        return u * u * (3 - 2 * u);
    }

    @Override
    public boolean applyForgeHandTransform(PoseStack stack, LocalPlayer p, HumanoidArm arm,
            ItemStack item, float partial, float equip, float swing) {
        if (p.getId() != ownerId || arm != p.getMainArm() || p.isUsingItem() || p.isSwimming() || p.isFallFlying()) return false;
        float t = p.tickCount - started + partial;
        if (t < 0 || t >= duration) return false;
        float side = arm == HumanoidArm.RIGHT ? 1 : -1;
        float peak = switch (clip) {
            case "mage_meteor" -> 30;
            case "mage_blizzard" -> 22;
            case "mage_arcane_barrier" -> 9;
            case "mage_frost_nova" -> 8;
            case "mage_staff_bolt", "mage_blink" -> 4;
            default -> 5;
        };
        float wind = smooth(t, 0, peak * .66f) * (1 - smooth(t, peak * .8f, peak));
        float snap = smooth(t, peak * .8f, peak) * (1 - smooth(t, peak, duration));
        float turn = switch (clip) {
            case "mage_blizzard" -> Mth.sin(t * .31f) * 18 * wind;
            case "mage_arcane_barrier" -> -16 * wind + 14 * snap;
            case "mage_chain_lightning" -> 11 * wind + 6 * Mth.sin(t * 1.44f) * snap;
            case "mage_frost_nova" -> 12 * wind - 9 * snap;
            case "mage_blink" -> -11 * snap;
            default -> 7 * wind - 4 * snap;
        };
        float lift = clip.equals("mage_meteor") ? .21f : .079f;
        stack.translate(-side * (.09f * wind + .05f * snap), lift * wind + .044f * snap, .08f * wind - .19f * snap);
        stack.mulPose(Axis.ZP.rotationDegrees(turn * side));
        stack.mulPose(Axis.XP.rotationDegrees(7 * wind - 7 * snap));
        return false;
    }
}
