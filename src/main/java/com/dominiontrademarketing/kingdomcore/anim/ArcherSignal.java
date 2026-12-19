package com.dominiontrademarketing.kingdomcore.anim;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.skills.ArcherAmmo;
import com.dominiontrademarketing.kingdomcore.skills.Passives;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Only endpoints go over the wire. Simultaneous arrows share one packet per shooter and tick. */
public record ArcherSignal(List<Cue> cues) implements CustomPacketPayload {
    public enum Kind { SHOT, FULL, FAN, SNARE, BLAST, RAIN, PIERCE, THROUGH, VOLLEY, FINISH, BOUNCE, CANOPY }
    enum Phase { START, BLOCK, ENTITY }
    record Cue(Kind kind, Phase phase, int id, Vec3 at, Vec3 direction) {}
    private static final Map<AbstractArrow, Kind> FLIGHTS = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<Integer, List<Cue>>> QUEUE = new WeakHashMap<>();
    private static final int LIMIT = 32;

    public static void register(IEventBus bus) {
        bus.addListener(ArcherSignal::registerPayload);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ArcherSignal::launch);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ArcherSignal::impact);
        NeoForge.EVENT_BUS.addListener(ArcherSignal::flush);
        NeoForge.EVENT_BUS.addListener(ArcherSignal::unload);
    }

    public static <T extends AbstractArrow> T mark(T arrow, Kind kind) {
        FLIGHTS.put(arrow, kind);
        return arrow;
    }

    public static void point(ServerPlayer player, Kind kind, Vec3 position) {
        queue(player.serverLevel(), player.getId(), new Cue(kind, Phase.START, player.getId(),
                position, player.getViewVector(1)));
    }

    private static void launch(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || event.loadedFromDisk()
                || !(event.getEntity() instanceof AbstractArrow a) || a.tickCount != 0
                || !(a.getOwner() instanceof ServerPlayer p)) return;
        Kind kind = FLIGHTS.get(a);
        if (kind == null) {
            if (a.getTags().contains(Passives.RICOCHET)) kind = Kind.BOUNCE;
            else if (p.getMainHandItem().getItem() instanceof BowItem && ArcherAmmo.isArcher(p)
                    && !a.getTags().contains(com.dominiontrademarketing.kingdomcore.skills.Abilities.SKILL_PROJECTILE)) {
                kind = a.isCritArrow() ? Kind.FULL : Kind.SHOT;
            } else return;
            mark(a, kind);
        }
        queue(level, p.getId(), new Cue(kind, Phase.START, a.getId(), a.position(), a.getDeltaMovement().normalize()));
    }

    private static void impact(ProjectileImpactEvent event) {
        if (!(event.getProjectile() instanceof AbstractArrow a) || !(a.level() instanceof ServerLevel level)) return;
        Kind kind = FLIGHTS.get(a);
        var hit = event.getRayTraceResult();
        if (kind == null || hit.getType() == HitResult.Type.MISS || !(a.getOwner() instanceof ServerPlayer p)) return;
        FLIGHTS.remove(a);
        queue(level, p.getId(), new Cue(kind, hit.getType() == HitResult.Type.BLOCK ? Phase.BLOCK : Phase.ENTITY,
                a.getId(), hit.getLocation(), a.getDeltaMovement().normalize()));
    }

    private static void queue(ServerLevel level, int owner, Cue cue) {
        var group = QUEUE.computeIfAbsent(level, l -> new LinkedHashMap<>()).computeIfAbsent(owner, i -> new ArrayList<>());
        if (group.size() < LIMIT) group.add(cue);
    }

    private static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel world) QUEUE.remove(world);
    }

    private static void flush(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var batches = QUEUE.remove(level);
        if (batches == null) return;
        for (var group : batches.values()) {
            Vec3 c = group.getFirst().at;
            PacketDistributor.sendToPlayersNear(level, null, c.x, c.y, c.z, 64, new ArcherSignal(List.copyOf(group)));
        }
    }

    static final Type<ArcherSignal> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "archer_signal"));
    private static final Kind[] KINDS = Kind.values();
    private static final Phase[] PHASES = Phase.values();
    private static final StreamCodec<ByteBuf, Cue> CUE = StreamCodec.of((buf, cue) -> {
        buf.writeByte(cue.kind.ordinal());
        buf.writeByte(cue.phase.ordinal());
        ByteBufCodecs.VAR_INT.encode(buf, cue.id);
        buf.writeDouble(cue.at.x).writeDouble(cue.at.y).writeDouble(cue.at.z);
        buf.writeByte((int) Math.round(cue.direction.x * 127));
        buf.writeByte((int) Math.round(cue.direction.y * 127));
        buf.writeByte((int) Math.round(cue.direction.z * 127));
    }, buf -> {
        int kind = buf.readUnsignedByte(), phase = buf.readUnsignedByte();
        int id = ByteBufCodecs.VAR_INT.decode(buf);
        var at = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
        var dir = new Vec3(buf.readByte(), buf.readByte(), buf.readByte()).normalize();
        if (kind >= KINDS.length || phase >= PHASES.length || !Double.isFinite(at.x + at.y + at.z))
            throw new IllegalArgumentException("Invalid Archer effect");
        return new Cue(KINDS[kind], PHASES[phase], id, at, dir);
    });
    static final StreamCodec<ByteBuf, ArcherSignal> CODEC = CUE.apply(ByteBufCodecs.list(LIMIT))
            .map(ArcherSignal::new, ArcherSignal::cues);

    @Override public Type<ArcherSignal> type() { return TYPE; }

    private static void registerPayload(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, CODEC, (data, ctx) -> ctx.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) ArcherFx.receive(data);
        }));
    }
}
