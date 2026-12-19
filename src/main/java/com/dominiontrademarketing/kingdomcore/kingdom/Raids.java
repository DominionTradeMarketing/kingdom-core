package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.rules.RaidSettings;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * Monster raids on clan kingdoms. About twice a week, when enough of the clan is online and someone is home,
 * a themed war band comes for the Kingdom Heart in waves. Nothing is destroyed. Beat every wave in time for
 * clan coins and loot; let a raider reach the Heart (or run out of time) and they carry off part of the stock.
 * Hired Guards at home shoot at raiders. Numbers: kingdom_settings/raids.json.
 */
public final class Raids {
    public static final String TAG = "kingdom_core_raider";
    private static final Map<String, Raid> ACTIVE = new HashMap<>();

    private Raids() {}

    static RaidSettings settings() {
        return Definitions.raids();
    }

    /** One raid in progress. */
    static final class Raid {
        final String clanId;
        final RaidSettings.Raiders raiders;
        final int waves;
        final ServerBossEvent bar;
        /** Server tick the first wave comes (end of the warning). */
        long fightAt;
        /** Server tick the raid is lost if not won. */
        long deadline;
        /** Server tick the next wave comes, or 0 while a wave is fighting. */
        long nextWaveAt;
        int wave;
        int waveSize;
        final Set<UUID> alive = new HashSet<>();
        /** Statues woken as guardians for this raid. */
        final Set<UUID> guardians = new HashSet<>();
        boolean guardiansUp;
        @Nullable
        UUID captain;
        /** The way the raiders come from (radians from the Heart): their war camp's side. */
        double angle;
        /** How far out the waves form up. */
        double distance = 40;
        @Nullable
        BlockPos camp;
        /** Where each raider stood at the last check, and since when (server tick): raiders stuck at the walls are helped on. */
        final Map<UUID, long[]> seen = new HashMap<>();

        Raid(String clanId, RaidSettings.Raiders raiders, int waves) {
            this.clanId = clanId;
            this.raiders = raiders;
            this.waves = waves;
            this.bar = new ServerBossEvent(Component.literal("Siege: " + raiders.name()), BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.NOTCHED_10);
        }
    }

    // ------------------------------------------------------------ scheduling

    public static void tick(MinecraftServer server) {
        long t = server.getTickCount();
        if (!ACTIVE.isEmpty()) {
            for (Raid raid : List.copyOf(ACTIVE.values())) step(server, raid, t);
        }
        if (t % 1200 != 0) return;
        KingdomData data = KingdomData.get(server);
        long now = System.currentTimeMillis();
        for (Clan clan : data.clans().values()) {
            if (ACTIVE.containsKey(clan.id)) continue;
            if (clan.nextRaidAt <= 0) {
                clan.nextRaidAt = settings().nextRaidAt(now, server.overworld().random.nextDouble());
                data.setDirty();
                continue;
            }
            if (now < clan.nextRaidAt || readyProblem(server, clan) != null) continue;
            start(server, clan, false);
        }
    }

    /** Why a raid can't come now, or null. Raids wait (they don't skip) until the clan is ready. */
    @Nullable
    static String readyProblem(MinecraftServer server, Clan clan) {
        RaidSettings s = settings();
        if (!clan.hasHeart() || !clan.has("keep")) return "no Keep";
        if (clan.tier < s.minTier()) return "kingdom too small";
        int online = 0;
        boolean home = false;
        var area = clan.territory();
        for (UUID m : clan.members) {
            ServerPlayer p = server.getPlayerList().getPlayer(m);
            if (p == null) continue;
            online++;
            if (area != null && p.level().dimension().location().toString().equals(clan.heartDim)
                    && area.contains(p.level().dimension().location().toString(), p.getBlockX(), p.getBlockZ())) home = true;
        }
        if (online < s.minOnline()) return "only " + online + " online";
        if (!home) return "nobody home";
        return null;
    }

    /** Starts a raid now. {@code now} skips the warning (admin and self test). Returns why it can't, or null. */
    @Nullable
    public static String start(MinecraftServer server, Clan clan, boolean now) {
        if (ACTIVE.containsKey(clan.id)) return "A siege is already on.";
        if (!clan.hasHeart()) return "That clan has no Kingdom Heart.";
        Clan.PlacedModule keep = clan.firstOf("keep");
        RaidSettings.Raiders raiders = settings().raidersFor(keep == null ? "stone" : keep.theme);
        if (raiders == null || raiders.wave().isEmpty()) return "No raiders are set up in raids.json.";
        Raid raid = new Raid(clan.id, raiders, settings().waves(clan.tier));
        long t = server.getTickCount();
        raid.fightAt = now ? t : t + settings().warningSeconds() * 20L;
        raid.nextWaveAt = raid.fightAt;
        raid.deadline = raid.fightAt + settings().timeLimitMinutes() * 1200L;
        ACTIVE.put(clan.id, raid);
        // the war band pitches its camp outside the kingdom; every wave marches out of it
        ServerLevel level = server.overworld();
        raid.angle = level.random.nextDouble() * Math.PI * 2;
        raid.camp = clan.heartDim.equals(level.dimension().location().toString()) ? WarCamps.pitch(level, clan, raiders.theme(), raid.angle) : null;
        if (raid.camp != null) {
            raid.angle = Math.atan2(raid.camp.getZ() - clan.heart.getZ(), raid.camp.getX() - clan.heart.getX());
            raid.distance = Math.sqrt(raid.camp.distSqr(new BlockPos(clan.heart.getX(), raid.camp.getY(), clan.heart.getZ())));
        }
        for (ServerPlayer p : members(server, clan)) {
            p.connection.send(new ClientboundSetTitleTextPacket(Component.literal("Siege!").withStyle(ChatFormatting.RED)));
            p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(raiders.name() + (now ? " are here" : " are coming"))));
            p.playNotifySound(SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 1f, 1f);
        }
        Kingdoms.tell(server, clan, Component.literal("⚔ The " + raiders.name() + " march on your kingdom" + (now ? "!" : " in "
                + settings().warningSeconds() + " seconds!") + " " + raid.waves + " waves. Keep them from the Heart for "
                + settings().timeLimitMinutes() + " minutes. Nothing will be destroyed.").withStyle(ChatFormatting.RED));
        if (raid.camp != null) {
            Kingdoms.tell(server, clan, Component.literal("Their war camp is pitched to the " + WarCamps.direction(clan.heart, raid.camp)
                    + " (" + raid.camp.getX() + ", " + raid.camp.getZ() + "). It packs away when the siege ends.").withStyle(ChatFormatting.GOLD));
        }
        return null;
    }

    static List<ServerPlayer> members(MinecraftServer server, Clan clan) {
        List<ServerPlayer> out = new ArrayList<>();
        for (UUID m : clan.members) {
            ServerPlayer p = server.getPlayerList().getPlayer(m);
            if (p != null) out.add(p);
        }
        return out;
    }

    // ------------------------------------------------------------ fighting

    static void step(MinecraftServer server, Raid raid, long t) {
        Clan clan = KingdomData.get(server).clans().get(raid.clanId);
        ServerLevel level = server.overworld();
        if (clan == null || clan.heart == null) {
            end(server, raid, null, false);
            return;
        }
        // boss bar for clan members online
        for (ServerPlayer p : members(server, clan)) if (!raid.bar.getPlayers().contains(p)) raid.bar.addPlayer(p);
        if (t < raid.fightAt) {
            raid.bar.setName(Component.literal(raid.raiders.name() + " arrive in " + (raid.fightAt - t + 19) / 20 + "s"));
            raid.bar.setProgress(1f - (float) (raid.fightAt - t) / Math.max(1, settings().warningSeconds() * 20f));
            return;
        }
        if (!raid.guardiansUp) {
            raid.guardiansUp = true;
            wakeGuardians(level, clan, raid);
        }
        if (raid.nextWaveAt > 0 && t >= raid.nextWaveAt) {
            spawnWave(level, clan, raid);
            raid.nextWaveAt = 0;
        }
        if (t % 10 != 0) return;
        // who's still standing, and did anyone reach the Heart
        boolean reached = false;
        double reach = settings().heartReach();
        for (Iterator<UUID> it = raid.alive.iterator(); it.hasNext(); ) {
            Entity e = level.getEntity(it.next());
            if (e == null || !e.isAlive()) {
                it.remove();
                continue;
            }
            if (e.distanceToSqr(clan.heart.getX() + 0.5, clan.heart.getY(), clan.heart.getZ() + 0.5) <= reach * reach) reached = true;
            if (e instanceof PathfinderMob mob && mob.getTarget() == null && t % 40 == 0) {
                // outside the walls they make for the nearest gate, then march in on the Heart
                BlockPos to = waypoint(level, clan, e.blockPosition());
                mob.getNavigation().moveTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5, 1.0);
                long[] last = raid.seen.get(e.getUUID());
                if (last == null || Math.abs(last[0] - e.getBlockX()) + Math.abs(last[1] - e.getBlockZ()) > 2) {
                    raid.seen.put(e.getUUID(), new long[] {e.getBlockX(), e.getBlockZ(), t});
                } else if (t - last[2] >= 400 && !to.equals(clan.heart)) {
                    // stuck against a wall or in a ditch for 20 seconds: walk it on to the gate it was heading for
                    e.teleportTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5);
                    raid.seen.remove(e.getUUID());
                }
            }
        }
        if (t % settings().guardIntervalTicks() == 0) guardsShoot(level, clan, raid);
        if (raid.captain != null && raid.raiders.theme().equals("dread")) {
            Entity cap = level.getEntity(raid.captain);
            if (cap != null && cap.isAlive()) level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, cap.getX(), cap.getY(1.0), cap.getZ(), 4, 0.4, 0.5, 0.4, 0.01);
        }
        if (raid.nextWaveAt == 0) {
            raid.bar.setName(Component.literal("Siege: " + raid.raiders.name() + ", wave " + raid.wave + "/" + raid.waves
                    + " (" + Math.max(0, (raid.deadline - t) / 20) + "s)"));
            raid.bar.setProgress(raid.waveSize <= 0 ? 0f : Math.min(1f, raid.alive.size() / (float) raid.waveSize));
        }
        if (reached) {
            end(server, raid, clan, false);
            return;
        }
        if (t >= raid.deadline) {
            end(server, raid, clan, false);
            return;
        }
        if (raid.alive.isEmpty() && raid.nextWaveAt == 0) {
            if (raid.wave >= raid.waves) {
                end(server, raid, clan, true);
            } else {
                raid.nextWaveAt = t + settings().waveGapSeconds() * 20L;
                raid.bar.setName(Component.literal("Wave " + raid.wave + " beaten! Next wave in " + settings().waveGapSeconds() + "s"));
                raid.bar.setProgress(0f);
            }
        }
    }

    /**
     * Where a raider at pos heads: outside the kingdom's walls, to the outside of the nearest gate, then through it;
     * inside (or when the kingdom has no gates), straight for the Heart.
     */
    static BlockPos waypoint(ServerLevel level, Clan clan, BlockPos pos) {
        List<int[]> gates = KingdomWalls.gates(clan);
        var land = clan.territory();
        if (gates.isEmpty() || land == null) return clan.heart;
        int line = com.dominiontrademarketing.kingdomcore.rules.WallLayout.LINE;
        if (land.grow(line).contains(clan.heartDim, pos.getX(), pos.getZ())) return clan.heart;
        int[] best = null;
        double bestD = Double.MAX_VALUE;
        for (int[] g : gates) {
            double dx = g[0] + g[2] * 6 - pos.getX(), dz = g[1] + g[3] * 6 - pos.getZ();
            double dd = dx * dx + dz * dz;
            if (dd < bestD) {
                bestD = dd;
                best = g;
            }
        }
        int x = bestD > 9 ? best[0] + best[2] * 6 : best[0] - best[2] * 6;
        int z = bestD > 9 ? best[1] + best[3] * 6 : best[1] - best[3] * 6;
        level.getChunk(x >> 4, z >> 4);
        return new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }

    static void spawnWave(ServerLevel level, Clan clan, Raid raid) {
        raid.wave++;
        int tier = clan.tier;
        double angle = raid.angle;
        List<String> ids = new ArrayList<>();
        raid.raiders.wave().forEach((id, base) -> {
            for (int i = 0, n = settings().count(base, tier); i < n; i++) ids.add(id);
        });
        boolean withCaptain = raid.wave == raid.waves && !raid.raiders.captain().isEmpty() && tier >= 2;
        if (withCaptain) ids.add(raid.raiders.captain());
        int spawned = 0;
        for (String id : ids) {
            double a = angle + (level.random.nextDouble() - 0.5) * 0.6;
            double dist = raid.distance - 4 + level.random.nextDouble() * 8;
            Entity e = null;
            // come from out past the walls, or closer in when that ground isn't live; the last try is just outside the
            // Heart's reach, where clan members are home, so a wave never comes empty and the captain always comes
            double close = settings().heartReach() + 5;
            for (double d = dist; e == null; d /= 2) {
                double step = Math.max(d, close);
                BlockPos p = new BlockPos(clan.heart.getX() + (int) Math.round(Math.cos(a) * step), 0, clan.heart.getZ() + (int) Math.round(Math.sin(a) * step));
                if (level.isLoaded(p)) {
                    Entity tried = spawn(level, id, level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p), clan.id, raid);
                    // a mob added to a chunk that is loaded but not live never really joins the world
                    if (tried != null && level.getEntity(tried.getUUID()) != null) e = tried;
                    else if (tried != null) {
                        raid.alive.remove(tried.getUUID());
                        tried.discard();
                    }
                }
                if (step <= close) break;
            }
            if (e == null) continue;
            if (withCaptain && id.equals(raid.raiders.captain()) && raid.captain == null) {
                raid.captain = e.getUUID();
                dressCaptain(e, raid.raiders);
            }
            raid.alive.add(e.getUUID());
            spawned++;
        }
        raid.waveSize = spawned;
        for (ServerPlayer p : members(level.getServer(), clan)) p.playNotifySound(SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 0.8f, 1.1f);
        Kingdoms.tell(level.getServer(), clan, Component.literal("Wave " + raid.wave + "/" + raid.waves + ": " + spawned + " raiders!").withStyle(ChatFormatting.RED));
    }

    @Nullable
    static Entity spawn(ServerLevel level, String id, BlockPos at, String clanId, Raid raid) {
        String theme = raid.raiders.theme();
        EntityType<?> type = EntityType.byString(id).orElse(null);
        if (type == null) return null;
        Entity e = type.create(level);
        if (e == null) return null;
        // the theme's own captain model and troop skins
        if (e instanceof RaidCaptain captain) captain.setVariant(theme);
        if (e instanceof RaidTrooper trooper) trooper.setVariant(theme);
        e.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, level.random.nextFloat() * 360f, 0);
        if (e instanceof Mob mob) {
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(at), MobSpawnType.EVENT, null);
            mob.setPersistenceRequired();
        }
        e.getPersistentData().putString(TAG, clanId);
        // listed before it joins: onEntityJoin turns away tagged raiders that aren't part of a live raid
        raid.alive.add(e.getUUID());
        level.addFreshEntity(e);
        return e;
    }

    /** The captain gets its name, weapon and extra health from raids.json (the Dread Reaver's scythe, ...). */
    static void dressCaptain(Entity e, RaidSettings.Raiders r) {
        if (!r.captainName().isEmpty()) {
            e.setCustomName(Component.literal(r.captainName()).withStyle(ChatFormatting.DARK_RED));
            e.setCustomNameVisible(true);
        }
        if (!(e instanceof Mob mob)) return;
        if (!r.captainHand().isEmpty()) {
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(r.captainHand()));
            mob.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(item));
            mob.setDropChance(net.minecraft.world.entity.EquipmentSlot.MAINHAND, 0f);
        }
        var hp = mob.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
        if (hp != null && r.captainHealth() > 1) {
            hp.setBaseValue(hp.getBaseValue() * r.captainHealth());
            mob.setHealth(mob.getMaxHealth());
        }
    }

    /** Every Statue in the kingdom wakes as a guardian of its theme (up to max_guardians). */
    static void wakeGuardians(ServerLevel level, Clan clan, Raid raid) {
        RaidSettings s = settings();
        int n = 0;
        for (Clan.PlacedModule m : clan.modules) {
            if (!m.module.equals("statue") || n >= s.maxGuardians()) continue;
            BlockPos c = KingdomStations.center(m);
            BlockPos at = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c.offset(2, 0, 0));
            if (!level.isLoaded(at)) continue;
            KingdomGuardian g = com.dominiontrademarketing.kingdomcore.registry.ModEntities.GUARDIAN.get().create(level);
            if (g == null) continue;
            g.setTheme(m.theme);
            g.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, level.random.nextFloat() * 360f, 0);
            var hp = g.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
            if (hp != null) hp.setBaseValue(s.guardianHealth(m.level));
            g.setHealth(g.getMaxHealth());
            g.setCustomName(Component.literal(s.guardianName(m.theme)).withStyle(ChatFormatting.AQUA));
            g.setCustomNameVisible(true);
            level.addFreshEntity(g);
            level.sendParticles(ParticleTypes.CLOUD, g.getX(), g.getY(1.0), g.getZ(), 12, 0.6, 1.0, 0.6, 0.02);
            raid.guardians.add(g.getUUID());
            n++;
        }
        // each Beast Roost's beast flies out of its nest
        int beasts = 0;
        for (Clan.PlacedModule m : clan.modules) {
            if (!m.module.equals("beast_roost")) continue;
            BlockPos nest = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, KingdomStations.center(m));
            if (!level.isLoaded(nest)) continue;
            RoostBeast b = com.dominiontrademarketing.kingdomcore.registry.ModEntities.ROOST_BEAST.get().create(level);
            if (b == null) continue;
            b.setVariant(m.theme);
            b.setHome(nest);
            b.moveTo(nest.getX() + 0.5, nest.getY() + 1, nest.getZ() + 0.5, level.random.nextFloat() * 360f, 0);
            var hp = b.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
            if (hp != null) hp.setBaseValue(30 + 20 * m.level);
            b.setHealth(b.getMaxHealth());
            b.setCustomName(Component.literal(RoostBeast.title(m.theme)).withStyle(ChatFormatting.AQUA));
            level.addFreshEntity(b);
            raid.guardians.add(b.getUUID());
            beasts++;
        }
        if (beasts > 0) Kingdoms.tell(level.getServer(), clan, Component.literal(beasts == 1 ? "The roost's beast takes wing!" : beasts + " roost beasts take wing!").withStyle(ChatFormatting.AQUA));
        if (n > 0) Kingdoms.tell(level.getServer(), clan, Component.literal(n == 1 ? "A Statue wakes to defend the kingdom!" : n + " Statues wake to defend the kingdom!").withStyle(ChatFormatting.AQUA));
    }

    /** Guards at home hit the nearest raider in range. */
    static void guardsShoot(ServerLevel level, Clan clan, Raid raid) {
        if (clan.unpaid) return;
        RaidSettings s = settings();
        for (Entity guard : ClanNpcs.entities(level, clan, "guard")) {
            LivingEntity best = null;
            double bestD = s.guardRange() * s.guardRange();
            for (UUID id : raid.alive) {
                Entity e = level.getEntity(id);
                if (!(e instanceof LivingEntity le) || !le.isAlive()) continue;
                double d = e.distanceToSqr(guard);
                if (d < bestD) {
                    bestD = d;
                    best = le;
                }
            }
            if (best == null) continue;
            guard.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, best.getEyePosition());
            best.hurt(level.damageSources().mobProjectile(guard, guard instanceof LivingEntity g ? g : null), s.guardDamage());
            // a line of sparks from the guard to the target
            var from = guard.getEyePosition();
            var to = best.getEyePosition();
            for (int i = 1; i <= 8; i++) {
                double f = i / 8.0;
                level.sendParticles(ParticleTypes.CRIT, from.x + (to.x - from.x) * f, from.y + (to.y - from.y) * f, from.z + (to.z - from.z) * f, 1, 0, 0, 0, 0);
            }
            level.playSound(null, guard.blockPosition(), SoundEvents.CROSSBOW_SHOOT, SoundSource.NEUTRAL, 0.6f, 1.2f);
        }
    }

    /** Ends a raid: rewards on a win, stock losses on a loss, and clears leftover raiders. */
    static void end(MinecraftServer server, Raid raid, @Nullable Clan clan, boolean won) {
        ACTIVE.remove(raid.clanId);
        raid.bar.removeAllPlayers();
        ServerLevel level = server.overworld();
        for (UUID id : raid.alive) {
            Entity e = level.getEntity(id);
            if (e != null) {
                level.sendParticles(ParticleTypes.POOF, e.getX(), e.getY(0.5), e.getZ(), 6, 0.3, 0.3, 0.3, 0.02);
                e.discard();
            }
        }
        raid.alive.clear();
        for (UUID id : raid.guardians) {
            Entity e = level.getEntity(id);
            if (e != null) {
                level.sendParticles(ParticleTypes.CLOUD, e.getX(), e.getY(0.5), e.getZ(), 10, 0.5, 0.8, 0.5, 0.02);
                e.discard();
            }
        }
        raid.guardians.clear();
        // the camp packs away (or, if its ground isn't loaded, as soon as it is)
        WarCamps.strike(level, raid.clanId, clan);
        if (clan == null) return;
        RaidSettings s = settings();
        clan.nextRaidAt = s.nextRaidAt(System.currentTimeMillis(), level.random.nextDouble());
        if (won) {
            clan.raidsWon++;
            long coins = s.winCoins(clan.tier);
            clan.bank += coins;
            int cap = Definitions.production().cap(clan.levelOf("storehouse"));
            Map<String, Integer> got = new LinkedHashMap<>();
            for (Map.Entry<String, Integer> l : raid.raiders.loot().entrySet()) {
                int have = clan.stock.getOrDefault(l.getKey(), 0);
                int add = Math.max(0, Math.min(l.getValue(), cap - have));
                if (add > 0) {
                    clan.stock.put(l.getKey(), have + add);
                    got.put(l.getKey(), add);
                }
            }
            for (ServerPlayer p : members(server, clan)) {
                ClientSync.raidBanner(p, true, "Victory!", "The " + raid.raiders.name() + " are beaten. +" + coins + " clan coins");
                p.playNotifySound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1f, 1f);
            }
            // like a village after a won raid: fireworks over the Heart
            celebrate(level, clan);
            Kingdoms.tell(server, clan, Component.literal("Victory! The " + raid.raiders.name() + " are beaten. +" + coins + " clan coins"
                    + (got.isEmpty() ? "" : " and " + Kingdoms.describe(got) + " for the stock") + ".").withStyle(ChatFormatting.GOLD));
        } else {
            clan.raidsLost++;
            Map<String, Integer> lost = s.losses(clan.stock);
            lost.forEach((k, v) -> {
                int left = clan.stock.getOrDefault(k, 0) - v;
                if (left > 0) clan.stock.put(k, left);
                else clan.stock.remove(k);
            });
            for (ServerPlayer p : members(server, clan)) {
                ClientSync.raidBanner(p, false, "Defeat", "The " + raid.raiders.name() + " carried off "
                        + (lost.isEmpty() ? "nothing" : Math.round(s.lossShare() * 100) + "% of the stock") + ". Nothing was destroyed.");
                p.playNotifySound(SoundEvents.PILLAGER_CELEBRATE, SoundSource.HOSTILE, 1f, 0.9f);
                p.playNotifySound(SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 0.6f, 0.8f);
            }
            Kingdoms.tell(server, clan, Component.literal("The siege is lost. The " + raid.raiders.name() + " carried off "
                    + (lost.isEmpty() ? "nothing (the stock was nearly empty)" : Math.round(s.lossShare() * 100) + "% of the clan stock")
                    + ". Nothing was destroyed. Hire Guards and build up to hold next time.").withStyle(ChatFormatting.RED));
        }
        KingdomData.get(server).setDirty();
    }

    /** Fireworks in the clan's colours over the Heart, a few at a time. */
    static void celebrate(ServerLevel level, Clan clan) {
        if (clan.heart == null || !level.isLoaded(clan.heart)) return;
        int[][] colours = {{0xFFD84A, 0xFFFFFF}, {0x3B6FE0, 0xFFD84A}, {0xE03B3B, 0xFFFFFF}};
        for (int i = 0; i < 5; i++) {
            int[] c = colours[i % colours.length];
            net.minecraft.world.item.component.FireworkExplosion boom = new net.minecraft.world.item.component.FireworkExplosion(
                    i % 2 == 0 ? net.minecraft.world.item.component.FireworkExplosion.Shape.LARGE_BALL : net.minecraft.world.item.component.FireworkExplosion.Shape.STAR,
                    it.unimi.dsi.fastutil.ints.IntList.of(c[0]), it.unimi.dsi.fastutil.ints.IntList.of(c[1]), true, i % 2 == 1);
            net.minecraft.world.item.ItemStack rocket = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.FIREWORK_ROCKET);
            rocket.set(net.minecraft.core.component.DataComponents.FIREWORKS, new net.minecraft.world.item.component.Fireworks(1 + i % 2, List.of(boom)));
            double x = clan.heart.getX() + 0.5 + (level.random.nextDouble() - 0.5) * 12;
            double z = clan.heart.getZ() + 0.5 + (level.random.nextDouble() - 0.5) * 12;
            level.addFreshEntity(new net.minecraft.world.entity.projectile.FireworkRocketEntity(level, x, clan.heart.getY() + 3, z, rocket));
        }
    }

    /** Leftover raiders from before a restart leave as they load. */
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        String clanId = event.getEntity().getPersistentData().getString(TAG);
        if (clanId.isEmpty()) return;
        Raid raid = ACTIVE.get(clanId);
        if (raid == null || !raid.alive.contains(event.getEntity().getUUID())) event.setCanceled(true);
    }

    // ------------------------------------------------------------ commands

    public static Component info(ServerPlayer player) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        RaidSettings s = settings();
        Raid raid = ACTIVE.get(clan.id);
        if (raid != null) return Chat.info("A siege is on: the " + raid.raiders.name() + ", wave " + raid.wave + " of " + raid.waves + ".");
        Clan.PlacedModule keep = clan.firstOf("keep");
        RaidSettings.Raiders r = s.raidersFor(keep == null ? "stone" : keep.theme);
        String who = r == null ? "Monsters" : "The " + r.name();
        StringBuilder sb = new StringBuilder(who + " besiege kingdoms about " + (int) s.perWeek() + " times a week, from "
                + com.dominiontrademarketing.kingdomcore.rules.KingdomTiers.name(s.minTier()) + " up, when " + s.minOnline()
                + "+ clan members are online and someone is home. Won " + clan.raidsWon + ", lost " + clan.raidsLost + ".");
        if (clan.nextRaidAt > 0) {
            long hours = (clan.nextRaidAt - System.currentTimeMillis()) / 3_600_000L;
            sb.append(hours > 0 ? " Scouts expect the next siege in about " + hours + " hours." : " Scouts say a siege is due: it comes once the clan is ready.");
        }
        return Chat.info(sb.toString());
    }

    /** Admin: start a raid on a clan now (with the warning). */
    public static Component adminStart(MinecraftServer server, String clanId) {
        Clan clan = KingdomData.get(server).clans().get(clanId);
        if (clan == null) return Chat.error("No clan " + clanId + ".");
        String problem = start(server, clan, false);
        return problem == null ? Chat.info("Siege started on " + clan.name + ".") : Chat.error(problem);
    }

    /** /kingdom admin raidstop: calls off every siege (no win, no loss; raiders, bar and camp go). For tests and stuck sieges. */
    public static Component adminStop(MinecraftServer server) {
        int n = 0;
        for (Raid raid : List.copyOf(ACTIVE.values())) {
            end(server, raid, null, false);
            n++;
        }
        return Chat.info("SIEGES_STOPPED " + n);
    }

    // ------------------------------------------------------------ self test

    @Nullable
    static Raid active(String clanId) {
        return ACTIVE.get(clanId);
    }

    public static void reset() {
        for (Raid r : ACTIVE.values()) r.bar.removeAllPlayers();
        ACTIVE.clear();
    }
}
