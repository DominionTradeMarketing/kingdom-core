package com.dominiontrademarketing.kingdomcore.dungeon;

import com.dominiontrademarketing.kingdomcore.rules.BossBalance;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * Applies the balance pass (rules/BossBalance, fix #17) to gate bosses: more health when spawned (before party
 * scaling), and more damage to players from the boss and anything it shoots. The boss carries its dungeon id in a tag.
 */
public final class ChapterScaling {
    private ChapterScaling() {}

    static final String TAG_PREFIX = "kingdom_core_chapter_";
    static final ResourceLocation HEALTH = ResourceLocation.fromNamespaceAndPath("kingdom_core", "chapter_health");

    /** Tags a freshly made gate boss with its dungeon and gives it the chapter's health. */
    static void apply(Entity boss, String dungeonId) {
        boss.addTag(TAG_PREFIX + dungeonId);
        double mult = BossBalance.health(dungeonId);
        if (mult == 1.0 || !(boss instanceof LivingEntity le)) return;
        var health = le.getAttribute(Attributes.MAX_HEALTH);
        if (health == null) return;
        health.addOrReplacePermanentModifier(new AttributeModifier(HEALTH, mult - 1, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
        le.setHealth(le.getMaxHealth());
    }

    /** The dungeon id a gate boss was tagged with, or null. */
    static String dungeonOf(Entity e) {
        if (e == null) return null;
        for (String tag : e.getTags()) if (tag.startsWith(TAG_PREFIX)) return tag.substring(TAG_PREFIX.length());
        return null;
    }

    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer)) return;
        String id = dungeonOf(event.getSource().getEntity());
        if (id == null) id = dungeonOf(event.getSource().getDirectEntity());
        if (id == null) return;
        double mult = BossBalance.damage(id);
        if (mult != 1.0) event.setAmount((float) (event.getAmount() * mult));
    }
}
