/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.widgets;

import meteordevelopment.meteorclient.gui.renderer.GuiRenderer;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * A label rendered with Minecraft's own font instead of the configurable Meteor GUI font.
 *
 * <p>Meteor's bundled custom font only covers a limited character set, so translated names that
 * use CJK or other scripts can appear blank. Minecraft's font supports all languages included in
 * the game assets, which makes this label suitable for block/entity names in selector lists.</p>
 */
public class WVanillaLabel extends WLabel {
    private static final double FONT_SCALE = 2.0;

    public WVanillaLabel(String text) {
        super(text, false);
    }

    @Override
    protected void onCalculateSize() {
        width = theme.scale(mc.textRenderer.getWidth(text) * FONT_SCALE);
        height = theme.scale(mc.textRenderer.fontHeight * FONT_SCALE);
    }

    @Override
    protected void onRender(GuiRenderer renderer, double mouseX, double mouseY, double delta) {
        if (!text.isEmpty()) {
            renderer.vanillaText(text, x, y, color != null ? color : theme.textColor());
        }
    }
}
