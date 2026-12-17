package com.dominiontrademarketing.kingdomcore.mount;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.npc.NpcEntity;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Boot check (CI): plays the mount loop with a fake player. Claim the free horse at the Stablemaster, whistle it
 * (you end up riding it), whistle again (it goes home), buy and switch mounts, change coats, players and falls
 * can't hurt it, knock it out (it rests), patch it up, and a mount nobody whistled for never joins the world.
 */
public final class MountSelfTest {
    private MountSelfTest() {}

    public static String run(ServerLevel level, FakePlayer hero, BlockPos center) {
        List<String> bad = new ArrayList<>();
        MountData data = MountData.get(level.getServer());
        MountData.Stable s = data.of(hero.getUUID());
        s.owned.clear();
        s.active = "";
        s.coats.clear();
        s.readyAt = 0;
        PlayerRecord r = KingdomData.get(level.getServer()).player(hero.getUUID());
        long coinsBefore = r.coins;
        hero.stopRiding();
        hero.moveTo(center.getX() + 0.5, center.getY(), center.getZ() + 0.5, 0, 0);
        // earlier boot-check parts leave the hero "in a fight", which (rightly) blocks the whistle
        com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager.forgetCombat(hero.getUUID());

        // data files
        if (Mounts.all().size() < 3) bad.add("only " + Mounts.all().size() + " mounts loaded");
        MountDefinition starter = Mounts.all().values().stream().filter(MountDefinition::starter).findFirst().orElse(null);
        if (starter == null) bad.add("no starter mount");
        MountDefinition forSale = Mounts.all().values().stream().filter(MountDefinition::soldAtStable).findFirst().orElse(null);
        if (forSale == null) bad.add("nothing for sale at the Stable");
        for (MountDefinition def : Mounts.all().values()) {
            if (def.coats().isEmpty()) bad.add(def.id() + " has no coats");
            if (Mounts.entityTypeFor(def).create(level) == null) bad.add(def.id() + " entity can't be made");
        }
        for (String model : Mounts.GEO.keySet()) {
            for (String f : new String[] {"geo/entity/mount_" + model + ".geo.json", "animations/entity/mount_" + model + ".animation.json",
                    "textures/entity/mount_" + model + ".png"}) {
                if (MountSelfTest.class.getResource("/assets/kingdom_core/" + f) == null) bad.add("missing " + f);
            }
        }
        for (MountDefinition def : Mounts.all().values()) {
            for (MountDefinition.Coat coat : def.coats().values()) {
                net.minecraft.resources.ResourceLocation tex = net.minecraft.resources.ResourceLocation.tryParse(coat.texture());
                if (tex != null && tex.getNamespace().equals("kingdom_core")
                        && MountSelfTest.class.getResource("/assets/kingdom_core/" + tex.getPath()) == null) bad.add(def.id() + " coat texture missing " + tex);
            }
            for (String perk : def.perks()) if (MountPerks.describe(perk).equals(perk)) bad.add(def.id() + " unknown perk " + perk);
        }
        if (starter == null || forSale == null) return verdict(bad, "");

        // no mount yet
        String msg = Mounts.whistle(hero).getString();
        if (!msg.contains("Stablemaster")) bad.add("whistle with no mount said: " + msg);
        if (Mounts.outFor(hero) != null) bad.add("a mount came with none owned");

        NpcEntity npc = NpcManager.spawn(level, center.getX() + 2.5, center.getY(), center.getZ() + 0.5, 90f, NpcManager.Role.STABLEMASTER);
        try {
            MountMenus.open(hero);
            MountMenus.claim(hero);
            if (!s.owned.contains(starter.id()) || !starter.id().equals(s.active)) bad.add("claim didn't give the " + starter.name());
            MountMenus.claim(hero);
            if (s.owned.size() != 1) bad.add("claimed twice");
            if (!starter.id().equals(s.active)) bad.add("first mount isn't the active one");

            // whistle: on it straight away, with the data file's stats
            String called = Mounts.whistle(hero).getString();
            MountEntity m = Mounts.outFor(hero);
            if (m == null) {
                bad.add("whistle brought no mount: " + called);
            } else {
                // NeoForge fake players can't ride anything (FakePlayer.startRiding is always false), so riding itself
                // is checked by the agent play test with a real client
                if (!m.isSaddled() || !m.isTamed()) bad.add("not saddled and tame");
                if (Math.abs(m.getMaxHealth() - starter.health()) > 0.01) bad.add("health " + m.getMaxHealth());
                if (Math.abs(m.getAttributeBaseValue(Attributes.MOVEMENT_SPEED) - starter.speed()) > 1e-6) bad.add("speed wrong");
                if (!m.texture().equals(starter.texture(starter.defaultCoat()))) bad.add("coat texture " + m.texture());
                if (m.shouldBeSaved()) bad.add("mount would be saved with the world");
                // players and falls don't hurt it
                float hp = m.getHealth();
                m.hurt(level.damageSources().playerAttack(hero), 10f);
                m.hurt(level.damageSources().fall(), 10f);
                if (m.getHealth() < hp) bad.add("a player or a fall hurt the mount");
                if (m.causeFallDamage(30f, 1f, level.damageSources().fall())) bad.add("fall damage");
            }
            // whistle again while it's out (not riding): it comes over instead of a second one appearing
            Mounts.whistle(hero);
            MountEntity again = Mounts.outFor(hero);
            if (again == null || again == m) bad.add("whistling with the mount out didn't bring it over");
            if (m != null && !m.isRemoved()) bad.add("two mounts out at once");
            // home
            Mounts.sendHome(hero, true);
            if (Mounts.outFor(hero) != null || hero.isPassenger()) bad.add("sending it home didn't work");
            if (again != null && !again.isRemoved()) bad.add("mount still in the world after going home");

            // buy another and switch while it's out
            r.coins = forSale.price() + 5;
            Mounts.whistle(hero);
            MountMenus.buy(hero, forSale.id());
            if (!s.owned.contains(forSale.id()) || !forSale.id().equals(s.active)) bad.add("buying didn't make the " + forSale.name() + " active");
            if (r.coins != 5) bad.add("buying cost " + (forSale.price() + 5 - r.coins));
            MountMenus.buy(hero, forSale.id());
            if (r.coins != 5) bad.add("bought twice");
            MountMenus.choose(hero, starter.id());
            MountEntity after = Mounts.outFor(hero);
            if (after == null || !starter.id().equals(after.mountId())) bad.add("switching while out didn't swap the mount");
            // coats
            String other = starter.coats().keySet().stream().filter(c -> !c.equals(starter.defaultCoat())).findFirst().orElse(null);
            if (other != null) {
                MountMenus.coat(hero, other);
                if (after != null && !after.texture().equals(starter.texture(other))) bad.add("coat didn't change on the mount");
                if (!other.equals(s.coat(starter))) bad.add("coat not saved");
            }
            MountMenus.coat(hero, "no_such_coat");

            // knocked out: rests, then the Stablemaster patches it up
            if (after != null) {
                after.hurt(level.damageSources().generic(), 1000f);
                if (after.isAlive()) bad.add("mount survived 1000 damage");
                if (Mounts.outFor(hero) != null) bad.add("knocked-out mount still counted as out");
                if (Mounts.recoverySeconds(hero) <= 0) bad.add("no rest after a knock out");
                if (!Mounts.whistle(hero).getString().contains("resting")) bad.add("whistle worked while resting");
                r.coins = Mounts.settings().healCost();
                MountMenus.heal(hero);
                if (Mounts.recoverySeconds(hero) != 0 || r.coins != 0) bad.add("patch up didn't work");
                Mounts.whistle(hero);
                if (Mounts.outFor(hero) == null) bad.add("whistle failed after the patch up");
                Mounts.sendHome(hero, false);
            }

            // quest-locked mounts and every perk
            for (MountDefinition def : Mounts.all().values()) {
                if (def.requiresQuest().isEmpty() || !def.soldAtStable()) continue;
                r.completedQuests.remove(def.requiresQuest());
                r.coins = def.price();
                s.owned.remove(def.id());
                MountMenus.buy(hero, def.id());
                if (s.owned.contains(def.id())) bad.add(def.id() + " bought before its quest");
                if (com.dominiontrademarketing.kingdomcore.data.Definitions.quests().get(def.requiresQuest()) == null) bad.add(def.id() + " needs missing quest " + def.requiresQuest());
                r.completedQuests.add(def.requiresQuest());
                MountMenus.buy(hero, def.id());
                if (!s.owned.contains(def.id())) bad.add(def.id() + " not bought after its quest");
                r.completedQuests.remove(def.requiresQuest());
                MountEntity mount = Mounts.outFor(hero);
                if (mount == null || !def.id().equals(mount.mountId()) || hero.getVehicle() != mount) {
                    Mounts.sendHome(hero, false);
                    Mounts.summon(hero);
                    mount = Mounts.outFor(hero);
                }
                if (mount == null || !def.id().equals(mount.mountId())) {
                    bad.add(def.id() + " didn't come to the whistle");
                    continue;
                }
                if (mount.getType() != Mounts.entityTypeFor(def)) bad.add(def.id() + " wrong body");
                if (Math.abs(mount.getAttributeBaseValue(Attributes.STEP_HEIGHT) - def.step()) > 1e-6) bad.add(def.id() + " step height");
                perks(level, hero, mount, def, bad);
                Mounts.sendHome(hero, false);
            }

            // away from the Stablemaster: the journal opens, but nothing can be bought
            hero.moveTo(center.getX() - 10.5, center.getY(), center.getZ() + 0.5, 0, 0);
            MountMenus.open(hero);
            if (!MountMenus.buy(hero, forSale.id()).getString().contains("Stablemaster")) bad.add("bought away from the Stable");
        } finally {
            npc.discard();
        }

        // a mount nobody whistled for (an old save) never joins the world
        MountEntity stray = Mounts.HORSE.get().create(level);
        if (stray != null) {
            stray.moveTo(center.getX() + 0.5, center.getY(), center.getZ() + 4.5, 0, 0);
            level.addFreshEntity(stray);
            if (level.getEntity(stray.getUUID()) != null) {
                bad.add("a mount that wasn't whistled joined the world");
                stray.discard();
            }
        }

        hero.stopRiding();
        Mounts.sendHome(hero, false);
        s.owned.clear();
        s.active = "";
        s.coats.clear();
        s.readyAt = 0;
        data.setDirty();
        r.coins = coinsBefore;
        hero.moveTo(center.getX() + 0.5, center.getY(), center.getZ() + 0.5, 0, 0);
        return verdict(bad, "mounts=" + Mounts.all().size());
    }

    /** Each perk does what it says, with the hero riding {@code mount}. */
    private static void perks(ServerLevel level, FakePlayer hero, MountEntity mount, MountDefinition def, List<String> bad) {
        java.util.Map<java.util.UUID, Long> memory = MountPerks.newTrampleMemory();
        hero.removeAllEffects();
        for (String perk : def.perks()) {
            switch (perk) {
                case "night_vision" -> {
                    MountPerks.tick(mount, def, hero, memory);
                    if (!hero.hasEffect(net.minecraft.world.effect.MobEffects.NIGHT_VISION)) bad.add(def.id() + " gave no night vision");
                }
                case "fire_proof" -> {
                    MountPerks.tick(mount, def, hero, memory);
                    if (!hero.hasEffect(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE)) bad.add(def.id() + " gave no fire resistance");
                    float hp = mount.getHealth();
                    mount.hurt(level.damageSources().lava(), 4f);
                    if (mount.getHealth() < hp) bad.add(def.id() + " burned in lava");
                }
                case "trample" -> {
                    var zombie = net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
                    if (zombie == null) break;
                    zombie.moveTo(mount.getX(), mount.getY(), mount.getZ() - 0.8, 0, 0);
                    zombie.setNoAi(true);
                    level.addFreshEntity(zombie);
                    float before = zombie.getHealth();
                    mount.setDeltaMovement(0, 0, -0.4);
                    MountPerks.tick(mount, def, hero, memory);
                    if (zombie.isAlive() && zombie.getHealth() >= before) bad.add(def.id() + " didn't trample a zombie");
                    zombie.discard();
                    com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager.forgetCombat(hero.getUUID());
                    mount.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                }
                case "mountain_stride", "sand_stride" -> {
                    // the platform is smooth stone: no terrain bonus there, and none left over afterwards
                    MountPerks.tick(mount, def, hero, memory);
                    MountPerks.setTerrainBonus(mount, 0.3);
                    MountPerks.clear(mount);
                    if (mount.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(MountPerks.TERRAIN) != null) bad.add(def.id() + " terrain bonus stuck");
                }
                default -> bad.add(def.id() + " has unknown perk " + perk);
            }
        }
        hero.removeAllEffects();
    }

    private static String verdict(List<String> bad, String notes) {
        return (bad.isEmpty() ? "OK" : "FAIL " + bad) + (notes.isEmpty() ? "" : " " + notes);
    }
}
