package com.dominiontrademarketing.kingdomcore.town;

import java.util.Map;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;

/** Matches the NPC spots in town.json to NPC roles, and adds missing NPCs to a town that's already placed. */
public final class TownNpcSpots {
    private TownNpcSpots() {}

    /** Where the Stablemaster stands, from the Gate Guard's spot (inside the main gate, by the road). */
    public static final int STABLE_DX = -12, STABLE_DZ = -9;

    /**
     * The nearest spot to {@code want} (within 4 blocks across, 4 up or down) where an NPC can stand: a solid
     * block with two free blocks above it. Returns {@code want} if there's none.
     */
    public static BlockPos standable(ServerLevel level, BlockPos want) {
        level.getChunk(want);
        for (int r = 0; r <= 4; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    for (int dy : new int[] {0, 1, -1, 2, -2, 3, -3, 4, -4}) {
                        BlockPos p = want.offset(dx, dy, dz);
                        if (!level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty()
                                && level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                                && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                                && level.getFluidState(p).isEmpty()) {
                            return p;
                        }
                    }
                }
            }
        }
        return want;
    }

    /** The role that stands at a town.json NPC spot, or null if none does. */
    @Nullable
    public static NpcManager.Role roleForSpot(String spot) {
        if (spot.equals("tavern_keeper")) return NpcManager.Role.TAVERN;
        return NpcManager.Role.byId(spot);
    }

    /**
     * Places every town NPC that isn't standing at its spot yet. The town's corner is worked out from an NPC
     * the town already has (Tavern Keeper or Class Master), so this works on the town that's already built.
     */
    public static Component placeMissing(MinecraftServer server) {
        TownBuilder.Meta meta = TownBuilder.loadMeta(server);
        if (meta == null) return Chat.error("town.json is missing.");
        KingdomData data = KingdomData.get(server);
        BlockPos origin = null;
        GlobalPos anchor = null;
        for (Map.Entry<String, BlockPos> spot : meta.npcs().entrySet()) {
            NpcManager.Role role = roleForSpot(spot.getKey());
            if (role != NpcManager.Role.TAVERN && role != NpcManager.Role.CLASS_MASTER) continue;
            GlobalPos at = data.npcs().get(role.id());
            if (at == null) continue;
            origin = at.pos().subtract(spot.getValue());
            anchor = at;
            break;
        }
        if (data.townOrigin() != null) {
            origin = data.townOrigin();
            anchor = GlobalPos.of(net.minecraft.world.level.Level.OVERWORLD, origin);
        }
        if (origin == null) return Chat.error("Can't find the town: place the Tavern Keeper or Class Master first.");
        ServerLevel level = server.getLevel(anchor.dimension());
        if (level == null) return Chat.error("The town's world isn't loaded.");
        Map<NpcManager.Role, BlockPos> wanted = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, BlockPos> spot : meta.npcs().entrySet()) {
            NpcManager.Role role = roleForSpot(spot.getKey());
            if (role != null) wanted.put(role, origin.offset(spot.getValue()));
        }
        // The Bounty Master stands 4 blocks east of the Market Trader (same as when the town is placed).
        BlockPos market = meta.npcs().get("market_trader");
        if (market != null && !meta.npcs().containsKey("quest_board")) {
            wanted.put(NpcManager.Role.QUEST_BOARD, origin.offset(market).offset(4, 0, 0));
        }
        // The Stablemaster stands just inside the main gate (town.json has no stable spot yet).
        BlockPos gate = meta.npcs().get("gate_guard");
        if (gate != null && !meta.npcs().containsKey("stablemaster")) {
            wanted.put(NpcManager.Role.STABLEMASTER, standable(level, origin.offset(gate).offset(STABLE_DX, 0, STABLE_DZ)));
        }
        int placed = 0;
        for (Map.Entry<NpcManager.Role, BlockPos> w : wanted.entrySet()) {
            NpcManager.Role role = w.getKey();
            BlockPos p = w.getValue();
            level.getChunk(p); // load the chunk so the NPC can be added and the check below sees what's there
            boolean seen = !level.getEntities((net.minecraft.world.entity.Entity) null, new AABB(p).inflate(3),
                    e -> NpcManager.roleOf(e) == role).isEmpty();
            GlobalPos rec = data.npcIds().containsKey(role.id()) ? data.npcs().get(role.id()) : null;
            int[] registered = rec != null && rec.dimension().equals(level.dimension())
                    ? new int[] {rec.pos().getX(), rec.pos().getY(), rec.pos().getZ()} : null;
            if (!com.dominiontrademarketing.kingdomcore.rules.NpcPlacement.needsSpawn(seen, registered,
                    new int[] {p.getX(), p.getY(), p.getZ()})) continue;
            NpcManager.spawn(level, p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0f, role);
            placed++;
        }
        int labels = TownLabels.place(level, meta, origin);
        int animals = TownMobs.refill(level, meta, origin);
        return Component.literal((placed == 0 ? "Every town NPC is already in place." : "Placed " + placed + " town NPCs.")
                        + " Put up " + labels + " building names and " + meta.signs().size() + " signs. "
                        + (animals == 0 ? "Every townsperson and animal is in place." : "Brought back " + animals + " townsfolk and animals."))
                .withStyle(ChatFormatting.GREEN);
    }
}
