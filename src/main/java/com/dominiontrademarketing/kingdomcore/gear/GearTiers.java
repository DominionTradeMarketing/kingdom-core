package com.dominiontrademarketing.kingdomcore.gear;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.rules.GearLadder;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.google.gson.JsonParser;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * The 10-tier gear ladder in game (table: kingdom_settings/gear_tiers.json, rules in {@link GearLadder}).
 * <ul>
 * <li>To use a tier's gear a player needs its level and its boss beaten. Armor above that goes back to the bag with a
 * note; a weapon above it still works but hits like the same weapon type at the player's own top tier. So nobody is
 * overpowered by a friend's hand-me-downs, a lucky drop or a smithing table shortcut.</li>
 * <li>The top tiers' extra hearts ({@code armor.health}), split over the pieces worn.</li>
 * <li>A chat note with a button when a new tier opens up (level-up or boss kill).</li>
 * </ul>
 */
public final class GearTiers {
    private static final ResourceLocation VIGOR = GearWeapons.id("gear_vigor");
    private static final String SEEN_KEY = "kingdom_core_gear_tier";
    private static GearLadder ladder;
    /** When each "goes back in your bag" note was last sent, so a player isn't spammed. */
    private static final Map<String, Long> NOTE_COOLDOWN = new HashMap<>();

    private GearTiers() {}

    static void register(IEventBus bus) {
        bus.addListener(GearTiers::onPlayerTick);
        bus.addListener(EventPriority.LOW, GearTiers::onIncomingDamage);
    }

    public static GearLadder ladder() {
        if (ladder == null) {
            String path = "/data/" + KingdomCore.MODID + "/kingdom_settings/gear_tiers.json";
            try (InputStream in = GearTiers.class.getResourceAsStream(path)) {
                if (in == null) throw new IllegalStateException("Missing " + path);
                ladder = GearLadder.fromJson(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
            } catch (IOException e) {
                throw new IllegalStateException("Can't read " + path, e);
            }
        }
        return ladder;
    }

    private static PlayerRecord record(ServerPlayer p) {
        return KingdomData.get(p.server).player(p.getUUID());
    }

    /** The highest tier this player may use (1 at least). */
    public static int allowed(ServerPlayer p) {
        PlayerRecord r = record(p);
        return ladder().allowed(r.level, r.bossClears);
    }

    /** The ladder tier of any item (class gear, or the extra items in the table), or 0. */
    public static int tierOf(ItemStack stack) {
        if (stack.isEmpty()) return 0;
        GearDefinition def = Gear.of(stack);
        if (def != null) return def.tier();
        return ladder().itemTier(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
    }

    /** Why this player can't use {@code tier} yet, like "Needs Lv 25 and the Hydra beaten", or null if they can. */
    @Nullable
    public static String lock(ServerPlayer p, int tier) {
        PlayerRecord r = record(p);
        return ladder().lock(tier, r.level, r.bossClears);
    }

    /**
     * Why this player can't wear {@code stack} yet, or null when they can. Gear a mining rank opens (gear_tiers.json
     * "item_ranks", the Gemforged mining set) only asks for that rank; everything else asks for its tier.
     */
    @Nullable
    public static String itemLock(ServerPlayer p, ItemStack stack) {
        int tier = tierOf(stack);
        String rankId = ladder().itemRank(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        if (!rankId.isEmpty()) {
            var ranks = com.dominiontrademarketing.kingdomcore.data.Definitions.mining().perks().ranks();
            long ores = record(p).oresMined;
            for (var rank : ranks) {
                if (!rank.id().equals(rankId)) continue;
                return ores >= rank.ores() ? null : "needs mining rank " + rank.name() + " (" + ores + "/" + rank.ores() + " ores)";
            }
        }
        return tier <= allowed(p) ? null : lock(p, tier);
    }

    // ------------------------------------------------------------ armor, hearts and new-tier notes

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.tickCount % 10 != 3 || p.isSpectator()) return;
        refresh(p);
    }

    /** Puts too-high armor back in the bag, sets the top tiers' extra hearts, and announces a newly opened tier. */
    public static void refresh(ServerPlayer p) {
        int allowed = allowed(p);
        if (!p.isCreative()) {
            for (EquipmentSlot slot : Gear.ARMOR_SLOTS) {
                ItemStack worn = p.getItemBySlot(slot);
                int tier = tierOf(worn);
                if (tier <= allowed) continue;
                String why = itemLock(p, worn);
                if (why == null) continue;
                p.setItemSlot(slot, ItemStack.EMPTY);
                if (!p.getInventory().add(worn)) p.drop(worn, false);
                note(p, worn.getHoverName().getString() + " is tier " + tier + ": " + why + ". It went back in your bag.");
            }
        }
        double health = 0;
        for (EquipmentSlot slot : Gear.ARMOR_SLOTS) {
            ItemStack worn = p.getItemBySlot(slot);
            GearDefinition def = worn.getItem() instanceof ArmorItem ? Gear.of(worn) : null;
            if (def != null && def.tier() <= allowed) health += def.armor().health() / 4.0;
        }
        AttributeInstance max = p.getAttribute(Attributes.MAX_HEALTH);
        if (max != null) {
            if (health > 0) max.addOrReplacePermanentModifier(new AttributeModifier(VIGOR, health, AttributeModifier.Operation.ADD_VALUE));
            else if (max.hasModifier(VIGOR)) max.removeModifier(VIGOR);
            if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
        }
        int seen = p.getPersistentData().getInt(SEEN_KEY);
        if (allowed > seen) {
            p.getPersistentData().putInt(SEEN_KEY, allowed);
            // The first look only records where the player is, so old saves don't get a pile of notes.
            if (seen > 0) announce(p, allowed);
        }
    }

    private static void announce(ServerPlayer p, int tier) {
        GearLadder.Tier t = ladder().tier(tier);
        if (t == null) return;
        p.sendSystemMessage(Component.literal("⚒ Tier " + tier + " gear unlocked: " + t.name() + "! ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal("The Blacksmith can upgrade your tier " + (tier - 1) + " pieces to it. ").withStyle(ChatFormatting.YELLOW))
                .append(Chat.button("[How]", "/kingdom stronger", "Open the Stronger page", ChatFormatting.AQUA)));
        p.level().playSound(null, p.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.PLAYERS, 0.5f, 1.2f);
    }

    private static void note(ServerPlayer p, String text) {
        long now = p.server.getTickCount();
        Long last = NOTE_COOLDOWN.get(p.getStringUUID() + text);
        if (last != null && now - last < 200) return;
        NOTE_COOLDOWN.put(p.getStringUUID() + text, now);
        p.sendSystemMessage(Chat.error(text));
    }

    // ------------------------------------------------------------ weapons above your tier

    /** After the other gear bonuses: a too-high weapon hits like the same weapon type at the holder's top tier. */
    private static void onIncomingDamage(LivingIncomingDamageEvent event) {
        DamageSource source = event.getSource();
        if (!(source.getEntity() instanceof ServerPlayer p) || p == event.getEntity() || p.isCreative()) return;
        double scale = scale(p, p.getMainHandItem());
        if (scale < 1) event.setAmount((float) (event.getAmount() * scale));
    }

    /** 1 for a weapon the player may use, otherwise its power at their top tier over its own power. */
    public static double scale(ServerPlayer p, ItemStack weapon) {
        return scale(allowed(p), weapon);
    }

    /** {@link #scale(ServerPlayer, ItemStack)} for a holder whose top tier is {@code allowed} (the tooltip uses it on the client). */
    public static double scale(int allowed, ItemStack weapon) {
        GearDefinition def = weapon.getItem() instanceof ArmorItem ? null : Gear.of(weapon);
        if (def == null) return 1;
        if (def.tier() <= allowed) return 1;
        GearDefinition own = null;
        for (GearDefinition d : Gear.definitions()) {
            if (d.weapon().type() == def.weapon().type() && d.tier() <= allowed && (own == null || d.tier() > own.tier())) own = d;
        }
        if (own == null || def.weapon().power() <= 0) return 1;
        return Math.min(1, own.weapon().power() / def.weapon().power());
    }

    /** The weapon of {@code classId}'s set at {@code tier} (or the closest tier below), or air. */
    public static net.minecraft.world.item.Item classWeapon(String classId, int tier) {
        GearDefinition best = null;
        for (GearDefinition d : Gear.definitions()) {
            if (d.classId().equals(com.dominiontrademarketing.kingdomcore.data.Definitions.family(classId)) && d.tier() <= tier && (best == null || d.tier() > best.tier())) best = d;
        }
        if (best == null) return net.minecraft.world.item.Items.AIR;
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, best.weapon().id());
        return BuiltInRegistries.ITEM.containsKey(id) ? BuiltInRegistries.ITEM.get(id) : net.minecraft.world.item.Items.AIR;
    }

    /** For tests and admin: forget which tier a player last saw, so the next unlock is announced again. */
    public static void resetSeen(Player p) {
        p.getPersistentData().remove(SEEN_KEY);
    }
}
