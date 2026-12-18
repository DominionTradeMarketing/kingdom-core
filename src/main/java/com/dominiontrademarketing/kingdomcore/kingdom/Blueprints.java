package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.dominiontrademarketing.kingdomcore.rules.ModuleDefinition;
import com.dominiontrademarketing.kingdomcore.rules.ThemeDefinition;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.joml.Vector3f;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Blueprints: a scroll item (in its theme's colours) that carries one module and theme. Holding it shows a ghost of the building
 * where you look (green = OK, red = blocked). Placing works like Sims/Valheim-style ghost building with a confirm step
 * (play test 2026-12-18: "make it so I'm able to move the blueprint... so the building isn't janky"):
 * right-click sets the ghost down, then arrow keys or the scroll wheel slide it a cell at a time, Shift+scroll or
 * PageUp/PageDown raise and sink it, R turns it, right-click again builds, and sneak+right-click picks the ghost back up.
 */
public final class Blueprints {
    static final String TAG = "kingdom_blueprint";
    private static final double REACH = 48.0;

    /** Each player's chosen rotation (quarter turns). */
    private static final Map<UUID, Integer> ROTATION = new HashMap<>();
    private static final Map<UUID, String> LAST_KEY = new HashMap<>();
    private static final Map<UUID, String> LAST_SENT = new HashMap<>();
    private static final Map<UUID, Planner.Plan> LAST_PLAN = new HashMap<>();
    private static final Map<UUID, Long> LAST_USE = new HashMap<>();
    /** Ghosts set down (pinned) by each player: the spot, and which blueprint it was for. */
    private static final Map<UUID, BlockPos> PINNED = new HashMap<>();
    private static final Map<UUID, Info> PINNED_FOR = new HashMap<>();
    /** Each player's raise (or sink) of the ghost, in blocks. */
    private static final Map<UUID, Integer> LIFT = new HashMap<>();

    /** Nudge directions sent by the client (camera relative), and the other ghost controls. */
    public static final int FORWARD = 1, BACK = 2, LEFT = 3, RIGHT = 4, UP = 5, DOWN = 6, PICK_UP = 7;

    private Blueprints() {}

    public record Info(String module, String theme, int move) {}

    public static ItemStack make(ModuleDefinition def, ThemeDefinition theme, int moveUid) {
        ItemStack s = new ItemStack(KingdomItems.BLUEPRINT.get());
        s.set(DataComponents.CUSTOM_MODEL_DATA, new net.minecraft.world.item.component.CustomModelData(KingdomItems.look(theme.id())));
        CompoundTag t = new CompoundTag();
        t.putString("module", def.id());
        t.putString("theme", theme.id());
        t.putInt("move", moveUid);
        CompoundTag root = new CompoundTag();
        root.put(TAG, t);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
        String title = (moveUid > 0 ? "Move: " : "Blueprint: ") + def.nameIn(theme.id());
        s.set(DataComponents.CUSTOM_NAME, Component.literal(title).withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GOLD)));
        s.set(DataComponents.MAX_STACK_SIZE, 1);
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal(theme.name() + " theme").withStyle(st -> st.withItalic(false).withColor(ChatFormatting.AQUA)));
        lore.add(Component.literal("Look where it should go and right-click to set it down.").withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GRAY)));
        lore.add(Component.literal("Arrows or scroll: move   Shift+scroll: up/down").withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GRAY)));
        lore.add(Component.literal("R: turn   Right-click again: build").withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GRAY)));
        s.set(DataComponents.LORE, new ItemLore(lore));
        return s;
    }

    @Nullable
    public static Info read(ItemStack stack) {
        // paper: blueprints handed out before the scroll item existed
        if (stack.isEmpty() || !(stack.is(KingdomItems.BLUEPRINT.get()) || stack.is(Items.PAPER))) return null;
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd == null) return null;
        CompoundTag root = cd.copyTag();
        if (!root.contains(TAG)) return null;
        CompoundTag t = root.getCompound(TAG);
        return new Info(t.getString("module"), t.getString("theme"), t.getInt("move"));
    }

    /** Gives the player a blueprint from the book. */
    public static Component give(ServerPlayer player, String moduleId, String themeId) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        ModuleDefinition def = Definitions.modules().get(moduleId);
        ThemeDefinition theme = Definitions.themes().get(themeId);
        if (def == null || theme == null) return Chat.error("Unknown building or theme.");
        String locked = Kingdoms.lockedReason(clan, def, themeId, 1);
        if (locked != null) return Chat.error(locked);
        hand(player, make(def, theme, 0));
        return Chat.info("Blueprint ready: look where the " + def.nameIn(themeId) + " should go and right-click to set it down. "
                + "Then slide it with the arrow keys or scroll wheel, and right-click again to build. Cost: ")
                .append(Kingdoms.costText(def.cost(1).coins(), ModuleBlocks.materials(def.cost(1).materials(), theme)));
    }

    /** A blueprint that moves an existing building. */
    public static Component giveMove(ServerPlayer player, int uid) {
        Clan clan = Kingdoms.clanOf(player);
        if (clan == null) return Chat.error("You're not in a clan.");
        if (!Kingdoms.isKing(clan, player)) return Chat.error("Only the King can move buildings.");
        Clan.PlacedModule m = clan.module(uid);
        if (m == null) return Chat.error("That building isn't in your kingdom.");
        ModuleDefinition def = Definitions.modules().get(m.module);
        ThemeDefinition theme = Definitions.themes().get(m.theme);
        if (def == null || theme == null) return Chat.error("That building's files are missing.");
        if (def.isCore()) return Chat.error("The Keep stays on the Heart.");
        hand(player, make(def, theme, uid));
        return Chat.info("Look where the " + def.nameIn(m.theme) + " should go and right-click to set it down, then again to move it there. Moving is free.");
    }

    private static void hand(ServerPlayer player, ItemStack stack) {
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty() || read(held) != null) {
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        } else if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }

    public static void rotate(ServerPlayer player) {
        if (read(player.getMainHandItem()) == null) return;
        int r = (ROTATION.getOrDefault(player.getUUID(), 0) + 1) & 3;
        ROTATION.put(player.getUUID(), r);
        LAST_KEY.remove(player.getUUID());
    }

    /** Slides, raises or picks up the player's ghost. A ghost that wasn't set down yet is set down where it is first. */
    public static void control(ServerPlayer player, int what) {
        Info info = read(player.getMainHandItem());
        if (info == null) return;
        UUID id = player.getUUID();
        if (what == PICK_UP) {
            unpin(player, true);
            return;
        }
        if (what == UP || what == DOWN) {
            int lift = LIFT.getOrDefault(id, 0) + (what == UP ? 1 : -1);
            LIFT.put(id, Math.max(Planner.MIN_LIFT, Math.min(Planner.MAX_LIFT, lift)));
            LAST_KEY.remove(id);
            return;
        }
        BlockPos at = PINNED.get(id);
        if (at == null || !info.equals(PINNED_FOR.get(id))) {
            at = aim(player);
            if (at == null) return;
            pin(player, info, at);
        }
        ModuleDefinition def = Definitions.modules().get(info.module());
        int step = def == null || def.snap() == ModuleDefinition.Snap.FREE ? 1 : com.dominiontrademarketing.kingdomcore.rules.KingdomTiers.CELL;
        // camera relative: forward is the axis the player faces most
        double yaw = Math.toRadians(player.getYRot());
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        int ax = Math.abs(fx) >= Math.abs(fz) ? (int) Math.signum(fx) : 0;
        int az = ax == 0 ? (int) Math.signum(fz) : 0;
        int dx = switch (what) {
            case FORWARD -> ax;
            case BACK -> -ax;
            case LEFT -> az;
            case RIGHT -> -az;
            default -> 0;
        };
        int dz = switch (what) {
            case FORWARD -> az;
            case BACK -> -az;
            case LEFT -> -ax;
            case RIGHT -> ax;
            default -> 0;
        };
        BlockPos moved = at.offset(dx * step, 0, dz * step);
        PINNED.put(id, moved);
        LAST_KEY.remove(id);
    }

    private static void pin(ServerPlayer player, Info info, BlockPos at) {
        PINNED.put(player.getUUID(), at);
        PINNED_FOR.put(player.getUUID(), info);
        LAST_KEY.remove(player.getUUID());
        player.playNotifySound(net.minecraft.sounds.SoundEvents.WOOD_PLACE, net.minecraft.sounds.SoundSource.PLAYERS, 0.6f, 1.4f);
    }

    private static void unpin(ServerPlayer player, boolean sound) {
        if (PINNED.remove(player.getUUID()) != null && sound) {
            player.playNotifySound(net.minecraft.sounds.SoundEvents.BOOK_PAGE_TURN, net.minecraft.sounds.SoundSource.PLAYERS, 0.8f, 1f);
        }
        PINNED_FOR.remove(player.getUUID());
        LAST_KEY.remove(player.getUUID());
    }

    /** True while the player's ghost is set down. */
    public static boolean pinned(ServerPlayer player) {
        Info info = read(player.getMainHandItem());
        return info != null && PINNED.containsKey(player.getUUID()) && info.equals(PINNED_FOR.get(player.getUUID()));
    }

    /** Where the ghost is: the set-down spot, or where the player looks. */
    @Nullable
    private static BlockPos target(ServerPlayer player) {
        if (pinned(player)) return PINNED.get(player.getUUID());
        return aim(player);
    }

    @Nullable
    private static BlockPos aim(ServerPlayer player) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getViewVector(1f).scale(REACH));
        BlockHitResult hit = player.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK ? hit.getBlockPos() : null;
    }

    // ------------------------------------------------------------ ghost preview

    public static void tick(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Info info = read(player.getMainHandItem());
            UUID id = player.getUUID();
            if (info == null || !player.level().dimension().equals(Level.OVERWORLD)) {
                if (LAST_SENT.remove(id) != null) send(player, "{}");
                LAST_KEY.remove(id);
                LAST_PLAN.remove(id);
                PINNED.remove(id);
                PINNED_FOR.remove(id);
                LIFT.remove(id);
                continue;
            }
            if (PINNED.containsKey(id) && !info.equals(PINNED_FOR.get(id))) unpin(player, false);
            Clan clan = Kingdoms.clanOf(player);
            ModuleDefinition def = Definitions.modules().get(info.module());
            BlockPos target = target(player);
            if (clan == null || def == null || target == null) {
                if (!"{}".equals(LAST_SENT.get(id))) send(player, "{}");
                LAST_SENT.put(id, "{}");
                LAST_KEY.remove(id);
                LAST_PLAN.remove(id);
                if (server.getTickCount() % 20 == 0) {
                    player.displayClientMessage(Component.literal(clan == null ? "Join a clan to use blueprints." : "Look at the ground where it should go.")
                            .withStyle(ChatFormatting.GRAY), true);
                }
                continue;
            }
            int rot = ROTATION.getOrDefault(id, 0);
            int lift = LIFT.getOrDefault(id, 0);
            boolean pinned = pinned(player);
            String key = info + "|" + target + "|" + rot + "|" + lift + "|" + pinned + "|" + clan.modules.size() + "|" + clan.tier;
            Planner.Plan plan = LAST_PLAN.get(id);
            boolean changed = !key.equals(LAST_KEY.get(id));
            if (changed || server.getTickCount() % 40 == 0 || plan == null) {
                Clan.PlacedModule moving = info.move() > 0 ? clan.module(info.move()) : null;
                int level = moving != null ? moving.level : (def.isCore() ? Definitions.kingdom().keepLevel(clan.tier) : 1);
                plan = Planner.plan(player.serverLevel(), clan, def, level, target, rot, moving, lift);
                LAST_PLAN.put(id, plan);
                LAST_KEY.put(id, key);
            }
            JsonObject pj = previewJson(plan);
            pj.addProperty("pinned", pinned);
            pj.addProperty("lift", lift);
            pj.addProperty("name", def.nameIn(info.theme()));
            if (!plan.ok()) pj.addProperty("problem", plan.problem());
            String json = pj.toString();
            if (!json.equals(LAST_SENT.get(id))) {
                send(player, json);
                LAST_SENT.put(id, json);
            }
            if (server.getTickCount() % 10 == 0) outline(player, plan);
            if (changed || server.getTickCount() % 20 == 0) {
                ThemeDefinition theme = Definitions.themes().get(info.theme());
                String name = def.nameIn(info.theme());
                String what = name + (theme == null ? "" : " (" + theme.name() + ")");
                boolean movesHeart = def.isCore() && clan.hasHeart() && !plan.area(clan.heartDim).contains(clan.heartDim, clan.heart.getX(), clan.heart.getZ());
                String extra = (lift != 0 ? " (raised " + lift + ")" : "") + (movesHeart ? ", your Heart moves into it" : "");
                Component bar = !plan.ok()
                        ? Component.literal(what + ": " + plan.problem()).withStyle(ChatFormatting.RED)
                        : pinned
                        ? Component.literal(what + extra + ": right-click again to build here").withStyle(ChatFormatting.GREEN)
                        : Component.literal(what + extra + ": right-click to set it down").withStyle(ChatFormatting.GREEN);
                player.displayClientMessage(bar, true);
            }
        }
    }

    /** Coloured dust along the footprint's edge, seen only by the builder (works even without the client box). */
    private static void outline(ServerPlayer player, Planner.Plan plan) {
        DustParticleOptions dust = new DustParticleOptions(plan.ok() ? new Vector3f(0.3f, 1f, 0.3f) : new Vector3f(1f, 0.25f, 0.25f), 1.2f);
        ServerLevel level = player.serverLevel();
        int x0 = plan.origin().getX();
        int z0 = plan.origin().getZ();
        int x1 = x0 + plan.width();
        int z1 = z0 + plan.depth();
        double y = plan.origin().getY() + 1.2;
        int step = Math.max(1, (plan.width() + plan.depth()) / 24);
        for (int x = x0; x <= x1; x += step) {
            level.sendParticles(player, dust, true, x, y, z0, 1, 0, 0, 0, 0);
            level.sendParticles(player, dust, true, x, y, z1, 1, 0, 0, 0, 0);
        }
        for (int z = z0; z <= z1; z += step) {
            level.sendParticles(player, dust, true, x0, y, z, 1, 0, 0, 0, 0);
            level.sendParticles(player, dust, true, x1, y, z, 1, 0, 0, 0, 0);
        }
    }

    private static JsonObject previewJson(Planner.Plan plan) {
        JsonObject o = new JsonObject();
        JsonArray box = new JsonArray();
        box.add(plan.origin().getX());
        box.add(plan.origin().getY());
        box.add(plan.origin().getZ());
        box.add(plan.origin().getX() + plan.width());
        box.add(plan.origin().getY() + Math.max(2, plan.height()));
        box.add(plan.origin().getZ() + plan.depth());
        o.add("box", box);
        JsonArray door = new JsonArray();
        door.add(plan.door().getX());
        door.add(plan.door().getY());
        door.add(plan.door().getZ());
        o.add("door", door);
        o.addProperty("ok", plan.ok());
        return o;
    }

    private static void send(ServerPlayer player, String json) {
        PacketDistributor.sendToPlayer(player, new KingdomPayloads.Preview(json));
    }

    // ------------------------------------------------------------ building

    private static boolean use(ServerPlayer player) {
        ItemStack stack = player.getMainHandItem();
        Info info = read(stack);
        if (info == null) return false;
        long now = player.serverLevel().getGameTime();
        Long last = LAST_USE.get(player.getUUID());
        if (last != null && now - last < 6) return true;
        LAST_USE.put(player.getUUID(), now);
        if (player.isShiftKeyDown()) {
            // sneak + right-click picks the ghost back up so it follows your aim again
            unpin(player, true);
            return true;
        }
        if (!pinned(player)) {
            BlockPos at = aim(player);
            if (at == null) {
                player.displayClientMessage(Component.literal("Look at the ground where it should go.").withStyle(ChatFormatting.RED), true);
                return true;
            }
            pin(player, info, at);
            player.displayClientMessage(Component.literal("Set down. Slide it with the arrow keys or scroll, then right-click again to build.")
                    .withStyle(ChatFormatting.YELLOW), true);
            return true;
        }
        BlockPos target = PINNED.get(player.getUUID());
        Kingdoms.Placed result = Kingdoms.placeResult(player, info.module(), info.theme(), target, ROTATION.getOrDefault(player.getUUID(), 0),
                info.move(), LIFT.getOrDefault(player.getUUID(), 0));
        player.sendSystemMessage(result.message());
        if (result.ok()) {
            stack.shrink(1);
            unpin(player, false);
            LIFT.remove(player.getUUID());
        }
        return true;
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (read(player.getMainHandItem()) != null) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            use(player);
            return;
        }
        // right-clicking your Kingdom Heart opens the Blueprint book
        Clan clan = Kingdoms.clanOf(player);
        if (clan != null && clan.heart != null && clan.heart.equals(event.getPos())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            KingdomBook.open(player, "build");
        }
    }

    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (read(player.getMainHandItem()) == null) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        use(player);
    }

    public static void forget(UUID player) {
        ROTATION.remove(player);
        LAST_KEY.remove(player);
        LAST_SENT.remove(player);
        LAST_PLAN.remove(player);
        LAST_USE.remove(player);
        PINNED.remove(player);
        PINNED_FOR.remove(player);
        LIFT.remove(player);
    }
}
