package com.dominiontrademarketing.kingdomcore.world;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.mojang.serialization.Codec;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** World generation registrations: the cave entrance feature and the "this chunk's ravines are filled" marker. */
public final class WorldGen {
    private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, KingdomCore.MODID);
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, KingdomCore.MODID);

    /** Placed by data/kingdom_core/worldgen/placed_feature/cave_entrance.json in every overworld biome. */
    public static final Supplier<Feature<NoneFeatureConfiguration>> CAVE_ENTRANCE = FEATURES.register("cave_entrance", CaveEntrances.EntranceFeature::new);

    /**
     * Saved on each overworld chunk: the {@link RavineFill#VERSION} that last checked it for ravines. 0 = never.
     * Chunks made after carvers were turned off get the current version as soon as they are made.
     */
    public static final Supplier<AttachmentType<Integer>> RAVINE_PASS = ATTACHMENTS.register("ravine_pass",
            () -> AttachmentType.builder(() -> 0).serialize(Codec.INT).build());

    /** Saved on each overworld chunk: the {@link OldLandOres#VERSION} that last gave it mining ores. 0 = never. */
    public static final Supplier<AttachmentType<Integer>> ORE_PASS = ATTACHMENTS.register("ore_pass",
            () -> AttachmentType.builder(() -> 0).serialize(Codec.INT).build());

    /** Saved on each overworld chunk: the {@link EntranceRestyle#VERSION} that last looked for old-style entrances in it. */
    public static final Supplier<AttachmentType<Integer>> STYLE_PASS = ATTACHMENTS.register("entrance_style_pass",
            () -> AttachmentType.builder(() -> 0).serialize(Codec.INT).build());

    /** Saved on each overworld chunk: how far {@link CaveLight} got with it (glow spots, then the entrance trail). */
    public static final Supplier<AttachmentType<Integer>> LIGHT_PASS = ATTACHMENTS.register("cave_light_pass",
            () -> AttachmentType.builder(() -> 0).serialize(Codec.INT).build());

    private WorldGen() {}

    public static void register(IEventBus modBus) {
        FEATURES.register(modBus);
        ATTACHMENTS.register(modBus);
    }
}
