package com.dominiontrademarketing.kingdomcore.registry;

import java.util.List;
import java.util.function.Supplier;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.enemy.Bloodthrall;
import com.dominiontrademarketing.kingdomcore.enemy.Duskblade;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.enemy.GreenwoodArcher;
import com.dominiontrademarketing.kingdomcore.enemy.GreenwoodWarden;
import com.dominiontrademarketing.kingdomcore.enemy.KingdomSlime;
import com.dominiontrademarketing.kingdomcore.enemy.MossbackTroll;
import com.dominiontrademarketing.kingdomcore.enemy.VampireNoble;
import com.dominiontrademarketing.kingdomcore.enemy.Werewolf;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.monster.Monster;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * World enemies (Draft roster in the enemies doc). Where they spawn: biome modifiers in
 * data/kingdom_core/neoforge/biome_modifier; how far from town: {@link EnemySpawns}.
 */
public final class ModEnemies {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, KingdomCore.MODID);

    // Forests and groves
    public static final DeferredHolder<EntityType<?>, EntityType<GreenwoodArcher>> GREENWOOD_ARCHER =
            monster("greenwood_archer", GreenwoodArcher::new, 0.6f, 1.95f);
    public static final DeferredHolder<EntityType<?>, EntityType<GreenwoodWarden>> GREENWOOD_WARDEN =
            monster("greenwood_warden", GreenwoodWarden::new, 0.6f, 1.95f);
    public static final DeferredHolder<EntityType<?>, EntityType<MossbackTroll>> MOSSBACK_TROLL =
            monster("mossback_troll", MossbackTroll::new, 1.5f, 2.4f);
    // Swamps, caves, mountains: slimes
    public static final DeferredHolder<EntityType<?>, EntityType<KingdomSlime.Bog>> BOG_SLIME =
            slime("bog_slime", KingdomSlime.Bog::new);
    public static final DeferredHolder<EntityType<?>, EntityType<KingdomSlime.Gloom>> GLOOM_SLIME =
            slime("gloom_slime", KingdomSlime.Gloom::new);
    public static final DeferredHolder<EntityType<?>, EntityType<KingdomSlime.Shale>> SHALE_SLIME =
            slime("shale_slime", KingdomSlime.Shale::new);
    // Caves and the deep
    public static final DeferredHolder<EntityType<?>, EntityType<Duskblade>> DUSKBLADE =
            monster("duskblade", Duskblade::new, 0.6f, 1.95f);
    // Night anywhere
    public static final DeferredHolder<EntityType<?>, EntityType<VampireNoble>> VAMPIRE_NOBLE =
            monster("vampire_noble", VampireNoble::new, 0.6f, 1.95f);
    public static final DeferredHolder<EntityType<?>, EntityType<Bloodthrall>> BLOODTHRALL =
            monster("bloodthrall", Bloodthrall::new, 0.6f, 1.8f);
    public static final DeferredHolder<EntityType<?>, EntityType<Werewolf>> WEREWOLF =
            monster("werewolf", Werewolf::new, 0.6f, 1.95f);

    /** Every enemy type, for spawn eggs and the boot check. */
    public static List<Supplier<? extends EntityType<? extends Mob>>> all() {
        return List.of(GREENWOOD_ARCHER, GREENWOOD_WARDEN, MOSSBACK_TROLL, BOG_SLIME, GLOOM_SLIME, SHALE_SLIME,
                DUSKBLADE, VAMPIRE_NOBLE, BLOODTHRALL, WEREWOLF);
    }

    private ModEnemies() {}

    private static <T extends Monster> DeferredHolder<EntityType<?>, EntityType<T>> monster(String id, EntityType.EntityFactory<T> factory, float w, float h) {
        return TYPES.register(id, () -> EntityType.Builder.of(factory, MobCategory.MONSTER)
                .sized(w, h)
                .clientTrackingRange(8)
                .build(id));
    }

    private static <T extends KingdomSlime> DeferredHolder<EntityType<?>, EntityType<T>> slime(String id, EntityType.EntityFactory<T> factory) {
        return TYPES.register(id, () -> EntityType.Builder.of(factory, MobCategory.MONSTER)
                .sized(0.52f, 0.52f)
                .eyeHeight(0.325f)
                .spawnDimensionsScale(4.0f)
                .clientTrackingRange(10)
                .build(id));
    }

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
        modBus.addListener(ModEnemies::onAttributes);
        modBus.addListener(EnemySpawns::onRegisterPlacements);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(GREENWOOD_ARCHER.get(), GreenwoodArcher.createAttributes().build());
        event.put(GREENWOOD_WARDEN.get(), GreenwoodWarden.createAttributes().build());
        event.put(MOSSBACK_TROLL.get(), MossbackTroll.createAttributes().build());
        event.put(BOG_SLIME.get(), Monster.createMonsterAttributes().build());
        event.put(GLOOM_SLIME.get(), Monster.createMonsterAttributes().build());
        event.put(SHALE_SLIME.get(), Monster.createMonsterAttributes().add(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR, 6.0).build());
        event.put(DUSKBLADE.get(), Duskblade.createAttributes().build());
        event.put(VAMPIRE_NOBLE.get(), VampireNoble.createAttributes().build());
        event.put(BLOODTHRALL.get(), Bloodthrall.createAttributes().build());
        event.put(WEREWOLF.get(), Werewolf.createAttributes().build());
    }
}
