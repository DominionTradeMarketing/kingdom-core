package com.dominiontrademarketing.kingdomcore.client;

import com.dominiontrademarketing.kingdomcore.item.SecretItems;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.phys.Vec3;

/**
 * Veilstep Boots (Ilvrae's secret item): tap jump twice quickly while in the air to dash a few blocks the way you
 * face. Player movement is decided on the client, so the dash happens here; one dash per jump, 2 s apart.
 */
final class VeilstepDash {
    private static final int TAP_WINDOW = 7;
    private static final int COOLDOWN = 40;

    private static boolean wasDown;
    private static int lastTap = -100;
    private static int readyAt;
    private static boolean usedThisJump;

    private VeilstepDash() {}

    static void tick(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null) return;
        boolean down = mc.options.keyJump.isDown();
        boolean pressed = down && !wasDown;
        wasDown = down;
        if (player.onGround()) usedThisJump = false;
        if (!pressed || mc.screen != null) return;
        int now = player.tickCount;
        boolean doubleTap = now - lastTap <= TAP_WINDOW;
        lastTap = now;
        if (!doubleTap || player.onGround() || usedThisJump || now < readyAt) return;
        if (player.getAbilities().flying || player.isPassenger() || player.isFallFlying()) return;
        if (!SecretItems.isVeilstep(player.getItemBySlot(EquipmentSlot.FEET))) return;
        Vec3 look = player.getLookAngle().multiply(1, 0, 1);
        if (look.lengthSqr() < 1.0E-4) return;
        look = look.normalize();
        player.setDeltaMovement(look.x * 1.3, 0.35, look.z * 1.3);
        player.resetFallDistance();
        usedThisJump = true;
        readyAt = now + COOLDOWN;
        lastTap = -100;
        player.playSound(SoundEvents.ILLUSIONER_MIRROR_MOVE, 0.8f, 1.6f);
        for (int i = 0; i < 12; i++) {
            player.level().addParticle(ParticleTypes.WITCH, player.getRandomX(0.6), player.getRandomY(), player.getRandomZ(0.6), 0, 0, 0);
        }
    }
}
