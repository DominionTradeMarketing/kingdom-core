package com.dominiontrademarketing.kingdomcore.curse;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.boss.CrimsonCountess;
import com.dominiontrademarketing.kingdomcore.boss.PaleAlpha;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.enemy.VampireNoble;
import com.dominiontrademarketing.kingdomcore.enemy.Werewolf;
import com.dominiontrademarketing.kingdomcore.registry.ModEffects;
import com.dominiontrademarketing.kingdomcore.registry.ModItems;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Werewolf and vampire curses (Draft numbers, tuned in play testing).
 *
 * <ul>
 * <li>Caught from bites: werewolf beasts and the Pale Alpha give the werewolf curse, vampire nobles and the
 * Crimson Countess the vampire curse. Only one curse at a time.</li>
 * <li>Werewolf: on a full moon night you turn by force; on other nights the curse key (Y) turns you. Wolf form gives
 * speed, leap, strength, night vision, and bare-handed hits make enemies bleed. In wolf form you can't use weapons
 * or class skills. Dawn turns you back.</li>
 * <li>Vampire: melee hits heal you, night vision at night, and at night the curse key (Y) is a bat dash. Sunlight
 * burns you unless you wear a helmet; food heals half as much (see qol.NoHunger); blood vials heal you.</li>
 * <li>Cure: the town Alchemist lifts a curse for coins.</li>
 * <li>The Werewolf and Vampire spin-off classes master their curse: its gifts without its chains, cursed or not
 * (see {@link #masters} and {@link #mastersBlood}).</li>
 * </ul>
 */
public final class Curses {
    public static final String WEREWOLF = "werewolf";
    public static final String VAMPIRE = "vampire";

    /** Chance a bite gives the curse (Draft). Rare bosses bite harder. */
    public static final double CATCH_CHANCE = 0.05;
    public static final double BOSS_CATCH_CHANCE = 0.15;
    /** Coins for the Alchemist's cure (Draft). */
    public static final int CURE_COST = 250;
    private static final int DASH_COOLDOWN_TICKS = 8 * 20;

    private static final Set<UUID> wolves = new HashSet<>();
    private static final Map<UUID, Long> dashReadyAt = new HashMap<>();

    private Curses() {}

    private static PlayerRecord record(ServerPlayer player) {
        return KingdomData.get(player.server).player(player.getUUID());
    }

    public static String curseOf(ServerPlayer player) {
        return record(player).curse;
    }

    public static boolean inWolfForm(Player player) {
        return wolves.contains(player.getUUID());
    }

    /** The Werewolf spin-off class (kingdom_classes/werewolf.json): it masters the wolf, curse or not. */
    public static final String WOLF_CLASS = "werewolf";

    /**
     * Werewolf class (trait Moonblood): Y turns you any time and back again, the full moon never forces you, class skills
     * work as a wolf, and claws hit like the best melee weapon you carry. Works even after the curse is lifted.
     */
    public static boolean masters(ServerPlayer player) {
        return WOLF_CLASS.equals(record(player).classId);
    }

    /** The Vampire spin-off class (kingdom_classes/vampire.json): it masters the blood, curse or not. */
    public static final String BLOOD_CLASS = "vampire";

    /**
     * Vampire class (trait Nightblood): life steal, blood vials and the bat dash by day or night, and none of the
     * curse's downsides (the sun doesn't burn, food heals in full). Works even after the curse is lifted.
     */
    public static boolean mastersBlood(ServerPlayer player) {
        return BLOOD_CLASS.equals(record(player).classId);
    }

    /** True for anyone with a vampire's gifts: the curse, or the Vampire class. */
    public static boolean isVampire(ServerPlayer player) {
        PlayerRecord r = record(player);
        return VAMPIRE.equals(r.curse) || BLOOD_CLASS.equals(r.classId);
    }

    /** Food heals a cursed vampire half as much; a Vampire by class has mastered that too. */
    public static boolean foodHalved(ServerPlayer player) {
        PlayerRecord r = record(player);
        return VAMPIRE.equals(r.curse) && !BLOOD_CLASS.equals(r.classId);
    }

    /** After a class change: someone who is a wolf only through the Werewolf class turns back right away. */
    public static void onClassChanged(ServerPlayer player) {
        if (inWolfForm(player) && !masters(player) && !WEREWOLF.equals(record(player).curse)) turnBack(player, true);
    }

    /** Turns a player into the wolf (Werewolf class skills like Blood Moon). */
    public static void becomeWolf(ServerPlayer player) {
        if (!inWolfForm(player)) turn(player);
    }

    /**
     * The flat attack damage of the best melee weapon in the bag (hotbar and inventory), so a Werewolf's claws keep
     * up with their gear: what that weapon adds over a bare hand.
     */
    public static float clawBonus(ServerPlayer player) {
        float best = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (stack.isEmpty()) continue;
            float[] sum = {0};
            stack.forEachModifier(EquipmentSlot.MAINHAND, (attr, mod) -> {
                if (attr.value() == net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE.value()
                        && mod.operation() == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE) {
                    sum[0] += (float) mod.amount();
                }
            });
            best = Math.max(best, sum[0]);
        }
        return best;
    }

    public static String title(String curse) {
        return switch (curse) {
            case WEREWOLF -> "Werewolf";
            case VAMPIRE -> "Vampire";
            default -> "None";
        };
    }

    /** Gives (or with "" removes) a curse. */
    public static void set(ServerPlayer player, String curse) {
        if (!curse.isEmpty() && !curse.equals(WEREWOLF) && !curse.equals(VAMPIRE)) return;
        if (inWolfForm(player)) turnBack(player, false);
        PlayerRecord r = record(player);
        r.curse = curse;
        KingdomData.get(player.server).setDirty();
    }

    // ------------------------------------------------------------------ catching

    /** After a hit lands: maybe pass on a curse. */
    public static void onDamaged(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getNewDamage() <= 0) return;
        if (!record(player).curse.isEmpty()) return;
        Entity biter = event.getSource().getDirectEntity();
        String curse = null;
        double chance = CATCH_CHANCE;
        if (biter instanceof Werewolf w && w.isBeast()) curse = WEREWOLF;
        else if (biter instanceof PaleAlpha) {
            curse = WEREWOLF;
            chance = BOSS_CATCH_CHANCE;
        } else if (biter instanceof VampireNoble) curse = VAMPIRE;
        else if (biter instanceof CrimsonCountess) {
            curse = VAMPIRE;
            chance = BOSS_CATCH_CHANCE;
        }
        if (curse == null || player.getRandom().nextDouble() >= chance) return;
        catchCurse(player, curse);
    }

    public static void catchCurse(ServerPlayer player, String curse) {
        set(player, curse);
        player.level().playSound(null, player.blockPosition(), SoundEvents.ZOMBIE_VILLAGER_CURE, SoundSource.PLAYERS, 0.8f, 0.6f);
        player.sendSystemMessage(Component.literal(curse.equals(WEREWOLF)
                ? "The bite burns... you feel the moon pulling at you. You carry the werewolf curse."
                : "Your blood runs cold... you thirst. You carry the vampire curse.").withStyle(ChatFormatting.DARK_RED, ChatFormatting.ITALIC));
        player.sendSystemMessage(Component.literal(curse.equals(WEREWOLF)
                ? "Full moons turn you by force; other nights press Y to turn. No weapons or skills as a wolf. The town Alchemist can lift it."
                : "Melee hits heal you, Y dashes at night, sunlight burns without a helmet, food heals half as much. The town Alchemist can lift it.")
                .withStyle(ChatFormatting.GRAY));
    }

    // ------------------------------------------------------------------ the curse key

    /** The curse key (Y): werewolf turns (or turns back), vampire dashes. Night only. */
    public static void usePower(ServerPlayer player) {
        if (masters(player)) {
            if (inWolfForm(player)) turnBack(player, true);
            else turn(player);
            return;
        }
        String curse = record(player).curse;
        boolean blood = mastersBlood(player);
        if (curse.isEmpty() && !blood) {
            player.displayClientMessage(Component.literal("You carry no curse.").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        boolean night = isNight(player.level());
        if (curse.equals(WEREWOLF) && !blood) {
            if (inWolfForm(player)) {
                if (fullMoon(player.level()) && night) {
                    player.displayClientMessage(Component.literal("The full moon won't let you go.").withStyle(ChatFormatting.RED), true);
                } else {
                    turnBack(player, true);
                }
            } else if (night) {
                turn(player);
            } else {
                player.displayClientMessage(Component.literal("The wolf only wakes at night.").withStyle(ChatFormatting.GRAY), true);
            }
            return;
        }
        if (!night && !blood) {
            player.displayClientMessage(Component.literal("Bat form only works at night.").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        long now = player.level().getGameTime();
        if (now < dashReadyAt.getOrDefault(player.getUUID(), 0L)) {
            player.displayClientMessage(Component.literal("Bat dash ready in " + (dashReadyAt.get(player.getUUID()) - now + 19) / 20 + "s").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        dashReadyAt.put(player.getUUID(), now + DASH_COOLDOWN_TICKS);
        Vec3 look = player.getLookAngle();
        player.setDeltaMovement(look.x * 1.8, Math.max(0.25, look.y * 1.2), look.z * 1.8);
        player.hurtMarked = true;
        player.resetFallDistance();
        player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 40, 0, true, false, true));
        ServerLevel level = player.serverLevel();
        level.playSound(null, player.blockPosition(), SoundEvents.BAT_TAKEOFF, SoundSource.PLAYERS, 1.0f, 0.8f);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, player.getX(), player.getY() + 1, player.getZ(), 20, 0.4, 0.6, 0.4, 0.02);
    }

    private static void turn(ServerPlayer player) {
        wolves.add(player.getUUID());
        ServerLevel level = player.serverLevel();
        level.playSound(null, player.blockPosition(), SoundEvents.WOLF_HOWL, SoundSource.PLAYERS, 2.0f, 0.7f);
        level.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 1, player.getZ(), 25, 0.4, 0.8, 0.4, 0.02);
        player.displayClientMessage(Component.literal("You become the wolf.").withStyle(ChatFormatting.DARK_RED), true);
        wolfEffects(player);
    }

    private static void turnBack(ServerPlayer player, boolean announce) {
        if (!wolves.remove(player.getUUID())) return;
        for (var holder : java.util.List.of(MobEffects.MOVEMENT_SPEED, MobEffects.JUMP, MobEffects.DAMAGE_BOOST, MobEffects.NIGHT_VISION)) {
            MobEffectInstance inst = player.getEffect(holder);
            if (inst != null && inst.isAmbient()) player.removeEffect(holder);
        }
        if (announce) player.displayClientMessage(Component.literal("You are yourself again.").withStyle(ChatFormatting.GRAY), true);
    }

    private static void wolfEffects(ServerPlayer player) {
        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 60, 1, true, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.JUMP, 60, 1, true, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 60, 0, true, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 300, 0, true, false, true));
    }

    // ------------------------------------------------------------------ every second

    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 20 != 0 || !player.isAlive()) return;
        String curse = record(player).curse;
        if (masters(player)) {
            // Moonblood: the wolf comes and goes only when you say so
            if (inWolfForm(player)) wolfEffects(player);
            if (!curse.equals(VAMPIRE)) return;
        } else if (!curse.equals(WEREWOLF) && inWolfForm(player)) {
            turnBack(player, false); // cured, or left the Werewolf class while a wolf
        }
        boolean blood = mastersBlood(player);
        if (curse.isEmpty() && !blood) return;
        boolean night = isNight(player.level());
        if (curse.equals(WEREWOLF) && !masters(player)) {
            if (!night && inWolfForm(player)) {
                turnBack(player, true);
            } else if (night && fullMoon(player.level()) && !inWolfForm(player) && !player.isSpectator()) {
                player.sendSystemMessage(Component.literal("The full moon rises. You can't hold the wolf back.").withStyle(ChatFormatting.DARK_RED));
                turn(player);
            }
            if (inWolfForm(player)) wolfEffects(player);
        }
        if (curse.equals(VAMPIRE) || blood) {
            if (night) player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 300, 0, true, false, true));
            // Nightblood: the sun has no hold on a Vampire by class
            if (!blood && inSunlight(player) && player.getItemBySlot(EquipmentSlot.HEAD).isEmpty()
                    && !player.hasEffect(MobEffects.FIRE_RESISTANCE) && !player.isCreative() && !player.isSpectator()) {
                player.igniteForSeconds(3);
            }
        }
    }

    // ------------------------------------------------------------------ fighting

    /** Wolves can't fight with weapons; bare paws make enemies bleed. */
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getSource().getDirectEntity() instanceof ServerPlayer attacker) || !inWolfForm(attacker)) return;
        boolean master = masters(attacker);
        if (master && com.dominiontrademarketing.kingdomcore.skills.Abilities.isSkillHit()) {
            event.getEntity().addEffect(new MobEffectInstance(ModEffects.BLEEDING, 80, 0), attacker);
            return; // skill damage already counts the claws (Abilities.weaponDamage)
        }
        if (!attacker.getMainHandItem().isEmpty()) {
            event.setCanceled(true);
            attacker.displayClientMessage(Component.literal("Wolves can't hold weapons. Fight with your claws.").withStyle(ChatFormatting.RED), true);
            return;
        }
        event.setAmount(event.getAmount() + 3.0f + (master ? clawBonus(attacker) : 0f));
        event.getEntity().addEffect(new MobEffectInstance(ModEffects.BLEEDING, 80, 0), attacker);
    }

    /** Vampires heal a fifth of the melee damage they deal. */
    public static void onDamageDealt(LivingDamageEvent.Post event) {
        if (!(event.getSource().getDirectEntity() instanceof ServerPlayer attacker) || event.getNewDamage() <= 0) return;
        if (!isVampire(attacker) || event.getEntity() == attacker) return;
        attacker.heal(event.getNewDamage() * 0.2f * com.dominiontrademarketing.kingdomcore.skills.SpinOffSkills.lifeStealBoost(attacker));
        attacker.serverLevel().sendParticles(VampireNoble.BLOOD, event.getEntity().getX(), event.getEntity().getY() + 1,
                event.getEntity().getZ(), 6, 0.3, 0.4, 0.3, 0);
    }

    // ------------------------------------------------------------------ food and blood

    /** Vampires drink blood vials: heals 6. */
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack stack = event.getItemStack();
        if (stack.getItem() != ModItems.drop("blood_vial") || !isVampire(player)) return;
        stack.consume(1, player);
        player.heal(6.0f);
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.GENERIC_DRINK, SoundSource.PLAYERS, 1.0f, 0.8f);
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    // ------------------------------------------------------------------ cure

    /** The town Alchemist lifts a curse for coins. Call only when the player is next to the Alchemist. */
    public static Component cure(ServerPlayer player) {
        String curse = record(player).curse;
        if (curse.isEmpty()) return Chat.info("You carry no curse.");
        if (!Coins.spend(player, CURE_COST)) return Chat.error("Lifting a curse costs " + CURE_COST + " coins.");
        set(player, "");
        player.level().playSound(null, player.blockPosition(), SoundEvents.ZOMBIE_VILLAGER_CONVERTED, SoundSource.PLAYERS, 1.0f, 1.2f);
        player.serverLevel().sendParticles(ParticleTypes.HAPPY_VILLAGER, player.getX(), player.getY() + 1, player.getZ(), 20, 0.4, 0.6, 0.4, 0);
        return Component.literal("The " + title(curse).toLowerCase() + " curse is lifted (" + CURE_COST + " coins).").withStyle(ChatFormatting.GREEN);
    }

    public static Component status(ServerPlayer player) {
        String curse = record(player).curse;
        if (masters(player)) {
            return Component.literal("Moonblood: you master the wolf" + (inWolfForm(player) ? " (wolf form)" : "") + ". Press Y any time to turn or turn back."
                    + (curse.isEmpty() ? "" : " Curse: " + title(curse) + ".")).withStyle(ChatFormatting.DARK_RED);
        }
        if (mastersBlood(player)) {
            return Component.literal("Nightblood: you master the blood. Your hits heal you, the sun can't burn you, and Y is a bat dash any time."
                    + (curse.isEmpty() ? "" : " Curse: " + title(curse) + ".")).withStyle(ChatFormatting.DARK_RED);
        }
        if (curse.isEmpty()) return Chat.info("You carry no curse.");
        return Component.literal("Curse: " + title(curse) + (inWolfForm(player) ? " (wolf form)" : "")
                + ". Press Y at night to use it. The town Alchemist can lift it for " + CURE_COST + " coins.").withStyle(ChatFormatting.DARK_RED);
    }

    // ------------------------------------------------------------------ helpers

    static boolean isNight(Level level) {
        if (!level.dimensionType().hasSkyLight() || level.dimensionType().hasFixedTime()) return false;
        long t = level.getDayTime() % 24_000L; // from the clock, so it's right the moment the time changes
        return t >= 13_000L && t < 23_000L;
    }

    static boolean fullMoon(Level level) {
        return level.getMoonPhase() == 0;
    }

    private static boolean inSunlight(ServerPlayer player) {
        Level level = player.level();
        if (isNight(level) || level.isRaining() || !level.dimensionType().hasSkyLight() || level.dimensionType().hasFixedTime()) return false;
        if (player.isInWaterOrRain() || player.isInPowderSnow) return false;
        BlockPos head = BlockPos.containing(player.getX(), player.getEyeY(), player.getZ());
        return level.canSeeSky(head);
    }

    public static void forget(UUID player) {
        wolves.remove(player);
        dashReadyAt.remove(player);
    }

    /** Clears wolf forms (server stop). */
    public static void reset() {
        wolves.clear();
        dashReadyAt.clear();
    }
}
