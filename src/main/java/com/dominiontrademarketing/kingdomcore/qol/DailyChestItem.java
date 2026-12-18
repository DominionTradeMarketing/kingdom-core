package com.dominiontrademarketing.kingdomcore.qol;

import java.util.List;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.economy.Coins;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

/**
 * The Daily Chest: right-click to open. Gives coins (contracts.json chest_coins) and a roll on the loot table
 * kingdom_core:gameplay/daily_chest.
 */
public class DailyChestItem extends Item {
    public static final ResourceKey<LootTable> LOOT = ResourceKey.create(Registries.LOOT_TABLE,
            ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "gameplay/daily_chest"));

    public DailyChestItem(Properties props) {
        super(props);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer sp) open(sp, stack);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    /** Opens one chest from {@code stack}. Returns what it gave, for the boot check. */
    static String open(ServerPlayer p, ItemStack stack) {
        if (stack.isEmpty()) return "nothing";
        stack.shrink(1);
        int coins = Definitions.contracts().chestCoins();
        Coins.give(p, coins, "Daily Chest");
        LootTable table = p.server.reloadableRegistries().getLootTable(LOOT);
        LootParams params = new LootParams.Builder(p.serverLevel())
                .withParameter(LootContextParams.ORIGIN, p.position())
                .withParameter(LootContextParams.THIS_ENTITY, p)
                .withLuck(p.getLuck())
                .create(LootContextParamSets.GIFT);
        // cut items never come out of the chest: gems instead (qol/LeanLoot)
        List<ItemStack> loot = LeanLoot.swap(table.getRandomItems(params), p.getRandom());
        StringBuilder got = new StringBuilder();
        for (ItemStack s : loot) {
            if (got.length() > 0) got.append(", ");
            got.append(s.getCount()).append(" ").append(s.getHoverName().getString());
            if (!p.getInventory().add(s)) p.drop(s, false);
        }
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.CHEST_OPEN, SoundSource.PLAYERS, 0.8f, 1.1f);
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 1.2f);
        p.serverLevel().sendParticles(ParticleTypes.HAPPY_VILLAGER, p.getX(), p.getY() + 1.2, p.getZ(), 16, 0.5, 0.5, 0.5, 0.05);
        if (got.length() > 0) p.sendSystemMessage(Component.literal("The Daily Chest held: " + got).withStyle(ChatFormatting.GOLD));
        return got.toString();
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("A reward for finishing all of a day's contracts.").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("Right-click to open.").withStyle(ChatFormatting.DARK_GRAY));
    }
}
