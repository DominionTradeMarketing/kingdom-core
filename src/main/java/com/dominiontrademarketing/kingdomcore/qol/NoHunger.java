package com.dominiontrademarketing.kingdomcore.qol;

import com.dominiontrademarketing.kingdomcore.curse.Curses;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * No hunger: food is for healing (like the Hunger Strike and Hearty Meals mods).
 * <ul>
 * <li>The food level is held at {@link #HELD_FOOD} every tick: never drains, no starving, sprinting always works.
 * 17 is below vanilla's natural regeneration line (18) and below full (20), so vanilla never heals by itself and
 * food can always be eaten.</li>
 * <li>Eating heals {@link #HEAL_PER_NUTRITION} of max health per nutrition point (steak 8 = 40%, bread 5 = 25%).
 * Half as much with the Hunger effect (some enemy hits) or the vampire curse.</li>
 * <li>Food can't be eaten at full health, so it isn't wasted (golden apples and other always-edible food still can).</li>
 * <li>Out of combat (10 seconds without a hit, see {@link DungeonManager#inCombat}) and outside dungeon runs, health
 * refills by {@link #REGEN_PER_SECOND} of max health a second. Not while poisoned, withering or burning.</li>
 * </ul>
 */
public final class NoHunger {
    public static final int HELD_FOOD = 17;
    public static final float HEAL_PER_NUTRITION = 0.05f;
    public static final float REGEN_PER_SECOND = 0.04f;

    private NoHunger() {}

    public static void register(IEventBus bus) {
        bus.addListener(NoHunger::onPlayerTick);
        bus.addListener(NoHunger::onStartEating);
        bus.addListener(NoHunger::onFinishEating);
    }

    /** How much one meal heals, before the Hunger effect and vampire halving. */
    public static float healFor(int nutrition, float maxHealth) {
        return nutrition <= 0 ? 0 : Math.max(1f, maxHealth * nutrition * HEAL_PER_NUTRITION);
    }

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        hold(player.getFoodData());
        if (player.tickCount % 20 == 0) regen(player);
    }

    /** One second of out-of-combat healing. */
    static void regen(ServerPlayer player) {
        if (!player.isAlive() || player.isCreative() || player.isSpectator()) return;
        if (player.getHealth() >= player.getMaxHealth() || DungeonManager.inCombat(player) || DungeonManager.isInRun(player.getUUID())) return;
        if (player.hasEffect(MobEffects.POISON) || player.hasEffect(MobEffects.WITHER) || player.isOnFire()) return;
        player.heal((float) (player.getMaxHealth() * REGEN_PER_SECOND
                * com.dominiontrademarketing.kingdomcore.accessory.Accessories.charmValue(player, "herbalists_charm", "herbalist_heal", 1.0)));
    }

    static void hold(FoodData food) {
        if (food.getFoodLevel() != HELD_FOOD) food.setFoodLevel(HELD_FOOD);
        food.setSaturation(0);
        food.setExhaustion(0);
    }

    /** No eating at full health (both sides, so the client doesn't start the eating animation). */
    private static void onStartEating(LivingEntityUseItemEvent.Start event) {
        if (!(event.getEntity() instanceof Player player) || player.isCreative()) return;
        FoodProperties food = event.getItem().get(DataComponents.FOOD);
        if (food == null || food.canAlwaysEat() || player.getHealth() < player.getMaxHealth()) return;
        event.setCanceled(true);
        if (player instanceof ServerPlayer sp) {
            sp.displayClientMessage(Component.literal("You're at full health. Save it for a fight.").withStyle(ChatFormatting.GRAY), true);
        }
    }

    private static void onFinishEating(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack stack = event.getItem();
        FoodProperties food = stack.getFoodProperties(player);
        if (food == null) return;
        float heal = healFor(food.nutrition(), player.getMaxHealth());
        if (player.hasEffect(MobEffects.HUNGER)) heal *= 0.5f;
        if (Curses.VAMPIRE.equals(Curses.curseOf(player))) heal *= 0.5f;
        heal *= (float) com.dominiontrademarketing.kingdomcore.accessory.Accessories.charmValue(player, "herbalists_charm", "herbalist_heal", 1.0);
        if (heal > 0) player.heal(heal);
        hold(player.getFoodData());
    }

    /** Boot-check part: food held, eating heals (half with Hunger), no eating at full health, out-of-combat regen. */
    public static String selfTest(ServerPlayer hero) {
        java.util.List<String> bad = new java.util.ArrayList<>();
        float max = hero.getMaxHealth();
        try {
            hero.getFoodData().setFoodLevel(3);
            hero.getFoodData().setExhaustion(3);
            hold(hero.getFoodData());
            if (hero.getFoodData().getFoodLevel() != HELD_FOOD || hero.getFoodData().getExhaustionLevel() != 0) bad.add("food level not held");
            if (!hero.canEat(false)) bad.add("can't eat with hunger held");

            hero.setHealth(max * 0.25f);
            ItemStack beef = new ItemStack(net.minecraft.world.item.Items.COOKED_BEEF);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new LivingEntityUseItemEvent.Finish(hero, beef, 0, ItemStack.EMPTY));
            float want = Math.min(max, max * 0.25f + healFor(8, max));
            if (Math.abs(hero.getHealth() - want) > 0.01f) bad.add("steak healed to " + hero.getHealth() + ", expected " + want);

            hero.setHealth(max * 0.25f);
            hero.addEffect(new net.minecraft.world.effect.MobEffectInstance(MobEffects.HUNGER, 100, 0));
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new LivingEntityUseItemEvent.Finish(hero, beef, 0, ItemStack.EMPTY));
            want = Math.min(max, max * 0.25f + healFor(8, max) * 0.5f);
            if (Math.abs(hero.getHealth() - want) > 0.01f) bad.add("Hunger effect: steak healed to " + hero.getHealth() + ", expected " + want);
            hero.removeEffect(MobEffects.HUNGER);

            hero.setHealth(max);
            var start = new LivingEntityUseItemEvent.Start(hero, new ItemStack(net.minecraft.world.item.Items.BREAD), 32);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(start);
            if (!start.isCanceled()) bad.add("could eat bread at full health");
            var apple = new LivingEntityUseItemEvent.Start(hero, new ItemStack(net.minecraft.world.item.Items.GOLDEN_APPLE), 32);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(apple);
            if (apple.isCanceled()) bad.add("golden apple blocked at full health");
            hero.setHealth(max * 0.5f);
            var hurt = new LivingEntityUseItemEvent.Start(hero, new ItemStack(net.minecraft.world.item.Items.BREAD), 32);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(hurt);
            if (hurt.isCanceled()) bad.add("couldn't eat bread when hurt");

            DungeonManager.forgetCombat(hero.getUUID());
            hero.setHealth(max * 0.5f);
            regen(hero);
            want = max * (0.5f + REGEN_PER_SECOND);
            if (DungeonManager.inCombat(hero)) bad.add("test player counted as in combat");
            else if (Math.abs(hero.getHealth() - want) > 0.01f) bad.add("out-of-combat regen gave " + hero.getHealth() + ", expected " + want);
        } finally {
            hero.removeEffect(MobEffects.HUNGER);
            hero.setHealth(max);
            hold(hero.getFoodData());
        }
        return bad.isEmpty() ? "OK" : "FAIL " + bad;
    }
}
