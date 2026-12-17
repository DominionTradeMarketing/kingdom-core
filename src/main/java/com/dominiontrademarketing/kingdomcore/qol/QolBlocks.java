package com.dominiontrademarketing.kingdomcore.qol;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Blocks for the quality-of-life features. */
public final class QolBlocks {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(KingdomCore.MODID);

    /** A death grave: can't be broken, pushed or blown up; only its owner opens it. */
    public static final DeferredBlock<GraveBlock> GRAVE = BLOCKS.register("grave", () -> new GraveBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.STONE).strength(-1.0F, 3_600_000.0F).noLootTable().noOcclusion().lightLevel(s -> 4)
            .sound(SoundType.STONE).pushReaction(PushReaction.BLOCK)));

    private QolBlocks() {}

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
    }
}
