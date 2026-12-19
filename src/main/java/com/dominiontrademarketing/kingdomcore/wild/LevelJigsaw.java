package com.dominiontrademarketing.kingdomcore.wild;

import com.mojang.serialization.MapCodec;
import java.util.Optional;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;

/**
 * A wild site's jigsaw structure that only starts on fairly level ground. Plain jigsaw starts anywhere, and on Tectonic's
 * mountains a site came out half sunk into a cliff and half hanging off it (person 2026-12-19 at the Fallen Keep:
 * "awful generation", "hard to navigate"). The JSON is the same as minecraft:jigsaw's, only the type differs.
 */
public final class LevelJigsaw extends Structure {
    /** Most the generator's ground may rise and fall across the site's spot (old land uses 5 on real ground). */
    static final int MAX_SPREAD = 6;
    /** The sampled square around the start corner: sites are up to 23 blocks wide and may be turned any way. */
    static final int REACH = 16, STEP = 8;

    public static final MapCodec<LevelJigsaw> CODEC = JigsawStructure.CODEC.xmap(LevelJigsaw::new, l -> l.inner);

    /** Set while an admin command or self test places a site on purpose (WildSites.place): no ground check then. */
    static final ThreadLocal<Boolean> ANYWHERE = ThreadLocal.withInitial(() -> false);

    final JigsawStructure inner;

    LevelJigsaw(JigsawStructure inner) {
        super(new StructureSettings(inner.biomes(), inner.spawnOverrides(), inner.step(), inner.terrainAdaptation()));
        this.inner = inner;
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        if (!ANYWHERE.get()) {
            int x0 = context.chunkPos().getMinBlockX(), z0 = context.chunkPos().getMinBlockZ();
            int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
            for (int dx = -REACH; dx <= REACH; dx += STEP) {
                for (int dz = -REACH; dz <= REACH; dz += STEP) {
                    int y = context.chunkGenerator().getFirstOccupiedHeight(x0 + dx, z0 + dz, Heightmap.Types.WORLD_SURFACE_WG,
                            context.heightAccessor(), context.randomState());
                    lo = Math.min(lo, y);
                    hi = Math.max(hi, y);
                    if (hi - lo > MAX_SPREAD) return Optional.empty();
                }
            }
        }
        return inner.findValidGenerationPoint(context);
    }

    @Override
    public StructureType<?> type() {
        return WildBlocks.LEVEL_JIGSAW.get();
    }
}
