/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.orbit.EventHandler;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runs another Meteor module's logic on behalf of a script without changing that module's real
 * settings or activation state.
 *
 * <p>Two modes are supported:
 * <ul>
 *     <li><b>attach</b>: the module is temporarily subscribed to Meteor's event bus (if it was not
 *     active) or kept subscribed (if it was already active) while its settings are overridden.
 *     Every event handler of the module therefore runs normally with the overridden settings.</li>
 *     <li><b>runOnce</b>: the module's tick handlers are invoked directly once, for scripts that
 *     prefer to drive a module manually from their own loop.</li>
 * </ul>
 *
 * <p>All mutation helpers must be called on the Minecraft client thread.
 */
public final class ModuleBorrow {
    /** Attachments created by {@link #attach}. Guarded by itself. */
    private static final Map<Module, Attachment> ATTACHMENTS = new ConcurrentHashMap<>();

    /** Thread-local one-shot frame used by {@link #runOnce}. */
    private static final ThreadLocal<Frame> CURRENT = new ThreadLocal<>();

    /** Cached tick event handler methods, keyed by module class. */
    private static final Map<Class<?>, List<Method>> PRE_HANDLERS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, List<Method>> POST_HANDLERS = new ConcurrentHashMap<>();

    private ModuleBorrow() {}

    public static final class Attachment {
        public final Module module;
        public final Object owner;
        private final Map<Setting<?>, Object> overrides = new IdentityHashMap<>();
        public final boolean wasActive;

        private Attachment(Module module, Object owner, Map<Setting<?>, Object> overrides, boolean wasActive) {
            this.module = module;
            this.owner = owner;
            this.wasActive = wasActive;
            if (overrides != null) this.overrides.putAll(overrides);
        }

        public synchronized void putOverrides(Map<Setting<?>, Object> overrides) {
            if (overrides != null) this.overrides.putAll(overrides);
        }

        public synchronized Object getOverride(Setting<?> setting) {
            return overrides.get(setting);
        }

        public synchronized boolean hasOverride(Setting<?> setting) {
            return overrides.containsKey(setting);
        }

        public synchronized Map<Setting<?>, Object> snapshotOverrides() {
            return new IdentityHashMap<>(overrides);
        }
    }

    private static final class Frame {
        final Module module;
        final Map<Setting<?>, Object> overrides;

        Frame(Module module, Map<Setting<?>, Object> overrides) {
            this.module = module;
            this.overrides = overrides;
        }
    }

    // ---------------------------------------------------------------------
    // Override accessors (called by Setting / Module)
    // ---------------------------------------------------------------------

    public static boolean isBorrowed(Module module) {
        Frame frame = CURRENT.get();
        if (frame != null && frame.module == module) return true;
        return ATTACHMENTS.containsKey(module);
    }

    /** Returns the override value for the setting, or {@code null} if it is not overridden. */
    public static Object getOverride(Setting<?> setting) {
        Frame frame = CURRENT.get();
        if (frame != null && frame.overrides.containsKey(setting)) return frame.overrides.get(setting);

        Module module = setting.module;
        if (module == null) return null;

        Attachment attachment = ATTACHMENTS.get(module);
        if (attachment != null && attachment.hasOverride(setting)) return attachment.getOverride(setting);
        return null;
    }

    public static boolean isOverridden(Setting<?> setting) {
        Frame frame = CURRENT.get();
        if (frame != null && frame.overrides.containsKey(setting)) return true;

        Module module = setting.module;
        if (module == null) return false;

        Attachment attachment = ATTACHMENTS.get(module);
        return attachment != null && attachment.hasOverride(setting);
    }

    /**
     * Redirects a write on a setting to the current borrow override map if the setting belongs to a
     * borrowed module. Returns true when the write was redirected.
     */
    public static boolean redirectWrite(Setting<?> setting, Object value) {
        Frame frame = CURRENT.get();
        if (frame != null && (frame.module == setting.module || frame.overrides.containsKey(setting))) {
            frame.overrides.put(setting, value);
            return true;
        }

        Module module = setting.module;
        if (module == null) return false;

        Attachment attachment = ATTACHMENTS.get(module);
        if (attachment != null) {
            attachment.putOverrides(java.util.Collections.singletonMap(setting, value));
            return true;
        }

        return false;
    }

    // ---------------------------------------------------------------------
    // Attach / detach
    // ---------------------------------------------------------------------

    /**
     * Attaches a module for continuous borrowed execution.
     *
     * @param module the module to borrow
     * @param owner the owning object (usually the script runtime); used to detach everything at once
     * @param overrides converted override values, or null
     * @return the attachment
     */
    public static Attachment attach(Module module, Object owner, Map<Setting<?>, Object> overrides) {
        Attachment existing = ATTACHMENTS.get(module);
        if (existing != null) {
            if (existing.owner != owner) {
                throw new IllegalStateException("Module '" + module.name + "' is already attached by another script");
            }
            existing.putOverrides(overrides);
            return existing;
        }

        boolean wasActive = module.isActive();
        Attachment attachment = new Attachment(module, owner, overrides, wasActive);
        ATTACHMENTS.put(module, attachment);

        if (!wasActive) {
            try {
                module.settings.onActivated();
                MeteorClient.EVENT_BUS.subscribe(module);
                module.onActivate();
            } catch (Throwable t) {
                ATTACHMENTS.remove(module);
                try {
                    MeteorClient.EVENT_BUS.unsubscribe(module);
                } catch (Throwable ignored) {
                }
                throw t;
            }
        }

        return attachment;
    }

    public static void detach(Attachment attachment) {
        if (attachment == null) return;
        if (ATTACHMENTS.get(attachment.module) != attachment) return;

        try {
            if (!attachment.wasActive) {
                MeteorClient.EVENT_BUS.unsubscribe(attachment.module);
                attachment.module.onDeactivate();
            }
        } catch (Throwable t) {
            MeteorClient.LOG.error("Error while detaching borrowed module '{}'", attachment.module.name, t);
        } finally {
            ATTACHMENTS.remove(attachment.module);
        }
    }

    /** Detaches every module attached by {@code owner}. Must be called on the client thread. */
    public static void detachAll(Object owner) {
        for (Attachment attachment : new ArrayList<>(ATTACHMENTS.values())) {
            if (attachment.owner == owner) detach(attachment);
        }
    }

    /** Detaches everything. Used as a safety net on disconnect. */
    public static void detachAll() {
        for (Attachment attachment : new ArrayList<>(ATTACHMENTS.values())) detach(attachment);
    }

    public static boolean isAttached(Module module) {
        return ATTACHMENTS.containsKey(module);
    }

    public static Attachment getAttachment(Module module) {
        return ATTACHMENTS.get(module);
    }

    // ---------------------------------------------------------------------
    // One-shot run
    // ---------------------------------------------------------------------

    /**
     * Runs a module's tick handlers once with the given overrides. If the module is currently
     * attached, its attachment overrides are merged with the supplied ones. If the module is
     * active, it is temporarily unsubscribed from the event bus so its normal handlers do not also
     * run for the current tick.
     */
    public static void runOnce(Module module, Map<Setting<?>, Object> overrides) {
        Map<Setting<?>, Object> merged = new IdentityHashMap<>();
        Attachment attachment = ATTACHMENTS.get(module);
        if (attachment != null) merged.putAll(attachment.snapshotOverrides());
        if (overrides != null) merged.putAll(overrides);

        boolean temporarilyUnsubscribed = false;
        boolean temporarilyActivated = false;
        if (attachment == null) {
            if (module.isActiveRaw()) {
                // An active module already has its event handlers subscribed. Unsubscribe it for the
                // duration of this one-shot call so its handlers do not run twice for this tick.
                MeteorClient.EVENT_BUS.unsubscribe(module);
                temporarilyUnsubscribed = true;
            } else {
                // Run the normal activation lifecycle so stateful modules (key presses, timers,
                // eating state, ...) are initialised, then clean up again below.
                module.settings.onActivated();
                module.onActivate();
                temporarilyActivated = true;
            }
        }

        Frame previous = CURRENT.get();
        CURRENT.set(new Frame(module, merged));
        try {
            invokeTickHandlers(module, true);
            invokeTickHandlers(module, false);
        } finally {
            CURRENT.set(previous);
            if (temporarilyUnsubscribed && module.isActiveRaw()) {
                MeteorClient.EVENT_BUS.subscribe(module);
            }
            if (temporarilyActivated) {
                // Clean up pressed keys / in-progress state left by a single tick; the module's
                // real activation state was never changed.
                try {
                    module.onDeactivate();
                } catch (Throwable t) {
                    MeteorClient.LOG.error("Error while cleaning up one-shot module '{}'", module.name, t);
                }
            }
        }
    }

    private static void invokeTickHandlers(Module module, boolean pre) {
        List<Method> methods = (pre ? PRE_HANDLERS : POST_HANDLERS).computeIfAbsent(module.getClass(), k -> findTickHandlers(k, pre));
        if (methods.isEmpty()) return;

        Object event = pre ? TickEvent.Pre.get() : TickEvent.Post.get();
        for (Method method : methods) {
            try {
                method.invoke(module, event);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                if (cause instanceof RuntimeException re) throw re;
                if (cause instanceof Error err) throw err;
                throw new RuntimeException(cause);
            } catch (IllegalAccessException e) {
                throw new RuntimeException("Cannot access tick handler " + method, e);
            }
        }
    }

    private static List<Method> findTickHandlers(Class<?> klass, boolean pre) {
        List<Method> result = new ArrayList<>();
        Class<?> current = klass;
        while (current != null && current != Module.class && current != Object.class) {
            for (Method method : current.getDeclaredMethods()) {
                if (!method.isAnnotationPresent(EventHandler.class)) continue;
                if (method.getParameterCount() != 1) continue;

                Class<?> param = method.getParameterTypes()[0];
                if (!TickEvent.class.isAssignableFrom(param)) continue;

                Class<?> phaseClass = pre ? TickEvent.Pre.class : TickEvent.Post.class;
                if (!param.isAssignableFrom(phaseClass)) continue;

                method.setAccessible(true);
                result.add(method);
            }
            current = current.getSuperclass();
        }

        result.sort(Comparator.comparingInt((Method m) -> -m.getAnnotation(EventHandler.class).priority()));
        return result;
    }
}
