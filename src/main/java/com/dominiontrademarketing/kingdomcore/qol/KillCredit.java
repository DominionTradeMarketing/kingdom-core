package com.dominiontrademarketing.kingdomcore.qol;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.companion.CompanionEntity;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Kills finished by fire, frost or a fall still count for the player who started them (person's friend, 2026-12-18:
 * "fireball is making enemy drops burn instead of giving him").
 * <ul>
 * <li>A burn, freeze, fall, drowning or wither tick that would kill a mob a player hit in the last
 * {@link #CREDIT_TICKS} ticks is dealt again in that player's name. So coins, quest and bounty credit, level XP,
 * vanilla XP and player-only loot all go to them, as if the skill itself had landed the kill.</li>
 * <li>A mob that dies burning drops raw meat, not cooked (vanilla cooks it), so quests that want raw chicken or
 * pork still count. (Draft.)</li>
 * <li>With the item magnet on, drops from a kill too far away for the magnet land at the killer's feet. (Draft.)</li>
 * </ul>
 */
public final class KillCredit {
    /** Draft: how long a hit keeps the credit for a later burn or freeze kill (20 s; burns last at most 10 s). */
    static final int CREDIT_TICKS = 20 * 20;
    /** Draft: kills further than this from the killer keep their drops where they fell. */
    static final double SEND_RANGE = 48;

    /** The player object is kept weakly so fake players (boot checks) work too; real ones are looked up by UUID first. */
    private record Credit(UUID player, WeakReference<ServerPlayer> ref, long tick) {}

    private static final Map<UUID, Credit> LAST_HIT = new HashMap<>();
    private static final Map<Item, Item> RAW = new HashMap<>();
    private static boolean modMeats;

    static {
        RAW.put(Items.COOKED_CHICKEN, Items.CHICKEN);
        RAW.put(Items.COOKED_PORKCHOP, Items.PORKCHOP);
        RAW.put(Items.COOKED_BEEF, Items.BEEF);
        RAW.put(Items.COOKED_MUTTON, Items.MUTTON);
        RAW.put(Items.COOKED_RABBIT, Items.RABBIT);
        RAW.put(Items.COOKED_COD, Items.COD);
        RAW.put(Items.COOKED_SALMON, Items.SALMON);
    }

    private KillCredit() {}

    /** Twilight Forest's cooked meats, looked up once items are registered. */
    private static void addModMeats() {
        addRaw("twilightforest:cooked_venison", "twilightforest:raw_venison");
        addRaw("twilightforest:cooked_meef", "twilightforest:raw_meef");
    }

    private static void addRaw(String cooked, String raw) {
        Item c = BuiltInRegistries.ITEM.get(ResourceLocation.parse(cooked));
        Item r = BuiltInRegistries.ITEM.get(ResourceLocation.parse(raw));
        if (c != Items.AIR && r != Items.AIR) RAW.put(c, r);
    }

    /** Remembers who last hurt each mob. */
    public static void onDamaged(LivingDamageEvent.Post event) {
        LivingEntity victim = event.getEntity();
        if (victim instanceof Player || !(victim.level() instanceof ServerLevel level)) return;
        ServerPlayer p = player(event.getSource().getEntity());
        if (p != null && event.getNewDamage() > 0) LAST_HIT.put(victim.getUUID(), new Credit(p.getUUID(), new WeakReference<>(p), level.getServer().getTickCount()));
    }

    /** A lethal burn/freeze/fall tick on a mob a player recently hit is dealt again in the player's name. */
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim instanceof Player || !(victim.level() instanceof ServerLevel level)) return;
        DamageSource source = event.getSource();
        if (source.getEntity() != null || !lingering(source)) return;
        if (event.getAmount() < victim.getHealth() + victim.getAbsorptionAmount()) return;
        ServerPlayer p = creditFor(victim, level.getServer());
        if (p == null || p.level() != level) return;
        event.setCanceled(true);
        // Same damage type (so armor, resistances and death messages stay right), but owned by the player.
        // No direct entity, so combat treats it as a plain hit with no melee follow-ups.
        victim.invulnerableTime = 0;
        victim.hurt(new DamageSource(source.typeHolder(), null, p), event.getAmount());
    }

    /** Raw meat instead of cooked, and far drops sent to the killer. */
    public static void onDrops(LivingDropsEvent event) {
        ServerPlayer p = player(event.getSource().getEntity());
        if (p == null || event.getEntity() instanceof Player) return;
        if (!modMeats) {
            modMeats = true;
            addModMeats();
        }
        for (ItemEntity drop : event.getDrops()) {
            ItemStack raw = uncooked(drop.getItem());
            if (raw != null) drop.setItem(raw);
        }
        LivingEntity dead = event.getEntity();
        if (p.level() != dead.level() || !p.isAlive() || p.isSpectator()) return;
        double dist = p.distanceTo(dead);
        if (dist <= Magnet.RANGE || dist > SEND_RANGE) return;
        PlayerRecord r = KingdomData.get(p.server).player(p.getUUID());
        if (!r.magnet) return;
        for (ItemEntity drop : event.getDrops()) {
            drop.setPos(p.getX(), p.getY() + 0.5, p.getZ());
            drop.setDeltaMovement(0, 0.1, 0);
        }
    }

    public static void onTick(ServerTickEvent.Post event) {
        long now = event.getServer().getTickCount();
        if (now % 200 == 0) LAST_HIT.values().removeIf(c -> now - c.tick() > CREDIT_TICKS);
    }

    public static void reset() {
        LAST_HIT.clear();
    }

    /** Damage that keeps hurting after the hit: burning, freezing, falling, drowning, wither. Not /kill or the void. */
    static boolean lingering(DamageSource s) {
        return s.is(DamageTypeTags.IS_FIRE) || s.is(DamageTypeTags.IS_FREEZING) || s.is(DamageTypeTags.IS_FALL)
                || s.is(DamageTypeTags.IS_DROWNING) || s.is(DamageTypes.WITHER) || s.is(DamageTypes.MAGIC)
                || s.is(DamageTypes.CACTUS) || s.is(DamageTypes.SWEET_BERRY_BUSH);
    }

    @Nullable
    static ServerPlayer creditFor(LivingEntity victim, MinecraftServer server) {
        Credit c = LAST_HIT.get(victim.getUUID());
        if (c == null || server.getTickCount() - c.tick() > CREDIT_TICKS) return null;
        ServerPlayer p = server.getPlayerList().getPlayer(c.player());
        if (p == null) {
            ServerPlayer held = c.ref().get();
            if (held != null && !held.isRemoved() && !held.hasDisconnected()) p = held;
        }
        return p != null && p.isAlive() ? p : null;
    }

    @Nullable
    static ItemStack uncooked(ItemStack stack) {
        Item raw = RAW.get(stack.getItem());
        return raw == null ? null : new ItemStack(raw, stack.getCount());
    }

    @Nullable
    private static ServerPlayer player(@Nullable Entity e) {
        if (e instanceof ServerPlayer p) return p;
        if (e instanceof CompanionEntity c && c.owner() instanceof ServerPlayer owner) return owner;
        return null;
    }

    /**
     * Boot check: a pig the hero hit, then burned to death far away, dies in the hero's name, drops raw pork,
     * and the pork lands at the hero's feet.
     */
    public static String selfTest(ServerLevel level, ServerPlayer hero) {
        List<String> bad = new ArrayList<>();
        PlayerRecord r = KingdomData.get(level.getServer()).player(hero.getUUID());
        boolean magnetBefore = r.magnet;
        r.magnet = true;
        hero.getInventory().clearContent();
        var pig = EntityType.PIG.create(level);
        if (pig == null) return "FAIL no pig";
        pig.moveTo(hero.getX() + 14, hero.getY(), hero.getZ(), 0, 0);
        pig.setNoAi(true);
        level.addFreshEntity(pig);
        try {
            pig.invulnerableTime = 0;
            pig.hurt(hero.damageSources().playerAttack(hero), 1f);
            if (!LAST_HIT.containsKey(pig.getUUID())) bad.add("hit not remembered");
            if (creditFor(pig, level.getServer()) != hero) bad.add("credit lookup");
            pig.setHealth(1f);
            pig.setRemainingFireTicks(100);
            pig.invulnerableTime = 0;
            // A fire tick from nobody, like vanilla's burning damage.
            pig.hurt(level.damageSources().onFire(), 1f);
            if (pig.isAlive()) bad.add("burn tick didn't kill");
            DamageSource last = pig.getLastDamageSource();
            if (last == null || last.getEntity() != hero) bad.add("burn kill not in hero's name: " + (last == null ? "none" : last.getEntity()));
            else if (!last.is(DamageTypeTags.IS_FIRE)) bad.add("kill lost its fire type");
            AABB nearHero = hero.getBoundingBox().inflate(2);
            List<ItemEntity> atHero = level.getEntitiesOfClass(ItemEntity.class, nearHero, e -> e.getItem().is(Items.PORKCHOP) || e.getItem().is(Items.COOKED_PORKCHOP));
            if (atHero.isEmpty()) bad.add("drops didn't come to the hero");
            if (atHero.stream().anyMatch(e -> e.getItem().is(Items.COOKED_PORKCHOP))) bad.add("pork came cooked");
            atHero.forEach(Entity::discard);
            level.getEntitiesOfClass(ItemEntity.class, pig.getBoundingBox().inflate(3)).forEach(Entity::discard);
            if (uncooked(new ItemStack(Items.COOKED_CHICKEN, 3)) == null || uncooked(new ItemStack(Items.COOKED_CHICKEN, 3)).getCount() != 3) bad.add("chicken not uncooked");
            if (uncooked(new ItemStack(Items.BREAD)) != null) bad.add("bread changed");
            if (lingering(level.damageSources().genericKill())) bad.add("/kill counted as lingering");
        } finally {
            if (pig.isAlive()) pig.discard();
            LAST_HIT.remove(pig.getUUID());
            r.magnet = magnetBefore;
            hero.getInventory().clearContent();
        }
        return bad.isEmpty() ? "OK" : "FAIL " + bad;
    }
}
