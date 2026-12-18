package com.dominiontrademarketing.kingdomcore.town;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.data.KingdomData;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.AABB;

/**
 * Building names for the main town: big floating names above each building (text displays, no mod needed),
 * and waypoints for Xaero's map, shared in chat in the format Xaero's Minimap turns into an "add" button.
 */
public final class TownLabels {
    /** Tag on every floating name, so re-placing them removes the old ones. */
    public static final String TAG = "kingdom_core_town_label";
    /** Extra tag on the bounty board posters (they are put up and cleared with the names). */
    public static final String POSTER_TAG = "kingdom_core_town_poster";

    private TownLabels() {}

    /** Puts up the floating building names (old ones in the town are removed first). Returns how many. */
    public static int place(ServerLevel level, TownBuilder.Meta meta, BlockPos origin) {
        if (level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)) {
            KingdomData.get(level.getServer()).setTownOrigin(origin);
        }
        AABB box = new AABB(origin.getX() - 8, level.getMinBuildHeight(), origin.getZ() - 8,
                origin.getX() + meta.sizeX() + 8, level.getMaxBuildHeight(), origin.getZ() + meta.sizeZ() + 8);
        List<Entity> old = new ArrayList<>(level.getEntities((Entity) null, box, e -> e.getTags().contains(TAG)));
        old.forEach(Entity::discard);
        int gen = KingdomData.get(level.getServer()).nextLabelGen();
        int n = 0;
        for (TownBuilder.Label label : meta.labels()) {
            BlockPos p = origin.offset(label.pos());
            level.getChunk(p);
            Entity e = EntityType.loadEntityRecursive(display(level, label.name(), p), level, x -> x);
            if (e == null) continue;
            e.addTag(TAG);
            e.addTag(TAG + "_" + gen);
            level.addFreshEntity(e);
            n++;
            if (label.sign() != null) hangSign(level, origin.offset(label.sign()), label.signFacing(), label.name(), label.signKind());
        }
        for (TownBuilder.Sign sign : meta.signs()) putSign(level, origin.offset(sign.pos()), sign);
        for (TownBuilder.Poster poster : meta.posters()) {
            double x = origin.getX() + poster.x(), y = origin.getY() + poster.y(), z = origin.getZ() + poster.z();
            level.getChunk(net.minecraft.util.Mth.floor(x) >> 4, net.minecraft.util.Mth.floor(z) >> 4);
            Entity e = EntityType.loadEntityRecursive(poster(level, poster, x, y, z), level, v -> v);
            if (e == null) continue;
            e.addTag(TAG);
            e.addTag(POSTER_TAG);
            e.addTag(TAG + "_" + gen);
            level.addFreshEntity(e);
        }
        return n;
    }

    /** A wall sign with its text (quest board notices, signposts). Skipped if something solid is in the way. */
    private static void putSign(ServerLevel level, BlockPos at, TownBuilder.Sign sign) {
        net.minecraft.core.Direction dir = net.minecraft.core.Direction.byName(sign.facing());
        var block = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse(sign.block()));
        if (dir == null || !(block instanceof net.minecraft.world.level.block.WallSignBlock)) return;
        level.getChunk(at);
        var here = level.getBlockState(at);
        if (!here.isAir() && !(here.getBlock() instanceof net.minecraft.world.level.block.SignBlock)) return;
        level.setBlock(at, block.defaultBlockState().setValue(net.minecraft.world.level.block.WallSignBlock.FACING, dir),
                net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        if (level.getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.SignBlockEntity be) {
            net.minecraft.world.level.block.entity.SignText text = new net.minecraft.world.level.block.entity.SignText();
            for (int i = 0; i < Math.min(4, sign.lines().size()); i++) text = text.setMessage(i, Component.literal(sign.lines().get(i)));
            text = text.setColor(net.minecraft.world.item.DyeColor.byName(sign.color(), net.minecraft.world.item.DyeColor.WHITE))
                    .setHasGlowingText(sign.glow());
            be.setText(text, true);
            be.setText(text, false);
            be.setWaxed(true);
            be.setChanged();
            level.sendBlockUpdated(at, level.getBlockState(at), level.getBlockState(at), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

    /** All lines of the sign at a spot joined by '|', or "" if there's no sign (boot check). */
    public static String allSignText(ServerLevel level, BlockPos at) {
        if (!(level.getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.SignBlockEntity be)) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 4; i++) sb.append(be.getFrontText().getMessage(i, false).getString()).append('|');
        return sb.toString();
    }

    /**
     * A poster: a text display lying flat against a wall (fixed, not turning to the viewer), lit, with a paper
     * background. About twice the size of sign text at scale 0.75 (play test 2026-12-17: the board's sign
     * notices were unreadable).
     */
    static CompoundTag poster(ServerLevel level, TownBuilder.Poster poster, double x, double y, double z) {
        CompoundTag t = new CompoundTag();
        t.putString("id", "minecraft:text_display");
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(x));
        pos.add(DoubleTag.valueOf(y));
        pos.add(DoubleTag.valueOf(z));
        t.put("Pos", pos);
        net.minecraft.core.Direction dir = net.minecraft.core.Direction.byName(poster.facing());
        ListTag rot = new ListTag();
        rot.add(FloatTag.valueOf(dir == null ? 0f : dir.toYRot()));
        rot.add(FloatTag.valueOf(0f));
        t.put("Rotation", rot);
        net.minecraft.network.chat.MutableComponent text = Component.empty();
        for (int i = 0; i < poster.lines().size(); i++) {
            TownBuilder.PosterLine l = poster.lines().get(i);
            if (i > 0) text.append("\n");
            text.append(Component.literal(l.text()).withStyle(st -> st.withColor(l.color()).withBold(l.bold())));
        }
        t.putString("text", Component.Serializer.toJson(text, level.registryAccess()));
        t.putString("billboard", "fixed");
        t.putString("alignment", "center");
        t.putInt("background", poster.background());
        t.putInt("line_width", 200);
        t.putFloat("view_range", 1.0f);
        CompoundTag light = new CompoundTag();
        light.putInt("sky", 15);
        light.putInt("block", 15);
        t.put("brightness", light);
        t.putBoolean("shadow", poster.background() == 0);
        CompoundTag tr = new CompoundTag();
        tr.put("left_rotation", floats(0, 0, 0, 1));
        tr.put("right_rotation", floats(0, 0, 0, 1));
        tr.put("translation", floats(0, 0, 0));
        tr.put("scale", floats(poster.scale(), poster.scale(), poster.scale()));
        t.put("transformation", tr);
        return t;
    }

    private static CompoundTag display(ServerLevel level, String name, BlockPos p) {
        CompoundTag t = new CompoundTag();
        t.putString("id", "minecraft:text_display");
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(p.getX() + 0.5));
        pos.add(DoubleTag.valueOf(p.getY()));
        pos.add(DoubleTag.valueOf(p.getZ() + 0.5));
        t.put("Pos", pos);
        Component text = Component.literal(name).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
        t.putString("text", Component.Serializer.toJson(text, level.registryAccess()));
        t.putString("billboard", "center");
        t.putString("alignment", "center"); // vanilla logs "Display entityNot a string" when this is missing
        t.putInt("background", 0x90000000);
        t.putFloat("view_range", 2.0f);
        // always fully lit, so the name reads at night and in shade
        CompoundTag light = new CompoundTag();
        light.putInt("sky", 15);
        light.putInt("block", 15);
        t.put("brightness", light);
        t.putBoolean("shadow", true);
        CompoundTag tr = new CompoundTag();
        tr.put("left_rotation", floats(0, 0, 0, 1));
        tr.put("right_rotation", floats(0, 0, 0, 1));
        tr.put("translation", floats(0, 0, 0));
        tr.put("scale", floats(2.5f, 2.5f, 2.5f));
        t.put("transformation", tr);
        return t;
    }

    /**
     * A spruce hanging sign with the building's name: hung from the wall beside the door ("wall", the board
     * stands out from the wall like a shop sign), or hung from a lintel or ceiling ("ceiling", the board faces
     * {@code facing}, e.g. under the castle porch facing the courtyard).
     */
    private static void hangSign(ServerLevel level, BlockPos at, String facing, String name, String kind) {
        net.minecraft.core.Direction dir = net.minecraft.core.Direction.byName(facing);
        if (dir == null || !dir.getAxis().isHorizontal()) return;
        level.getChunk(at);
        var here = level.getBlockState(at).getBlock();
        if (!level.getBlockState(at).isAir() && !(here instanceof net.minecraft.world.level.block.SignBlock)) return;
        net.minecraft.world.level.block.state.BlockState state = "ceiling".equals(kind)
                ? net.minecraft.world.level.block.Blocks.SPRUCE_HANGING_SIGN.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.CeilingHangingSignBlock.ROTATION,
                                net.minecraft.world.level.block.state.properties.RotationSegment.convertToSegment(dir))
                        .setValue(net.minecraft.world.level.block.CeilingHangingSignBlock.ATTACHED, false)
                : net.minecraft.world.level.block.Blocks.SPRUCE_WALL_HANGING_SIGN.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.WallHangingSignBlock.FACING, dir);
        level.setBlock(at, state, net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        if (level.getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign) {
            net.minecraft.world.level.block.entity.SignText text = new net.minecraft.world.level.block.entity.SignText()
                    .setMessage(1, Component.literal(name))
                    .setColor(net.minecraft.world.item.DyeColor.YELLOW)
                    .setHasGlowingText(true);
            sign.setText(text, true);
            sign.setText(text, false);
            sign.setWaxed(true);
            sign.setChanged();
            level.sendBlockUpdated(at, level.getBlockState(at), level.getBlockState(at), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

    /** The name on a building's hanging sign, or "" if there's no sign there (boot check). */
    public static String signText(ServerLevel level, BlockPos at) {
        if (level.getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign) {
            return sign.getFrontText().getMessage(1, false).getString();
        }
        return "";
    }

    /** The text a floating name shows, as saved (boot check). */
    public static String savedText(Entity e) {
        return e.saveWithoutId(new CompoundTag()).getString("text");
    }

    private static ListTag floats(float... v) {
        ListTag l = new ListTag();
        for (float f : v) l.add(FloatTag.valueOf(f));
        return l;
    }

    /**
     * Sends the town's buildings as Xaero's Minimap waypoints. Xaero's shows each line with an "Add" button,
     * which puts that building on the minimap and world map. Returns an error message when there's no town yet.
     */
    public static Component shareWaypoints(ServerPlayer player) {
        MinecraftServer server = player.server;
        BlockPos origin = KingdomData.get(server).townOrigin();
        TownBuilder.Meta meta = TownBuilder.loadMeta(server);
        if (origin == null || meta == null) {
            return Component.literal("The town isn't placed yet.").withStyle(ChatFormatting.RED);
        }
        player.sendSystemMessage(Component.literal("Town buildings for your map (click Add on each, Xaero's Minimap):")
                .withStyle(ChatFormatting.GOLD));
        int color = 0;
        for (TownBuilder.Label label : meta.labels()) {
            BlockPos p = origin.offset(label.ground());
            String initials = label.name().substring(0, 1).toUpperCase(java.util.Locale.ROOT);
            // name:initials:x:y:z:color:rotate on teleport:yaw:waypoint set
            player.sendSystemMessage(Component.literal("xaero-waypoint:" + label.name() + ":" + initials + ":"
                    + p.getX() + ":" + p.getY() + ":" + p.getZ() + ":" + (6 + color++ % 8) + ":false:0:Internal-overworld-waypoints"));
        }
        return Component.literal("Type /kingdom town map to see these again.").withStyle(ChatFormatting.GRAY);
    }

    /** Removes floating names from an earlier put-up when their chunk loads (they weren't loaded to remove then). */
    public static void onEntityJoin(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        Entity e = event.getEntity();
        if (event.getLevel().isClientSide() || !e.getTags().contains(TAG) || !(event.getLevel() instanceof ServerLevel level)) return;
        if (!isCurrent(e.getTags(), KingdomData.get(level.getServer()).labelGen())) {
            event.setCanceled(true);
        }
    }

    /** True if a floating name's tags mark it as from the latest put-up. */
    public static boolean isCurrent(java.util.Set<String> tags, int gen) {
        return tags.contains(TAG + "_" + gen);
    }
}
