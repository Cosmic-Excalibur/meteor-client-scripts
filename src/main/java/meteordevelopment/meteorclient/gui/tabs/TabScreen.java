/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.tabs;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.WidgetScreen;
import meteordevelopment.meteorclient.gui.utils.Cell;
import meteordevelopment.meteorclient.gui.widgets.WWidget;

public abstract class TabScreen extends WidgetScreen {
    public final Tab tab;

    public TabScreen(GuiTheme theme, Tab tab) {
        super(theme, tab.name);

        this.tab = tab;
    }

    public <T extends WWidget> Cell<T> addDirect(T widget) {
        return super.add(widget);
    }

    /**
     * The tab bar (Modules / Scripts / Config / ...) is added to the root screen once by
     * {@link Tab#openScreen(GuiTheme)}. A normal reload clears every root widget and only calls
     * {@code initWidgets()}, which would permanently drop the tab bar until the screen is closed
     * and reopened. Re-add it before rebuilding the page so Refresh / Select All / Enable / etc.
     * keep the tab bar visible.
     */
    @Override
    public void reload() {
        clear();
        addDirect(theme.topBar()).top().centerX();
        initWidgets();
    }
}
