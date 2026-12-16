package com.dominiontrademarketing.kingdomcore.registry;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.companion.CompanionEntity;
import com.dominiontrademarketing.kingdomcore.npc.NpcEntity;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModEntities {
    private static final DeferredRegister<EntityType<?>> ENTITY_TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, KingdomCore.MODID);

    /** One entity type for every companion. Which companion it is comes from the data file. */
    public static final DeferredHolder<EntityType<?>, EntityType<CompanionEntity>> COMPANION = ENTITY_TYPES.register("companion",
            () -> EntityType.Builder.of(CompanionEntity::new, MobCategory.MISC)
                    .sized(0.6f, 1.8f)
                    .clientTrackingRange(10)
                    .build("companion"));

    /** Town NPCs (Tavern Keeper, Class Master, ...). */
    public static final DeferredHolder<EntityType<?>, EntityType<NpcEntity>> NPC = ENTITY_TYPES.register("npc",
            () -> EntityType.Builder.of(NpcEntity::new, MobCategory.MISC)
                    .sized(0.6f, 1.8f)
                    .clientTrackingRange(10)
                    .build("npc"));

    /** Kingdom Statues woken as guardians during raids. */
    public static final DeferredHolder<EntityType<?>, EntityType<com.dominiontrademarketing.kingdomcore.kingdom.KingdomGuardian>> GUARDIAN = ENTITY_TYPES.register("guardian",
            () -> EntityType.Builder.<com.dominiontrademarketing.kingdomcore.kingdom.KingdomGuardian>of(com.dominiontrademarketing.kingdomcore.kingdom.KingdomGuardian::new, MobCategory.MISC)
                    .sized(1.4f, 2.7f)
                    .clientTrackingRange(10)
                    .build("guardian"));

    private ModEntities() {}

    public static void register(IEventBus modBus) {
        ENTITY_TYPES.register(modBus);
        modBus.addListener(ModEntities::onAttributes);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(COMPANION.get(), CompanionEntity.createAttributes().build());
        event.put(NPC.get(), NpcEntity.createAttributes().build());
        event.put(GUARDIAN.get(), net.minecraft.world.entity.animal.IronGolem.createAttributes().build());
    }
}
