/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.themes.meteor.widgets.input;

import meteordevelopment.meteorclient.gui.renderer.GuiRenderer;
import meteordevelopment.meteorclient.gui.themes.meteor.MeteorGuiTheme;
import meteordevelopment.meteorclient.gui.utils.CharFilter;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.util.math.MathHelper;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * A text box rendered with Minecraft's own font, matching {@code WVanillaLabel}. Used by the
 * block/entity selector search boxes so translated names and search queries (including CJK) are
 * visible instead of falling back to Meteor's limited custom font.
 */
public class WVanillaTextBox extends WMeteorTextBox {
    private static final double FONT_SCALE = 2.0;

    private boolean cursorVisible;
    private double cursorTimer;
    private double animProgress;

    public WVanillaTextBox(String text, String placeholder, CharFilter filter) {
        super(text, placeholder, filter, null);
    }

    @Override
    protected void calculateTextWidths() {
        textWidths.clear();
        for (int i = 0; i <= text.length(); i++) {
            textWidths.add(theme.scale(mc.textRenderer.getWidth(text.substring(0, i)) * FONT_SCALE));
        }
    }

    private double textHeight() {
        return theme.scale(mc.textRenderer.fontHeight * FONT_SCALE);
    }

    @Override
    protected void onCalculateSize() {
        double pad = pad();
        double s = textHeight();
        width = pad + s + pad;
        height = pad + s + pad;

        calculateTextWidths();
    }

    @Override
    protected void onCursorChanged() {
        cursorVisible = true;
        cursorTimer = 0;
    }

    @Override
    protected void onRender(GuiRenderer renderer, double mouseX, double mouseY, double delta) {
        if (cursorTimer >= 1) {
            cursorVisible = !cursorVisible;
            cursorTimer = 0;
        }
        else {
            cursorTimer += delta * 1.75;
        }

        renderBackground(renderer, this, false, false);

        MeteorGuiTheme theme = theme();
        double pad = pad();
        double overflowWidth = getOverflowWidthForRender();
        double textH = textHeight();

        renderer.scissorStart(x + pad, y + pad, width - pad * 2, height - pad * 2);

        // Text content
        if (!text.isEmpty()) {
            renderer.vanillaText(text, x + pad - overflowWidth, y + pad, theme.textColor.get());
        }
        else if (placeholder != null) {
            // The default placeholder color is nearly transparent (alpha 20), which the custom
            // Meteor font rendered brighter than Minecraft's font does. Keep the configured RGB
            // but enforce a readable minimum alpha so placeholders remain visible.
            Color placeholderColor = theme.placeholderColor.get();
            int placeholderAlpha = Math.max(placeholderColor.a, 150);
            renderer.vanillaText(placeholder, x + pad - overflowWidth, y + pad,
                new Color(placeholderColor.r, placeholderColor.g, placeholderColor.b, placeholderAlpha));
        }

        // Text highlighting
        if (focused && (cursor != selectionStart || cursor != selectionEnd)) {
            double selStart = x + pad + getTextWidth(selectionStart) - overflowWidth;
            double selEnd = x + pad + getTextWidth(selectionEnd) - overflowWidth;

            renderer.quad(selStart, y + pad, selEnd - selStart, textH, theme.textHighlightColor.get());
        }

        // Cursor
        animProgress += delta * 10 * (focused && cursorVisible ? 1 : -1);
        animProgress = MathHelper.clamp(animProgress, 0, 1);

        if ((focused && cursorVisible) || animProgress > 0) {
            renderer.setAlpha(animProgress);
            renderer.quad(x + pad + getTextWidth(cursor) - overflowWidth, y + pad, theme.scale(1), textH, theme.textColor.get());
            renderer.setAlpha(1);
        }

        renderer.scissorEnd();
    }
}
