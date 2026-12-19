package com.dominiontrademarketing.kingdomcore.skills;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.rules.ClassStats;
import com.dominiontrademarketing.kingdomcore.rules.ClassStats.Profile;
import com.dominiontrademarketing.kingdomcore.rules.ClassStats.Stat;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Class stats in the game: what every class is good and bad at (rules/ClassStats, kingdom_settings/class_stats.json).
 * Hearts, melee damage, attack speed, walking speed and knockback are attribute modifiers, put back every second so they
 * survive respawns and follow class switches. Bow damage, damage taken and healing are scaled in the damage and heal
 * events; skill and dodge cooldowns ask {@link #cooldownScale} and {@link #dodgeScale}.
 */
public final class ClassStatHooks {
    private ClassStatHooks() {}

    private static ClassStats stats;

    /** Read from the mod jar (like accessories), so it needs no reload wiring; a bad file stops the server at boot. */
    public static ClassStats stats() {
        if (stats == null) {
            String path = "/data/" + KingdomCore.MODID + "/kingdom_settings/class_stats.json";
            try (InputStream in = ClassStatHooks.class.getResourceAsStream(path)) {
                if (in == null) throw new IllegalStateException("Missing " + path);
                stats = ClassStats.fromJson(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
            } catch (IOException e) {
                throw new IllegalStateException("Can't read " + path, e);
            }
        }
        return stats;
    }

    private record Mod(Stat stat, Holder<Attribute> attribute, AttributeModifier.Operation op) {
        ResourceLocation id() {
            return ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "class_" + stat.key);
        }
    }

    private static final Mod[] MODS = {
            new Mod(Stat.HEALTH, Attributes.MAX_HEALTH, AttributeModifier.Operation.ADD_VALUE),
            new Mod(Stat.MELEE, Attributes.ATTACK_DAMAGE, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),
            new Mod(Stat.ATTACK_SPEED, Attributes.ATTACK_SPEED, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),
            new Mod(Stat.SPEED, Attributes.MOVEMENT_SPEED, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
            new Mod(Stat.KNOCKBACK, Attributes.KNOCKBACK_RESISTANCE, AttributeModifier.Operation.ADD_VALUE),
    };

    public static void register(IEventBus bus) {
        bus.addListener(ClassStatHooks::onIncomingDamage);
        bus.addListener(ClassStatHooks::onHeal);
        bus.addListener(ClassStatHooks::onServerTick);
    }

    /** The stats of the class the player is right now (nothing for a player with no class). */
    public static Profile of(ServerPlayer p) {
        PlayerRecord r = KingdomData.get(p.server).player(p.getUUID());
        return stats().of(r.classId);
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 20 != 0) return;
        for (ServerPlayer p : event.getServer().getPlayerList().getPlayers()) refresh(p);
    }

    /** Makes the player's attribute modifiers match their class. */
    public static void refresh(ServerPlayer p) {
        Profile profile = of(p);
        for (Mod m : MODS) {
            AttributeInstance inst = p.getAttribute(m.attribute());
            if (inst == null) continue;
            double want = profile.get(m.stat());
            AttributeModifier cur = inst.getModifier(m.id());
            if (want == 0) {
                if (cur != null) inst.removeModifier(m.id());
            } else if (cur == null || Math.abs(cur.amount() - want) > 1e-9) {
                inst.addOrUpdateTransientModifier(new AttributeModifier(m.id(), want, m.op()));
            }
        }
        if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
    }

    /** Damage {@code attacker} deals with this hit after their class stats: arrows only (melee is an attribute). */
    static float dealt(ServerPlayer attacker, DamageSource source, float amount) {
        if (source.getDirectEntity() instanceof AbstractArrow) return (float) (amount * (1 + of(attacker).get(Stat.RANGED)));
        return amount;
    }

    /** Damage {@code victim} takes from this hit after their class stats. */
    static float taken(ServerPlayer victim, DamageSource source, float amount) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return amount;
        Profile profile = of(victim);
        Entity attacker = source.getEntity();
        if (attacker instanceof LivingEntity && attacker != victim) amount *= (float) (1 - profile.get(Stat.DEFENSE));
        if (source.is(DamageTypeTags.IS_FIRE) || source.is(Tags.DamageTypes.IS_MAGIC)) amount *= (float) (1 - profile.get(Stat.MAGIC_RESIST));
        return amount;
    }

    private static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide) return;
        float amount = event.getAmount();
        if (event.getSource().getEntity() instanceof ServerPlayer p && victim != p) amount = dealt(p, event.getSource(), amount);
        if (victim instanceof ServerPlayer v) amount = taken(v, event.getSource(), amount);
        if (amount != event.getAmount()) event.setAmount(amount);
    }

    /** Healing {@code p} gets out of {@code amount} after their class stats. */
    static float healed(ServerPlayer p, float amount) {
        return (float) (amount * (1 + of(p).get(Stat.HEALING)));
    }

    private static void onHeal(LivingHealEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) event.setAmount(healed(p, event.getAmount()));
    }

    /** What a skill's cooldown is multiplied by for this player (0.9 = 10% shorter). */
    public static double cooldownScale(ServerPlayer p) {
        return 1 - of(p).get(Stat.COOLDOWN);
    }

    /** What the dodge cooldown is multiplied by for this player. */
    public static double dodgeScale(ServerPlayer p) {
        return 1 - of(p).get(Stat.DODGE);
    }

    /** For the Class Master screen: the class's summary and its lines, strengths first. */
    public static JsonObject json(String classId) {
        Profile profile = stats().of(classId);
        JsonObject o = new JsonObject();
        o.addProperty("summary", profile.summary());
        JsonArray lines = new JsonArray();
        for (ClassStats.Line l : profile.lines()) {
            JsonObject j = new JsonObject();
            j.addProperty("text", l.text());
            j.addProperty("good", l.good());
            lines.add(j);
        }
        o.add("lines", lines);
        return o;
    }

    // ------------------------------------------------------------ boot check

    /** Boot check: every class has stats, and each stat really changes the player. */
    public static String selfTest(ServerLevel level, ServerPlayer hero) {
        List<String> bad = new ArrayList<>(stats().problems(Definitions.classes().keySet()));
        PlayerRecord r = KingdomData.get(hero.server).player(hero.getUUID());
        String savedClass = r.classId;
        Zombie z = EntityType.ZOMBIE.create(level);
        Arrow arrow = new Arrow(level, hero.getX(), hero.getY() + 1, hero.getZ(), new ItemStack(Items.ARROW), null);
        arrow.setOwner(hero);
        int checked = 0;
        try {
            if (z == null) return "FAIL couldn't make a test zombie";
            z.moveTo(hero.getX() + 2, hero.getY(), hero.getZ(), 0, 0);
            DamageSource bite = z.damageSources().mobAttack(z);
            DamageSource shot = hero.damageSources().arrow(arrow, hero);
            DamageSource punch = hero.damageSources().playerAttack(hero);
            DamageSource spell = z.damageSources().indirectMagic(z, z);
            DamageSource fall = hero.damageSources().fall();
            for (String id : Definitions.classes().keySet()) {
                Profile p = stats().of(id);
                r.classId = id;
                refresh(hero);
                for (Mod m : MODS) {
                    AttributeInstance inst = hero.getAttribute(m.attribute());
                    AttributeModifier cur = inst == null ? null : inst.getModifier(m.id());
                    double have = cur == null ? 0 : cur.amount();
                    if (Math.abs(have - p.get(m.stat())) > 1e-9) bad.add(id + " " + m.stat().key + " is " + have + ", want " + p.get(m.stat()));
                }
                near(bad, id + " arrow damage", dealt(hero, shot, 10f), 10 * (1 + p.get(Stat.RANGED)));
                near(bad, id + " melee hit in the damage step", dealt(hero, punch, 10f), 10);
                near(bad, id + " damage from an enemy", taken(hero, bite, 10f), 10 * (1 - p.get(Stat.DEFENSE)));
                near(bad, id + " magic damage from an enemy", taken(hero, spell, 10f), 10 * (1 - p.get(Stat.DEFENSE)) * (1 - p.get(Stat.MAGIC_RESIST)));
                near(bad, id + " fall damage", taken(hero, fall, 10f), 10);
                near(bad, id + " healing", healed(hero, 10f), 10 * (1 + p.get(Stat.HEALING)));
                near(bad, id + " skill cooldowns", cooldownScale(hero), 1 - p.get(Stat.COOLDOWN));
                near(bad, id + " dodge cooldown", dodgeScale(hero), 1 - p.get(Stat.DODGE));
                if (hero.getHealth() > hero.getMaxHealth() + 0.001f) bad.add(id + " health above the new maximum");
                checked++;
            }
            // the listeners are on the bus: a real enemy hit on a class with a defense stat comes out different from no class
            for (String id : Definitions.classes().keySet()) {
                double defense = stats().of(id).get(Stat.DEFENSE);
                if (defense == 0 || id.equals("assassin")) continue; // Evasion would make this one random
                r.classId = id;
                float with = post(hero, bite);
                r.classId = "";
                float without = post(hero, bite);
                // (a hit something else cancels outright, like a safe zone, proves nothing either way)
                if (without > 0 && Math.abs(with / without - (1 - defense)) > 0.01) {
                    bad.add(id + " in a real damage event took " + with + " of " + without + ", want x" + (1 - defense));
                }
                break;
            }
            // no class, no stats
            r.classId = "";
            refresh(hero);
            for (Mod m : MODS) {
                AttributeInstance inst = hero.getAttribute(m.attribute());
                if (inst != null && inst.getModifier(m.id()) != null) bad.add("a player with no class keeps " + m.stat().key);
            }
        } finally {
            r.classId = savedClass;
            refresh(hero);
            hero.setHealth(hero.getMaxHealth());
            if (z != null) z.discard();
            arrow.discard();
        }
        return bad.isEmpty() ? "OK " + checked + " classes" : "FAIL " + String.join("; ", bad);
    }

    private static void near(List<String> bad, String what, double have, double want) {
        if (Math.abs(have - want) > 1e-4) bad.add(what + " is " + have + ", want " + want);
    }

    /** What a 10-point hit comes to after every listener on the bus. */
    private static float post(LivingEntity victim, DamageSource source) {
        var e = new LivingIncomingDamageEvent(victim, new DamageContainer(source, 10f));
        NeoForge.EVENT_BUS.post(e);
        return e.isCanceled() ? 0 : e.getAmount();
    }
}
