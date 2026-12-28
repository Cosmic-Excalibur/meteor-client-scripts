/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.traversal.TraversalController;
import meteordevelopment.meteorclient.events.entity.player.PlayerMoveEvent;
import meteordevelopment.meteorclient.mixininterface.IVec3d;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.movement.speed.Speed;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.util.math.Vec3d;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Script-controlled walking speed, modelled on Meteor's Speed module (Vanilla mode).
 *
 * <p>Applies the requested horizontal speed while a script movement is active; vertical movement
 * is never changed. Four modes are used by the script movement APIs:</p>
 *
 * <ul>
 *   <li>{@link Mode#BARITONE}: used by {@code player.moveTo}/{@code moveToXZ} when the script
 *       passes {@code speed}. Baritone chooses the path and sets movement input; the traversal
 *       controller drives the requested speed along the route. If the user's own Speed module is
 *       active, it stays in charge (no double override, no modification).</li>
 *   <li>{@link Mode#DIRECT}: used by {@code player.walkTo} for short direct walks. Horizontal
 *       velocity points at the target at the requested blocks/second; the walker task handles yaw,
 *       jumping and arrival.</li>
 *   <li>{@link Mode#AIR}: used by {@code player.airJumpTo} and {@code player.airJumpPickup}; the
 *       task steers toward its target and supplies horizontal velocity each tick.</li>
 * </ul>
 *
 * <p>The override is deliberately short-lived: every movement API clears it in its cleanup path
 * (including cancellation and {@code player.stopMoving()}), and Air-Jump clears it so its own
 * velocity steering is not disturbed.</p>
 */
public final class ScriptSpeedControl {
    private enum Mode {NONE, BARITONE, DIRECT, AIR}

    private static final ScriptSpeedControl INSTANCE = new ScriptSpeedControl();
    private static boolean registered;

    private volatile Mode mode = Mode.NONE;
    private volatile double bps;
    private volatile double targetX;
    private volatile double targetZ;
    private volatile double airX;
    private volatile double airZ;

    private ScriptSpeedControl() {}

    public static synchronized void init() {
        if (registered) return;
        MeteorClient.EVENT_BUS.subscribe(INSTANCE);
        registered = true;
    }

    /** Maximum script-controlled Baritone speed (traversal controller supports up to 30 b/s; direct walk/Air Jump stay <= 20). */
    public static final double MAX_BARITONE_BPS = 30.0;

    /** Enables the Speed-Vanilla override for the duration of a Baritone movement. */
    public static void beginBaritone(double speed) {
        if (!(speed > 0) || speed > MAX_BARITONE_BPS) {
            INSTANCE.mode = Mode.NONE;
            return;
        }
        INSTANCE.bps = speed;
        INSTANCE.mode = Mode.BARITONE;
    }

    /** True while a script-controlled Baritone move has a positive speed override active. */
    public static boolean isBaritoneSpeedActive() {
        return INSTANCE.mode == Mode.BARITONE && INSTANCE.bps > 0;
    }

    /** Requested Baritone speed in blocks/second (0 when no script Baritone speed is active). */
    public static double getBaritoneSpeed() {
        return INSTANCE.mode == Mode.BARITONE ? INSTANCE.bps : 0.0;
    }

    /** Enables straight-line movement toward (tx, tz) at {@code speed} blocks/second. */
    public static void beginDirect(double speed, double tx, double tz) {
        if (!(speed > 0) || speed > 20) {
            INSTANCE.mode = Mode.NONE;
            return;
        }
        INSTANCE.bps = speed;
        INSTANCE.targetX = tx;
        INSTANCE.targetZ = tz;
        INSTANCE.mode = Mode.DIRECT;
    }

    /** Enables script-controlled airborne horizontal movement (Air-Jump flight/escape). */
    public static void beginAir() {
        INSTANCE.mode = Mode.AIR;
        INSTANCE.airX = 0;
        INSTANCE.airZ = 0;
    }

    /** Sets the desired horizontal airborne velocity in blocks per tick (also marks AIR active). */
    public static void setAirVelocity(double vx, double vz) {
        INSTANCE.airX = vx;
        INSTANCE.airZ = vz;
        INSTANCE.mode = Mode.AIR;
    }

    public static void clear() {
        INSTANCE.mode = Mode.NONE;
        INSTANCE.airX = 0;
        INSTANCE.airZ = 0;
    }

    public static boolean isActive() {
        return INSTANCE.mode != Mode.NONE;
    }

    // LOWEST priority: run after Meteor's Speed module (default priority) so DIRECT/AIR overrides
    // still apply when the user has Speed enabled. BARITONE leaves a user-enabled Speed module in
    // charge of the base velocity (the Baritone adapter makes path execution speed-aware instead).
    @EventHandler(priority = EventPriority.LOWEST)
    private void onPlayerMove(PlayerMoveEvent event) {
        Mode current = mode;
        if (current == Mode.NONE || event == null || event.type != MovementType.SELF) return;

        ClientPlayerEntity p = mc.player;
        if (p == null || p.isDead() || p.isFallFlying() || p.isClimbing() || p.getVehicle() != null) return;

        if (current == Mode.AIR) {
            if (p.isTouchingWater() || p.isInLava()) return;
            ((IVec3d) event.movement).setXZ(airX, airZ);
            return;
        }

        if (current == Mode.BARITONE) {
            // Match Speed module's default guards (in-liquids=false, when-sneaking=false) and let
            // a user-enabled Speed module take precedence without modifying its speed.
            if (p.isSneaking() || p.isTouchingWater() || p.isInLava()) return;
            if (!PlayerUtils.isMoving()) return;
            if (userSpeedActive()) return;
            // traversal controller owns the horizontal vector (direct script-speed control) while it executes the
            // custom-goal path; do not overwrite its throttle/braking with a second vector.
            if (TraversalController.get().handlesScriptSpeed()) return;

            Vec3d vel = PlayerUtils.getHorizontalVelocity(bps);
            ((IVec3d) event.movement).setXZ(vel.x, vel.z);
        } else {
            double dx = targetX - p.getX();
            double dz = targetZ - p.getZ();
            double hd = Math.sqrt(dx * dx + dz * dz);
            if (hd < 1.0e-4) {
                ((IVec3d) event.movement).setXZ(0, 0);
                return;
            }
            // Slow down when close to the target so high speeds cannot overshoot the target.
            double maxStep = bps / 20.0;
            double step = Math.min(maxStep, Math.max(0.06, hd * 0.5));
            double factor = step / hd;
            ((IVec3d) event.movement).setXZ(dx * factor, dz * factor);
        }
    }

    private static boolean userSpeedActive() {
        Speed speed = Modules.get() != null ? Modules.get().get(Speed.class) : null;
        return speed != null && speed.isActive();
    }
}
