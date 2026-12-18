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
public record KingdomActionPayload(int action, int input) implements CustomPacketPayload {
    /** Movement keys held when the key was pressed: bit 0 forward, 1 back, 2 left, 3 right. Used by dodges such as Roll. */
    public static final int FORWARD = 1, BACK = 2, LEFT = 4, RIGHT = 8;

    public KingdomActionPayload(int action) {
        this(action, 0);
    }

    public static final int COMPANION = 4;
    /** Turns the held blueprint a quarter. */
    public static final int ROTATE = 5;
    /** The curse key: werewolf turns, vampire bat dash. */
    public static final int CURSE = 6;
    /** The dodge key (tap Left Alt), any class. */
    public static final int DODGE = 7;
    /** Moves, raises or picks up the held blueprint's ghost; input is one of Blueprints.FORWARD ... PICK_UP. */
    public static final int BLUEPRINT = 8;

    public static final Type<KingdomActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "action"));
    public static final StreamCodec<ByteBuf, KingdomActionPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, KingdomActionPayload::action,
            ByteBufCodecs.VAR_INT, KingdomActionPayload::input,
            KingdomActionPayload::new);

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
                com.dominiontrademarketing.kingdomcore.skills.Abilities.setMoveInput(player, payload.input());
                Skills.useSlot(player, payload.action());
            } else if (payload.action() == COMPANION) {
                player.sendSystemMessage(CompanionManager.toggle(player));
            } else if (payload.action() == ROTATE) {
                com.dominiontrademarketing.kingdomcore.kingdom.Blueprints.rotate(player);
            } else if (payload.action() == BLUEPRINT) {
                com.dominiontrademarketing.kingdomcore.kingdom.Blueprints.control(player, payload.input());
            } else if (payload.action() == DODGE) {
                com.dominiontrademarketing.kingdomcore.combat.Dodge.use(player, payload.input());
            } else if (payload.action() == CURSE) {
                com.dominiontrademarketing.kingdomcore.curse.Curses.usePower(player);
            }
        });
    }
}
