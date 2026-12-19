package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.gear.WeaponRolls;
import com.dominiontrademarketing.kingdomcore.land.Land;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.rules.Area;
import com.dominiontrademarketing.kingdomcore.rules.WorldEventSettings;
import com.dominiontrademarketing.kingdomcore.rules.WorldEventSettings.Kind;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * Optional world events (person 2026-12-17: "they have to be optional though"), in the spirit of Guild Wars 2's
 * dynamic events: something happens out in the open world, anyone nearby can join in, it scales with how many
 * come, and everyone who took part is paid. Here: every ~40 minutes (Draft) one starts 40-70 blocks from a random
 * player who turned them on and is out in the wilds. A few waves, then a named elite.
 * <p>Nothing happens to players who haven't opted in: they aren't told, the event's enemies won't target or hurt
 * them, and they can't hit those enemies (so nobody blunders into a fight they didn't ask for).
 * <p>One event at a time, all in memory; event enemies left over after a restart are removed when they load.
 */
public final class WorldEvents {
    private WorldEvents() {}

    /** Entity tag on every event enemy. */
    public static final String TAG = "kingdom_world_event";
    private static final ResourceLocation ELITE_HEALTH = ResourceLocation.fromNamespaceAndPath("kingdom_core", "world_event_elite");
    private static final ResourceKey<LootTable> LOOT = ResourceKey.create(Registries.LOOT_TABLE,
            ResourceLocation.fromNamespaceAndPath("kingdom_core", "gameplay/world_event"));
    /** Ends quietly when no one who opted in has been near for this long. */
    static final long ABANDON_MS = 90_000L;

    static LongSupplier clock = System::currentTimeMillis;
    /** Self test only: fake players, which aren't in the level's player list. */
    private static final List<ServerPlayer> TEST_PLAYERS = new ArrayList<>();
    private static final Random RANDOM = new Random();
    private static long nextAt = -1;
    @Nullable
    static Active active;

    /** The event going on now. */
    static final class Active {
        final Kind kind;
        final int tier;
        final ServerLevel level;
        final BlockPos pos;
        final long startedAt;
        /** 0 .. waves-1 are ordinary waves; waves is the elite. */
        int wave;
        final Set<UUID> mobs = new LinkedHashSet<>();
        final Set<UUID> participants = new LinkedHashSet<>();
        long lastPresentAt;

        Active(Kind kind, int tier, ServerLevel level, BlockPos pos, long now) {
            this.kind = kind;
            this.tier = tier;
            this.level = level;
            this.pos = pos;
            this.startedAt = now;
            this.lastPresentAt = now;
        }
    }

    private static WorldEventSettings settings() {
        return Definitions.worldEvents();
    }

    public static boolean optedIn(ServerPlayer p) {
        return KingdomData.get(p.server).player(p.getUUID()).worldEvents;
    }

    // ------------------------------------------------------------ opt in / out

    public static Component setOptIn(ServerPlayer p, boolean on) {
        KingdomData data = KingdomData.get(p.server);
        PlayerRecord r = data.player(p.getUUID());
        r.worldEvents = on;
        data.setDirty();
        if (!on && active != null) {
            active.participants.remove(p.getUUID());
            for (Mob m : mobs(active)) if (m.getTarget() == p) m.setTarget(null);
        }
        ClientSync.sync(p, true);
        if (on) {
            return Component.literal("World events on. About every " + settings().intervalMinutes()
                    + " minutes something happens out in the wilds near someone who has them on. Turn them off any time with /kingdom events off.")
                    .withStyle(ChatFormatting.GREEN);
        }
        return Chat.info("World events off. Event enemies will leave you alone.");
    }

    public static Component status(ServerPlayer p) {
        boolean on = optedIn(p);
        MutableComponent msg = Component.literal("World events are " + (on ? "on" : "off") + " for you. ")
                .withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY);
        if (active != null && on) {
            msg.append(Component.literal(active.kind.name() + " now, " + where(p, active.pos) + ".").withStyle(ChatFormatting.GOLD));
        }
        msg.append(toggle(on));
        return msg;
    }

    private static Component toggle(boolean on) {
        String cmd = on ? "/kingdom events off" : "/kingdom events on";
        return Component.literal(on ? " [Turn off]" : " [Turn on]").withStyle(s -> s.withColor(on ? ChatFormatting.RED : ChatFormatting.GREEN)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, cmd))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(cmd))));
    }

    // ------------------------------------------------------------ scheduling

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;
        long now = clock.getAsLong();
        if (active != null) {
            tickActive(now);
            return;
        }
        if (nextAt < 0) nextAt = now + settings().firstAfterMinutes() * 60_000L;
        if (now < nextAt) return;
        List<ServerPlayer> eligible = new ArrayList<>();
        for (ServerPlayer p : server.overworld().players()) if (eligible(p)) eligible.add(p);
        if (eligible.isEmpty()) {
            nextAt = now + 60_000L;
            return;
        }
        ServerPlayer near = eligible.get(RANDOM.nextInt(eligible.size()));
        boolean started = start(near, null) == null;
        nextAt = now + (started ? settings().nextDelayMs(RANDOM) : 60_000L);
    }

    static boolean eligible(ServerPlayer p) {
        return optedIn(p) && p.isAlive() && !p.isSpectator() && !p.isCreative()
                && p.level() == p.server.overworld() && !DungeonManager.isInRun(p.getUUID())
                && EnemySpawns.tierAt(p.server, p.blockPosition()) >= 1;
    }

    /** Starts an event near {@code near}. Returns null when it started, or why it couldn't. */
    @Nullable
    public static String start(ServerPlayer near, @Nullable Kind forced) {
        if (active != null) return "A " + active.kind.name() + " is already going on.";
        ServerLevel level = near.server.overworld();
        if (near.level() != level) return "World events only happen in the overworld.";
        int tier = Math.max(1, EnemySpawns.tierAt(near.server, near.blockPosition()));
        Kind kind = forced != null ? forced : settings().pick(RANDOM, tier, level.isNight());
        if (kind == null) return "No event fits here right now.";
        BlockPos spot = findSpot(level, near.blockPosition(), kind, forced != null);
        if (spot == null) return "No open ground for an event near you.";
        startAt(level, spot, kind, tier);
        return null;
    }

    @Nullable
    private static BlockPos findSpot(ServerLevel level, BlockPos around, Kind kind, boolean forced) {
        WorldEventSettings s = settings();
        // Never inside town, not even an admin's forced start: the town clears out every hostile inside its walls
        // (TownMobs.clearInside), so an event there would lose its enemies at once and end as an empty win.
        Area town = townKeepOut(level);
        String dim = level.dimension().location().toString();
        for (int i = 0; i < 24; i++) {
            double angle = RANDOM.nextDouble() * Math.PI * 2;
            int dist = s.minDistance() + RANDOM.nextInt(Math.max(1, s.maxDistance() - s.minDistance() + 1));
            int x = around.getX() + (int) Math.round(Math.cos(angle) * dist);
            int z = around.getZ() + (int) Math.round(Math.sin(angle) * dist);
            BlockPos spot = ground(level, x, z);
            if (spot == null) continue;
            if (town != null && town.contains(dim, spot.getX(), spot.getZ())) continue;
            if (!forced && EnemySpawns.tierAt(level.getServer(), spot) < kind.minTier()) continue;
            // never on claimed land (an admin's forced start may be, for testing)
            if (!forced && Land.ownerAt(level.getServer(), level.dimension(), spot) != null) continue;
            return spot;
        }
        // An admin start from deep in town: just past the nearest wall instead.
        return forced && town != null && town.contains(dim, around.getX(), around.getZ()) ? outsideTown(level, around, town) : null;
    }

    /** How far past the town zone an event keeps its fight, so its enemies stay clear of the walls. */
    static final int TOWN_GAP = 16;

    @Nullable
    private static Area townKeepOut(ServerLevel level) {
        if (level != level.getServer().overworld()) return null;
        Area town = KingdomData.get(level.getServer()).zones().get("town");
        return town == null ? null : town.grow(TOWN_GAP);
    }

    /** Ground just outside {@code town} on the side nearest {@code from}, or null when none is loaded. */
    @Nullable
    private static BlockPos outsideTown(ServerLevel level, BlockPos from, Area town) {
        int x = from.getX(), z = from.getZ();
        int west = x - town.minX(), east = town.maxX() - x, north = z - town.minZ(), south = town.maxZ() - z;
        int least = Math.min(Math.min(west, east), Math.min(north, south));
        for (int out = 8; out <= 40; out += 8) {
            for (int along = 0; along <= 48; along = along <= 0 ? -along + 8 : -along) {
                int sx, sz;
                if (least == west) { sx = town.minX() - out; sz = z + along; }
                else if (least == east) { sx = town.maxX() + out; sz = z + along; }
                else if (least == north) { sx = x + along; sz = town.minZ() - out; }
                else { sx = x + along; sz = town.maxZ() + out; }
                BlockPos spot = ground(level, sx, sz);
                if (spot != null) return spot;
            }
        }
        return null;
    }

    /** Dry, loaded ground at x z, or null. */
    @Nullable
    private static BlockPos ground(ServerLevel level, int x, int z) {
        if (!level.hasChunkAt(new BlockPos(x, 0, z))) return null;
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos at = new BlockPos(x, y, z);
        if (y <= level.getMinBuildHeight() + 1) return null;
        if (!level.getFluidState(at).isEmpty() || !level.getFluidState(at.below()).isEmpty()) return null;
        if (!level.getBlockState(at.below()).isSolidRender(level, at.below())) return null;
        return at;
    }

    /** Starts {@code kind} at {@code spot} as if it were {@code tier} ground. */
    static void startAt(ServerLevel level, BlockPos spot, Kind kind, int tier) {
        long now = clock.getAsLong();
        Active a = new Active(kind, tier, level, spot, now);
        active = a;
        for (ServerPlayer p : near(a, settings().joinRadius())) a.participants.add(p.getUUID());
        for (ServerPlayer p : near(a, settings().announceRadius())) {
            p.sendSystemMessage(Component.literal("⚔ World event: ").withStyle(ChatFormatting.GOLD)
                    .append(Component.literal(kind.name()).withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD))
                    .append(Component.literal(". " + kind.text() + ", " + where(p, spot) + ". Join in for coins and loot.")
                            .withStyle(ChatFormatting.WHITE)));
            p.playNotifySound(SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 0.6f, 1.2f);
            ClientSync.sync(p, true);
        }
        spawnWave(a);
    }

    // ------------------------------------------------------------ running

    static void tickActive(long now) {
        Active a = active;
        if (a == null) return;
        WorldEventSettings s = settings();
        List<ServerPlayer> present = near(a, s.joinRadius());
        for (ServerPlayer p : present) a.participants.add(p.getUUID());
        if (!present.isEmpty()) a.lastPresentAt = now;
        if (now - a.startedAt > s.durationMinutes() * 60_000L || now - a.lastPresentAt > ABANDON_MS) {
            end(a, false);
            return;
        }
        a.level.sendParticles(a.kind.id().equals("fallen_star") ? ParticleTypes.END_ROD : ParticleTypes.SOUL_FIRE_FLAME,
                a.pos.getX() + 0.5, a.pos.getY() + 1.5, a.pos.getZ() + 0.5, 6, 0.4, 1.2, 0.4, 0.01);
        if (!mobs(a).isEmpty()) return;
        a.wave++;
        if (a.wave > a.kind.waves()) {
            end(a, true);
            return;
        }
        spawnWave(a);
    }

    /** Event enemies still alive. */
    static List<Mob> mobs(Active a) {
        List<Mob> out = new ArrayList<>();
        for (UUID id : a.mobs) {
            Entity e = a.level.getEntity(id);
            if (e instanceof Mob m && m.isAlive()) out.add(m);
        }
        return out;
    }

    private static void spawnWave(Active a) {
        boolean elite = a.wave >= a.kind.waves();
        int players = Math.max(1, (int) a.participants.stream().map(id -> player(a.level.getServer(), id))
                .filter(p -> p != null && optedIn(p)).count());
        if (elite) {
            WorldEventSettings.Mob m = a.kind.eliteAt(a.tier);
            if (m != null) spawn(a, m, true);
            for (ServerPlayer p : near(a, settings().joinRadius())) {
                p.sendSystemMessage(Component.literal("⚔ " + (m == null || m.name().isEmpty() ? "Their leader" : m.name()) + " joins the fight!")
                        .withStyle(ChatFormatting.GOLD));
                p.playNotifySound(SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 0.3f, 1.4f);
            }
        } else {
            List<WorldEventSettings.Mob> pool = a.kind.mobsAt(a.tier);
            int count = a.kind.waveSize(players);
            for (int i = 0; i < count && !pool.isEmpty(); i++) spawn(a, pool.get(RANDOM.nextInt(pool.size())), false);
            if (a.wave > 0) {
                for (ServerPlayer p : near(a, settings().joinRadius())) {
                    p.displayClientMessage(Component.literal(a.kind.name() + ": wave " + (a.wave + 1) + " of " + a.kind.waves())
                            .withStyle(ChatFormatting.GOLD), true);
                }
            }
        }
    }

    @Nullable
    static Mob spawn(Active a, WorldEventSettings.Mob def, boolean elite) {
        ResourceLocation id = ResourceLocation.tryParse(def.id());
        if (id == null) return null;
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
        if (type == null) return null;
        Entity e = type.create(a.level);
        if (!(e instanceof Mob mob)) {
            if (e != null) e.discard();
            return null;
        }
        BlockPos at = null;
        for (int i = 0; i < 8 && at == null; i++) {
            at = ground(a.level, a.pos.getX() + RANDOM.nextInt(11) - 5, a.pos.getZ() + RANDOM.nextInt(11) - 5);
        }
        if (at == null) at = a.pos;
        mob.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, RANDOM.nextFloat() * 360f, 0f);
        mob.finalizeSpawn(a.level, a.level.getCurrentDifficultyAt(at), MobSpawnType.EVENT, null);
        mob.addTag(TAG);
        mob.setPersistenceRequired();
        if (elite) {
            AttributeInstance health = mob.getAttribute(Attributes.MAX_HEALTH);
            if (health != null) {
                health.addOrReplacePermanentModifier(new AttributeModifier(ELITE_HEALTH, a.kind.eliteHealth() - 1,
                        AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
            mob.setHealth(mob.getMaxHealth());
            if (!def.name().isEmpty()) {
                mob.setCustomName(Component.literal(def.name()).withStyle(ChatFormatting.GOLD));
                mob.setCustomNameVisible(true);
            }
            mob.setGlowingTag(true);
        }
        a.mobs.add(mob.getUUID());
        a.level.addFreshEntity(mob);
        ServerPlayer target = nearestOptedIn(a, mob);
        if (target != null) mob.setTarget(target);
        return mob;
    }

    @Nullable
    private static ServerPlayer nearestOptedIn(Active a, Mob mob) {
        ServerPlayer best = null;
        double bestD = Double.MAX_VALUE;
        for (ServerPlayer p : near(a, settings().joinRadius())) {
            double d = p.distanceToSqr(mob);
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    private static void end(Active a, boolean won) {
        active = null;
        for (Mob m : mobs(a)) m.discard();
        if (!won) {
            for (ServerPlayer p : near(a, settings().announceRadius())) {
                p.sendSystemMessage(Chat.info("The " + a.kind.name() + " is over. Nobody's left to fight it."));
                ClientSync.sync(p, true);
            }
            return;
        }
        WorldEventSettings s = settings();
        int coins = s.reward(a.tier);
        for (UUID id : a.participants) {
            ServerPlayer p = player(a.level.getServer(), id);
            if (p == null || !optedIn(p)) continue;
            reward(p, a, coins);
        }
        for (ServerPlayer p : near(a, s.announceRadius())) ClientSync.sync(p, true);
    }

    private static void reward(ServerPlayer p, Active a, int coins) {
        // one banner with the rewards on it (play test 2026-12-18: no chat line + separate reward lines)
        java.util.List<String> chips;
        com.dominiontrademarketing.kingdomcore.network.Toasts.begin(p);
        try {
            Coins.give(p, coins, a.kind.name());
            com.dominiontrademarketing.kingdomcore.level.Levels.onWorldEvent(p, a.kind.name(), a.tier);
        } finally {
            chips = com.dominiontrademarketing.kingdomcore.network.Toasts.end(p);
        }
        com.dominiontrademarketing.kingdomcore.network.Toasts.show(p, "quest", "Event won", a.kind.name(), "", chips);
        KingdomData data = KingdomData.get(p.server);
        data.player(p.getUUID()).eventsWon++;
        data.setDirty();
        LootTable table = p.server.reloadableRegistries().getLootTable(LOOT);
        LootParams params = new LootParams.Builder(p.serverLevel())
                .withParameter(LootContextParams.ORIGIN, p.position())
                .withParameter(LootContextParams.THIS_ENTITY, p)
                .create(LootContextParamSets.GIFT);
        List<ItemStack> loot = new ArrayList<>(table.getRandomItems(params));
        if (RANDOM.nextDouble() < settings().weaponChance()) {
            ItemStack[] weapons = {new ItemStack(Items.IRON_SWORD), new ItemStack(Items.IRON_AXE), new ItemStack(Items.BOW)};
            ItemStack w = weapons[RANDOM.nextInt(weapons.length)];
            WeaponRolls.rollIfNew(w, RANDOM, a.tier >= 3 ? "rare" : "uncommon");
            loot.add(w);
        }
        for (ItemStack stack : loot) Pouch.give(p, stack);
        p.playNotifySound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.6f, 1.0f);
    }

    @Nullable
    private static ServerPlayer player(MinecraftServer server, UUID id) {
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        if (p != null) return p;
        for (ServerPlayer t : TEST_PLAYERS) if (t.getUUID().equals(id)) return t;
        return null;
    }

    /** Opted-in, living players in the event's world within {@code radius} of it. */
    private static List<ServerPlayer> near(Active a, int radius) {
        List<ServerPlayer> out = new ArrayList<>();
        double r2 = (double) radius * radius;
        List<ServerPlayer> all = new ArrayList<>(a.level.players());
        for (ServerPlayer t : TEST_PLAYERS) if (!all.contains(t)) all.add(t);
        for (ServerPlayer p : all) {
            if (!p.isAlive() || p.isSpectator() || !optedIn(p)) continue;
            if (p.distanceToSqr(a.pos.getX() + 0.5, a.pos.getY(), a.pos.getZ() + 0.5) <= r2) out.add(p);
        }
        return out;
    }

    private static String where(ServerPlayer p, BlockPos pos) {
        double dx = pos.getX() + 0.5 - p.getX(), dz = pos.getZ() + 0.5 - p.getZ();
        int dist = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
        if (dist < 16) return "right here";
        String[] dirs = {"south", "south-west", "west", "north-west", "north", "north-east", "east", "south-east"};
        double deg = Math.toDegrees(Math.atan2(-dx, dz));
        int i = (int) Math.round(((deg % 360) + 360) % 360 / 45.0) % 8;
        return dist + " blocks " + dirs[i];
    }

    /** HUD goal for an opted-in player near the event, or null. */
    @Nullable
    public static Goal goal(ServerPlayer p) {
        Active a = active;
        if (a == null || !optedIn(p) || p.level() != a.level) return null;
        if (p.distanceToSqr(a.pos.getX(), a.pos.getY(), a.pos.getZ()) > (double) settings().announceRadius() * settings().announceRadius()) return null;
        return new Goal("World event: " + a.kind.name(), GlobalPos.of(a.level.dimension(), a.pos));
    }

    public record Goal(String text, GlobalPos pos) {}

    // ------------------------------------------------------------ keeping it optional

    /** The players taking part in the event an enemy belongs to (for shared loot), or nobody. */
    public static List<ServerPlayer> participantsOf(Entity e) {
        Active a = active;
        if (a == null || !isEventMob(e) || !a.mobs.contains(e.getUUID())) return List.of();
        List<ServerPlayer> out = new ArrayList<>();
        for (UUID id : a.participants) {
            ServerPlayer p = player(a.level.getServer(), id);
            if (p != null && p.level() == a.level) out.add(p);
        }
        return out;
    }

    private static boolean isEventMob(Entity e) {
        return e != null && e.getTags().contains(TAG);
    }

    /** Event enemies never pick a player who hasn't opted in. */
    public static void onChangeTarget(LivingChangeTargetEvent event) {
        if (!isEventMob(event.getEntity())) return;
        if (event.getNewAboutToBeSetTarget() instanceof ServerPlayer p && !optedIn(p)) event.setCanceled(true);
    }

    /** No damage between event enemies and players who haven't opted in; opted-in hitters count as taking part. */
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity hurt = event.getEntity();
        Entity source = event.getSource().getEntity();
        if (isEventMob(hurt) && source instanceof ServerPlayer p) {
            if (!optedIn(p)) {
                event.setCanceled(true);
                p.displayClientMessage(Component.literal("That's part of a world event. Turn them on with /kingdom events on to join in.")
                        .withStyle(ChatFormatting.GRAY), true);
            } else if (active != null && active.mobs.contains(hurt.getUUID())) {
                active.participants.add(p.getUUID());
            }
        } else if (hurt instanceof ServerPlayer p && isEventMob(source) && !optedIn(p)) {
            event.setCanceled(true);
        }
    }

    /** Event enemies from an event that's gone (e.g. after a restart) are removed when they load. */
    public static void onJoin(EntityJoinLevelEvent event) {
        Entity e = event.getEntity();
        if (!isEventMob(e)) return;
        if (active == null || !active.mobs.contains(e.getUUID())) event.setCanceled(true);
    }

    // ------------------------------------------------------------ admin

    public static Component adminStart(ServerPlayer p, @Nullable String kindId) {
        Kind kind = null;
        if (kindId != null) {
            kind = settings().kind(kindId);
            if (kind == null) return Chat.error("No world event called " + kindId + ".");
        }
        String problem = start(p, kind);
        if (problem != null) return Chat.error(problem);
        String note = optedIn(p) ? "" : " (You haven't opted in, so its enemies will ignore you.)";
        return Chat.info("Started " + active.kind.name() + " at " + active.pos.toShortString() + "." + note);
    }

    public static Component adminStop() {
        if (active == null) return Chat.info("No world event is going on.");
        String name = active.kind.name();
        end(active, false);
        return Chat.info("Stopped " + name + ".");
    }

    public static Component adminNext() {
        nextAt = clock.getAsLong();
        return Chat.info("The next world event will try to start within a second (someone opted in must be out in the wilds).");
    }

    public static Component adminStatus() {
        long now = clock.getAsLong();
        String next = nextAt < 0 ? "not scheduled yet" : "in " + Math.max(0, (nextAt - now) / 60_000L) + " min";
        if (active == null) return Chat.info("No world event now. Next " + next + ".");
        return Chat.info(active.kind.name() + " at " + active.pos.toShortString() + ", tier " + active.tier + ", wave " + (active.wave + 1)
                + "/" + (active.kind.waves() + 1) + ", " + mobs(active).size() + " enemies left, " + active.participants.size() + " taking part.");
    }

    public static void reset() {
        active = null;
        nextAt = -1;
    }

    // ------------------------------------------------------------ self test

    /** {@code hero} opts in, {@code friend} doesn't; both stand near {@code center}. Returns "OK" or "FAIL [...]". */
    public static String selfTest(ServerLevel level, ServerPlayer hero, ServerPlayer friend, BlockPos center) {
        List<String> bad = new ArrayList<>();
        KingdomData data = KingdomData.get(level.getServer());
        PlayerRecord rh = data.player(hero.getUUID());
        PlayerRecord rf = data.player(friend.getUUID());
        boolean heroWas = rh.worldEvents, friendWas = rf.worldEvents;
        LongSupplier real = clock;
        Active before = active;
        long[] now = {real.getAsLong()};
        clock = () -> now[0];
        active = null;
        TEST_PLAYERS.add(hero);
        TEST_PLAYERS.add(friend);
        try {
            if (rh.worldEvents || rf.worldEvents) bad.add("world events on before opting in");
            setOptIn(hero, true);
            rf.worldEvents = false;
            // every mob in every event exists and is a mob
            for (Kind k : settings().events()) {
                for (WorldEventSettings.Mob m : concat(k.mobs(), k.elites())) {
                    ResourceLocation id = ResourceLocation.tryParse(m.id());
                    EntityType<?> t = id == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
                    if (t == null) bad.add(k.id() + ": no entity " + m.id());
                }
                for (int tier = k.minTier(); tier <= 5; tier++) {
                    if (k.eliteAt(tier) == null || k.mobsAt(tier).isEmpty()) bad.add(k.id() + " has nothing at tier " + tier);
                }
            }
            Kind kind = settings().kind("bandit_ambush");
            if (kind == null) kind = settings().events().get(0);
            // an admin start from the middle of town lands outside it (inside, the town would clear its enemies)
            Area town = townKeepOut(level);
            if (town != null) {
                BlockPos mid = new BlockPos((town.minX() + town.maxX()) / 2, 64, (town.minZ() + town.maxZ()) / 2);
                String dim = level.dimension().location().toString();
                for (int i = 0; i < 5; i++) {
                    BlockPos at = findSpot(level, mid, kind, true);
                    if (at != null && town.contains(dim, at.getX(), at.getZ())) {
                        bad.add("a forced start from town picked " + at.toShortString() + ", inside town");
                        break;
                    }
                }
            }
            BlockPos spot = center.offset(6, 0, 0);
            spot = new BlockPos(spot.getX(), level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spot.getX(), spot.getZ()), spot.getZ());
            startAt(level, spot, kind, 1);
            Active a = active;
            if (a == null) return "FAIL event didn't start";
            if (!a.participants.contains(hero.getUUID())) bad.add("opted-in hero nearby isn't taking part");
            if (a.participants.contains(friend.getUUID())) bad.add("friend who opted out is taking part");
            List<Mob> first = mobs(a);
            if (first.size() != kind.waveSize(1)) bad.add("first wave has " + first.size() + " enemies, expected " + kind.waveSize(1));
            if (goal(hero) == null) bad.add("no HUD arrow for the hero");
            if (goal(friend) != null) bad.add("HUD arrow for the friend who opted out");
            if (!first.isEmpty()) {
                Mob m = first.get(0);
                m.setTarget(null);
                m.setTarget(friend);
                if (m.getTarget() == friend) bad.add("event enemy targeted a player who opted out");
                friend.setHealth(friend.getMaxHealth());
                friend.invulnerableTime = 0;
                float fh = friend.getHealth();
                friend.hurt(level.damageSources().mobAttack(m), 4f);
                if (friend.getHealth() < fh) bad.add("event enemy hurt a player who opted out");
                float mh = m.getHealth();
                m.invulnerableTime = 0;
                m.hurt(level.damageSources().playerAttack(friend), 2f);
                if (m.getHealth() < mh) bad.add("player who opted out hurt an event enemy");
                m.setTarget(hero);
                if (m.getTarget() != hero) bad.add("event enemy can't target the opted-in hero");
            }
            // a hit from the opted-in hero counts as taking part
            a.participants.remove(hero.getUUID());
            if (!first.isEmpty()) {
                first.get(0).invulnerableTime = 0;
                first.get(0).hurt(level.damageSources().playerAttack(hero), 0.5f);
                if (!a.participants.contains(hero.getUUID())) bad.add("hitting an event enemy didn't count as taking part");
            }
            a.participants.add(hero.getUUID());
            long coins = rh.coins, friendCoins = rf.coins;
            Mob elite = null;
            for (int i = 0; i < kind.waves() + 3 && active != null; i++) {
                for (Mob m : mobs(a)) {
                    if (m.hasGlowingTag() || m.hasCustomName()) elite = m;
                    // no killer, so normal kill coins and contracts don't mix into the event reward checked below
                    m.kill();
                }
                now[0] += 1_000L;
                tickActive(now[0]);
            }
            if (active != null) bad.add("event didn't finish after every wave was beaten (wave " + a.wave + ")");
            if (elite == null) bad.add("no glowing, named elite");
            else if (elite.getAttribute(Attributes.MAX_HEALTH) != null
                    && elite.getAttribute(Attributes.MAX_HEALTH).getModifier(ELITE_HEALTH) == null) bad.add("elite has no extra health");
            if (rh.coins - coins != settings().reward(1)) bad.add("hero paid " + (rh.coins - coins) + ", expected " + settings().reward(1));
            if (rf.coins != friendCoins) bad.add("friend who opted out was paid");

            // nobody around: it fades and its enemies go
            startAt(level, spot, kind, 1);
            Active b = active;
            List<Mob> left = b == null ? List.of() : mobs(b);
            now[0] += settings().durationMinutes() * 60_000L + 1_000L;
            tickActive(now[0]);
            if (active != null) bad.add("event didn't fade after its time ran out");
            for (Mob m : left) if (m.isAlive() && !m.isRemoved()) bad.add("enemy left behind after the event faded");

            // opting out: told so, and the flag is saved
            setOptIn(hero, false);
            if (rh.worldEvents) bad.add("opting out didn't stick");
            hero.getInventory().clearContent();
        } finally {
            if (active != null) end(active, false);
            active = before;
            clock = real;
            TEST_PLAYERS.clear();
            rh.worldEvents = heroWas;
            rf.worldEvents = friendWas;
            data.setDirty();
        }
        return bad.isEmpty() ? "OK" : "FAIL " + bad;
    }

    private static List<WorldEventSettings.Mob> concat(List<WorldEventSettings.Mob> a, List<WorldEventSettings.Mob> b) {
        List<WorldEventSettings.Mob> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

}
