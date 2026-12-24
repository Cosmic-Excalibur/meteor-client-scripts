/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

/**
 * Estimates the server tick rate from the periodic world-time updates the server sends (normally
 * once every 20 ticks). If the server is lagging, those packets arrive further apart while their
 * time values still advance by 20, which yields a TPS estimate of {@code deltaTime / realSeconds}.
 */
public final class TpsTracker {
    private static volatile double serverTps = 20.0;
    private static long lastTime = -1;
    private static long lastNanos;

    private TpsTracker() {}

    public static synchronized void onWorldTime(long time) {
        long now = System.nanoTime();

        if (lastTime >= 0) {
            long deltaTicks = time - lastTime;
            double seconds = (now - lastNanos) / 1_000_000_000.0;

            if (deltaTicks > 0 && deltaTicks <= 20 * 60 && seconds > 0.05) {
                double sample = deltaTicks / seconds;
                if (sample > 20.0) sample = 20.0;
                if (sample < 0.0) sample = 0.0;
                serverTps = serverTps * 0.65 + sample * 0.35;
            }
        }

        lastTime = time;
        lastNanos = now;
    }

    public static synchronized void reset() {
        lastTime = -1;
        serverTps = 20.0;
    }

    /** Estimated server TPS (20 when no data is available yet). */
    public static double serverTps() {
        return serverTps;
    }
}
