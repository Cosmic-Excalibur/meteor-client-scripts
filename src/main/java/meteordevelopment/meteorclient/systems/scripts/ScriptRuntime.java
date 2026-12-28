/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.systems.modules.ModuleBorrow;
import meteordevelopment.meteorclient.systems.scripts.api.ScriptApi;
import meteordevelopment.meteorclient.systems.scripts.api.ScriptClientTasks;
import meteordevelopment.meteorclient.systems.scripts.api.ScriptMovement;
import meteordevelopment.meteorclient.systems.scripts.lang.Interpreter;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptCancelledException;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptContext;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptProgram;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * One execution of a script program: owns the worker thread, cooperative sleeping, client-thread
 * marshalling, cancellation and error reporting.
 */
public final class ScriptRuntime {
    private static final MinecraftClient mc = MinecraftClient.getInstance();

    private final ScriptModule module;
    private final ScriptProgram program;
    private final Object owner = new Object();
    private final Object tickLock = new Object();

    private volatile boolean cancelled;
    private volatile boolean paused;
    private volatile long pausedTicks;
    private volatile boolean finished;
    private volatile String cancelledError;
    private volatile Thread thread;

    /** Screen-handler sync IDs of container/crafting screens opened by this script run. */
    private final java.util.Set<Integer> scriptScreens = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private ScriptApi api;

    public ScriptRuntime(ScriptModule module, ScriptProgram program) {
        this.module = module;
        this.program = program;
    }

    public ScriptModule getModule() {
        return module;
    }

    public boolean isDebugEnabled() {
        return module != null && module.isDebugEnabled();
    }

    public ScriptProgram getProgram() {
        return program;
    }

    /** An object used as the owner of borrowed modules and other runtime resources. */
    public Object getOwner() {
        return owner;
    }

    /** Registers a container/crafting screen opened by the script so it can be closed on script end. */
    public void markScriptScreen(int syncId) {
        scriptScreens.add(syncId);
    }

    public ScriptApi getApi() {
        return api;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    /** Paused by Baritone control (#pause / Baritone pause process). */
    public boolean isPaused() {
        return paused;
    }

    public void setPaused(boolean value) {
        if (paused == value) return;
        paused = value;
        synchronized (tickLock) {
            tickLock.notifyAll();
        }
    }

    /** Number of client ticks spent paused; timeouts subtract this so pausing does not expire them. */
    public long getPausedTicks() {
        return pausedTicks;
    }

    public boolean isFinished() {
        return finished;
    }

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    public void start() {
        if (thread != null) return;

        ScriptManager.get().registerRuntime(this);

        thread = new Thread(this::run, "Meteor-Script-" + module.scriptId());
        thread.setDaemon(true);
        thread.start();
    }

    private void run() {
        try {
            // Scripts run while client screens are open (chat, inventory, Meteor menus, pause menu
            // on a server): the client tick loop keeps running and world interaction packets can
            // still be sent. There is intentionally no "wait until GUI is closed" startup delay.
            api = new ScriptApi(this);
            ScriptContext context = this::checkCancelled;
            Interpreter interpreter = new Interpreter(program, api.createGlobals(), context);
            interpreter.run();

            if (cancelledError != null) scheduleFinish(true, cancelledError);
            else if (!cancelled) scheduleFinish(false, null);
            else scheduleFinish(false, null);
        } catch (ScriptCancelledException e) {
            if (cancelledError != null) scheduleFinish(true, cancelledError);
            else scheduleFinish(false, null);
        } catch (ScriptRuntimeError e) {
            if (cancelled || finished) scheduleFinish(false, null);
            else {
                String message = e.formattedMessage();
                ScriptImports.LineMap lineMap = module.definition() != null ? module.definition().importLineMap : null;
                if (lineMap != null) message = lineMap.mapFormatted(message, program.fileName);
                scheduleFinish(true, message);
            }
        } catch (Throwable t) {
            if (cancelled || finished) {
                scheduleFinish(false, null);
            } else {
                MeteorClient.LOG.error("Unexpected error while running script '{}'", module.scriptId(), t);
                scheduleFinish(true, "Internal script error: " + t);
            }
        } finally {
            ScriptManager.get().unregisterRuntime(this);
        }
    }

    /** Called from the client thread (module deactivation, user toggle, disconnect). */
    public void stop() {
        paused = false;
        cancelled = true;
        Thread t = thread;
        if (t != null && t != Thread.currentThread()) t.interrupt();
        synchronized (tickLock) {
            tickLock.notifyAll();
        }
        ScriptManager.get().unregisterRuntime(this);

        if (mc.isOnThread()) {
            ScriptMovement.cancel(mc);
            ModuleBorrow.detachAll(owner);
            closeContainerScreenIfOpen();
        } else {
            mc.execute(() -> {
                ScriptMovement.cancel(mc);
                ModuleBorrow.detachAll(owner);
                closeContainerScreenIfOpen();
            });
        }

        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Requests a quiet stop from inside the script thread (used by self.disable()). */
    public void requestSelfStop() {
        paused = false;
        cancelled = true;
        synchronized (tickLock) {
            tickLock.notifyAll();
        }
    }

    /** Aborts the script with an error (death, disconnect, ...). Called from the client thread. */
    public void abort(String message) {
        if (finished) return;
        paused = false;
        cancelledError = message;
        cancelled = true;

        Thread t = thread;
        if (t != null && t != Thread.currentThread()) t.interrupt();
        synchronized (tickLock) {
            tickLock.notifyAll();
        }

        if (mc.isOnThread()) ScriptMovement.cancel(mc);
        else mc.execute(() -> ScriptMovement.cancel(mc));

        scheduleFinish(true, message);
    }

    private void scheduleFinish(boolean error, String message) {
        if (finished) return;
        finished = true;

        Runnable task = () -> {
            ScriptMovement.cancel(mc);
            ModuleBorrow.detachAll(owner);

            if (error && message != null) sendError(message);

            closeContainerScreenIfOpen();

            if (module.isActiveRaw()) {
                module.toggle();
            }
        };

        if (mc.isOnThread()) task.run();
        else mc.execute(task);
    }

    /**
     * Closes a container/crafting screen that was opened by this script run. Screens opened by the
     * user (chat, inventory, Meteor menus, a chest the player opened, ...) are never closed.
     */
    private void closeContainerScreenIfOpen() {
        try {
            if (mc.player == null || scriptScreens.isEmpty()) return;
            if (meteordevelopment.meteorclient.utils.ScreenLayering.isHandledScreenVisible()
                && mc.player.currentScreenHandler != null
                && scriptScreens.contains(mc.player.currentScreenHandler.syncId)) {
                mc.player.closeHandledScreen();
            }
        } catch (Throwable t) {
            MeteorClient.LOG.warn("Failed to close script container screen", t);
        }
    }

    private void sendError(String message) {
        try {
            // Script errors are always recorded in the log (even when debug is off); the chat
            // message is still shown when in game.
            MeteorClient.LOG.error("[Script: {}] {}", module.title, message);

            if (mc.player == null && mc.world == null) return;

            MutableText text = Text.empty()
                .append(Text.literal("[").formatted(Formatting.GRAY))
                .append(Text.literal(module.title).formatted(Formatting.LIGHT_PURPLE))
                .append(Text.literal("] ").formatted(Formatting.GRAY))
                .append(Text.literal(message).formatted(Formatting.RED));
            meteordevelopment.meteorclient.utils.player.ChatUtils.sendMsg(text);
        } catch (Throwable t) {
            MeteorClient.LOG.error("Failed to send script error message", t);
        }
    }

    // ------------------------------------------------------------------
    // Script context helpers
    // ------------------------------------------------------------------

    public void checkCancelled() {
        if (cancelled) throw new ScriptCancelledException();
    }

    /** Blocks while Baritone has paused scripts; returns immediately when not paused/cancelled. */
    private void awaitResume() {
        if (!paused || mc.isOnThread()) return;
        while (paused && !cancelled) {
            synchronized (tickLock) {
                if (!paused || cancelled) break;
                try {
                    tickLock.wait(25);
                } catch (InterruptedException e) {
                    Thread.interrupted();
                    break;
                }
            }
        }
        checkCancelled();
    }

    /** Blocks the script thread for {@code ticks} client ticks (paused time does not count). */
    public void sleepTicks(long ticks) {
        checkCancelled();
        awaitResume();
        if (ticks <= 0) return;

        long done = 0;
        long last = ScriptManager.get().getClientTicks();
        while (done < ticks) {
            checkCancelled();
            if (paused) {
                awaitResume();
                last = ScriptManager.get().getClientTicks();
                continue;
            }

            long now = ScriptManager.get().getClientTicks();
            long delta = now - last;
            last = now;
            if (delta > 0) done += delta;
            if (done >= ticks) break;

            synchronized (tickLock) {
                if (done >= ticks) break;
                try {
                    tickLock.wait(25);
                } catch (InterruptedException e) {
                    Thread.interrupted();
                    checkCancelled();
                }
            }
        }
        checkCancelled();
    }

    /** Blocks the script thread for real wall-clock milliseconds (cancellable; paused time excluded). */
    public void sleepMillis(long millis) {
        checkCancelled();
        awaitResume();
        if (millis <= 0) return;

        long deadline = System.nanoTime() + millis * 1_000_000L;
        while (true) {
            long before = System.nanoTime();
            awaitResume();
            deadline += System.nanoTime() - before;

            checkCancelled();
            long remainingMs = (deadline - System.nanoTime()) / 1_000_000L;
            if (remainingMs <= 0) break;

            try {
                Thread.sleep(Math.min(remainingMs, 50));
            } catch (InterruptedException e) {
                Thread.interrupted();
                checkCancelled();
            }
        }
        checkCancelled();
    }

    /** Called by the manager on every client tick. */
    public void onClientTick() {
        if (paused && !cancelled) pausedTicks++;
        synchronized (tickLock) {
            tickLock.notifyAll();
        }
    }

    /** Implemented by API functions that need to touch Minecraft state. */
    @FunctionalInterface
    public interface ClientTask<T> {
        T run() throws Exception;
    }

    /** Runs a task on the Minecraft client thread and waits for its result (cancellable). */
    public <T> T callOnClient(ClientTask<T> task) {
        checkCancelled();
        awaitResume();
        checkCancelled();

        if (mc.isOnThread()) {
            try {
                return task.run();
            } catch (ScriptRuntimeError | ScriptCancelledException e) {
                throw e;
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new ScriptRuntimeError(e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }

        CompletableFuture<T> future = new CompletableFuture<>();
        mc.execute(() -> {
            if (cancelled) {
                future.completeExceptionally(new ScriptCancelledException());
                return;
            }
            // A Baritone pause can start after awaitResume() returned but before this runnable
            // gets the client thread (e.g. AutoEat pauses and switches to food while a shovel
            // switch/shovel verification is in flight). Never mutate client state while paused:
            // defer the task until the runtime resumes, then run it on the client thread.
            if (paused) {
                ScriptClientTasks.add(new ScriptClientTasks.TickTask() {
                    @Override
                    public boolean tick() {
                        if (cancelled) {
                            future.completeExceptionally(new ScriptCancelledException());
                            return false;
                        }
                        if (paused) return true;
                        try {
                            future.complete(task.run());
                        } catch (Throwable t) {
                            future.completeExceptionally(t);
                        }
                        return false;
                    }
                });
                return;
            }
            try {
                future.complete(task.run());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });

        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.interrupted();
            throw new ScriptCancelledException();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof ScriptRuntimeError error) throw error;
            if (cause instanceof ScriptCancelledException cancel) throw cancel;
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new ScriptRuntimeError(cause.getMessage() == null ? cause.toString() : cause.getMessage());
        }
    }

    /**
     * Runs a cleanup task on the client thread even after the runtime was cancelled. Used by
     * movement cleanup (cancel Baritone path, restore its settings) when a script is deactivated
     * mid-walk; {@link #callOnClient} must not be used there because it throws once cancelled.
     */
    public <T> T callOnClientCleanup(ClientTask<T> task) {
        if (mc.isOnThread()) {
            try {
                return task.run();
            } catch (Throwable t) {
                return null;
            }
        }

        CompletableFuture<T> future = new CompletableFuture<>();
        mc.execute(() -> {
            try {
                future.complete(task.run());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });

        try {
            return future.get(1500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.interrupted();
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Runs a task on the client thread without waiting for it. */
    public void runOnClient(Runnable task) {
        mc.execute(() -> {
            try {
                task.run();
            } catch (Throwable t) {
                MeteorClient.LOG.error("Error in script client task", t);
            }
        });
    }
}
