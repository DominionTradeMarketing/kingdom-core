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
        s.stay = false;
        s.ridden.clear();
        s.upgrades.clear();
        java.util.Collections.fill(s.bags, net.minecraft.world.item.ItemStack.EMPTY);
        PlayerRecord r = KingdomData.get(level.getServer()).player(hero.getUUID());
        long coinsBefore = r.coins;
        hero.stopRiding();
        hero.moveTo(center.getX() + 0.5, center.getY(), center.getZ() + 0.5, 0, 0);
        // earlier boot-check parts leave the hero "in a fight", which (rightly) blocks the whistle
        com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager.forgetCombat(hero.getUUID());

        // on foot: the strong-swimmer bonus (mounts themselves trot over water, checked in the agent play test)
        com.dominiontrademarketing.kingdomcore.qol.Swimming.apply(hero);
        if (com.dominiontrademarketing.kingdomcore.qol.Swimming.speed(hero) < 1.5) bad.add("no strong-swimmer bonus (swim speed x" + com.dominiontrademarketing.kingdomcore.qol.Swimming.speed(hero) + ")");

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
            String a = Mounts.modelAsset(model);
            for (String f : new String[] {"geo/entity/" + a + ".geo.json", "animations/entity/" + a + ".animation.json", "textures/entity/" + a + ".png"}) {
                if (MountSelfTest.class.getResource("/assets/kingdom_core/" + f) == null) bad.add("missing " + f);
            }
            // the animations the mount plays: idle/walk/run (+ fly for flyers)
            String anims = resourceText("/assets/kingdom_core/animations/entity/" + a + ".animation.json");
            List<String> need = new ArrayList<>(List.of("idle", "walk", "run"));
            for (MountDefinition def : Mounts.all().values()) if (def.model().equals(model) && def.flies() && !need.contains("fly")) need.add("fly");
            for (String n : need) if (!anims.contains("\"" + n + "\"")) bad.add(a + " has no " + n + " animation");
        }
        // gaits: a mount moving right at the walk/run line keeps its gait instead of flipping every tick
        int g = 0;
        int flips = 0;
        for (int i = 0; i < 40; i++) {
            int n = GeoMountEntity.nextGait(g, i % 2 == 0 ? 0.21 : 0.23);
            if (i > 0 && n != g) flips++;
            g = n;
        }
        // the rider's keys: press forward and the legs move at once; let go and they stop at once
        if (GeoMountEntity.gaitForInput(0, 1f, 0f, 0.0) != 1) bad.add("pressing forward from a stop doesn't start the walk at once");
        if (GeoMountEntity.gaitForInput(2, 0f, 0f, 0.05) != 0) bad.add("letting go doesn't stop the legs at once");
        if (GeoMountEntity.gaitForInput(1, 1f, 0f, 0.3) != 2) bad.add("at full speed with forward held it doesn't gallop");
        if (flips > 0) bad.add("the gait flips " + flips + " times at a steady pace near the run line");
        if (GeoMountEntity.nextGait(1, 0.5) != 2 || GeoMountEntity.nextGait(2, 0.1) != 1 || GeoMountEntity.nextGait(2, 0.0) != 0
                || GeoMountEntity.nextGait(0, 0.1) != 1) bad.add("gaits don't follow the speed (idle, walk, run)");
        for (MountDefinition def : Mounts.all().values()) {
            for (MountDefinition.Coat coat : def.coats().values()) {
                net.minecraft.resources.ResourceLocation tex = net.minecraft.resources.ResourceLocation.tryParse(coat.texture());
                if (tex != null && tex.getNamespace().equals("kingdom_core")
                        && MountSelfTest.class.getResource("/assets/kingdom_core/" + tex.getPath()) == null) bad.add(def.id() + " coat texture missing " + tex);
            }
            for (String perk : def.perks()) if (MountPerks.describe(perk).equals(perk)) bad.add(def.id() + " unknown perk " + perk);
        }
        // the ladder makes sense: the harder a mount is to get, the better it is. Quest beasts beat the starter horse and
        // each has a perk; rare boss mounts beat every quest beast of their kind; Roost beasts fly and each has its own edge.
        if (starter != null) {
            double bestQuestSpeed = 0, bestQuestHealth = 0;
            for (MountDefinition def : Mounts.all().values()) {
                if (def.source().equals("stable") && !def.requiresQuest().isEmpty()) {
                    if (def.perks().isEmpty()) bad.add(def.id() + " is a quest mount with no perk");
                    if (def.speed() <= starter.speed() || def.health() <= starter.health()) bad.add(def.id() + " (quest mount) isn't both faster and tougher than the starter " + starter.id());
                    bestQuestSpeed = Math.max(bestQuestSpeed, def.speed());
                    bestQuestHealth = Math.max(bestQuestHealth, def.health());
                }
            }
            java.util.Set<String> roostEdges = new java.util.HashSet<>();
            for (MountDefinition def : Mounts.all().values()) {
                if (def.source().equals("boss")) {
                    if (def.speed() <= bestQuestSpeed) bad.add(def.id() + " (rare boss mount) isn't faster than every quest mount");
                    if (def.health() <= bestQuestHealth && !def.flies() && def.speed() < bestQuestSpeed + 0.04) bad.add(def.id() + " (rare boss mount) is neither tougher nor clearly faster than the quest mounts");
                } else if (def.source().equals("roost")) {
                    if (!def.flies()) bad.add(def.id() + " (Roost beast) can't fly");
                    if (def.speed() <= starter.speed() || def.health() <= starter.health()) bad.add(def.id() + " (Roost beast) doesn't beat the starter horse");
                    String edge = def.perks() + "/" + def.speed() + "/" + def.health() + "/" + def.armor();
                    if (!roostEdges.add(edge)) bad.add(def.id() + " (Roost beast) is the same as another Roost beast: give it its own edge");
                } else if (def.source().equals("stable") && def.requiresQuest().isEmpty()) {
                    // the other free horses are side-grades of the starter: faster or tougher, never both
                    if (def.speed() > starter.speed() && def.health() > starter.health()) bad.add(def.id() + " (free horse) is plain better than the starter");
                }
            }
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
                // only enemies hurt it: never a player, a player's arrow or spell, fire, lava, a blast or a fall
                float hp = m.getHealth();
                var src = level.damageSources();
                m.hurt(src.playerAttack(hero), 10f);
                m.hurt(src.indirectMagic(hero, hero), 10f);
                m.hurt(src.explosion(hero, hero), 10f);
                m.hurt(src.thorns(hero), 10f);
                m.hurt(src.generic(), 10f);
                m.hurt(src.magic(), 10f);
                m.hurt(src.inFire(), 10f);
                m.hurt(src.lava(), 10f);
                m.hurt(src.fall(), 10f);
                m.clearFire();
                if (m.getHealth() < hp) bad.add("a player, a player's skill or the world hurt the mount");
                m.hurt(enemyHit(level), 4f);
                if (m.getHealth() >= hp) bad.add("an enemy couldn't hurt the mount");
                m.setHealth(m.getMaxHealth());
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
                after.hurt(enemyHit(level), 1000f);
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

            // getting a mount is always free (person's rule 2026-12-18); only reviving a knocked-out one costs coins
            for (MountDefinition def : Mounts.all().values()) if (def.price() != 0) bad.add(def.id() + " costs " + def.price() + " coins to get");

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

            progress(level, hero, starter, s, r, bad);
            bossMounts(level, hero, s, bad);
            roostMounts(level, hero, s, bad);

            // a tight spot (something right over the player's head): the mount appears on open ground next to them
            BlockPos head = BlockPos.containing(hero.getX(), hero.getY() + 1, hero.getZ());
            var was = level.getBlockState(head);
            level.setBlockAndUpdate(head, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            try {
                s.readyAt = 0;
                Mounts.sendHome(hero, false);
                String tight = Mounts.whistle(hero).getString();
                MountEntity t = Mounts.outFor(hero);
                if (t == null) bad.add("no mount under a low ceiling: " + tight);
                else if (t.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(head))) bad.add("mount placed inside a block");
                Mounts.sendHome(hero, false);
            } finally {
                level.setBlockAndUpdate(head, was);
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

        // one mount per player: a second copy of the owner's mount (lost chunk, glitch) is removed; the real one stays
        if (starter != null) {
            s.owned.add(starter.id());
            s.active = starter.id();
            s.readyAt = 0;
            hero.stopRiding();
            Mounts.sendHome(hero, false);
            Mounts.whistle(hero);
            MountEntity real = Mounts.outFor(hero);
            MountEntity copy = Mounts.entityTypeFor(starter).create(level);
            if (real == null) bad.add("whistle gave no mount for the one-mount check");
            else if (copy != null) {
                copy.setup(starter, s.coat(starter), hero);
                copy.summoned = true;
                copy.moveTo(real.getX() + 2, real.getY(), real.getZ(), 0, 0);
                level.addFreshEntity(copy);
                if (!Mounts.isCurrent(real)) bad.add("the whistled mount isn't counted as current");
                if (Mounts.isCurrent(copy)) bad.add("a second copy counts as the current mount");
                copy.tick();
                if (!copy.isRemoved()) {
                    bad.add("a second copy of the mount stayed in the world");
                    copy.discard();
                }
                if (real.isRemoved()) bad.add("removing the copy removed the real mount");
                // stepping off: goes home after leave_seconds, unless the player set it to stay
                long now = level.getGameTime();
                real.lastRidden = now - Mounts.settings().leaveSeconds() * 20L;
                if (!Mounts.shouldLeave(real, s, now)) bad.add("mount didn't go home " + Mounts.settings().leaveSeconds() + "s after stepping off");
                real.lastRidden = now - 1;
                if (Mounts.shouldLeave(real, s, now)) bad.add("mount went home right after stepping off");
                MountMenus.stay(hero, true);
                real.lastRidden = now - 20L * 60 * 60;
                if (!s.stay || Mounts.shouldLeave(real, s, now)) bad.add("'stay' didn't keep the mount out");
                MountMenus.stay(hero, false);
                if (s.stay) bad.add("'stay' didn't turn off");
            }
            if (Mounts.settings().leaveSeconds() != 3) bad.add("leave_seconds is " + Mounts.settings().leaveSeconds() + ", expected 3");
        }

        hero.stopRiding();
        Mounts.sendHome(hero, false);
        s.stay = false;
        s.owned.clear();
        s.active = "";
        s.coats.clear();
        s.readyAt = 0;
        s.ridden.clear();
        s.upgrades.clear();
        java.util.Collections.fill(s.bags, net.minecraft.world.item.ItemStack.EMPTY);
        data.setDirty();
        r.coins = coinsBefore;
        hero.moveTo(center.getX() + 0.5, center.getY(), center.getZ() + 0.5, 0, 0);
        return verdict(bad, "mounts=" + Mounts.all().size());
    }

    /** A clan's top-level Beast Roost lends its beast (a flyer) to members; losing the Roost takes it back. */
    private static void roostMounts(ServerLevel level, FakePlayer hero, MountData.Stable s, List<String> bad) {
        var kd = KingdomData.get(level.getServer());
        var existing = kd.clanOf(hero.getUUID());
        var clan = existing != null ? existing : new com.dominiontrademarketing.kingdomcore.data.Clan("mountroost", "MountRoost", hero.getUUID());
        if (existing == null) kd.clans().put(clan.id, clan);
        var roost = new com.dominiontrademarketing.kingdomcore.data.Clan.PlacedModule(9997, "beast_roost", "sylvan", 2, BlockPos.ZERO, 0, 0);
        clan.modules.add(roost);
        try {
            int roostMounts = 0;
            for (MountDefinition def : Mounts.all().values()) {
                if (def.fromRoost().isEmpty()) continue;
                roostMounts++;
                if (!Mounts.ROOST_THEMES.contains(def.fromRoost())) bad.add(def.id() + " has unknown Roost theme " + def.fromRoost());
                if (!def.flies()) bad.add(def.id() + " (a Roost beast) doesn't fly");
                s.owned.remove(def.id());
                s.given.remove(def.id());
            }
            if (roostMounts != Mounts.ROOST_THEMES.size()) bad.add(roostMounts + " Roost mounts for " + Mounts.ROOST_THEMES.size() + " themes");
            Mounts.syncRoost(hero);
            if (s.owned.contains("roost_sylvan")) bad.add("a level 2 Roost already lends its beast");
            roost.level = Mounts.settings().roostLevel();
            Mounts.syncRoost(hero);
            if (!s.owned.contains("roost_sylvan")) bad.add("a top-level Roost didn't lend its beast");
            if (s.owned.contains("roost_dread")) bad.add("got another theme's Roost beast");
            s.active = "roost_sylvan";
            s.readyAt = 0;
            Mounts.sendHome(hero, false);
            Mounts.whistle(hero);
            MountEntity m = Mounts.outFor(hero);
            if (m == null || !(m instanceof GeoMountEntity) || !m.flies()) bad.add("the Roost beast didn't come, or can't fly");
            clan.modules.remove(roost);
            Mounts.syncRoost(hero);
            if (s.owned.contains("roost_sylvan")) bad.add("kept the Roost beast after the Roost was gone");
            if ("roost_sylvan".equals(s.active)) bad.add("the whistle still calls a beast that went home to the Roost");
            if (Mounts.outFor(hero) != null && "roost_sylvan".equals(Mounts.outFor(hero).mountId())) bad.add("the lent beast stayed out");
            // an operator's /kingdom mount give keeps a Roost flyer without any Roost (for trying mounts out)
            Mounts.give(hero, "roost_dread");
            Mounts.syncRoost(hero);
            if (!s.owned.contains("roost_dread")) bad.add("a Roost flyer given by an operator was taken back");
            s.owned.remove("roost_dread");
            s.given.remove("roost_dread");
            if ("roost_dread".equals(s.active)) s.active = s.owned.isEmpty() ? "" : s.owned.iterator().next();
        } finally {
            clan.modules.remove(roost);
            if (existing == null) kd.clans().remove(clan.id);
            Mounts.sendHome(hero, false);
        }
    }

    /** Rare boss mounts go to everyone who helps (once), and the flyer climbs, tires and glides. */
    private static void bossMounts(ServerLevel level, FakePlayer hero, MountData.Stable s, List<String> bad) {
        int bosses = 0;
        MountDefinition flyer = null;
        for (MountDefinition def : Mounts.all().values()) {
            if (def.fromBoss().isEmpty()) continue;
            bosses++;
            if (com.dominiontrademarketing.kingdomcore.boss.RareBosses.byId(def.fromBoss()) == null) bad.add(def.id() + " comes from unknown boss " + def.fromBoss());
            if (def.soldAtStable() || def.starter()) bad.add(def.id() + " is a boss mount but also sold");
            s.owned.remove(def.id());
            Mounts.onRareBossKilled(hero, def.fromBoss());
            if (!s.owned.contains(def.id())) bad.add("helping defeat " + def.fromBoss() + " didn't give the " + def.name());
            int owned = s.owned.size();
            Mounts.onRareBossKilled(hero, def.fromBoss());
            if (s.owned.size() != owned) bad.add("a second " + def.fromBoss() + " kill gave another mount");
            if (def.flies()) flyer = def;
        }
        if (bosses < 3) bad.add("only " + bosses + " boss mounts");
        Mounts.onRareBossKilled(hero, "grimtooth"); // a boss with no mount: nothing happens
        if (flyer == null) {
            bad.add("no flying mount");
            return;
        }
        s.active = flyer.id();
        s.readyAt = 0;
        Mounts.sendHome(hero, false);
        Mounts.whistle(hero);
        MountEntity m = Mounts.outFor(hero);
        if (m == null) {
            bad.add("the " + flyer.name() + " didn't come");
            return;
        }
        if (!m.flies() || m.maxWingStamina() != Math.round(flyer.flightSeconds() * 20)) bad.add("flyer wings " + m.maxWingStamina());
        if (m.canJump()) bad.add("a flyer still has the charge jump");
        // riding feel: pace builds up over half a second from a quick start, eases back when forward is let go
        float pace = MountEntity.START_PACE;
        if (pace < 0.3f || pace > 0.6f) bad.add("start pace " + pace);
        for (int i = 0; i < 5; i++) pace = MountEntity.nextPace(pace, true);
        if (pace <= MountEntity.START_PACE || pace >= 1f) bad.add("pace after 5 ticks " + pace);
        for (int i = 0; i < 6; i++) pace = MountEntity.nextPace(pace, true);
        if (pace != 1f) bad.add("pace after 11 ticks " + pace);
        for (int i = 0; i < 4; i++) pace = MountEntity.nextPace(pace, false);
        if (Math.abs(pace - MountEntity.START_PACE) > 1e-4f) bad.add("pace after letting go " + pace);
        var climb = MountEntity.climbKey;
        try {
            m.setOnGround(false);
            m.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            MountEntity.climbKey = () -> true;
            for (int i = 0; i < 5; i++) m.fly();
            if (m.getDeltaMovement().y <= 0.2) bad.add("holding jump didn't climb: " + m.getDeltaMovement().y);
            if (m.wingStamina != m.maxWingStamina() - 5) bad.add("climbing didn't use wing stamina");
            m.wingStamina = 0;
            double before = m.getDeltaMovement().y;
            m.fly();
            if (m.getDeltaMovement().y >= before) bad.add("tired wings still climb");
            MountEntity.climbKey = () -> false;
            for (int i = 0; i < 40; i++) m.fly();
            double y = m.getDeltaMovement().y;
            if (y >= 0 || y < -0.25) bad.add("glide fall speed " + y);
            m.setOnGround(true);
            m.fly();
            if (m.wingStamina <= 0) bad.add("landing didn't refill the wings");
        } finally {
            MountEntity.climbKey = climb;
        }
        Mounts.sendHome(hero, false);
    }

    /** Mount levels from riding, Stable upgrades (coins, ranks, stats on the mount) and saddlebags that keep their items. */
    private static void progress(ServerLevel level, FakePlayer hero, MountDefinition starter, MountData.Stable s, PlayerRecord r, List<String> bad) {
        MountSettings set = Mounts.settings();
        // levels
        if (MountProgress.level(0, set) != 1) bad.add("0 blocks isn't level 1");
        if (MountProgress.level(Long.MAX_VALUE / 2, set) != set.maxLevel()) bad.add("lots of riding doesn't reach the top level");
        if (MountProgress.level(set.levelBlocks().get(1), set) != 2) bad.add("level 2 threshold off by one");
        if (set.maxLevel() < 2 || MountProgress.nextLevelAt(0, set) != set.levelBlocks().get(1)) bad.add("next level blocks wrong");
        if (MountProgress.nextLevelAt(Long.MAX_VALUE / 2, set) != -1) bad.add("top level still has a next level");

        s.active = starter.id();
        Mounts.sendHome(hero, false);
        Mounts.whistle(hero);
        MountEntity m = Mounts.outFor(hero);
        if (m == null) {
            bad.add("no mount for the upgrade checks");
            return;
        }
        double baseSpeed = m.getAttributeBaseValue(Attributes.MOVEMENT_SPEED);
        if (Math.abs(baseSpeed - starter.speed()) > 1e-6) bad.add("a fresh level 1 mount isn't at its data file speed");
        // riding to level 2 (the server tick counts blocks; here we add them and fire the level-up)
        s.ridden.put(starter.id(), (long) set.levelBlocks().get(1));
        Mounts.levelUp(hero, m, starter, s);
        if (Math.abs(m.getAttributeBaseValue(Attributes.MOVEMENT_SPEED) - MountProgress.speed(starter, 2, 0, set)) > 1e-6) bad.add("level 2 didn't speed the mount up");
        if (set.levelHealth() > 0 && m.getMaxHealth() <= starter.health()) bad.add("level 2 didn't add health");
        if (!MountProgress.levelText(starter, s).startsWith("Lv 2")) bad.add("level text " + MountProgress.levelText(starter, s));

        // upgrades: can't afford, buy each rank, capped
        for (MountUpgrade u : MountUpgrade.values()) {
            r.coins = 0;
            MountMenus.upgrade(hero, u.id());
            if (s.upgrade(u) != 0) bad.add(u.id() + " bought with no coins");
            int total = u.costs(set).stream().mapToInt(Integer::intValue).sum();
            r.coins = total;
            for (int i = 0; i < u.maxRank(set); i++) MountMenus.upgrade(hero, u.id());
            if (s.upgrade(u) != u.maxRank(set)) bad.add(u.id() + " rank " + s.upgrade(u) + " after buying every rank");
            if (r.coins != 0) bad.add(u.id() + " cost " + (total - r.coins) + " instead of " + total);
            r.coins = 10_000;
            MountMenus.upgrade(hero, u.id());
            if (s.upgrade(u) != u.maxRank(set) || r.coins != 10_000) bad.add(u.id() + " went past its top rank");
        }
        if (MountMenus.upgrade(hero, "no_such_upgrade").getString().contains("fitted")) bad.add("a made-up upgrade was sold");
        int shoes = s.upgrade(MountUpgrade.HORSESHOES), barding = s.upgrade(MountUpgrade.BARDING);
        if (Math.abs(m.getAttributeBaseValue(Attributes.MOVEMENT_SPEED) - MountProgress.speed(starter, 2, shoes, set)) > 1e-6) bad.add("horseshoes didn't speed up the mount that's out");
        if (Math.abs(m.getAttributeBaseValue(Attributes.ARMOR) - MountProgress.armor(starter, barding, set)) > 1e-6) bad.add("barding didn't armor the mount that's out");
        // a fresh whistle keeps everything
        Mounts.sendHome(hero, false);
        Mounts.whistle(hero);
        MountEntity again = Mounts.outFor(hero);
        if (again == null || Math.abs(again.getAttributeBaseValue(Attributes.MOVEMENT_SPEED) - MountProgress.speed(starter, 2, shoes, set)) > 1e-6
                || Math.abs(again.getHealth() - again.getMaxHealth()) > 0.01) {
            bad.add("level and upgrades lost on the next whistle");
        }

        // saddlebags: open, store, survive a knock out and a save
        if (MountBags.cantOpen(hero) != null) bad.add("bags won't open: " + MountBags.cantOpen(hero));
        MountBags.BagContainer bag = new MountBags.BagContainer(hero, s.upgrade(MountUpgrade.SADDLEBAGS) * 9);
        if (bag.getContainerSize() != Math.min(3, s.upgrade(MountUpgrade.SADDLEBAGS)) * 9) bad.add("bag size " + bag.getContainerSize());
        bag.setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 5));
        bag.stopOpen(hero);
        if (again != null) again.hurt(enemyHit(level), 1000f);
        if (s.bags.get(0).getItem() != net.minecraft.world.item.Items.DIAMOND || s.bags.get(0).getCount() != 5) bad.add("bag item lost after a knock out");
        if (MountBags.cantOpen(hero) == null) bad.add("bags opened with no mount out");
        var saved = s.save(level.registryAccess());
        MountData.Stable loaded = MountData.Stable.load(saved, level.registryAccess());
        if (loaded.bags.get(0).getCount() != 5 || loaded.upgrade(MountUpgrade.BARDING) != barding || loaded.ridden(starter) != s.ridden(starter)) {
            bad.add("bags, upgrades or blocks ridden not saved");
        }
        s.readyAt = 0;
        java.util.Collections.fill(s.bags, net.minecraft.world.item.ItemStack.EMPTY);
        s.upgrades.clear();
        s.ridden.clear();
    }

    /** A hit from an enemy (a zombie), the only thing that can hurt a mount. */
    private static net.minecraft.world.damagesource.DamageSource enemyHit(ServerLevel level) {
        var zombie = net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
        return level.damageSources().mobAttack(zombie);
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

    private static String resourceText(String path) {
        try (var in = MountSelfTest.class.getResourceAsStream(path)) {
            return in == null ? "" : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return "";
        }
    }

    private static String verdict(List<String> bad, String notes) {
        return (bad.isEmpty() ? "OK" : "FAIL " + bad) + (notes.isEmpty() ? "" : " " + notes);
    }
}
