package com.dominiontrademarketing.kingdomcore.look;

import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ElytraItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client half of {@link SheathedWeapons}: remembers each visible player's put-away weapon and draws it on their body.
 *
 * <p>A class weapon with a big in-hand model ({@link GearLooks}) is drawn with that model; anything else with its
 * "ground" display, which every item model has.
 */
public final class SheathedWeaponClient {
    private static final Map<Integer, ItemStack> BY_ENTITY = new HashMap<>();
    /** Put-away weapons drawn since the game started (the agent play test reads it). */
    private static int drawn = 0;
    /** How much of its in-hand size a big weapon keeps on the back. */
    private static final float BIG_ON_BACK = 0.67f;

    private SheathedWeaponClient() {}

    static void init(IEventBus modBus) {
        modBus.addListener(SheathedWeaponClient::onAddLayers);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> BY_ENTITY.clear());
    }

    static void receive(int entityId, ItemStack weapon) {
        if (weapon.isEmpty()) BY_ENTITY.remove(entityId);
        else BY_ENTITY.put(entityId, weapon);
    }

    /** The weapon this player shows put away right now, or empty. */
    public static ItemStack shown(Player player) {
        ItemStack stack = BY_ENTITY.get(player.getId());
        return stack == null ? ItemStack.EMPTY : stack;
    }

    public static int drawn() {
        return drawn;
    }

    private static void onAddLayers(EntityRenderersEvent.AddLayers event) {
        for (PlayerSkin.Model skin : event.getSkins()) {
            EntityRenderer<? extends Player> found = event.getSkin(skin);
            if (found instanceof PlayerRenderer renderer) renderer.addLayer(new Layer(renderer));
        }
    }

    private static final class Layer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        Layer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, float limbSwing,
                float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            ItemStack stack = shown(player);
            if (stack.isEmpty() || player.isInvisible() || player.getPose() == Pose.SLEEPING) return;
            // Wings and a cape-wide glider cover the back; a weapon poking through them looks broken.
            if (player.getItemBySlot(EquipmentSlot.CHEST).getItem() instanceof ElytraItem) return;
            // The server's word can be half a second old: never show the weapon that is in a hand right now.
            if (ItemStack.isSameItem(stack, player.getMainHandItem()) || ItemStack.isSameItem(stack, player.getOffhandItem())) return;

            pose.pushPose();
            // Body space: x toward the player's left, y down from the neck, z out of the back; one unit is one block.
            getParentModel().body.translateAndRotate(pose);
            boolean armored = !player.getItemBySlot(EquipmentSlot.CHEST).isEmpty();
            float out = armored ? 0.24f : 0.19f;
            float size;
            switch (SheathedWeapons.spot(stack)) {
                case BACK_BOW -> {
                    pose.translate(0.03f, 0.33f, out);
                    pose.mulPose(Axis.ZP.rotationDegrees(180 + 25));
                    size = 0.85f;
                }
                case BACK_STAFF -> {
                    // Staffs and hammers: the head up, over the right shoulder.
                    pose.translate(-0.02f, 0.25f, out);
                    pose.mulPose(Axis.ZP.rotationDegrees(180 + 20));
                    size = 0.95f;
                }
                case LOWER_BACK -> {
                    // Daggers lie flat across the belt, grip to the right hand.
                    pose.translate(0f, 0.62f, out - 0.02f);
                    pose.mulPose(Axis.ZP.rotationDegrees(-45));
                    size = 0.6f;
                }
                default -> {
                    // Grip over the right shoulder, point down past the left hip.
                    pose.translate(0f, 0.32f, out);
                    pose.mulPose(Axis.ZP.rotationDegrees(15));
                    size = 0.9f;
                }
            }
            net.minecraft.client.resources.model.BakedModel big = GearLookClient.bigModel(stack, player);
            if (big != null) {
                // A weapon with a big in-hand model (look/GearLooks) wears that one on the back too. Its hand display
                // is 2 or 3 times a normal sword; two thirds of that keeps a greatsword's point off the ground.
                float times = Math.max(1f, big.getTransforms().thirdPersonRightHand.scale.x() / 0.85f * BIG_ON_BACK);
                pose.scale(size * times, size * times, size);
                Minecraft.getInstance().getItemRenderer().render(stack, ItemDisplayContext.NONE, false, pose, buffers, light,
                        OverlayTexture.NO_OVERLAY, big);
            } else {
                // The ground display is half size and lifted two pixels: undo both so `size` is the real scale.
                pose.scale(size * 2, size * 2, size * 2);
                pose.translate(0f, -0.125f, 0f);
                Minecraft.getInstance().getItemRenderer().renderStatic(null, stack, ItemDisplayContext.GROUND, false, pose, buffers,
                        player.level(), light, OverlayTexture.NO_OVERLAY, player.getId());
            }
            pose.popPose();
            drawn++;
        }
    }
}
