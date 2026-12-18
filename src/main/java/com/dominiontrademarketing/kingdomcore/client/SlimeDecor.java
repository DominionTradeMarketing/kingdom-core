package com.dominiontrademarketing.kingdomcore.client;

import java.util.HashMap;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.model.SlimeModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.monster.Slime;

/**
 * Extra parts on top of the kingdom slimes: slate shards (shale), a lily pad and cattail (bog), a little cactus
 * (sand) and two horns (gloom). They ride the slime's squish. Texture: textures/entity/enemy/&lt;slime&gt;_decor.png.
 * The part list must match tools/enemies/slime_decor.py, which paints the textures.
 */
public class SlimeDecor extends RenderLayer<Slime, SlimeModel<Slime>> {
    /** texU, texV, pivot x y z, box x y z w h d (from the pivot), rotation x y z (radians), inflate */
    private static final Map<String, float[][]> PARTS = Map.of(
            "shale_slime", new float[][] {
                    {0, 0, -2, 16, -1, -1, -6, -1, 2, 6, 2, 0, 0, 0.2f, 0},
                    {8, 0, 2, 16, 0, -1, -4, -1, 2, 4, 2, 0.15f, 0, -0.25f, 0},
                    {16, 0, 0, 16, 2, 0, -3, -1, 1, 3, 1, -0.2f, 0, 0, 0}},
            "bog_slime", new float[][] {
                    {0, 0, 0, 15.9f, 0, -3, 0, -4, 5, 0, 5, 0, 0.3f, 0, 0},
                    {0, 8, 2, 16, 1, 0, -8, 0, 1, 8, 1, 0.1f, 0, -0.08f, 0},
                    {4, 8, 2, 16, 1, 0, -10, 0, 1, 3, 1, 0.1f, 0, -0.08f, 0.3f}},
            "sand_slime", new float[][] {
                    {0, 0, 0, 16, 0, -1, -6, -1, 2, 6, 2, 0, 0, 0.05f, 0},
                    {8, 0, 0, 16, 0, 1, -4, 0, 2, 1, 1, 0, 0, 0.05f, 0},
                    {16, 0, 0, 16, 0, 2, -6, 0, 1, 2, 1, 0, 0, 0.05f, 0}},
            "gloom_slime", new float[][] {
                    {0, 0, -3, 16, -2, 0, -3, 0, 1, 3, 1, 0, 0, -0.35f, 0},
                    {4, 0, 2, 16, -2, 0, -3, 0, 1, 3, 1, 0, 0, 0.35f, 0}},
            "mother_gloam", new float[][] {
                    {0, 0, 0, 16, 1, -1, -7, -1, 2, 7, 2, 0.1f, 0, 0.08f, 0},
                    {8, 0, -2, 16, 1, 0, -6, 0, 1, 6, 1, 0.15f, 0, -0.6f, 0},
                    {12, 0, 2, 16, 1, -1, -6, 0, 1, 6, 1, 0.15f, 0, 0.6f, 0},
                    {16, 0, -1, 11, 1, -1, -3, 0, 1, 3, 1, 0, 0, -0.9f, 0},
                    {0, 10, -2, 16.5f, -3, -1.5f, -2, -1.5f, 3, 3, 3, 0.25f, 0.45f, 0, 0},
                    {0, 18, 0, 16, -4.05f, -4, 0, 0, 8, 4, 0, 0, 0, 0, 0},
                    {14, 18, 2, 15.9f, 1, -2, 0, -2, 4, 0, 4, 0, 0.4f, 0, 0},
                    {24, 0, 0, 0, 0, -3.25f, 18, -4.1f, 2, 2, 0, 0, 0, 0, 0},
                    {28, 0, 0, 0, 0, 1.25f, 18, -4.1f, 2, 2, 0, 0, 0, 0, 0}});

    /** Slimes whose decor also has a full-bright pass (glowing eyes): textures/entity/enemy/&lt;name&gt;_decor_glow.png. */
    private static final java.util.Set<String> GLOW = java.util.Set.of("mother_gloam");

    private final Map<String, ModelPart> models = new HashMap<>();

    public SlimeDecor(RenderLayerParent<Slime, SlimeModel<Slime>> parent) {
        super(parent);
        PARTS.forEach((name, parts) -> models.put(name, bake(parts)));
    }

    static ModelPart bake(float[][] parts) {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        for (int i = 0; i < parts.length; i++) {
            float[] p = parts[i];
            root.addOrReplaceChild("part" + i,
                    CubeListBuilder.create().texOffs((int) p[0], (int) p[1])
                            .addBox(p[5], p[6], p[7], p[8], p[9], p[10], new CubeDeformation(p[14])),
                    PartPose.offsetAndRotation(p[2], p[3], p[4], p[11], p[12], p[13]));
        }
        return LayerDefinition.create(mesh, 32, 32).bakeRoot();
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, Slime slime, float limbSwing, float limbSwingAmount,
                       float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        if (slime.isInvisible()) return;
        String name = BuiltInRegistries.ENTITY_TYPE.getKey(slime.getType()).getPath();
        ModelPart part = models.get(name);
        if (part == null) return;
        ResourceLocation tex = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "textures/entity/enemy/" + name + "_decor.png");
        part.render(pose, buffers.getBuffer(RenderType.entityCutoutNoCull(tex)), light,
                LivingEntityRenderer.getOverlayCoords(slime, 0.0F));
        if (GLOW.contains(name)) {
            ResourceLocation glow = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "textures/entity/enemy/" + name + "_decor_glow.png");
            part.render(pose, buffers.getBuffer(RenderType.eyes(glow)), 0xF000F0, OverlayTexture.NO_OVERLAY);
        }
    }
}
