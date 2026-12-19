package com.dominiontrademarketing.kingdomcore.look;

import java.util.IdentityHashMap;
import java.util.Map;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.gear.Gear;
import com.dominiontrademarketing.kingdomcore.gear.GearDefinition;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.common.NeoForge;
import software.bernie.geckolib.animatable.client.GeoRenderProvider;
import software.bernie.geckolib.renderer.GeoArmorRenderer;

/**
 * Client half of {@link GearLooks}: draws our class gear with the Fantasy Armor and Fantasy Weapons models.
 * <ul>
 * <li>Worn armor: our armor items are plain {@link ArmorItem}s, so Minecraft asks their client extension for a model.
 * We answer with the look's own GeckoLib armor renderer, set up for a stand-in stack of the look's item (that
 * renderer reads its model, texture and colour from the item it is given).</li>
 * <li>Weapons and item icons: after both mods baked their models, our item's model is pointed at the look's. For a
 * weapon that is Fantasy Weapons' own switching model: the small sprite in the bag, the big one in the hand.</li>
 * <li>Like Fantasy Armor itself, the player's bare arms are hidden under a chest piece (its sleeves replace them).</li>
 * </ul>
 */
public final class GearLookClient {
    private static final Map<Item, ItemStack> STAND_INS = new IdentityHashMap<>();
    @Nullable
    private static LookModel lookModel;
    /** For the agent play test: 3D armor pieces drawn, and item models pointed at a look, since the game started. */
    private static int armorDrawn = 0;
    private static int weaponModels = 0;
    private static int armorIcons = 0;

    private GearLookClient() {}

    static void init(IEventBus modBus) {
        modBus.addListener(GearLookClient::onClientExtensions);
        // LOWEST: Fantasy Weapons swaps its switching (small/big) models in at normal priority; we want those.
        modBus.addListener(EventPriority.LOWEST, GearLookClient::onBake);
        NeoForge.EVENT_BUS.addListener(GearLookClient::onRenderPlayerPre);
        NeoForge.EVENT_BUS.addListener(GearLookClient::onRenderPlayerPost);
    }

    public static int armorDrawn() {
        return armorDrawn;
    }

    public static int weaponModels() {
        return weaponModels;
    }

    public static int armorIcons() {
        return armorIcons;
    }

    /**
     * The model a held weapon is drawn with in the hand, when that is a different (big) model from the one in the
     * bag; otherwise null. {@link SheathedWeaponClient} uses it to put the same big weapon on the back.
     */
    @Nullable
    public static BakedModel bigModel(ItemStack stack, Player player) {
        if (Gear.weapon(stack) == null) return null;
        BakedModel model = Minecraft.getInstance().getItemRenderer().getModel(stack, player.level(), null, player.getId());
        BakedModel held = model.applyTransform(ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, new PoseStack(), false);
        return held == model ? null : held;
    }

    private static void onClientExtensions(RegisterClientExtensionsEvent event) {
        IClientItemExtensions armor = new IClientItemExtensions() {
            @Override
            public HumanoidModel<?> getHumanoidArmorModel(LivingEntity entity, ItemStack stack, EquipmentSlot slot, HumanoidModel<?> original) {
                HumanoidModel<?> look = look(entity, stack, slot, original);
                return look == null ? original : look;
            }
        };
        for (Item item : Gear.items()) {
            if (item instanceof ArmorItem) event.registerItem(armor, item);
        }
    }

    /** The stand-in stack of the look's own item for one of our armor pieces, or null if it has no look here. */
    @Nullable
    private static ItemStack standIn(ItemStack stack, EquipmentSlot slot) {
        GearDefinition def = Gear.of(stack);
        if (def == null) return null;
        ResourceLocation id = GearLooks.armorPiece(def, slot);
        if (id == null) return null;
        Item item = BuiltInRegistries.ITEM.get(id);
        if (item == Items.AIR) return null;
        return STAND_INS.computeIfAbsent(item, Item::getDefaultInstance);
    }

    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static HumanoidModel<?> look(LivingEntity entity, ItemStack stack, EquipmentSlot slot, HumanoidModel<?> original) {
        ItemStack standIn = standIn(stack, slot);
        if (standIn == null) return null;
        HumanoidModel<?> model = GeoRenderProvider.of(standIn).getGeoArmorRenderer(entity, standIn, slot, (HumanoidModel) original);
        if (!(model instanceof GeoArmorRenderer<?> geo)) return null;
        if (lookModel == null) lookModel = new LookModel();
        lookModel.next(geo, entity, standIn, slot, original);
        return lookModel;
    }

    /**
     * Draws one piece of a look straight away: {@code standIn} is the look's own (possibly dyed) item and {@code base}
     * the armor layer's posed model for that slot. Used for costume pieces ({@link WardrobeClient}), which show with
     * or without armor under them. False if the item has no 3D armor here.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static boolean drawStandIn(PoseStack pose, LivingEntity entity, ItemStack standIn, EquipmentSlot slot, HumanoidModel<?> base, int light) {
        HumanoidModel<?> model = GeoRenderProvider.of(standIn).getGeoArmorRenderer(entity, standIn, slot, (HumanoidModel) base);
        if (!(model instanceof GeoArmorRenderer<?> geo)) return false;
        if (lookModel == null) lookModel = new LookModel();
        lookModel.next(geo, entity, standIn, slot, base);
        lookModel.renderToBuffer(pose, null, light, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, -1);
        armorDrawn--; // counted as a costume piece by the caller, not as a gear look
        return true;
    }

    /**
     * What Minecraft's armor layer gets instead of its flat armor model. The layer calls it once per texture layer and
     * again for a trim or an enchant glint; the look is drawn on the first call only (the GeckoLib renderer draws its
     * whole model, textures and glint itself).
     */
    private static final class LookModel extends HumanoidModel<LivingEntity> {
        @Nullable
        private GeoArmorRenderer<?> geo;
        private LivingEntity entity;
        private ItemStack standIn = ItemStack.EMPTY;
        private EquipmentSlot slot = EquipmentSlot.CHEST;
        private HumanoidModel<?> base;

        LookModel() {
            super(Minecraft.getInstance().getEntityModels().bakeLayer(ModelLayers.PLAYER_INNER_ARMOR));
        }

        void next(GeoArmorRenderer<?> geo, LivingEntity entity, ItemStack standIn, EquipmentSlot slot, HumanoidModel<?> base) {
            this.geo = geo;
            this.entity = entity;
            this.standIn = standIn;
            this.slot = slot;
            this.base = base;
        }

        @Override
        public void renderToBuffer(PoseStack pose, VertexConsumer buffer, int light, int overlay, int color) {
            GeoArmorRenderer<?> renderer = this.geo;
            if (renderer == null) return;
            this.geo = null;
            Minecraft mc = Minecraft.getInstance();
            renderer.prepForRender(this.entity, this.standIn, this.slot, this.base, mc.renderBuffers().bufferSource(),
                    mc.getTimer().getGameTimeDeltaPartialTick(true), 0, 0, 0, 0);
            renderer.renderToBuffer(pose, null, light, overlay, color);
            armorDrawn++;
        }
    }

    private static void onBake(ModelEvent.ModifyBakingResult event) {
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        int weapons = 0;
        int icons = 0;
        for (GearDefinition def : Gear.definitions()) {
            if (point(models, def.weapon().id(), GearLooks.weapon(def))) weapons++;
            for (EquipmentSlot slot : Gear.ARMOR_SLOTS) {
                ResourceLocation piece = GearLooks.armorPiece(def, slot);
                if (piece != null && point(models, def.id() + piece.getPath().substring(piece.getPath().lastIndexOf('_')), piece)) icons++;
            }
        }
        weaponModels = weapons;
        armorIcons = icons;
        KingdomCore.LOGGER.info("Gear looks: {} weapons and {} armor icons use the Fantasy Weapons / Fantasy Armor models", weapons, icons);
    }

    /** Points our item's model at the look's baked model. False if there is no look or its model isn't there. */
    private static boolean point(Map<ModelResourceLocation, BakedModel> models, String ours, @Nullable ResourceLocation look) {
        if (look == null) return false;
        BakedModel model = models.get(ModelResourceLocation.inventory(look));
        if (model == null) return false;
        models.put(ModelResourceLocation.inventory(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, ours)), model);
        return true;
    }

    private static boolean sleeved(Player player) {
        Boolean wardrobe = WardrobeClient.sleeved(player);
        if (wardrobe != null) return wardrobe;
        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        return chest.getItem() instanceof ArmorItem && standIn(chest, EquipmentSlot.CHEST) != null;
    }

    private static void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
        if (sleeved(event.getEntity())) arms(event.getRenderer().getModel(), false);
    }

    private static void onRenderPlayerPost(RenderPlayerEvent.Post event) {
        if (sleeved(event.getEntity())) arms(event.getRenderer().getModel(), true);
    }

    private static void arms(PlayerModel<?> model, boolean visible) {
        model.rightArm.visible = visible;
        model.rightSleeve.visible = visible;
        model.leftArm.visible = visible;
        model.leftSleeve.visible = visible;
    }
}
