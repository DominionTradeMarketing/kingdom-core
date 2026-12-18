package com.dominiontrademarketing.kingdomcore.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * Client only: a button in the shared look (docs/ui-design-system.md) instead of vanilla's stone button, whose grey
 * face and greyed-out text read badly on our dark panels. Use {@code UiButton.builder(...)} where vanilla code would
 * use {@code Button.builder(...)}; {@code .primary()} makes it the screen's one gold main action.
 */
public class UiButton extends Button {
    private boolean primary;
    private Boolean tab;

    protected UiButton(Button.Builder builder) {
        super(builder);
    }

    public static Builder builder(Component message, OnPress onPress) {
        return new Builder(message, onPress);
    }

    /** Makes this the screen's main (gold) action. */
    public UiButton primary() {
        primary = true;
        return this;
    }

    /** Draws this button as a tab; {@code selected} marks the open one. */
    public UiButton tab(boolean selected) {
        tab = selected;
        return this;
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (tab != null) {
            HudStyle.tab(g, Minecraft.getInstance().font, getMessage().getString(), getX(), getY(), getWidth(), getHeight(), tab, isHoveredOrFocused());
            return;
        }
        HudStyle.button(g, Minecraft.getInstance().font, getMessage().getString(), getX(), getY(), getWidth(), getHeight(), primary,
                isHoveredOrFocused() && active, active);
    }

    /** Builds {@link UiButton}s. */
    public static final class Builder extends Button.Builder {
        Builder(Component message, OnPress onPress) {
            super(message, onPress);
        }

        @Override
        public Button build() {
            return build(UiButton::new);
        }
    }
}
