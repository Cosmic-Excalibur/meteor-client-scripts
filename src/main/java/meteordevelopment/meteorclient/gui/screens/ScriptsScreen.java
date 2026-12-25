/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.screens;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.tabs.TabScreen;
import meteordevelopment.meteorclient.gui.tabs.Tabs;
import meteordevelopment.meteorclient.gui.tabs.builtin.ScriptsTab;
import meteordevelopment.meteorclient.gui.widgets.WLabel;
import meteordevelopment.meteorclient.gui.widgets.containers.WContainer;
import meteordevelopment.meteorclient.gui.widgets.containers.WHorizontalList;
import meteordevelopment.meteorclient.gui.widgets.containers.WSection;
import meteordevelopment.meteorclient.gui.widgets.containers.WWindow;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.gui.widgets.pressable.WCheckbox;
import meteordevelopment.meteorclient.systems.scripts.ScriptDefinition;
import meteordevelopment.meteorclient.systems.scripts.ScriptManager;
import meteordevelopment.meteorclient.utils.render.color.Color;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Litematica-inspired script picker: lists {@code .mcs} files in the scripts folder, lets the user
 * select and import some of them, and manages imported scripts (enable / disable / remove).
 *
 * <p>All user-controlled strings shown in labels are single-line and truncated (full text is in the
 * tooltip); Meteor's multi-line label has a pathological case for long unbroken words such as file
 * paths, which we must avoid in a file browser.
 */
public class ScriptsScreen extends TabScreen {
    private static final Color COLOR_OK = new Color(90, 220, 120);
    private static final Color COLOR_WARN = new Color(240, 200, 80);
    private static final Color COLOR_ERROR = new Color(255, 90, 90);
    private static final Color COLOR_MUTED = new Color(160, 160, 160);

    private final Set<String> selected = new LinkedHashSet<>();
    private String message;
    private boolean messageIsError;

    public ScriptsScreen(GuiTheme theme) {
        super(theme, Tabs.get().stream().filter(t -> t instanceof ScriptsTab).findFirst().orElse(Tabs.get().get(0)));
    }

    private static String truncate(String text, int max) {
        if (text == null) return "";
        if (text.length() <= max) return text;
        return text.substring(0, Math.max(0, max - 1)) + "…";
    }

    private WLabel addLine(WContainer window, String text, String fullTooltip, Color color, int maxChars) {
        WLabel label = window.add(theme.label(truncate(text, maxChars))).widget();
        label.color = color;
        label.tooltip = fullTooltip != null ? fullTooltip : (text != null && text.length() > maxChars ? text : null);
        return label;
    }

    @Override
    public void initWidgets() {
        ScriptManager manager = ScriptManager.get();

        WWindow window = add(theme.window("Scripts")).center().widget();
        window.view.scrollOnlyWhenMouseOver = true;

        // Folder + hint
        String folder = manager.getScriptsDir().getAbsolutePath();
        String shownFolder = folder.replace('\\', '/');
        int versionsIdx = shownFolder.indexOf("/versions/");
        if (versionsIdx >= 0) shownFolder = "..." + shownFolder.substring(versionsIdx);
        else if (shownFolder.length() > 42) shownFolder = "..." + shownFolder.substring(shownFolder.length() - 39);
        WLabel path = window.add(theme.label("Folder: " + shownFolder)).widget();
        path.tooltip = folder;
        path.tooltip = folder;
        path.color = theme.textSecondaryColor();

        addLine(window, "Copy .mcs files from the scripts package into this folder, then Refresh.", "Only one level is scanned; scripts are distributed separately and are not embedded in the jar. Imported scripts get a module under Modules > Scripts.", theme.textSecondaryColor(), 64);

        // Toolbar
        WHorizontalList toolbar = window.add(theme.horizontalList()).expandX().widget();

        WButton refresh = toolbar.add(theme.button("Refresh")).widget();
        refresh.tooltip = "Rescan the scripts folder and reload imported scripts (running scripts are restarted).";
        refresh.action = () -> {
            manager.refresh();
            selected.retainAll(availableNames(manager));
            setMessage("Scripts folder refreshed.", false);
            reload();
        };

        WButton selectAll = toolbar.add(theme.button("Select All")).widget();
        selectAll.tooltip = "Select every available script.";
        selectAll.action = () -> {
            for (ScriptDefinition def : manager.getAvailable()) selected.add(def.fileName);
            reload();
        };

        WButton clear = toolbar.add(theme.button("Clear")).widget();
        clear.tooltip = "Clear the selection.";
        clear.action = () -> {
            selected.clear();
            reload();
        };

        WButton importButton = toolbar.add(theme.button("Import Selected")).expandCellX().right().widget();
        importButton.tooltip = "Import and enable the selected scripts. Scripts with syntax errors are not imported.";
        importButton.action = this::importSelected;

        // Message
        if (message != null) {
            WLabel msg = addLine(window, message, message, messageIsError ? COLOR_ERROR : COLOR_OK, 64);
            msg.tooltip = message;
        }

        // Available
        List<ScriptDefinition> available = manager.getAvailable();
        WSection availableSection = window.add(theme.section("Available (" + available.size() + ")", true)).expandX().widget();
        if (available.isEmpty()) {
            addLine(availableSection, manager.getImported().isEmpty() ? "No .mcs files found in the scripts folder." : "All scripts in the folder are already imported.", null, theme.textSecondaryColor(), 60);
        } else {
            for (ScriptDefinition def : available) {
                WHorizontalList row = availableSection.add(theme.horizontalList()).expandX().widget();

                WCheckbox box = row.add(theme.checkbox(selected.contains(def.fileName))).widget();
                box.action = () -> {
                    if (box.checked) selected.add(def.fileName);
                    else selected.remove(def.fileName);
                };

                String tip = (def.isValid() ? def.displayTitle() + " - " + def.displayDescription() : "Error: " + def.error);
                WLabel name = row.add(theme.label(truncate(def.fileName, 28))).widget();
                name.tooltip = tip;
                name.color = def.isValid() ? theme.textColor() : COLOR_ERROR;

                WLabel status = row.add(theme.label(def.isValid() ? "Not imported" : "Error")).expandCellX().right().widget();
                status.color = def.isValid() ? COLOR_MUTED : COLOR_ERROR;
                if (!def.isValid()) status.tooltip = def.error;
            }
        }

        // Imported
        List<ScriptDefinition> imported = manager.getImported();
        WSection importedSection = window.add(theme.section("Imported (" + imported.size() + ")", true)).expandX().widget();
        if (imported.isEmpty()) {
            addLine(importedSection, "Nothing imported yet. Select scripts above and import them.", null, theme.textSecondaryColor(), 59);
        } else {
            for (ScriptDefinition def : imported) {
                WHorizontalList row = importedSection.add(theme.horizontalList()).expandX().widget();

                WLabel title = row.add(theme.label(truncate(def.displayTitle(), 18))).widget();
                title.tooltip = def.displayTitle() + " (" + def.fileName + ")\n" + def.displayDescription() + (def.error != null ? "\nError: " + def.error : "");
                title.color = def.error != null ? COLOR_ERROR : theme.textColor();

                WLabel status = row.add(theme.label(" " + def.statusText())).expandCellX().right().widget();
                if (def.error != null) {
                    status.color = COLOR_ERROR;
                    status.tooltip = def.error;
                } else if (def.module != null && def.module.isActiveRaw()) {
                    status.color = COLOR_OK;
                    status.tooltip = "Active: the script is running right now.";
                } else if (def.enabled) {
                    status.color = COLOR_WARN;
                    status.tooltip = "Enabled (idle): the module is in Modules > Scripts. Activate it there or start it from Settings.";
                } else {
                    status.color = COLOR_MUTED;
                    status.tooltip = "Disabled: the import and settings are kept, but the module is removed. Click Enable to restore it.";
                }

                // Settings (only when a module exists)
                if (def.module != null) {
                    WButton settings = row.add(theme.button("Settings")).widget();
                    settings.tooltip = "Open this script module's settings (same as right-clicking it in Modules).";
                    settings.action = () -> mc.setScreen(theme.moduleScreen(def.module));
                }

                // Enable / Disable
                boolean enabled = def.enabled;
                WButton toggle = row.add(theme.button(enabled ? "Disable" : "Enable")).widget();
                toggle.tooltip = enabled ? "Disable this script: deactivate and remove its module from Modules > Scripts. The file is kept." : "Enable this script: create its module in Modules > Scripts again.";
                toggle.action = () -> {
                    if (enabled) {
                        manager.disableScript(def.id);
                        setMessage("Disabled '" + def.displayTitle() + "'.", false);
                    } else {
                        boolean ok = manager.enableScript(def.id);
                        if (ok) setMessage("Enabled '" + def.displayTitle() + "'.", false);
                        else setMessage("Cannot enable '" + def.displayTitle() + "': " + (def.error == null ? "script is invalid" : def.error), true);
                    }
                    reload();
                };

                // Remove from Meteor (keeps the file)
                WButton remove = row.add(theme.button("Remove")).widget();
                remove.tooltip = "Remove this script from Meteor (does NOT delete the .mcs file). Its module is removed and its settings are forgotten.";
                remove.action = () -> {
                    manager.removeScript(def.id);
                    selected.remove(def.fileName);
                    setMessage("Removed '" + def.displayTitle() + "' from Meteor (file kept).", false);
                    reload();
                };
            }
        }

        if (!imported.isEmpty()) {
            addLine(window, "Disable removes the module; Remove keeps the file.", "Disable removes the module but keeps the script imported; Remove forgets the import but never deletes the file. Use Refresh after editing a .mcs file.", theme.textSecondaryColor(), 58);
        }
    }

    private static List<String> availableNames(ScriptManager manager) {
        List<String> names = new ArrayList<>();
        for (ScriptDefinition def : manager.getAvailable()) names.add(def.fileName);
        return names;
    }

    private void importSelected() {
        if (selected.isEmpty()) {
            setMessage("Select at least one script to import.", true);
            reload();
            return;
        }

        ScriptManager manager = ScriptManager.get();
        int imported = 0;
        List<String> errors = new ArrayList<>();

        for (String fileName : new ArrayList<>(selected)) {
            ScriptDefinition def = manager.importScript(fileName);
            if (def == null) {
                errors.add(fileName + ": invalid file name");
            } else if (def.error != null) {
                String err = def.error;
                errors.add(err.startsWith(fileName) ? err : fileName + ": " + err);
            } else if (def.imported && def.enabled) {
                imported++;
            }
        }

        selected.clear();

        if (errors.isEmpty()) {
            setMessage("Imported and enabled " + imported + " script" + (imported == 1 ? "" : "s") + ". See Modules > Scripts.", false);
        } else if (imported == 0) {
            setMessage("Import failed: " + String.join(" | ", errors), true);
        } else {
            setMessage("Imported " + imported + " script(s); " + errors.size() + " failed: " + String.join(" | ", errors), true);
        }
        reload();
    }

    private void setMessage(String message, boolean error) {
        this.message = message;
        this.messageIsError = error;
    }

    @Override
    public boolean toClipboard() {
        return false;
    }

    @Override
    public boolean fromClipboard() {
        return false;
    }
}
