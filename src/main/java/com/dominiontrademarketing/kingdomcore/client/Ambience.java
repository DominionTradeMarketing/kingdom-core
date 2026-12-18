package com.dominiontrademarketing.kingdomcore.client;

import com.dominiontrademarketing.kingdomcore.registry.ModParticles;

import net.minecraft.world.phys.Vec3;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;

/**
 * Ambient life you can see, all on the client around the player (person 2026-12-18: "the world feels so empty and
 * dead"). References: Skyrim's and Breath of the Wild's fireflies, drifting pollen and falling leaves; the Falling
 * Leaves and Particle Rain mods for Minecraft.
 * <ul>
 * <li>Fireflies: dusk and night in forests, plains, meadows, swamps, jungles and by rivers. Soft green-gold glow that
 * blinks, drifting a block or two above the grass.</li>
 * <li>Falling leaves: under any leaf canopy, tinted like the leaves they fall from, swaying and turning in the wind,
 * resting on the ground a moment before they fade.</li>
 * <li>Pollen by day in grass lands; dust blowing across deserts and badlands; glints of snow in snowy lands.</li>
 * <li>Mist low over swamps at night and in the early morning.</li>
 * <li>Small flocks of birds gliding high over forests and plains by day.</li>
 * </ul>
 * Follows the Particles video setting (half on Decreased, none on Minimal) and never keeps more than {@link #CAP} at a
 * time. Only the overworld, only out in the open (not underground). A shared wind drifts everything the same way.
 */
public final class Ambience {
    /** Most ambient particles alive at once (All particles setting). */
    static final int CAP = 70;
    /** Spawn tries per tick (All particles setting), each at a random spot within RANGE blocks. */
    static final int TRIES = 8, RANGE = 20;

    static int alive;
    /**
     * The ambient particles made and not yet gone. Counted by looking, not by remove() calls alone: the particle engine
     * can drop a particle without calling remove() (its per-type queue overflowing, a clear), and a leaked count
     * stopped all ambience for the rest of a session (agent play test 2026-12-18).
     */
    static final java.util.List<AmbientParticle> LIVE = new java.util.ArrayList<>();
    /** Particles made since the game started, by kind (the agent play test reads them). */
    public static int fireflies, leaves, motes, mists, birds;
    private static ClientLevel lastLevel;
    /** Why the last tick made nothing, and what it saw: for the agent play test's failure message. */
    private static String why = "not run yet";
    private static int tooSteep, tried;

    public static String debug() {
        return why + " (alive " + alive + ", tries " + tried + ", skipped for height " + tooSteep + ")";
    }
    /** Wind: direction (radians) and strength (blocks per tick), wandering slowly. */
    static float windAngle = 0.6f, windStrength = 0.02f;

    static SpriteSet fireflySprites, leafSprites, moteSprites, mistSprites, birdSprites;

    private Ambience() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(Ambience::onProviders);
        NeoForge.EVENT_BUS.addListener(Ambience::onTick);
    }

    private static void onProviders(RegisterParticleProvidersEvent event) {
        // the pictures are what matters; Ambience adds the particles itself
        event.registerSpriteSet(ModParticles.FIREFLY.get(), s -> {
            fireflySprites = s;
            return (t, level, x, y, z, dx, dy, dz) -> new Firefly(level, x, y, z, s);
        });
        event.registerSpriteSet(ModParticles.LEAF.get(), s -> {
            leafSprites = s;
            return (t, level, x, y, z, dx, dy, dz) -> new Leaf(level, x, y, z, s, 0x6a9a3a);
        });
        event.registerSpriteSet(ModParticles.MOTE.get(), s -> {
            moteSprites = s;
            return (t, level, x, y, z, dx, dy, dz) -> new Mote(level, x, y, z, s, 0xfff2c0, 0.6f);
        });
        event.registerSpriteSet(ModParticles.MIST.get(), s -> {
            mistSprites = s;
            return (t, level, x, y, z, dx, dy, dz) -> new Mist(level, x, y, z, s);
        });
        event.registerSpriteSet(ModParticles.BIRD.get(), s -> {
            birdSprites = s;
            return (t, level, x, y, z, dx, dy, dz) -> new Bird(level, x, y, z, s, dx, dz, 0);
        });
    }

    private static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != lastLevel) {
            LIVE.clear(); // the particle engine drops everything on a level change without telling the particles
            lastLevel = level;
        }
        LIVE.removeIf(AmbientParticle::gone);
        alive = LIVE.size();
        if (level == null || mc.player == null || mc.isPaused() || fireflySprites == null) {
            why = level == null || mc.player == null ? "no world" : mc.isPaused() ? "game paused" : "no sprites";
            return;
        }
        if (!level.dimension().equals(Level.OVERWORLD)) {
            why = "not the overworld";
            return;
        }
        // left behind by a teleport or fast travel: they'd hold the cap where nobody sees them
        Vec3 eye = mc.player.position();
        for (AmbientParticle a : LIVE) if (a.farFrom(eye, a instanceof Bird ? 300 : 64)) a.remove();
        ParticleStatus status = mc.options.particles().get();
        float scale = status == ParticleStatus.ALL ? 1f : status == ParticleStatus.DECREASED ? 0.5f : 0f;
        if (scale == 0f) {
            why = "Particles setting is Minimal";
            return;
        }
        RandomSource r = level.random;
        windAngle += (r.nextFloat() - 0.5f) * 0.01f;
        windStrength = Mth.clamp(windStrength + (r.nextFloat() - 0.5f) * 0.002f, 0.008f, 0.04f);
        int cap = (int) (CAP * scale);
        if (alive >= cap) {
            why = "at the cap of " + cap;
            return;
        }

        long day = level.getDayTime() % 24000L;
        boolean night = day >= 13000 && day < 23000;
        boolean dusk = (day >= 11800 && day < 13000) || day >= 23000 || day < 300;
        boolean morning = day >= 22500 || day < 1500;
        boolean rain = level.isRaining();
        BlockPos me = mc.player.blockPosition();
        int playerSurface = ground(level, me.getX(), me.getZ());
        if (me.getY() < playerSurface - 12) { // underground
            why = "underground: y " + me.getY() + " under surface " + playerSurface;
            return;
        }
        why = "ran at y " + me.getY() + ", surface " + playerSurface + ", day time " + day + (rain ? ", rain" : "")
                + ", biome " + level.getBiome(me).unwrapKey().map(k -> k.location().toString()).orElse("?");

        int tries = Math.max(1, (int) (TRIES * scale));
        for (int i = 0; i < tries && alive < cap; i++) {
            int x = me.getX() + r.nextInt(RANGE * 2 + 1) - RANGE, z = me.getZ() + r.nextInt(RANGE * 2 + 1) - RANGE;
            int surf = ground(level, x, z);
            tried++;
            if (Math.abs(surf - me.getY()) > 20) {
                tooSteep++;
                continue;
            }
            BlockPos ground = new BlockPos(x, surf, z);
            Holder<Biome> b = level.getBiome(ground);
            boolean water = !level.getFluidState(ground.below()).isEmpty();
            boolean snowy = b.value().coldEnoughToSnow(ground) || b.is(Tags.Biomes.IS_SNOWY);
            boolean dry = b.is(Tags.Biomes.IS_DESERT) || b.is(BiomeTags.IS_BADLANDS);
            boolean swamp = b.is(Tags.Biomes.IS_SWAMP);
            boolean green = !snowy && !dry && (b.is(BiomeTags.IS_FOREST) || b.is(Tags.Biomes.IS_PLAINS)
                    || swamp || b.is(BiomeTags.IS_JUNGLE) || b.is(BiomeTags.IS_RIVER) || b.is(Tags.Biomes.IS_FLORAL) || b.is(BiomeTags.IS_SAVANNA));
            double px = x + r.nextDouble(), pz = z + r.nextDouble();

            // falling leaves: from the underside of a canopy over this spot
            if (!rain || r.nextFloat() < 0.3f) {
                BlockPos leaf = canopy(level, x, surf, z);
                if (leaf != null && r.nextFloat() < 0.35f) {
                    BlockState s = level.getBlockState(leaf);
                    int color = mc.getBlockColors().getColor(s, level, leaf, 0);
                    if (color == -1) color = leafColor(s);
                    add(mc, new Leaf(level, px, leaf.getY() - 0.05, pz, leafSprites, color));
                    continue;
                }
            }
            if (water && !swamp) continue;
            if (green && !rain && (night || dusk) && r.nextFloat() < (night ? 0.45f : 0.2f)) {
                add(mc, new Firefly(level, px, surf + 0.4 + r.nextDouble() * 2.2, pz, fireflySprites));
            } else if (swamp && (night || morning) && r.nextFloat() < 0.06f) {
                add(mc, new Mist(level, px, surf + 0.2 + r.nextDouble() * 0.8, pz, mistSprites));
            } else if (dry && !rain && !night && r.nextFloat() < 0.3f) {
                add(mc, new Mote(level, px, surf + 0.1 + r.nextDouble() * 2.0, pz, moteSprites, r.nextBoolean() ? 0xd9b98a : 0xc9a06a, 2.2f));
            } else if (snowy && !rain && !night && r.nextFloat() < 0.12f) {
                add(mc, new Mote(level, px, surf + 0.3 + r.nextDouble() * 3.0, pz, moteSprites, 0xf4fbff, 0.4f));
            } else if (green && !rain && !night && !dusk && r.nextFloat() < 0.12f) {
                add(mc, new Mote(level, px, surf + 0.5 + r.nextDouble() * 2.5, pz, moteSprites, r.nextBoolean() ? 0xfff6c8 : 0xf6ffe0, 0.5f));
            }
        }

        // a small flock now and then, high over open green land by day
        if (!night && !dusk && !rain && alive + 6 < cap && r.nextFloat() < 0.004f * scale) {
            Holder<Biome> b = level.getBiome(me);
            if (b.is(BiomeTags.IS_FOREST) || b.is(Tags.Biomes.IS_PLAINS) || b.is(BiomeTags.IS_SAVANNA)
                    || b.is(BiomeTags.IS_RIVER) || b.is(BiomeTags.IS_BEACH)) {
                flock(mc, level, r, me, playerSurface);
            }
        }
    }

    /**
     * The ground at (x, z), under any tree canopy: the y of the first open block above it. The client only gets the
     * MOTION_BLOCKING and WORLD_SURFACE heightmaps from the server (the "no leaves" one reads as the world's bottom
     * there: agent play test 2026-12-18, "surface -64"), so this walks down from the top through leaves and air.
     */
    private static int ground(ClientLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, y, z);
        for (int i = 0; i < 40 && y > level.getMinBuildHeight(); i++) {
            p.setY(y - 1);
            BlockState s = level.getBlockState(p);
            if (!s.isAir() && !s.is(BlockTags.LEAVES) && (s.blocksMotion() || !s.getFluidState().isEmpty())) break;
            y--;
        }
        return y;
    }

    /** The lowest leaf block over (x, z) within 14 blocks above the ground that has air under it, or null. */
    private static BlockPos canopy(ClientLevel level, int x, int surf, int z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, surf, z);
        for (int y = surf; y < surf + 14; y++) {
            p.setY(y);
            BlockState s = level.getBlockState(p);
            if (s.is(BlockTags.LEAVES)) return level.getBlockState(p.below()).isAir() ? p.immutable() : null;
            if (!s.isAir()) return null;
        }
        return null;
    }

    /** Leaves with no tint of their own (cherry, azalea, modded): a colour by name. */
    private static int leafColor(BlockState s) {
        String id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
        if (id.contains("cherry") || id.contains("pink") || id.contains("blossom")) return 0xf2b6cf;
        if (id.contains("azalea")) return 0x7aa04a;
        if (id.contains("red") || id.contains("maple") || id.contains("orange")) return 0xc8642c;
        if (id.contains("yellow") || id.contains("golden") || id.contains("silver_birch")) return 0xe0c040;
        return 0x6a9a3a;
    }

    private static void flock(Minecraft mc, ClientLevel level, RandomSource r, BlockPos me, int surface) {
        float dir = r.nextFloat() * Mth.TWO_PI;
        double speed = 0.22 + r.nextDouble() * 0.08;
        double vx = Mth.cos(dir) * speed, vz = Mth.sin(dir) * speed;
        // start upwind of the player so the flock crosses the sky above
        double sx = me.getX() - vx * 120 + (r.nextDouble() - 0.5) * 30, sz = me.getZ() - vz * 120 + (r.nextDouble() - 0.5) * 30;
        double sy = Math.max(surface, me.getY()) + 22 + r.nextDouble() * 12;
        int n = 3 + r.nextInt(5);
        for (int i = 0; i < n; i++) {
            // a loose V: each bird a little behind and to one side of the one before
            double back = i * 1.6, side = (i % 2 == 0 ? 1 : -1) * ((i + 1) / 2) * 1.4;
            double bx = sx - Mth.cos(dir) * back - Mth.sin(dir) * side, bz = sz - Mth.sin(dir) * back + Mth.cos(dir) * side;
            add(mc, new Bird(level, bx, sy + (r.nextDouble() - 0.5), bz, birdSprites, vx, vz, r.nextInt(8)));
        }
    }

    private static void add(Minecraft mc, Particle p) {
        mc.particleEngine.add(p);
    }

    private static float windX() {
        return Mth.cos(windAngle) * windStrength;
    }

    private static float windZ() {
        return Mth.sin(windAngle) * windStrength;
    }

    /** Counts itself in {@link #alive}; fades in and out. */
    abstract static class AmbientParticle extends TextureSheetParticle {
        final float maxAlpha;
        final int fade;

        AmbientParticle(ClientLevel level, double x, double y, double z, float maxAlpha, int fade) {
            super(level, x, y, z);
            this.maxAlpha = maxAlpha;
            this.fade = fade;
            this.xd = this.yd = this.zd = 0;
            this.alpha = 0;
            this.born = System.currentTimeMillis();
            LIVE.add(this);
            alive = LIVE.size();
        }

        final long born;

        boolean farFrom(Vec3 v, double blocks) {
            double dx = x - v.x, dz = z - v.z;
            return dx * dx + dz * dz > blocks * blocks;
        }

        /** Removed, or older than its lifetime by 5 s (no longer ticked: dropped by the engine). */
        boolean gone() {
            return removed || System.currentTimeMillis() - born > lifetime * 50L + 5000L;
        }

        float fadeAlpha() {
            float in = Math.min(1f, age / (float) fade), out = Math.min(1f, (lifetime - age) / (float) fade);
            return maxAlpha * Math.max(0f, Math.min(in, out));
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    static final class Firefly extends AmbientParticle {
        final float phase, speed;

        Firefly(ClientLevel level, double x, double y, double z, SpriteSet sprites) {
            super(level, x, y, z, 1f, 30);
            fireflies++;
            pickSprite(sprites);
            lifetime = 200 + random.nextInt(160);
            quadSize = 0.07f + random.nextFloat() * 0.04f;
            gravity = 0;
            hasPhysics = false;
            friction = 0.94f;
            phase = random.nextFloat() * Mth.TWO_PI;
            speed = 0.06f + random.nextFloat() * 0.06f;
            boolean gold = random.nextFloat() < 0.4f;
            rCol = gold ? 1f : 0.82f;
            gCol = gold ? 0.86f : 1f;
            bCol = gold ? 0.35f : 0.42f;
        }

        @Override
        public void tick() {
            super.tick();
            xd += (random.nextFloat() - 0.5f) * 0.006f;
            yd += (random.nextFloat() - 0.5f) * 0.004f;
            zd += (random.nextFloat() - 0.5f) * 0.006f;
            // slow blink: lit for a while, then nearly dark
            float blink = Mth.sin(age * speed + phase);
            alpha = fadeAlpha() * (blink > 0 ? 0.35f + 0.65f * blink : 0.12f);
        }

        @Override
        protected int getLightColor(float partialTick) {
            return 0xF000F0;
        }
    }

    static final class Leaf extends AmbientParticle {
        final float phase, spin;
        int restTicks;

        Leaf(ClientLevel level, double x, double y, double z, SpriteSet sprites, int color) {
            super(level, x, y, z, 1f, 10);
            leaves++;
            pickSprite(sprites);
            lifetime = 400;
            quadSize = 0.09f + random.nextFloat() * 0.05f;
            gravity = 0.07f + random.nextFloat() * 0.04f;
            friction = 0.92f;
            hasPhysics = true;
            phase = random.nextFloat() * Mth.TWO_PI;
            spin = (random.nextFloat() - 0.5f) * 0.18f;
            roll = random.nextFloat() * Mth.TWO_PI;
            float shade = 0.85f + random.nextFloat() * 0.2f;
            rCol = Math.min(1f, ((color >> 16) & 255) / 255f * shade);
            gCol = Math.min(1f, ((color >> 8) & 255) / 255f * shade);
            bCol = Math.min(1f, (color & 255) / 255f * shade);
        }

        @Override
        public void tick() {
            if (onGround) {
                // rest on the ground, then fade
                oRoll = roll;
                if (restTicks++ == 0) lifetime = age + 40 + random.nextInt(40);
                xd = zd = 0;
            } else {
                xd += windX() * 0.08f + Mth.cos(age * 0.12f + phase) * 0.006f;
                zd += windZ() * 0.08f + Mth.sin(age * 0.09f + phase) * 0.004f;
                oRoll = roll;
                roll += spin * (0.6f + 0.4f * Mth.sin(age * 0.2f + phase));
            }
            super.tick();
            alpha = fadeAlpha();
            if (yd < -0.06) yd = -0.06; // flutter, never drop like a stone
        }
    }

    static final class Mote extends AmbientParticle {
        final float drift;

        Mote(ClientLevel level, double x, double y, double z, SpriteSet sprites, int color, float drift) {
            super(level, x, y, z, 0.85f, 20);
            motes++;
            pickSprite(sprites);
            this.drift = drift;
            lifetime = 120 + random.nextInt(100);
            quadSize = 0.025f + random.nextFloat() * 0.025f;
            gravity = -0.0004f;
            friction = 0.95f;
            hasPhysics = false;
            rCol = ((color >> 16) & 255) / 255f;
            gCol = ((color >> 8) & 255) / 255f;
            bCol = (color & 255) / 255f;
        }

        @Override
        public void tick() {
            super.tick();
            xd += windX() * 0.06f * drift + (random.nextFloat() - 0.5f) * 0.002f;
            zd += windZ() * 0.06f * drift + (random.nextFloat() - 0.5f) * 0.002f;
            yd += (random.nextFloat() - 0.5f) * 0.0015f;
            alpha = fadeAlpha();
        }
    }

    static final class Mist extends AmbientParticle {
        Mist(ClientLevel level, double x, double y, double z, SpriteSet sprites) {
            super(level, x, y, z, 0.16f + level.random.nextFloat() * 0.08f, 60);
            mists++;
            pickSprite(sprites);
            lifetime = 220 + random.nextInt(120);
            quadSize = 1.6f + random.nextFloat() * 1.6f;
            gravity = 0;
            friction = 0.98f;
            hasPhysics = false;
            rCol = 0.86f;
            gCol = 0.92f;
            bCol = 0.88f;
            roll = random.nextFloat() * Mth.TWO_PI;
            oRoll = roll;
        }

        @Override
        public void tick() {
            super.tick();
            xd = windX() * 0.4f;
            zd = windZ() * 0.4f;
            alpha = fadeAlpha();
        }
    }

    static final class Bird extends AmbientParticle {
        final SpriteSet sprites;
        final int offset;

        Bird(ClientLevel level, double x, double y, double z, SpriteSet sprites, double vx, double vz, int offset) {
            super(level, x, y, z, 0.9f, 30);
            birds++;
            this.sprites = sprites;
            this.offset = offset;
            lifetime = 900;
            quadSize = 0.55f;
            gravity = 0;
            friction = 1f;
            hasPhysics = false;
            xd = vx;
            zd = vz;
            rCol = gCol = bCol = 0.16f;
            setSprite(sprites.get(0, 2));
        }

        @Override
        public void tick() {
            super.tick();
            // flap for a few beats, then glide
            int t = age + offset * 3;
            boolean gliding = (t / 40) % 2 == 1;
            int frame = gliding ? 2 : ((t / 4) % 2);
            setSprite(sprites.get(frame, 2));
            yd = Mth.sin(t * 0.05f) * 0.01f;
            alpha = fadeAlpha();
        }
    }
}
