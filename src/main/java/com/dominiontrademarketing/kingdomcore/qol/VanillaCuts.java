package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Vanilla things that would skip our progression (person 2026-12-18: "cut anything vanilla that could disturb
 * things"; card: close the Nether and the End).
 * <ul>
 * <li>Items in {@code #kingdom_core:cut_vanilla} (diamond/netherite weapons and armor, mace, trident, totem, enchanted
 * golden apple...) are stripped from every loot roll by a global loot modifier and from villager trades. Their
 * recipes are switched off in data/minecraft/recipe.</li>
 * <li>The Nether, the End and the Twilight Forest dimension are closed: portals don't light, nobody travels there (creative/spectator admins
 * still can), and a player who is somehow inside is sent back to world spawn.</li>
 * </ul>
 */
public final class VanillaCuts {
    public static final TagKey<Item> CUT = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "cut_vanilla"));

    private static final DeferredRegister<MapCodec<? extends IGlobalLootModifier>> MODIFIERS =
            DeferredRegister.create(NeoForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS, KingdomCore.MODID);
    public static final Supplier<MapCodec<StripTag>> STRIP_TAG = MODIFIERS.register("strip_tag", () -> StripTag.CODEC);

    private VanillaCuts() {}

    public static void registerMod(IEventBus modBus) {
        MODIFIERS.register(modBus);
    }

    public static void register(IEventBus bus) {
        bus.addListener(VanillaCuts::onTravel);
        bus.addListener(VanillaCuts::onPortal);
        bus.addListener(VanillaCuts::onLogin);
        bus.addListener(VanillaCuts::onPlayerTick);
        bus.addListener(VanillaCuts::onTrade);
    }

    /** Removes every item with a tag from a loot roll. */
    public static final class StripTag extends LootModifier {
        public static final MapCodec<StripTag> CODEC = RecordCodecBuilder.mapCodec(inst -> codecStart(inst)
                .and(TagKey.codec(Registries.ITEM).fieldOf("tag").forGetter(m -> m.tag))
                .apply(inst, StripTag::new));
        private final TagKey<Item> tag;

        public StripTag(LootItemCondition[] conditions, TagKey<Item> tag) {
            super(conditions);
            this.tag = tag;
        }

        @Override
        protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot, LootContext context) {
            loot.removeIf(s -> s.is(tag));
            return loot;
        }

        @Override
        public MapCodec<? extends IGlobalLootModifier> codec() {
            return STRIP_TAG.get();
        }
    }

    /** Twilight Forest's own dimension too: we only use its bosses, fought in our dungeons. */
    private static final ResourceKey<Level> TWILIGHT = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath("twilightforest", "twilight_forest"));

    static boolean closed(ResourceKey<Level> dim) {
        return dim == Level.NETHER || dim == Level.END || dim.equals(TWILIGHT);
    }

    private static boolean exempt(net.minecraft.world.entity.Entity e) {
        return e instanceof ServerPlayer p && (p.isCreative() || p.isSpectator());
    }

    private static void onTravel(EntityTravelToDimensionEvent event) {
        if (!closed(event.getDimension()) || exempt(event.getEntity())) return;
        event.setCanceled(true);
        if (event.getEntity() instanceof ServerPlayer p) {
            p.displayClientMessage(Component.literal("This realm is sealed. Your road runs through Valemark.").withStyle(ChatFormatting.GRAY), true);
        }
    }

    private static void onPortal(BlockEvent.PortalSpawnEvent event) {
        event.setCanceled(true);
    }

    private static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) rescue(p);
    }

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer p && p.tickCount % 100 == 0) rescue(p);
    }

    /** Sends a player out of the Nether or the End to world spawn. */
    static boolean rescue(ServerPlayer p) {
        if (!closed(p.level().dimension()) || exempt(p)) return false;
        ServerLevel overworld = p.server.overworld();
        BlockPos spawn = overworld.getSharedSpawnPos();
        p.teleportTo(overworld, spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, p.getYRot(), p.getXRot());
        p.sendSystemMessage(Component.literal("That realm is sealed in Kingdom Core. You've been brought back to town.")
                .withStyle(ChatFormatting.GOLD));
        return true;
    }

    /** Takes cut items out of a villager's or wandering trader's offers before the trade screen opens. */
    private static void onTrade(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide() || !(event.getTarget() instanceof AbstractVillager v)) return;
        strip(v.getOffers());
    }

    static int strip(MerchantOffers offers) {
        int before = offers.size();
        offers.removeIf(o -> o.getResult().is(CUT));
        return before - offers.size();
    }

    /** Boot check: recipes off, loot stripped, trades stripped, portals and travel closed. */
    public static String selfTest(MinecraftServer server) {
        List<String> bad = new ArrayList<>();
        var recipes = server.getRecipeManager();
        for (String r : List.of("diamond_sword", "diamond_chestplate", "netherite_sword_smithing", "netherite_chestplate_smithing",
                "netherite_upgrade_smithing_template", "mace")) {
            if (recipes.byKey(ResourceLocation.withDefaultNamespace(r)).isPresent()) bad.add("recipe " + r + " still on");
        }
        if (recipes.byKey(ResourceLocation.withDefaultNamespace("diamond_pickaxe")).isEmpty()) bad.add("diamond pickaxe recipe gone (mining tool)");
        if (recipes.byKey(ResourceLocation.withDefaultNamespace("iron_sword")).isEmpty()) bad.add("iron sword recipe gone");
        if (!new ItemStack(Items.DIAMOND_CHESTPLATE).is(CUT) || !new ItemStack(Items.TOTEM_OF_UNDYING).is(CUT) || new ItemStack(Items.DIAMOND_PICKAXE).is(CUT)) {
            bad.add("cut_vanilla tag wrong");
        }

        ServerLevel level = server.overworld();
        var fake = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        // Evokers always drop a totem in vanilla.
        var evoker = EntityType.EVOKER.create(level);
        if (evoker != null) {
            LootTable table = server.reloadableRegistries().getLootTable(evoker.getLootTable());
            LootParams params = new LootParams.Builder(level)
                    .withParameter(LootContextParams.THIS_ENTITY, evoker)
                    .withParameter(LootContextParams.ORIGIN, evoker.position())
                    .withParameter(LootContextParams.DAMAGE_SOURCE, level.damageSources().playerAttack(fake))
                    .withParameter(LootContextParams.LAST_DAMAGE_PLAYER, fake)
                    .create(LootContextParamSets.ENTITY);
            for (int i = 0; i < 5; i++) {
                if (table.getRandomItems(params).stream().anyMatch(s -> s.is(CUT))) { bad.add("evoker still drops a totem"); break; }
            }
            evoker.discard();
        }
        // End city chests often hold diamond gear; bastions netherite.
        for (String chest : List.of("chests/end_city_treasure", "chests/bastion_treasure", "chests/ancient_city")) {
            LootTable table = server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.withDefaultNamespace(chest)));
            LootParams params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.ZERO).create(LootContextParamSets.CHEST);
            for (int i = 0; i < 40; i++) {
                if (table.getRandomItems(params).stream().anyMatch(s -> s.is(CUT))) { bad.add(chest + " still has cut items"); break; }
            }
        }

        MerchantOffers offers = new MerchantOffers();
        offers.add(new MerchantOffer(new ItemCost(Items.EMERALD, 20), new ItemStack(Items.DIAMOND_SWORD), 3, 10, 0.2f));
        offers.add(new MerchantOffer(new ItemCost(Items.EMERALD, 1), new ItemStack(Items.BREAD, 6), 16, 1, 0.05f));
        if (strip(offers) != 1 || offers.size() != 1) bad.add("villager trade strip wrong");

        if (!closed(Level.NETHER) || !closed(Level.END) || !closed(TWILIGHT) || closed(Level.OVERWORLD)) bad.add("closed realms wrong");
        return bad.isEmpty() ? "OK diamond/netherite/mace/totem cut from recipes, loot and trades; Nether, End and Twilight dimension closed"
                : "FAIL " + String.join("; ", bad);
    }
}
