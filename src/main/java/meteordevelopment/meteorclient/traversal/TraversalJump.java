/*
 * High-speed traversal controller - speed-aware jump/parkour helper and gap fallback.
 *
 * The jump vertical arc is vanilla (v=0.42 then (v-0.08)*0.98); this class only predicts how
 * far a jump can carry the player at the configured Speed, and validates candidate landings
 * against the live world. It never modifies physics.
 */
package meteordevelopment.meteorclient.traversal;

import baritone.api.pathing.goals.GoalBlock;
import net.minecraft.client.MinecraftClient;

public final class TraversalJump {
    /** How far short of the landing block centre the player may land and still be supported
     *  on that block: the player centre can be 0.3 past the block edge, i.e. block half-width
     *  0.5 + player half-width 0.3 = 0.8 from the centre (blockCoord-0.3 .. blockCoord+1.3).
     *  The feasibility test still keeps its 0.98/0.02 safety margin. */
    public static final double LANDING_SLACK = 0.80;

    private TraversalJump() {
    }

    public static final class Info {
        public final boolean feasible;
        public final double support;
        public final double maxAir;
        public final double remaining;
        public final double distance;

        Info(boolean feasible, double support, double maxAir, double remaining, double distance) {
            this.feasible = feasible;
            this.support = support;
            this.maxAir = maxAir;
            this.remaining = remaining;
            this.distance = distance;
        }
    }

    public static final class Override {
        public final TraversalRoute route;
        public final int takeoffNode;
        public final int landingX, landingY, landingZ;
        public final boolean directGoal;
        public final double support;
        public final double maxAir;
        public final double remaining;

        Override(TraversalRoute route, int takeoffNode, int lx, int ly, int lz, boolean directGoal, double support, double maxAir, double remaining) {
            this.route = route;
            this.takeoffNode = takeoffNode;
            this.landingX = lx;
            this.landingY = ly;
            this.landingZ = lz;
            this.directGoal = directGoal;
            this.support = support;
            this.maxAir = maxAir;
            this.remaining = remaining;
        }
    }

    /** Last jump tick at which the feet are at/above landing height dy (vanilla jump arc). */
    public static int airTicksFor(int dy) {
        double v = 0.42;
        double y = 0;
        int lastAbove = 0;
        for (int t = 1; t <= 40; t++) {
            y += v;
            if (y >= dy - 1e-6) lastAbove = t;
            if (t > 2 && y < dy - 0.5 && v < 0) break;
            v = (v - 0.08) * 0.98;
        }
        return Math.max(1, lastAbove);
    }

    /**
     * How far (projected from the source block centre toward direction u) can the player walk
     * while still supported at feet level src.y? Stops at walls/unsupported gaps.
     */
    public static double supportDistance(MinecraftClient mc, TraversalRoute.Node src, double ux, double uz, double maxProj) {
        double last = 0;
        for (double p = 0.02; p <= maxProj + 1e-6; p += 0.02) {
            double cx = src.cx + ux * p;
            double cz = src.cz + uz * p;
            if (!supportedAt(mc, cx, src.y, cz)) break;
            if (!TraversalRoute.passable(mc, (int) Math.floor(cx), src.y, (int) Math.floor(cz))) break;
            if (!TraversalRoute.passable(mc, (int) Math.floor(cx), src.y + 1, (int) Math.floor(cz))) break;
            last = p;
        }
        return last;
    }

    private static boolean supportedAt(MinecraftClient mc, double cx, double y, double cz) {
        int minX = (int) Math.floor(cx - 0.299), maxX = (int) Math.floor(cx + 0.299);
        int minZ = (int) Math.floor(cz - 0.299), maxZ = (int) Math.floor(cz + 0.299);
        int fy = (int) Math.floor(y) - 1;
        for (int bx = minX; bx <= maxX; bx++) {
            for (int bz = minZ; bz <= maxZ; bz++) {
                if (TraversalRoute.solidFloor(mc, bx, fy, bz)) return true;
            }
        }
        return false;
    }

    /** Evaluate whether a jump from src block centre to landing block centre is physically reachable. */
    public static Info evaluate(MinecraftClient mc, TraversalRoute.Node src, TraversalRoute.Node landing, double perTick) {
        double dx = landing.cx - src.cx;
        double dz = landing.cz - src.cz;
        double dist = Math.hypot(dx, dz);
        int dy = landing.y - src.y;
        int ticks = airTicksFor(dy);
        double maxAir = perTick * ticks;
        double ux = dist > 1e-6 ? dx / dist : 0;
        double uz = dist > 1e-6 ? dz / dist : 0;
        double sup = supportDistance(mc, src, ux, uz, 0.9);
        double remaining = dist - sup - LANDING_SLACK;
        boolean feasible = dist > 1.5 && remaining <= maxAir * 0.98 + 1e-6;
        if (feasible) {
            if (!landingClear(mc, landing)) feasible = false;
        }
        if (feasible) {
            feasible = arcClear(mc, src, landing);
        }
        if (feasible) {
            feasible = hasGapOrDrop(mc, src, landing);
        }
        return new Info(feasible, sup, maxAir, remaining, dist);
    }

    /** Evaluate with explicit takeoff y (for a synthetic src node). */
    public static Info evaluateToBlock(MinecraftClient mc, TraversalRoute.Node src, int lx, int ly, int lz, double perTick) {
        return evaluate(mc, src, new TraversalRoute.Node(lx, ly, lz), perTick);
    }

    public static boolean landingClear(MinecraftClient mc, TraversalRoute.Node b) {
        if (!TraversalRoute.standable(mc, b.x, b.y, b.z)) return false;
        // headroom for the jump arc / standing
        return TraversalRoute.passable(mc, b.x, b.y + 2, b.z);
    }

    /** Check that the jump arc line has no blocking blocks at feet/head/apex heights. */
    public static boolean arcClear(MinecraftClient mc, TraversalRoute.Node src, TraversalRoute.Node landing) {
        double baseY = src.y;
        int checkY = (int) Math.floor(baseY) + 1;
        int n = 14;
        for (int i = 1; i < n; i++) {
            double t = i / (double) n;
            double cx = src.cx + (landing.cx - src.cx) * t;
            double cz = src.cz + (landing.cz - src.cz) * t;
            int bx = (int) Math.floor(cx);
            int bz = (int) Math.floor(cz);
            for (int yy = checkY; yy <= checkY + 2; yy++) {
                if (!TraversalRoute.passable(mc, bx, yy, bz)) return false;
            }
        }
        return true;
    }

    /** Require at least one unsupported column (or a height change) so we only use this to cross a gap. */
    public static boolean hasGapOrDrop(MinecraftClient mc, TraversalRoute.Node src, TraversalRoute.Node landing) {
        if (landing.y != src.y) return true;
        double dx = landing.cx - src.cx, dz = landing.cz - src.cz;
        double dist = Math.hypot(dx, dz);
        if (dist < 1e-6) return false;
        int n = 20;
        for (int i = 1; i < n; i++) {
            double t = i / (double) n;
            double cx = src.cx + dx * t;
            double cz = src.cz + dz * t;
            int bx = (int) Math.floor(cx), bz = (int) Math.floor(cz);
            if (bx == src.x && bz == src.z) continue;
            if (bx == landing.x && bz == landing.z) continue;
            if (!TraversalRoute.solidFloor(mc, bx, src.y - 1, bz)) return true;
        }
        return false;
    }

    /**
     * When a Baritone path ends below the goal level (e.g. a gap it could not plan across and a
     * FALL into the pit), try to replace the pit section with a speed-aware jump to the goal or to
     * a closer landing block on the far side.
     */
    public static Override tryOverride(TraversalRoute route, GoalBlock goal, MinecraftClient mc, double perTick) {
        if (route == null || goal == null || mc == null || mc.world == null) return null;
        int n = route.numNodes;
        if (n < 2) return null;
        int goalY = goal.y;
        // Only for paths that end below the goal plane (a pit/dead-end path).
        if (route.nodes.get(n - 1).y >= goalY - 0.5) return null;
        // Find the first fall/descend that drops below goal level from at/above goal level.
        int takeoff = -1;
        for (int i = 0; i < route.numSegs; i++) {
            TraversalRoute.Seg s = route.segs.get(i);
            TraversalRoute.Node a = route.nodes.get(i);
            TraversalRoute.Node b = route.nodes.get(i + 1);
            if ((s.kind == TraversalRoute.Kind.FALL || s.kind == TraversalRoute.Kind.DESCEND)
                && b.y < goalY - 0.5 && a.y >= goalY - 1) {
                takeoff = i;
                break;
            }
        }
        if (takeoff < 0) return null;
        TraversalRoute.Node src = route.nodes.get(takeoff);
        NodePos goalPos = new NodePos(goal.x, goal.y, goal.z);
        Info gi = evaluate(mc, src, goalPos.node, perTick);
        if (gi.feasible) {
            TraversalRoute ov = TraversalRoute.jumpOverride(route, takeoff, goalPos.node);
            return new Override(ov, takeoff, goal.x, goal.y, goal.z, true, gi.support, gi.maxAir, gi.remaining);
        }
        // Scan candidates around the straight line src -> goal and pick the closest-to-goal
        // standable block that is jump-reachable and closer to the goal than src.
        double srcDist = Math.hypot(src.cx - goalPos.node.cx, src.cz - goalPos.node.cz);
        int reach = (int) Math.ceil(perTick * airTicksFor(0) + 2.5);
        reach = Math.min(reach, 14);
        int x0 = Math.min(src.x, goal.x) - 2, x1 = Math.max(src.x, goal.x) + 2;
        int z0 = Math.min(src.z, goal.z) - 2, z1 = Math.max(src.z, goal.z) + 2;
        x0 = Math.max(x0, Math.min(src.x, goal.x) - reach);
        x1 = Math.min(x1, Math.max(src.x, goal.x) + reach);
        z0 = Math.max(z0, Math.min(src.z, goal.z) - reach);
        z1 = Math.min(z1, Math.max(src.z, goal.z) + reach);
        Override best = null;
        double bestScore = Double.MAX_VALUE;
        for (int by = src.y - 1; by <= src.y + 1; by++) {
            for (int bx = x0; bx <= x1; bx++) {
                for (int bz = z0; bz <= z1; bz++) {
                    if (bx == src.x && by == src.y && bz == src.z) continue;
                    if (bx == goal.x && by == goal.y && bz == goal.z) continue; // already tried
                    double dGoal = Math.hypot((bx + 0.5) - goalPos.node.cx, (bz + 0.5) - goalPos.node.cz);
                    if (dGoal > srcDist - 0.8) continue;
                    if (Math.abs(by - src.y) > 1) continue;
                    TraversalRoute.Node cand = new TraversalRoute.Node(bx, by, bz);
                    if (!landingClear(mc, cand)) continue;
                    Info info = evaluate(mc, src, cand, perTick);
                    if (!info.feasible) continue;
                    double score = dGoal + (by != src.y ? 0.5 : 0.0);
                    if (score < bestScore) {
                        bestScore = score;
                        best = new Override(TraversalRoute.jumpOverride(route, takeoff, cand), takeoff, bx, by, bz, false, info.support, info.maxAir, info.remaining);
                    }
                }
            }
        }
        return best;
    }

    private static final class NodePos {
        final TraversalRoute.Node node;

        NodePos(int x, int y, int z) {
            this.node = new TraversalRoute.Node(x, y, z);
        }
    }
}
