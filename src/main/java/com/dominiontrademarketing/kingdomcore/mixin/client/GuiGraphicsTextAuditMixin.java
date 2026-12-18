package com.dominiontrademarketing.kingdomcore.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.dominiontrademarketing.kingdomcore.client.Readability;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.StringDecomposer;

/** CI readability check (client/Readability): notes every string a screen draws while the check runs. Does nothing otherwise. */
@Mixin(GuiGraphics.class)
public abstract class GuiGraphicsTextAuditMixin {
    @Inject(method = "drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)I", at = @At("HEAD"))
    private void kingdom_core$auditString(Font font, String text, int x, int y, int color, boolean shadow, CallbackInfoReturnable<Integer> cir) {
        if (!Readability.active() || text == null) return;
        Readability.Sink sink = new Readability.Sink();
        StringDecomposer.iterateFormatted(text, Style.EMPTY, sink);
        Readability.record((GuiGraphics) (Object) this, font, sink.text(), font.width(text), x, y, sink.color(color), shadow);
    }

    @Inject(method = "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)I", at = @At("HEAD"))
    private void kingdom_core$auditSequence(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow, CallbackInfoReturnable<Integer> cir) {
        if (!Readability.active() || text == null) return;
        Readability.Sink sink = new Readability.Sink();
        text.accept(sink);
        Readability.record((GuiGraphics) (Object) this, font, sink.text(), font.width(text), x, y, sink.color(color), shadow);
    }
}
