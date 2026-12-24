/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.Settings;
import baritone.api.command.IBaritoneChatControl;
import baritone.api.event.events.ChatEvent;
import baritone.api.event.listener.AbstractGameEventListener;
import baritone.api.process.IBaritoneProcess;
import meteordevelopment.meteorclient.MeteorClient;

import java.util.Locale;
import java.util.Optional;

/**
 * Makes every script obey Baritone's user-facing control commands.
 *
 * <ul>
 *   <li>{@code #stop} / {@code #cancel} (aliases {@code #c}): all running scripts are stopped
 *       (their modules are deactivated cleanly, movement and block breaking are cancelled).</li>
 *   <li>{@code #pause} (aliases {@code #p}, {@code #paws}): all running scripts are paused; they
 *       stop issuing client operations and their Baritone paths pause with Baritone. The script
 *       timeouts do not advance while paused.</li>
 *   <li>{@code #resume} (aliases {@code #r}, {@code #unpause}, {@code #unpaws}): scripts resume.</li>
 * </ul>
 *
 * <p>Pause state is also polled from Baritone's pathing control manager every tick, so pausing or
 * resuming Baritone through any other route (for example an AutoEat/AutoGap "pause baritone"
 * setting, a macro, or chat-control commands without the {@code #} prefix) affects all scripts
 * too. The chat listener catches {@code #stop}/{@code #cancel}, which Baritone does not represent
 * as a persistent state.</p>
 */
public final class ScriptBaritoneControl {
    private static final String PAUSE_PROCESS_NAME = "Pause/Resume Commands";
    private static boolean registered;

    private ScriptBaritoneControl() {}

    public static synchronized void init() {
        if (registered) return;
        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (baritone == null) return;
            baritone.getGameEventHandler().registerEventListener(new AbstractGameEventListener() {
                @Override
                public void onSendChatMessage(ChatEvent event) {
                    handleChat(event.getMessage());
                }
            });
            registered = true;
        } catch (Throwable t) {
            MeteorClient.LOG.warn("Could not register Baritone chat-control listener; scripts will not react to #stop/#cancel/#pause", t);
        }
    }

    /** True when Baritone's built-in pause process currently has control. */
    public static boolean isBaritonePaused() {
        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (baritone == null) return false;
            Optional<IBaritoneProcess> process = baritone.getPathingControlManager().mostRecentInControl();
            return process.isPresent() && PAUSE_PROCESS_NAME.equals(process.get().displayName());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void handleChat(String raw) {
        String command = parseCommand(raw);
        if (command == null || command.isEmpty()) return;
        String first = command.trim().split("\\s+", 2)[0].toLowerCase(Locale.ROOT);

        // Pause/resume are polled from Baritone's pathing control manager every tick (which also
        // catches AutoEat/AutoGap/chat-control pauses). Only #stop/#cancel need a chat listener
        // because Baritone does not keep a persistent "stopped" state afterwards.
        switch (first) {
            case "stop", "cancel", "c" -> runOnClient(() -> ScriptManager.get().stopAllForBaritone(first));
            default -> {
            }
        }
    }

    /**
     * Returns the command body when the message is a Baritone command, or {@code null} when it is
     * ordinary chat. Mirrors Baritone's own prefix rules and additionally accepts a literal '#'
     * (the user-facing examples) even if the configured prefix was changed.
     */
    private static String parseCommand(String raw) {
        if (raw == null) return null;
        String message = raw.trim();
        if (message.isEmpty()) return null;

        Settings settings = BaritoneAPI.getSettings();
        String prefix = settings.prefix.value;
        String forcePrefix = IBaritoneChatControl.FORCE_COMMAND_PREFIX;

        if (forcePrefix != null && !forcePrefix.isEmpty() && message.startsWith(forcePrefix)) {
            return message.substring(forcePrefix.length());
        }
        if (settings.prefixControl.value && prefix != null && !prefix.isEmpty() && message.startsWith(prefix)) {
            return message.substring(prefix.length());
        }
        // Explicitly support the documented #stop/#cancel/#pause/#resume even if prefixControl was
        // turned off or the prefix changed.
        if (message.startsWith("#")) return message.substring(1);

        if (settings.chatControl.value || settings.chatControlAnyway.value) return message;
        return null;
    }

    private static void runOnClient(Runnable task) {
        if (MeteorClient.mc.isOnThread()) {
            try {
                task.run();
            } catch (Throwable t) {
                MeteorClient.LOG.warn("Baritone script control failed", t);
            }
        } else {
            MeteorClient.mc.execute(() -> {
                try {
                    task.run();
                } catch (Throwable t) {
                    MeteorClient.LOG.warn("Baritone script control failed", t);
                }
            });
        }
    }
}
