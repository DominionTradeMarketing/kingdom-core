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

    /** Animal companions (Wolfhound, War Boar, Spirit Wolf): one type, the model and coat come from the data file. */
    public static final DeferredHolder<EntityType<?>, EntityType<com.dominiontrademarketing.kingdomcore.companion.AnimalCompanionEntity>> ANIMAL_COMPANION = ENTITY_TYPES.register("animal_companion",
            () -> EntityType.Builder.<com.dominiontrademarketing.kingdomcore.companion.AnimalCompanionEntity>of(com.dominiontrademarketing.kingdomcore.companion.AnimalCompanionEntity::new, MobCategory.MISC)
                    .sized(0.9f, 1.0f)
                    .clientTrackingRange(10)
                    .build("animal_companion"));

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

    /** Raid captains: one GeckoLib model per kingdom theme. */
    public static final DeferredHolder<EntityType<?>, EntityType<com.dominiontrademarketing.kingdomcore.kingdom.RaidCaptain>> RAID_CAPTAIN = ENTITY_TYPES.register("raid_captain",
            () -> EntityType.Builder.<com.dominiontrademarketing.kingdomcore.kingdom.RaidCaptain>of(com.dominiontrademarketing.kingdomcore.kingdom.RaidCaptain::new, MobCategory.MONSTER)
                    .sized(1.0f, 2.6f)
                    .clientTrackingRange(10)
                    .build("raid_captain"));

    /** Raid foot soldiers, dressed per kingdom theme. */
    public static final DeferredHolder<EntityType<?>, EntityType<com.dominiontrademarketing.kingdomcore.kingdom.RaidTrooper>> RAID_TROOPER = ENTITY_TYPES.register("raid_trooper",
            () -> EntityType.Builder.<com.dominiontrademarketing.kingdomcore.kingdom.RaidTrooper>of(com.dominiontrademarketing.kingdomcore.kingdom.RaidTrooper::new, MobCategory.MONSTER)
                    .sized(0.6f, 1.95f)
                    .clientTrackingRange(8)
                    .build("raid_trooper"));

    /** Beast Roost beasts that fly out in raids: one GeckoLib model per kingdom theme. */
    public static final DeferredHolder<EntityType<?>, EntityType<com.dominiontrademarketing.kingdomcore.kingdom.RoostBeast>> ROOST_BEAST = ENTITY_TYPES.register("roost_beast",
            () -> EntityType.Builder.<com.dominiontrademarketing.kingdomcore.kingdom.RoostBeast>of(com.dominiontrademarketing.kingdomcore.kingdom.RoostBeast::new, MobCategory.MISC)
                    .sized(1.2f, 1.4f)
                    .clientTrackingRange(10)
                    .build("roost_beast"));

    /** Straw training dummies in the town's Training Yard. */
    public static final DeferredHolder<EntityType<?>, EntityType<com.dominiontrademarketing.kingdomcore.town.TrainingDummy>> TRAINING_DUMMY = ENTITY_TYPES.register("training_dummy",
            () -> EntityType.Builder.<com.dominiontrademarketing.kingdomcore.town.TrainingDummy>of(com.dominiontrademarketing.kingdomcore.town.TrainingDummy::new, MobCategory.MISC)
                    .sized(0.6f, 1.95f)
                    .clientTrackingRange(10)
                    .build("training_dummy"));

    private ModEntities() {}

    public static void register(IEventBus modBus) {
        ENTITY_TYPES.register(modBus);
        modBus.addListener(ModEntities::onAttributes);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(COMPANION.get(), CompanionEntity.createAttributes().build());
        event.put(ANIMAL_COMPANION.get(), CompanionEntity.createAttributes().add(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED, 0.36).build());
        event.put(NPC.get(), NpcEntity.createAttributes().build());
        event.put(GUARDIAN.get(), net.minecraft.world.entity.animal.IronGolem.createAttributes().build());
        event.put(RAID_CAPTAIN.get(), com.dominiontrademarketing.kingdomcore.kingdom.RaidCaptain.createAttributes().build());
        event.put(ROOST_BEAST.get(), com.dominiontrademarketing.kingdomcore.kingdom.RoostBeast.createAttributes().build());
        event.put(RAID_TROOPER.get(), com.dominiontrademarketing.kingdomcore.kingdom.RaidTrooper.createAttributes().build());
        event.put(TRAINING_DUMMY.get(), com.dominiontrademarketing.kingdomcore.town.TrainingDummy.createAttributes().build());
    }
}
