package com.dominiontrademarketing.kingdomcore.mixin.server;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Sword hits on the Hydra (#258). Play test run on PR 262: the client swung at the body part standing on it
 * (0.0 blocks), but the server put that part 5 blocks from the player's eyes and threw the hit away as out of reach,
 * before any attack event. The Hydra's parts are placed from its body turn, which the client and the server work out
 * on their own (HydraFight now keeps both on the same turn). As a safety net, a hit aimed at one of the Hydra's parts
 * that misses vanilla's reach by no more than {@link #SLACK} blocks (more while it moves) still lands, the same way vanilla lands it.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class HydraInteractReach {
    /** How far past vanilla's reach a hit on a Hydra part may land (its body part is 6 blocks wide). */
    private static final double SLACK = 4.0;
    /** Extra slack while it moves: how many ticks behind the client may show it, and the most that may add. */
    private static final double LAG_TICKS = 8, LAG_CAP = 8;

    @Shadow
    public ServerPlayer player;

    @Inject(method = "handleInteract", at = @At("HEAD"), cancellable = true)
    private void kingdom_core$hydraReach(ServerboundInteractPacket packet, CallbackInfo ci) {
        if (!player.server.isSameThread()) return; // vanilla hands the packet to the server thread first
        Entity target = packet.getTarget(player.serverLevel());
        if (target == null) return;
        Entity owner = com.dominiontrademarketing.kingdomcore.boss.BossParts.owner(target);
        if (!com.dominiontrademarketing.kingdomcore.boss.BossParts.isHydra(owner)) return;
        boolean[] attack = {false};
        packet.dispatch(new ServerboundInteractPacket.Handler() {
            @Override
            public void onInteraction(InteractionHand hand) {}

            @Override
            public void onInteraction(InteractionHand hand, Vec3 at) {}

            @Override
            public void onAttack() {
                attack[0] = true;
            }
        });
        boolean inReach = player.canInteractWithEntity(target.getBoundingBox(), 1.0);
        double gap = Math.sqrt(target.getBoundingBox().distanceToSqr(player.getEyePosition()));
        if (com.dominiontrademarketing.kingdomcore.PlaytestServer.active()) {
            player.sendSystemMessage(Component.literal(String.format(java.util.Locale.ROOT,
                    "[test] interact packet: id %d = %s (Hydra id %d), attack %s, in reach %s, %.1f blocks, part at %.1f %.1f, body turn %.0f, turn %.0f",
                    target.getId(), target.getClass().getSimpleName(), owner.getId(), attack[0], inReach, gap,
                    target.getX(), target.getZ(),
                    owner instanceof net.minecraft.world.entity.LivingEntity l ? l.yBodyRot : 0f, owner.getYRot())));
        }
        if (!attack[0] || inReach || player.isSpectator() || target == player) return;
        // The client shows a moving Hydra a few ticks late (play test on 2bc9a53: charging at 1 block a tick, the
        // client's body part was 11 blocks from the server's), so the slack grows with its speed.
        double lag = Math.min(LAG_CAP, owner.getDeltaMovement().horizontalDistance() * LAG_TICKS);
        if (gap > player.entityInteractionRange() + 1.0 + SLACK + lag) return;
        if (!player.serverLevel().getWorldBorder().isWithinBounds(target.blockPosition())) return;
        ci.cancel();
        player.resetLastActionTime();
        player.attack(target);
    }
}
