/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.widgets;

import meteordevelopment.meteorclient.gui.renderer.GuiRenderer;
import meteordevelopment.meteorclient.gui.widgets.containers.WHorizontalList;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.KeyChord;

import java.util.ArrayList;

/**
 * Bind editor for a module: shows every key chord (for example M+C, Left Alt+C,
 * Left Control+Left Shift+1, Right Control+End) as a removable button and an "Add" button that
 * captures a new chord. Each binding gets its own row so long chords and left/right modifier names
 * stay readable. "Bind: " label, Add and reset buttons are included so this widget replaces the
 * whole bind section in ModuleScreen.
 */
public class WMultiKeybind extends WVerticalList {
    private final Module module;
    private boolean listening;

    public WMultiKeybind(Module module) {
        this.module = module;
    }

    @Override
    public void init() {
        WHorizontalList header = add(theme.horizontalList()).expandX().widget();
        header.add(theme.label("Bind: "));

        if (module.keybinds.isEmpty()) {
            header.add(theme.label("None"));
        }

        WButton add = header.add(theme.button(listening ? "Hold keys..." : "Add")).widget();
        add.tooltip = "Add a key combination: click Add, then hold all keys together (e.g. letter M+C, Left Alt+C, Left Control+Left Shift+1, Right Control+Page Up) and release any of them to finish. Esc cancels. Mouse middle/side buttons are allowed.";
        add.action = () -> {
            if (listening) {
                cancelListening();
                refresh();
            } else {
                Modules.get().setModuleToBind(module);
                listening = true;
                refresh();
            }
        };

        WButton reset = header.add(theme.button(GuiRenderer.RESET)).widget();
        reset.tooltip = "Remove all binds.";
        reset.action = () -> {
            cancelListening();
            module.keybinds.clear();
            refresh();
        };

        for (KeyChord bind : new ArrayList<>(module.keybinds)) {
            WHorizontalList row = add(theme.horizontalList()).widget();
            WButton button = row.add(theme.button(bind.toString())).widget();
            button.tooltip = "Click to remove this bind.";
            button.action = () -> {
                cancelListening();
                module.keybinds.remove(bind);
                refresh();
            };
        }
    }

    /** Called when the captured bind changes or capture is cancelled (Esc). */
    public void reset() {
        listening = false;
        refresh();
    }

    private void cancelListening() {
        if (listening || Modules.get().isBinding()) {
            Modules.get().setModuleToBind(null);
            listening = false;
        }
    }

    private void refresh() {
        clear();
        init();
    }
}
