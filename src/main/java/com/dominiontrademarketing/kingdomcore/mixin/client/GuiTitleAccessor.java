package com.dominiontrademarketing.kingdomcore.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.client.gui.Gui;
import net.minecraft.network.chat.Component;

/** Reads the title the server sent, so {@code client.TitleBanner} can draw it small instead of vanilla's huge one. */
@Mixin(Gui.class)
public interface GuiTitleAccessor {
    @Accessor("title")
    Component kingdom_core$title();

    @Accessor("subtitle")
    Component kingdom_core$subtitle();

    @Accessor("titleTime")
    int kingdom_core$titleTime();

    @Accessor("titleFadeInTime")
    int kingdom_core$fadeIn();

    @Accessor("titleStayTime")
    int kingdom_core$stay();

    @Accessor("titleFadeOutTime")
    int kingdom_core$fadeOut();
}
