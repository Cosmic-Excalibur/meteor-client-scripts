/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.screens;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.WindowScreen;
import meteordevelopment.meteorclient.gui.widgets.containers.WHorizontalList;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.systems.scripts.ScriptDefinition;

import static meteordevelopment.meteorclient.utils.Utils.getWindowWidth;

/**
 * Optional detailed description page for a script module. The settings screen only shows a short
 * summary and the metadata; this page is opened from the "Detailed Description" button below the
 * metadata so the long text is read only on request. The text is plain text (no Markdown).
 */
public final class ScriptDetailsScreen extends WindowScreen {
    private final ScriptDefinition definition;

    public ScriptDetailsScreen(GuiTheme theme, ScriptDefinition definition) {
        super(theme, definition.displayTitle() + " - Description");
        this.definition = definition;
    }

    @Override
    public void initWidgets() {
        // Metadata on separate lines (same style as the module settings page).
        add(theme.label("File: " + definition.fileName));
        add(theme.label("Script ID: script:" + definition.id));
        if (!definition.author().isEmpty()) add(theme.label("Author: " + definition.author()));
        if (!definition.version().isEmpty()) add(theme.label("Version: " + definition.version()));

        add(theme.horizontalSeparator("Description")).expandX();

        String details = definition.details();
        if (details.isEmpty()) details = definition.displayDescription();
        double maxWidth = Math.max(200, getWindowWidth() / 2.0);
        String[] paragraphs = details.split("\\n", -1);
        for (String paragraph : paragraphs) {
            if (paragraph.isBlank()) {
                // Blank line between paragraphs/sections: a spacer row.
                add(theme.label(" ", maxWidth));
            } else {
                add(theme.label(paragraph, maxWidth));
            }
        }

        add(theme.horizontalSeparator()).expandX();

        WHorizontalList bottom = add(theme.horizontalList()).expandX().widget();
        WButton back = bottom.add(theme.button("Back")).expandX().widget();
        back.action = this::close;
    }
}
