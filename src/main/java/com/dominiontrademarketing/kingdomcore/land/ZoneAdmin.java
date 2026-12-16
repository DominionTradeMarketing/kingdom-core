package com.dominiontrademarketing.kingdomcore.land;

import java.util.Map;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.rules.Area;
import com.dominiontrademarketing.kingdomcore.town.TownBuilder;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Admin commands for protected zones (/kingdom admin protect ...). Most work from the server console too. */
public final class ZoneAdmin {
    private ZoneAdmin() {}

    public static Component list(MinecraftServer server) {
        MutableComponent msg = Component.literal("Protected zones (nobody can build or claim here)\n").withStyle(ChatFormatting.GOLD);
        Map<String, Area> saved = KingdomData.get(server).zones();
        for (Map.Entry<String, Area> z : Land.protectedZones(server).entrySet()) {
            String kind = saved.containsKey(z.getKey()) ? "" : " (automatic)";
            msg.append(Chat.info("- " + z.getKey() + kind + ": " + shortDim(z.getValue().dim()) + " " + z.getValue().describe() + "\n"));
        }
        msg.append(Chat.info("- the dungeon dimension (automatic, whole dimension)"));
        if (!saved.containsKey("town")) {
            msg.append(Chat.error("\nNo town zone saved. Run /kingdom admin protect town <x> <z> with the town's center."));
        }
        return msg;
    }

    public static Component add(MinecraftServer server, String dim, String name, Area area) {
        if (!name.matches("[a-z0-9_]{2,32}")) return Chat.error("Zone names are 2 to 32 lower case letters, numbers or _.");
        if (name.equals("spawn") || name.endsWith("boss gate")) return Chat.error("That name is used by an automatic zone.");
        KingdomData data = KingdomData.get(server);
        data.zones().put(name, area);
        data.setDirty();
        KingdomCore.LOGGER.info("Protected zone {} set to {} {}", name, dim, area.describe());
        MutableComponent msg = Chat.info("Zone " + name + " protected: " + area.describe() + ".");
        for (Clan c : data.clans().values()) {
            Area t = c.territory();
            if (t != null && t.intersects(area)) {
                msg.append(Chat.error(" Warning: it overlaps the kingdom of " + c.name + "; the zone wins there."));
            }
        }
        return msg;
    }

    public static Component remove(MinecraftServer server, String name) {
        KingdomData data = KingdomData.get(server);
        if (data.zones().remove(name) == null) return Chat.error("No saved zone called " + name + ". Spawn and boss gate zones are automatic.");
        data.setDirty();
        return Chat.info("Zone " + name + " removed.");
    }

    /** Protects the town's footprint, centered on x z (same numbers as /kingdom admin town placeat). */
    public static Component town(MinecraftServer server, int x, int z) {
        TownBuilder.Meta meta = TownBuilder.loadMeta(server);
        if (meta == null) return Chat.error("Town data is missing.");
        int ox = x - meta.sizeX() / 2;
        int oz = z - meta.sizeZ() / 2;
        return add(server, Area.OVERWORLD, "town", townArea(ox, oz, meta));
    }

    /** The town's protected area for a town built with its corner at ox oz. */
    public static Area townArea(int ox, int oz, TownBuilder.Meta meta) {
        int m = Land.TOWN_MARGIN;
        return new Area(Area.OVERWORLD, ox - m, oz - m, ox + meta.sizeX() - 1 + m, oz + meta.sizeZ() - 1 + m);
    }

    public static Component here(ServerPlayer player) {
        BlockPos pos = player.blockPosition();
        Land.Owner o = Land.ownerAt(player.server, player.level().dimension(), pos);
        if (o == null) return Chat.info("Wild land. Anyone can build here, and it can't be claimed except by planting a Kingdom Heart.");
        if (o.clan() != null) {
            boolean mine = o.clan().members.contains(player.getUUID());
            return Chat.info("This is " + o.label() + (mine ? " (your clan). You can build here." : ". Only its clan can build here."));
        }
        return Chat.info("This is " + o.label() + ". It's protected: nobody can build here or claim it.");
    }

    private static String shortDim(String dim) {
        return dim.startsWith("minecraft:") ? dim.substring(10) : dim;
    }
}
