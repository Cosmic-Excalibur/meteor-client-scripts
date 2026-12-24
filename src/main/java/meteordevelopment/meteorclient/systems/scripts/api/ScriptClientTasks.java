/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Per-client-tick tasks for script host functions that need precise, low-overhead control on the
 * client thread (batch block mining, fast Air-Jump climbing).
 *
 * <p>Script threads cannot execute client work every tick without paying one {@code mc.execute}
 * round-trip per tick, which makes rapid Air-Jump cadences and per-block mining slow. A
 * {@link TickTask} is added to this queue and invoked once at the end of every client tick from
 * {@code ScriptManager.onTick}; it returns {@code true} to stay registered. The script thread only
 * waits on the task's future, so the hot loop runs entirely on the client thread.</p>
 */
public final class ScriptClientTasks {
    public interface TickTask {
        /** Called once per client tick. Return {@code true} to keep running next tick. */
        boolean tick();
    }

    private static final List<TickTask> ACTIVE = new ArrayList<>();
    private static final Queue<TickTask> ADDED = new ConcurrentLinkedQueue<>();

    private ScriptClientTasks() {}

    public static void add(TickTask task) {
        if (task != null) ADDED.add(task);
    }

    public static void tick() {
        TickTask t;
        while ((t = ADDED.poll()) != null) ACTIVE.add(t);
        if (ACTIVE.isEmpty()) return;

        Iterator<TickTask> it = ACTIVE.iterator();
        while (it.hasNext()) {
            TickTask task = it.next();
            boolean keep;
            try {
                keep = task.tick();
            } catch (Throwable ignored) {
                keep = false;
            }
            if (!keep) it.remove();
        }
    }

    /** Drops all scheduled tasks (client disconnect / script system shutdown). */
    public static void clear() {
        ADDED.clear();
        ACTIVE.clear();
    }

    public static int activeCount() {
        return ACTIVE.size() + ADDED.size();
    }
}
