package com.dominiontrademarketing.kingdomcore.anim;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import com.dominiontrademarketing.kingdomcore.skills.Abilities;
import com.dominiontrademarketing.kingdomcore.skills.ArcherAmmo;
import com.dominiontrademarketing.kingdomcore.skills.Passives;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.BowItem;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Sync class transitions once, then use vanilla equipment and use flags for continuous animation. */
final class ArcherSync {
    private static final Set<ServerPlayer> ACTIVE = Collections.newSetFromMap(new WeakHashMap<>());

    static void register() {
        NeoForge.EVENT_BUS.addListener(ArcherSync::tick);
        NeoForge.EVENT_BUS.addListener(ArcherSync::track);
        NeoForge.EVENT_BUS.addListener(ArcherSync::shot);
    }

    private static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.tickCount % 5 != 1) return;
        boolean archer = ArcherAmmo.isArcher(p);
        if (archer ? ACTIVE.add(p) : ACTIVE.remove(p)) {
            SkillAnims.send(p, archer ? "archer_on" : "archer_off");
        }
    }

    private static void track(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && event.getTarget() instanceof ServerPlayer p
                && ACTIVE.contains(p)) {
            PacketDistributor.sendToPlayer(viewer, new SkillAnims.Payload(p.getId(), "archer_on"));
        }
    }

    private static void shot(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() || !(event.getEntity() instanceof AbstractArrow a)
                || !(a.getOwner() instanceof ServerPlayer p) || a.tickCount != 0
                || a.getTags().contains(Abilities.SKILL_PROJECTILE) || a.getTags().contains(Passives.RICOCHET)
                || !(p.getMainHandItem().getItem() instanceof BowItem) || !ArcherAmmo.isArcher(p)) return;
        SkillAnims.send(p, "archer_loose");
    }

    private ArcherSync() {}
}
