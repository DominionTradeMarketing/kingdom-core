package com.dominiontrademarketing.kingdomcore.level;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.gear.WeaponRolls;
import com.dominiontrademarketing.kingdomcore.rules.LevelSettings;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/** Boot-check part for player levels: XP and level ups, rewards, stats, powers, name badge and the Level screen. */
public final class LevelSelfTest {
    private LevelSelfTest() {}

    public static String run(ServerLevel level, ServerPlayer hero) {
        List<String> bad = new ArrayList<>();
        KingdomData data = KingdomData.get(hero.server);
        PlayerRecord r = data.player(hero.getUUID());
        LevelSettings s = Levels.settings();
        int savedLevel = r.level;
        long savedXp = r.xp, savedCoins = r.coins;
        var savedOff = new java.util.LinkedHashSet<>(r.powersOff);
        List<ItemStack> savedInv = new ArrayList<>();
        for (int i = 0; i < hero.getInventory().getContainerSize(); i++) savedInv.add(hero.getInventory().getItem(i).copy());
        StringBuilder notes = new StringBuilder();
        boolean held = Levels.holdForTest;
        Levels.holdForTest = false;
        try {
            if (s.milestones().size() < 8) bad.add("levels.json didn't load (" + s.milestones().size() + " milestones)");

            // XP: two levels' worth from level 1 lands exactly on level 3
            r.level = 1;
            r.xp = 0;
            int gained = Levels.addXp(hero, s.need(1) + s.need(2), "test");
            if (gained != 2 || r.level != 3 || r.xp != 0) bad.add("XP curve: gained " + gained + ", now level " + r.level + " with " + r.xp + " XP");

            // milestone 5: coins and a rolled weapon of at least Uncommon
            hero.getInventory().clearContent();
            r.level = 4;
            r.xp = 0;
            long coins = r.coins;
            Levels.addXp(hero, s.need(4), "test");
            LevelSettings.Milestone m5 = s.milestone(5);
            if (r.level != 5) bad.add("didn't reach level 5");
            if (m5 != null && r.coins - coins != m5.coins()) bad.add("level 5 paid " + (r.coins - coins) + " coins, expected " + m5.coins());
            ItemStack reward = ItemStack.EMPTY;
            for (int i = 0; i < hero.getInventory().getContainerSize(); i++) {
                if (WeaponRolls.isRolled(hero.getInventory().getItem(i))) reward = hero.getInventory().getItem(i);
            }
            if (m5 != null && !m5.weapon().isEmpty()) {
                if (reward.isEmpty()) bad.add("no rolled weapon for level 5");
                else {
                    var roll = WeaponRolls.roll(reward);
                    var ws = com.dominiontrademarketing.kingdomcore.data.Definitions.weaponRolls();
                    if (roll == null || ws.rank(roll.rarity()) < ws.rank(m5.weapon())) bad.add("level 5 weapon below " + m5.weapon());
                    else notes.append("lv5=").append(reward.getHoverName().getString()).append(' ');
                }
            }

            hero.getInventory().clearContent(); // an empty hand, so a rolled weapon's random crits don't skew the hits below

            // stats: hearts
            Levels.refreshStats(hero);
            double extra = hero.getAttributeValue(Attributes.MAX_HEALTH) - hero.getAttributeBaseValue(Attributes.MAX_HEALTH);
            if (extra < s.bonusHearts(5) * 2 - 0.01) bad.add("level 5 max health bonus " + extra + ", expected " + s.bonusHearts(5) * 2);
            var speed = hero.getAttribute(Attributes.MOVEMENT_SPEED);
            var mod = speed == null ? null : speed.getModifier(Levels.SPEED);
            if (mod == null || Math.abs(mod.amount() - s.speedBonus(5)) > 1e-6) bad.add("level 5 walking speed bonus " + (mod == null ? "missing" : mod.amount()));

            // damage: level 11 hits 20% harder than level 1; Executioner doubles on a low enemy at 20
            Zombie z = EntityType.ZOMBIE.create(level);
            if (z == null) bad.add("couldn't make a test zombie");
            else {
                z.moveTo(hero.getX() + 2, hero.getY(), hero.getZ(), 0, 0);
                float d1 = hit(hero, z, r, 1), d11 = hit(hero, z, r, 11);
                if (Math.abs(d11 / d1 - s.damageMultiplier(11)) > 0.01) bad.add("level 11 damage x" + (d11 / d1) + ", expected x" + s.damageMultiplier(11));
                float d20 = hit(hero, z, r, 20);
                z.setHealth(z.getMaxHealth() * 0.1f);
                float d20low = hit(hero, z, r, 20);
                if (Math.abs(d20low / d20 - s.power("executioner_mult", 2)) > 0.01) bad.add("Executioner x" + (d20low / d20));
                if (Levels.killXp(z) <= 0) bad.add("a zombie kill gives no XP");
                notes.append("zombieXp=").append(Levels.killXp(z)).append(' ');
                Pig pig = EntityType.PIG.create(level);
                if (pig != null && Levels.killXp(pig) != 0) bad.add("a pig kill gives XP");
                z.discard();
                if (pig != null) pig.discard();
            }

            // Second Wind: heals a low player, then waits for its cooldown; not before level 10
            r.level = 9;
            hero.setHealth(2);
            if (Levels.secondWind(hero)) bad.add("Second Wind before level 10");
            r.level = 10;
            if (!Levels.secondWind(hero) || hero.getHealth() <= 2) bad.add("Second Wind didn't heal at level 10");
            hero.setHealth(2);
            if (Levels.secondWind(hero)) bad.add("Second Wind fired twice without a cooldown");

            // Heroic Leap: launches up, slam doesn't crash; can be switched off
            r.level = 40;
            Levels.leap(hero);
            if (hero.getDeltaMovement().y < 1) bad.add("Heroic Leap didn't launch");
            Levels.slam(hero);
            Levels.forget(hero.getUUID());
            hero.setDeltaMovement(0, 0, 0);
            LevelCommands.toggle(hero, "heroic_leap", false);
            if (Levels.has(hero, "heroic_leap")) bad.add("Heroic Leap still on after switching it off");
            LevelCommands.toggle(hero, "heroic_leap", true);

            // name badge and the Level screen
            r.level = 12;
            hero.refreshDisplayName();
            String shown = hero.getDisplayName().getString();
            if (!shown.startsWith("Lv 12 ")) bad.add("chat name is '" + shown + "'");
            LevelCommands.open(hero);
            if (s.ringLevel(2) <= 1) bad.add("tier 2 lands recommend level " + s.ringLevel(2));
        } finally {
            Levels.holdForTest = held;
            r.level = savedLevel;
            r.xp = savedXp;
            r.coins = savedCoins;
            r.powersOff.clear();
            r.powersOff.addAll(savedOff);
            hero.getInventory().clearContent();
            for (int i = 0; i < savedInv.size(); i++) hero.getInventory().setItem(i, savedInv.get(i));
            Levels.refreshStats(hero);
            hero.setHealth(hero.getMaxHealth());
            hero.refreshDisplayName();
            data.setDirty();
        }
        return bad.isEmpty() ? "OK " + notes.toString().trim() : "FAIL " + String.join("; ", bad);
    }

    /** Damage a level-{@code lv} player's 4-point hit does to {@code target} after every damage step. */
    private static float hit(ServerPlayer hero, Zombie target, PlayerRecord r, int lv) {
        r.level = lv;
        var e = new LivingIncomingDamageEvent(target, new DamageContainer(hero.damageSources().playerAttack(hero), 4f));
        NeoForge.EVENT_BUS.post(e);
        return e.getAmount();
    }
}
