package com.dominiontrademarketing.kingdomcore.mount;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Mounts: own several, one is "active", and the whistle calls it from anywhere.
 *
 * <ul>
 *   <li>Whistle: the mount appears next to you and you are put straight on it. Whistle again (or step off and
 *       leave it for {@code leave_seconds}) and it goes home. It is never saved in the world, so it can't be
 *       lost, stolen or duplicated.</li>
 *   <li>Knocked out (0 health): it runs back to the Stable; whistle again after {@code recall_seconds}, for free, or pay
 *       {@code heal_cost} coins to revive it now (from anywhere).</li>
 *   <li>No whistling in a fight or inside dungeons.</li>
 * </ul>
 * Mounts come from data/kingdom_core/kingdom_mounts/*.json; numbers from kingdom_settings/mounts.json. All Draft.
 */
public final class Mounts {
    private static final DeferredRegister<EntityType<?>> ENTITY_TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, KingdomCore.MODID);

    /** The old vanilla-horse body (data files with model "horse"; the Stable's horses have their own models now). */
    public static final DeferredHolder<EntityType<?>, EntityType<MountEntity>> HORSE = ENTITY_TYPES.register("mount_horse",
            () -> EntityType.Builder.<MountEntity>of(MountEntity::new, MobCategory.MISC)
                    .sized(1.3964844f, 1.6f)
                    .eyeHeight(1.52f)
                    .passengerAttachments(1.44375f)
                    .clientTrackingRange(10)
                    .build("mount_horse"));

    /** GeckoLib mounts: model name to entity type (mount_&lt;model&gt;). Width, height and seat height from tools/mounts/make_mounts.py. */
    public static final Map<String, DeferredHolder<EntityType<?>, EntityType<GeoMountEntity>>> GEO = new LinkedHashMap<>();
    /** Beast Roost themes (RoostBeast's variants). */
    public static final java.util.List<String> ROOST_THEMES = java.util.List.of("stone", "dread", "sylvan", "dwarven", "arcane");
    /** The model/texture/animation name for a mount model: mount_&lt;model&gt; (tools/mounts/remodel_mounts.py). */
    public static String modelAsset(String model) {
        return "mount_" + model;
    }

    /** How much bigger than modelled each GeckoLib mount is drawn (the seat height includes it). Hitboxes stay at most
     * horse-sized (1.4 x 1.8) on purpose, so a big mount still fits where a horse would when whistled. */
    private static final Map<String, Float> SCALE = new java.util.HashMap<>();

    public static float renderScale(String model) {
        return SCALE.getOrDefault(model, 1f);
    }

    static {
        // seat = the saddle's top in the model (remodel_mounts.SEAT), in pixels before scaling
        geo("moss_wolf", 1.3f, 1.6f, 26, 1.2f);
        geo("thorn_boar", 1.4f, 1.6f, 25, 1.2f);
        geo("ridge_ram", 1.3f, 1.8f, 28, 1.15f);
        geo("dune_strider", 1.2f, 1.8f, 26, 1.15f);
        geo("ghost_stag", 1.4f, 1.8f, 32, 1.15f);
        geo("pale_dire_wolf", 1.4f, 1.8f, 26, 1.45f);
        geo("cinder_drake", 1.4f, 1.8f, 27, 1.6f);
        // clan Beast Roost flyers: Griffin, Moss Owl, Clockwork Hawk (feathered) and two dragons
        geo("roost_stone", 1.4f, 1.8f, 29, 1.35f);
        geo("roost_sylvan", 1.4f, 1.8f, 29, 1.35f);
        geo("roost_dwarven", 1.4f, 1.8f, 29, 1.35f);
        geo("roost_dread", 1.4f, 1.8f, 27, 1.6f);
        geo("roost_arcane", 1.4f, 1.8f, 27, 1.6f);
        // horses: one model each, a texture per coat (mount_<model>_<coat>.png)
        geo("trail_horse", 1.4f, 1.7f, 27, 1.0f);
        geo("swift_courser", 1.3f, 1.7f, 27, 1.0f);
        geo("war_charger", 1.4f, 1.8f, 27, 1.1f);
    }

    private static void geo(String model, float width, float height, int seatPixels, float scale) {
        String id = "mount_" + model;
        SCALE.put(model, scale);
        GEO.put(model, ENTITY_TYPES.register(id, () -> EntityType.Builder.<GeoMountEntity>of(GeoMountEntity::new, MobCategory.MISC)
                .sized(width, height)
                .eyeHeight(height * 0.85f)
                .passengerAttachments(seatPixels * scale / 16f)
                .clientTrackingRange(10)
                .build(id)));
    }

    private static Map<String, MountDefinition> mounts = Map.of();
    private static MountSettings settings = MountSettings.DEFAULTS;

    /** Owner to the mount entity they have out right now. */
    private static final Map<UUID, UUID> OUT = new HashMap<>();
    /**
     * The mount entity itself, per owner. Looking it up by id alone can miss a live mount for a moment (right after a long
     * teleport or fast travel its chunk isn't in the world's entity index yet), and a miss used to count as "gone": the
     * mount was dropped from OUT and then removed itself as a stray copy, a few seconds after answering the whistle.
     */
    private static final Map<UUID, MountEntity> LIVE = new HashMap<>();
    /** Owner to where they were a second ago while riding (for blocks ridden). */
    private static final Map<UUID, double[]> LAST_POS = new HashMap<>();

    private Mounts() {}

    public static void register(IEventBus modBus) {
        ENTITY_TYPES.register(modBus);
        modBus.addListener(Mounts::onAttributes);
        if (FMLEnvironment.dist.isClient()) com.dominiontrademarketing.kingdomcore.client.MountClient.init(modBus);
        IEventBus bus = NeoForge.EVENT_BUS;
        bus.addListener(Mounts::onAddReloadListeners);
        bus.addListener(MountCommands::register);
        bus.addListener(Mounts::onServerTick);
        bus.addListener(Mounts::onLogout);
        bus.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) syncRoost(p);
        });
        bus.addListener(Mounts::onEntityJoin);
        bus.addListener(Mounts::onServerStopped);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(HORSE.get(), MountEntity.createAttributes().build());
        GEO.values().forEach(t -> event.put(t.get(), MountEntity.createAttributes().build()));
    }

    /** Every mount, sorted by its "order". */
    public static Map<String, MountDefinition> all() {
        return mounts;
    }

    @Nullable
    public static MountDefinition get(String id) {
        return mounts.get(id);
    }

    public static MountSettings settings() {
        return settings;
    }

    // ------------------------------------------------------------ owning mounts

    /** Gives {@code player} a mount (first one owned becomes the active one). Returns false if they had it. */
    public static boolean give(ServerPlayer player, String mountId) {
        MountData data = MountData.get(player.server);
        MountData.Stable s = data.of(player.getUUID());
        MountDefinition def = get(mountId);
        if (def != null && !def.fromRoost().isEmpty()) s.given.add(mountId);   // an operator's gift outlives the clan check
        if (!s.owned.add(mountId)) return false;
        if (s.active.isEmpty() || get(s.active) == null) s.active = mountId;
        data.setDirty();
        return true;
    }

    public static MountData.Stable stable(ServerPlayer player) {
        return MountData.get(player.server).of(player.getUUID());
    }

    /** Seconds until a knocked-out mount can be called again (0 = ready). */
    public static int recoverySeconds(ServerPlayer player) {
        long left = stable(player).readyAt - player.server.overworld().getGameTime();
        return left <= 0 ? 0 : (int) ((left + 19) / 20);
    }

    // ------------------------------------------------------------ whistle

    /** The whistle key: get off and send the mount home if riding it, otherwise call the active mount. */
    public static Component whistle(ServerPlayer player) {
        syncRoost(player);
        MountEntity out = outFor(player);
        if (out != null && player.getVehicle() == out) {
            sendHome(player, true);
            return Chat.info("Your mount trots home.");
        }
        // it's standing close by: hop straight back on instead of calling a new one
        if (out != null && cantWhistle(player) == null && out.level() == player.level() && out.distanceTo(player) <= 16
                && player.startRiding(out, true)) {
            out.lastRidden = player.serverLevel().getGameTime();
            player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_FLUTE.value(), SoundSource.PLAYERS, 0.9f, 1.6f);
            return Component.literal("Back in the saddle.").withStyle(ChatFormatting.AQUA);
        }
        return summon(player);
    }

    /** Calls the active mount next to the player and puts them on it. */
    public static Component summon(ServerPlayer player) {
        MountData.Stable s = stable(player);
        MountDefinition def = get(s.active);
        if (def == null) {
            return Component.literal("You don't have a mount yet. The Stablemaster in town gives you a free Trail Horse: ")
                    .withStyle(ChatFormatting.YELLOW)
                    .append(Chat.button("Go to the Stable", "/stable", "Walk to the Stablemaster", ChatFormatting.GREEN));
        }
        String no = cantWhistle(player);
        if (no != null) return Chat.error(no);
        int wait = recoverySeconds(player);
        if (wait > 0) {
            return Chat.error("Your " + def.name() + " is still resting at the Stable. Ready in " + wait + "s for free, or revive it now for " + settings.healCost() + " coins (/kingdom mount heal).");
        }
        // already out: bring it over instead of making a second one
        MountEntity existing = outFor(player);
        if (existing != null) removeEntity(player.server, player.getUUID());
        ServerLevel level = player.serverLevel();
        MountEntity mount = entityTypeFor(def).create(level);
        if (mount == null) return Chat.error("Couldn't call your mount.");
        if (!placeNear(level, mount, player)) {
            return Chat.error("There's no room for your " + def.name() + " here. Step out into the open and whistle again.");
        }
        mount.setup(def, s.coat(def), player);
        MountProgress.apply(mount, def, s);
        mount.setHealth(mount.getMaxHealth());
        mount.summoned = true;
        mount.lastRidden = level.getGameTime();
        level.addFreshEntity(mount);
        OUT.put(player.getUUID(), mount.getUUID());
        LIVE.put(player.getUUID(), mount);
        player.startRiding(mount, true);
        level.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_FLUTE.value(), SoundSource.PLAYERS, 0.9f, 1.6f);
        level.playSound(null, player.blockPosition(), SoundEvents.HORSE_AMBIENT, SoundSource.NEUTRAL, 0.8f, 1.0f);
        level.sendParticles(ParticleTypes.POOF, mount.getX(), mount.getY() + 0.6, mount.getZ(), 12, 0.5, 0.4, 0.5, 0.02);
        return Component.literal("Your " + def.name() + " answers the whistle.").withStyle(ChatFormatting.AQUA);
    }

    /** Why the player can't whistle right now, or null if they can. */
    @Nullable
    public static String cantWhistle(ServerPlayer player) {
        if (player.isSpectator()) return "You can't call a mount as a spectator.";
        if (!player.isAlive()) return "You can't call a mount right now.";
        if (player.level().dimension() == DungeonManager.DUNGEON_DIMENSION || DungeonManager.isInRun(player.getUUID())) {
            return "Mounts can't come into dungeons.";
        }
        if (DungeonManager.inCombat(player)) return "You're in a fight. Your mount won't come until it's over.";
        if (player.isPassenger() && !(player.getVehicle() instanceof MountEntity m && m.isOwner(player))) return "Get off what you're riding first.";
        if (player.isSleeping()) return "You can't whistle in bed.";
        return null;
    }

    /**
     * Puts the mount where the player stands, or if that's too tight (a doorway, under a lamp, next to a tree), on the
     * nearest open spot within 3 blocks that has ground under it. The whistle then lifts the player onto it.
     */
    static boolean placeNear(ServerLevel level, MountEntity mount, ServerPlayer player) {
        float yaw = player.getYRot();
        if (fits(level, mount, player.getX(), player.getY(), player.getZ(), yaw, false)) return true;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};
        for (int r = 1; r <= 3; r++) {
            for (int dy : new int[] {0, 1, -1}) {
                for (int[] d : dirs) {
                    double x = Math.floor(player.getX()) + 0.5 + d[0] * r, z = Math.floor(player.getZ()) + 0.5 + d[1] * r;
                    if (fits(level, mount, x, Math.floor(player.getY()) + dy, z, yaw, true)) return true;
                }
            }
        }
        return false;
    }

    private static boolean fits(ServerLevel level, MountEntity mount, double x, double y, double z, float yaw, boolean needGround) {
        mount.moveTo(x, y, z, yaw, 0);
        mount.setYHeadRot(yaw);
        mount.setYBodyRot(yaw);
        if (!level.noCollision(mount, mount.getBoundingBox())) return false;
        if (!needGround) return true; // where the player stands: water is fine, mounts swim
        if (level.containsAnyLiquid(mount.getBoundingBox())) return false;
        BlockPos below = BlockPos.containing(x, y - 0.5, z);
        return !level.getBlockState(below).getCollisionShape(level, below).isEmpty();
    }

    /** Removes the player's mount (puts it "home"). */
    public static void sendHome(ServerPlayer player, boolean effects) {
        MountEntity m = outFor(player);
        if (m != null && effects && m.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.POOF, m.getX(), m.getY() + 0.6, m.getZ(), 10, 0.5, 0.4, 0.5, 0.02);
        }
        removeEntity(player.server, player.getUUID());
    }

    static EntityType<? extends MountEntity> entityTypeFor(MountDefinition def) {
        var geo = GEO.get(def.model());
        return geo != null ? geo.get() : HORSE.get();
    }

    static void onKnockedOut(MountEntity mount) {
        UUID ownerId = mount.getOwnerUUID();
        if (ownerId == null || !(mount.level() instanceof ServerLevel level)) return;
        MinecraftServer server = level.getServer();
        UUID current = OUT.get(ownerId);
        if (current == null || !current.equals(mount.getUUID())) return;
        OUT.remove(ownerId);
        MountData data = MountData.get(server);
        MountData.Stable s = data.of(ownerId);
        s.readyAt = server.overworld().getGameTime() + settings.recallSeconds() * 20L;
        data.setDirty();
        ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
        if (owner != null) {
            MountDefinition def = get(mount.mountId());
            String name = def != null ? def.name() : "mount";
            owner.sendSystemMessage(Chat.error("Your " + name + " was knocked out and limped back to the Stable. Whistle again in "
                    + settings.recallSeconds() + "s for free, or ")
                    .append(Chat.button("Revive now (" + settings.healCost() + " coins)", "/kingdom mount heal", "Ready to ride right away", ChatFormatting.GOLD)));
        }
    }

    // ------------------------------------------------------------ server tick: send idle mounts home, count blocks ridden

    private static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 20 != 0 || OUT.isEmpty()) return;
        long now = server.overworld().getGameTime();
        MountData data = null;
        for (UUID owner : new java.util.ArrayList<>(OUT.keySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(owner);
            MountEntity m = find(server, owner);
            if (player == null || m == null || !m.isAlive()) {
                if (m == null || !m.isAlive()) OUT.remove(owner);
                if (player == null) removeEntity(server, owner);
                LAST_POS.remove(owner);
                continue;
            }
            boolean riding = player.getVehicle() == m;
            if (m.level() != player.level() || (!riding && m.distanceToSqr(player) > settings.maxDistance() * settings.maxDistance())) {
                removeEntity(server, owner);
                continue;
            }
            if (!riding) {
                LAST_POS.remove(owner);
                if (shouldLeave(m, stable(player), now)) {
                    sendHome(player, true);
                    player.displayClientMessage(Chat.info("Your mount wandered home. Whistle to call it back."), true);
                }
                continue;
            }
            double[] last = LAST_POS.get(owner);
            if (last != null) {
                double dx = m.getX() - last[0], dz = m.getZ() - last[1];
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > 0.5 && d < 60) {
                    if (data == null) data = MountData.get(server);
                    MountData.Stable s = data.of(owner);
                    MountDefinition def = get(m.mountId());
                    int before = def != null ? MountProgress.level(s.ridden(def), settings) : 0;
                    s.ridden.merge(m.mountId(), Math.round(d), Long::sum);
                    data.setDirty();
                    if (def != null && MountProgress.level(s.ridden(def), settings) > before) levelUp(player, m, def, s);
                }
            }
            LAST_POS.put(owner, new double[] {m.getX(), m.getZ()});
        }
    }

    /**
     * Clan Beast Roost mounts: every member of a clan with a Roost at {@code roost_level} may ride that theme's beast.
     * They're lent, not owned: leaving the clan (or losing the Roost) takes them back. Run when the player whistles,
     * opens the journal and logs in.
     */
    public static void syncRoost(ServerPlayer player) {
        MountData data = MountData.get(player.server);
        MountData.Stable s = data.of(player.getUUID());
        var clan = com.dominiontrademarketing.kingdomcore.data.KingdomData.get(player.server).clanOf(player.getUUID());
        java.util.Set<String> themes = new java.util.HashSet<>();
        if (clan != null) {
            for (var m : clan.modules) {
                if (m.module.equals("beast_roost") && m.level >= settings.roostLevel()) themes.add(m.theme == null || m.theme.isEmpty() ? "stone" : m.theme);
            }
        }
        boolean changed = false;
        for (MountDefinition def : all().values()) {
            if (def.fromRoost().isEmpty()) continue;
            boolean may = themes.contains(def.fromRoost()) || s.given.contains(def.id());
            if (may && s.owned.add(def.id())) {
                changed = true;
                player.sendSystemMessage(Component.literal("Your clan's Beast Roost lends you its " + def.name() + "! " + def.about() + " ")
                        .withStyle(ChatFormatting.LIGHT_PURPLE)
                        .append(Chat.button("Ride it", "/kingdom mount choose " + def.id(), "Make the whistle call it", ChatFormatting.AQUA)));
            } else if (!may && s.owned.remove(def.id())) {
                changed = true;
                if (def.id().equals(s.active)) {
                    MountEntity out = outFor(player);
                    if (out != null && def.id().equals(out.mountId())) sendHome(player, true);
                    s.active = s.owned.isEmpty() ? "" : s.owned.iterator().next();
                }
                player.sendSystemMessage(Chat.info("The " + def.name() + " went back to your old clan's Roost."));
            }
        }
        if (changed) data.setDirty();
    }

    /**
     * A rare boss went down: everyone who helped gets the boss's mount (if one comes from it) the first time. Called
     * from RareBosses for each helper.
     */
    public static void onRareBossKilled(ServerPlayer player, String bossId) {
        for (MountDefinition def : all().values()) {
            if (!bossId.equals(def.fromBoss()) || stable(player).owned.contains(def.id())) continue;
            give(player, def.id());
            player.level().playSound(null, player.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.7f, 1.0f);
            player.sendSystemMessage(Component.literal("A " + def.name() + " has come to your Stable! " + def.about() + " ").withStyle(ChatFormatting.LIGHT_PURPLE)
                    .append(Chat.button("Ride it", "/kingdom mount choose " + def.id(), "Make the whistle call it", ChatFormatting.AQUA)));
        }
    }

    /** The mount just reached a new level from riding: a little fanfare, and the stats go up straight away. */
    static void levelUp(ServerPlayer player, MountEntity m, MountDefinition def, MountData.Stable s) {
        MountProgress.apply(m, def, s);
        int level = MountProgress.level(s.ridden(def), settings);
        player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6f, 1.4f);
        if (m.level() instanceof ServerLevel sl) sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, m.getX(), m.getY() + 1.0, m.getZ(), 14, 0.6, 0.5, 0.6, 0.02);
        String extra = level >= settings.maxLevel() ? " That's the top level!" : "";
        player.sendSystemMessage(Component.literal("Your " + def.name() + " reached level " + level + ": a little faster and tougher." + extra)
                .withStyle(ChatFormatting.GOLD));
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            removeEntity(player.server, player.getUUID());
            LAST_POS.remove(player.getUUID());
        }
    }

    /** A mount that wasn't called by the whistle (from an old save or a player's saved vehicle) never joins the world. */
    private static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof MountEntity m && !m.summoned && !event.getLevel().isClientSide()) event.setCanceled(true);
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        OUT.clear();
        LIVE.clear();
        LAST_POS.clear();
    }

    /** True when a mount nobody is riding should go home now: left alone for leave_seconds, unless the player set it to stay. */
    static boolean shouldLeave(MountEntity m, MountData.Stable s, long now) {
        return !s.stay && now - m.lastRidden >= settings.leaveSeconds() * 20L;
    }

    /** True if this is the one mount its owner has out. Any other copy (a leftover from a lost chunk, a glitch) goes away. */
    static boolean isCurrent(MountEntity m) {
        UUID owner = m.getOwnerUUID();
        return owner != null && m.getUUID().equals(OUT.get(owner));
    }

    /** The player's mount that is out right now, or null. */
    @Nullable
    public static MountEntity outFor(ServerPlayer player) {
        return find(player.server, player.getUUID());
    }

    @Nullable
    private static MountEntity find(MinecraftServer server, UUID owner) {
        UUID id = OUT.get(owner);
        if (id == null) {
            LIVE.remove(owner);
            return null;
        }
        MountEntity live = LIVE.get(owner);
        if (live != null && live.getUUID().equals(id) && !live.isRemoved()) return live;
        LIVE.remove(owner);
        for (ServerLevel level : server.getAllLevels()) {
            Entity e = level.getEntity(id);
            if (e instanceof MountEntity m) return m;
        }
        return null;
    }

    private static void removeEntity(MinecraftServer server, UUID owner) {
        MountEntity m = find(server, owner);
        OUT.remove(owner);
        if (m != null) {
            for (Entity rider : m.getPassengers()) rider.resetFallDistance();
            m.ejectPassengers();
            m.discard();
        }
    }

    /** Changes the coat of the mount that's out, if it's that mount. */
    static void refreshCoat(ServerPlayer player, MountDefinition def, String coat) {
        MountEntity m = outFor(player);
        if (m != null && def.id().equals(m.mountId())) m.setTexture(def.texture(coat));
    }

    // ------------------------------------------------------------ data files

    private static void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new JsonFolder("kingdom_mounts", files -> {
            Map<String, MountDefinition> loaded = new LinkedHashMap<>();
            files.forEach((id, json) -> {
                try {
                    loaded.put(id, MountDefinition.fromJson(id, json));
                } catch (RuntimeException ex) {
                    KingdomCore.LOGGER.error("Bad Kingdom Core mount file kingdom_mounts/{}: {}", id, ex.getMessage());
                }
            });
            Map<String, MountDefinition> sorted = new LinkedHashMap<>();
            loaded.values().stream().sorted(java.util.Comparator.comparingInt(MountDefinition::order).thenComparing(MountDefinition::id))
                    .forEach(d -> sorted.put(d.id(), d));
            mounts = Collections.unmodifiableMap(sorted);
            KingdomCore.LOGGER.info("Kingdom Core loaded {} mounts: {}", mounts.size(), mounts.keySet());
        }));
        event.addListener(new JsonFolder("kingdom_settings", files -> {
            JsonObject m = files.get("mounts");
            settings = m != null ? MountSettings.fromJson(m) : MountSettings.DEFAULTS;
        }));
    }

    /** Reads every JSON file in a data folder (all namespaces), file name (path) to object. Bad files are logged and skipped. */
    private static final class JsonFolder extends SimpleJsonResourceReloadListener {
        private final String folder;
        private final java.util.function.Consumer<Map<String, JsonObject>> sink;

        JsonFolder(String folder, java.util.function.Consumer<Map<String, JsonObject>> sink) {
            super(new Gson(), folder);
            this.folder = folder;
            this.sink = sink;
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager resourceManager, ProfilerFiller profiler) {
            Map<String, JsonObject> out = new LinkedHashMap<>();
            for (Map.Entry<ResourceLocation, JsonElement> e : new TreeMap<>(files).entrySet()) {
                if (!e.getValue().isJsonObject()) continue;
                out.put(e.getKey().getPath(), e.getValue().getAsJsonObject());
            }
            try {
                sink.accept(out);
            } catch (RuntimeException ex) {
                KingdomCore.LOGGER.error("Bad Kingdom Core mount file in {}: {}", folder, ex.getMessage());
            }
        }
    }
}
