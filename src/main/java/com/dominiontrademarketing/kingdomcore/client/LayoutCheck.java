package com.dominiontrademarketing.kingdomcore.client;

/** Client only: a Kingdom Core screen reports where its panel is, so the CI layout check can see it fits the window. */
public interface LayoutCheck {
    /** {left, top, width, height} of the screen's panel, in GUI pixels. */
    int[] layoutPanel();
}
