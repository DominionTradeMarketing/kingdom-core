package com.dominiontrademarketing.kingdomcore.relic;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.rules.MiningSettings;
import com.dominiontrademarketing.kingdomcore.rules.RelicSettings;
import com.dominiontrademarketing.kingdomcore.rules.RelicSettings.Guardian;
import com.dominiontrademarketing.kingdomcore.rules.RelicSettings.Relic;
import com.dominiontrademarketing.kingdomcore.rules.RelicSettings.TrialType;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Boot check (CI) for the legendary relics, with two fake players: the settings are sound (items, guardians,
 * offerings, biomes), every site is chosen the same way twice and builds with its pedestal and the relic on show,
 * trials run (worthy, offering, waves, the three cups), one holder per relic and one relic per player, the item
 * always stays with its holder, relics go home (given back, holder away), clue pages, and each relic's power.
 * <p>
 * Not covered here (fake players can't): the real right-click on a pedestal block, a party mate's Fleece share,
 * what the sites look like.
 */
public final class RelicSelfTest {
    private RelicSelfTest() {}

    private static final Set<String> BOSSES = Set.of("naga", "lich", "minoshroom", "hydra", "knight_phantom", "ur_ghast", "alpha_yeti", "snow_queen");

    public static String run(ServerLevel level, FakePlayer hero, FakePlayer friend, BlockPos center) {
        List<String> bad = new ArrayList<>();
        MinecraftServer server = level.getServer();
        RelicSettings s = Relics.settings();
        if (s.relics().size() != 7) bad.add(s.relics().size() + " relics loaded, expected 7");
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        for (Relic r : s.relics().values()) {
            String id = r.id();
            Item item = RelicItems.item(id);
            if (item == Items.AIR || !(item instanceof RelicItems.Marker m) || !id.equals(m.relicId())) {
                bad.add(id + ": no relic item");
                continue;
            }
            if (new ItemStack(item).getMaxStackSize() != 1) bad.add(id + ": stacks");
            if (!BOSSES.contains(r.boss())) bad.add(id + ": unknown boss " + r.boss());
            if (r.bossName().isBlank() || r.legend().isBlank() || r.power().isBlank() || r.how().isBlank() || r.site().isBlank()) bad.add(id + ": a text is empty");
            if (r.power().length() > 200 || r.how().length() > 200) bad.add(id + ": power or how text is long");
            for (List<Guardian> wave : r.trial().waves()) {
                for (Guardian g : wave) if (!isMob(level, g.id())) bad.add(id + ": guardian " + g.id() + " isn't a mob");
            }
            for (String o : r.trial().offering()) {
                ResourceLocation rl = ResourceLocation.tryParse(o);
                if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) bad.add(id + ": offering " + o + " isn't an item");
            }
            for (String b : r.biomes()) {
                boolean tag = b.startsWith("#");
                ResourceLocation rl = ResourceLocation.tryParse(tag ? b.substring(1) : b);
                boolean ok = rl != null && (tag ? biomes.getTag(TagKey.create(Registries.BIOME, rl)).isPresent() : biomes.containsKey(rl));
                if (!ok) bad.add(id + ": no biome " + b);
            }
        }
        for (String a : RelicPowers.AMBUSH) if (!isMob(level, a)) bad.add("ambush enemy " + a + " isn't a mob");
        EntityType<?> knight = BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse("kingdom_core:grave_knight"));
        EntityType<?> wolf = BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse("kingdom_core:moss_wolf"));
        if (!knight.is(RelicPowers.UNDEAD) || !EntityType.ZOMBIE.is(RelicPowers.UNDEAD)) bad.add("the undead tag misses the Grave Knight or zombies");
        if (wolf.is(RelicPowers.UNDEAD)) bad.add("a Moss Wolf counts as undead");
        if (!new ItemStack(Items.RAW_IRON).is(RelicPowers.STONE_ORE) || new ItemStack(Items.DIAMOND).is(RelicPowers.STONE_ORE)) bad.add("the Stone's ore tag is wrong");
        if (!bad.isEmpty()) return verdict(bad, "");

        RelicState st = Relics.state(server);
        KingdomData data = KingdomData.get(server);
        PlayerRecord rec = data.player(hero.getUUID()), frec = data.player(friend.getUUID());
        int savedLevel = rec.level, fLevel = frec.level;
        long savedCoins = rec.coins, fCoins = frec.coins;
        Set<String> savedClears = new LinkedHashSet<>(rec.bossClears), fClears = new LinkedHashSet<>(frec.bossClears);
        BlockPos heroHome = hero.blockPosition(), friendHome = friend.blockPosition();
        float heroYaw = hero.getYRot();
        List<Entity> spawned = new ArrayList<>();
        Map<String, BlockPos> peds = new LinkedHashMap<>();
        int sitesBuilt = 0;
        try {
            Relics.TEST_PLAYERS.add(hero);
            Relics.TEST_PLAYERS.add(friend);
            clearRelics(hero);
            clearRelics(friend);
            rec.bossClears.clear();
            frec.bossClears.clear();
            rec.level = 1;

            // ---- sites: the same world always picks the same spot, inside the ring, apart from each other
            BlockPos town = EnemySpawns.center(server);
            for (Relic r : s.relics().values()) {
                st.entry(r.id()).placed = false;
                st.entry(r.id()).built = false;
            }
            for (Relic r : s.relics().values()) {
                int[] a = RelicSites.choose(level, r, st), b = RelicSites.choose(level, r, st);
                if (a[0] != b[0] || a[2] != b[2]) bad.add(r.id() + ": site choice isn't steady");
                double d = Math.hypot(a[0] - town.getX(), a[2] - town.getZ());
                if (d < r.ringMin() - 2 || d > r.ringMax() + 2) bad.add(r.id() + ": site " + Math.round(d) + " blocks out, ring " + r.ringMin() + "-" + r.ringMax());
                BlockPos at = RelicSites.ensurePlaced(server, r.id());
                if (at.getX() != a[0] || at.getZ() != a[2] || !st.entry(r.id()).placed) bad.add(r.id() + ": placing chose another spot");
            }
            List<Relic> all = new ArrayList<>(s.relics().values());
            for (int i = 0; i < all.size(); i++) {
                for (int j = i + 1; j < all.size(); j++) {
                    RelicState.Entry a = st.entry(all.get(i).id()), b = st.entry(all.get(j).id());
                    if (Math.hypot(a.x - b.x, a.z - b.z) < RelicSites.SPACING) bad.add(all.get(i).id() + " and " + all.get(j).id() + " rest too close together");
                }
            }

            // ---- every site builds: pedestal that knows its relic, the relic on show, room for guardians
            BlockPos row = town.offset(-720, 0, 0);
            int n = 0;
            for (Relic r : all) {
                BlockPos at = row.offset(0, 0, (n++ - 3) * 96);
                ChunkPos c = new ChunkPos(at);
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) level.getChunk(c.x + dx, c.z + dz);
                int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ());
                BlockPos ped = RelicSites.moveSite(level, r, at);
                peds.put(r.id(), ped);
                RelicState.Entry e = st.entry(r.id());
                if (!e.built || !e.pos().equals(ped)) bad.add(r.id() + ": site not marked built");
                if (!level.getBlockState(ped).is(RelicItems.PEDESTAL.get())) bad.add(r.id() + ": no pedestal at " + ped.toShortString());
                else if (!(level.getBlockEntity(ped) instanceof RelicItems.PedestalBlockEntity be) || !r.id().equals(be.relic())) bad.add(r.id() + ": pedestal doesn't know its relic");
                else sitesBuilt++;
                if (!level.getBlockState(ped.above()).isAir()) bad.add(r.id() + ": pedestal is covered");
                if (RelicSites.displays(level, ped).size() != 1) bad.add(r.id() + ": " + RelicSites.displays(level, ped).size() + " relics on show");
                RelicSites.showRelic(level, r.id(), e);
                if (RelicSites.displays(level, ped).size() != 1) bad.add(r.id() + ": shown twice");
                // only relics with guardians need standing room (the Sword in the Stone is ringed by water)
                boolean room = r.trial().type() != TrialType.WAVES;
                for (int tries = 0; tries < 4 && !room; tries++) room = !RelicSites.spot(level, ped, r.underground() ? 4 : 5, r.underground() ? 0 : 4).equals(ped.above());
                if (!room) bad.add(r.id() + ": nowhere for a guardian to stand");
                if (r.underground()) {
                    if (ped.getY() > surface - 10) bad.add(r.id() + ": not under the ground (pedestal Y " + ped.getY() + ", surface " + surface + ")");
                    if (!level.getFluidState(ped.offset(3, -1, 3)).is(net.minecraft.tags.FluidTags.WATER)) bad.add(r.id() + ": no water under the way down");
                    if (!level.getBlockState(ped.offset(-3, -1, -3)).is(Blocks.SOUL_SAND)) bad.add(r.id() + ": no way back up");
                }
            }
            if (!bad.isEmpty()) return verdict(bad, "");

            // ---- Excalibur: only the worthy may draw it
            Relic excalibur = s.relic("excalibur"), fleece = s.relic("golden_fleece"), grail = s.relic("holy_grail");
            stand(hero, peds.get("excalibur"));
            RelicSites.click(hero, peds.get("excalibur"));
            if (Relics.held(hero) != null) bad.add("drew Excalibur without beating the Lich");
            rec.bossClears.add("lich");
            RelicSites.click(hero, peds.get("excalibur"));
            if (Relics.held(hero) != null) bad.add("drew Excalibur under level " + excalibur.level());
            rec.level = excalibur.level();
            long claimsBefore = st.entry("excalibur").claims;
            RelicSites.click(hero, peds.get("excalibur"));
            if (!"excalibur".equals(Relics.held(hero)) || !Relics.carries(hero, "excalibur")) bad.add("the worthy hero couldn't draw Excalibur");
            if (st.entry("excalibur").claims != claimsBefore + 1) bad.add("claim not counted");
            if (!RelicSites.displays(level, peds.get("excalibur")).isEmpty()) bad.add("Excalibur still on show after it was drawn");
            if (!"Excalibur".equals(Relics.heldName(hero))) bad.add("held name " + Relics.heldName(hero));

            // one holder per relic, one relic per player
            frec.bossClears.add("lich");
            frec.level = excalibur.level();
            stand(friend, peds.get("excalibur"));
            RelicSites.click(friend, peds.get("excalibur"));
            if (Relics.held(friend) != null || Relics.claim(friend, "excalibur") == null) bad.add("two players hold Excalibur");
            if (Relics.claim(hero, "golden_fleece") == null) bad.add("one player holds two relics");

            // the item stays with its holder: copies fade, a lost one comes back, the old one is dead
            ItemStack real = find(hero, "excalibur");
            hero.getInventory().add(Relics.make("excalibur", 999));
            hero.getInventory().add(Relics.make("holy_grail", 0));
            friend.getInventory().add(real.copy());
            Relics.enforce(hero);
            Relics.enforce(friend);
            if (count(hero) != 1 || count(friend) != 0) bad.add("copies survived: hero " + count(hero) + ", friend " + count(friend));
            ItemStack old = find(hero, "excalibur").copy();
            clearRelics(hero);
            Relics.enforce(hero);
            if (count(hero) != 1 || !Relics.carries(hero, "excalibur")) bad.add("a lost relic didn't come back");
            if (Relics.isReal(hero, old)) bad.add("the copy left behind is still the relic");
            if (!Relics.isReal(hero, find(hero, "excalibur"))) bad.add("the returned relic isn't real");

            // the relic blade hits like the holder's own gear tier, never less than its base
            hold(hero, "excalibur");
            RelicItems.RelicBlade blade = (RelicItems.RelicBlade) RelicItems.item("excalibur");
            double low = RelicPowers.bladeDamage(hero, blade);
            rec.bossClears.addAll(BOSSES);
            rec.level = 60;
            double high = RelicPowers.bladeDamage(hero, blade);
            if (low < blade.baseDamage || high < low) bad.add("blade damage " + low + " then " + high + " (base " + blade.baseDamage + ")");
            RelicPowers.passive(hero);
            var attack = hero.getAttribute(Attributes.ATTACK_DAMAGE);
            // read the bonus itself: the hero's other stat bonuses multiply attack damage, as they do for any weapon
            var mod = attack.getModifier(RelicPowers.BLADE);
            double extra = mod == null ? 0 : mod.amount();
            hero.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            RelicPowers.passive(hero);
            if (attack.hasModifier(RelicPowers.BLADE)) bad.add("the blade bonus stayed after the blade left the hand");
            if (Math.abs(extra - (high - blade.baseDamage)) > 0.01) bad.add("blade bonus " + extra + ", expected " + (high - blade.baseDamage));
            Relics.enforce(hero);

            // Excalibur: +25% against the undead, and the wave of light reaches enemies in front
            BlockPos ep = peds.get("excalibur"), arena = peds.get("golden_fleece");
            arena(hero, arena);
            Mob undead = mob(level, "kingdom_core:grave_knight", hero.position().add(0, 0, 3), spawned);
            Mob living = mob(level, "kingdom_core:moss_wolf", hero.position().add(1.5, 0, 3), spawned);
            if (undead == null || living == null) {
                bad.add("couldn't bring out test enemies");
            } else {
                hero.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                float plainU = strike(hero, undead), plainL = strike(hero, living);
                Relics.enforce(hero);
                hold(hero, "excalibur");
                float holyU = strike(hero, undead), holyL = strike(hero, living);
                double bonus = 1 + excalibur.num("undead_bonus", 0.25);
                // armor takes a slightly smaller share of a bigger hit, so allow a little over the bonus
                if (plainU <= 0 || holyU / plainU < bonus - 0.03 || holyU / plainU > bonus + 0.12) bad.add("Excalibur on the undead: " + plainU + " then " + holyU + ", expected x" + bonus);
                if (plainL <= 0 || Math.abs(holyL / plainL - 1) > 0.03) bad.add("Excalibur on the living: " + plainL + " then " + holyL);
                heal(undead);
                heal(living);
                if (RelicPowers.lightWave(hero, undead, 2f, excalibur.num("wave_range", 7)) != 1) bad.add("the wave of light didn't hit the one other enemy in front");
                if (undead.getHealth() < undead.getMaxHealth()) bad.add("the wave of light hit its first target again");
            }

            // giving it back: home again, on show again, and the hero may earn another
            for (Entity e : spawned) e.discard();
            Relics.giveBack(hero, true);
            Relics.enforce(hero);
            if (Relics.held(hero) != null || count(hero) != 0) bad.add("gave Excalibur back but still has it");
            if (RelicSites.displays(level, ep).size() != 1) bad.add("Excalibur not back on show");

            // ---- Golden Fleece: one wave; the relic stays put until the guardians fall
            BlockPos fp = peds.get("golden_fleece");
            stand(hero, fp);
            rec.bossClears.clear();
            RelicSites.click(hero, fp);
            if (RelicSites.TRIALS.containsKey("golden_fleece")) bad.add("a trial began without the Naga beaten");
            rec.bossClears.add("naga");
            RelicSites.click(hero, fp);
            RelicSites.Trial t = RelicSites.TRIALS.get("golden_fleece");
            int want = 0;
            for (Guardian g : fleece.trial().waves().get(0)) want += g.count();
            if (t == null || t.alive.size() != want) {
                bad.add("Fleece trial: " + (t == null ? "didn't begin" : t.alive.size() + " guardians, expected " + want));
            } else {
                List<Mob> guards = mobs(level, t.alive);
                spawned.addAll(guards);
                if (guards.size() != want) bad.add("Fleece guardians can't be found (" + guards.size() + " of " + want + ")");
                if (guards.stream().anyMatch(g -> !g.getTags().contains(RelicSites.GUARD_TAG) || !g.isPersistenceRequired())) bad.add("a guardian isn't tagged or would despawn");
                Mob named = guards.stream().filter(Entity::hasCustomName).findFirst().orElse(null);
                if (named == null) {
                    bad.add("no named guardian");
                } else {
                    // read the guardian's own bonus: enemy scaling (ring tier, player level) changes health on top of it
                    var health = named.getAttribute(Attributes.MAX_HEALTH);
                    var guardBonus = health == null ? null : health.getModifier(RelicSites.GUARD_HEALTH);
                    if (guardBonus == null || Math.abs(guardBonus.amount() - 2.0) > 0.001) bad.add("the Sleepless Warden's health bonus is " + (guardBonus == null ? "missing" : guardBonus.amount()) + ", expected x3");
                    if (named.getHealth() < named.getMaxHealth()) bad.add("the Sleepless Warden came out hurt");
                }
                RelicSites.click(hero, fp);
                if (Relics.held(hero) != null) bad.add("took the Fleece with guardians alive");
                RelicSites.tickTrials(server, 100);
                if (t.wonAt >= 0) bad.add("trial won with guardians alive");
                for (Mob g : guards) g.kill();
                RelicSites.tickTrials(server, 120);
                if (t.wonAt < 0) bad.add("trial not won after the guardians fell");
                // someone who wasn't in the fight can't walk off with it
                friend.moveTo(fp.getX() + 200.5, fp.getY(), fp.getZ() + 0.5, 0, 0);
                frec.bossClears.add("naga");
                RelicSites.click(friend, fp);
                if (Relics.held(friend) != null) bad.add("a player who didn't fight took the Fleece");
                RelicSites.click(hero, fp);
                if (!"golden_fleece".equals(Relics.held(hero))) bad.add("the winner couldn't take the Fleece");
                if (RelicSites.TRIALS.containsKey("golden_fleece")) bad.add("trial still open after the Fleece was taken");
            }
            if ("golden_fleece".equals(Relics.held(hero))) {
                long c0 = rec.coins;
                Coins.give(hero, 100, "test");
                long got = rec.coins - c0;
                long wantCoins = 100 + Math.round(100 * fleece.num("coin_share", 0.10));
                if (got != wantCoins) bad.add("Fleece: 100 coins became " + got + ", expected " + wantCoins);
                long f0 = frec.coins;
                Coins.give(friend, 100, "test");
                if (frec.coins - f0 != 100) bad.add("Fleece paid a stranger outside the party: " + (frec.coins - f0));
                // small sums add up instead of rounding away
                long c1 = rec.coins;
                for (int i = 0; i < 10; i++) Coins.give(hero, 5, "test");
                long wantSmall = 50 + Math.round(50 * fleece.num("coin_share", 0.10));
                if (rec.coins - c1 != wantSmall) bad.add("Fleece on ten 5-coin kills paid " + (rec.coins - c1) + ", expected " + wantSmall);

                // the holder stays away too long: it goes home
                Relics.TEST_PLAYERS.remove(hero);
                Relics.clockOffset = s.awayMillis() - 60_000;
                Relics.checkAway(server);
                if (st.entry("golden_fleece").home()) bad.add("the Fleece went home before " + s.awayDays() + " days");
                Relics.clockOffset = s.awayMillis() + 3_600_000;
                Relics.checkAway(server);
                if (!st.entry("golden_fleece").home()) bad.add("the Fleece didn't go home after " + s.awayDays() + " days away");
                Relics.clockOffset = 0;
                Relics.TEST_PLAYERS.add(hero);
                Relics.enforce(hero);
                if (count(hero) != 0) bad.add("the old holder kept the Fleece item");
                long c2 = rec.coins;
                Coins.give(hero, 100, "test");
                if (rec.coins - c2 != 100) bad.add("coin bonus without the Fleece");
            }

            // ---- Holy Grail: three waves, then choose the right cup
            BlockPos gp = peds.get("holy_grail");
            stand(hero, gp);
            rec.bossClears.add("minoshroom");
            RelicSites.click(hero, gp);
            t = RelicSites.TRIALS.get("holy_grail");
            if (t == null) {
                bad.add("Grail trial didn't begin");
            } else {
                long now = 1000;
                int waves = grail.trial().waves().size();
                for (int w = 0; w < waves; w++) {
                    if (t.wave != w) bad.add("Grail wave " + t.wave + ", expected " + w);
                    List<Mob> guards = mobs(level, t.alive);
                    spawned.addAll(guards);
                    if (guards.isEmpty()) bad.add("Grail wave " + (w + 1) + " is empty");
                    for (Mob g : guards) g.kill();
                    RelicSites.tickTrials(server, now += 20);
                    if (w + 1 < waves) {
                        if (t.wave != w) bad.add("the next wave came at once");
                        RelicSites.tickTrials(server, now += 80);
                    }
                }
                if (t.wonAt < 0) bad.add("Grail trial not won after " + waves + " waves");
                int right = 0, wrong = 0;
                for (int i = 0; i < 3; i++) {
                    if (t.cupOrder[i] == 0) right = i + 1;
                    else wrong = i + 1;
                }
                RelicSites.click(hero, gp);
                if (Relics.held(hero) != null) bad.add("got the Grail without choosing a cup");
                RelicSites.chooseCup(hero, wrong);
                if (Relics.held(hero) != null || t.wonAt >= 0 || t.alive.isEmpty()) bad.add("the wrong cup didn't wake the keepers");
                List<Mob> guards = mobs(level, t.alive);
                spawned.addAll(guards);
                for (Mob g : guards) g.kill();
                RelicSites.tickTrials(server, now += 20);
                if (t.wonAt < 0) bad.add("Grail trial not won again after the wrong cup");
                RelicSites.chooseCup(hero, right);
                if (!"holy_grail".equals(Relics.held(hero))) bad.add("the plain cup wasn't the Grail");
            }
            if ("holy_grail".equals(Relics.held(hero))) {
                hero.setHealth(2f);
                hero.setRemainingFireTicks(100);
                RelicPowers.use(hero, "holy_grail", find(hero, "holy_grail"));
                if (hero.getHealth() < hero.getMaxHealth()) bad.add("the Grail didn't heal (" + hero.getHealth() + ")");
                if (RelicPowers.waitSeconds(server, "holy_grail") < grail.num("cooldown_seconds", 300) - 2) bad.add("the Grail has no cooldown");
                hero.setHealth(2f);
                RelicPowers.use(hero, "holy_grail", find(hero, "holy_grail"));
                if (hero.getHealth() > 2.5f) bad.add("the Grail healed again during its cooldown");
                hero.setHealth(hero.getMaxHealth());
                hero.clearFire();
                // a copy does nothing
                st.entry("holy_grail").readyAt = 0;
                hero.setHealth(2f);
                RelicPowers.use(hero, "holy_grail", Relics.make("holy_grail", 12345));
                if (hero.getHealth() > 2.5f) bad.add("a copy of the Grail healed");
                hero.setHealth(hero.getMaxHealth());
                // the cooldown and the holder survive a save
                RelicState copy = RelicState.load(st.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
                RelicState.Entry ce = copy.entry("holy_grail"), oe = st.entry("holy_grail");
                if (!hero.getUUID().equals(ce.holder) || ce.serial != oe.serial || ce.x != oe.x || ce.y != oe.y || ce.z != oe.z || !ce.built || ce.claims != oe.claims) {
                    bad.add("relic state didn't save and load");
                }
                Relics.sendHome(server, "holy_grail", "test");
                Relics.enforce(hero);
            }

            // ---- Philosopher's Stone: the pedestal asks a royal gem
            Relic stone = s.relic("philosophers_stone");
            BlockPos sp = peds.get("philosophers_stone");
            stand(hero, sp);
            rec.bossClears.add("ur_ghast");
            hero.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIRT));
            RelicSites.click(hero, sp);
            if (Relics.held(hero) != null) bad.add("the Stone was given for dirt");
            Item royal = BuiltInRegistries.ITEM.get(ResourceLocation.parse(stone.trial().offering().get(0)));
            hero.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(royal));
            RelicSites.click(hero, sp);
            if (!"philosophers_stone".equals(Relics.held(hero))) bad.add("the Stone wasn't given for " + stone.trial().offering().get(0));
            else if (countItem(hero, royal) != 0) bad.add("the offering wasn't taken");
            if ("philosophers_stone".equals(Relics.held(hero))) {
                String roughId = MiningSettings.gemId("ruby", "rough"), polishedId = MiningSettings.gemId("ruby", MiningSettings.nextQuality("rough"));
                Item rough = BuiltInRegistries.ITEM.get(ResourceLocation.parse(roughId)), polished = BuiltInRegistries.ITEM.get(ResourceLocation.parse(polishedId));
                clearInventory(hero, "philosophers_stone");
                hold(hero, "philosophers_stone");
                hero.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(rough));
                RelicPowers.use(hero, "philosophers_stone", hero.getMainHandItem());
                if (!hero.getOffhandItem().isEmpty() || countItem(hero, polished) != 1) bad.add("the Stone didn't raise a rough ruby one grade");
                hero.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(rough));
                RelicPowers.use(hero, "philosophers_stone", hero.getMainHandItem());
                if (hero.getOffhandItem().isEmpty()) bad.add("the Stone worked twice in a day");
                st.entry("philosophers_stone").readyAt = 0;
                hero.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.RAW_IRON, 16));
                long c0 = rec.coins;
                RelicPowers.use(hero, "philosophers_stone", hero.getMainHandItem());
                if (!hero.getOffhandItem().isEmpty() || rec.coins - c0 != RelicPowers.oreCoins(stone, 16)) bad.add("16 raw iron became " + (rec.coins - c0) + " coins, expected " + RelicPowers.oreCoins(stone, 16));
                clearInventory(hero, "philosophers_stone");
                hero.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                Relics.sendHome(server, "philosophers_stone", "test");
                Relics.enforce(hero);
            }

            // ---- Pandora's Box, Gjallarhorn, Mjölnir: powers (their wave trials run the same code as the Fleece's)
            Relic box = s.relic("pandoras_box"), horn = s.relic("gjallarhorn"), hammer = s.relic("mjolnir");
            for (Entity e : spawned) e.discard();
            arena(hero, fp);
            if (Relics.claim(hero, "pandoras_box") != null) {
                bad.add("couldn't hand out Pandora's Box");
            } else {
                long c0 = rec.coins;
                RelicPowers.gift(hero, box, 0);
                long got = rec.coins - c0;
                if (got < box.num("coins_min", 150) || got > box.num("coins_max", 400)) bad.add("the Box gave " + got + " coins");
                RelicPowers.gift(hero, box, 3);
                if (hero.getActiveEffects().isEmpty()) bad.add("the Box's blessing gave nothing");
                hero.removeAllEffects();
                clearInventory(hero, "pandoras_box");
                RelicPowers.gift(hero, box, 2);
                boolean gem = false;
                Inventory inv = hero.getInventory();
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    ItemStack stack = inv.getItem(i);
                    if (!stack.isEmpty() && MiningSettings.parseGem(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()) != null) gem = true;
                }
                if (!gem) bad.add("the Box's gem gift gave no gem");
                clearInventory(hero, "pandoras_box");
                int came = RelicPowers.ambush(hero, box);
                if (came != 3) bad.add(came + " ambushers came, expected 3");
                for (Entity e : level.getEntitiesOfClass(Mob.class, hero.getBoundingBox().inflate(12), m -> m.getTags().contains(RelicPowers.AMBUSH_TAG))) {
                    if (!RelicPowers.liveAmbusher(e.getUUID())) bad.add("an ambusher isn't tracked");
                    spawned.add(e);
                }
                st.entry("pandoras_box").readyAt = 0;
                RelicPowers.use(hero, "pandoras_box", find(hero, "pandoras_box"));
                if (RelicPowers.waitSeconds(server, "pandoras_box") < box.num("cooldown_hours", 20) * 3600 - 5) bad.add("the Box has no daily cooldown");
                RelicPowers.reset(server);
                for (Entity e : spawned) e.discard();
                hero.removeAllEffects();
                clearInventory(hero, "pandoras_box");
                Relics.sendHome(server, "pandoras_box", "test");
                Relics.enforce(hero);
            }
            if (Relics.claim(hero, "gjallarhorn") != null) {
                bad.add("couldn't hand out Gjallarhorn");
            } else {
                Mob foe = mob(level, "kingdom_core:moss_wolf", hero.position().add(0, 0, 3), spawned);
                int ghosts = RelicPowers.callGhosts(hero, horn);
                if (ghosts != (int) horn.num("warriors", 3)) bad.add(ghosts + " ghost warriors came");
                List<java.util.UUID> ids = new ArrayList<>();
                for (Entity e : level.getEntitiesOfClass(Entity.class, hero.getBoundingBox().inflate(6), en -> en.getTags().contains(RelicPowers.GHOST_TAG))) ids.add(e.getUUID());
                if (ids.size() != ghosts) bad.add(ids.size() + " ghost warriors stand by the caller, expected " + ghosts);
                if (foe != null) {
                    float hp = foe.getHealth();
                    int hits = RelicPowers.strike(hero, horn, ids);
                    if (hits < 1 || foe.getHealth() >= hp) bad.add("the ghost warriors didn't strike (" + hits + " hits)");
                }
                RelicPowers.dismissGhosts(server, hero.getUUID());
                if (!level.getEntitiesOfClass(Entity.class, hero.getBoundingBox().inflate(16), en -> en.getTags().contains(RelicPowers.GHOST_TAG)).isEmpty()) bad.add("ghost warriors stayed after they were sent off");
                Relics.sendHome(server, "gjallarhorn", "test");
                Relics.enforce(hero);
            }
            if (Relics.claim(hero, "mjolnir") != null) {
                bad.add("couldn't hand out Mjölnir");
            } else {
                for (Entity e : spawned) e.discard();
                arena(hero, fp);
                Mob first = mob(level, "kingdom_core:moss_wolf", hero.position().add(0, 0, 3), spawned);
                Mob second = mob(level, "kingdom_core:moss_wolf", hero.position().add(1.5, 0, 3.5), spawned);
                hold(hero, "mjolnir");
                if (first != null && second != null) {
                    lookAt(hero, first);
                    RelicPowers.use(hero, "mjolnir", hero.getMainHandItem());
                    if (first.getHealth() >= first.getMaxHealth()) bad.add("Mjölnir's throw missed the enemy in front");
                    if (second.getHealth() >= second.getMaxHealth()) bad.add("Mjölnir's lightning didn't chain");
                    if (!hero.getCooldowns().isOnCooldown(RelicItems.item("mjolnir"))) bad.add("Mjölnir's throw has no cooldown");
                    heal(first);
                    RelicPowers.use(hero, "mjolnir", hero.getMainHandItem());
                    if (first.getHealth() < first.getMaxHealth()) bad.add("Mjölnir threw again during its cooldown");
                }
                hero.getCooldowns().removeCooldown(RelicItems.item("mjolnir"));
                Relics.sendHome(server, "mjolnir", "test");
                Relics.enforce(hero);
            }

            // ---- clue pages: legend, region, place; none for a relic someone holds or one you may not hunt
            st.clues.remove(hero.getUUID());
            st.misses.remove(hero.getUUID());
            rec.bossClears.clear();
            Relics.onCacheOpened(hero);
            if (!st.cluesOf(hero.getUUID()).isEmpty()) bad.add("a clue before any boss was beaten");
            rec.bossClears.add("naga");
            st.misses.put(hero.getUUID(), s.cluePity() - 1);
            Relics.onCacheOpened(hero);
            if (st.clues(hero.getUUID(), "golden_fleece") != 1) bad.add("the cache after " + (s.cluePity() - 1) + " empty ones gave no clue");
            if (Relics.giveClue(hero, "golden_fleece") != 2 || Relics.giveClue(hero, "golden_fleece") != 3 || Relics.giveClue(hero, "golden_fleece") != 0) bad.add("clue pages don't run 1, 2, 3, then stop");
            RelicState.Entry fe = st.entry("golden_fleece");
            if (!Relics.clueText(hero, fleece, 2).contains("blocks")) bad.add("clue 2 gives no distance: " + Relics.clueText(hero, fleece, 2));
            if (!Relics.clueText(hero, fleece, 3).contains("X " + fe.x + ", Z " + fe.z)) bad.add("clue 3 doesn't name the place: " + Relics.clueText(hero, fleece, 3));
            st.misses.put(hero.getUUID(), s.cluePity() - 1);
            Relics.onCacheOpened(hero);
            if (st.cluesOf(hero.getUUID()).size() != 1) bad.add("a clue for a relic the hero may not hunt: " + st.cluesOf(hero.getUUID()));
            if (Relics.claim(friend, "golden_fleece") == null) {
                st.clues.remove(hero.getUUID());
                st.misses.put(hero.getUUID(), s.cluePity() - 1);
                Relics.onCacheOpened(hero);
                if (st.clues(hero.getUUID(), "golden_fleece") != 0) bad.add("a clue for a relic someone holds");
                Relics.sendHome(server, "golden_fleece", "test");
                Relics.enforce(friend);
            } else {
                bad.add("couldn't hand the Fleece to the friend");
            }

            // ---- the pages open
            Relics.open(hero);
            for (Relic r : all) Relics.info(hero, r.id());
        } finally {
            RelicSites.reset(level);
            RelicPowers.reset(server);
            for (Entity e : spawned) e.discard();
            for (Relic r : s.relics().values()) {
                RelicState.Entry e = st.entry(r.id());
                e.holder = null;
                e.holderName = "";
                e.readyAt = 0;
                e.claims = 0;
                BlockPos ped = peds.get(r.id());
                if (ped != null) {
                    RelicSites.displays(level, ped).forEach(Entity::discard);
                    if (level.getBlockState(ped).is(RelicItems.PEDESTAL.get())) level.setBlock(ped, Blocks.AIR.defaultBlockState(), 3);
                }
                // the real site is chosen again when a player first needs it
                e.placed = false;
                e.built = false;
            }
            st.clues.remove(hero.getUUID());
            st.clues.remove(friend.getUUID());
            st.misses.remove(hero.getUUID());
            st.misses.remove(friend.getUUID());
            st.setDirty();
            Relics.reset();
            for (FakePlayer p : List.of(hero, friend)) {
                clearRelics(p);
                RelicPowers.clear(p);
                p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                p.removeAllEffects();
                p.clearFire();
                p.setHealth(p.getMaxHealth());
            }
            rec.level = savedLevel;
            frec.level = fLevel;
            rec.coins = savedCoins;
            frec.coins = fCoins;
            rec.bossClears.clear();
            rec.bossClears.addAll(savedClears);
            frec.bossClears.clear();
            frec.bossClears.addAll(fClears);
            data.setDirty();
            hero.moveTo(heroHome.getX() + 0.5, heroHome.getY(), heroHome.getZ() + 0.5, heroYaw, 0);
            friend.moveTo(friendHome.getX() + 0.5, friendHome.getY(), friendHome.getZ() + 0.5, 0, 0);
        }
        return verdict(bad, sitesBuilt + " sites built, trials, holders, powers, clues");
    }

    private static boolean isMob(ServerLevel level, String id) {
        Mob m = mobOf(level, id);
        if (m != null) m.discard();
        return m != null;
    }

    private static Mob mobOf(ServerLevel level, String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        EntityType<?> type = rl == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(rl).orElse(null);
        Entity e = type == null ? null : type.create(level);
        if (e instanceof Mob m) return m;
        if (e != null) e.discard();
        return null;
    }

    /** A test enemy that stands still. */
    private static Mob mob(ServerLevel level, String id, net.minecraft.world.phys.Vec3 at, List<Entity> spawned) {
        Mob m = mobOf(level, id);
        if (m == null) return null;
        m.moveTo(at.x, at.y, at.z, 0f, 0f);
        m.setNoAi(true);
        m.setPersistenceRequired();
        if (!level.addFreshEntity(m)) return null;
        spawned.add(m);
        return m;
    }

    private static List<Mob> mobs(ServerLevel level, List<java.util.UUID> ids) {
        List<Mob> out = new ArrayList<>();
        for (java.util.UUID id : List.copyOf(ids)) if (level.getEntity(id) instanceof Mob m) out.add(m);
        return out;
    }

    private static void heal(LivingEntity e) {
        e.setHealth(e.getMaxHealth());
        e.invulnerableTime = 0;
    }

    /** One plain hit of 4 from the player; returns the health it took. */
    private static float strike(FakePlayer p, LivingEntity target) {
        heal(target);
        float hp = target.getHealth();
        target.hurt(p.damageSources().playerAttack(p), 4f);
        float took = hp - target.getHealth();
        heal(target);
        return took;
    }

    /** On the Fleece Grove's flat clearing, just south of the pedestal, facing south: open ground for the power checks. */
    private static void arena(FakePlayer p, BlockPos grove) {
        p.moveTo(grove.getX() + 0.5, grove.getY(), grove.getZ() + 1.5, 0f, 0f);
    }

    private static void lookAt(FakePlayer p, LivingEntity target) {
        net.minecraft.world.phys.Vec3 d = target.position().add(0, target.getBbHeight() / 2, 0).subtract(p.getEyePosition());
        p.setYRot((float) Math.toDegrees(Math.atan2(-d.x, d.z)));
        p.setXRot((float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z))));
        p.setYHeadRot(p.getYRot());
    }

    private static void stand(FakePlayer p, BlockPos ped) {
        p.moveTo(ped.getX() + 0.5, ped.getY(), ped.getZ() + 2.5, 180f, 0f);
    }

    private static int count(FakePlayer p) {
        int n = 0;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (RelicItems.relicOf(inv.getItem(i)) != null) n++;
        return n;
    }

    private static int countItem(FakePlayer p, Item item) {
        int n = 0;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).is(item)) n += inv.getItem(i).getCount();
        return n;
    }

    private static ItemStack find(FakePlayer p, String relicId) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (relicId.equals(RelicItems.relicOf(inv.getItem(i)))) return inv.getItem(i);
        return ItemStack.EMPTY;
    }

    /** Moves the player's relic to their main hand. */
    private static void hold(FakePlayer p, String relicId) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (!relicId.equals(RelicItems.relicOf(stack))) continue;
            if (i == inv.selected) return;
            ItemStack inHand = inv.getItem(inv.selected);
            inv.setItem(inv.selected, stack);
            inv.setItem(i, inHand);
            return;
        }
    }

    private static void clearRelics(FakePlayer p) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (RelicItems.relicOf(inv.getItem(i)) != null) inv.setItem(i, ItemStack.EMPTY);
    }

    /** Empties the bag except for the named relic, so item checks start clean. */
    private static void clearInventory(FakePlayer p, String keepRelic) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (!keepRelic.equals(RelicItems.relicOf(inv.getItem(i)))) inv.setItem(i, ItemStack.EMPTY);
    }

    private static String verdict(List<String> bad, String notes) {
        return (bad.isEmpty() ? "OK" : "FAIL " + bad.subList(0, Math.min(25, bad.size())) + (bad.size() > 25 ? " +" + (bad.size() - 25) + " more" : ""))
                + (notes.isEmpty() ? "" : " " + notes);
    }
}
