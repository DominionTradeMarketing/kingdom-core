package com.dominiontrademarketing.kingdomcore.anim;

import java.util.Map;
import java.util.WeakHashMap;

import com.dominiontrademarketing.kingdomcore.combat.RangedFeel;
import com.dominiontrademarketing.kingdomcore.gear.Gear;
import com.dominiontrademarketing.kingdomcore.skills.ArcherAmmo;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/** Weak keys keep animation clocks scoped to the current player instance and world. */
public final class ArcherPose implements IClientItemExtensions {
    private record Action(String name, int tick) {}
    private static final Map<AbstractClientPlayer, Boolean> ARCHERS = new WeakHashMap<>();
    private static final Map<AbstractClientPlayer, Action> ACTIONS = new WeakHashMap<>();

    static void register(RegisterClientExtensionsEvent event) {
        ArcherPose hand = new ArcherPose();
        for (var item : Gear.items()) {
            if (item instanceof BowItem && !event.isItemRegistered(item)) event.registerItem(hand, item);
        }
    }

    static boolean active(AbstractClientPlayer p) {
        return ARCHERS.containsKey(p) || ArcherAmmo.isArcher(p);
    }

    static boolean receive(AbstractClientPlayer p, String id) {
        if (id.equals("archer_on")) {
            ARCHERS.put(p, true);
            return true;
        }
        if (id.equals("archer_off")) {
            ARCHERS.remove(p);
            ACTIONS.remove(p);
            return true;
        }
        if (id.startsWith("archer_")) ACTIONS.put(p, new Action(id, p.tickCount));
        else ACTIONS.remove(p);
        return id.equals("archer_loose");
    }

    static float barrageAge(AbstractClientPlayer p, float partial) {
        Action a = ACTIONS.get(p);
        if (a == null || !a.name.equals("archer_barrage")) return -1;
        float t = p.tickCount - a.tick + partial;
        return t < 23 ? t : -1;
    }

    static float looseAge(AbstractClientPlayer p, float partial) {
        Action a = ACTIONS.get(p);
        return a != null && a.name.equals("archer_loose") ? p.tickCount - a.tick + partial : -1;
    }

    public static float pull(LivingEntity entity, ItemStack bow) {
        if (entity == null || entity.getUseItem() != bow) return 0;
        int elapsed = entity.getTicksUsingItem();
        return (entity instanceof AbstractClientPlayer p && active(p) ? RangedFeel.drawCharge(elapsed) : elapsed) / 20f;
    }

    @Override public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer p, HumanoidArm arm,
            ItemStack stack, float partial, float equip, float swing) {
        if (arm != p.getMainArm() || p.isSwimming() || p.isFallFlying() || stack != p.getMainHandItem()) return false;
        float side = arm == HumanoidArm.LEFT ? -1 : 1;
        if (p.isUsingItem()) {
            if (active(p) && p.getUseItem() == stack) {
                float pull = Math.min(1, pull(p, stack) + partial * .065f);
                pose.mulPose(Axis.ZP.rotationDegrees(side * 6 * (1 - pull)));
                pose.translate(0, -.032 * (1 - pull), -.025 * pull);
            }
            return false;
        }
        Action a = ACTIONS.get(p);
        if (a == null) return false;
        float t = p.tickCount - a.tick + partial;
        if (t < 0 || t >= 30) return false;
        float span = switch (a.name) {
            case "archer_roll" -> 14;
            case "archer_barrage" -> 28;
            case "archer_arrow_rain" -> 26;
            case "archer_explosive_arrow" -> 16;
            case "archer_loose" -> 9;
            default -> 12;
        };
        if (t >= span) return false;
        float f = t / span;
        float kick = Mth.sin(Math.min(1, t / 2) * Mth.HALF_PI) * (1 - f) * (1 - f);
        float arc = Mth.sin(f * Mth.PI);
        float turn = switch (a.name) {
            case "archer_roll" -> 31 * arc;
            case "archer_triple_shot" -> -24 * arc;
            case "archer_snare_arrow" -> 18 * arc;
            case "archer_arrow_rain" -> -13 * arc;
            case "archer_barrage" -> 7 * Mth.sin(t * Mth.HALF_PI) * arc;
            case "archer_explosive_arrow" -> -15 * kick;
            case "archer_piercing_shot" -> 3 * kick;
            default -> 6 * kick;
        };
        if (a.name.equals("archer_barrage")) kick = t < 18 ? .43f * Mth.sin(t * Mth.PI) : 1 - (float) Mth.smoothstep((t - 18) / 10);
        float lift = switch (a.name) {
            case "archer_arrow_rain" -> .26f * arc;
            case "archer_roll" -> -.24f * arc;
            case "archer_snare_arrow" -> -.11f * arc;
            case "archer_explosive_arrow" -> .13f * kick;
            default -> .04f * kick;
        };
        float raised = a.name.equals("archer_roll") ? 0 : (float) (Mth.smoothstep(Math.min(1,t*.67f))
                * (1 - Mth.smoothstep(Math.clamp((f-.46)/.54,0,1))));
        pose.translate(-side * (.07f * arc + .146f * raised), lift + .133f * raised, .09f * kick - .028f * raised);
        pose.mulPose(Axis.ZP.rotationDegrees(side * turn));
        pose.mulPose(Axis.XP.rotationDegrees(-44 * lift + 3 * Mth.sin(4 * t) * kick));
        return false; // retain vanilla equip, use and draw transforms
    }
}
