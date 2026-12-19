package com.dominiontrademarketing.kingdomcore.relic;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.rules.RelicSettings;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The seven legendary relics and the pedestal each one rests on. Ids must match kingdom_settings/relics.json and
 * tools/relics/make_relics.py. What a relic does is in {@link RelicPowers}; who may hold it in {@link Relics}.
 */
public final class RelicItems {
    private RelicItems() {}

    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(KingdomCore.MODID);
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(KingdomCore.MODID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, KingdomCore.MODID);

    /** Marks an item as a relic. Relic weapons take no random weapon roll and can't be salvaged. */
    public interface Marker {
        String relicId();
    }

    /** Every relic item by relic id. */
    public static final Map<String, DeferredItem<? extends Item>> ALL = new LinkedHashMap<>();

    public static final DeferredItem<Item> GOLDEN_FLEECE = plain("golden_fleece");
    /** Base damage is the tier 1 number; {@link RelicPowers} raises it to the holder's own gear tier. */
    public static final DeferredItem<Item> EXCALIBUR = blade("excalibur", 3, -2.4f);
    public static final DeferredItem<Item> HOLY_GRAIL = plain("holy_grail");
    public static final DeferredItem<Item> MJOLNIR = blade("mjolnir", 5, -3.0f);
    public static final DeferredItem<Item> PANDORAS_BOX = plain("pandoras_box");
    public static final DeferredItem<Item> PHILOSOPHERS_STONE = plain("philosophers_stone");
    public static final DeferredItem<Item> GJALLARHORN = plain("gjallarhorn");

    /** Can't be broken, pushed or blown up: the relic's resting place. */
    public static final DeferredBlock<PedestalBlock> PEDESTAL = BLOCKS.register("relic_pedestal", () -> new PedestalBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(-1.0F, 3_600_000.0F).noLootTable().noOcclusion()
                    .lightLevel(s -> 10).sound(SoundType.STONE).pushReaction(PushReaction.BLOCK)));

    @SuppressWarnings("DataFlowIssue")
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PedestalBlockEntity>> PEDESTAL_ENTITY =
            BLOCK_ENTITIES.register("relic_pedestal", () -> BlockEntityType.Builder.of(PedestalBlockEntity::new, PEDESTAL.get()).build(null));

    private static DeferredItem<Item> plain(String id) {
        DeferredItem<Item> item = ITEMS.register(id, () -> new RelicItem(id));
        ALL.put(id, item);
        return item;
    }

    private static DeferredItem<Item> blade(String id, int damage, float speed) {
        DeferredItem<Item> item = ITEMS.register(id, () -> new RelicBlade(id, damage, speed));
        ALL.put(id, item);
        return item;
    }

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        BLOCKS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
    }

    /** The relic id of a stack ("excalibur"), or null when it isn't a relic. */
    @Nullable
    public static String relicOf(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof Marker m ? m.relicId() : null;
    }

    public static Item item(String relicId) {
        DeferredItem<? extends Item> item = ALL.get(relicId);
        return item == null ? net.minecraft.world.item.Items.AIR : item.get();
    }

    static Item.Properties props() {
        return new Item.Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant();
    }

    static void tooltip(String id, List<Component> lines) {
        RelicSettings.Relic r = Relics.settings().relic(id);
        if (r == null) return;
        lines.add(Component.literal("Legendary relic · only one exists").withStyle(ChatFormatting.LIGHT_PURPLE));
        lines.add(Component.literal(r.power()).withStyle(ChatFormatting.GOLD));
        lines.add(Component.literal("Can't be dropped, stored or traded. /kingdom relics").withStyle(ChatFormatting.DARK_GRAY));
    }

    /** A relic you use by right-clicking (or that simply works while carried). */
    static final class RelicItem extends Item implements Marker {
        private final String id;

        RelicItem(String id) {
            super(props());
            this.id = id;
        }

        @Override
        public String relicId() {
            return id;
        }

        @Override
        public boolean isFoil(ItemStack stack) {
            return true;
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (player instanceof ServerPlayer p) RelicPowers.use(p, id, stack);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
        }

        @Override
        public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
            tooltip(id, lines);
        }
    }

    /** Excalibur and Mjölnir: real melee weapons any class can swing. */
    static final class RelicBlade extends SwordItem implements Marker {
        private final String id;
        final double baseDamage;

        RelicBlade(String id, int damage, float speed) {
            super(Tiers.IRON, props().attributes(SwordItem.createAttributes(Tiers.IRON, damage, speed)));
            this.id = id;
            // players start with 1 attack damage; iron adds 2
            this.baseDamage = 1 + Tiers.IRON.getAttackDamageBonus() + damage;
        }

        @Override
        public String relicId() {
            return id;
        }

        @Override
        public boolean isFoil(ItemStack stack) {
            return true;
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (!"mjolnir".equals(id)) return InteractionResultHolder.pass(stack);
            if (player instanceof ServerPlayer p) RelicPowers.use(p, id, stack);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
        }

        @Override
        public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
            tooltip(id, lines);
        }
    }

    /** The pedestal: right-click to try for the relic that rests here. */
    public static final class PedestalBlock extends Block implements EntityBlock {
        private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 14, 14);

        public PedestalBlock(Properties props) {
            super(props);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return SHAPE;
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (level.isClientSide) return InteractionResult.SUCCESS;
            if (player instanceof ServerPlayer sp) RelicSites.click(sp, pos);
            return InteractionResult.CONSUME;
        }

        @Nullable
        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new PedestalBlockEntity(pos, state);
        }
    }

    /** Remembers which relic rests on this pedestal. */
    public static final class PedestalBlockEntity extends BlockEntity {
        String relic = "";

        public PedestalBlockEntity(BlockPos pos, BlockState state) {
            super(PEDESTAL_ENTITY.get(), pos, state);
        }

        public String relic() {
            return relic;
        }

        public void setRelic(String relic) {
            this.relic = relic;
            setChanged();
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putString("relic", relic);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            relic = tag.getString("relic");
        }
    }

    /** Item id ("kingdom_core:excalibur") of a relic. */
    static String itemId(String relicId) {
        return BuiltInRegistries.ITEM.getKey(item(relicId)).toString();
    }
}
