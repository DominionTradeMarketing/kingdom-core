package com.dominiontrademarketing.kingdomcore.client;

import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;

/**
 * Real 3D parts on the player-model enemies: hoods, capes, robes, pauldrons, hair, ears, helmets... so they read
 * as modelled characters, not just painted skins. Each part rides one of the player model's bones and so follows
 * the vanilla walk/attack poses and keeps held items and armor.
 *
 * <p>Data: assets/kingdom_core/decor/&lt;entity id&gt;.json, a Bedrock geo (box UV) whose top-level bones are named
 * head, body, right_arm, left_arm, right_leg or left_leg and pivot where the player model's parts do; texture
 * textures/entity/decor/&lt;entity id&gt;.png. Both are written by tools/enemies/humanoid_decor.py. Entities with no
 * decor file draw as before.
 */
public class HumanoidDecor<T extends Mob, M extends HumanoidModel<T>> extends RenderLayer<T, M> {
    private static final Map<String, Optional<Decor>> CACHE = new HashMap<>();
    private static final java.util.Set<String> BONES = java.util.Set.of("head", "body", "right_arm", "left_arm", "right_leg", "left_leg");

    /** glow: optional full-bright texture (decor/&lt;id&gt;_glow.png) drawn over the same parts, or null. */
    record Decor(ResourceLocation texture, ResourceLocation glow, List<Map.Entry<String, ModelPart>> parts) {}

    public HumanoidDecor(RenderLayerParent<T, M> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, T entity, float limbSwing, float limbSwingAmount,
            float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        if (entity.isInvisible()) return;
        ResourceLocation type = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        if (!KingdomCore.MODID.equals(type.getNamespace())) return;
        Decor decor = CACHE.computeIfAbsent(type.getPath(), HumanoidDecor::load).orElse(null);
        if (decor == null) return;
        M model = getParentModel();
        int overlay = LivingEntityRenderer.getOverlayCoords(entity, 0.0f);
        draw(pose, model, decor, buffers.getBuffer(RenderType.entityCutoutNoCull(decor.texture())), light, overlay);
        // full-bright pass after the cutout one (asking for another buffer ends the first one's batch)
        if (decor.glow() != null) draw(pose, model, decor, buffers.getBuffer(RenderType.eyes(decor.glow())), 0xF000F0, OverlayTexture.NO_OVERLAY);
    }

    private void draw(PoseStack pose, M model, Decor decor, VertexConsumer vc, int light, int overlay) {
        for (Map.Entry<String, ModelPart> e : decor.parts()) {
            ModelPart anchor = anchor(model, e.getKey());
            if (anchor == null || !anchor.visible) continue;
            pose.pushPose();
            if (model.young) {  // same scaling HumanoidModel (AgeableListModel) uses for child-sized mobs
                boolean head = "head".equals(e.getKey());
                float s = head ? 0.75f : 0.5f;
                pose.scale(s, s, s);
                pose.translate(0.0f, head ? 1.0f : 1.5f, 0.0f);
            }
            anchor.translateAndRotate(pose);
            e.getValue().render(pose, vc, light, overlay);
            pose.popPose();
        }
    }

    private static ModelPart anchor(HumanoidModel<?> m, String bone) {
        return switch (bone) {
            case "head" -> m.head;
            case "body" -> m.body;
            case "right_arm" -> m.rightArm;
            case "left_arm" -> m.leftArm;
            case "right_leg" -> m.rightLeg;
            case "left_leg" -> m.leftLeg;
            default -> null;
        };
    }

    private static Optional<Decor> load(String id) {
        ResourceLocation file = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "decor/" + id + ".json");
        try {
            var res = Minecraft.getInstance().getResourceManager().getResource(file);
            if (res.isEmpty()) return Optional.empty();
            JsonObject geo;
            try (Reader r = res.get().openAsReader()) {
                geo = JsonParser.parseReader(r).getAsJsonObject().getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
            }
            JsonObject desc = geo.getAsJsonObject("description");
            int tw = desc.get("texture_width").getAsInt(), th = desc.get("texture_height").getAsInt();
            Map<String, JsonObject> bones = new HashMap<>();
            Map<String, List<String>> children = new HashMap<>();
            List<String> tops = new ArrayList<>();
            for (JsonElement el : geo.getAsJsonArray("bones")) {
                JsonObject b = el.getAsJsonObject();
                String name = b.get("name").getAsString();
                bones.put(name, b);
                if (b.has("parent")) children.computeIfAbsent(b.get("parent").getAsString(), k -> new ArrayList<>()).add(name);
                else tops.add(name);
            }
            List<Map.Entry<String, ModelPart>> parts = new ArrayList<>();
            for (String top : tops) {
                if (!BONES.contains(top)) {
                    KingdomCore.LOGGER.warn("decor {}: top bone {} is not a player-model part", id, top);
                    continue;
                }
                MeshDefinition mesh = new MeshDefinition();
                // the anchor part has already moved to its pivot, so this bone's own pivot is the origin
                addBone(mesh.getRoot(), "b", bones.get(top), bones, children, pivot(bones.get(top)), true);
                parts.add(Map.entry(top, LayerDefinition.create(mesh, tw, th).bakeRoot()));
            }
            ResourceLocation glow = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "textures/entity/decor/" + id + "_glow.png");
            if (Minecraft.getInstance().getResourceManager().getResource(glow).isEmpty()) glow = null;
            return Optional.of(new Decor(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "textures/entity/decor/" + id + ".png"), glow, parts));
        } catch (Exception ex) {
            KingdomCore.LOGGER.warn("decor {} failed to load: {}", id, ex.toString());
            return Optional.empty();
        }
    }

    /** A bone's pivot in Bedrock space (y up, feet at 0). Model-part space is y down with 24 at the feet; x and z
     *  keep their sign (matches the player model in both formats), rotations keep their sign too. */
    private static float[] pivot(JsonObject bone) {
        JsonArray p = bone.getAsJsonArray("pivot");
        return new float[] {p.get(0).getAsFloat(), p.get(1).getAsFloat(), p.get(2).getAsFloat()};
    }

    private static PartPose pose(float[] pivot, float[] parentPivot, JsonArray rot) {
        float rx = rot == null ? 0 : rot.get(0).getAsFloat(), ry = rot == null ? 0 : rot.get(1).getAsFloat(),
                rz = rot == null ? 0 : rot.get(2).getAsFloat();
        return PartPose.offsetAndRotation(pivot[0] - parentPivot[0], parentPivot[1] - pivot[1], pivot[2] - parentPivot[2],
                rx * Mth.DEG_TO_RAD, ry * Mth.DEG_TO_RAD, rz * Mth.DEG_TO_RAD);
    }

    private static void addBone(PartDefinition parent, String name, JsonObject bone, Map<String, JsonObject> bones,
            Map<String, List<String>> children, float[] parentPivot, boolean top) {
        float[] pv = pivot(bone);
        PartPose bp = top ? PartPose.ZERO : pose(pv, parentPivot, bone.getAsJsonArray("rotation"));
        PartDefinition part = parent.addOrReplaceChild(name, CubeListBuilder.create(), bp);
        int i = 0;
        if (bone.has("cubes")) {
            for (JsonElement el : bone.getAsJsonArray("cubes")) {
                JsonObject c = el.getAsJsonObject();
                float[] cp = c.has("rotation") ? floats(c.getAsJsonArray("pivot")) : pv;
                PartDefinition holder = c.has("rotation")
                        ? part.addOrReplaceChild("c" + i, CubeListBuilder.create(), pose(cp, pv, c.getAsJsonArray("rotation")))
                        : part;
                float[] o = floats(c.getAsJsonArray("origin")), s = floats(c.getAsJsonArray("size"));
                JsonArray uv = c.getAsJsonArray("uv");
                float inflate = c.has("inflate") ? c.get("inflate").getAsFloat() : 0.0f;
                // box UV uses the floored size (as the texture was painted); the rest of the size becomes growth
                float[] f = new float[3], g = new float[3];
                for (int k = 0; k < 3; k++) {
                    f[k] = (float) Math.floor(s[k] + 1e-4);
                    g[k] = (s[k] - f[k]) / 2.0f;
                }
                float minX = o[0] - cp[0] + g[0];
                float minY = cp[1] - (o[1] + s[1]) + g[1];
                float minZ = o[2] - cp[2] + g[2];
                holder.addOrReplaceChild("k" + i, CubeListBuilder.create().texOffs(uv.get(0).getAsInt(), uv.get(1).getAsInt())
                        .addBox(minX, minY, minZ, f[0], f[1], f[2], new CubeDeformation(g[0] + inflate, g[1] + inflate, g[2] + inflate)),
                        PartPose.ZERO);
                i++;
            }
        }
        for (String child : children.getOrDefault(bone.get("name").getAsString(), List.of())) {
            addBone(part, "n" + child, bones.get(child), bones, children, pv, false);
        }
    }

    private static float[] floats(JsonArray a) {
        return new float[] {a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()};
    }
}
