/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.movement.IMovement;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.pathing.path.IPathExecutor;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.Rotation;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.movements.MovementAscend;
import baritone.pathing.movement.movements.MovementDescend;
import baritone.pathing.movement.movements.MovementDiagonal;
import baritone.pathing.movement.movements.MovementDownward;
import baritone.pathing.movement.movements.MovementFall;
import baritone.pathing.movement.movements.MovementParkour;
import baritone.pathing.movement.movements.MovementPillar;
import baritone.pathing.movement.movements.MovementTraverse;
import baritone.utils.BlockStateInterface;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.movement.speed.Speed;
import net.minecraft.block.BlockState;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Speed-aware sequential Baritone path follower (fallback executor).
 *
 * <p>Baritone's own PathExecutor assumes vanilla walking momentum and exact valid block
 * positions; at high custom speeds it can overshoot edges, walk back to missed nodes or wander
 * far off the route. This follower executes a path movement by movement while the traversal
 * controller is inactive/unsupported (for example non-Vanilla Speed modes):</p>
 * <ul>
 *   <li>Plain movements (Traverse/Diagonal/Descend/Ascend/Fall over up to 3 blocks in simple open
 *       terrain with no block interaction) use a strictly sequential, speed-scaled waypoint
 *       follower with speed-scaled arrival/block-entry, Step-or-JUMP ascent and fall-rejoin
 *       targets based on actual horizontal speed and normal-gravity fall time. Vertical physics
 *       stays vanilla.</li>
 *   <li>Special movements (doors, ladders, water, slabs, stairs, fences, safe-mode descents,
 *       falls over 3 blocks, parkour, pillars, downward digs and any break/place movement) execute
 *       their own original {@code Movement.update()} at the current path position while this class
 *       owns sequential progress, look/input control and recovery.</li>
 *   <li>If the player is knocked off the path, ends up below/away from an unreachable target, or
 *       makes no progress (including edge oscillation), the current path is finished early so
 *       Baritone replans from the player's current position instead of standing at an edge or
 *       jumping at a wall forever.</li>
 * </ul>
 *
 * <p>Speed itself is never changed; the follower only sets look/MOVE_FORWARD/JUMP for plain
 * movements and delegates special movements' own look/input.</p>
 */
public final class BaritoneSpeedFollower {
    private static final boolean DEBUG = Boolean.getBoolean("meteor.debugBaritoneSpeed");
    private static final boolean TRACE = Boolean.getBoolean("meteor.debugBaritoneSpeedTrace");

    private static final double MIN_SPEED = 0.15;
    private static final double MAX_SPEED = 4.00;
    private static final int MAX_ADVANCES_PER_TICK = 8;
    private static final int PLAIN_STUCK_TICKS = 34;
    private static final int SPECIAL_STUCK_TICKS = 90;
    private static final int INTERACTION_STUCK_TICKS = 420;

    private static final WeakHashMap<IPath, PathState> PATH_STATES = new WeakHashMap<>();

    private static Method toBreakMethod;
    private static Method toPlaceMethod;
    private static Method getBlockBreakHelperMethod;
    private static Method stopBreakingMethod;
    private static boolean methodsResolved;
    private static Field pathPositionField;
    private static boolean pathPositionResolved;

    private BaritoneSpeedFollower() {}

    private static final class PathState {
        final byte[] kind; // 0 unknown, 1 plain, 2 special
        final String[] reason;
        final ProgressState progress = new ProgressState();

        PathState(int length) {
            this.kind = new byte[length];
            this.reason = new String[length];
        }
    }

    private static final class ProgressState {
        int pos = -1;
        double x, y, z;
        int ticks;
        int loggedPos = -1;
        boolean loggedJump;
        boolean loggedFall;
        String loggedSpecial;
        MovementStatus loggedStatus;
        boolean hasPrev;
        double prevX, prevZ;
        double stepEstimate = 0.25;

        void reset(int pos, ClientPlayerEntity p) {
            this.pos = pos;
            this.x = p.getX();
            this.y = p.getY();
            this.z = p.getZ();
            this.ticks = 0;
        }
    }

    /** True while a user Speed module or script Baritone speed override should drive Baritone. */
    public static boolean isSpeedAssistConfigured(ClientPlayerEntity p) {
        if (p == null || p.isDead() || p.isSneaking() || p.isTouchingWater() || p.isInLava()
            || p.isFallFlying() || p.isClimbing() || p.getVehicle() != null) {
            return false;
        }
        Speed speed = Modules.get() != null ? Modules.get().get(Speed.class) : null;
        return (speed != null && speed.isActive()) || ScriptSpeedControl.isBaritoneSpeedActive();
    }

    /**
     * Called at the head of {@code PathExecutor.onTick()}. Returns null to let the original
     * PathExecutor run (no speed override or unexpected error), or true/false as the original
     * onTick would (true = a movement just finished/stable, false = still moving).
     */
    public static Boolean tick(IPathExecutor executor) {
        try {
            if (executor == null) return null;
            IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
            if (baritone == null) return null;
            ClientPlayerEntity p = mc.player;
            if (p == null || !isSpeedAssistConfigured(p)) return null;
            IPlayerContext ctx = baritone.getPlayerContext();
            if (ctx == null || ctx.world() == null) return null;

            IPath path = executor.getPath();
            if (path == null) return null;
            List<IMovement> moves = path.movements();
            List<BetterBlockPos> positions = path.positions();
            int len = positions.size();
            if (moves.size() != len - 1) return null;
            int pos = executor.getPosition();
            if (pos >= len) {
                clearInputs(baritone);
                return true;
            }
            if (pos == len - 1) {
                setPosition(executor, len);
                clearInputs(baritone);
                return true;
            }

            PathState st = pathState(path, moves.size());
            updateStepEstimate(st.progress, p);
            if (TRACE && pos == 0) {
                StringBuilder sb = new StringBuilder();
                int lim = Math.min(len, 8);
                for (int i = 0; i < lim; i++) {
                    if (i > 0) sb.append(" -> ");
                    sb.append(positions.get(i).toShortString());
                    if (i < moves.size()) sb.append('[').append(moves.get(i).getClass().getSimpleName()).append(']');
                }
                MeteorClient.LOG.info("[BaritonePath] feet={} onGround={} p=({},{},{}) yaw={} path={}",
                    ctx.playerFeet().toShortString(), p.isOnGround(), f(p.getX()), f(p.getY()), f(p.getZ()), f(p.getYaw()), sb);
            }
            if (moves.get(pos) instanceof Movement m && kindAt(path, st, pos, ctx, moves) == 2) {
                return tickSpecial(executor, baritone, ctx, p, path, st, moves, positions, pos, len);
            }

            int originalPos = pos;
            int advances = 0;
            while (pos < len - 1 && advances < MAX_ADVANCES_PER_TICK) {
                if (!(moves.get(pos) instanceof Movement m) || kindAt(path, st, pos, ctx, moves) != 1) break;
                BetterBlockPos prev = positions.get(pos);
                BetterBlockPos target = positions.get(pos + 1);
                boolean last = pos == len - 2;
                if (!shouldAdvance(ctx, p, path, pos, prev, target, last, Math.hypot(p.getVelocity().x, p.getVelocity().z))) break;
                if (last) {
                    pos = len;
                    break;
                }
                pos++;
                advances++;
            }

            if (pos >= len) {
                setPosition(executor, len);
                clearInputs(baritone);
                if (DEBUG) MeteorClient.LOG.info("[BaritoneSpeed] PATH DONE at ({},{},{})", f(p.getX()), f(p.getY()), f(p.getZ()));
                return true;
            }
            setPosition(executor, pos);

            if (moves.get(pos) instanceof Movement m && kindAt(path, st, pos, ctx, moves) == 2) {
                return tickSpecial(executor, baritone, ctx, p, path, st, moves, positions, pos, len);
            }

            Movement movement = (Movement) moves.get(pos);
            BetterBlockPos prev = positions.get(pos);
            BetterBlockPos target = positions.get(pos + 1);
            BetterBlockPos next = pos + 2 < len ? positions.get(pos + 2) : null;
            boolean last = pos == len - 2;

            double fbX = 0, fbZ = 0;
            double segX = target.x - prev.x, segZ = target.z - prev.z;
            double segLen = Math.hypot(segX, segZ);
            if (segLen > 1.0e-6) {
                fbX = segX / segLen;
                fbZ = segZ / segLen;
            } else if (pos > 0) {
                BetterBlockPos before = positions.get(pos - 1);
                double pdx = prev.x - before.x, pdz = prev.z - before.z;
                double pl = Math.hypot(pdx, pdz);
                if (pl > 1.0e-6) {
                    fbX = pdx / pl;
                    fbZ = pdz / pl;
                }
            }
            if (fbX == 0 && fbZ == 0) {
                double vx = p.getVelocity().x, vz = p.getVelocity().z;
                double vl = Math.hypot(vx, vz);
                if (vl > 1.0e-6) {
                    fbX = vx / vl;
                    fbZ = vz / vl;
                }
            }
            if (fbX == 0 && fbZ == 0 && next != null) {
                double ndx = next.x - target.x, ndz = next.z - target.z;
                double nl = Math.hypot(ndx, ndz);
                if (nl > 1.0e-6) {
                    fbX = ndx / nl;
                    fbZ = ndz / nl;
                }
            }

            double targetX = target.x + 0.5;
            double targetZ = target.z + 0.5;
            double distT = Math.hypot(targetX - p.getX(), targetZ - p.getZ());
            double pastT = (p.getX() - targetX) * fbX + (p.getZ() - targetZ) * fbZ;
            boolean targetHigh = target.y > p.getY() + 0.10;
            boolean turn = isTurn(path, pos);
            // trust verified support under the player's box, not a possibly stale onGround.
            boolean grounded = p.isOnGround() && hasSupportBelow(ctx, p);

            // do NOT cancel just because the player is on the ground above a lower target.
            // A player starting on the EDGE of a block has their feet block equal to the landing
            // block below while still being supported by the ledge (e.g. p=(-1476.9,76) over a
            // 3-block drop: feet block (-1477,76), target (-1477,73)). A blanket cancel would otherwise fire every
            // tick ("onGround above low target") and replanned the same fall forever, leaving the
            // player frozen/shaking at the edge. Walking off the edge is legitimate: aim/lead
            // handles it, and the plain no-progress watchdog (34 ticks without-path-advance) is
            // the fallback for a genuinely unreachable target directly underneath.
            // (Debug trace below exposes the path start / movement kind for edge-start diagnosis.)

            // Aim at the next node early only for a same-level, non-reversing turn on the ground
            // and only within a small speed-scaled lead. The lookahead could aim at the
            // next target while falling/at a U-turn (dot <= 0), flipping yaw 180 degrees and
            // reversing horizontal velocity mid-air at the top edge; never look ahead to a
            // backward/right-angle target, and never do it while airborne.
            BetterBlockPos aim = target;
            boolean aimNext = false;
            double nextDot = 0;
            if (next != null) {
                double ndx = next.x - target.x, ndz = next.z - target.z;
                double nl = Math.hypot(ndx, ndz);
                if (nl > 1.0e-6) nextDot = (fbX * ndx + fbZ * ndz) / nl;
            }
            // edge-start drop handling. When starting on a block edge and the path target is
            // a real drop (>1.25 blocks below), the target cannot be advanced by the normal
            // on-ground one-block tolerance. Do not orbit it: if the path continues forward,
            // aim the next node and keep moving; if this is the landing/last or a turn-back,
            // once past the target centre brake and let normal gravity land us instead of
            // running past and reversing (or bouncing around the centre because onGround lags a
            // tick after leaving the ledge). For one-block steps the normal step/advance rules
            // remain in charge so shallow stairs are unaffected.
            boolean lowDropGround = grounded && target.y < p.getY() - 0.35;
            boolean lowForwardNext = next != null && !last && nextDot > 0.35 && next.y <= target.y + 0.25;
            // one-block steps at an edge need the same "do not aim back while still flagged
            // onGround" treatment. At Speed 20 the first step can already put the player past a
            // one-block landing block while the client still reports onGround for a tick; aiming
            // back then kept the player walking back onto the platform forever (observed cancel:
            // no progress/oscillation at -1475.9,76 for a goal at -1477,75). Brake once past the
            // centre so gravity takes over, then fallSteer/precision lands on the target.
            boolean lowPassedForward = lowDropGround && pastT > 0.10 && lowForwardNext;
            boolean lowPassedBrake = lowDropGround && pastT > 0.10 && !lowForwardNext;
            if (lowPassedForward) {
                aim = next;
                aimNext = true;
            }
            if (next != null && !last && grounded) {
                double turnLead = clamp(speedClamp(p) * 0.70, 0.30, 0.70);
                if (turn && !targetHigh && next.y == target.y && distT <= turnLead && nextDot > 0.35) {
                    aim = next;
                    aimNext = true;
                } else if (!targetHigh && pastT > 0.30 && distT <= 1.2 && nextDot > 0.35) {
                    // The horizontal target was already passed (e.g. descending); never aim back
                    // at it or at a target behind us - continue only with a forward next node.
                    aim = next;
                    aimNext = true;
                }
            }

            // time the fall rejoin using normal gravity/drag and actual horizontal speed, but
            // only extrapolate through straight same-level continuation (like Baritone's original
            // fall lookahead, extended to the real speed). Do not jump across turns/walls.
            boolean fallSteer = false;
            boolean precisionLanding = false;
            boolean lowAir = !grounded && target.y < p.getY() - 0.10;
            double speed = Math.hypot(p.getVelocity().x, p.getVelocity().z);
            double travelSpeed = Math.max(speed, st.progress.stepEstimate);
            if (!grounded && target.y < p.getY() - 0.35) {
                BetterBlockPos rejoin = predictFallRejoin(path, st, ctx, moves, positions, pos, p, target, travelSpeed, fbX, fbZ);
                if (rejoin != null) {
                    aim = rejoin;
                    aimNext = true;
                    fallSteer = true;
                    // If the fall has no straight continuation ahead (turn, narrow ledge or the
                    // final target), land on the planned target block instead of carrying past it.
                    if (rejoin.x == target.x && rejoin.y == target.y && rejoin.z == target.z) precisionLanding = true;
                }
            }
            // Final low target: always use the target itself as the landing point. At high speed
            // the vanilla-momentum path target is reached while still 1-2 blocks above it; carrying
            // on would overshoot the ledge/goal and force a walk back (or fall off an edge).
            if (last && target.y < p.getY() - 0.10) precisionLanding = true;
            boolean brake = false;
            double groundBrakeRadius = Math.max(0.55, Math.min(0.80, speed * 0.65));
            if (last || precisionLanding) {
                BetterBlockPos feetNow = ctx.playerFeet();
                double targetDistNow = Math.hypot(targetX - p.getX(), targetZ - p.getZ());
                if (!grounded && target.y <= p.getY() + 0.10
                    && feetNow.x == target.x && feetNow.z == target.z) {
                    // Above/inside the target block: hold horizontal position (opposing movement
                    // inputs cancel in Speed Vanilla) and let normal gravity land on the block.
                    brake = true;
                    aim = target;
                    aimNext = false;
                } else if (grounded && feetNow.x == target.x && feetNow.z == target.z
                    && Math.abs(target.y - p.getY()) <= 0.10 && targetDistNow <= groundBrakeRadius) {
                    // Standing on the target block near its centre: stop instead of taking another
                    // full-speed step past it.
                    // Do not brake from the adjacent block at a boundary: keep stepping into it.
                    brake = true;
                    aim = target;
                    aimNext = false;
                } else if (!grounded && target.y < p.getY() - 1.25 && pastT > 0.20
                    && solidAt(ctx, p.getX(), target.y - 1, p.getZ())) {
                    // after stepping off an edge for a deep drop we can be just past the
                    // landing centre's column, with solid ground at landing height below. Instead
                    // of swinging back mid-air (which made the player zig-zag at the edge), brake
                    // and drop straight onto that solid ground, then walk the last fraction to the
                    // target block. If the ground below is not solid (isolated landing block over
                    // a gap), do NOT brake here: fall-rejoin must carry us onto the target.
                    brake = true;
                    aim = target;
                    aimNext = false;
                } else if (!grounded && target.y < p.getY() - 0.35 && target.y >= p.getY() - 1.25
                    && pastT > 0.10 && p.getY() > target.y + 0.75) {
                    // shallow edge step/drop (one block down at the ledge). Just after
                    // stepping off, the target can be past its centre while we are still less than
                    // 1.25 above it; aiming back immediately carried the player back onto the
                    // ledge before gravity acted (left/right + yaw oscillation). Brake until 0.75
                    // above the target so the fall commits below the ledge, then fallSteer/precision
                    // or the feet-target brake lands on the target block.
                    brake = true;
                    aim = target;
                    aimNext = false;
                }
            }

            // if we are airborne and already past a lower target's centre, never let the
            // fall-rejoin prediction toggle between "aim at target" (backwards) and "aim at next"
            // (forwards). That toggle caused left/right + yaw flips while descending stairs at
            // speeds where the predicted fall travel is near one block (e.g. Speed 5.6/12).
            // Once past the target centre, continue towards a forward lower/equal next node
            // until the landing tolerance lets the path position advance; for a reversal or the
            // final target, aim at the target once and keep it stable until landing.
            if (!grounded && !last && target.y < p.getY() - 0.10 && pastT > 0.20 && next != null) {
                if (nextDot > 0.35 && next.y <= target.y + 0.25) {
                    aim = next;
                    aimNext = true;
                    fallSteer = true;
                    precisionLanding = false;
                } else {
                    aim = target;
                    aimNext = false;
                }
            }

            // apply the ground edge-drop decisions after fall/air-lookahead so they are
            // stable for the whole tick (and survive a one-tick stale onGround flag after leaving
            // the ledge). Braking once past the landing centre stops the run-past-and-return;
            // a forward continuation instead keeps moving and lets fallSteer/advance take over.
            if (lowPassedBrake) {
                brake = true;
                aim = target;
                aimNext = false;
                precisionLanding = true;
                fallSteer = false;
            } else if (lowPassedForward) {
                aim = next;
                aimNext = true;
                brake = false;
                precisionLanding = false;
                fallSteer = false;
            }

            double aimX = aim.x + 0.5;
            double aimZ = aim.z + 0.5;
            double aimY = aim.y + 0.5;
            // while falling, never aim at a point less than one block ahead in the current
            // path direction (unless precision-landing on the final target). At low speeds the
            // next node's centre can sit right where the player is, so aiming at its centre made
            // the player orbit it: left/right velocity and yaw flipped every tick at the stair
            // edge until the landing tolerance finally advanced the path. Lead the aim forward
            // instead; the path position still only advances when near the target height.
            if (!grounded && !last && !precisionLanding && (fbX != 0 || fbZ != 0)) {
                double ax0 = aimX - p.getX(), az0 = aimZ - p.getZ();
                double along = ax0 * fbX + az0 * fbZ;
                if (along < 1.0) {
                    aimX += fbX * (1.0 - along);
                    aimZ += fbZ * (1.0 - along);
                }
            }
            if (last && target.y < p.getY() - 0.10 && grounded
                && pastT < 0.05
                && Math.hypot(targetX - p.getX(), targetZ - p.getZ()) < 0.6
                && (fbX != 0 || fbZ != 0)) {
                aimX = targetX + fbX * 0.8;
                aimZ = targetZ + fbZ * 0.8;
            }

            double eyeY = p.getY() + p.getStandingEyeHeight();
            double adx = aimX - p.getX();
            double ady = aimY - eyeY;
            double adz = aimZ - p.getZ();
            double horizAim = Math.hypot(adx, adz);
            float yaw = p.getYaw();
            if (horizAim > 0.12) {
                yaw = (float) (Math.toDegrees(Math.atan2(adz, adx)) - 90.0);
            }
            float pitch = (float) (-Math.toDegrees(Math.atan2(ady, Math.max(horizAim, 0.05))));

            boolean onGround = grounded;
            double rise = aim.y - p.getY();
            double aimDist = Math.hypot(aim.x + 0.5 - p.getX(), aim.z + 0.5 - p.getZ());
            double maxReach = Math.max(1.30, p.getStepHeight() + 0.15);

            // if we fell off a ledge, were knocked away, or the current waypoint is above
            // what a normal jump/step can reach from here, abort this path segment so Baritone
            // replans from the player's actual position instead of jumping at the edge/wall.
            if (rise > maxReach && aimDist <= 2.8 && !aimNext) {
                return cancelAndReplan(executor, baritone, path, pos, "target above reach (rise=" + f(rise) + ")");
            }
            if (!onGround && targetHigh && rise > 1.85 && p.getVelocity().y <= 0.0) {
                return cancelAndReplan(executor, baritone, path, pos, "airborne below target");
            }

            if (checkStuck(st, pos, p, PLAIN_STUCK_TICKS, false)) {
                return cancelAndReplan(executor, baritone, path, pos, "no progress/oscillation");
            }

            boolean jump = false;
            if (onGround && rise > 0.10 && aimDist <= 2.2) {
                double stepH = p.getStepHeight();
                if (rise <= stepH + 0.02) {
                    boolean blocked = p.horizontalCollision
                        || (Math.hypot(p.getVelocity().x, p.getVelocity().z) < 0.08 && aimDist < 1.7);
                    jump = blocked;
                } else {
                    jump = p.horizontalCollision || aimDist <= 1.9;
                }
            }

            if (TRACE) {
                MeteorClient.LOG.info("[BaritoneTrace] pos={} from={} feet={} move={} target={} aim={} aimNext={} p=({},{},{}) vel=({},{}) yaw={} pitch={} distT={} pastT={} fall={} prec={} brake={} jump={} onGround={} coll={} stepH={}",
                    pos, prev.toShortString(), ctx.playerFeet().toShortString(), movement.getClass().getSimpleName(),
                    target.toShortString(), aim.toShortString(), aimNext, f(p.getX()), f(p.getY()), f(p.getZ()),
                    f(p.getVelocity().x), f(p.getVelocity().z), f(yaw), f(pitch), f(distT), f(pastT), fallSteer, precisionLanding,
                    brake, jump, onGround, p.horizontalCollision, f(p.getStepHeight()));
            }
            baritone.getLookBehavior().updateTarget(new Rotation(yaw, pitch), true);
            baritone.getInputOverrideHandler().clearAllKeys();
            baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_FORWARD, true);
            if (brake) {
                // Forward+back cancel in Speed Vanilla -> zero horizontal input while airborne;
                // vertical physics is untouched. This is input control, not a speed modification.
                baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_BACK, true);
            } else if (jump) {
                baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, true);
            }

            ProgressState ps = st.progress;
            if (DEBUG && (ps.loggedPos != pos || advances > 0 || ps.loggedJump != jump || ps.loggedFall != fallSteer)) {
                ps.loggedPos = pos;
                ps.loggedJump = jump;
                ps.loggedFall = fallSteer;
                MeteorClient.LOG.info("[BaritoneSpeed] pos={}->{} {} target={} aim={} p=({},{},{}) vel=({},{}) speed={} turn={} pastT={} distT={} fallSteer={} precision={} brake={} jump={} stepH={} onGround={} coll={}",
                    originalPos, pos, movement.getClass().getSimpleName(), target.toShortString(), aim.toShortString(),
                    f(p.getX()), f(p.getY()), f(p.getZ()), f(p.getVelocity().x), f(p.getVelocity().z), f(speed),
                    turn, f(pastT), f(distT), fallSteer, precisionLanding, brake, jump, f(p.getStepHeight()), onGround, p.horizontalCollision);
            }
            // tell Baritone this segment is safe to cancel. Returning false while moving
            // made #stop/#cancel's cancelEverything() skip secretInternalSegmentCancel(), so the
            // current PathExecutor kept running and the command appeared to do nothing.
            return true;
        } catch (Throwable t) {
            if (DEBUG) MeteorClient.LOG.warn("[BaritoneSpeed] follower error: {}; falling back to original PathExecutor", t.toString());
            return null;
        }
    }

    /**
     * Execute a special movement with its own original Baritone logic while keeping sequential
     * path progress and recovery. This covers breaking/placing, doors/ladders/water/slabs/stairs,
     * parkour, pillars, downward digs, safe-mode descents and high falls.
     */
    private static Boolean tickSpecial(IPathExecutor executor, IBaritone baritone, IPlayerContext ctx, ClientPlayerEntity p,
                                       IPath path, PathState st, List<IMovement> moves, List<BetterBlockPos> positions,
                                       int pos, int len) {
        Movement movement = (Movement) moves.get(pos);
        boolean interaction = kindInteraction(st, pos) || movement instanceof MovementDownward || movement instanceof MovementPillar;
        // pure parkour (no break/place) is executed by our own jump + air-precision-landing
        // logic. Original MovementParkour assumes vanilla sprint/jump timing; at Speed 12/20 it
        // overshoots the landing block, returns UNREACHABLE mid-gap, and Baritone then walks a
        // long detour back up to retry (the reported "walks far one way and comes back").
        if (movement instanceof MovementParkour && !interaction) {
            return tickParkour(executor, baritone, ctx, p, path, st, moves, positions, pos, len);
        }
        int limit = interaction ? INTERACTION_STUCK_TICKS : SPECIAL_STUCK_TICKS;
        if (checkStuck(st, pos, p, limit, true)) {
            return cancelAndReplan(executor, baritone, path, pos, "special movement stuck: " + movement.getClass().getSimpleName());
        }
        MovementStatus status = movement.update();
        ProgressState ps = st.progress;
        if (status == MovementStatus.SUCCESS) {
            if (pos == len - 2) {
                setPosition(executor, len);
                clearInputs(baritone);
                if (DEBUG) MeteorClient.LOG.info("[BaritoneSpeed] special {} SUCCESS, PATH DONE at ({},{},{})", movement.getClass().getSimpleName(), f(p.getX()), f(p.getY()), f(p.getZ()));
            } else {
                setPosition(executor, pos + 1);
                if (DEBUG) MeteorClient.LOG.info("[BaritoneSpeed] special {} SUCCESS -> pos {}", movement.getClass().getSimpleName(), pos + 1);
            }
            return true;
        }
        if (status == MovementStatus.FAILED || status == MovementStatus.UNREACHABLE) {
            return cancelAndReplan(executor, baritone, path, pos, "special " + movement.getClass().getSimpleName() + " returned " + status);
        }
        if (DEBUG && (ps.loggedPos != pos || ps.loggedStatus != status || !String.valueOf(movement.getClass().getSimpleName()).equals(ps.loggedSpecial))) {
            ps.loggedPos = pos;
            ps.loggedStatus = status;
            ps.loggedSpecial = movement.getClass().getSimpleName();
            MeteorClient.LOG.info("[BaritoneSpeed] SPECIAL pos={} {} reason={} status={} p=({},{},{}) feet={} onGround={} coll={}",
                pos, movement.getClass().getSimpleName(), st.reason[pos], status,
                f(p.getX()), f(p.getY()), f(p.getZ()), ctx.playerFeet().toShortString(), p.isOnGround(), p.horizontalCollision);
        }
        return true;
    }

    /** Track the player's actual per-tick horizontal step (used for edge-timed parkour takeoff). */
    private static void updateStepEstimate(ProgressState ps, ClientPlayerEntity p) {
        if (ps.hasPrev) {
            double d = Math.hypot(p.getX() - ps.prevX, p.getZ() - ps.prevZ);
            if (d > 0.03 && d < 2.5) ps.stepEstimate = ps.stepEstimate * 0.5 + d * 0.5;
        }
        ps.prevX = p.getX();
        ps.prevZ = p.getZ();
        ps.hasPrev = true;
    }

    /**
     * Custom parkour: run to the take-off block edge, jump, steer through the air to the
     * landing block, then hold horizontal position (opposing inputs cancel in Speed Vanilla) to
     * land on it. Vertical motion stays vanilla; this avoids original MovementParkour's
     * vanilla-momentum jump overshooting/returning UNREACHABLE at high speed.
     */
    private static Boolean tickParkour(IPathExecutor executor, IBaritone baritone, IPlayerContext ctx, ClientPlayerEntity p,
                                       IPath path, PathState st, List<IMovement> moves, List<BetterBlockPos> positions,
                                       int pos, int len) {
        MovementParkour movement = (MovementParkour) moves.get(pos);
        BetterBlockPos src = movement.getSrc();
        BetterBlockPos target = positions.get(pos + 1);
        if (checkStuck(st, pos, p, SPECIAL_STUCK_TICKS, true)) {
            return cancelAndReplan(executor, baritone, path, pos, "parkour no progress");
        }
        double tx = target.x + 0.5, tz = target.z + 0.5;
        double dx = tx - p.getX(), dz = tz - p.getZ();
        double dist = Math.hypot(dx, dz);
        double eyeY = p.getY() + p.getStandingEyeHeight();
        double aimY = target.y + 0.5;
        double horiz = Math.max(dist, 0.05);
        float yaw = dist > 0.12 ? (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0) : p.getYaw();
        float pitch = (float) (-Math.toDegrees(Math.atan2(aimY - eyeY, horiz)));
        BetterBlockPos feet = ctx.playerFeet();
        boolean overTarget = feet.x == target.x && feet.z == target.z;
        boolean onGround = p.isOnGround();
        double maxReach = Math.max(1.30, p.getStepHeight() + 0.15);

        // Landed on the target block near its centre: done.
        if (onGround && overTarget && Math.abs(p.getY() - target.y) <= 0.75 && dist <= 0.60) {
            if (pos == len - 2) {
                setPosition(executor, len);
                clearInputs(baritone);
                if (DEBUG) MeteorClient.LOG.info("[BaritoneSpeed] PARKOUR SUCCESS, PATH DONE at ({},{},{})", f(p.getX()), f(p.getY()), f(p.getZ()));
            } else {
                setPosition(executor, pos + 1);
                if (DEBUG) MeteorClient.LOG.info("[BaritoneSpeed] PARKOUR SUCCESS -> pos {}", pos + 1);
            }
            return true;
        }
        // Fell below / cannot reach an elevated landing: let Baritone replan from here.
        if (target.y - p.getY() > maxReach + 0.05 && (onGround || (p.getVelocity().y <= 0 && target.y - p.getY() > 1.85))) {
            return cancelAndReplan(executor, baritone, path, pos, "parkour target above reach (rise=" + f(target.y - p.getY()) + ")");
        }

        double toSrc = Math.hypot(src.x + 0.5 - p.getX(), src.z + 0.5 - p.getZ());
        // Distance from the player's centre to the actual support edge in the jump direction.
        // A standing 0.6-wide player can overhang the src block by 0.3: the centre is supported
        // until srcCoord+1.3 (positive) / srcCoord-0.3 (negative), not just the block boundary
        // +1.0/0.0. Running to the real support edge gains up to 0.3 blocks of jump distance.
        double ux = dist > 1.0e-6 ? dx / dist : 0;
        double uz = dist > 1.0e-6 ? dz / dist : 0;
        double toEdge = Double.MAX_VALUE;
        if (ux > 1.0e-6) toEdge = Math.min(toEdge, (src.x + 1.3 - p.getX()) / ux);
        else if (ux < -1.0e-6) toEdge = Math.min(toEdge, (src.x - 0.3 - p.getX()) / ux);
        if (uz > 1.0e-6) toEdge = Math.min(toEdge, (src.z + 1.3 - p.getZ()) / uz);
        else if (uz < -1.0e-6) toEdge = Math.min(toEdge, (src.z - 0.3 - p.getZ()) / uz);
        double jumpLead = Math.max(0.18, Math.min(1.10, st.progress.stepEstimate + 0.12));
        boolean brake = false;
        boolean jump = false;
        if (onGround && overTarget && Math.abs(p.getY() - target.y) <= 0.75) {
            // Landed on the target block but not near its centre: walk to the centre, then stop.
            if (dist <= 0.55) brake = true;
        } else if (!onGround) {
            if (overTarget) {
                // Over the landing block: stop horizontal motion and fall onto it (steering
                // inward first if we are at a corner while still above the landing height).
                brake = true;
            }
        } else {
            // On the ground before the gap: run up to the take-off edge, then jump.
            if (toEdge <= jumpLead || p.horizontalCollision || dist <= 1.8) jump = true;
        }

        baritone.getLookBehavior().updateTarget(new Rotation(yaw, pitch), true);
        baritone.getInputOverrideHandler().clearAllKeys();
        baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_FORWARD, true);
        if (brake) {
            baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_BACK, true);
        } else if (jump) {
            baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, true);
        }

        ProgressState ps = st.progress;
        if (DEBUG && (ps.loggedPos != pos || ps.loggedJump != jump || ps.loggedFall != brake)) {
            ps.loggedPos = pos;
            ps.loggedJump = jump;
            ps.loggedFall = brake;
            MeteorClient.LOG.info("[BaritoneSpeed] PARKOUR pos={} target={} p=({},{},{}) vel=({},{}) dist={} over={} onGround={} brake={} jump={} stepH={}",
                pos, target.toShortString(), f(p.getX()), f(p.getY()), f(p.getZ()), f(p.getVelocity().x), f(p.getVelocity().z),
                f(dist), overTarget, onGround, brake, jump, f(p.getStepHeight()));
        }
        return true;
    }

    /** Finish the current path early so Baritone replans from the player's actual position. */
    private static Boolean cancelAndReplan(IPathExecutor executor, IBaritone baritone, IPath path, int pos, String why) {
        if (DEBUG) {
            ClientPlayerEntity p = mc.player;
            MeteorClient.LOG.info("[BaritoneSpeed] cancel/replan pos={} reason={} p=({},{},{})",
                pos, why, p == null ? "?" : f(p.getX()), p == null ? "?" : f(p.getY()), p == null ? "?" : f(p.getZ()));
        }
        clearInputs(baritone);
        stopBreaking(baritone);
        // Same as PathExecutor.cancel(): make finished() true; PathingBehavior then replans to the
        // current goal from the player's current position if the goal is not yet reached.
        setPosition(executor, path.length() + 3);
        return true;
    }

    /**
     * Sequential progress/stuck check: reset the anchor whenever the path position advances or the
     * player actually moves; otherwise count stationary/oscillating ticks.
     */
    private static boolean checkStuck(PathState st, int pos, ClientPlayerEntity p, int limit, boolean resetOnMove) {
        ProgressState ps = st.progress;
        double moved = ps.pos < 0 ? Double.MAX_VALUE
            : Math.sqrt(sq(p.getX() - ps.x) + sq(p.getY() - ps.y) + sq(p.getZ() - ps.z));
        // For plain waypoint following, only a path-position advance resets the stuck timer. An
        // edge oscillation (for example one block back and forth) could otherwise reset a
        // moved>0.85 anchor every tick and spin forever with the view flipping 180 degrees.
        if (ps.pos != pos || (resetOnMove && moved > 0.85)) {
            ps.reset(pos, p);
            return false;
        }
        return ++ps.ticks > limit;
    }

    /**
     * Decide whether the current waypoint has been reached/passed for the actual speed. Sequential
     * and geometric only: entering the target block counts; no far-node selection.
     */
    private static boolean shouldAdvance(IPlayerContext ctx, ClientPlayerEntity p, IPath path, int pos,
                                         BetterBlockPos prev, BetterBlockPos target, boolean last, double speed) {
        double dirX = target.x - prev.x, dirZ = target.z - prev.z;
        double dl = Math.hypot(dirX, dirZ);
        if (dl > 1.0e-6) {
            dirX /= dl;
            dirZ /= dl;
        } else {
            dirX = 0;
            dirZ = 0;
            if (pos > 0) {
                BetterBlockPos before = path.positions().get(pos - 1);
                double bdx = prev.x - before.x, bdz = prev.z - before.z;
                double bl = Math.hypot(bdx, bdz);
                if (bl > 1.0e-6) {
                    dirX = bdx / bl;
                    dirZ = bdz / bl;
                }
            }
        }
        double tx = target.x + 0.5, tz = target.z + 0.5;
        double dx = p.getX() - tx, dz = p.getZ() - tz;
        double dist = Math.hypot(dx, dz);
        double past = dx * dirX + dz * dirZ;
        double vy = p.getY();
        double ty = target.y;
        boolean high = ty > vy + 0.10;
        boolean low = ty < vy - 0.10;
        boolean turn = isTurn(path, pos);
        double s = speedClamp(p);
        double arriveStraight = clamp(s * 0.9, 0.40, 0.90);
        double arriveTurn = clamp(s * 0.55, 0.30, 0.60);
        double radius = turn ? arriveTurn : arriveStraight;
        // the final target must be reached near its centre while standing on it, not
        // merely by clipping the first corner of the goal block. Radius scales a little with the
        // actual step at very high speeds so a single tick cannot jump over the goal block.
        double finalRadius = Math.max(0.55, Math.min(0.80, s * 0.65));
        BetterBlockPos feet = ctx.playerFeet();
        boolean grounded = p.isOnGround() && hasSupportBelow(ctx, p);
        boolean nextBack = false;
        if (!last && pos + 2 < path.positions().size()) {
            BetterBlockPos nxt = path.positions().get(pos + 2);
            double nx = nxt.x - target.x, nz = nxt.z - target.z;
            double nl = Math.hypot(nx, nz);
            double cdx = target.x - prev.x, cdz = target.z - prev.z;
            double cl = Math.hypot(cdx, cdz);
            if (nl > 1.0e-6 && cl > 1.0e-6 && ((cdx / cl) * nx + (cdz / cl) * nz) / nl < 0.35) nextBack = true;
        }

        if (last) {
            // The final target requires standing on the target block near its centre; merely
            // clipping the edge of the goal block is not enough, otherwise the goal would never
            // be inGoal and the same path would restart at the block boundary.
            return feet.x == target.x && feet.z == target.z && grounded
                && dist <= finalRadius && Math.abs(vy - ty) <= 0.75;
        }

        // Block entry requires compatible height: a lower target must not be completed while the
        // player is still above it, otherwise a staircase descent could be skipped and the player
        // left on the top edge aiming at a target below.
        if (feet.x == target.x && feet.z == target.z
            && (high ? vy >= ty - 0.05
                : low ? ((grounded && Math.abs(vy - ty) <= (nextBack ? 0.75 : 1.25)) || Math.abs(vy - ty) <= 0.20)
                : Math.abs(vy - ty) <= 0.75)) {
            return true;
        }

        if (high) {
            if (vy >= ty - 0.05 && (dist <= radius + 0.15 || past >= 0.05) && dist <= Math.max(1.3, radius + 0.6)) {
                return true;
            }
            if (!grounded && past >= 0.25 && dist <= Math.max(1.0, s * 1.6)) {
                return true;
            }
            return false;
        }

        // Never advance a lower target while still above it: completing a descending step from the
        // top block would skip steps, and adopting a backward next target mid-air would flip the
        // heading at an edge. Low targets complete only near their height; a backward next target
        // is not adopted until the player is essentially landed (or onGround), so a staircase or
        // peak with a U-turn at the bottom cannot reverse in mid-air.
        if (vy > ty + 1.0) return false;
        // On the ground at a one-block stair edge, allow the step-down target to advance once we
        // reach its column (dy=1.0); airborne, stay strict (0.75; 0.10 for a reversal) so steps
        // cannot be skipped while falling.
        boolean nearLanding;
        if (grounded) nearLanding = Math.abs(vy - ty) <= (nextBack ? 0.75 : 1.25);
        else nearLanding = Math.abs(vy - ty) <= (nextBack ? 0.10 : 0.75);
        if (!nearLanding) return false;
        if (dist <= radius) return true;
        // At low speeds a fall can pass the target centre while still within landing height;
        // once past the target and already at landing height, advance regardless of lateral
        // overshoot instead of keeping the target behind and oscillating around the next node.
        if (past >= 0.20) return true;
        return false;
    }

    /**
     * Speed-scaled fall rejoin target. The horizontal speed is the requested Speed, vertical fall
     * is normal gravity/drag; the target is the path node at the corresponding arc distance, but
     * only through straight, same/lower, plain continuation. Like Baritone's original fall
     * lookahead (which only extended through two straight traverses), but for the real speed.
     */
    /**
     * client onGround can remain true for one tick after the player's bounding box has left
     * a ledge. Sample the blocks directly under the player's 0.6x0.6 box at feet height; if none
     * has a collision shape, treat the player as airborne so edge-drop / fall logic starts on the
     * first tick off support instead of aiming back at the target and oscillating at the edge.
     */
    private static boolean hasSupportBelow(IPlayerContext ctx, ClientPlayerEntity p) {
        if (ctx.world() == null) return p.isOnGround();
        int by = (int) Math.floor(p.getY() - 0.01);
        double x = p.getX(), z = p.getZ();
        double r = 0.29;
        double[] xs = {x - r, x, x + r};
        double[] zs = {z - r, z, z + r};
        for (double sx : xs) {
            for (double sz : zs) {
                BlockPos bp = new BlockPos((int) Math.floor(sx), by, (int) Math.floor(sz));
                if (!ctx.world().getBlockState(bp).getCollisionShape(ctx.world(), bp).isEmpty()) return true;
            }
        }
        return false;
    }

    private static boolean solidAt(IPlayerContext ctx, double x, int y, double z) {
        if (ctx.world() == null) return false;
        BlockPos bp = new BlockPos((int) Math.floor(x), y, (int) Math.floor(z));
        return ctx.world().getBlockState(bp).isSolidBlock(ctx.world(), bp);
    }

    private static BetterBlockPos predictFallRejoin(IPath path, PathState st, IPlayerContext ctx, List<IMovement> moves,
                                                    List<BetterBlockPos> positions, int pos, ClientPlayerEntity p,
                                                    BetterBlockPos firstTarget, double speed, double baseX, double baseZ) {
        double drop = p.getY() - firstTarget.y;
        if (drop <= 0.3) return null;
        if (baseX == 0 && baseZ == 0) return null;
        // If air-braking has reduced horizontal speed to ~0 while still above the landing
        // target, keep returning the target so precision landing/braking stays active; returning
        // null here would disable braking and make the player accelerate again on the next tick,
        // a brake/release toggle in mid-air that causes yaw flips and edge stutter.
        if (speed <= 0.02) return firstTarget;
        int fallTicks = simulateFallTicks(drop, p.getVelocity().y);
        double travel = speed * fallTicks;
        if (travel <= 0.05) return firstTarget;
        double acc = Math.hypot(firstTarget.x + 0.5 - p.getX(), firstTarget.z + 0.5 - p.getZ());
        if (acc >= travel) return firstTarget;
        BetterBlockPos selected = firstTarget;
        int max = Math.min(positions.size() - 1, pos + 24);
        for (int i = pos + 1; i < max; i++) {
            if (!(moves.get(i) instanceof Movement) || kindAt(path, st, i, ctx, moves) != 1) break;
            BetterBlockPos a = positions.get(i);
            BetterBlockPos b = positions.get(i + 1);
            double sx = b.x - a.x, sz = b.z - a.z;
            double sl = Math.hypot(sx, sz);
            if (sl < 1.0e-6) break;
            double ux = sx / sl, uz = sz / sl;
            if (ux * baseX + uz * baseZ < 0.65) break; // do not extrapolate across turns
            if (b.y > firstTarget.y + 1) break; // do not aim up steps/walls
            acc += sl;
            selected = b;
            if (acc >= travel) break;
        }
        if (selected == firstTarget) return firstTarget;
        int y = Math.min(selected.y, firstTarget.y + 1);
        return new BetterBlockPos(selected.x, y, selected.z);
    }

    private static int simulateFallTicks(double drop, double vy) {
        double y = 0.0;
        double v = Math.min(vy, 0.0);
        int ticks = 0;
        while (y < drop && ticks < 80) {
            v = (v - 0.08) * 0.98;
            y += -v;
            ticks++;
        }
        return Math.max(1, ticks);
    }

    private static boolean isTurn(IPath path, int pos) {
        List<IMovement> moves = path.movements();
        if (pos + 1 >= moves.size()) return true;
        List<BetterBlockPos> positions = path.positions();
        double ax = positions.get(pos + 1).x - positions.get(pos).x;
        double az = positions.get(pos + 1).z - positions.get(pos).z;
        double bx = positions.get(pos + 2).x - positions.get(pos + 1).x;
        double bz = positions.get(pos + 2).z - positions.get(pos + 1).z;
        double al = Math.hypot(ax, az), bl = Math.hypot(bx, bz);
        if (al < 1.0e-6 || bl < 1.0e-6) return true;
        double dot = (ax * bx + az * bz) / (al * bl);
        return dot < 0.7;
    }

    private static PathState pathState(IPath path, int length) {
        return PATH_STATES.computeIfAbsent(path, p -> new PathState(length));
    }

    private static int kindAt(IPath path, PathState st, int pos, IPlayerContext ctx, List<IMovement> moves) {
        if (pos < 0 || pos >= st.kind.length) return 2;
        if (st.kind[pos] == 0) {
            if (!(moves.get(pos) instanceof Movement m)) {
                st.kind[pos] = 2;
                st.reason[pos] = "not a Movement";
            } else {
                String reason = plainReason(ctx, m);
                if (reason == null) {
                    st.kind[pos] = 1;
                } else {
                    st.kind[pos] = 2;
                    st.reason[pos] = reason;
                }
            }
        }
        return st.kind[pos];
    }

    private static boolean kindInteraction(PathState st, int pos) {
        String r = pos >= 0 && pos < st.reason.length ? st.reason[pos] : null;
        return r != null && r.contains("break/place");
    }

    /** Returns null if this movement is handled by the speed-scaled waypoint follower. */
    private static String plainReason(IPlayerContext ctx, Movement m) {
        boolean typeOk = m instanceof MovementTraverse || m instanceof MovementDiagonal || m instanceof MovementDescend
            || m instanceof MovementAscend || m instanceof MovementFall;
        if (!typeOk) return "movement " + m.getClass().getSimpleName();
        if (needsWorldInteraction(m, ctx)) return "break/place";
        if (m instanceof MovementFall mf) {
            int drop = mf.getSrc().getY() - mf.getDest().getY();
            if (drop > 3) return "fall drop " + drop;
            if (ctx.world().getBlockState(mf.getDest().down()).isAir()) return "fall landing not solid";
        }
        if (m instanceof MovementDescend md) {
            // Original safeMode: solid column directly beyond the landing; let the movement's own
            // safeMode logic handle this for now.
            BetterBlockPos s = md.getSrc(), d = md.getDest();
            BlockPos fake = new BlockPos(d.x * 2 - s.x, d.y, d.z * 2 - s.z);
            for (int y = 1; y <= 3; y++) {
                if (!ctx.world().getBlockState(fake.up(y)).isAir()) return "descend obstacle beyond landing";
            }
        }
        if (!simpleTerrain(ctx, m)) return "special terrain";
        return null;
    }

    private static boolean simpleTerrain(IPlayerContext ctx, Movement m) {
        BetterBlockPos src = m.getSrc();
        BetterBlockPos dest = m.getDest();
        if (src == null || dest == null) return false;
        BlockPos dir = m.getDirection();
        BlockPos srcAhead = new BlockPos(src.x + dir.getX(), src.y + dir.getY(), src.z + dir.getZ());
        BlockPos destAhead = new BlockPos(dest.x + dir.getX(), dest.y + dir.getY(), dest.z + dir.getZ());
        BlockPos[] cols = {src, src.up(), src.down(), dest, dest.up(), dest.down(), srcAhead, destAhead};
        for (BlockPos pos : cols) {
            String id = Registries.BLOCK.getId(ctx.world().getBlockState(pos).getBlock()).getPath();
            if (id.contains("door") || id.contains("gate") || id.contains("trapdoor") || id.contains("ladder")
                || id.contains("vine") || id.contains("scaffolding") || id.contains("powder_snow")
                || id.contains("water") || id.contains("lava") || id.contains("soul_sand")
                || id.contains("slime") || id.contains("honey") || id.contains("ice")
                || id.contains("slab") || id.contains("bubble") || id.contains("kelp")
                || id.contains("stairs") || id.contains("fence") || id.contains("wall")
                || id.contains("pane") || id.contains("bars") || id.contains("cobweb")
                || id.contains("sweet_berry") || id.contains("fire") || id.contains("cactus")
                || id.contains("magma") || id.contains("campfire") || id.contains("snow")) {
                return false;
            }
        }
        return true;
    }

    private static void resolveMethods() {
        if (methodsResolved) return;
        methodsResolved = true;
        try {
            toBreakMethod = Movement.class.getDeclaredMethod("a", BlockStateInterface.class);
            toBreakMethod.setAccessible(true);
            toPlaceMethod = Movement.class.getDeclaredMethod("b", BlockStateInterface.class);
            toPlaceMethod.setAccessible(true);
        } catch (Throwable ignored) {
            toBreakMethod = null;
            toPlaceMethod = null;
        }
        try {
            getBlockBreakHelperMethod = null;
            stopBreakingMethod = null;
        } catch (Throwable ignored) {
        }
    }

    private static boolean needsWorldInteraction(Movement movement, IPlayerContext ctx) {
        resolveMethods();
        if (toBreakMethod == null || toPlaceMethod == null) return true;
        try {
            BlockStateInterface bsi = new BlockStateInterface(ctx);
            Object breaks = toBreakMethod.invoke(movement, bsi);
            if (breaks instanceof List<?> list && !list.isEmpty()) return true;
            Object places = toPlaceMethod.invoke(movement, bsi);
            return places instanceof List<?> list && !list.isEmpty();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static void stopBreaking(IBaritone baritone) {
        try {
            Object handler = baritone.getInputOverrideHandler();
            if (handler == null) return;
            if (getBlockBreakHelperMethod == null) {
                getBlockBreakHelperMethod = handler.getClass().getMethod("getBlockBreakHelper");
                getBlockBreakHelperMethod.setAccessible(true);
            }
            Object helper = getBlockBreakHelperMethod.invoke(handler);
            if (helper == null) return;
            if (stopBreakingMethod == null) {
                stopBreakingMethod = helper.getClass().getMethod("stopBreakingBlock");
                stopBreakingMethod.setAccessible(true);
            }
            stopBreakingMethod.invoke(helper);
        } catch (Throwable ignored) {
        }
    }

    private static void setPosition(IPathExecutor executor, int position) {
        if (!pathPositionResolved) {
            pathPositionResolved = true;
            try {
                for (Field f : executor.getClass().getDeclaredFields()) {
                    if (Modifier.isPublic(f.getModifiers()) && f.getType() == int.class) {
                        f.setAccessible(true);
                        pathPositionField = f;
                        break;
                    }
                }
            } catch (Throwable ignored) {
                pathPositionField = null;
            }
        }
        if (pathPositionField == null) return;
        try {
            pathPositionField.setInt(executor, position);
        } catch (Throwable ignored) {
        }
    }

    private static void clearInputs(IBaritone baritone) {
        try {
            baritone.getInputOverrideHandler().clearAllKeys();
        } catch (Throwable ignored) {
        }
    }

    private static double speedClamp(ClientPlayerEntity p) {
        return clamp(Math.hypot(p.getVelocity().x, p.getVelocity().z), MIN_SPEED, MAX_SPEED);
    }

    private static double sq(double v) {
        return v * v;
    }

    private static double clamp(double v, double min, double max) {
        return v < min ? min : Math.min(v, max);
    }

    private static String f(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }
}
