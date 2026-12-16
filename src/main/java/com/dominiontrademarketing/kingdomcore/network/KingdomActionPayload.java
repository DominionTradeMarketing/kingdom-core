package com.dominiontrademarketing.kingdomcore.network;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.skills.Skills;
import com.dominiontrademarketing.kingdomcore.companion.CompanionManager;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Sent when a player presses a Kingdom Core key. Actions 0 to 3 are ability slots; 4 calls or dismisses the companion; 5 turns a held blueprint.
 * The server does all the checks, so a modified client can't skip cooldowns.
 */
public record KingdomActionPayload(int action) implements CustomPacketPayload {
    public static final int COMPANION = 4;
    /** Turns the held blueprint a quarter. */
    public static final int ROTATE = 5;
    /** The curse key: werewolf turns, vampire bat dash. */
    public static final int CURSE = 6;

    public static final Type<KingdomActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "action"));
    public static final StreamCodec<ByteBuf, KingdomActionPayload> STREAM_CODEC =
            ByteBufCodecs.VAR_INT.map(KingdomActionPayload::new, KingdomActionPayload::action);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    static void register(PayloadRegistrar registrar) {
        registrar.playToServer(TYPE, STREAM_CODEC, KingdomActionPayload::handle);
    }

    private static void handle(KingdomActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (payload.action() >= 0 && payload.action() < COMPANION) {
                Skills.useSlot(player, payload.action());
            } else if (payload.action() == COMPANION) {
                player.sendSystemMessage(CompanionManager.toggle(player));
            } else if (payload.action() == ROTATE) {
                com.dominiontrademarketing.kingdomcore.kingdom.Blueprints.rotate(player);
            } else if (payload.action() == CURSE) {
                com.dominiontrademarketing.kingdomcore.curse.Curses.usePower(player);
            }
        });
    }
}
