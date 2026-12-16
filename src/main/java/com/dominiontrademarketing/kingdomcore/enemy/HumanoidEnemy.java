package com.dominiontrademarketing.kingdomcore.enemy;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.util.Skinned;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** A world enemy drawn with the player model and a painted skin (textures/entity/enemy/&lt;id&gt;.png). */
public abstract class HumanoidEnemy extends Monster implements Skinned {
    private String skin;

    protected HumanoidEnemy(EntityType<? extends Monster> type, Level level) {
        super(type, level);
    }

    @Override
    public String skin() {
        if (skin == null) {
            skin = KingdomCore.MODID + ":textures/entity/enemy/" + BuiltInRegistries.ENTITY_TYPE.getKey(getType()).getPath() + ".png";
        }
        return skin;
    }

    /** Puts an item in a hand that never drops. */
    protected void hold(EquipmentSlot slot, ItemStack stack) {
        setItemSlot(slot, stack);
        setDropChance(slot, 0.0f);
    }
}
