/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts;

import meteordevelopment.meteorclient.MeteorClient;

/**
 * Logging helper for verbose script-related host diagnostics. Info diagnostics are only written
 * when at least one running/active script has its {@code debug} parameter enabled; errors and
 * warnings must use the normal logger directly and are always recorded.
 */
public final class ScriptLog {
    private ScriptLog() {}

    public static boolean isDebugEnabled() {
        ScriptManager manager = ScriptManager.get();
        return manager != null && manager.isDebugLoggingEnabled();
    }

    public static void info(String message) {
        if (isDebugEnabled()) MeteorClient.LOG.info(message);
    }

    public static void info(String format, Object... args) {
        if (isDebugEnabled()) MeteorClient.LOG.info(format, args);
    }
}
