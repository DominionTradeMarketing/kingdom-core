package com.dominiontrademarketing.kingdomcore.update;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Tells a player when their Kingdom Core mod is older (or newer) than the server's.
 *
 * The client pack ships the very same jar the server runs (auto-deploy installs it from the pack), so
 * the client sends a hash of its jar when it joins and the server compares it with its own. A player who
 * opened the launcher directly instead of the Kingdom Core shortcut gets told how to update, instead of
 * running into odd bugs. The packet is optional, so it never blocks a join by itself.
 */
public final class ClientVersion {
    /** "dev" when the mod isn't running from a jar (development and the CI play test client). */
    public static final String DEV = "dev";
    private static final int WAIT_TICKS = 200; // 10 s for the client's report
    private static volatile String ownHash;
    private static final Map<UUID, String> reported = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> waiting = new ConcurrentHashMap<>();

    private ClientVersion() {}

    /** Client to server: the hash of the client's Kingdom Core jar. */
    public record Report(String jarHash) implements CustomPacketPayload {
        public static final Type<Report> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "client_version"));
        public static final StreamCodec<ByteBuf, Report> STREAM_CODEC = ByteBufCodecs.stringUtf8(128).map(Report::new, Report::jarHash);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void registerPayload(PayloadRegistrar registrar) {
        registrar.optional().playToServer(Report.TYPE, Report.STREAM_CODEC, ClientVersion::receive);
    }

    public static void register(IEventBus bus) {
        bus.addListener(ClientVersion::onLogin);
        bus.addListener(ClientVersion::onLogout);
        bus.addListener(ClientVersion::onTick);
    }

    /** SHA-256 of the jar this mod was loaded from, or {@link #DEV}. */
    public static String jarHash() {
        String h = ownHash;
        if (h != null) return h;
        h = DEV;
        try {
            Path path = ModList.get().getModFileById(KingdomCore.MODID).getFile().getFilePath();
            if (Files.isRegularFile(path) && path.toString().endsWith(".jar")) {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                try (InputStream in = Files.newInputStream(path)) {
                    byte[] buf = new byte[1 << 16];
                    for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
                }
                h = HexFormat.of().formatHex(md.digest());
            }
        } catch (Exception e) {
            KingdomCore.LOGGER.debug("Couldn't hash the Kingdom Core jar", e);
        }
        ownHash = h;
        return h;
    }

    private static void receive(Report report, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer p) reported.put(p.getUUID(), report.jarHash());
        });
    }

    private static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer) return;
        if (p.getServer() == null || !p.getServer().isDedicatedServer()) return;
        waiting.put(p.getUUID(), (long) p.getServer().getTickCount() + WAIT_TICKS);
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        reported.remove(event.getEntity().getUUID());
        waiting.remove(event.getEntity().getUUID());
    }

    private static void onTick(ServerTickEvent.Post event) {
        if (waiting.isEmpty()) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();
        waiting.entrySet().removeIf(e -> {
            if (now < e.getValue()) return false;
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p != null) check(p, reported.get(e.getKey()));
            return true;
        });
    }

    /** Whether a client's report means its mods don't match the server's. */
    public static boolean outdated(String serverHash, String clientHash) {
        if (DEV.equals(serverHash) || DEV.equals(clientHash)) return false;
        return clientHash == null || !clientHash.equalsIgnoreCase(serverHash);
    }

    private static void check(ServerPlayer p, String clientHash) {
        if (!outdated(jarHash(), clientHash)) return;
        KingdomCore.LOGGER.info("{} joined with Kingdom Core mods that don't match the server.", p.getGameProfile().getName());
        p.sendSystemMessage(Component.literal("[Update] ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal("Your Kingdom Core mods don't match the server. Close Minecraft and start it again from the ")
                        .withStyle(ChatFormatting.YELLOW))
                .append(Component.literal("Kingdom Core desktop shortcut").withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD))
                .append(Component.literal(" to update (opening the launcher directly skips updates).").withStyle(ChatFormatting.YELLOW)));
    }
}
