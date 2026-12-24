/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.tabs.builtin;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.screens.ScriptsScreen;
import meteordevelopment.meteorclient.gui.tabs.Tab;
import meteordevelopment.meteorclient.gui.tabs.TabScreen;
import net.minecraft.client.gui.screen.Screen;

public class ScriptsTab extends Tab {
    public ScriptsTab() {
        super("Scripts");
    }

    @Override
    public TabScreen createScreen(GuiTheme theme) {
        return new ScriptsScreen(theme);
    }

    @Override
    public boolean isScreen(Screen screen) {
        return screen instanceof ScriptsScreen;
    }
}
