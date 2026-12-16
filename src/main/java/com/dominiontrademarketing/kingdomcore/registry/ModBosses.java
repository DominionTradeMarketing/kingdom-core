package com.dominiontrademarketing.kingdomcore.registry;

import java.util.List;
import java.util.function.Supplier;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.boss.CountessMirror;
import com.dominiontrademarketing.kingdomcore.boss.CrimsonCountess;
import com.dominiontrademarketing.kingdomcore.boss.Grimtooth;
import com.dominiontrademarketing.kingdomcore.boss.MotherGloam;
import com.dominiontrademarketing.kingdomcore.boss.PaleAlpha;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Rare roaming bosses (see {@link com.dominiontrademarketing.kingdomcore.boss.RareBosses}). */
public final class ModBosses {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, KingdomCore.MODID);

    public static final DeferredHolder<EntityType<?>, EntityType<Grimtooth>> GRIMTOOTH =
            TYPES.register("grimtooth", () -> EntityType.Builder.of(Grimtooth::new, MobCategory.MONSTER)
                    .sized(2.2f, 3.6f).clientTrackingRange(10).build("grimtooth"));
    public static final DeferredHolder<EntityType<?>, EntityType<MotherGloam>> MOTHER_GLOAM =
            TYPES.register("mother_gloam", () -> EntityType.Builder.of(MotherGloam::new, MobCategory.MONSTER)
                    .sized(0.52f, 0.52f).eyeHeight(0.325f).clientTrackingRange(10).build("mother_gloam"));
    public static final DeferredHolder<EntityType<?>, EntityType<CrimsonCountess>> CRIMSON_COUNTESS =
            TYPES.register("crimson_countess", () -> EntityType.Builder.of(CrimsonCountess::new, MobCategory.MONSTER)
                    .sized(0.6f, 1.95f).clientTrackingRange(10).build("crimson_countess"));
    public static final DeferredHolder<EntityType<?>, EntityType<CountessMirror>> COUNTESS_MIRROR =
            TYPES.register("countess_mirror", () -> EntityType.Builder.of(CountessMirror::new, MobCategory.MONSTER)
                    .sized(0.6f, 1.95f).clientTrackingRange(10).noSave().build("countess_mirror"));
    public static final DeferredHolder<EntityType<?>, EntityType<PaleAlpha>> PALE_ALPHA =
            TYPES.register("pale_alpha", () -> EntityType.Builder.of(PaleAlpha::new, MobCategory.MONSTER)
                    .sized(1.1f, 3.1f).eyeHeight(2.7f).clientTrackingRange(10).build("pale_alpha"));

    /** The bosses themselves (not the countess's mirrors), for spawn eggs and the boot check. */
    public static List<Supplier<? extends EntityType<? extends Mob>>> all() {
        return List.of(GRIMTOOTH, MOTHER_GLOAM, CRIMSON_COUNTESS, PALE_ALPHA);
    }

    private ModBosses() {}

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
        modBus.addListener(ModBosses::onAttributes);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(GRIMTOOTH.get(), Grimtooth.createAttributes().build());
        event.put(MOTHER_GLOAM.get(), Monster.createMonsterAttributes().add(Attributes.ARMOR, 4.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.8).build());
        event.put(CRIMSON_COUNTESS.get(), CrimsonCountess.createAttributes().build());
        event.put(COUNTESS_MIRROR.get(), CountessMirror.createAttributes().build());
        event.put(PALE_ALPHA.get(), PaleAlpha.createAttributes().build());
    }
}
