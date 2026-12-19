package com.dominiontrademarketing.kingdomcore.boss;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.skills.Abilities;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.entity.PartEntity;

/**
 * Boot check: every way a class deals damage gets through to every gate boss, so any class can solo any boss.
 * Three paths, as the game uses them: a sword hit (Warrior, Assassin, Bastion and anyone's melee), an arrow (Archer)
 * and a skill or Mage staff bolt ({@link Abilities#hit}). Each lands on the part a player could reach (Hydra heads,
 * Naga segments) or the boss itself. Boss-specific rules are set up the way the fight gets there: the Lich with its
 * shield down, the Alpha Yeti provoked by arrows, the Hydra both normal (chip damage) and winded (full damage).
 */
public final class BossSoloSelfTest {
    private BossSoloSelfTest() {}

    /** Checks the first of {@code bosses}. Returns "ok ..." or what failed. */
    public static String run(ServerLevel level, List<Entity> bosses, BlockPos center) {
        if (bosses.isEmpty() || !(bosses.get(0) instanceof LivingEntity boss)) return "no boss";
        String id = EntityType.getKey(boss.getType()).toString();
        FakePlayer tester = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        tester.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
        Entity hitbox = reachable(boss);
        tester.moveTo(boss.getX() + 4, boss.getY(), boss.getZ(), 0, 0);
        tester.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, boss.getBoundingBox().getCenter());

        if (id.equals("twilightforest:lich")) {
            CompoundTag t = new CompoundTag();
            boss.saveWithoutId(t);
            t.putInt("ShieldStrength", 0);
            t.putInt("MinionsToSummon", 0);
            boss.load(t);
        }
        List<String> bad = new ArrayList<>();
        if (AlphaYetiRules.isAlphaYeti(boss)) {
            // An archer alone: arrows bounce off while it throws ice, until three of them provoke its rampage.
            boolean provoked = false;
            for (int i = 0; i < AlphaYetiRules.ARROWS_TO_PROVOKE; i++) provoked = AlphaYetiRules.arrowHit(tester, boss);
            if (!provoked || !AlphaYetiRules.flag(boss, "canRampage")) bad.add("arrows don't provoke the rampage");
        }
        // A part that blocks on purpose (the Snow Queen's ice shields) isn't the only thing in reach: then the boss is.
        float melee = dealt(boss, () -> hitbox.hurt(tester.damageSources().playerAttack(tester), 7f));
        Entity target = hitbox;
        if (melee <= 0 && hitbox != boss) {
            melee = dealt(boss, () -> boss.hurt(tester.damageSources().playerAttack(tester), 7f));
            target = boss;
        }
        if (melee <= 0) bad.add("sword");
        Entity shotAt = target;

        Arrow arrow = new Arrow(level, tester, new ItemStack(Items.ARROW), null);
        float shot = dealt(boss, () -> shotAt.hurt(tester.damageSources().arrow(arrow, tester), 6f));
        arrow.discard();
        if (shot <= 0) bad.add("arrow");

        HydraFight.forgetWeakHits(); // earlier checks this tick (the arena's mechanics check) used the same fake player
        float skill = dealt(boss, () -> Abilities.hit(tester, boss, 6f));
        if (skill <= 0) bad.add("skill/bolt");

        String extra = "";
        if (BossParts.isHydra(boss) && boss instanceof Mob hydra) {
            // Any time: a real sword swing on its neck or body chips it (play test: "couldn't hit him at all").
            HydraFight.forgetWeakHits();
            PartEntity<?> body = firstNonHead(boss);
            float chip = 0;
            if (body != null) {
                var swing = new AttackEntityEvent(tester, body);
                chip = dealt(boss, () -> NeoForge.EVENT_BUS.post(swing));
                if (chip <= 0) bad.add("sword swing on its body did nothing");
            }
            // Winded: hits anywhere count in full, swords included (the melee window).
            HydraFight.forgetWeakHits();
            HydraFight.forceExposed(hydra);
            float full = dealt(boss, () -> Abilities.hit(tester, boss, 6f));
            if (full < 5.5f) bad.add("winded skill hit only " + full);
            // One weak-spot hit per player per half second, so ticking skills can't melt it.
            float again = dealt(boss, () -> Abilities.hit(tester, boss, 6f));
            if (again > 0) bad.add("a second weak-spot hit in the same tick landed " + again);
            HydraFight.forgetWeakHits();
            PartEntity<?> neck = firstNonHead(boss);
            if (neck != null) {
                var swing = new AttackEntityEvent(tester, neck);
                float sword = dealt(boss, () -> NeoForge.EVENT_BUS.post(swing));
                if (!swing.isCanceled() || sword <= 0) bad.add("winded sword hit didn't land in full");
            }
            HydraFight.clearState(boss);
            // Far away: nothing lands (Twilight Forest's anti-snipe rule), and we say so instead of failing silently.
            tester.moveTo(boss.getX() + 30, boss.getY(), boss.getZ(), 0, 0);
            float far = dealt(boss, () -> Abilities.hit(tester, boss, 6f));
            if (far > 0) bad.add("hit from 30 blocks landed");
            extra = " chip=" + chip + " winded=" + full;
        }
        tester.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        return (bad.isEmpty() ? "ok" : "FAIL " + bad) + " (sword " + melee + ", arrow " + shot + ", skill " + skill + extra + ")";
    }

    private static float dealt(LivingEntity boss, Runnable hit) {
        boss.setHealth(boss.getMaxHealth());
        boss.invulnerableTime = 0;
        boss.hurtTime = 0;
        float before = boss.getHealth();
        hit.run();
        return before - boss.getHealth();
    }

    /** The part a melee player would hit: the lowest part (Hydra heads hang above), or the boss. */
    private static Entity reachable(LivingEntity boss) {
        PartEntity<?>[] parts = boss.getParts();
        if (parts == null || parts.length == 0) return boss;
        Entity best = boss;
        for (PartEntity<?> part : parts) {
            if (!part.isPickable() || BossParts.inactive(part)) continue;
            if (best == boss || part.getY() < best.getY()) best = part;
        }
        return best;
    }

    private static PartEntity<?> firstNonHead(LivingEntity boss) {
        PartEntity<?>[] parts = boss.getParts();
        if (parts == null) return null;
        for (PartEntity<?> part : parts) {
            if (part.isPickable() && !BossParts.inactive(part) && !BossParts.isHead(part)) return part;
        }
        return null;
    }
}
