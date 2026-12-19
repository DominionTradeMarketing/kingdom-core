package com.dominiontrademarketing.kingdomcore.mixin.client;

import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.dominiontrademarketing.kingdomcore.client.CameraFeel;
import com.dominiontrademarketing.kingdomcore.client.ShoulderCam;

import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;

/**
 * The over-the-shoulder third-person view ({@link ShoulderCam}): after vanilla has placed the camera (eyes, then 4
 * blocks straight back in F5), move it to the shoulder spot, with its own wall check.
 */
@Mixin(Camera.class)
public abstract class CameraShoulderMixin {
    @Shadow
    protected abstract void setPosition(Vec3 pos);

    @Shadow
    public abstract Vector3f getLookVector();

    @Shadow
    public abstract Vector3f getUpVector();

    @Shadow
    public abstract Vector3f getLeftVector();

    @Inject(method = "setup", at = @At("TAIL"))
    private void kingdom_core$shoulder(BlockGetter level, Entity entity, boolean detached, boolean mirrored, float partialTick, CallbackInfo ci) {
        Vec3 at = ShoulderCam.place(level, entity, detached, mirrored, partialTick, getLookVector(), getUpVector(), getLeftVector());
        if (at != null) setPosition(at);
        CameraFeel.frame(entity, partialTick);
    }
}
