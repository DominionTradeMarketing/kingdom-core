package com.dominiontrademarketing.kingdomcore.anim;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.client.ClientState;
import com.dominiontrademarketing.kingdomcore.gear.Gear;
import com.dominiontrademarketing.kingdomcore.gear.GearDefinition;

import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.layered.AnimationContainer;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import dev.kosmx.playerAnim.core.util.Vec3f;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationFactory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;

/** Only linked from the optional Player Animator layer. */
final class MageMotion extends AnimationContainer<IAnimation> {
    private final AbstractClientPlayer player;
    private final boolean aim;
    private float weight, previous;
    private int age;
    private final int end;

    MageMotion(AbstractClientPlayer player, String name, IAnimation clip) {
        super(clip);
        this.player = player;
        this.end = clip instanceof KeyframeAnimationPlayer keys ? keys.getStopTick() : 20;
        this.aim = name.equals("mage_fireball") || name.equals("mage_chain_lightning") || name.equals("mage_staff_bolt");
        weight = previous = planted(player) ? 1 : 0;
    }

    static void register() {
        // Below the skill and attack layers. Staff rest yields to movement and item use.
        PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(
                ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "mage_ready"), 8, Ready::new);
    }

    private static boolean planted(AbstractClientPlayer p) {
        return p.onGround() && !p.isSprinting() && !p.isCrouching() && !p.isPassenger()
                && p.walkAnimation.speed() < .08f && p.getDeltaMovement().horizontalDistanceSqr() < .001;
    }

    private static boolean occupied(AbstractClientPlayer p) {
        return !p.isAlive() || p.isSwimming() || p.isFallFlying() || p.isSleeping() || p.isUsingItem()
                || p.isAutoSpinAttack() || p.isSpectator();
    }

    @Override public void tick() {
        super.tick();
        age++;
        previous = weight;
        weight = Mth.approach(weight, planted(player) ? 1 : 0, .34f);
    }

    @Override public Vec3f get3DTransform(String part, TransformType type, float delta, Vec3f base) {
        if (occupied(player)) return base;
        boolean left = player.getMainArm() == HumanoidArm.LEFT;
        String bone = left ? mirror(part) : part;
        Vec3f pose = super.get3DTransform(bone, type, delta, left ? reflect(base, type) : base);
        if (left) pose = reflect(pose, type);
        float stance = Mth.lerp(delta, previous, weight);
        if (part.equals("rightLeg") || part.equals("leftLeg") || part.equals("body") || part.equals("torso")) {
            // The root would also tilt the vanilla legs. Let the locomotion layer take both.
            return base.add(pose.subtract(base).scale(stance));
        }
        if (type == TransformType.ROTATION && aim) {
            float influence = Mth.clamp(Math.min((age + delta) / 3, (end - age - delta) / 6), 0, 1);
            float pitch = Mth.clamp(player.getViewXRot(delta), -55, 55) * Mth.DEG_TO_RAD * influence;
            if (part.equals("head")) return new Vec3f(pose.getX() + pitch * .72f, pose.getY(), pose.getZ());
            if (bone.endsWith("Arm")) {
                float reach = Mth.clamp((-pose.getX() - .4f) / 1.1f, 0, 1);
                return new Vec3f(pose.getX() + pitch * reach * .8f, pose.getY(), pose.getZ());
            }
        }
        return pose;
    }

    private static String mirror(String part) {
        return switch (part) {
            case "leftArm" -> "rightArm";
            case "rightArm" -> "leftArm";
            case "leftLeg" -> "rightLeg";
            case "rightLeg" -> "leftLeg";
            case "leftItem" -> "rightItem";
            case "rightItem" -> "leftItem";
            default -> part;
        };
    }

    private static Vec3f reflect(Vec3f v, TransformType type) {
        return switch (type) {
            case POSITION -> new Vec3f(-v.getX(), v.getY(), v.getZ());
            case ROTATION -> new Vec3f(v.getX(), -v.getY(), -v.getZ());
            default -> v;
        };
    }

    private static final class Ready implements IAnimation {
        private final AbstractClientPlayer player;
        private float weight, previous, guard, oldGuard;

        Ready(AbstractClientPlayer player) { this.player = player; }

        @Override public boolean isActive() { return weight > 0 || previous > 0; }
        private float breath;
        @Override public void setupAnim(float delta) {
            breath = Mth.sin((player.tickCount + delta + player.getId()) * .085f);
        }

        @Override public void tick() {
            previous = weight;
            oldGuard = guard;
            var weapon = Gear.weapon(player.getMainHandItem());
            boolean staff = weapon != null && weapon.type() == GearDefinition.WeaponType.STAFF;
            boolean mage = player != Minecraft.getInstance().player || "mage".equals(ClientState.family());
            boolean ready = mage && staff && planted(player) && !occupied(player) && !player.swinging;
            weight = Mth.approach(weight, ready ? 1 : 0, ready ? .12f : .35f);
            guard = Mth.approach(guard, player.getAbsorptionAmount() > 0 || player.hurtTime > 0 ? 1 : 0, .11f);
        }

        @Override public Vec3f get3DTransform(String part, TransformType type, float delta, Vec3f base) {
            if (type != TransformType.ROTATION || occupied(player)) return base;
            float w = Mth.lerp(delta, previous, weight);
            float brace = Mth.lerp(delta, oldGuard, guard);

            boolean left = player.getMainArm() == HumanoidArm.LEFT;
            float side = left ? -1 : 1;
            Vec3f offset = switch (left ? mirror(part) : part) {
                case "rightArm" -> new Vec3f(-.44f - .19f * brace + .036f * breath, .23f * side, .13f * side);
                case "rightItem" -> new Vec3f(.43f - .027f * breath, 0, 0);
                case "leftArm" -> new Vec3f(-.11f - .51f * brace - .028f * breath, 0, -.12f * side);
                default -> null;
            };
            return offset == null ? base : base.add(offset.scale(w));
        }
    }
}
