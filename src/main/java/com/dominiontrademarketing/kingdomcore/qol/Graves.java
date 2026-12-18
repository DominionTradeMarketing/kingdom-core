package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.KingdomData.Grave;
import com.dominiontrademarketing.kingdomcore.rules.KeepGear;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * Death graves (Draft): when a player dies outside a dungeon, everything they don't keep (KeepGear keeps weapons and
 * equipment) goes into a grave where they fell, with the experience they would have dropped. Nothing despawns and
 * nobody else can take it. On respawn they get a Grave Compass and the HUD arrow points the way. Right-click the
 * grave to get everything back in the same slots. The loot pouch is never lost, so it isn't in the grave.
 */
public final class Graves {
    static final String COMPASS_TAG = "kingdom_grave";
    /** Player to the grave made at their last death, so the experience dropped a moment later goes in it too. */
    private static final Map<UUID, Integer> LAST_GRAVE = new HashMap<>();

    private Graves() {}

    public static void reset() {
        LAST_GRAVE.clear();
    }

    // ------------------------------------------------------------ dying

    /** Runs last (after KeepGear took the gear out), before vanilla drops what's left. */
    public static void onDeath(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) return;
        ServerLevel level = player.serverLevel();
        if (level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) return;
        Grave grave = bury(player, level, player.blockPosition());
        if (grave != null) LAST_GRAVE.put(player.getUUID(), grave.id);
    }

    /** Moves the player's remaining items into a new grave near {@code at}. Null if there was nothing to keep. */
    @Nullable
    static Grave bury(ServerPlayer player, ServerLevel level, BlockPos at) {
        Inventory inv = player.getInventory();
        ListTag items = new ListTag();
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty()) continue;
            if (EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_EQUIPMENT_DROP)) continue; // vanishes as usual
            CompoundTag t = new CompoundTag();
            t.putInt("Slot", i);
            t.put("Item", stack.save(player.registryAccess()));
            items.add(t);
            slots.add(i);
        }
        if (items.isEmpty()) return null;
        BlockPos spot = spot(level, at);
        if (spot == null) return null; // nowhere to put it: items drop as normal
        KingdomData data = KingdomData.get(player.server);
        Grave grave = new Grave(data.nextGraveId(), player.getUUID(), player.getGameProfile().getName(),
                GlobalPos.of(level.dimension(), spot), items, 0, System.currentTimeMillis());
        data.graves().put(grave.id, grave);
        data.setDirty();
        for (int i : slots) inv.setItem(i, ItemStack.EMPTY);
        Direction facing = player.getDirection().getOpposite();
        level.setBlock(spot, QolBlocks.GRAVE.get().defaultBlockState().setValue(GraveBlock.FACING, facing), 3);
        KingdomCore.LOGGER.info("{} died: {} stacks in grave {} at {} {}", grave.ownerName, items.size(), grave.id,
                level.dimension().location(), spot.toShortString());
        return grave;
    }

    /** The XP a dying player drops goes into their new grave instead. */
    public static void onExperienceDrop(LivingExperienceDropEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Integer id = LAST_GRAVE.get(player.getUUID());
        if (id == null) return;
        KingdomData data = KingdomData.get(player.server);
        Grave grave = data.graves().get(id);
        if (grave == null || System.currentTimeMillis() - grave.createdAt > 10_000) return;
        grave.xp += Math.max(0, event.getDroppedExperience());
        data.setDirty();
        event.setDroppedExperience(0);
    }

    /** A free spot near where the player fell: air, a plant or water, not lava, inside the world. */
    @Nullable
    static BlockPos spot(ServerLevel level, BlockPos at) {
        int minY = level.getMinBuildHeight() + 1;
        int maxY = level.getMaxBuildHeight() - 2;
        BlockPos start;
        if (at.getY() < minY) {
            // fell out of the world: put it at the top of the ground straight above, or at spawn
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ());
            start = top > minY ? new BlockPos(at.getX(), top, at.getZ())
                    : level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, level.getSharedSpawnPos());
        } else {
            start = new BlockPos(at.getX(), Mth.clamp(at.getY(), minY, maxY), at.getZ());
        }
        for (int dy = 0; dy <= 16; dy++) {
            for (int r = 0; r <= 2; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        BlockPos p = start.offset(dx, dy, dz);
                        if (p.getY() > maxY) continue;
                        if (free(level, p)) return p;
                    }
                }
            }
        }
        return null;
    }

    private static boolean free(ServerLevel level, BlockPos p) {
        if (!level.getWorldBorder().isWithinBounds(p)) return false;
        BlockState s = level.getBlockState(p);
        if (s.is(QolBlocks.GRAVE.get())) return false;
        if (s.getFluidState().is(Fluids.LAVA) || s.getFluidState().is(Fluids.FLOWING_LAVA)) return false;
        if (s.isAir() || s.canBeReplaced()) return true;
        return false;
    }

    // ------------------------------------------------------------ respawn

    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.isEndConquered() || !(event.getEntity() instanceof ServerPlayer player)) return;
        Integer id = LAST_GRAVE.remove(player.getUUID());
        if (id == null) return;
        Tips.trigger(player, "death");
        Grave grave = KingdomData.get(player.server).graves().get(id);
        if (grave == null) return;
        giveCompass(player, grave);
        BlockPos p = grave.pos.pos();
        // One short line (play test 2026-12-17: long death messages covered the HUD); the compass and arrow do the rest.
        player.sendSystemMessage(Component.literal("Your items are in a grave at " + p.getX() + " " + p.getY() + " " + p.getZ()
                + where(player, grave) + ". Follow the arrow.").withStyle(ChatFormatting.AQUA));
    }

    private static String where(ServerPlayer player, Grave grave) {
        if (grave.pos.dimension().equals(player.level().dimension())) return "";
        String dim = grave.pos.dimension().location().getPath().replace('_', ' ');
        return " (in the " + dim + ")";
    }

    static void giveCompass(ServerPlayer player, Grave grave) {
        ItemStack c = new ItemStack(Items.COMPASS);
        c.set(DataComponents.LODESTONE_TRACKER, new LodestoneTracker(Optional.of(grave.pos), false));
        c.set(DataComponents.CUSTOM_NAME, Component.literal("Grave Compass").withStyle(st -> st.withItalic(false).withColor(ChatFormatting.AQUA)));
        BlockPos p = grave.pos.pos();
        c.set(DataComponents.LORE, new ItemLore(List.of(
                Component.literal("Points to your grave at " + p.getX() + " " + p.getY() + " " + p.getZ()).withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GRAY)),
                Component.literal("Disappears when you open it").withStyle(st -> st.withItalic(false).withColor(ChatFormatting.DARK_GRAY)))));
        CustomData.update(DataComponents.CUSTOM_DATA, c, t -> t.putInt(COMPASS_TAG, grave.id));
        if (!player.getInventory().add(c)) player.drop(c, false);
    }

    /** Takes the compasses for one grave out of the player's inventory. */
    static int removeCompasses(ServerPlayer player, int graveId) {
        Inventory inv = player.getInventory();
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.is(Items.COMPASS)) continue;
            CustomData cd = s.get(DataComponents.CUSTOM_DATA);
            if (cd != null && cd.copyTag().getInt(COMPASS_TAG) == graveId && cd.copyTag().contains(COMPASS_TAG)) {
                inv.setItem(i, ItemStack.EMPTY);
                n++;
            }
        }
        return n;
    }

    // ------------------------------------------------------------ opening

    /** Right-click a grave. Runs before land protection, so a grave in town opens too. */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().getBlockState(event.getPos()).is(QolBlocks.GRAVE.get())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (event.getEntity() instanceof ServerPlayer player && event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND) {
            player.sendSystemMessage(open(player, event.getPos()));
        }
    }

    /** Graves can't be broken (not even in creative), only opened. */
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!event.getState().is(QolBlocks.GRAVE.get())) return;
        event.setCanceled(true);
        if (event.getPlayer() instanceof ServerPlayer p) p.displayClientMessage(Chat.info("Right-click a grave to open it."), true);
    }

    @Nullable
    static Grave at(MinecraftServer server, ServerLevel level, BlockPos pos) {
        for (Grave g : KingdomData.get(server).graves().values()) {
            if (g.pos.dimension().equals(level.dimension()) && g.pos.pos().equals(pos)) return g;
        }
        return null;
    }

    /** Opens the grave at {@code pos}: its owner (or an operator) gets everything back. */
    public static Component open(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        Grave grave = at(player.server, level, pos);
        if (grave == null) {
            if (level.getBlockState(pos).is(QolBlocks.GRAVE.get())) level.removeBlock(pos, false);
            return Chat.info("This grave is empty.");
        }
        if (!grave.owner.equals(player.getUUID()) && !player.hasPermissions(2)) {
            return Chat.error("This is " + grave.ownerName + "'s grave. Only they can open it.");
        }
        int stacks = KeepGear.restore(player, grave.items);
        if (grave.xp > 0) player.giveExperiencePoints(grave.xp);
        KingdomData data = KingdomData.get(player.server);
        data.graves().remove(grave.id);
        data.setDirty();
        level.removeBlock(pos, false);
        removeCompasses(player, grave.id);
        level.playSound(null, pos, SoundEvents.ENDER_CHEST_OPEN, SoundSource.PLAYERS, 0.7f, 0.9f);
        level.playSound(null, pos, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.4f, 1.6f);
        level.sendParticles(ParticleTypes.SOUL, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5, 14, 0.3, 0.4, 0.3, 0.02);
        MutableComponent msg = Component.literal("You got your things back (" + stacks + (stacks == 1 ? " stack" : " stacks")
                + (grave.xp > 0 ? " and " + grave.xp + " XP" : "") + ").").withStyle(ChatFormatting.GREEN);
        if (!grave.owner.equals(player.getUUID())) msg = Component.literal("Opened " + grave.ownerName + "'s grave (operator). ").withStyle(ChatFormatting.YELLOW).append(msg);
        return msg;
    }

    // ------------------------------------------------------------ HUD and lists

    /** The player's grave to point the HUD at: the nearest one in this dimension, else any. */
    @Nullable
    public static Grave nearest(ServerPlayer player) {
        Grave best = null;
        double bestD = Double.MAX_VALUE;
        for (Grave g : KingdomData.get(player.server).graves().values()) {
            if (!g.owner.equals(player.getUUID())) continue;
            double d = g.pos.dimension().equals(player.level().dimension())
                    ? g.pos.pos().distSqr(player.blockPosition()) : 1e15 + g.id;
            if (d < bestD) {
                bestD = d;
                best = g;
            }
        }
        return best;
    }

    public static Component list(ServerPlayer player, boolean everyone) {
        MutableComponent out = Component.literal(everyone ? "Graves:" : "Your graves:").withStyle(ChatFormatting.GOLD);
        int n = 0;
        for (Grave g : KingdomData.get(player.server).graves().values()) {
            if (!everyone && !g.owner.equals(player.getUUID())) continue;
            BlockPos p = g.pos.pos();
            out.append(Component.literal("\n  " + (everyone ? g.ownerName + ": " : "") + p.getX() + " " + p.getY() + " " + p.getZ()
                    + " in " + g.pos.dimension().location() + " (" + g.items.size() + " stacks)").withStyle(ChatFormatting.GRAY));
            n++;
        }
        if (n == 0) return Chat.info(everyone ? "No graves." : "You have no graves. Nothing is waiting for you.");
        return out;
    }

    /** A new Grave Compass for the player's nearest grave (if they lost the first one). */
    public static Component compass(ServerPlayer player) {
        Grave g = nearest(player);
        if (g == null) return Chat.info("You have no graves.");
        removeCompasses(player, g.id);
        giveCompass(player, g);
        return Chat.info("Here's a new Grave Compass.");
    }

    // ------------------------------------------------------------ boot check

    /**
     * Fake players: a death puts the plain items (not the gear) and the XP in a grave, a stranger can't open it,
     * the owner gets every item back in the same slot, and the grave and compass go away.
     */
    public static String selfTest(ServerPlayer owner, ServerPlayer stranger) {
        List<String> bad = new ArrayList<>();
        Inventory inv = owner.getInventory();
        inv.clearContent();
        inv.setItem(0, new ItemStack(Items.IRON_SWORD));
        inv.setItem(5, new ItemStack(Items.TORCH, 20));
        inv.setItem(9, new ItemStack(Items.OAK_LOG, 33));
        inv.setItem(Inventory.INVENTORY_SIZE + 2, new ItemStack(Items.IRON_CHESTPLATE));
        ServerLevel level = owner.serverLevel();
        LivingDeathEvent death = new LivingDeathEvent(owner, owner.damageSources().generic());
        KeepGear.onDeath(death);
        int before = KingdomData.get(owner.server).graves().size();
        onDeath(death);
        Integer id = LAST_GRAVE.get(owner.getUUID());
        Grave grave = id == null ? null : KingdomData.get(owner.server).graves().get(id);
        if (grave == null || KingdomData.get(owner.server).graves().size() != before + 1) {
            bad.add("no grave made");
        } else {
            if (grave.items.size() != 2) bad.add("grave holds " + grave.items.size() + " stacks, expected 2 (torches, logs)");
            for (int i = 0; i < inv.getContainerSize(); i++) if (!inv.getItem(i).isEmpty()) bad.add("left in slot " + i + ": " + inv.getItem(i));
            if (!level.getBlockState(grave.pos.pos()).is(QolBlocks.GRAVE.get())) bad.add("no grave block at " + grave.pos.pos().toShortString());
            LivingExperienceDropEvent xp = new LivingExperienceDropEvent(owner, null, 14);
            onExperienceDrop(xp);
            if (xp.getDroppedExperience() != 0 || grave.xp != 14) bad.add("XP not in the grave: dropped " + xp.getDroppedExperience() + ", grave " + grave.xp);
            // the gear comes back first (as on a real respawn: the clone step runs before the respawn event)
            CompoundTag persisted = owner.getPersistentData().getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
            KeepGear.restore(owner, persisted.getList("kingdom_core_kept_gear", net.minecraft.nbt.Tag.TAG_COMPOUND));
            persisted.remove("kingdom_core_kept_gear");
            owner.getPersistentData().put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG, persisted);
            // respawn: the compass
            onRespawn(new PlayerEvent.PlayerRespawnEvent(owner, false));
            boolean compass = false;
            for (int i = 0; i < inv.getContainerSize(); i++) {
                CustomData cd = inv.getItem(i).get(DataComponents.CUSTOM_DATA);
                if (cd != null && cd.copyTag().getInt(COMPASS_TAG) == grave.id) compass = true;
            }
            if (!compass) bad.add("no Grave Compass on respawn");
            if (nearest(owner) == null || nearest(owner).id != grave.id) bad.add("HUD doesn't point at the grave");
            // a stranger can't open it
            boolean op = stranger.hasPermissions(2);
            if (!op) {
                open(stranger, grave.pos.pos());
                if (!KingdomData.get(owner.server).graves().containsKey(grave.id)) bad.add("a stranger opened the grave");
            }
            // the owner opens it
            int levelBefore = owner.totalExperience;
            Component msg = open(owner, grave.pos.pos());
            if (KingdomData.get(owner.server).graves().containsKey(grave.id)) bad.add("owner couldn't open: " + msg.getString());
            if (!inv.getItem(5).is(Items.TORCH) || inv.getItem(5).getCount() != 20) bad.add("torches not back in slot 5");
            if (!inv.getItem(9).is(Items.OAK_LOG) || inv.getItem(9).getCount() != 33) bad.add("logs not back in slot 9");
            if (!inv.getItem(0).is(Items.IRON_SWORD)) bad.add("sword (kept gear) not back");
            if (owner.totalExperience - levelBefore != 14) bad.add("XP back " + (owner.totalExperience - levelBefore) + " of 14");
            if (level.getBlockState(grave.pos.pos()).is(QolBlocks.GRAVE.get())) bad.add("grave block still there");
            for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).is(Items.COMPASS)) bad.add("compass not taken back");
        }
        // nothing to keep: no grave
        inv.clearContent();
        int count = KingdomData.get(owner.server).graves().size();
        onDeath(new LivingDeathEvent(owner, owner.damageSources().generic()));
        if (KingdomData.get(owner.server).graves().size() != count) bad.add("empty inventory made a grave");
        LAST_GRAVE.remove(owner.getUUID());
        // a fall into the void still finds ground
        BlockPos below = new BlockPos(owner.getBlockX(), level.getMinBuildHeight() - 20, owner.getBlockZ());
        BlockPos s = spot(level, below);
        if (s == null || s.getY() < level.getMinBuildHeight()) bad.add("no grave spot after a fall into the void");
        inv.clearContent();
        return bad.isEmpty() ? "OK" : "FAIL " + bad;
    }
}
