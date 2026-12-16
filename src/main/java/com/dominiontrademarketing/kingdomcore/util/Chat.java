package com.dominiontrademarketing.kingdomcore.util;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

/** Small helpers for chat messages with clickable buttons. */
public final class Chat {
    private Chat() {}

    /** A clickable [LABEL] that runs {@code command} when clicked. */
    public static MutableComponent button(String label, String command, String hover, ChatFormatting color) {
        return Component.literal("[" + label + "]").withStyle(style -> style
                .withColor(color)
                .withBold(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(hover))));
    }

    public static MutableComponent npc(String name, String line) {
        return Component.literal(name + ": ").withStyle(ChatFormatting.GOLD)
                .append(Component.literal(line).withStyle(ChatFormatting.WHITE));
    }

    public static MutableComponent info(String text) {
        return Component.literal(text).withStyle(ChatFormatting.GRAY);
    }

    public static MutableComponent error(String text) {
        return Component.literal(text).withStyle(ChatFormatting.RED);
    }
}
