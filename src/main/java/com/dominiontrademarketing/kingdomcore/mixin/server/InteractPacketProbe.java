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
import net.minecraft.world.entity.Entity;

/**
 * CI play test only: says what the server makes of a hit on the Hydra before any of its own checks run (which entity
 * the packet's id points at, and whether it is in reach). Main run 50436893118: a client swing on the Hydra's body
 * never reached the attack event, with nothing to say why. Does nothing outside the play test.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class InteractPacketProbe {
    @Shadow
    public ServerPlayer player;

    @Inject(method = "handleInteract", at = @At("HEAD"))
    private void kingdom_core$probe(ServerboundInteractPacket packet, CallbackInfo ci) {
        if (!com.dominiontrademarketing.kingdomcore.PlaytestServer.active() || !player.server.isSameThread()) return;
        Entity target = packet.getTarget(player.serverLevel());
        if (target == null) {
            player.sendSystemMessage(Component.literal("[test] interact packet: no entity with that id on the server"));
            return;
        }
        Entity owner = target instanceof net.neoforged.neoforge.entity.PartEntity<?> part ? part.getParent() : target;
        if (!com.dominiontrademarketing.kingdomcore.boss.BossParts.isHydra(owner)) return;
        player.sendSystemMessage(Component.literal(String.format(java.util.Locale.ROOT,
                "[test] interact packet: id %d = %s (Hydra id %d), in reach %s, %.1f blocks",
                target.getId(), target.getClass().getSimpleName(), owner.getId(),
                player.canInteractWithEntity(target.getBoundingBox(), 1.0),
                Math.sqrt(target.getBoundingBox().distanceToSqr(player.getEyePosition())))));
    }
}
