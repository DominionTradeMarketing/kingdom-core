package com.dominiontrademarketing.kingdomcore.mixin.server;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.entity.Entity;

/**
 * Lets qol/Pets look at which entities the server is sending to players, and start sending one it lost track of
 * (play test 2026-12-18: a friend's tamed dogs were invisible to everyone in town but still bit).
 */
@Mixin(ChunkMap.class)
public interface ChunkMapAccess {
    /** Entity id to its tracker (a ChunkMap.TrackedEntity, see {@link TrackedEntityAccess}). */
    @Accessor("entityMap")
    Int2ObjectMap<?> kingdom_core$entityMap();

    @Invoker("addEntity")
    void kingdom_core$addEntity(Entity entity);

    @Invoker("removeEntity")
    void kingdom_core$removeEntity(Entity entity);
}
