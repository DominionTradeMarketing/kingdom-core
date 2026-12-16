package com.dominiontrademarketing.kingdomcore.network;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Every Kingdom Core packet. Server to client packets carry JSON so the screens and HUD can grow
 * without changing the packet format.
 */
public final class KingdomPayloads {
    private static final int MAX_JSON = 1 << 18;

    private KingdomPayloads() {}

    /** The player's class, coins, skills, cooldowns, quests and next goal, for the HUD and screens. */
    public record Sync(String json) implements CustomPacketPayload {
        public static final Type<Sync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "sync"));
        public static final StreamCodec<ByteBuf, Sync> STREAM_CODEC =
                ByteBufCodecs.stringUtf8(MAX_JSON).map(Sync::new, Sync::json);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Opens a screen on the client: "skills" (skill tree) or "dialog" (an NPC talking, with buttons). */
    public record OpenScreen(String screen, String json) implements CustomPacketPayload {
        public static final Type<OpenScreen> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "open_screen"));
        public static final StreamCodec<ByteBuf, OpenScreen> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, OpenScreen::screen,
                ByteBufCodecs.stringUtf8(MAX_JSON), OpenScreen::json,
                OpenScreen::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("2");
        KingdomActionPayload.register(registrar);
        // The client classes are only touched when a packet arrives, which only happens on a client.
        registrar.playToClient(Sync.TYPE, Sync.STREAM_CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) com.dominiontrademarketing.kingdomcore.client.ClientState.receive(payload.json());
        }));
        registrar.playToClient(OpenScreen.TYPE, OpenScreen.STREAM_CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) com.dominiontrademarketing.kingdomcore.client.ClientState.open(payload.screen(), payload.json());
        }));
    }
}
