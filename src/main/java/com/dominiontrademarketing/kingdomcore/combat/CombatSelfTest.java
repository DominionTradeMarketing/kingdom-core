package com.dominiontrademarketing.kingdomcore.combat;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.gear.WeaponRolls;
import com.dominiontrademarketing.kingdomcore.registry.ModEffects;
import com.dominiontrademarketing.kingdomcore.skills.Abilities;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.FakePlayer;

/** Boot-check tests for combat: Better Combat data for our weapons, and dodge, stagger, heavy attacks and combos. */
public final class CombatSelfTest {
    private CombatSelfTest() {}

    /** Every Kingdom Core weapon has a Better Combat swing file whose parent preset exists. */
    public static String weaponAttributes(MinecraftServer server) {
        List<String> bad = new ArrayList<>();
        int checked = 0;
        for (Item item : BuiltInRegistries.ITEM) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            if (!id.getNamespace().equals(KingdomCore.MODID) || !WeaponRolls.isWeapon(item)) continue;
            checked++;
            ResourceLocation file = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "weapon_attributes/" + id.getPath() + ".json");
            var res = server.getResourceManager().getResource(file);
            if (res.isEmpty()) {
                bad.add(id.getPath() + " has no swing file");
                continue;
            }
            try (var reader = res.get().openAsReader()) {
                JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
                ResourceLocation parent = ResourceLocation.parse(json.get("parent").getAsString());
                ResourceLocation parentFile = ResourceLocation.fromNamespaceAndPath(parent.getNamespace(), "weapon_attributes/" + parent.getPath() + ".json");
                if (server.getResourceManager().getResource(parentFile).isEmpty()) bad.add(id.getPath() + ": no preset " + parent);
            } catch (Exception e) {
                bad.add(id.getPath() + ": " + e);
            }
        }
        if (checked < 15) bad.add("only " + checked + " weapons found");
        return bad.isEmpty() ? "OK " + checked + " weapons" : "FAIL " + String.join("; ", bad);
    }

    /** Dodge, stagger, heavy attacks, combos and the numbers toggle, on real mobs. */
    public static String run(ServerLevel level, FakePlayer hero, BlockPos center) {
        List<String> bad = new ArrayList<>();
        Combat.reset();
        List<Monster> mobs = new ArrayList<>();
        try {
            hero.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            kinds(bad);
            dodge(bad, level, hero, center, mobs);
            stagger(bad, level, hero, center, mobs);
            heavy(bad, level, hero, center, mobs);
            combos(bad, level, hero, center, mobs);
            ricochet(bad, level, hero, center, mobs);
            if (!CombatFx.numbersOn(hero)) bad.add("numbers start off");
            CombatFx.setNumbers(hero, false);
            if (CombatFx.numbersOn(hero)) bad.add("numbers didn't turn off");
            CombatFx.setNumbers(hero, true);
            if (!CombatFx.numbersOn(hero)) bad.add("numbers didn't turn back on");
        } finally {
            mobs.forEach(m -> m.discard());
            hero.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            Combat.reset();
        }
        return bad.isEmpty() ? "OK dodge, counter, stagger, heavy lunge/slam, shatter, combust, ricochet, numbers toggle" : "FAIL " + String.join("; ", bad);
    }

    private static void kinds(List<String> bad) {
        check(bad, "sword", Combat.kind(new ItemStack(Items.IRON_SWORD)), "blade");
        check(bad, "axe", Combat.kind(new ItemStack(Items.IRON_AXE)), "heavy");
        check(bad, "bow", Combat.kind(new ItemStack(Items.BOW)), "ranged");
        check(bad, "hand", Combat.kind(ItemStack.EMPTY), "fists");
        Item knife = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "alley_knife"));
        check(bad, "alley knife", Combat.kind(new ItemStack(knife)), "light");
        Item hammer = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "gatekeeper_hammer"));
        check(bad, "gatekeeper hammer", Combat.kind(new ItemStack(hammer)), "heavy");
    }

    private static void check(List<String> bad, String what, String got, String want) {
        if (!want.equals(got)) bad.add(what + " swings as " + got + ", not " + want);
    }

    private static void dodge(List<String> bad, ServerLevel level, FakePlayer hero, BlockPos center, List<Monster> mobs) {
        Monster mob = spawn(level, center.offset(2, 0, 0), mobs);
        var hit = hero.damageSources().mobAttack(mob);
        if (Dodge.avoids(hero, hit)) bad.add("safe without dodging");
        if (!Dodge.use(hero, 0)) bad.add("dodge refused");
        if (Dodge.use(hero, 0)) bad.add("dodge has no cooldown");
        if (!Dodge.avoids(hero, hit)) bad.add("dodge didn't avoid a mob hit");
        if (Dodge.avoids(hero, hero.damageSources().fall())) bad.add("dodge avoided fall damage");
        // the dodged hit opened a counter: the next hit is stronger, once
        Dodge.forget(hero.getUUID());
        float plain = hitOnce(hero, mob, 4f);
        Dodge.use(hero, 0);
        Dodge.avoids(hero, hit);
        float counter = hitOnce(hero, mob, 4f);
        if (counter < plain * 1.4f) bad.add("counter hit " + counter + " vs plain " + plain);
        float after = hitOnce(hero, mob, 4f);
        if (after > plain * 1.1f) bad.add("counter used twice");
        Dodge.forget(hero.getUUID());
    }

    private static void stagger(List<String> bad, ServerLevel level, FakePlayer hero, BlockPos center, List<Monster> mobs) {
        Monster mob = spawn(level, center.offset(2, 0, 2), mobs);
        Monster other = spawn(level, center.offset(3, 0, 2), mobs);
        float fresh = hitOnce(hero, other, 4f);
        int hits = 0;
        while (!mob.hasEffect(ModEffects.STAGGERED) && hits < 8) {
            hitOnce(hero, mob, 8f);
            hits++;
            if (hits == 1 && mob.hasEffect(ModEffects.STAGGERED)) bad.add("one bare-hand hit staggered");
        }
        if (!mob.hasEffect(ModEffects.STAGGERED)) {
            bad.add("no stagger after " + hits + " hits (bar " + Stagger.fill(mob, level.getServer().getTickCount()) + ")");
            return;
        }
        float staggered = hitOnce(hero, mob, 4f);
        if (staggered < fresh * 1.2f) bad.add("staggered enemy took " + staggered + " vs " + fresh);
        // a staggered enemy's swing misses
        float before = other.getHealth();
        other.invulnerableTime = 0;
        other.hurt(mob.damageSources().mobAttack(mob), 4f);
        if (other.getHealth() < before) bad.add("staggered enemy still landed a hit");
        // no stagger lock: immune right after
        mob.removeEffect(ModEffects.STAGGERED);
        for (int i = 0; i < 4; i++) hitOnce(hero, mob, 8f);
        if (mob.hasEffect(ModEffects.STAGGERED)) bad.add("staggered again with no break");
    }

    private static void heavy(List<String> bad, ServerLevel level, FakePlayer hero, BlockPos center, List<Monster> mobs) {
        Monster mob = spawn(level, center.offset(-2, 0, 0), mobs);
        Monster near = spawn(level, center.offset(-3, 0, 1), mobs);
        ItemStack axe = new ItemStack(Items.IRON_AXE);
        WeaponRolls.write(axe, new com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings.Roll("common", 0, java.util.Map.of(), "", 0, "Test", ""));
        hero.setItemInHand(InteractionHand.MAIN_HAND, axe);
        float plain = hitOnce(hero, mob, 6f);
        HeavyAttacks.armForTest(hero);
        float nearBefore = near.getHealth();
        float heavy = hitOnce(hero, mob, 6f);
        if (heavy < plain * 1.4f) bad.add("heavy axe hit " + heavy + " vs plain " + plain);
        if (near.getHealth() >= nearBefore) bad.add("slam didn't hit the enemy next to the target");
        hero.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }

    private static void combos(List<String> bad, ServerLevel level, FakePlayer hero, BlockPos center, List<Monster> mobs) {
        Monster mob = spawn(level, center.offset(-2, 0, -2), mobs);
        ItemStack axe = new ItemStack(Items.IRON_AXE);
        WeaponRolls.write(axe, new com.dominiontrademarketing.kingdomcore.rules.WeaponRollSettings.Roll("common", 0, java.util.Map.of(), "", 0, "Test", ""));
        hero.setItemInHand(InteractionHand.MAIN_HAND, axe);
        HeavyAttacks.armForTest(hero);
        float heavy = hitOnce(hero, mob, 6f);
        mob.setTicksFrozen(mob.getTicksRequiredToFreeze() + 100);
        HeavyAttacks.armForTest(hero);
        float shatter = hitOnce(hero, mob, 6f);
        if (shatter < heavy * 1.3f) bad.add("shatter " + shatter + " vs heavy " + heavy);
        if (mob.isFullyFrozen()) bad.add("shatter didn't break the ice");
        hero.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

        mob.removeEffect(ModEffects.STAGGERED);
        mob.setRemainingFireTicks(200);
        float plainSkill = skillHit(hero, mob, "fireball", 4f);
        float combust = skillHit(hero, mob, "meteor", 4f);
        if (combust < plainSkill * 1.25f) bad.add("combust " + combust + " vs " + plainSkill);
        mob.clearFire();
    }

    // ------------------------------------------------------------ helpers

    private static float hitOnce(FakePlayer hero, Monster mob, float amount) {
        mob.setHealth(mob.getMaxHealth());
        mob.invulnerableTime = 0;
        float before = mob.getHealth();
        mob.hurt(hero.damageSources().playerAttack(hero), amount);
        return before - mob.getHealth();
    }

    private static float skillHit(FakePlayer hero, Monster mob, String skill, float amount) {
        mob.setHealth(mob.getMaxHealth());
        mob.invulnerableTime = 0;
        float before = mob.getHealth();
        Abilities.asSkill(skill, () -> Abilities.hit(hero, mob, amount));
        return before - mob.getHealth();
    }

    /** A vindicator: no armor, not undead, and 24 health so test hits never kill it. AI off so it stays put. */
    /** Archer's Ricochet: a fully drawn arrow hit bounces a second arrow into the next enemy; a bounce never bounces again. */
    private static void ricochet(List<String> bad, ServerLevel level, FakePlayer hero, BlockPos center, List<Monster> mobs) {
        var r = com.dominiontrademarketing.kingdomcore.data.KingdomData.get(level.getServer()).player(hero.getUUID());
        String classBefore = r.classId;
        java.util.Set<String> before = r.skills.get("archer");
        java.util.Set<String> owned = new java.util.HashSet<>(before == null ? java.util.Set.of() : before);
        owned.add("full_quiver");
        r.skills.put("archer", owned);
        r.classId = "archer";
        try {
            Monster first = spawn(level, center.offset(4, 0, 4), mobs);
            spawn(level, center.offset(7, 0, 4), mobs);
            net.minecraft.world.entity.projectile.Arrow shot = new net.minecraft.world.entity.projectile.Arrow(level, hero, new ItemStack(Items.ARROW), null);
            shot.setCritArrow(true);
            java.util.function.Supplier<Integer> bounces = () -> level.getEntitiesOfClass(net.minecraft.world.entity.projectile.AbstractArrow.class,
                    first.getBoundingBox().inflate(10), a -> a.getTags().contains(com.dominiontrademarketing.kingdomcore.skills.Passives.RICOCHET)).size();
            com.dominiontrademarketing.kingdomcore.skills.Passives.ricochet(hero, first, shot);
            int made = bounces.get();
            if (made != 1) bad.add("ricochet made " + made + " bounce arrows, not 1");
            var bounce = level.getEntitiesOfClass(net.minecraft.world.entity.projectile.AbstractArrow.class, first.getBoundingBox().inflate(10),
                    a -> a.getTags().contains(com.dominiontrademarketing.kingdomcore.skills.Passives.RICOCHET));
            if (!bounce.isEmpty()) {
                if (bounce.get(0).getOwner() != hero) bad.add("ricochet arrow isn't the archer's");
                com.dominiontrademarketing.kingdomcore.skills.Passives.ricochet(hero, first, bounce.get(0));
                if (bounces.get() != made) bad.add("a ricochet arrow bounced again");
            }
            net.minecraft.world.entity.projectile.Arrow weak = new net.minecraft.world.entity.projectile.Arrow(level, hero, new ItemStack(Items.ARROW), null);
            com.dominiontrademarketing.kingdomcore.skills.Passives.ricochet(hero, first, weak);
            if (bounces.get() != made) bad.add("a half drawn arrow bounced");
            level.getEntitiesOfClass(net.minecraft.world.entity.projectile.AbstractArrow.class, first.getBoundingBox().inflate(10),
                    a -> a.getTags().contains(com.dominiontrademarketing.kingdomcore.skills.Passives.RICOCHET)).forEach(a -> a.discard());
        } finally {
            r.classId = classBefore;
            if (before == null) r.skills.remove("archer");
            else r.skills.put("archer", before);
        }
    }

    private static Monster spawn(ServerLevel level, BlockPos pos, List<Monster> mobs) {
        Monster m = EntityType.VINDICATOR.create(level);
        m.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 0);
        m.finalizeSpawn(level, level.getCurrentDifficultyAt(pos), MobSpawnType.COMMAND, null);
        m.setNoAi(true);
        m.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        level.addFreshEntity(m);
        mobs.add(m);
        return m;
    }
}
