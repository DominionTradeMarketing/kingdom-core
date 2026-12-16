package com.dominiontrademarketing.kingdomcore.enemy;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * The Greenwood elves leave you alone until you chop trees in their grove, or hit one of them.
 * Then every elf nearby hunts you for a while.
 */
public final class Grove {
    public static final int RADIUS = 24;
    /** How long elves stay angry, in ticks (2 minutes). */
    public static final int ANGER_TICKS = 2400;

    private Grove() {}

    /** Something an elf can be: archers and wardens. */
    public interface Elf {
        void angerAt(LivingEntity target);
    }

    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled() || !(event.getPlayer() instanceof ServerPlayer player) || player.isCreative()) return;
        if (!event.getState().is(BlockTags.LOGS)) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (alert(level, player, new AABB(event.getPos()).inflate(RADIUS)) > 0) {
            player.displayClientMessage(Component.literal("The Greenwood elves saw you cut their trees!").withStyle(ChatFormatting.DARK_GREEN), true);
        }
    }

    /** Makes every elf in the box angry at the target. @return how many */
    public static int alert(ServerLevel level, LivingEntity target, AABB box) {
        List<Monster> elves = level.getEntitiesOfClass(Monster.class, box, m -> m instanceof Elf && m.isAlive());
        for (Monster m : elves) ((Elf) m).angerAt(target);
        return elves.size();
    }
}
