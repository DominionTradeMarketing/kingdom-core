package com.dominiontrademarketing.kingdomcore.discord;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.mojang.brigadier.CommandDispatcher;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * Writes the chat commands a normal (non-op) player can run to config/kingdom_core-player-commands.txt on every
 * server start. Xela, the Discord helper (tools/xela), reads it so her answers name commands exactly as they are,
 * even after an update renames one. Server only; nothing is sent anywhere.
 */
public final class PlayerCommandList {
    public static final String FILE = "kingdom_core-player-commands.txt";

    private PlayerCommandList() {}

    public static void register(IEventBus bus) {
        bus.addListener(PlayerCommandList::onServerStarted);
    }

    private static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        if (!server.isDedicatedServer()) return;
        try {
            Path out = FMLPaths.CONFIGDIR.get().resolve(FILE);
            Files.writeString(out, String.join("\n", list(server)) + "\n", StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            KingdomCore.LOGGER.debug("Couldn't write the player command list", e);
        }
    }

    /** Every full command path a permission-level-0 player may use, as "/hub", "/tpa <player>" and so on. */
    public static List<String> list(MinecraftServer server) {
        CommandDispatcher<CommandSourceStack> d = server.getCommands().getDispatcher();
        CommandSourceStack player = server.createCommandSourceStack().withPermission(0);
        List<String> out = new ArrayList<>();
        for (String usage : d.getAllUsage(d.getRoot(), player, true)) {
            if (!usage.isBlank()) out.add("/" + usage);
        }
        out.sort(String::compareTo);
        return out;
    }
}
