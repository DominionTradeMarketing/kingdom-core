package com.dominiontrademarketing.kingdomcore.anim;

import java.util.List;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Fixed world anchors chosen by the server, independent of subsequent aiming, movement or dodges. */
public record MageEffect(Kind kind, List<Vec3> points) implements CustomPacketPayload {
    public enum Kind {
        FIRE(12, 2), BOLT(9, 2), CHAIN(9, 2), BLINK(10, 2), NOVA(15, 1),
        FALL(30, 1), CRATER(17, 1), STORM(120, 1), BURST(11, 1);

        final int ticks;
        final int anchors;

        Kind(int ticks, int anchors) {
            this.ticks = ticks;
            this.anchors = anchors;
        }
    }

    public MageEffect {
        points = List.copyOf(points);
        if (points.size() < kind.anchors || points.size() > (kind == Kind.CHAIN ? 6 : kind.anchors)) {
            throw new IllegalArgumentException("Invalid Mage effect anchor count");
        }
        for (Vec3 p : points) {
            if (!Double.isFinite(p.x) || !Double.isFinite(p.y) || !Double.isFinite(p.z)) {
                throw new IllegalArgumentException("Non-finite spell position");
            }
        }
    }

    static final Type<MageEffect> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "mage_effect"));
    private static final StreamCodec<ByteBuf, Vec3> POSITION = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Vec3::x, ByteBufCodecs.DOUBLE, Vec3::y, ByteBufCodecs.DOUBLE, Vec3::z, Vec3::new);
    static final StreamCodec<ByteBuf, MageEffect> CODEC = StreamCodec.composite(
            ByteBufCodecs.idMapper(i -> Kind.values()[i], Kind::ordinal), MageEffect::kind,
            POSITION.apply(ByteBufCodecs.list(6)), MageEffect::points, MageEffect::new);

    @Override public Type<MageEffect> type() { return TYPE; }

    public static void send(ServerLevel level, Kind kind, Vec3... points) {
        MageEffect effect = new MageEffect(kind, List.of(points));
        Vec3 center = effect.points.getFirst();
        PacketDistributor.sendToPlayersNear(level, null, center.x, center.y, center.z, 64, effect);
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) MageCastFx.receive(payload);
        }));
    }
}
