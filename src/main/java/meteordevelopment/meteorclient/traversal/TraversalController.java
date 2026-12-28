/*
 * High-speed Baritone traversal controller.
 *
 * Integrates with original Baritone by intercepting PathExecutor ticks (see PathExecutorSpeedMixin).
 * When Meteor's Speed module is active in Vanilla mode and Baritone is pathing a custom goal,
 * this controller follows Baritone's planned route at high speed:
 *  - look/inputs steer and trigger jumps (vanilla Input.JUMP),
 *  - the horizontal vector Speed produces is only throttled/braked by a factor in [0,1]
 *    (same direction, never larger, never exceeding the configured Speed; vertical untouched),
 *  - falls/descents/parkour are air-steered using the vanilla jump arc model,
 *  - break/place/Pillar/Downward movements are delegated to Baritone's own Movement code.
 * Goal arrival is exact: a goal path is only complete when Baritone's goal is satisfied on ground.
 */
package meteordevelopment.meteorclient.traversal;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.Settings;
import baritone.api.behavior.IPathingBehavior;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.movement.IMovement;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.pathing.path.IPathExecutor;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.ICustomGoalProcess;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.Rotation;
import baritone.api.utils.input.Input;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.entity.player.PlayerMoveEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.mixininterface.IVec3d;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.movement.speed.Speed;
import meteordevelopment.meteorclient.systems.modules.movement.speed.SpeedModes;
import meteordevelopment.meteorclient.systems.scripts.api.ScriptSpeedControl;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Locale;

public final class TraversalController {
    public static final TraversalController INSTANCE = new TraversalController();

    public static TraversalController get() {
        return INSTANCE;
    }

    // ---- tunables ----
    private static final int STUCK_TICKS = 30;
    private static final int STUCK_RECOVER_LIMIT = 4;
    private static final int MAX_REPLANS_PER_GOAL = 10;
    private static final int WAIT_PATH_TIMEOUT = 220;
    private static final int DELEGATE_BREAK_TIMEOUT = 900;
    private static final int DELEGATE_SPECIAL_TIMEOUT = 300;
    private static final int OFF_ROUTE_TICKS = 8;
    private static final double OFF_ROUTE_DIST = 2.6;
    private static final int OFF_ROUTE_NEAR_TICKS = 8;
    private static final double OFF_ROUTE_NEAR_DIST = 1.8;
    private static final int ZERO_MOTION_TICKS = 10;
    private static final int OSC_WINDOW = 10;
    private static final double OSC_NET_DIST = 0.75;
    private static final double PATH_START_FAR_DIST = 2.5;
    private static final int POS_HIST = 16;
    private static final double DELEGATE_MAX_STEP = 0.55;
    private static final double CAPTURE_RADIUS = 0.8;
    // A standing player's 0.6-wide box can overhang a block by 0.3 on either side: relative to
    // the block coordinate the player centre is in [-0.3, +1.3] (i.e. +/-0.8 around the centre).
    // Use these exact support bounds for edge/overhang membership instead of floor(px)==bx.
    private static final double PLAYER_HALF_WIDTH = 0.3;
    private static final double EDGE_LOW = -PLAYER_HALF_WIDTH;
    private static final double EDGE_HIGH = 1.0 + PLAYER_HALF_WIDTH;
    private static final double EDGE_NEAR_DIST = 0.85; // CAPTURE_RADIUS 0.8 + overhang tolerance
    // Support requires a real AABB overlap: at exactly blockCoord-0.3 / +1.3 the box only
    // touches the block face (zero overlap) and the player falls (verified at +1.30/-0.30).
    private static final double EDGE_OVERLAP_EPS = 1e-4;
    private static final int MAX_IDENTICAL_PATHS = 3;
    private static final int MAX_FRESH_PATHS = 14;
    private static final int GOAL_PROGRESS_TIMEOUT = 500;

    /** Experimental: allow directly setting the horizontal vector instead of throttling Speed's
     *  vector (off by default; the default mode is throttle-only, same direction, factor in [0,1]). */
    public static final boolean EXPERIMENTAL_OVERRIDE = Boolean.parseBoolean(System.getProperty("traversal.override", "false"));

    public enum Mode {NORMAL, PARKOUR, DELEGATE, WAIT, COMPLETE}

    private final TraversalDebug dbg = new TraversalDebug();
    private boolean initialized;
    private int tick;
    private boolean engaged;
    private boolean decisionThisTick;
    private boolean delegateThisTick;
    private int decisionTick = -1;

    // route / executor state
    private TraversalRoute route;
    private IPath routePath;
    private IPathExecutor executor;
    private int currentPathLen;
    private int pathId;
    private int progressNode;
    private int lastPostProgress;
    private int ticksInPath;
    private int lastAnalysisNode = -1;
    private int delegateSeg = -1;
    private int delegateTicks;
    private boolean delegateIsBreakPlace;
    private boolean pathEndsInGoal;
    private boolean routeOverridden;

    // goal / failure state
    private Goal goalObj;
    private String goalKey = "";
    private int goalStartTick;
    private long goalStartMillis;
    private int replansForGoal;
    private int totalReplans;
    private int totalCancels;
    private int stuckRecoveries;
    private int waitTicks;
    private int replanPending;
    private boolean goalReachedLogged;
    private boolean parkourFallback;
    private int offRouteTicks;
    private int suppressTicks;
    private boolean fatalError;
    private boolean pendingGoalReset;
    private boolean suppressCancelHook;
    private int suppressApplyTicks;
    // true when the current speed source is the script's Baritone speed override rather than
    // Meteor's Speed module: the traversal controller then drives the horizontal vector directly at the script speed.
    private boolean scriptDirect;

    // yield-to-Baritone state (water / fall-flying / climbing / vehicle): never fight original
    // PathExecutor for PILLAR/water segments; re-engage only after safe ground ticks.
    private boolean yielding;
    private boolean reengagedFromYield;
    private String yieldReason = "";
    private int yieldSafeTicks;
    private int yieldTicks;
    private int yieldStartTick;
    private int yieldExecIndex = -1;
    private IPath yieldPathRef;
    private int localizeHint = -1;
    private static final int YIELD_SAFE_TICKS = 4;

    // off-route / knock-off / oscillation recovery
    private boolean suppressGoalHook;
    private String pendingFreshReplan;
    private int offRouteNearTicks;
    private final double[] posHistX = new double[POS_HIST];
    private final double[] posHistZ = new double[POS_HIST];
    private int posHistIdx;
    private int posHistCount;

    // loop / no-progress bounds
    private int partialEnds;
    private int freshPathsSinceGoal;
    private int identicalPathRepeats;
    private String lastPathSig = "";
    private int lastStartX, lastStartY, lastStartZ;
    private boolean haveLastStart;
    private boolean lastEndedShort;
    private boolean awaitingPartialContinuation;
    private double bestGoalDist = Double.MAX_VALUE;
    private int ticksSinceGoalProgress;
    private int baritoneRestarts;

    // per-tick decision state
    private double perTick;
    private double stepHeight;
    private double desiredHx, desiredHz, desiredMag;
    private boolean desiredJump;
    private int aimIdx = -1;
    private Mode mode = Mode.WAIT;
    private String modeNote = "";
    private float desiredYaw;
    private float desiredPitch;

    // observation / metrics
    private Vec3d prevPostPos;
    private int ticksSinceProgress;
    private int blockedTicks;
    private int airTicks;
    private int autoJumpTicks;
    private double nearestRouteDist;
    private double nearestRouteH;
    private double nearestRouteV;
    private int lastExecutorIndex = -1;
    private double lastSpeedDx, lastSpeedDz, lastSpeedScale, lastMoveY;
    private boolean lastSpeedMismatch;
    private int speedMismatchTicks;
    private int speedZeroTicks;

    // baritone settings saved/restored
    private boolean settingsSaved;
    private boolean settingsApplied;
    private boolean origAllowParkour;
    private boolean origAllowParkourAscend;
    private int origMaxFallHeightNoWater;

    // reflection for PathExecutor.current index (obfuscated field, stable public int field)
    private static Field executorIndexField;
    private static boolean executorIndexLookupFailed;

    private TraversalController() {
    }

    // ------------------------------------------------------------------
    // lifecycle / hooks
    // ------------------------------------------------------------------

    public synchronized void init() {
        if (initialized) return;
        initialized = true;
        mc = MeteorClient.mc;
        if (TraversalDebug.enabled()) {
            dbg.open();
            dbg.begin("session");
            dbg.kv("mod", "meteor-client-traversal");
            dbg.kv("debug", true);
            dbg.kv("overrideMode", EXPERIMENTAL_OVERRIDE ? "experimental_direct" : "throttle_only");
            dbg.end();
            dbg.info("controller initialized (debug telemetry enabled -> " + TraversalDebug.defaultFile()
                + ", Speed module=" + (EXPERIMENTAL_OVERRIDE ? "experimental-direct" : "throttle-only")
                + ", script-speed=direct)");
        }
        MeteorClient.EVENT_BUS.subscribe(this);
    }

    /** Called from the Baritone CustomGoalProcess mixin before a custom-goal plan is made. */
    public void onCustomGoalRequested(String goal) {
        if (suppressGoalHook) return;
        init();
        mc = MeteorClient.mc;
        pendingGoalReset = true;
        suppressApplyTicks = 0;
        parkourFallback = false;
        pendingFreshReplan = null;
        if (yielding) {
            // New goal while yielded: force fresh safe ticks and drop the old localisation hint.
            yieldSafeTicks = 0;
            yieldExecIndex = -1;
            yieldPathRef = null;
        }
        dbg.begin("custom_goal_request");
        dbg.kv("tick", tick);
        dbg.kv("goal", goal == null ? "" : goal);
        dbg.end();
        if (mc != null && mc.player != null) {
            Speed speed = speedModule();
            if (controlAvailable(speed)) {
                updatePerTick(speed);
                applyPlannerSettings(speed);
            }
        }
    }

    /**
     * Called from CustomGoalProcess.path() HEAD on every planning attempt (initial plan,
     * internal replan, parkour fallback). It deliberately does NOT touch per-goal state; it only
     * makes sure the planner settings match the current parkourFallback before Baritone plans.
     */
    public void onCustomGoalPlanning() {
        init();
        mc = MeteorClient.mc;
        dbg.begin("custom_goal_path");
        dbg.kv("tick", tick);
        dbg.kv("goal", goalKey);
        dbg.kv("parkourFallback", parkourFallback);
        dbg.end();
        if (mc != null && mc.player != null) {
            Speed speed = speedModule();
            if (controlAvailable(speed)) {
                updatePerTick(speed);
                applyPlannerSettings(speed);
            }
        }
    }

    @EventHandler
    private void onTickPre(TickEvent.Pre event) {
        tick++;
        decisionThisTick = false;
        delegateThisTick = false;
        try {
            preTick();
        } catch (Throwable t) {
            onError(t);
        }
    }

    @EventHandler
    private void onTickPost(TickEvent.Post event) {
        try {
            postTick();
        } catch (Throwable t) {
            onError(t);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    private void onPlayerMove(PlayerMoveEvent event) {
        if (event.type != MovementType.SELF || mc == null || mc.player == null) return;
        if (!engaged) return;
        try {
            applyMovement(event);
        } catch (Throwable t) {
            onError(t);
        }
    }

    private void preTick() {
        mc = MeteorClient.mc;
        if (mc == null || mc.player == null || mc.world == null) {
            restorePlannerSettings();
            if (engaged || yielding) deactivate("no_world");
            return;
        }
        if (pendingFreshReplan != null) {
            String reason = pendingFreshReplan;
            pendingFreshReplan = null;
            Speed sp = speedModule();
            if (mc.player.isDead() || !controlAvailable(sp)) {
                restorePlannerSettings();
                deactivate("speed_inactive");
                return;
            }
            updatePerTick(sp);
            performFreshReplan(reason);
            return;
        }
        Speed speed = speedModule();
        if (mc.player.isDead()) {
            restorePlannerSettings();
            if (engaged || yielding) deactivate("dead");
            return;
        }
        if (!controlAvailable(speed)) {
            restorePlannerSettings();
            if (engaged || yielding) deactivate("speed_inactive");
            return;
        }
        updatePerTick(speed);
        stepHeight = mc.player.getStepHeight();

        IBaritone bar = baritone();
        if (bar == null) {
            restorePlannerSettings();
            if (engaged || yielding) deactivate("no_baritone");
            return;
        }
        if (pendingGoalReset) {
            pendingGoalReset = false;
            resetGoalAttemptState();
        }
        Goal g = bar.getCustomGoalProcess().getGoal();
        if (g != null) {
            String key = g.toString();
            if (!key.equals(goalKey)) {
                boolean had = engaged || yielding;
                goalKey = key;
                goalObj = g;
                goalStartTick = tick;
                goalStartMillis = System.currentTimeMillis();
                resetGoalAttemptState();
                if (had) {
                    dbg.begin("goal_changed");
                    dbg.kv("tick", tick);
                    dbg.kv("goal", key);
                    dbg.end();
                }
                dbg.begin("goal");
                dbg.kv("goal", key);
                dbg.kv("tick", tick);
                dbg.kv("speed", perTick * 20.0);
                dbg.end();
            }
        } else {
            if (yielding) {
                if (goalObj != null && goalSatisfied()) {
                    logGoalReached();
                    exitYield("goal_reached");
                    deactivate("goal_reached");
                    return;
                }
                if (!goalReachedLogged) {
                    failShort("goal_cleared_short", "goal process ended before arrival while yielding (progress=" + progressNode + "/" + (route == null ? "?" : route.numNodes) + ")");
                }
                exitYield("goal_cleared_short");
                deactivate("goal_cleared_short");
                return;
            }
            if (engaged && !goalReachedLogged) {
                failShort("goal_cleared_short", "goal process ended before arrival (progress=" + progressNode + "/" + (route == null ? "?" : route.numNodes) + ")");
                deactivate("goal_cleared_short");
                return;
            }
            goalObj = null;
            if (!goalKey.isEmpty()) goalKey = "";
            if (engaged) {
                deactivate("goal_cleared");
                return;
            }
        }

        boolean blockedByPhysics = playerPhysicallyUncontrollable(speed);
        boolean speedOk = !blockedByPhysics;
        boolean customActive = g != null || bar.getCustomGoalProcess().isActive();
        IPathingBehavior pb = bar.getPathingBehavior();

        if (yielding) {
            // We handed execution to original Baritone (water / fall-flying / climbing / vehicle).
            // Do NOT touch keys or look while yielding; Baritone's PathExecutor owns them.
            if (goalObj != null && goalSatisfied()) {
                logGoalReached();
                exitYield("goal_reached");
                deactivate("goal_reached");
                return;
            }
            IPathExecutor cur = pb.getCurrent();
            if (cur != null) {
                IPath p = cur.getPath();
                int ei = safeGetExecutorIndex(cur);
                if (p != null && ei >= 0) {
                    yieldPathRef = p;
                    yieldExecIndex = ei;
                }
            }
            yieldTicks++;
            restorePlannerSettings();
            boolean safe = speedOk && mc.player.isOnGround()
                && !mc.player.isTouchingWater() && !mc.player.isInLava()
                && !currentExecutorIsVertical(bar);
            if (safe) yieldSafeTicks++;
            else yieldSafeTicks = 0;
            if (yieldSafeTicks >= YIELD_SAFE_TICKS) {
                exitYield("safe");
                // fall through to normal engagement on this tick
            } else {
                return;
            }
        }

        if (!speedOk) {
            if (customActive || engaged || goalObj != null) {
                enterYield(blockedByPhysics ? "physics" : "liquid");
                return;
            }
            restorePlannerSettings();
            if (engaged) deactivate("speed_inactive");
            return;
        }

        if (engaged || (customActive && !goalReachedLogged && tick > suppressApplyTicks)) applyPlannerSettings(speed);
        else restorePlannerSettings();

        // Clear movement keys at the start of the tick. If no executor tick happens this tick,
        // Speed sees no movement keys and produces a zero horizontal vector (no stale motion).
        // Click keys are left alone so ongoing break/place progress is not interrupted.
        if (engaged || reengagedFromYield) clearMoveKeys(bar);

        if (engaged) {
            if (suppressTicks > 0) suppressTicks--;
            if (!goalReachedLogged && goalSatisfied()) {
                logGoalReached();
                deactivate("goal_reached");
                return;
            }
            double gd = goalDistance();
            if (gd < bestGoalDist - 0.12) {
                bestGoalDist = gd;
                ticksSinceGoalProgress = 0;
                freshPathsSinceGoal = 0;
                partialEnds = 0;
            } else {
                ticksSinceGoalProgress++;
            }
            if (ticksSinceGoalProgress > GOAL_PROGRESS_TIMEOUT && !goalReachedLogged) {
                hardCancel("no_goal_progress", true);
                return;
            }
            IPathExecutor cur = pb.getCurrent();
            if (cur == null) {
                if (goalReachedLogged) return;
                if (!customActive) {
                    failShort("process_ended_short", "Baritone goal process ended before arrival");
                    deactivate("process_ended");
                    return;
                }
                waitTicks++;
                if (waitTicks > WAIT_PATH_TIMEOUT && replanPending == 0) {
                    hardCancel("plan_wait_timeout", true);
                    return;
                }
            } else {
                waitTicks = 0;
            }
        }
    }

    private void postTick() {
        mc = MeteorClient.mc;
        if (mc == null || mc.player == null || mc.world == null) return;
        ClientPlayerEntity p = mc.player;
        if (!engaged) {
            prevPostPos = null;
            return;
        }
        if (pendingFreshReplan != null) {
            prevPostPos = null;
            return;
        }
        boolean moved = decisionThisTick;
        if (!moved && !delegateThisTick) {
            IBaritone bar = baritone();
            if (bar != null) bar.getInputOverrideHandler().clearAllKeys();
            desiredHx = desiredHz = desiredMag = 0;
            desiredJump = false;
        }

        Vec3d pos = p.getPos();
        if (prevPostPos == null) prevPostPos = pos;
        double actualDx = pos.x - prevPostPos.x;
        double actualDz = pos.z - prevPostPos.z;
        double actualH = Math.hypot(actualDx, actualDz);

        if (route != null && progressNode > lastPostProgress) {
            lastPostProgress = progressNode;
            ticksSinceProgress = 0;
            blockedTicks = 0;
        } else {
            ticksSinceProgress++;
        }
        if (decisionThisTick && desiredMag > 0.06 && !delegateThisTick && p.isOnGround()) {
            if (actualH < Math.min(0.12, desiredMag * 0.3)) blockedTicks++;
            else if (actualH > desiredMag * 0.45) blockedTicks = 0;
        } else if (!p.isOnGround() || desiredMag <= 0.02) {
            blockedTicks = 0;
        }
        if (!p.isOnGround()) airTicks++;
        else airTicks = 0;
        if (autoJumpTicks > 0) autoJumpTicks--;
        if (speedMismatchTicks > 0) speedMismatchTicks--;
        if (speedZeroTicks > 0) speedZeroTicks--;

        if (route != null) computeNearestRouteDist(pos);

        // telemetry tick
        if (TraversalDebug.enabled() && dbg.isOpen()) {
            dbg.begin("tick");
            dbg.kv("tick", tick);
            dbg.kv("pathId", pathId);
            dbg.kv("x", pos.x);
            dbg.kv("y", pos.y);
            dbg.kv("z", pos.z);
            Vec3d v = p.getVelocity();
            dbg.kv("vx", v.x);
            dbg.kv("vy", v.y);
            dbg.kv("vz", v.z);
            dbg.kv("yaw", p.getYaw());
            dbg.kv("pitch", p.getPitch());
            dbg.kv("onGround", p.isOnGround());
            dbg.kv("progress", progressNode);
            dbg.kv("segs", route == null ? 0 : route.numSegs);
            int si = Math.min(progressNode, Math.max(0, route == null ? 0 : route.numSegs - 1));
            dbg.kv("seg", route == null ? -1 : si);
            dbg.kv("kind", route != null && route.numSegs > 0 ? route.segs.get(si).kind.name() : "NONE");
            dbg.kv("aim", aimIdx);
            dbg.kv("mode", mode.name());
            dbg.kv("control", scriptDirect ? "script" : "speed");
            dbg.kv("note", modeNote);
            dbg.kv("desDx", desiredHx);
            dbg.kv("desDz", desiredHz);
            dbg.kv("desMag", desiredMag);
            dbg.kv("jump", desiredJump);
            dbg.kv("actDx", actualDx);
            dbg.kv("actDz", actualDz);
            dbg.kv("nearest", nearestRouteDist);
            dbg.kv("nearH", nearestRouteH);
            dbg.kv("nearV", nearestRouteV);
            dbg.kv("execIdx", lastExecutorIndex);
            dbg.kv("replans", replansForGoal);
            dbg.kv("stuck", ticksSinceProgress);
            dbg.kv("blocked", blockedTicks);
            dbg.kv("restarts", freshPathsSinceGoal);
            dbg.kv("samePath", identicalPathRepeats);
            dbg.kv("goalDist", goalDistance());
            dbg.kv("moveY", lastMoveY);
            dbg.kv("speedDx", lastSpeedDx);
            dbg.kv("speedDz", lastSpeedDz);
            dbg.kv("brake", lastSpeedScale);
            dbg.kv("speedMismatch", lastSpeedMismatch);
            dbg.kv("pathTicks", ticksInPath);
            dbg.end();
        }

        if (goalSatisfied() && !goalReachedLogged) {
            logGoalReached();
            deactivate("goal_reached");
            return;
        }

        // Teleport / knock-off: a single-tick displacement far beyond what Speed+vanilla physics
        // can produce, or a vertical jump >2 blocks. Do not chase the old path: replan fresh from
        // the player's current position immediately (no 31-tick stall).
        if (route != null) {
            double jumpH = Math.hypot(actualDx, actualDz);
            double jumpY = Math.abs(pos.y - (prevPostPos == null ? pos.y : prevPostPos.y));
            if (jumpH > Math.max(2.2, perTick * 1.8) || jumpY > 1.6) {
                dbg.begin("knockoff");
                dbg.kv("tick", tick);
                dbg.kv("jumpH", jumpH);
                dbg.kv("jumpY", jumpY);
                dbg.kv("nearest", nearestRouteDist);
                dbg.kv("progress", progressNode);
                dbg.end();
                prevPostPos = pos;
                freshReplan("knockoff");
                return;
            }
        }
        prevPostPos = pos;
        pushPosHistory(pos);

        if (!decisionThisTick && !delegateThisTick) {
            if (waitTicks > WAIT_PATH_TIMEOUT && replanPending == 0) {
                hardCancel("plan_wait_timeout", true);
                return;
            }
            if (waitTicks > 0 && waitTicks % 40 == 0) {
                dbg.event("waiting", "tick", tick, "waitTicks", waitTicks);
            }
            return;
        }

        if (delegateSeg >= 0) {
            int limit = delegateIsBreakPlace ? DELEGATE_BREAK_TIMEOUT : DELEGATE_SPECIAL_TIMEOUT;
            if (delegateTicks > limit && progressNode <= delegateSeg) {
                dbg.event("delegate_timeout", "seg", delegateSeg, "delegateTicks", delegateTicks);
                endDelegate();
                freshReplan("delegate_timeout");
            }
            return;
        }

        if (p.isOnGround() && nearestRouteDist > OFF_ROUTE_DIST && route != null) {
            offRouteTicks++;
            if (offRouteTicks == OFF_ROUTE_TICKS) {
                dbg.begin("off_route");
                dbg.kv("tick", tick);
                dbg.kv("nearest", nearestRouteDist);
                dbg.kv("progress", progressNode);
                dbg.end();
                freshReplan("off_route");
                return;
            }
        } else if (nearestRouteDist <= OFF_ROUTE_DIST) {
            offRouteTicks = 0;
        }

        // ---- earlier recovery for knock-off / off-route / zero-motion / oscillation ----
        if (route != null && delegateSeg < 0 && mode == Mode.NORMAL && p.isOnGround() && decisionThisTick) {
            if (nearestRouteDist > OFF_ROUTE_NEAR_DIST) offRouteNearTicks++;
            else offRouteNearTicks = Math.max(0, offRouteNearTicks - 1);
            if (offRouteNearTicks >= OFF_ROUTE_NEAR_TICKS) {
                dbg.begin("off_route_near");
                dbg.kv("tick", tick);
                dbg.kv("nearest", nearestRouteDist);
                dbg.kv("nearH", nearestRouteH);
                dbg.kv("nearV", nearestRouteV);
                dbg.kv("progress", progressNode);
                dbg.end();
                freshReplan("off_route_near");
                return;
            }
            // Only when off the route (nearest > EDGE_NEAR_DIST = 0.85; max block-edge support distance is 0.8): landing/air-steering can have
            // desMag=0 for several ticks while the player drops onto a FALL/DESCEND landing.
            if (nearestRouteDist > EDGE_NEAR_DIST && ticksSinceProgress >= ZERO_MOTION_TICKS && desiredMag <= 0.05) {
                dbg.begin("zero_motion");
                dbg.kv("tick", tick);
                dbg.kv("nearest", nearestRouteDist);
                dbg.kv("progress", progressNode);
                dbg.kv("ticksSinceProgress", ticksSinceProgress);
                dbg.end();
                freshReplan("zero_motion");
                return;
            }
            if (nearestRouteDist > EDGE_NEAR_DIST && ticksSinceProgress >= OSC_WINDOW && posHistCount >= OSC_WINDOW + 1) {
                double oldX = posHistX[(posHistIdx - 1 - OSC_WINDOW + POS_HIST * 4) % POS_HIST];
                double oldZ = posHistZ[(posHistIdx - 1 - OSC_WINDOW + POS_HIST * 4) % POS_HIST];
                double net = Math.hypot(pos.x - oldX, pos.z - oldZ);
                if (net < OSC_NET_DIST) {
                    dbg.begin("oscillation");
                    dbg.kv("tick", tick);
                    dbg.kv("net", net);
                    dbg.kv("nearest", nearestRouteDist);
                    dbg.kv("progress", progressNode);
                    dbg.kv("ticksSinceProgress", ticksSinceProgress);
                    dbg.end();
                    freshReplan("oscillation");
                    return;
                }
            }
        } else {
            offRouteNearTicks = 0;
        }

        if (ticksSinceProgress > STUCK_TICKS && route != null && progressNode < route.numNodes - 1) {
            dbg.begin("stuck");
            dbg.kv("tick", tick);
            dbg.kv("progress", progressNode);
            dbg.kv("nearest", nearestRouteDist);
            dbg.kv("blocked", blockedTicks);
            dbg.kv("ticksSinceProgress", ticksSinceProgress);
            dbg.kv("onGround", p.isOnGround());
            dbg.kv("mode", mode.name());
            dbg.end();
            stuckRecoveries++;
            ticksSinceProgress = 0;
            if (stuckRecoveries > STUCK_RECOVER_LIMIT || replansForGoal >= MAX_REPLANS_PER_GOAL) {
                hardCancel("stuck_limit", true);
            } else if (blockedTicks >= 2 && p.isOnGround() && route.segmentNeedsDelegate(progressNode)) {
                requestReplan("stuck_delegate");
            } else if (p.isOnGround() && nearestRouteDist > 1.2) {
                freshReplan("stuck_off_path");
            } else {
                autoJumpTicks = 6;
                requestReplan("stuck");
            }
        }
    }

    // ------------------------------------------------------------------
    // Baritone PathExecutor hook
    // ------------------------------------------------------------------

    /**
     * Called from PathExecutorSpeedMixin at the head of PathExecutor's tick.
     * Returns null when the controller is inactive and original Baritone execution should run.
     * Otherwise returns the "safe to cancel" boolean for PathingBehavior.
     */
    public Boolean onExecutorTick(IPathExecutor exec) {
        init();
        if (fatalError) return null;
        mc = MeteorClient.mc;
        if (mc == null || mc.player == null || mc.world == null) return null;
        if (yielding) {
            // Original PathExecutor is executing; only record where it is so re-engagement can
            // localize to the executor index instead of restarting at node 0.
            captureYieldExecutor(exec);
            return null;
        }
        Speed speed = speedModule();
        if (!speedControls(speed)) {
            IBaritone b = baritone();
            boolean phys = mc.player != null && !mc.player.isDead() && controlAvailable(speed)
                && playerPhysicallyUncontrollable(speed);
            if (phys && (engaged || (b != null && isCustomGoalInControl(b)))) {
                enterYield("physics");
            } else {
                restorePlannerSettings();
                if (engaged) deactivate("speed_inactive");
            }
            return null;
        }
        if (suppressTicks > 0) return null;
        updatePerTick(speed);
        stepHeight = mc.player.getStepHeight();

        IBaritone bar = baritone();
        if (bar == null) return null;
        IPath path = exec.getPath();
        if (path == null) return null;
        if (!isCustomGoalInControl(bar)) {
            if (engaged) deactivate("non_custom_process");
            return null;
        }
        if (exec != bar.getPathingBehavior().getCurrent()) return null;

        if (goalObj == null) {
            Goal cg = bar.getCustomGoalProcess().getGoal();
            if (cg != null) {
                goalObj = cg;
                goalKey = cg.toString();
                goalStartTick = tick;
                goalStartMillis = System.currentTimeMillis();
            }
        }
        if (pendingGoalReset) {
            pendingGoalReset = false;
            resetGoalAttemptState();
        }
        engaged = true;
        executor = exec;
        try {
            applyPlannerSettings(speed);
            if (reengagedFromYield) {
                reengagedFromYield = false;
                int hint = (yieldPathRef == path) ? yieldExecIndex : -1;
                yieldPathRef = null;
                yieldExecIndex = -1;
                if (route != null && routePath == path && !routeOverridden) {
                    resyncProgressFromExec(exec, hint);
                } else {
                    localizeHint = hint;
                }
            }
            if (route == null || routePath != path) {
                switchPath(exec, path, bar);
            }
            if (!engaged || route == null) {
                decisionThisTick = true;
                decisionTick = tick;
                return Boolean.TRUE;
            }
            follow(exec, path, bar);
            decisionThisTick = true;
            decisionTick = tick;
            lastExecutorIndex = safeGetExecutorIndex(exec);
            return Boolean.TRUE;
        } catch (Throwable t) {
            onError(t);
            return null;
        }
    }

    public void onExternalCancel(String reason) {
        if (!initialized || suppressCancelHook) return;
        if (engaged || yielding) {
            totalCancels++;
            dbg.begin("cancel");
            dbg.kv("tick", tick);
            dbg.kv("reason", "external:" + reason);
            dbg.kv("pathId", pathId);
            dbg.kv("progress", progressNode);
            dbg.end();
            deactivate("external:" + reason);
        }
    }

    public void onError(Throwable t) {
        if (!initialized) return;
        try {
            dbg.begin("error");
            dbg.kv("tick", tick);
            dbg.kv("error", t.getClass().getSimpleName() + ": " + t.getMessage());
            dbg.end();
            MeteorClient.LOG.error("[Traversal] controller error", t);
        } catch (Throwable ignored) {
        }
        try {
            IBaritone bar = baritone();
            if (bar != null) bar.getInputOverrideHandler().clearAllKeys();
        } catch (Throwable ignored) {
        }
        engaged = false;
        yielding = false;
        pendingFreshReplan = null;
        reengagedFromYield = false;
        yieldSafeTicks = 0;
        yieldPathRef = null;
        yieldExecIndex = -1;
        localizeHint = -1;
        route = null;
        routePath = null;
        executor = null;
        delegateSeg = -1;
        desiredHx = desiredHz = desiredMag = 0;
        suppressTicks = 20;
        restorePlannerSettings();
    }

    // ------------------------------------------------------------------
    // goal helpers
    // ------------------------------------------------------------------

    private boolean goalSatisfied() {
        // Match Baritone's own goal semantics exactly (Goal.isInGoal(playerFeet())); do NOT add
        // stricter conditions or Baritone's CustomGoalProcess can clear the goal first and we
        // would race it (e.g. falling into a goal block). GoalBlock => exact feet block match.
        return goalObj != null && mc != null && mc.player != null && goalObj.isInGoal(feet());
    }

    private boolean isGoalNode(TraversalRoute.Node nd) {
        return goalObj != null && nd != null && goalObj.isInGoal(nd.x, nd.y, nd.z);
    }

    private double goalDistance() {
        if (goalObj == null || mc == null || mc.player == null) return Double.MAX_VALUE;
        ClientPlayerEntity p = mc.player;
        if (goalObj instanceof GoalBlock gb) {
            return Math.sqrt(sq(p.getX() - (gb.x + 0.5)) + sq(p.getY() - gb.y) + sq(p.getZ() - (gb.z + 0.5)));
        }
        return goalObj.heuristic(feet().x, feet().y, feet().z);
    }

    private static double sq(double x) {
        return x * x;
    }

    /**
     * True when the player's feet are at the block's feet level and the 0.6-wide player box
     * overlaps the block's horizontal footprint (blockCoord-0.3 .. blockCoord+1.3). A player
     * standing on a block edge can be floor-shifted into a neighboring column; this check is the
     * physical support condition, not floor(player).
     */
    private static boolean supportedOnBlock(ClientPlayerEntity p, int bx, int by, int bz) {
        double x = p.getX(), z = p.getZ();
        return Math.abs(p.getY() - by) <= 0.65
            && x > bx + EDGE_LOW + EDGE_OVERLAP_EPS && x < bx + EDGE_HIGH - EDGE_OVERLAP_EPS
            && z > bz + EDGE_LOW + EDGE_OVERLAP_EPS && z < bz + EDGE_HIGH - EDGE_OVERLAP_EPS;
    }

    static float yawTo(double dx, double dz) {
        if (Math.abs(dx) < 1e-9 && Math.abs(dz) < 1e-9) return 0f;
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    static float pitchTo(double targetY, double px, double py, double pz, double horizontal) {
        double eyeY = py + 1.62;
        double p = Math.toDegrees(Math.atan2(eyeY - targetY, Math.max(0.001, horizontal)));
        if (p > 80) p = 80;
        if (p < -80) p = -80;
        return (float) p;
    }

    private void resetGoalAttemptState() {
        replansForGoal = 0;
        stuckRecoveries = 0;
        partialEnds = 0;
        freshPathsSinceGoal = 0;
        identicalPathRepeats = 0;
        lastPathSig = "";
        haveLastStart = false;
        lastEndedShort = false;
        awaitingPartialContinuation = false;
        bestGoalDist = Double.MAX_VALUE;
        ticksSinceGoalProgress = 0;
        offRouteTicks = 0;
        offRouteNearTicks = 0;
        waitTicks = 0;
        parkourFallback = false;
        goalReachedLogged = false;
        resetPosHistory();
    }

    // ------------------------------------------------------------------
    // path switching / localisation
    // ------------------------------------------------------------------

    private String pathSig(TraversalRoute r) {
        TraversalRoute.Node a = r.nodes.get(0);
        TraversalRoute.Node b = r.nodes.get(r.numNodes - 1);
        return a.x + "," + a.y + "," + a.z + "->" + b.x + "," + b.y + "," + b.z + ":" + r.kindsString() + ":" + String.format(Locale.ROOT, "%.2f", r.pathLength());
    }

    private void switchPath(IPathExecutor exec, IPath path, IBaritone bar) {
        boolean wasReplan = replanPending > 0;
        replanPending = 0;
        TraversalRoute oldRoute = this.route;
        int oldProgress = progressNode;
        boolean oldActive = engaged && oldRoute != null && oldProgress < oldRoute.numNodes - 1;

        currentPathLen = path.movements().size();

        TraversalRoute base = TraversalRoute.from(path);
        base.analyze(mc, stepHeight, perTick);
        boolean origEndsInGoal = goalEndsInGoal(base);

        // ---- reject stale old-start paths (teleport/knock-off/stale plan-ahead) ----
        // Yield re-engagement supplies an executor-index hint and is allowed to have a far start.
        if (base.numNodes > 0 && localizeHint < 0 && !goalSatisfied()) {
            double ds = startDistToPlayer(base.nodes.get(0));
            if (ds > PATH_START_FAR_DIST) {
                dbg.begin("path_start_far");
                dbg.kv("tick", tick);
                dbg.kv("src", base.nodes.get(0).x + "," + base.nodes.get(0).y + "," + base.nodes.get(0).z);
                dbg.kv("dist", ds);
                dbg.kv("progress", progressNode);
                dbg.kv("replans", replansForGoal);
                dbg.end();
                freshReplan("path_start_far");
                return;
            }
        }

        // ---- loop / restart detection for fresh Baritone paths ----
        if (!wasReplan) {
            String sig = pathSig(base);
            ClientPlayerEntity p = mc.player;
            int fx = (int) Math.floor(p.getX()), fy = (int) Math.floor(p.getY()), fz = (int) Math.floor(p.getZ());
            boolean same = sig.equals(lastPathSig) && haveLastStart && fx == lastStartX && fy == lastStartY && fz == lastStartZ;
            if (same) identicalPathRepeats++;
            else identicalPathRepeats = 0;
            lastPathSig = sig;
            lastStartX = fx;
            lastStartY = fy;
            lastStartZ = fz;
            haveLastStart = true;
            freshPathsSinceGoal++;
            if (engaged && oldRoute != null) baritoneRestarts++;
            if (identicalPathRepeats >= MAX_IDENTICAL_PATHS) {
                failShort("repath_loop", "identical path restarted " + (identicalPathRepeats + 1) + "x from same block: " + sig);
                hardCancel("repath_loop", true);
                return;
            }
            if (freshPathsSinceGoal > MAX_FRESH_PATHS) {
                failShort("too_many_paths", "Baritone restarted " + freshPathsSinceGoal + " paths for this goal without progressing");
                hardCancel("too_many_paths", true);
                return;
            }
        }

        // ---- speed-aware jump fallback for pit/dead-end paths ----
        TraversalRoute effective = base;
        TraversalJump.Override ov = null;
        if (!origEndsInGoal && goalObj instanceof GoalBlock gb && !goalSatisfied()) {
            ov = TraversalJump.tryOverride(base, gb, mc, perTick);
            if (ov != null) {
                effective = ov.route;
                effective.analyze(mc, stepHeight, perTick);
            }
        }

        this.route = effective;
        this.routePath = path;
        this.routeOverridden = ov != null;
        this.pathEndsInGoal = goalEndsInGoal(effective);
        pathId++;
        ticksInPath = 0;
        lastAnalysisNode = -1;
        delegateSeg = -1;
        delegateTicks = 0;
        ticksSinceProgress = 0;
        blockedTicks = 0;
        offRouteTicks = 0;
        autoJumpTicks = 0;
        awaitingPartialContinuation = false;
        localizeWithCarry(wasReplan ? null : oldRoute, oldProgress);
        lastPostProgress = progressNode;
        prevPostPos = mc.player.getPos();
        resetPosHistory();
        offRouteNearTicks = 0;

        if (ov != null) {
            TraversalRoute.Node s = base.nodes.get(ov.takeoffNode);
            dbg.begin("jump_fallback");
            dbg.kv("tick", tick);
            dbg.kv("pathId", pathId);
            dbg.kv("takeoff", s.x + "," + s.y + "," + s.z);
            dbg.kv("landing", ov.landingX + "," + ov.landingY + "," + ov.landingZ);
            dbg.kv("directGoal", ov.directGoal);
            dbg.kv("support", ov.support);
            dbg.kv("maxAir", ov.maxAir);
            dbg.kv("remaining", ov.remaining);
            dbg.end();
        }

        if (TraversalDebug.enabled()) {
            dbg.begin("path_start");
            dbg.kv("tick", tick);
            dbg.kv("pathId", pathId);
            dbg.kv("replan", wasReplan);
            dbg.kv("goal", goalKey);
            dbg.kv("speed", perTick * 20.0);
            dbg.kv("stepHeight", stepHeight);
            dbg.kv("src", effective.numNodes > 0 ? effective.nodes.get(0).x + "," + effective.nodes.get(0).y + "," + effective.nodes.get(0).z : "");
            dbg.kv("dest", effective.numNodes > 0 ? effective.nodes.get(effective.numNodes - 1).x + "," + effective.nodes.get(effective.numNodes - 1).y + "," + effective.nodes.get(effective.numNodes - 1).z : "");
            dbg.kv("numNodes", effective.numNodes);
            dbg.kv("numSegs", effective.numSegs);
            dbg.kv("length", effective.pathLength());
            dbg.kv("startProgress", progressNode);
            dbg.kv("parkourFallback", parkourFallback);
            dbg.kv("pathEndsInGoal", pathEndsInGoal);
            dbg.kv("origEndsInGoal", origEndsInGoal);
            dbg.kv("overridden", ov != null);
            dbg.kv("baritoneDest", base.numNodes > 0 ? base.nodes.get(base.numNodes - 1).x + "," + base.nodes.get(base.numNodes - 1).y + "," + base.nodes.get(base.numNodes - 1).z : "");
            dbg.raw("positions", effective.positionsJson());
            dbg.raw("moves", effective.movesJson());
            dbg.raw("flags", effective.flagsJson());
            dbg.raw("critical", effective.criticalJson());
            if (ov != null) dbg.raw("baritone_positions", base.positionsJson());
            dbg.end();
            String msg = (wasReplan ? "replanned" : "following") + " path " + pathId + " len=" + effective.numSegs
                + " kinds=" + effective.kindsString();
            if (ov != null) msg += " [jump-fallback " + (ov.directGoal ? "to-goal" : "to-landing") + "]";
            else if (!origEndsInGoal) msg += " [baritone path ends short of goal]";
            dbg.info(msg);
        }
        setExecutorIndex(exec, progressNode);
    }

    private boolean goalEndsInGoal(TraversalRoute r) {
        if (goalObj == null || r == null || r.numNodes == 0) return false;
        TraversalRoute.Node last = r.nodes.get(r.numNodes - 1);
        return goalObj.isInGoal(last.x, last.y, last.z);
    }

    private void localizeWithCarry(TraversalRoute oldRoute, int oldProgress) {
        int n = route.numNodes;
        if (n == 0) {
            progressNode = 0;
            return;
        }
        int start = 0;
        if (localizeHint >= 0) {
            // Re-engagement after yield: trust Baritone executor index (or nearest fallback).
            start = Math.max(0, Math.min(localizeHint, n - 1));
            localizeHint = -1;
        } else {
            // Replans/off-route/teleports: anchor to the PLAYER, never to the old route node.
            // If the path starts near the player, node 0 is the start; otherwise (stale old-start
            // path or spliced plan-ahead path) start at the node nearest the player.
            double ds = startDistToPlayer(route.nodes.get(0));
            if (ds > 1.8) start = nearestNodeIndexToPlayer();
        }
        progressNode = Math.max(0, Math.min(start, n - 1));
        int guard = 0;
        while (progressNode < n - 1 && nodeReached(progressNode + 1) && guard++ < 10) {
            progressNode++;
        }
    }

    private double startDistToPlayer(TraversalRoute.Node nd) {
        ClientPlayerEntity p = mc.player;
        double hd = Math.hypot(p.getX() - nd.cx, p.getZ() - nd.cz);
        double vs = Math.max(0.0, Math.abs(p.getY() - nd.y) - 1.0);
        return Math.hypot(hd, vs);
    }

    private int nearestNodeIndexToPlayer() {
        if (route == null || route.numNodes == 0) return 0;
        ClientPlayerEntity p = mc.player;
        int best = 0;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < route.numNodes; i++) {
            TraversalRoute.Node nd = route.nodes.get(i);
            double hd = Math.hypot(p.getX() - nd.cx, p.getZ() - nd.cz);
            double dy = Math.abs(p.getY() - nd.y);
            double d = Math.hypot(hd, Math.max(0.0, dy - 1.0));
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------
    // progress
    // ------------------------------------------------------------------

    private void updateProgress() {
        if (route == null) return;
        int n = route.numNodes;
        int guard = 0;
        while (progressNode < n - 1 && nodeReached(progressNode + 1) && guard++ < 10) {
            progressNode++;
        }
    }

    private double[] horizontalPass(TraversalRoute.Seg in, TraversalRoute.Node nd, double px, double pz) {
        if (in == null) return new double[]{-99, 99};
        TraversalRoute.Node prev = route.nodes.get(in.srcIdx);
        double ux = nd.cx - prev.cx;
        double uz = nd.cz - prev.cz;
        double ul = Math.hypot(ux, uz);
        if (ul < 1e-6) return new double[]{-99, 99};
        ux /= ul;
        uz /= ul;
        double rx = px - nd.cx;
        double rz = pz - nd.cz;
        return new double[]{rx * ux + rz * uz, Math.abs(rx * (-uz) + rz * ux)};
    }

    private boolean nodeReached(int idx) {
        if (route == null || idx < 0 || idx >= route.numNodes) return false;
        TraversalRoute.Node nd = route.nodes.get(idx);
        ClientPlayerEntity p = mc.player;
        double px = p.getX(), py = p.getY(), pz = p.getZ();
        double hd = Math.hypot(px - nd.cx, pz - nd.cz);
        double dy = py - nd.y;
        boolean onGround = p.isOnGround();
        boolean finalNode = idx == route.numNodes - 1;
        boolean goalNode = isGoalNode(nd);

        // Final goal node: only the actual, on-ground Baritone goal counts. No proximity shortcut.
        if (finalNode && goalNode) {
            return goalSatisfied();
        }

        TraversalRoute.Seg in = idx > 0 ? route.segs.get(idx - 1) : null;
        TraversalRoute.Kind k = in != null ? in.kind : null;
        boolean landing = k == TraversalRoute.Kind.FALL || k == TraversalRoute.Kind.PARKOUR
            || k == TraversalRoute.Kind.PILLAR || k == TraversalRoute.Kind.DOWNWARD || k == TraversalRoute.Kind.DESCEND;
        int fx = (int) Math.floor(px), fy = (int) Math.floor(py), fz = (int) Math.floor(pz);

        if (landing) {
            // Must actually be on the ground at the destination level (or have landed past it).
            if (onGround && Math.abs(dy) <= 0.65 && (hd <= 0.9 || supportedOnBlock(p, nd.x, nd.y, nd.z))) return true;
            if (in != null && (in.dx != 0 || in.dz != 0)) {
                double[] pl = horizontalPass(in, nd, px, pz);
                double along = pl[0], lateral = pl[1];
                if (k == TraversalRoute.Kind.DESCEND && !onGround) {
                    // flying above a descending stair on the way to a lower target
                    if (py > nd.y + 0.3 && along >= 0.3 && lateral <= 0.65) return true;
                }
                // landed past the node at the same/lower level
                if (onGround && along >= 0.25 && lateral <= 0.65 && dy <= 0.65 && dy >= -1.2) return true;
            }
            return false;
        }

        // Normal ground node
        if (fx == nd.x && fy == nd.y && fz == nd.z) return true;
        if (onGround && supportedOnBlock(p, nd.x, nd.y, nd.z)) return true;
        if (hd <= CAPTURE_RADIUS && Math.abs(dy) <= 0.8) return true;
        if (in != null && (in.dx != 0 || in.dz != 0)) {
            double[] pl = horizontalPass(in, nd, px, pz);
            // Upper slack allows skipping an intermediate stair block when a fast step-up lands on
            // the next step above (e.g. 1.5 blocks + 1 y in one tick at 30 b/s).
            if (pl[0] >= -0.05 && pl[1] <= 0.72 && dy >= -0.9 && dy <= 1.25) return true;
            // Overshooting a step/drop at high speed can leave the player past several flat
            // continuation nodes while still >1.25 above them and falling. If progress does not
            // advance, the next aim falls back to a node behind the player and reverses for a tick
            // (edge jitter on descending stairs). Skipping past non-critical flat nodes while
            // falling fixes the stale target; turns/specials/landing still require the normal rules.
            if (!goalNode && !onGround && p.getVelocity().y <= 0.05
                && pl[0] >= 0.25 && pl[1] <= 0.72 && dy > 1.25 && dy <= 2.6
                && !route.isCritical(idx) && !route.segs.get(idx).special) {
                return true;
            }
        }
        return false;
    }

    private boolean atSrcCenter(int segIdx) {
        if (route == null || segIdx < 0 || segIdx >= route.numSegs) return false;
        TraversalRoute.Node src = route.nodes.get(segIdx);
        ClientPlayerEntity p = mc.player;
        double hd = Math.hypot(p.getX() - src.cx, p.getZ() - src.cz);
        return p.isOnGround() && hd <= 0.55 && Math.abs(p.getY() - src.y) <= 0.65;
    }

    private boolean headroomForJump() {
        ClientPlayerEntity p = mc.player;
        int fx = (int) Math.floor(p.getX());
        int fy = (int) Math.floor(p.getY());
        int fz = (int) Math.floor(p.getZ());
        return TraversalRoute.passable(mc, fx, fy + 2, fz);
    }

    // ------------------------------------------------------------------
    // main follower tick
    // ------------------------------------------------------------------

    private void follow(IPathExecutor exec, IPath path, IBaritone bar) {
        ClientPlayerEntity p = mc.player;
        ticksInPath++;
        modeNote = "";
        mode = Mode.NORMAL;
        desiredJump = false;
        desiredMag = 0;
        desiredHx = desiredHz = 0;
        autoJumpTicks = Math.max(0, autoJumpTicks - 1);

        updateProgress();
        int n = route.numNodes;
        if (n == 0 || progressNode >= n - 1) {
            completeCurrentPath(exec, path, bar);
            return;
        }
        int segIdx = progressNode;
        TraversalRoute.Seg seg = route.segs.get(segIdx);
        TraversalRoute.Node srcNode = route.nodes.get(segIdx);

        if (progressNode != lastAnalysisNode || ticksInPath % 6 == 0) {
            lastAnalysisNode = progressNode;
            route.analyze(mc, stepHeight, perTick);
        }

        if (delegateSeg >= 0 && progressNode > delegateSeg) {
            endDelegate();
        }

        if (route.segmentNeedsDelegate(segIdx) && (delegateSeg == segIdx || atSrcCenter(segIdx))) {
            doDelegate(exec, path, segIdx, seg);
            return;
        }

        double px = p.getX(), py = p.getY(), pz = p.getZ();
        boolean onGround = p.isOnGround();
        int nextCrit = route.nextCritical(progressNode);

        if (route.segmentNeedsDelegate(segIdx) && !atSrcCenter(segIdx)) {
            aimIdx = segIdx;
            TraversalRoute.Node aim = srcNode;
            double dx = aim.cx - px, dz = aim.cz - pz;
            double d = Math.hypot(dx, dz);
            if (d > 0.05) setAimMotion(dx, dz, Math.min(perTick, d), false);
            else setAimMotion(0, 0, 0, false);
            desiredYaw = yawTo(dx, dz);
            setNormalInputs(bar, desiredMag > 0.001, false);
            updateLook(bar, desiredYaw, pitchTo(aim.cy, px, py, pz, Math.max(0.001, d)));
            setExecutorIndex(exec, progressNode);
            return;
        }

        // ---- PARKOUR (jump across a gap, native or synthetic) ----
        if (seg.kind == TraversalRoute.Kind.PARKOUR) {
            mode = Mode.PARKOUR;
            TraversalRoute.Node landing = route.nodes.get(segIdx + 1);
            double dx = landing.cx - px, dz = landing.cz - pz;
            double d = Math.hypot(dx, dz);
            int dy = landing.y - srcNode.y;
            int airTicks = TraversalJump.airTicksFor(dy);
            double maxAir = perTick * airTicks;
            double ux = d > 1e-6 ? dx / d : 0;
            double uz = d > 1e-6 ? dz / d : 0;
            double sup = TraversalJump.supportDistance(mc, srcNode, ux, uz, 0.9);
            double proj = (px - srcNode.cx) * ux + (pz - srcNode.cz) * uz;
            double canWalk = Math.max(0.0, sup - proj);
            double remaining = d - canWalk - TraversalJump.LANDING_SLACK;
            boolean feasible = remaining <= maxAir * 0.98 + 0.02;
            if (!feasible) {
                if (seg.synthetic) {
                    dbg.begin("jump_fallback_infeasible");
                    dbg.kv("tick", tick);
                    dbg.kv("d", d);
                    dbg.kv("support", sup);
                    dbg.kv("maxAir", maxAir);
                    dbg.kv("remaining", remaining);
                    dbg.end();
                    freshReplan("jump_override_infeasible");
                    return;
                }
                if (!parkourFallback) {
                    dbg.begin("parkour_infeasible");
                    dbg.kv("tick", tick);
                    dbg.kv("progress", progressNode);
                    dbg.kv("distance", d);
                    dbg.kv("support", sup);
                    dbg.kv("maxAir", maxAir);
                    dbg.kv("remaining", remaining);
                    dbg.kv("perTick", perTick);
                    dbg.end();
                    parkourFallback = true;
                    applyPlannerSettings(speedModule());
                    endDelegate();
                    freshReplan("parkour_infeasible");
                    return;
                }
                // Fallback already active and Baritone still produced an infeasible native
                // PARKOUR (e.g. a stale plan): NEVER attempt the jump. Stay at the take-off
                // edge and ask Baritone to replan with allowParkour=false (place/bridge, or a
                // clean failure via the loop bounds).
                dbg.begin("parkour_infeasible_persistent");
                dbg.kv("tick", tick);
                dbg.kv("progress", progressNode);
                dbg.kv("distance", d);
                dbg.kv("support", sup);
                dbg.kv("maxAir", maxAir);
                dbg.kv("remaining", remaining);
                dbg.kv("perTick", perTick);
                dbg.end();
                desiredHx = desiredHz = desiredMag = 0;
                desiredJump = false;
                setNormalInputs(bar, false, false);
                setExecutorIndex(exec, progressNode);
                freshReplan("parkour_infeasible_persistent");
                return;
            }
            boolean jump = false;
            double m;
            if (onGround) {
                boolean canReachNow = (d - TraversalJump.LANDING_SLACK) <= maxAir * 0.98 + 0.02;
                double edgeProj = Math.max(0.0, sup - 0.05);
                if (canReachNow || proj >= edgeProj) {
                    jump = true;
                    m = Math.min(perTick, d);
                } else {
                    double toEdge = Math.max(0.0, edgeProj - proj);
                    m = Math.min(perTick, Math.min(d, toEdge + 0.02));
                    if (m < 0.01) {
                        jump = true;
                        m = Math.min(perTick, d);
                    }
                }
            } else {
                m = Math.min(perTick, d);
                if (m < 0.03) m = 0;
            }
            modeNote = "sup=" + round2(sup) + " air=" + round2(maxAir) + " rem=" + round2(remaining);
            aimIdx = segIdx + 1;
            setAimMotion(dx, dz, m, jump);
            desiredYaw = yawTo(dx, dz);
            setNormalInputs(bar, desiredMag > 0.001, desiredJump);
            updateLook(bar, desiredYaw, pitchTo(landing.cy, px, py, pz, Math.max(0.001, d)));
            setExecutorIndex(exec, progressNode);
            return;
        }

        // ---- generic straight / stairs / fall target selection ----
        double lookahead = Math.max(1.0, perTick * 2.2);
        int aim = progressNode + 1;
        boolean haveForward = false;
        for (int i = progressNode + 1; i <= nextCrit; i++) {
            TraversalRoute.Node nd = route.nodes.get(i);
            double hd = Math.hypot(nd.cx - px, nd.cz - pz);
            // Never aim at a node the player has already passed while a forward node exists.
            // Stale progress (e.g. airborne over a step) otherwise makes the next tick drive back.
            TraversalRoute.Seg inSeg = i > 0 ? route.segs.get(i - 1) : null;
            boolean behind = false;
            if (inSeg != null && (inSeg.dx != 0 || inSeg.dz != 0)) {
                double[] pl = horizontalPass(inSeg, nd, px, pz);
                behind = pl[0] >= 0.25 && pl[1] <= 0.72;
            }
            if (behind) continue;
            if (!haveForward) {
                aim = i;
                haveForward = true;
                if (hd > lookahead) break;
            } else if (hd <= lookahead) {
                aim = i;
            } else {
                break;
            }
        }
        aimIdx = aim;
        TraversalRoute.Node aimNode = route.nodes.get(aim);
        double dx = aimNode.cx - px;
        double dz = aimNode.cz - pz;
        double d = Math.hypot(dx, dz);
        double m = d <= 1e-4 ? 0 : Math.min(perTick, d);

        boolean jump = false;
        if (onGround) {
            // Step off: ASCEND/DIAGONAL up needs a jump unless Step can climb the rise.
            if (seg.dy > 0 && stepHeight < Math.min(1.0, seg.dy) - 0.05 && headroomForJump()) {
                jump = true;
            } else if (autoJumpTicks > 0 && headroomForJump()) {
                jump = true;
            } else if (blockedTicks >= 2 && seg.dy > 0 && headroomForJump()) {
                jump = true;
            }
        }

        setAimMotion(dx, dz, m, jump);
        float yaw = yawTo(dx, dz);
        desiredYaw = yaw;
        setNormalInputs(bar, desiredMag > 0.001, jump);
        updateLook(bar, yaw, pitchTo(aimNode.cy, px, py, pz, Math.max(0.001, d)));
        setExecutorIndex(exec, progressNode);
    }

    private static String round2(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private void setAimMotion(double dx, double dz, double mag, boolean jump) {
        double d = Math.hypot(dx, dz);
        if (d > 1e-6 && mag > 0) {
            if (mag > perTick) mag = perTick;
            if (mag > d) mag = d;
            desiredHx = dx / d * mag;
            desiredHz = dz / d * mag;
            desiredMag = mag;
        } else {
            desiredHx = 0;
            desiredHz = 0;
            desiredMag = 0;
        }
        desiredJump = jump;
    }

    private void completeCurrentPath(IPathExecutor exec, IPath path, IBaritone bar) {
        mode = Mode.COMPLETE;
        desiredHx = desiredHz = desiredMag = 0;
        desiredJump = false;
        int n = route.numNodes;
        TraversalRoute.Node last = route.nodes.get(n - 1);
        boolean goalNode = isGoalNode(last);
        boolean atGoal = goalSatisfied();
        if (goalNode && !atGoal) {
            // Guard: never silently accept a non-goal final node. Steer/replan.
            dbg.begin("path_end_not_goal");
            dbg.kv("tick", tick);
            dbg.kv("pathId", pathId);
            dbg.kv("goal", goalKey);
            dbg.kv("progress", progressNode);
            dbg.end();
            if (progressNode >= n - 1) progressNode = Math.max(0, n - 2);
            freshReplan("final_not_goal");
            return;
        }
        markExecutorFinished(exec);
        clearInputs(bar);
        decisionThisTick = true;
        decisionTick = tick;

        if (atGoal) {
            dbg.begin("path_segment_done");
            dbg.kv("tick", tick);
            dbg.kv("pathId", pathId);
            dbg.kv("goal", goalKey);
            dbg.kv("atGoal", true);
            dbg.kv("pathTicks", ticksInPath);
            dbg.end();
            logGoalReached();
            deactivate("goal_reached");
            return;
        }

        // Path ended without the goal: a partial segment or a dead end. Baritone decides next
        // (continue onto planned next segment / plan a new one from here); loops are bounded.
        boolean partial = !goalNode;
        lastEndedShort = partial;
        awaitingPartialContinuation = true;
        if (partial) partialEnds++;
        dbg.begin("path_segment_done");
        dbg.kv("tick", tick);
        dbg.kv("pathId", pathId);
        dbg.kv("goal", goalKey);
        dbg.kv("atGoal", false);
        dbg.kv("partial", partial);
        dbg.kv("pathEndsInGoal", pathEndsInGoal);
        dbg.kv("pathTicks", ticksInPath);
        dbg.end();
        if (partial && partialEnds >= 8) {
            failShort("path_short_of_goal", "path ended short of goal " + partialEnds + " times (dest not in goal)");
            hardCancel("path_short_of_goal", true);
            return;
        }
        route = null;
        routePath = null;
        executor = null;
        delegateSeg = -1;
        waitTicks = 0;
    }

    // ------------------------------------------------------------------
    // delegation to Baritone's own Movement.update for break/place/pillar/downward
    // ------------------------------------------------------------------

    private void doDelegate(IPathExecutor exec, IPath path, int segIdx, TraversalRoute.Seg seg) {
        mode = Mode.DELEGATE;
        if (delegateSeg != segIdx) {
            delegateSeg = segIdx;
            delegateTicks = 0;
            delegateIsBreakPlace = seg.needBreak || seg.needPlace;
            IMovement mv = path.movements().get(segIdx);
            try {
                mv.reset();
            } catch (Throwable ignored) {
            }
            dbg.begin("delegate_start");
            dbg.kv("tick", tick);
            dbg.kv("seg", segIdx);
            dbg.kv("kind", seg.kind.name());
            dbg.kv("needBreak", seg.needBreak);
            dbg.kv("needPlace", seg.needPlace);
            dbg.kv("progress", progressNode);
            dbg.end();
        }
        delegateTicks++;
        IMovement mv = path.movements().get(segIdx);
        MovementStatus st = MovementStatus.RUNNING;
        try {
            mv.resetBlockCache();
            st = mv.update();
        } catch (Throwable t) {
            dbg.event("delegate_error", "seg", segIdx, "error", String.valueOf(t));
            endDelegate();
            freshReplan("delegate_error");
            return;
        }
        delegateThisTick = true;
        decisionThisTick = true;
        decisionTick = tick;
        desiredHx = desiredHz = desiredMag = 0;
        desiredJump = false;
        aimIdx = segIdx;
        modeNote = "st=" + st.name();
        if (st == MovementStatus.UNREACHABLE || st == MovementStatus.FAILED) {
            dbg.begin("delegate_failed");
            dbg.kv("tick", tick);
            dbg.kv("seg", segIdx);
            dbg.kv("status", st.name());
            dbg.end();
            endDelegate();
            freshReplan("delegate_" + st.name().toLowerCase(Locale.ROOT));
            return;
        }
        setExecutorIndex(exec, progressNode);
    }

    private void endDelegate() {
        if (delegateSeg >= 0) {
            dbg.begin("delegate_end");
            dbg.kv("tick", tick);
            dbg.kv("seg", delegateSeg);
            dbg.kv("delegateTicks", delegateTicks);
            dbg.kv("progress", progressNode);
            dbg.end();
            IBaritone bar = baritone();
            if (bar != null) {
                bar.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, false);
                bar.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, false);
                bar.getInputOverrideHandler().setInputForceState(Input.SNEAK, false);
            }
        }
        delegateSeg = -1;
        delegateTicks = 0;
        delegateIsBreakPlace = false;
    }

    // ------------------------------------------------------------------
    // replan / cancel / failure
    // ------------------------------------------------------------------

    /**
     * Request a fresh Baritone calculation from the player's CURRENT position while keeping the
     * same custom goal and per-goal state (parkourFallback, counters). Used for teleports /
     * knock-offs / off-route / oscillation / infeasible parkour fallback.
     *
     * The actual Baritone forceCancel()+setGoal()+path() is deferred to the start of the next
     * pre-tick: calling forceCancel() while Baritone's PathExecutor tick is on the stack can
     * null out PathingBehavior.current under its own onTick and crash the client (observed).
     */
    private void freshReplan(String reason) {
        if (pendingFreshReplan != null) return;
        pendingFreshReplan = reason;
        endDelegate();
        IBaritone bar = baritone();
        if (bar != null) clearInputs(bar);
        desiredHx = desiredHz = desiredMag = 0;
        desiredJump = false;
        route = null;
        routePath = null;
        executor = null;
        delegateSeg = -1;
        delegateTicks = 0;
        replanPending = 0;
        decisionThisTick = true;
        decisionTick = tick;
        engaged = true;
    }

    private void performFreshReplan(String reason) {
        IBaritone bar = baritone();
        Goal g = goalObj;
        if (g == null && bar != null) g = bar.getCustomGoalProcess().getGoal();
        if (g == null) {
            if (goalObj != null && goalSatisfied()) {
                logGoalReached();
                deactivate("goal_reached");
            } else {
                failShort("goal_cleared_short", "goal vanished before fresh replan (" + reason + ")");
                deactivate("goal_cleared_short");
            }
            return;
        }
        replansForGoal++;
        totalReplans++;
        if (replansForGoal > MAX_REPLANS_PER_GOAL) {
            dbg.begin("replan_limit");
            dbg.kv("tick", tick);
            dbg.kv("reason", reason);
            dbg.kv("replans", replansForGoal);
            dbg.end();
            failShort("replan_limit", "replanned " + replansForGoal + " times for goal " + goalKey);
            hardCancel("replan_limit", true);
            return;
        }
        dbg.begin("fresh_replan");
        dbg.kv("tick", tick);
        dbg.kv("reason", reason);
        dbg.kv("pathId", pathId);
        dbg.kv("progress", progressNode);
        dbg.kv("nearest", nearestRouteDist);
        dbg.kv("goal", goalKey);
        dbg.kv("replans", replansForGoal);
        if (mc != null && mc.player != null) {
            dbg.kv("x", mc.player.getX());
            dbg.kv("y", mc.player.getY());
            dbg.kv("z", mc.player.getZ());
        }
        dbg.end();
        endDelegate();
        if (bar != null) clearInputs(bar);
        desiredHx = desiredHz = desiredMag = 0;
        desiredJump = false;
        engaged = true;
        route = null;
        routePath = null;
        executor = null;
        delegateSeg = -1;
        delegateTicks = 0;
        progressNode = 0;
        lastPostProgress = 0;
        ticksSinceProgress = 0;
        blockedTicks = 0;
        offRouteTicks = 0;
        offRouteNearTicks = 0;
        waitTicks = 0;
        suppressTicks = 0;
        localizeHint = -1;
        reengagedFromYield = false;
        yieldPathRef = null;
        yieldExecIndex = -1;
        replanPending = 0;
        pendingFreshReplan = null;
        prevPostPos = null;
        resetPosHistory();
        if (bar != null) {
            suppressCancelHook = true;
            suppressGoalHook = true;
            try {
                bar.getPathingBehavior().forceCancel();
                bar.getCustomGoalProcess().setGoal(g);
                bar.getCustomGoalProcess().path();
            } catch (Throwable t) {
                dbg.event("fresh_replan_error", "error", String.valueOf(t));
            } finally {
                suppressCancelHook = false;
                suppressGoalHook = false;
            }
        }
    }

    private void resetPosHistory() {
        posHistIdx = 0;
        posHistCount = 0;
        for (int i = 0; i < POS_HIST; i++) {
            posHistX[i] = 0;
            posHistZ[i] = 0;
        }
    }

    private void pushPosHistory(Vec3d pos) {
        posHistX[posHistIdx % POS_HIST] = pos.x;
        posHistZ[posHistIdx % POS_HIST] = pos.z;
        posHistIdx++;
        if (posHistCount < POS_HIST) posHistCount++;
    }

    private void requestReplan(String reason) {
        if (executor == null || route == null) {
            hardCancel("replan_no_exec:" + reason, true);
            return;
        }
        replanPending = 1;
        replansForGoal++;
        totalReplans++;
        if (replansForGoal > MAX_REPLANS_PER_GOAL) {
            dbg.begin("replan_limit");
            dbg.kv("tick", tick);
            dbg.kv("reason", reason);
            dbg.kv("replans", replansForGoal);
            dbg.end();
            failShort("replan_limit", "replanned " + replansForGoal + " times for goal " + goalKey);
            hardCancel("replan_limit", true);
            return;
        }
        dbg.begin("replan_request");
        dbg.kv("tick", tick);
        dbg.kv("reason", reason);
        dbg.kv("pathId", pathId);
        dbg.kv("progress", progressNode);
        dbg.kv("nearest", nearestRouteDist);
        dbg.end();
        clearInputs(baritone());
        desiredHx = desiredHz = desiredMag = 0;
        desiredJump = false;
        decisionThisTick = true;
        decisionTick = tick;
        markExecutorFinished(executor);
        endDelegate();
        route = null;
        routePath = null;
        executor = null;
        waitTicks = 0;
        ticksSinceProgress = 0;
        blockedTicks = 0;
        offRouteTicks = 0;
        awaitingPartialContinuation = false;
        lastEndedShort = false;
    }

    private void hardCancel(String reason, boolean cancelBaritone) {
        suppressCancelHook = true;
        dbg.begin("cancel");
        dbg.kv("tick", tick);
        dbg.kv("reason", reason);
        dbg.kv("pathId", pathId);
        dbg.kv("progress", progressNode);
        dbg.kv("replans", replansForGoal);
        dbg.kv("cancels", totalCancels);
        dbg.end();
        totalCancels++;
        endDelegate();
        IBaritone bar = baritone();
        if (bar != null) {
            clearInputs(bar);
            if (cancelBaritone) {
                try {
                    bar.getPathingBehavior().cancelEverything();
                } catch (Throwable ignored) {
                }
            }
        }
        suppressCancelHook = false;
        deactivate("hard_cancel:" + reason);
    }

    private void failShort(String reason, String detail) {
        if (goalReachedLogged) return;
        dbg.begin("failure");
        dbg.kv("tick", tick);
        dbg.kv("reason", reason);
        dbg.kv("detail", detail);
        dbg.kv("goal", goalKey);
        dbg.kv("progress", progressNode);
        dbg.kv("replans", replansForGoal);
        dbg.kv("restarts", freshPathsSinceGoal);
        dbg.end();
        MeteorClient.LOG.warn("[Traversal] FAILED: " + reason + " - " + detail);
        try {
            if (mc != null && mc.player != null) {
                mc.player.sendMessage(Text.literal("[Traversal] path failed: " + reason + " (" + detail + ")"), false);
            }
        } catch (Throwable ignored) {
        }
    }

    private void logGoalReached() {
        if (goalReachedLogged) return;
        goalReachedLogged = true;
        dbg.begin("goal_reached");
        dbg.kv("tick", tick);
        dbg.kv("goal", goalKey);
        dbg.kv("pathTicks", tick - goalStartTick);
        dbg.kv("wallMs", System.currentTimeMillis() - goalStartMillis);
        dbg.kv("replans", replansForGoal);
        dbg.kv("cancels", totalCancels);
        dbg.kv("restarts", freshPathsSinceGoal);
        dbg.end();
    }

    private void deactivate(String reason) {
        boolean was = engaged || yielding || route != null || executor != null;
        IBaritone bar = baritone();
        if (bar != null) clearInputs(bar);
        if (was) {
            dbg.begin("deactivate");
            dbg.kv("tick", tick);
            dbg.kv("reason", reason);
            dbg.kv("pathId", pathId);
            dbg.kv("progress", progressNode);
            dbg.kv("goal", goalKey);
            dbg.kv("replans", replansForGoal);
            dbg.end();
        }
        engaged = false;
        yielding = false;
        pendingFreshReplan = null;
        reengagedFromYield = false;
        yieldSafeTicks = 0;
        yieldReason = "";
        yieldPathRef = null;
        yieldExecIndex = -1;
        localizeHint = -1;
        route = null;
        routePath = null;
        executor = null;
        delegateSeg = -1;
        delegateTicks = 0;
        replanPending = 0;
        desiredHx = desiredHz = desiredMag = 0;
        desiredJump = false;
        decisionTick = -1;
        prevPostPos = null;
        waitTicks = 0;
        offRouteTicks = 0;
        offRouteNearTicks = 0;
        ticksSinceProgress = 0;
        awaitingPartialContinuation = false;
        suppressApplyTicks = tick + 3;
        resetPosHistory();
        restorePlannerSettings();
    }

    // ------------------------------------------------------------------
    // movement application: throttle-only brake on top of Speed
    // ------------------------------------------------------------------

    private void applyMovement(PlayerMoveEvent event) {
        Vec3d mv = event.movement;
        IVec3d v = (IVec3d) mv;
        double curMag = Math.hypot(mv.x, mv.z);
        lastSpeedDx = mv.x;
        lastSpeedDz = mv.z;
        lastMoveY = mv.y;
        lastSpeedMismatch = false;

        if (delegateThisTick) {
            // Baritone's Movement.update() drives look + forced inputs; throttle any incoming vector.
            double max = Math.min(perTick, DELEGATE_MAX_STEP);
            if (curMag > max && curMag > 1e-9) {
                double s = max / curMag;
                v.setXZ(mv.x * s, mv.z * s);
                lastSpeedScale = s;
            } else {
                lastSpeedScale = 1.0;
            }
            return;
        }

        // Script Baritone speed source: ScriptSpeedControl has yielded the vector to the traversal controller (see
        // handlesScriptSpeed), so set the same route-targeting vector directly, capped at the
        // script speed. This is the script's own speed override (never the user's Speed setting),
        // and vertical movement is untouched.
        if (scriptDirect) {
            double want = (decisionThisTick && decisionTick == tick) ? desiredMag : 0.0;
            if (want <= 1e-6) {
                if (curMag > 1e-9) {
                    v.setXZ(0, 0);
                    lastSpeedScale = 0.0;
                } else {
                    lastSpeedScale = 1.0;
                }
                return;
            }
            double mag = Math.min(perTick, want);
            double d = Math.hypot(desiredHx, desiredHz);
            if (d > 1e-9) {
                v.setXZ(desiredHx / d * mag, desiredHz / d * mag);
                lastSpeedScale = 1.0;
            }
            return;
        }

        double want = (decisionThisTick && decisionTick == tick) ? desiredMag : 0.0;
        if (want <= 1e-6) {
            if (curMag > 1e-9) {
                v.setXZ(0, 0); // throttle factor 0: brake (same direction, reduced to zero)
                lastSpeedScale = 0.0;
            } else {
                lastSpeedScale = 1.0;
            }
            return;
        }

        if (curMag < 1e-9) {
            // Speed produced no horizontal movement while we want to move. Steering through
            // look/inputs failed (or the module did not apply). Default: do not invent a vector;
            // optional experimental override can still set it.
            lastSpeedScale = 0.0;
            lastSpeedMismatch = true;
            speedZeroTicks++;
            if (EXPERIMENTAL_OVERRIDE) {
                v.setXZ(desiredHx, desiredHz);
                lastSpeedScale = 1.0;
            }
            return;
        }

        double dot = (mv.x * desiredHx + mv.z * desiredHz) / (curMag * want);
        double scale = Math.min(1.0, want / curMag);
        if (dot < 0.85) {
            lastSpeedMismatch = true;
            speedMismatchTicks++;
            if (EXPERIMENTAL_OVERRIDE) {
                v.setXZ(desiredHx, desiredHz);
                lastSpeedScale = 1.0;
                return;
            }
        }
        if (scale < 0.999) {
            v.setXZ(mv.x * scale, mv.z * scale);
            lastSpeedScale = scale;
        } else {
            lastSpeedScale = 1.0;
        }
    }

    private void setNormalInputs(IBaritone bar, boolean forward, boolean jump) {
        var io = bar.getInputOverrideHandler();
        io.setInputForceState(Input.MOVE_FORWARD, forward);
        io.setInputForceState(Input.MOVE_BACK, false);
        io.setInputForceState(Input.MOVE_LEFT, false);
        io.setInputForceState(Input.MOVE_RIGHT, false);
        io.setInputForceState(Input.JUMP, jump);
        io.setInputForceState(Input.SNEAK, false);
        io.setInputForceState(Input.CLICK_LEFT, false);
        io.setInputForceState(Input.CLICK_RIGHT, false);
    }

    private void clearMoveKeys(IBaritone bar) {
        if (bar == null) return;
        try {
            var io = bar.getInputOverrideHandler();
            io.setInputForceState(Input.MOVE_FORWARD, false);
            io.setInputForceState(Input.MOVE_BACK, false);
            io.setInputForceState(Input.MOVE_LEFT, false);
            io.setInputForceState(Input.MOVE_RIGHT, false);
            io.setInputForceState(Input.JUMP, false);
            io.setInputForceState(Input.SNEAK, false);
        } catch (Throwable ignored) {
        }
    }

    private void clearInputs(IBaritone bar) {
        if (bar == null) return;
        try {
            bar.getInputOverrideHandler().clearAllKeys();
        } catch (Throwable ignored) {
        }
    }

    private void updateLook(IBaritone bar, float yaw, float pitch) {
        try {
            bar.getLookBehavior().updateTarget(new Rotation(yaw, pitch), true);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private void computeNearestRouteDist(Vec3d pos) {
        if (route == null || route.numNodes == 0) {
            nearestRouteDist = nearestRouteH = nearestRouteV = 0;
            return;
        }
        double bestH = Double.MAX_VALUE;
        double bestV = 0;
        int n = route.numNodes;
        double bestScore = Double.MAX_VALUE;
        for (int i = 0; i + 1 < n; i++) {
            TraversalRoute.Node a = route.nodes.get(i);
            TraversalRoute.Node b = route.nodes.get(i + 1);
            double abx = b.cx - a.cx, abz = b.cz - a.cz;
            double len2 = abx * abx + abz * abz;
            double t = 0;
            if (len2 > 1e-9) {
                t = ((pos.x - a.cx) * abx + (pos.z - a.cz) * abz) / len2;
                if (t < 0) t = 0;
                if (t > 1) t = 1;
            }
            double qx = a.cx + abx * t, qz = a.cz + abz * t, qy = a.cy + (b.cy - a.cy) * t;
            double hd = Math.hypot(pos.x - qx, pos.z - qz);
            double dy = Math.abs(pos.y - qy);
            double vSlack = Math.max(0, dy - 1.0);
            double score = Math.hypot(hd, vSlack);
            if (score < bestScore) {
                bestScore = score;
                bestH = hd;
                bestV = dy;
            }
        }
        if (n == 1) {
            TraversalRoute.Node nd = route.nodes.get(0);
            bestH = Math.hypot(pos.x - nd.cx, pos.z - nd.cz);
            bestV = Math.abs(pos.y - nd.y);
            bestScore = Math.hypot(bestH, Math.max(0, bestV - 1.0));
        }
        nearestRouteH = bestH;
        nearestRouteV = Math.max(0, bestV - 1.0);
        nearestRouteDist = bestScore;
    }

    private BetterBlockPos feet() {
        ClientPlayerEntity p = mc.player;
        return new BetterBlockPos((int) Math.floor(p.getX()), (int) Math.floor(p.getY()), (int) Math.floor(p.getZ()));
    }

    private MinecraftClient mc;

    private Speed speedModule() {
        return Modules.get().get(Speed.class);
    }

    private IBaritone baritone() {
        try {
            return BaritoneAPI.getProvider().getPrimaryBaritone();
        } catch (Throwable t) {
            return null;
        }
    }

    /** True when Meteor Speed (Vanilla, non-only-on-ground) is the active speed source. */
    private boolean moduleSource(Speed speed) {
        return speed != null && speed.isActive()
            && speed.speedMode.get() == SpeedModes.Vanilla && !speed.vanillaOnGround.get();
    }

    /** True when the script's Baritone speed override is the active source (user Speed inactive). */
    private boolean scriptSource(Speed speed) {
        // User Speed module always takes precedence, even in modes the controller does not handle.
        if (speed != null && speed.isActive()) return false;
        return ScriptSpeedControl.isBaritoneSpeedActive();
    }

    /** True when the traversal controller has a usable speed source (does not consider liquids/physical yield). */
    private boolean controlAvailable(Speed speed) {
        return moduleSource(speed) || scriptSource(speed);
    }

    /**
     * The traversal controller is currently driving the horizontal vector directly for the script's speed override.
     * ScriptSpeedControl checks this before applying its own velocity so the two never fight.
     */
    public boolean handlesScriptSpeed() {
        if (!(engaged || yielding)) return false;
        if (mc == null || mc.player == null || mc.player.isDead()) return false;
        return scriptSource(speedModule());
    }

    /** True while the traversal controller has yielded the current path to original Baritone
     *  (water/PILLAR/etc.). The fallback follower must keep its hands off such paths too. */
    public boolean isYielding() {
        return yielding;
    }

    private boolean speedControls(Speed speed) {
        ClientPlayerEntity p = mc.player;
        if (p == null || p.isDead()) return false;
        return controlAvailable(speed) && !playerPhysicallyUncontrollable(speed);
    }

    /**
     * Speed/script control cannot drive the player while in liquid (for Meteor Speed unless
     * Speed.inLiquids is on; for script speed always), fall-flying, climbing or riding. In those
     * states we yield to original Baritone instead of clearing its inputs / fighting PILLAR.
     */
    private boolean playerPhysicallyUncontrollable(Speed speed) {
        ClientPlayerEntity p = mc.player;
        if (p == null) return false;
        if (p.isFallFlying() || p.isClimbing() || p.getVehicle() != null) return true;
        if (scriptSource(speed)) {
            return p.isTouchingWater() || p.isInLava();
        }
        if (speed != null && !speed.inLiquids.get() && (p.isTouchingWater() || p.isInLava())) return true;
        return false;
    }

    // ------------------------------------------------------------------
    // yield-to-Baritone (water / PILLAR / uncontrollable states)
    // ------------------------------------------------------------------

    private void enterYield(String reason) {
        if (yielding) return;
        yielding = true;
        reengagedFromYield = false;
        yieldReason = reason;
        yieldSafeTicks = 0;
        yieldTicks = 0;
        yieldStartTick = tick;
        yieldPathRef = null;
        yieldExecIndex = -1;
        dbg.begin("yield_start");
        dbg.kv("tick", tick);
        dbg.kv("reason", reason);
        dbg.kv("goal", goalKey);
        dbg.kv("progress", progressNode);
        dbg.kv("pathId", pathId);
        dbg.kv("engaged", engaged);
        if (mc != null && mc.player != null) {
            dbg.kv("x", mc.player.getX());
            dbg.kv("y", mc.player.getY());
            dbg.kv("z", mc.player.getZ());
        }
        dbg.end();
        engaged = false;
        decisionThisTick = false;
        delegateThisTick = false;
        decisionTick = -1;
        desiredHx = desiredHz = desiredMag = 0;
        desiredJump = false;
        delegateSeg = -1;
        delegateTicks = 0;
        replanPending = 0;
        prevPostPos = null;
        suppressTicks = 0;
        suppressApplyTicks = 0;
        // Deliberately do NOT clear Baritone inputs and do NOT touch look: original PathExecutor
        // owns keys/look while we yield. Keep route/progress as a localisation anchor.
        restorePlannerSettings();
    }

    private void exitYield(String reason) {
        if (!yielding) return;
        yielding = false;
        reengagedFromYield = true;
        yieldSafeTicks = 0;
        dbg.begin("yield_end");
        dbg.kv("tick", tick);
        dbg.kv("reason", reason);
        dbg.kv("goal", goalKey);
        dbg.kv("progress", progressNode);
        dbg.kv("execHint", yieldExecIndex);
        dbg.kv("yieldTicks", yieldTicks);
        dbg.end();
        // Now safe (on ground, out of liquid, not on PILLAR/DOWNWARD): reset local counters and
        // clear stale movement keys; original Baritone or the traversal controller will set inputs on this tick.
        ticksSinceProgress = 0;
        blockedTicks = 0;
        offRouteTicks = 0;
        waitTicks = 0;
        suppressTicks = 0;
        suppressApplyTicks = 0;
        delegateSeg = -1;
        delegateTicks = 0;
        replanPending = 0;
        lastPostProgress = progressNode;
        prevPostPos = null;
        IBaritone bar = baritone();
        if (bar != null && mc != null && mc.player != null && mc.player.isOnGround()
            && !mc.player.isTouchingWater() && !mc.player.isInLava() && !currentExecutorIsVertical(bar)) {
            clearMoveKeys(bar);
        }
    }

    private void captureYieldExecutor(IPathExecutor exec) {
        try {
            IPath p = exec.getPath();
            if (p == null) return;
            int ei = safeGetExecutorIndex(exec);
            if (ei >= 0) {
                yieldPathRef = p;
                yieldExecIndex = ei;
            }
        } catch (Throwable ignored) {
        }
    }

    /** True when Baritone's current movement is a vertical PILLAR/DOWNWARD step. */
    private boolean currentExecutorIsVertical(IBaritone bar) {
        try {
            IPathExecutor ex = bar.getPathingBehavior().getCurrent();
            if (ex == null) return false;
            IPath p = ex.getPath();
            if (p == null) return false;
            int idx = safeGetExecutorIndex(ex);
            if (idx < 0 || idx >= p.movements().size()) return false;
            IMovement m = p.movements().get(idx);
            String n = m.getClass().getSimpleName();
            return n.contains("Pillar") || n.contains("Downward");
        } catch (Throwable t) {
            return false;
        }
    }

    private void resyncProgressFromExec(IPathExecutor exec, int hint) {
        if (route == null) return;
        int n = route.numNodes;
        int h = hint;
        if (h < 0) {
            // Fallback: nearest node to the player (executor index unavailable).
            ClientPlayerEntity p = mc.player;
            double best = Double.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                TraversalRoute.Node nd = route.nodes.get(i);
                double d = Math.hypot(p.getX() - nd.cx, p.getZ() - nd.cz) + Math.abs(p.getY() - nd.y) * 0.5;
                if (d < best) {
                    best = d;
                    h = i;
                }
            }
        }
        h = Math.max(0, Math.min(h, n - 1));
        if (h > progressNode) progressNode = h;
        int guard = 0;
        while (progressNode < n - 1 && nodeReached(progressNode + 1) && guard++ < 10) progressNode++;
        lastPostProgress = progressNode;
        ticksSinceProgress = 0;
        blockedTicks = 0;
        setExecutorIndex(exec, progressNode);
        dbg.begin("yield_reengage");
        dbg.kv("tick", tick);
        dbg.kv("hint", hint);
        dbg.kv("progress", progressNode);
        dbg.kv("samePath", true);
        dbg.end();
    }

    private void updatePerTick(Speed speed) {
        scriptDirect = scriptSource(speed);
        double bps = 30.0;
        if (scriptDirect) {
            bps = ScriptSpeedControl.getBaritoneSpeed();
        } else {
            try {
                bps = speed.vanillaSpeed.get();
            } catch (Throwable ignored) {
            }
        }
        perTick = Math.max(0.02, bps / 20.0);
    }

    private boolean isCustomGoalInControl(IBaritone bar) {
        try {
            var mgr = bar.getPathingControlManager();
            var recent = mgr.mostRecentInControl();
            if (recent.isPresent()) {
                IBaritoneProcess proc = recent.get();
                return proc instanceof ICustomGoalProcess;
            }
            return bar.getCustomGoalProcess().isActive();
        } catch (Throwable t) {
            return false;
        }
    }

    // Only applied while a custom-goal route is being planned/controlled; restored on every exit.
    private void applyPlannerSettings(Speed speed) {
        if (!controlAvailable(speed)) return;
        Settings s = BaritoneAPI.getSettings();
        boolean wantParkour = !parkourFallback;
        boolean wantParkourAscend = !parkourFallback && perTick >= 0.65;
        int wantFall = 4;
        if (!settingsSaved) {
            origAllowParkour = s.allowParkour.value;
            origAllowParkourAscend = s.allowParkourAscend.value;
            origMaxFallHeightNoWater = s.maxFallHeightNoWater.value;
            settingsSaved = true;
        }
        boolean changed = false;
        if (s.allowParkour.value != wantParkour) {
            s.allowParkour.value = wantParkour;
            changed = true;
        }
        if (s.allowParkourAscend.value != wantParkourAscend) {
            s.allowParkourAscend.value = wantParkourAscend;
            changed = true;
        }
        if (s.maxFallHeightNoWater.value != wantFall) {
            s.maxFallHeightNoWater.value = wantFall;
            changed = true;
        }
        if (changed || !settingsApplied) {
            settingsApplied = true;
            dbg.begin("planner_settings");
            dbg.kv("tick", tick);
            dbg.kv("action", "applied");
            dbg.kv("allowParkour", wantParkour);
            dbg.kv("allowParkourAscend", wantParkourAscend);
            dbg.kv("maxFallHeightNoWater", wantFall);
            dbg.kv("origAllowParkour", origAllowParkour);
            dbg.kv("origAllowParkourAscend", origAllowParkourAscend);
            dbg.kv("origMaxFallHeightNoWater", origMaxFallHeightNoWater);
            dbg.end();
        }
    }

    private void restorePlannerSettings() {
        if (!settingsSaved || !settingsApplied) return;
        try {
            Settings s = BaritoneAPI.getSettings();
            s.allowParkour.value = origAllowParkour;
            s.allowParkourAscend.value = origAllowParkourAscend;
            s.maxFallHeightNoWater.value = origMaxFallHeightNoWater;
        } catch (Throwable ignored) {
        }
        settingsApplied = false;
        dbg.begin("planner_settings");
        dbg.kv("tick", tick);
        dbg.kv("action", "restored");
        dbg.kv("allowParkour", origAllowParkour);
        dbg.kv("allowParkourAscend", origAllowParkourAscend);
        dbg.kv("maxFallHeightNoWater", origMaxFallHeightNoWater);
        dbg.end();
    }

    // ---- reflection access to PathExecutor.current (field name is obfuscated in original Baritone) ----

    private static void resolveExecutorIndexField(IPathExecutor exec) {
        if (executorIndexField != null || executorIndexLookupFailed) return;
        Class<?> c = exec.getClass();
        while (c != null && c != Object.class) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType() == int.class && Modifier.isPublic(f.getModifiers())) {
                    executorIndexField = f;
                    executorIndexField.setAccessible(true);
                    return;
                }
            }
            c = c.getSuperclass();
        }
        c = exec.getClass();
        while (c != null && c != Object.class) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType() == int.class && "a".equals(f.getName())) {
                    executorIndexField = f;
                    executorIndexField.setAccessible(true);
                    return;
                }
            }
            c = c.getSuperclass();
        }
        executorIndexLookupFailed = true;
        new TraversalDebug().info("WARNING: could not locate PathExecutor position field; progress reporting disabled");
    }

    private int safeGetExecutorIndex(IPathExecutor exec) {
        try {
            if (executorIndexField == null) resolveExecutorIndexField(exec);
            if (executorIndexField == null) return -1;
            return executorIndexField.getInt(exec);
        } catch (Throwable t) {
            return -1;
        }
    }

    private void setExecutorIndex(IPathExecutor exec, int index) {
        if (exec == null) return;
        try {
            if (executorIndexField == null) resolveExecutorIndexField(exec);
            if (executorIndexField == null) return;
            int v = Math.max(0, index);
            if (v > currentPathLen) v = currentPathLen + 1;
            executorIndexField.setInt(exec, v);
            lastExecutorIndex = v;
        } catch (Throwable t) {
            // ignore
        }
    }

    private void markExecutorFinished(IPathExecutor exec) {
        if (exec == null) return;
        try {
            if (executorIndexField == null) resolveExecutorIndexField(exec);
            if (executorIndexField == null) return;
            int v = currentPathLen + 1;
            executorIndexField.setInt(exec, v);
            lastExecutorIndex = v;
        } catch (Throwable t) {
            // ignore
        }
    }
}
