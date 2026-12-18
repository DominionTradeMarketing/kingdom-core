package com.dominiontrademarketing.kingdomcore.land;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.rules.Area;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.item.ArmorStandItem;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.EndCrystalItem;
import net.minecraft.world.item.FireChargeItem;
import net.minecraft.world.item.FlintAndSteelItem;
import net.minecraft.world.item.HangingEntityItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.MinecartItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.CartographyTableBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.GrindstoneBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.LoomBlock;
import net.minecraft.world.level.block.StonecutterBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

/**
 * Land protection. Two kinds of protected land:
 * <ul>
 * <li><b>Protected zones</b>: the town, the spawn area, every boss gate, the dungeon dimension and any zone an admin adds.
 * Nobody can change them or claim them (admins can with /kingdom admin protect bypass).</li>
 * <li><b>Kingdom land</b>: the square of cells around a clan's Kingdom Heart. Only that clan's members can change it.
 * This is the only way to claim land; there is no free-form claiming anywhere else.</li>
 * </ul>
 * Everywhere else is open wild land.
 */
public final class Land {
    public static final int SPAWN_RADIUS = 32;
    public static final int GATE_RADIUS = 16;
    /** Extra protected border around the town's footprint. */
    public static final int TOWN_MARGIN = 8;

    private static final Set<UUID> BYPASS = new HashSet<>();
    private static final Map<UUID, String> LAST_PLACE = new HashMap<>();
    private static final Map<UUID, Long> LAST_WARNING = new HashMap<>();

    private Land() {}

    /**
     * Who owns a spot. {@code clan} is null for a protected zone.
     * {@code containersOk} lets players open chests there (the dungeon loot chest).
     */
    public record Owner(String label, @Nullable Clan clan, boolean containersOk) {}

    /** Every protected zone by name, worked out fresh: saved zones, spawn and boss gates. */
    public static Map<String, Area> protectedZones(MinecraftServer server) {
        KingdomData data = KingdomData.get(server);
        Map<String, Area> out = new LinkedHashMap<>(data.zones());
        BlockPos spawn = server.overworld().getSharedSpawnPos();
        out.put("spawn", Area.around(Area.OVERWORLD, spawn.getX(), spawn.getZ(), SPAWN_RADIUS));
        for (Map.Entry<String, GlobalPos> g : data.gates().entrySet()) {
            BlockPos p = g.getValue().pos();
            out.put(g.getKey() + " boss gate", Area.around(g.getValue().dimension().location().toString(), p.getX(), p.getZ(), GATE_RADIUS));
        }
        return out;
    }

    /** Who owns this spot, or null for open wild land. */
    @Nullable
    public static Owner ownerAt(MinecraftServer server, ResourceKey<Level> dimension, BlockPos pos) {
        if (dimension.equals(DungeonManager.DUNGEON_DIMENSION)) return new Owner("the dungeons", null, true);
        String dim = dimension.location().toString();
        for (Map.Entry<String, Area> z : protectedZones(server).entrySet()) {
            if (z.getValue().contains(dim, pos.getX(), pos.getZ())) return new Owner(zoneLabel(z.getKey()), null, false);
        }
        for (Clan c : KingdomData.get(server).clans().values()) {
            Area t = c.walledLand();
            if (t != null && t.contains(dim, pos.getX(), pos.getZ())) return new Owner("the kingdom of " + c.name, c, false);
        }
        return null;
    }

    public static String zoneLabel(String zone) {
        return zone.equals("town") || zone.equals("spawn") ? "the " + zone : zone;
    }

    /** Boot check only: this player may break blocks anywhere (mining test at spawn). Null in play. */
    public static volatile java.util.UUID testEditor = null;

    /** True if this player may change blocks at pos. */
    public static boolean mayEdit(ServerPlayer player, BlockPos pos) {
        if (isBypassing(player) || player.getUUID().equals(testEditor)) return true;
        if (isHeart(player.server, player.level().dimension(), pos)) return false;
        Owner o = ownerAt(player.server, player.level().dimension(), pos);
        return o == null || (o.clan() != null && o.clan().members.contains(player.getUUID()));
    }

    private static boolean mayOpenContainers(ServerPlayer player, BlockPos pos) {
        if (mayEdit(player, pos)) return true;
        Owner o = ownerAt(player.server, player.level().dimension(), pos);
        return o != null && o.containersOk();
    }

    public static boolean isBypassing(ServerPlayer player) {
        return BYPASS.contains(player.getUUID()) && player.hasPermissions(2);
    }

    /** Turns admin bypass on or off for this player. Returns the new state. */
    public static boolean toggleBypass(ServerPlayer player) {
        if (BYPASS.remove(player.getUUID())) return false;
        BYPASS.add(player.getUUID());
        return true;
    }

    private static boolean isHeart(MinecraftServer server, ResourceKey<Level> dimension, BlockPos pos) {
        String dim = dimension.location().toString();
        for (Clan c : KingdomData.get(server).clans().values()) {
            if (c.heart != null && c.heart.equals(pos) && c.heartDim.equals(dim)) return true;
        }
        return false;
    }

    private static void warn(ServerPlayer player, BlockPos pos) {
        long now = player.server.overworld().getGameTime();
        Long last = LAST_WARNING.get(player.getUUID());
        if (last != null && now - last < 20) return;
        LAST_WARNING.put(player.getUUID(), now);
        Owner o = ownerAt(player.server, player.level().dimension(), pos);
        String what = isHeart(player.server, player.level().dimension(), pos) ? "That's a Kingdom Heart. It can't be broken."
                : o == null ? "You can't do that here."
                : o.clan() != null ? "This land belongs to " + o.label() + "."
                : "This is " + o.label() + ". It's protected.";
        player.displayClientMessage(Component.literal(what).withStyle(ChatFormatting.RED), true);
    }

    // ---- events ----

    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof ServerPlayer p && !mayEdit(p, event.getPos())) {
            event.setCanceled(true);
            warn(p, event.getPos());
        }
    }

    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !mayEdit(p, event.getPos())) {
            event.setCanceled(true);
            warn(p, event.getPos());
        }
    }

    public static void onTrample(BlockEvent.FarmlandTrampleEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Entity e = event.getEntity();
        if (e instanceof ServerPlayer p ? !mayEdit(p, event.getPos()) : ownerAt(level.getServer(), level.dimension(), event.getPos()) != null) {
            event.setCanceled(true);
        }
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        BlockPos pos = event.getPos();
        Direction face = event.getFace();
        BlockPos next = face == null ? pos : pos.relative(face);
        if (mayEdit(p, pos) && mayEdit(p, next)) return;
        boolean warned = false;
        if (isRisky(event.getItemStack().getItem())) {
            event.setUseItem(TriState.FALSE);
            warned = true;
        }
        Block block = p.level().getBlockState(pos).getBlock();
        BlockEntity be = p.level().getBlockEntity(pos);
        if (be != null ? !mayOpenContainers(p, pos) : !isHarmlessToUse(block)) {
            event.setUseBlock(TriState.FALSE);
            if (be != null) warned = true;
        }
        if (warned) warn(p, pos);
    }

    /** Buckets aimed at water or lava, which don't always hit a block. */
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !(event.getItemStack().getItem() instanceof BucketItem)) return;
        HitResult hit = p.pick(p.blockInteractionRange(), 1.0F, true);
        if (!(hit instanceof BlockHitResult bh) || hit.getType() != HitResult.Type.BLOCK) return;
        BlockPos pos = bh.getBlockPos();
        if (!mayEdit(p, pos) || !mayEdit(p, pos.relative(bh.getDirection()))) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
            warn(p, pos);
        }
    }

    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getEntity() instanceof ServerPlayer p && isProp(event.getTarget()) && !mayEdit(p, event.getTarget().blockPosition())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
            warn(p, event.getTarget().blockPosition());
        }
    }

    public static void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.getEntity() instanceof ServerPlayer p && isProp(event.getTarget()) && !mayEdit(p, event.getTarget().blockPosition())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        }
    }

    /** Stops hitting townsfolk, animals, item frames and armor stands on protected land. Monsters and players are fair game. */
    public static void onAttack(AttackEntityEvent event) {
        Entity target = event.getTarget();
        if (event.getEntity() instanceof ServerPlayer p && isSafe(target) && !mayEdit(p, target.blockPosition())) {
            event.setCanceled(true);
            warn(p, target.blockPosition());
        }
    }

    /** Same as {@link #onAttack} for arrows, spells and other ranged hits. */
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity target = event.getEntity();
        if (event.getSource().getEntity() instanceof ServerPlayer p && p != target && isSafe(target) && !mayEdit(p, target.blockPosition())) {
            event.setCanceled(true);
        }
    }

    /** Explosions never break blocks or props on protected or kingdom land (raids destroy nothing). */
    public static void onExplosion(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        MinecraftServer server = level.getServer();
        ResourceKey<Level> dim = level.dimension();
        event.getAffectedBlocks().removeIf(pos -> ownerAt(server, dim, pos) != null);
        event.getAffectedEntities().removeIf(e -> isSafe(e) && ownerAt(server, dim, e.blockPosition()) != null);
    }

    /**
     * Things protected land keeps players from hitting: townsfolk, animals and props. Monsters and players are fair
     * game, and so are projectiles (hitting one only knocks it back, which is how you beat the Lich: play test
     * 2026-12-18 "i cant hit back the lich orbs"), parts of a monster (the Naga's body, the Hydra's heads, the Snow
     * Queen's ice shields) and the Training Yard dummies, which are there to be hit on town land.
     */
    static boolean isSafe(Entity e) {
        if (e instanceof net.minecraft.world.entity.projectile.Projectile) return false;
        if (e instanceof net.neoforged.neoforge.entity.PartEntity<?> part) return isSafe(part.getParent());
        return !(e instanceof Enemy) && !(e instanceof Player)
                && !(e instanceof com.dominiontrademarketing.kingdomcore.town.TrainingDummy);
    }

    private static boolean isProp(Entity e) {
        return e instanceof ArmorStand || e instanceof HangingEntity || e instanceof ContainerEntity;
    }

    /** Items that change the world when used on a block, other than placing a block (which has its own check). */
    private static boolean isRisky(Item item) {
        return item instanceof BucketItem || item instanceof FlintAndSteelItem || item instanceof FireChargeItem
                || item instanceof BoneMealItem || item instanceof HoeItem || item instanceof ShovelItem || item instanceof AxeItem
                || item instanceof ArmorStandItem || item instanceof HangingEntityItem || item instanceof SpawnEggItem
                || item instanceof MinecartItem || item instanceof EndCrystalItem;
    }

    /** Blocks anyone may use on protected land: doors, buttons and work stations with no storage. */
    private static boolean isHarmlessToUse(Block b) {
        return b instanceof DoorBlock || b instanceof TrapDoorBlock || b instanceof FenceGateBlock || b instanceof ButtonBlock
                || b instanceof LeverBlock || b instanceof CraftingTableBlock || b instanceof EnchantingTableBlock
                || b instanceof AnvilBlock || b instanceof GrindstoneBlock || b instanceof StonecutterBlock || b instanceof LoomBlock
                || b instanceof CartographyTableBlock || b instanceof BellBlock || b instanceof BedBlock;
    }

    // ---- "you are entering" messages ----

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.level().dimension().equals(DungeonManager.DUNGEON_DIMENSION)) {
                LAST_PLACE.remove(p.getUUID());
                continue;
            }
            Owner o = ownerAt(server, p.level().dimension(), p.blockPosition());
            String label = o == null ? "" : o.label();
            String last = LAST_PLACE.put(p.getUUID(), label);
            if (last == null || last.equals(label)) continue;
            Component msg;
            if (o == null) {
                msg = Component.literal("Wild lands").withStyle(ChatFormatting.GRAY);
            } else if (o.clan() != null) {
                boolean mine = o.clan().members.contains(p.getUUID());
                msg = Component.literal("Entering the kingdom of " + o.clan().name + (mine ? " (yours)" : ""))
                        .withStyle(mine ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
            } else {
                String name = o.label();
                msg = Component.literal("Entering " + name + " (protected)").withStyle(ChatFormatting.AQUA);
            }
            p.displayClientMessage(msg, true);
        }
    }

    public static void forget(UUID player) {
        LAST_PLACE.remove(player);
        LAST_WARNING.remove(player);
    }

    public static void reset() {
        BYPASS.clear();
        LAST_PLACE.clear();
        LAST_WARNING.clear();
    }
}
