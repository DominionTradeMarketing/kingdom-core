package com.dominiontrademarketing.kingdomcore.mixin.server;

import java.util.Set;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;

/** The players a tracked entity is being sent to, and the check that starts or stops sending it to one. */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public interface TrackedEntityAccess {
    @Accessor("seenBy")
    Set<ServerPlayerConnection> kingdom_core$seenBy();

    @Invoker("updatePlayer")
    void kingdom_core$updatePlayer(ServerPlayer player);
}
