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
        bus.addListener(VanillaCuts::onOpenMenu);
        bus.addListener(VanillaCuts::onAboutToStart);
        bus.addListener(VanillaCuts::onDatapackSync);
        bus.addListener(VanillaCuts::onAnvil);
    }

    /** Recipes switched off. NeoForge ships its own tag-based copies of some vanilla recipes that win over a data file override, so they're also taken out in code. */
    static final java.util.Set<ResourceLocation> CUT_RECIPES = java.util.stream.Stream.of("diamond_sword", "diamond_axe",
            "diamond_helmet", "diamond_chestplate", "diamond_leggings", "diamond_boots", "netherite_sword_smithing",
            "netherite_axe_smithing", "netherite_pickaxe_smithing", "netherite_shovel_smithing", "netherite_hoe_smithing",
            "netherite_helmet_smithing", "netherite_chestplate_smithing", "netherite_leggings_smithing", "netherite_boots_smithing",
            "netherite_upgrade_smithing_template", "mace").map(ResourceLocation::withDefaultNamespace).collect(java.util.stream.Collectors.toUnmodifiableSet());

    /**
     * Mods we use only for their looks (card 2026-12-18: our gear wears the Fantasy Armor and Fantasy Weapons models,
     * look/GearLooks): none of their own items can be crafted, or they would skip the gear ladder.
     */
    public static final java.util.Set<String> CUT_RECIPE_MODS = java.util.Set.of("fantasy_armor", "fantasy_weapons");

    static int removeRecipes(MinecraftServer server) {
        var manager = server.getRecipeManager();
        List<net.minecraft.world.item.crafting.RecipeHolder<?>> keep = new ArrayList<>();
        int removed = 0;
        for (var holder : manager.getRecipes()) {
            if (CUT_RECIPES.contains(holder.id()) || CUT_RECIPE_MODS.contains(holder.id().getNamespace())) removed++;
            else keep.add(holder);
        }
        if (removed > 0) manager.replaceRecipes(keep);
        return removed;
    }

    private static void onAboutToStart(net.neoforged.neoforge.event.server.ServerAboutToStartEvent event) {
        removeRecipes(event.getServer());
    }

    /** After /reload (player null) the recipes come back from disk, so take them out again before clients get them. */
    private static void onDatapackSync(net.neoforged.neoforge.event.OnDatapackSyncEvent event) {
        if (event.getPlayer() == null) removeRecipes(event.getPlayerList().getServer());
    }

    /** Removes vanilla enchantments from an item (card 2026-12-18: remove enchanting). Returns whether it had any. */
    public static boolean disenchant(ItemStack stack) {
        var ench = stack.get(net.minecraft.core.component.DataComponents.ENCHANTMENTS);
        if (ench == null || ench.isEmpty()) return false;
        stack.remove(net.minecraft.core.component.DataComponents.ENCHANTMENTS);
        return true;
    }

    /** The vanilla enchanting table screen never opens (the Enchanter's Altar opens its own rune screen). */
    private static void onOpenMenu(net.neoforged.neoforge.event.entity.player.PlayerContainerEvent.Open event) {
        if (!(event.getContainer() instanceof net.minecraft.world.inventory.EnchantmentMenu)) return;
        if (event.getEntity() instanceof ServerPlayer p && !p.isCreative()) {
            p.closeContainer();
            p.displayClientMessage(Component.literal("Vanilla enchanting is off. For runes, right-click your kingdom's Enchanter's Altar without sneaking.")
                    .withStyle(ChatFormatting.GRAY), true);
        }
    }

    /** No enchanting through the anvil either (books or enchanted gear as the second item). */
    private static void onAnvil(net.neoforged.neoforge.event.AnvilUpdateEvent event) {
        ItemStack right = event.getRight();
        if (right.has(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS) || right.isEnchanted()) event.setCanceled(true);
    }

    /** Removes every item with a tag from a loot roll. */
    public static final class StripTag extends LootModifier {
        public static final MapCodec<StripTag> CODEC = RecordCodecBuilder.mapCodec(inst -> codecStart(inst)
                .and(TagKey.codec(Registries.ITEM).fieldOf("tag").forGetter(m -> m.tag))
                .and(com.mojang.serialization.Codec.BOOL.optionalFieldOf("disenchant", false).forGetter(m -> m.disenchant))
                .apply(inst, StripTag::new));
        private final TagKey<Item> tag;
        private final boolean disenchant;

        public StripTag(LootItemCondition[] conditions, TagKey<Item> tag, boolean disenchant) {
            super(conditions);
            this.tag = tag;
            this.disenchant = disenchant;
        }

        @Override
        protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot, LootContext context) {
            loot.removeIf(s -> s.is(tag));
            if (disenchant) loot.forEach(VanillaCuts::disenchant);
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
        if (!(event.getEntity() instanceof ServerPlayer p) || p.tickCount % 100 != 0) return;
        rescue(p);
        if (p.isCreative()) return;
        // Gear enchanted before enchanting was removed loses it.
        boolean any = false;
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) any |= disenchant(inv.getItem(i));
        if (any) p.displayClientMessage(Component.literal("Vanilla enchantments faded from your gear. Runes are the Kingdom's gear magic.")
                .withStyle(ChatFormatting.GRAY), true);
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
        offers.forEach(o -> disenchant(o.getResult()));
        return before - offers.size();
    }

    /** Boot check: recipes off, loot stripped, trades stripped, portals and travel closed. */
    public static String selfTest(MinecraftServer server) {
        List<String> bad = new ArrayList<>();
        var recipes = server.getRecipeManager();
        for (ResourceLocation r : CUT_RECIPES) {
            if (recipes.byKey(r).isPresent()) bad.add("recipe " + r.getPath() + " still on");
        }
        long looks = recipes.getRecipes().stream().filter(h -> CUT_RECIPE_MODS.contains(h.id().getNamespace())).count();
        if (looks > 0) bad.add(looks + " recipes of the looks-only mods still on");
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
                if (table.getRandomItems(params).stream().anyMatch(s -> s.is(CUT) || s.isEnchanted())) { bad.add(chest + " still has cut or enchanted items"); break; }
            }
        }

        MerchantOffers offers = new MerchantOffers();
        offers.add(new MerchantOffer(new ItemCost(Items.EMERALD, 20), new ItemStack(Items.DIAMOND_SWORD), 3, 10, 0.2f));
        offers.add(new MerchantOffer(new ItemCost(Items.EMERALD, 1), new ItemStack(Items.BREAD, 6), 16, 1, 0.05f));
        ItemStack bow = new ItemStack(Items.BOW);
        bow.enchant(server.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(net.minecraft.world.item.enchantment.Enchantments.POWER), 3);
        offers.add(new MerchantOffer(new ItemCost(Items.EMERALD, 5), bow, 3, 10, 0.2f));
        offers.add(new MerchantOffer(new ItemCost(Items.EMERALD, 5), new ItemStack(Items.ENCHANTED_BOOK), 3, 10, 0.2f));
        if (strip(offers) != 2 || offers.size() != 2 || offers.stream().anyMatch(o -> o.getResult().isEnchanted())) bad.add("villager trade strip wrong");
        // Fishing treasure and chest gear come out unenchanted.
        LootTable fishing = server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.withDefaultNamespace("gameplay/fishing/treasure")));
        LootParams fishParams = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.ZERO)
                .withParameter(LootContextParams.TOOL, new ItemStack(Items.FISHING_ROD)).create(LootContextParamSets.FISHING);
        for (int i = 0; i < 40; i++) {
            if (fishing.getRandomItems(fishParams).stream().anyMatch(s -> s.isEnchanted() || s.is(Items.ENCHANTED_BOOK))) { bad.add("fishing treasure still enchanted"); break; }
        }

        if (!closed(Level.NETHER) || !closed(Level.END) || !closed(TWILIGHT) || closed(Level.OVERWORLD)) bad.add("closed realms wrong");
        return bad.isEmpty() ? "OK diamond/netherite/mace/totem/enchanting cut from recipes, loot and trades; Nether, End and Twilight dimension closed"
                : "FAIL " + String.join("; ", bad);
    }
}
