/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import meteordevelopment.meteorclient.MeteorClient;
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
 * <p>Meteor's {@code Speed} Vanilla mode replaces the player's horizontal movement each tick
 * with {@code PlayerUtils.getHorizontalVelocity(speed)} at a configurable number of blocks per
 * second (default 5.6), using the current movement input and — while Baritone is pathing —
 * Baritone's target yaw. This helper applies the same override while the script is roaming:</p>
 *
 * <ul>
 *   <li>{@link Mode#BARITONE}: used by {@code player.moveTo}/{@code moveToXZ} when the script
 *       passes {@code speed}. Baritone still chooses the path and sets the movement input; only
 *       the horizontal velocity is scaled up to the requested blocks/second. If the user's own
 *       Speed module is active, it is left in charge (no double override).</li>
 *   <li>{@link Mode#DIRECT}: used by {@code player.walkTo} for short direct walks (for example
 *       walking to nearby sand drops). The horizontal velocity is pointed straight at the target
 *       at the requested blocks/second; the walker task handles yaw, jumping and arrival.</li>
 *   <li>{@link Mode#AIR}: used by {@code player.airJumpTo} and {@code player.airJumpPickup}. The
 *       task steers toward its target and supplies the horizontal velocity each tick; the override
 *       is applied after Speed so it remains effective in the air and works with Speed enabled.</li>
 * </ul>
 *
 * <p>The override is deliberately short-lived: every movement API clears it in its cleanup path
 * (including cancellation and {@code player.stopMoving()}), and Air-Jump clears it so its own
 * velocity steering is not disturbed. Vertical movement is never changed here.</p>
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

    /** Enables the Speed-Vanilla override for the duration of a Baritone movement. */
    public static void beginBaritone(double speed) {
        if (!(speed > 0) || speed > 20) {
            INSTANCE.mode = Mode.NONE;
            return;
        }
        INSTANCE.bps = speed;
        INSTANCE.mode = Mode.BARITONE;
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

    /**
     * Enables script-controlled airborne horizontal movement (Air-Jump pickup flight and Air-Jump
     * roaming/escape). The task sets the desired velocity each tick; the PlayerMoveEvent handler
     * below applies it at LOWEST priority, i.e. after Meteor's own Speed module has run. This makes
     * the requested speed effective while airborne (like Speed's Vanilla mode does in the air)
     * and keeps flight working even when the user has Speed enabled: Speed's default handler would
     * otherwise zero the movement vector because the script does not press movement keys.
     */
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
    // still apply when the user has Speed enabled; BARITONE intentionally yields to Speed below.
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
            // a user-enabled Speed module take precedence.
            if (p.isSneaking() || p.isTouchingWater() || p.isInLava()) return;
            if (!PlayerUtils.isMoving()) return;
            if (Modules.get() != null && Modules.get().get(Speed.class) != null && Modules.get().get(Speed.class).isActive()) return;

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
            // Slow down when close to the target so high speeds (e.g. 12 b/s = 0.6 blocks/tick)
            // cannot overshoot and oscillate around the target/block boundary, and so the player
            // can settle over a 1x1 hole and drop in instead of bouncing on its rim.
            double maxStep = bps / 20.0;
            double step = Math.min(maxStep, Math.max(0.06, hd * 0.5));
            double factor = step / hd;
            ((IVec3d) event.movement).setXZ(dx * factor, dz * factor);
        }
    }
}
