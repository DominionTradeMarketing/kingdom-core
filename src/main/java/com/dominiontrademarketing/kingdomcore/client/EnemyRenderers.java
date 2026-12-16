package com.dominiontrademarketing.kingdomcore.client;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.enemy.MossbackTroll;
import com.dominiontrademarketing.kingdomcore.enemy.Werewolf;
import com.dominiontrademarketing.kingdomcore.registry.ModEnemies;
import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.SlimeRenderer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.monster.Slime;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/** Client only: how each world enemy is drawn. */
public final class EnemyRenderers {
    private EnemyRenderers() {}

    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, path);
    }

    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEnemies.GREENWOOD_ARCHER.get(), SkinnedHumanoidRenderer::new);
        event.registerEntityRenderer(ModEnemies.GREENWOOD_WARDEN.get(), SkinnedHumanoidRenderer::new);
        event.registerEntityRenderer(ModEnemies.DUSKBLADE.get(), SkinnedHumanoidRenderer::new);
        event.registerEntityRenderer(ModEnemies.VAMPIRE_NOBLE.get(), SkinnedHumanoidRenderer::new);
        event.registerEntityRenderer(ModEnemies.BLOODTHRALL.get(), SkinnedHumanoidRenderer::new);
        event.registerEntityRenderer(ModEnemies.BOG_SLIME.get(), KingdomSlimeRenderer::new);
        event.registerEntityRenderer(ModEnemies.GLOOM_SLIME.get(), KingdomSlimeRenderer::new);
        event.registerEntityRenderer(ModEnemies.SHALE_SLIME.get(), KingdomSlimeRenderer::new);
        event.registerEntityRenderer(ModEnemies.MOSSBACK_TROLL.get(), TrollRenderer::new);
        event.registerEntityRenderer(ModEnemies.WEREWOLF.get(), WerewolfRenderer::new);
    }

    /** Vanilla slime model with our own skin per slime type. */
    static class KingdomSlimeRenderer extends SlimeRenderer {
        KingdomSlimeRenderer(EntityRendererProvider.Context context) {
            super(context);
        }

        @Override
        public ResourceLocation getTextureLocation(Slime entity) {
            return id("textures/entity/enemy/" + BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath() + ".png");
        }
    }

    /** GeckoLib model: geo/entity/mossback_troll.geo.json + its animations and texture. */
    static class TrollRenderer extends GeoEntityRenderer<MossbackTroll> {
        TrollRenderer(EntityRendererProvider.Context context) {
            super(context, new DefaultedEntityGeoModel<>(id("mossback_troll"), true));
            this.shadowRadius = 1.0f;
        }
    }

    /** Player model and skin by day, GeckoLib wolf-beast at night. */
    static class WerewolfRenderer extends EntityRenderer<Werewolf> {
        private final SkinnedHumanoidRenderer<Werewolf> human;
        private final GeoEntityRenderer<Werewolf> beast;

        WerewolfRenderer(EntityRendererProvider.Context context) {
            super(context);
            this.human = new SkinnedHumanoidRenderer<>(context);
            this.beast = new GeoEntityRenderer<>(context, new DefaultedEntityGeoModel<>(id("werewolf_beast"), true));
            this.shadowRadius = 0.6f;
        }

        @Override
        public void render(Werewolf entity, float yaw, float partialTicks, PoseStack pose, MultiBufferSource buffers, int light) {
            if (entity.isBeast()) beast.render(entity, yaw, partialTicks, pose, buffers, light);
            else human.render(entity, yaw, partialTicks, pose, buffers, light);
        }

        @Override
        public ResourceLocation getTextureLocation(Werewolf entity) {
            return entity.isBeast() ? beast.getTextureLocation(entity) : human.getTextureLocation(entity);
        }
    }
}
