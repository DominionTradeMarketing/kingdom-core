package com.dominiontrademarketing.kingdomcore.enemy;

import java.util.ArrayList;
import java.util.List;

import com.dominiontrademarketing.kingdomcore.boss.CrimsonCountess;
import com.dominiontrademarketing.kingdomcore.boss.PaleAlpha;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.gear.Gear;
import com.dominiontrademarketing.kingdomcore.gear.GearDefinition;
import com.dominiontrademarketing.kingdomcore.mining.MiningContent;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.qol.Pouch;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * Silver bane: werewolves and vampires (and the two rare bosses that spread their curses) take extra damage from a
 * player who fights with silver. Like the Witcher's silver sword or Skyrim's silver weapons, but with no second
 * weapon to carry: you either swing a silver-forged tier weapon (Lichbound, Silverthorn) or pay the Blacksmith once
 * for "Silver Edge", which silvers every weapon you use from then on (melee, arrows, skills and staff bolts).
 * A bonus, never a requirement: everything can still be killed without silver. Draft numbers below.
 * The first time a player hits one of these without silver, chat tells them where to get it (once per player).
 */
public final class SilverBane {
    private SilverBane() {}

    /** Extra damage against common werewolves and vampires (Draft). */
    public static final float BONUS = 0.5f;
    /** Extra damage against the Pale Alpha and the Crimson Countess: smaller so silver doesn't trivialise them (Draft). */
    public static final float BOSS_BONUS = 0.25f;
    /** Silver Edge price at the Blacksmith: silver ingots (bag or pouch) and coins (Draft). */
    public static final int INGOTS = 3;
    public static final int COINS = 40;
    /** Gear set ids made from silver: their weapons count as silver without Silver Edge. */
    private static final List<String> SILVER_SETS = List.of("lichbound_", "silverthorn_");

    public static void register(IEventBus bus) {
        bus.addListener(EventPriority.LOW, SilverBane::onIncomingDamage);
    }

    /** True for the enemies silver hurts. */
    public static boolean weakToSilver(LivingEntity e) {
        return e instanceof Werewolf || e instanceof VampireNoble || e instanceof Bloodthrall
                || e instanceof PaleAlpha || e instanceof CrimsonCountess;
    }

    static boolean isBoss(LivingEntity e) {
        return e instanceof PaleAlpha || e instanceof CrimsonCountess;
    }

    /** A weapon forged from silver (Lichbound or Silverthorn tier). */
    public static boolean silverWeapon(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        GearDefinition def = Gear.of(stack);
        if (def == null || def.weapon() == null) return false;
        for (String prefix : SILVER_SETS) if (def.id().startsWith(prefix)) return true;
        return false;
    }

    /** Whether this player's hits count as silver right now. */
    public static boolean hasSilver(ServerPlayer p) {
        return record(p).silverEdge || silverWeapon(p.getMainHandItem());
    }

    /** Damage multiplier for a hit by {@code p} on {@code victim}: 1 when silver doesn't apply. */
    public static float multiplier(ServerPlayer p, LivingEntity victim) {
        if (!weakToSilver(victim) || !hasSilver(p)) return 1f;
        return 1f + (isBoss(victim) ? BOSS_BONUS : BONUS);
    }

    private static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide() || !weakToSilver(victim)) return;
        if (!(event.getSource().getEntity() instanceof ServerPlayer p)) return;
        float m = multiplier(p, victim);
        if (m > 1f) {
            event.setAmount(event.getAmount() * m);
            if (victim.level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.END_ROD, victim.getX(), victim.getY() + victim.getBbHeight() * 0.6, victim.getZ(),
                        6, 0.25, 0.3, 0.25, 0.04);
                level.playSound(null, victim.blockPosition(), SoundEvents.AMETHYST_BLOCK_HIT, SoundSource.PLAYERS, 0.8f, 1.6f);
            }
            return;
        }
        PlayerRecord r = record(p);
        if (!r.silverHinted) {
            r.silverHinted = true;
            KingdomData.get(p.server).setDirty();
            p.sendSystemMessage(Chat.info("Silver burns werewolves and vampires (+" + Math.round(BONUS * 100)
                    + "% damage). The Blacksmith can give your weapons a Silver Edge."));
        }
    }

    private static PlayerRecord record(ServerPlayer p) {
        return KingdomData.get(p.server).player(p.getUUID());
    }

    private static String ingotId() {
        return BuiltInRegistries.ITEM.getKey(MiningContent.SILVER_INGOT.get()).toString();
    }

    /** Silver ingots the player can pay with: bag plus pouch. */
    static long ingots(ServerPlayer p) {
        return p.getInventory().countItem(MiningContent.SILVER_INGOT.get()) + Pouch.count(p, ingotId());
    }

    /** The Blacksmith dialog row: what Silver Edge does and what it costs (or that you have it). */
    public static void blacksmithRow(ServerPlayer p, ClientSync.Dialog d) {
        if (record(p).silverEdge) {
            d.action("kingdom_core:silver_ingot", "Silver Edge: done", "Your weapons hit werewolves and vampires harder", "kingdom town silver");
        } else {
            d.action("kingdom_core:silver_ingot", "Silver Edge (" + INGOTS + " silver ingots + " + COINS + " coins)",
                    "Every weapon you use hits werewolves and vampires +" + Math.round(BONUS * 100) + "% · you have "
                            + ingots(p) + " silver", "kingdom town silver buy");
        }
    }

    /** Explains Silver Edge (from the Blacksmith row or /kingdom town silver). */
    public static Component info(ServerPlayer p) {
        PlayerRecord r = record(p);
        if (r.silverEdge) return Chat.info("Silver Edge: your weapons, arrows and skills hit werewolves and vampires +"
                + Math.round(BONUS * 100) + "% (rare bosses +" + Math.round(BOSS_BONUS * 100) + "%).");
        return Chat.info("Silver Edge costs " + INGOTS + " silver ingots and " + COINS + " coins at the Blacksmith. "
                + "Silver ore is found underground; smelt it into ingots. Lichbound and Silverthorn weapons are silver already.");
    }

    /** Buys Silver Edge at the Blacksmith: takes the ingots (bag first, then pouch) and the coins. */
    public static Component buy(ServerPlayer p) {
        PlayerRecord r = record(p);
        if (r.silverEdge) return info(p);
        if (!NpcManager.isNear(p, NpcManager.Role.BLACKSMITH)) {
            return Chat.error("Stand next to the " + NpcManager.Role.BLACKSMITH.title() + " for a Silver Edge.");
        }
        long have = ingots(p);
        if (have < INGOTS) {
            return Chat.error("Silver Edge needs " + INGOTS + " silver ingots. You have " + have
                    + ". Mine silver ore underground and smelt it.");
        }
        if (Coins.balance(p.server, p.getUUID()) < COINS) return Chat.error("Silver Edge costs " + COINS + " coins. You have " + Coins.balance(p.server, p.getUUID()) + ".");
        if (!Coins.spend(p, COINS)) return Chat.error("Silver Edge costs " + COINS + " coins.");
        int left = INGOTS;
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
            ItemStack s = inv.getItem(i);
            if (s.is(MiningContent.SILVER_INGOT.get())) {
                int n = Math.min(left, s.getCount());
                s.shrink(n);
                left -= n;
            }
        }
        if (left > 0) Pouch.take(p, ingotId(), left);
        r.silverEdge = true;
        KingdomData.get(p.server).setDirty();
        p.level().playSound(null, p.blockPosition(), SoundEvents.SMITHING_TABLE_USE, SoundSource.PLAYERS, 1f, 1.2f);
        return Component.literal("Silver Edge done: werewolves and vampires take +" + Math.round(BONUS * 100)
                + "% from every weapon you use.").withStyle(ChatFormatting.GREEN);
    }

    // ------------------------------------------------------------ self test

    /** Boot check: who is weak, multipliers with and without silver, the buy takes ingots + coins once. */
    public static List<String> selfTest(ServerPlayer hero, LivingEntity werewolf, LivingEntity bystander) {
        List<String> bad = new ArrayList<>();
        PlayerRecord r = record(hero);
        boolean savedEdge = r.silverEdge;
        long savedCoins = r.coins;
        try {
            r.silverEdge = false;
            hero.getInventory().clearContent();
            if (!weakToSilver(werewolf)) bad.add("werewolf not weak to silver");
            if (weakToSilver(bystander)) bad.add(bystander.getType().getDescriptionId() + " weak to silver");
            if (multiplier(hero, werewolf) != 1f) bad.add("silver bonus without silver");
            r.silverEdge = true;
            if (Math.abs(multiplier(hero, werewolf) - (1f + BONUS)) > 1e-4) bad.add("Silver Edge bonus wrong: " + multiplier(hero, werewolf));
            if (multiplier(hero, bystander) != 1f) bad.add("silver bonus on a non-weak enemy");
            r.silverEdge = false;
            // buying needs the Blacksmith nearby; the caller stands the hero there
            r.coins = COINS;
            hero.getInventory().add(new ItemStack(MiningContent.SILVER_INGOT.get(), 2));
            buy(hero);
            if (r.silverEdge) bad.add("Silver Edge sold for 2 ingots");
            hero.getInventory().add(new ItemStack(MiningContent.SILVER_INGOT.get(), 2));
            buy(hero);
            if (!r.silverEdge) bad.add("Silver Edge not sold with " + ingots(hero) + " ingots and " + r.coins + " coins");
            if (r.coins != 0) bad.add("Silver Edge took " + (COINS - r.coins) + " coins, not " + COINS);
            if (ingots(hero) != 1) bad.add("Silver Edge left " + ingots(hero) + " ingots, not 1");
        } finally {
            r.silverEdge = savedEdge;
            r.coins = savedCoins;
            hero.getInventory().clearContent();
        }
        return bad;
    }
}
