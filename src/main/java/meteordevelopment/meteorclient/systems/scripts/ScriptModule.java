/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.screens.ScriptDetailsScreen;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.scripts.api.ScriptApi;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptProgram;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A Meteor module backed by a script file. Script modules live in the {@code Scripts} category; their
 * settings are generated from the script's {@code param} declarations.
 */
public final class ScriptModule extends Module {
    private final ScriptDefinition definition;
    private final LinkedHashMap<String, Setting<?>> paramSettings = new LinkedHashMap<>();

    private ScriptRuntime runtime;

    public ScriptModule(ScriptDefinition definition) {
        super(Categories.Scripts, "script:" + definition.id, definition.displayTitle(), definition.displayDescription());
        this.definition = definition;

        if (definition.program != null) {
            ScriptParams.buildSettings(this, definition.program, paramSettings);
        }
    }

    public ScriptDefinition definition() {
        return definition;
    }

    public String scriptId() {
        return definition.id;
    }

    public Map<String, Setting<?>> paramSettings() {
        return Collections.unmodifiableMap(paramSettings);
    }

    public ScriptRuntime runtime() {
        return runtime;
    }

    public boolean isRunning() {
        return runtime != null && !runtime.isFinished();
    }

    @Override
    public void onActivate() {
        ScriptProgram program = definition.program;
        if (program == null) {
            sendScriptError("Script is not loaded: " + (definition.error == null ? "unknown error" : definition.error));
            deactivateLater();
            return;
        }

        String paramError = ScriptParams.validateCurrent(this);
        if (paramError != null) {
            sendScriptError("Invalid parameters: " + paramError);
            deactivateLater();
            return;
        }

        runtime = new ScriptRuntime(this, program);
        runtime.start();
    }

    @Override
    public void onDeactivate() {
        ScriptRuntime r = runtime;
        runtime = null;
        if (r != null) r.stop();
    }

    private void deactivateLater() {
        meteordevelopment.meteorclient.MeteorClient.mc.execute(() -> {
            if (isActiveRaw()) toggle();
        });
    }

    private void sendScriptError(String message) {
        MutableText text = Text.empty()
            .append(Text.literal("[").formatted(Formatting.GRAY))
            .append(Text.literal(title).formatted(Formatting.LIGHT_PURPLE))
            .append(Text.literal("] ").formatted(Formatting.GRAY))
            .append(Text.literal(message).formatted(Formatting.RED));
        ChatUtils.sendMsg(text);
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        WVerticalList list = theme.verticalList();

        list.add(theme.label("File: " + definition.fileName));
        list.add(theme.label("Script ID: " + name));
        if (!definition.author().isEmpty()) list.add(theme.label("Author: " + definition.author()));
        if (!definition.version().isEmpty()) list.add(theme.label("Version: " + definition.version()));

        // The detailed description is optional reading: it lives on its own page behind this
        // button so the settings screen only shows the short summary at the top plus the metadata
        // and parameters. Plain text only (no Markdown).
        WButton details = list.add(theme.button("What does it do?")).widget();
        details.tooltip = "Open the detailed description of this script (plain text).";
        details.action = () -> meteordevelopment.meteorclient.MeteorClient.mc.setScreen(new ScriptDetailsScreen(theme, definition));

        return list;
    }

    /** The runtime's script API for this module, or null when not running. */
    public ScriptApi api() {
        return runtime == null ? null : runtime.getApi();
    }
}
