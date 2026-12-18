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
     * Boot check: a vindicator the hero hit, then burned to death 14 blocks away, dies in the hero's name; a burning
     * kill's cooked pork comes out raw and lands at the hero's feet; a player's burn keeps burning once rain puts
     * the fire out. (A vindicator, since town animals can't be hit.)
     */
    public static String selfTest(ServerLevel level, ServerPlayer hero) {
        List<String> bad = new ArrayList<>();
        PlayerRecord r = KingdomData.get(level.getServer()).player(hero.getUUID());
        boolean magnetBefore = r.magnet;
        r.magnet = true;
        hero.getInventory().clearContent();
        var mob = EntityType.VINDICATOR.create(level);
        if (mob == null) return "FAIL no vindicator";
        mob.moveTo(hero.getX() + 14, hero.getY(), hero.getZ(), 0, 0);
        mob.setNoAi(true);
        mob.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        level.addFreshEntity(mob);
        ItemEntity pork = null;
        try {
            mob.invulnerableTime = 0;
            mob.hurt(hero.damageSources().playerAttack(hero), 1f);
            if (!LAST_HIT.containsKey(mob.getUUID())) bad.add("hit not remembered");
            if (creditFor(mob, level.getServer()) != hero) bad.add("credit lookup");
            mob.setHealth(1f);
            mob.setRemainingFireTicks(100);
            mob.invulnerableTime = 0;
            // A fire tick from nobody, like vanilla's burning damage.
            mob.hurt(level.damageSources().onFire(), 1f);
            if (mob.isAlive()) bad.add("burn tick didn't kill");
            DamageSource last = mob.getLastDamageSource();
            if (last == null || last.getEntity() != hero) bad.add("burn kill not in hero's name: " + (last == null ? "none" : last.getEntity()));
            else if (!last.is(DamageTypeTags.IS_FIRE)) bad.add("kill lost its fire type");
            level.getEntitiesOfClass(ItemEntity.class, mob.getBoundingBox().inflate(3)).forEach(Entity::discard);
            level.getEntitiesOfClass(ItemEntity.class, hero.getBoundingBox().inflate(2)).forEach(Entity::discard);

            // The drop step on its own: cooked pork from a far, burning kill.
            pork = new ItemEntity(level, mob.getX(), mob.getY() + 0.3, mob.getZ(), new ItemStack(Items.COOKED_PORKCHOP, 2));
            List<ItemEntity> drops = new ArrayList<>(List.of(pork));
            onDrops(new LivingDropsEvent(mob, new DamageSource(level.damageSources().onFire().typeHolder(), null, hero), drops, true));
            if (!pork.getItem().is(Items.PORKCHOP) || pork.getItem().getCount() != 2) bad.add("pork not uncooked: " + pork.getItem());
            if (pork.distanceTo(hero) > 2) bad.add("drop didn't come to the hero (" + (int) pork.distanceTo(hero) + " blocks)");
            r.magnet = false;
            ItemEntity stay = new ItemEntity(level, mob.getX(), mob.getY() + 0.3, mob.getZ(), new ItemStack(Items.BONE));
            onDrops(new LivingDropsEvent(mob, new DamageSource(level.damageSources().onFire().typeHolder(), null, hero), new ArrayList<>(List.of(stay)), true));
            if (stay.distanceTo(hero) < 10) bad.add("drop moved with the magnet off");

            if (uncooked(new ItemStack(Items.BREAD)) != null) bad.add("bread changed");

            // Rain: a player's burn keeps burning after the fire is put out.
            var wet = EntityType.VINDICATOR.create(level);
            if (wet == null) bad.add("no vindicator for rain");
            else {
                wet.moveTo(hero.getX() + 3, hero.getY(), hero.getZ(), 0, 0);
                wet.setNoAi(true);
                level.addFreshEntity(wet);
                try {
                    com.dominiontrademarketing.kingdomcore.registry.ModEffects.burn(wet, 4, hero);
                    if (!wet.isOnFire()) bad.add("burn didn't light the target");
                    wet.clearFire(); // what rain or water does
                    if (!com.dominiontrademarketing.kingdomcore.registry.ModEffects.burning(wet)) bad.add("burn gone once the fire was put out");
                    float hp = wet.getHealth();
                    wet.invulnerableTime = 0;
                    com.dominiontrademarketing.kingdomcore.registry.ModEffects.SEARING.value().applyEffectTick(wet, 0);
                    if (wet.getHealth() >= hp) bad.add("put-out burn did no damage");
                    wet.setRemainingFireTicks(100);
                    hp = wet.getHealth();
                    wet.invulnerableTime = 0;
                    com.dominiontrademarketing.kingdomcore.registry.ModEffects.SEARING.value().applyEffectTick(wet, 0);
                    if (wet.getHealth() < hp) bad.add("burn hit twice while vanilla fire is lit");
                } finally {
                    wet.discard();
                    LAST_HIT.remove(wet.getUUID());
                }
            }
            if (lingering(level.damageSources().genericKill())) bad.add("/kill counted as lingering");
        } finally {
            if (mob.isAlive()) mob.discard();
            if (pork != null) pork.discard();
            LAST_HIT.remove(mob.getUUID());
            r.magnet = magnetBefore;
            hero.getInventory().clearContent();
        }
        return bad.isEmpty() ? "OK" : "FAIL " + bad;
    }
}
