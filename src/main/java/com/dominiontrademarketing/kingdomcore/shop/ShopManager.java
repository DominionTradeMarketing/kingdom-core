package com.dominiontrademarketing.kingdomcore.shop;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.rules.ShopDefinition;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Coin shops run by town NPCs (Market Trader, Alchemist). What they sell and the prices are in
 * data/kingdom_core/kingdom_shops. Buying only works next to the NPC, and the server checks everything.
 */
public final class ShopManager {
    private ShopManager() {}

    /** Opens the first shop this NPC runs. Returns false if it runs none. */
    public static boolean openFor(ServerPlayer player, NpcManager.Role role) {
        for (ShopDefinition shop : Definitions.shops().values()) {
            if (shop.npc().equals(role.id())) {
                open(player, shop);
                return true;
            }
        }
        return false;
    }

    public static void open(ServerPlayer player, ShopDefinition shop) {
        ClientSync.sync(player, true);
        JsonObject o = new JsonObject();
        o.addProperty("id", shop.id());
        o.addProperty("title", shop.title());
        o.addProperty("greeting", shop.greeting());
        NpcManager.Role role = NpcManager.Role.byId(shop.npc());
        o.addProperty("atNpc", role == null || NpcManager.isNear(player, role));
        o.addProperty("npcTitle", role == null ? "" : role.title());
        JsonArray items = new JsonArray();
        for (ShopDefinition.Entry e : shop.entries()) {
            JsonObject j = new JsonObject();
            j.addProperty("item", e.item());
            j.addProperty("count", e.count());
            j.addProperty("price", e.price());
            j.addProperty("potion", e.potion());
            j.addProperty("category", e.category());
            items.add(j);
        }
        o.add("items", items);
        PacketDistributor.sendToPlayer(player, new KingdomPayloads.OpenScreen("shop", o.toString()));
    }

    public static Component open(ServerPlayer player, String shopId) {
        ShopDefinition shop = Definitions.shops().get(shopId);
        if (shop == null) return Chat.error("No shop called " + shopId + ".");
        open(player, shop);
        return Component.empty();
    }

    /** Buys entry {@code index} of a shop {@code times} times (each time gives the entry's count). */
    public static Component buy(ServerPlayer player, String shopId, int index, int times) {
        ShopDefinition shop = Definitions.shops().get(shopId);
        if (shop == null) return Chat.error("No shop called " + shopId + ".");
        ShopDefinition.Entry entry = shop.entry(index);
        if (entry == null) return Chat.error("That isn't for sale.");
        NpcManager.Role role = NpcManager.Role.byId(shop.npc());
        if (role != null && !NpcManager.isNear(player, role)) return Chat.error("Stand next to the " + role.title() + " to buy.");
        ItemStack sample = ShopItems.stack(entry);
        if (sample.isEmpty()) return Chat.error("That item doesn't exist on this server.");
        times = Math.max(1, Math.min(times, 64));
        long total = (long) entry.price() * times;
        if (!Coins.spend(player, total)) {
            return Chat.error("You need " + total + " coins. You have " + Coins.balance(player.server, player.getUUID()) + ".");
        }
        for (int i = 0; i < times; i++) {
            // Puts it in the inventory, or drops it at the player's feet if full.
            player.getInventory().placeItemBackInInventory(ShopItems.stack(entry));
        }
        player.level().playSound(null, player.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 0.6f, 1.0f);
        ClientSync.sync(player, true);
        int got = entry.count() * times;
        return Component.literal("Bought " + got + "x " + sample.getHoverName().getString() + " for " + total + " coins.")
                .withStyle(ChatFormatting.GREEN);
    }
}
