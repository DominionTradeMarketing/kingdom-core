package com.dominiontrademarketing.kingdomcore.kingdom;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.level.Level;

/**
 * A kingdom Statue come to life for a raid: an iron-golem-sized defender in its Statue's theme (Stone Guardian,
 * Bone Colossus, Treant Warden, Forge Golem, Crystal Sentinel). It fights the raiders and crumbles back to stone
 * when the raid ends. Never saved to disk.
 */
public class KingdomGuardian extends IronGolem {
    private static final EntityDataAccessor<String> THEME = SynchedEntityData.defineId(KingdomGuardian.class, EntityDataSerializers.STRING);

    public KingdomGuardian(EntityType<? extends IronGolem> type, Level level) {
        super(type, level);
        setPlayerCreated(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(THEME, "stone");
    }

    public String theme() {
        return entityData.get(THEME);
    }

    public void setTheme(String theme) {
        entityData.set(THEME, theme);
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }
}
