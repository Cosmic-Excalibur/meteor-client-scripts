/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts;

import meteordevelopment.meteorclient.systems.scripts.lang.ScriptProgram;
import meteordevelopment.meteorclient.utils.Utils;

import java.io.File;

/**
 * A discovered {@code .mcs} file and its current import/enable state.
 */
public final class ScriptDefinition {
    public final File file;
    public final String fileName;
    public final String id;

    public ScriptProgram program;

    /** Original-file line map used for runtime error locations when the script imports libraries. */
    public ScriptImports.LineMap importLineMap;

    public String error;
    public boolean imported;
    public boolean enabled;
    public ScriptModule module;

    public ScriptDefinition(File file, String id) {
        this.file = file;
        this.fileName = file.getName();
        this.id = id;
    }

    public boolean isMissing() {
        return !file.isFile();
    }

    public boolean isValid() {
        return program != null && error == null;
    }

    public String displayTitle() {
        if (program != null) {
            Object name = program.metadata.get("name");
            if (name instanceof String s && !s.isBlank()) return s;
        }

        return Utils.nameToTitle(id);
    }

    public String displayDescription() {
        if (program != null) {
            Object desc = program.metadata.get("description");
            if (desc instanceof String s && !s.isBlank()) return s;
        }

        return "Script: " + fileName;
    }

    /**
     * Optional long, plain-text description ({@code details: "..."} in the script metadata block).
     * Shown on a separate page opened from the script module settings, so the settings screen only
     * needs a short summary. Empty when the script does not declare details.
     */
    public String details() {
        if (program != null) {
            Object details = program.metadata.get("details");
            if (details instanceof String s && !s.isBlank()) return s;
        }
        return "";
    }

    public String author() {
        if (program != null) {
            Object author = program.metadata.get("author");
            if (author instanceof String s && !s.isBlank()) return s;
        }
        return "";
    }

    public String version() {
        if (program != null) {
            Object version = program.metadata.get("version");
            if (version instanceof String s && !s.isBlank()) return s;
        }
        return "";
    }

    public String statusText() {
        if (error != null) return "Error";
        if (!imported) return "Not imported";
        if (!enabled) return "Disabled";
        if (module != null && module.isActiveRaw()) return "Running";
        return "Enabled";
    }
}
