/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.widgets;

import meteordevelopment.meteorclient.gui.renderer.GuiRenderer;
import net.minecraft.entity.Entity;

import static meteordevelopment.meteorclient.utils.Utils.getWindowHeight;

/** Fixed-size cell that renders a real entity model as an icon (see EntityIconRenderer). */
public class WEntityIcon extends WWidget {
    private final Entity entity;

    public WEntityIcon(Entity entity) {
        this.entity = entity;
    }

    @Override
    protected void onCalculateSize() {
        double s = theme.scale(32);
        width = s;
        height = s;
    }

    @Override
    protected void onRender(GuiRenderer renderer, double mouseX, double mouseY, double delta) {
        if (entity == null) return;
        // Rows outside the window are clipped by the window scissor; skip their (expensive)
        // entity renders. A small margin keeps partially visible rows complete.
        if (y + height < -32 || y > getWindowHeight() + 32) return;

        renderer.post(() -> renderer.entity(entity, x, y, width, height));
    }
}
