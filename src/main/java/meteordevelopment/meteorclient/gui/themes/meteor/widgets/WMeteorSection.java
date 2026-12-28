/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.themes.meteor.widgets;

import meteordevelopment.meteorclient.gui.renderer.GuiRenderer;
import meteordevelopment.meteorclient.gui.themes.meteor.MeteorWidget;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.WHorizontalSeparator;
import meteordevelopment.meteorclient.gui.widgets.containers.WSection;

public class WMeteorSection extends WSection {
    public WMeteorSection(String title, boolean expanded, WWidget headerWidget) {
        super(title, expanded, headerWidget);
    }

    @Override
    protected WHeader createHeader() {
        return new WMeteorHeader(title);
    }

    protected class WMeteorHeader extends WHeader implements MeteorWidget {
        public WMeteorHeader(String title) {
            super(title);
        }

        @Override
        public void init() {
            WHorizontalSeparator separator = add(theme.horizontalSeparator(title)).expandX().widget();

            if (headerWidget != null) {
                // Only sections that already have a header widget reserve layout space for the
                // triangle (same total width as before).
                add(headerWidget).padRight(theme.textHeight() + spacing());
            }
            else if (separator instanceof WMeteorHorizontalSeparator meteorSeparator) {
                // Keep the title centered across the full row, but end the separator line before
                // the overlaid triangle so the triangle does not sit on top of the line.
                meteorSeparator.rightGap = theme.textHeight() + spacing();
            }
        }

        @Override
        public boolean render(GuiRenderer renderer, double mouseX, double mouseY, double delta) {
            if (super.render(renderer, mouseX, mouseY, delta)) return true;

            double s = theme.textHeight();
            double tx = x + width - s;
            double ty = y + (height - s) / 2.0;
            renderer.rotatedQuad(tx, ty, s, s, (1 - animProgress) * -90, GuiRenderer.TRIANGLE, theme().textColor.get());
            return false;
        }
    }
}
