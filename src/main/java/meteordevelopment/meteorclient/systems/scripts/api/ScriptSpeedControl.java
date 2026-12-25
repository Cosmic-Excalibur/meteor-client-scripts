/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.movement.IMovement;
import baritone.api.pathing.path.IPathExecutor;
import baritone.api.utils.BetterBlockPos;
import baritone.pathing.movement.movements.MovementAscend;
import baritone.pathing.movement.movements.MovementDescend;
import baritone.pathing.movement.movements.MovementDiagonal;
import baritone.pathing.movement.movements.MovementFall;
import baritone.pathing.movement.movements.MovementParkour;
import baritone.pathing.movement.movements.MovementPillar;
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
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.List;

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
 *
 * <p>Baritone plans and times its movements for vanilla walking/sprinting speed (and its path
 * executor forces a jump on sprint ascents, movement updates compare momentum, fall prediction
 * uses {@code player.getVelocity()} which stays vanilla under this override, and traverse
 * alignment thresholds assume normal speed). At a custom speed such as 12 b/s (0.6 blocks/tick)
 * those assumptions show up at block edges, corners, ascents and drops. A host-side,
 * path-aware limiter therefore reduces the override near the next movement transition:
 * turns, height changes, descents/falls, parkour/pillar moves and cross-track drift are eased
 * down to a safe speed (and step ascents to a moderate speed) before they are reached; open
 * straight runs keep the requested speed. This runs in the same tick as the override, so
 * Baritone never sees full speed at an edge where it expects vanilla momentum. The movement
 * task's near-goal/oscillation handling remains as a second layer.</p>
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

            double effective = limitBaritoneSpeed(p, bps);
            Vec3d vel = PlayerUtils.getHorizontalVelocity(effective);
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

    // ---------------------------------------------------------------------
    // Baritone path-aware speed limiting
    // ---------------------------------------------------------------------

    private static final double TURN_CAP = 5.6;        // blocks/second before a turn
    private static final double SPECIAL_CAP = 4.5;     // parkour, pillar, fall, drop
    private static final double JUMP_ASCEND_CAP = 5.6; // jump-based 1-block ascent
    private static final double STEP_ASCEND_CAP = 8.0; // step-based ascent (no jump)
    private static final double OFF_PATH_CAP = 5.6;    // cross-track error too large

    private static double limitBaritoneSpeed(ClientPlayerEntity p, double bps) {
        if (bps <= 0) return 0;
        try {
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (baritone == null) return bps;
            IPathExecutor executor = baritone.getPathingBehavior().getCurrent();
            if (executor == null) return bps;
            IPath path = executor.getPath();
            if (path == null) return bps;

            List<IMovement> moves = path.movements();
            int index = executor.getPosition();
            if (index < 0 || index >= moves.size()) return bps;

            IMovement current = moves.get(index);
            IMovement next = index + 1 < moves.size() ? moves.get(index + 1) : null;
            BetterBlockPos dest = current.getDest();
            if (dest == null) return bps;

            boolean stepUsable = p.isOnGround() && p.getStepHeight() >= 1.0f;
            double rem = Math.hypot(p.getX() - (dest.getX() + 0.5), p.getZ() - (dest.getZ() + 0.5));
            double limit = bps;

            // 1) A special movement keeps its own conservative speed for its whole duration.
            limit = Math.min(limit, currentMovementCap(current, stepUsable));

            // 2) Before the next movement, ease down if it turns, changes height, or is special.
            if (next != null && (isSpecial(next) || heightChanges(next) || isTurn(current, next))) {
                double nextCap = nextCap(next, stepUsable);
                double lookahead = Math.max(1.2, 0.8 + 2.0 * (bps / 20.0));
                if (rem < lookahead) {
                    double t = clamp((rem - 0.35) / Math.max(0.25, lookahead - 0.35), 0.0, 1.0);
                    double eased = nextCap + (bps - nextCap) * t;
                    limit = Math.min(limit, eased);
                }
            }

            // 3) If the player has drifted sideways from the current movement line, slow down so
            //    Baritone can re-align instead of overshooting the next edge.
            if (crossTrackError(p, current) > 0.40) limit = Math.min(limit, OFF_PATH_CAP);

            return Math.min(bps, Math.max(1.0, limit));
        } catch (Throwable ignored) {
            return bps;
        }
    }

    private static double currentMovementCap(IMovement movement, boolean stepUsable) {
        if (movement instanceof MovementParkour || movement instanceof MovementPillar || movement instanceof MovementFall) return SPECIAL_CAP;
        if (movement instanceof MovementDescend) return JUMP_ASCEND_CAP;
        if (movement instanceof MovementAscend || movement instanceof MovementDiagonal) {
            boolean up = movement.getDest().getY() > movement.getSrc().getY();
            if (up) return stepUsable ? STEP_ASCEND_CAP : JUMP_ASCEND_CAP;
            if (movement instanceof MovementDiagonal) return TURN_CAP;
        }
        return Double.MAX_VALUE;
    }

    private static double nextCap(IMovement movement, boolean stepUsable) {
        if (movement instanceof MovementParkour || movement instanceof MovementPillar || movement instanceof MovementFall) return SPECIAL_CAP;
        if (movement instanceof MovementDescend) return JUMP_ASCEND_CAP;
        if (movement instanceof MovementAscend || movement instanceof MovementDiagonal) {
            boolean up = movement.getDest().getY() > movement.getSrc().getY();
            if (up) return stepUsable ? STEP_ASCEND_CAP : JUMP_ASCEND_CAP;
        }
        return TURN_CAP;
    }

    private static boolean isSpecial(IMovement movement) {
        return movement instanceof MovementParkour
            || movement instanceof MovementPillar
            || movement instanceof MovementFall
            || movement instanceof MovementDescend
            || ((movement instanceof MovementAscend || movement instanceof MovementDiagonal)
                && movement.getDest().getY() > movement.getSrc().getY());
    }

    private static boolean heightChanges(IMovement movement) {
        return movement.getDest().getY() != movement.getSrc().getY();
    }

    private static boolean isTurn(IMovement current, IMovement next) {
        BlockPos a = current.getDirection();
        BlockPos b = next.getDirection();
        if (a == null || b == null) return false;

        double ax = a.getX(), az = a.getZ();
        double bx = b.getX(), bz = b.getZ();
        double al = Math.hypot(ax, az), bl = Math.hypot(bx, bz);
        if (al < 1.0e-6 || bl < 1.0e-6) return false;

        double dot = (ax * bx + az * bz) / (al * bl);
        return dot < 0.90;
    }

    private static double crossTrackError(ClientPlayerEntity p, IMovement movement) {
        BetterBlockPos src = movement.getSrc();
        BetterBlockPos dest = movement.getDest();
        if (src == null || dest == null) return 0;

        double sx = src.getX() + 0.5, sz = src.getZ() + 0.5;
        double dx = dest.getX() + 0.5, dz = dest.getZ() + 0.5;
        double vx = dx - sx, vz = dz - sz;
        double len2 = vx * vx + vz * vz;
        double px = p.getX() - sx, pz = p.getZ() - sz;
        if (len2 < 1.0e-6) return Math.hypot(p.getX() - dx, p.getZ() - dz);

        double t = clamp((px * vx + pz * vz) / len2, 0.0, 1.0);
        return Math.hypot(p.getX() - (sx + t * vx), p.getZ() - (sz + t * vz));
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : Math.min(value, max);
    }
}
