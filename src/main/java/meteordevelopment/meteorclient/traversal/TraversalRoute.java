/*
 * High-speed traversal controller - route model built from a Baritone IPath.
 */
package meteordevelopment.meteorclient.traversal;

import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.movement.IMovement;
import baritone.api.utils.BetterBlockPos;
import baritone.pathing.movement.movements.MovementAscend;
import baritone.pathing.movement.movements.MovementDescend;
import baritone.pathing.movement.movements.MovementDiagonal;
import baritone.pathing.movement.movements.MovementDownward;
import baritone.pathing.movement.movements.MovementFall;
import baritone.pathing.movement.movements.MovementParkour;
import baritone.pathing.movement.movements.MovementPillar;
import baritone.pathing.movement.movements.MovementTraverse;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;

public final class TraversalRoute {
    public enum Kind {
        TRAVERSE, DIAGONAL, ASCEND, DESCEND, FALL, PARKOUR, PILLAR, DOWNWARD, UNKNOWN
    }

    public static final class Node {
        public final int x, y, z;
        public final double cx, cy, cz;

        public Node(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.cx = x + 0.5;
            this.cy = y;
            this.cz = z + 0.5;
        }

        public boolean sameBlock(Node o) {
            return o != null && x == o.x && y == o.y && z == o.z;
        }

        public boolean sameBlock(int bx, int by, int bz) {
            return x == bx && y == by && z == bz;
        }
    }

    public static final class Seg {
        public final int index;
        public final Kind kind;
        public final int srcIdx, dstIdx;
        public final int dx, dy, dz;
        public final double cost;
        public final boolean synthetic;
        public boolean needBreak;
        public boolean needPlace;
        public boolean special;

        Seg(int index, Kind kind, int srcIdx, int dstIdx, int dx, int dy, int dz, double cost, boolean synthetic) {
            this.index = index;
            this.kind = kind;
            this.srcIdx = srcIdx;
            this.dstIdx = dstIdx;
            this.dx = dx;
            this.dy = dy;
            this.dz = dz;
            this.cost = cost;
            this.synthetic = synthetic;
            this.special = kind == Kind.PARKOUR || kind == Kind.FALL || kind == Kind.PILLAR || kind == Kind.DOWNWARD;
        }
    }

    public final IPath path; // original Baritone path (may be longer than this overridden route)
    public final List<Node> nodes;
    public final List<Seg> segs;
    public final boolean[] critical;
    public final int numNodes;
    public final int numSegs;
    public final boolean overridden;

    private TraversalRoute(IPath path, List<Node> nodes, List<Seg> segs, boolean overridden) {
        this.path = path;
        this.nodes = nodes;
        this.segs = segs;
        this.numNodes = nodes.size();
        this.numSegs = segs.size();
        this.critical = new boolean[numNodes];
        this.overridden = overridden;
        computeCritical();
    }

    public static TraversalRoute from(IPath path) {
        List<BetterBlockPos> positions = path.positions();
        List<IMovement> movements = path.movements();
        List<Node> nodes = new ArrayList<>(positions.size());
        for (BetterBlockPos p : positions) nodes.add(new Node(p.x, p.y, p.z));
        List<Seg> segs = new ArrayList<>(movements.size());
        int n = Math.min(movements.size(), Math.max(0, positions.size() - 1));
        for (int i = 0; i < n; i++) {
            IMovement m = movements.get(i);
            Node a = nodes.get(i);
            Node b = nodes.get(i + 1);
            Kind kind = kindOf(m);
            segs.add(new Seg(i, kind, i, i + 1, b.x - a.x, b.y - a.y, b.z - a.z, m.getCost(), false));
        }
        return new TraversalRoute(path, nodes, segs, false);
    }

    /** Build a route that keeps nodes [0..takeoffIdx] and replaces everything after them with one
     *  synthetic PARKOUR jump to the given landing block. */
    public static TraversalRoute jumpOverride(TraversalRoute base, int takeoffIdx, Node landing) {
        List<Node> nodes = new ArrayList<>(takeoffIdx + 2);
        for (int i = 0; i <= takeoffIdx && i < base.numNodes; i++) nodes.add(base.nodes.get(i));
        nodes.add(landing);
        List<Seg> segs = new ArrayList<>(takeoffIdx + 1);
        for (int i = 0; i < takeoffIdx && i < base.numSegs; i++) segs.add(base.segs.get(i));
        Node s = nodes.get(takeoffIdx);
        segs.add(new Seg(takeoffIdx, Kind.PARKOUR, takeoffIdx, takeoffIdx + 1,
            landing.x - s.x, landing.y - s.y, landing.z - s.z, 0.0, true));
        return new TraversalRoute(base.path, nodes, segs, true);
    }

    private static Kind kindOf(IMovement m) {
        if (m instanceof MovementParkour) return Kind.PARKOUR;
        if (m instanceof MovementFall) return Kind.FALL;
        if (m instanceof MovementAscend) return Kind.ASCEND;
        if (m instanceof MovementDescend) return Kind.DESCEND;
        if (m instanceof MovementDiagonal) return Kind.DIAGONAL;
        if (m instanceof MovementTraverse) return Kind.TRAVERSE;
        if (m instanceof MovementPillar) return Kind.PILLAR;
        if (m instanceof MovementDownward) return Kind.DOWNWARD;
        return Kind.UNKNOWN;
    }

    private void computeCritical() {
        for (int i = 0; i < numNodes; i++) critical[i] = false;
        if (numNodes > 0) critical[numNodes - 1] = true;
        for (int i = 1; i < numNodes - 1; i++) {
            Seg in = segs.get(i - 1);
            Seg out = segs.get(i);
            boolean c = false;
            if (in.dx != 0 || in.dz != 0) {
                if (out.dx != 0 || out.dz != 0) {
                    double dot = (in.dx * (double) out.dx + in.dz * (double) out.dz) / (Math.hypot(in.dx, in.dz) * Math.hypot(out.dx, out.dz));
                    if (dot < 0.94) c = true; // > ~20 degrees
                } else {
                    c = true;
                }
            } else {
                c = true;
            }
            if (in.special || out.special) c = true;
            if (in.kind == Kind.PILLAR || in.kind == Kind.DOWNWARD || out.kind == Kind.PILLAR || out.kind == Kind.DOWNWARD) c = true;
            if (Math.abs(in.dy) > 0 && Math.abs(out.dy) > 0 && (in.dy > 0) != (out.dy > 0)) c = true;
            critical[i] = c;
        }
        if (numNodes > 1) critical[0] = false;
    }

    public Kind kindAt(int segIdx) {
        return segs.get(segIdx).kind;
    }

    public boolean isCritical(int nodeIdx) {
        return nodeIdx >= 0 && nodeIdx < numNodes && critical[nodeIdx];
    }

    public int nextCritical(int progressNode) {
        for (int i = progressNode + 1; i < numNodes; i++) {
            if (critical[i]) return i;
        }
        return numNodes - 1;
    }

    // ---- world helpers ----

    public static boolean passable(MinecraftClient mc, BlockPos pos) {
        BlockState s = mc.world.getBlockState(pos);
        if (s.isAir()) return true;
        return s.getCollisionShape(mc.world, pos).isEmpty();
    }

    public static boolean passable(MinecraftClient mc, int x, int y, int z) {
        return passable(mc, new BlockPos(x, y, z));
    }

    public static boolean solidFloor(MinecraftClient mc, int x, int y, int z) {
        return !passable(mc, x, y, z);
    }

    public static boolean standable(MinecraftClient mc, int x, int y, int z) {
        return solidFloor(mc, x, y - 1, z) && passable(mc, x, y, z) && passable(mc, x, y + 1, z);
    }

    /**
     * Inspect the live world for blocks that must be broken or placed for a segment.
     * stepHeight is the player's actual Step height; when Step can climb 1 full block we do not
     * need to break the ceiling above the source for ASCEND moves (our controller steps, no jump).
     */
    public void analyze(MinecraftClient mc, double stepHeight, double perTick) {
        if (mc == null || mc.world == null) return;
        boolean stepOk = stepHeight >= 0.99;
        // When a ceiling sits directly above the source column (2 blocks above the feet), a
        // step-up raises the box through that ceiling unless the whole body can clear the source
        // column horizontally in the same step. That needs >= ~0.8 blocks of horizontal move.
        boolean stepClearsCeiling = perTick >= 0.85;
        for (Seg s : segs) {
            if (s.synthetic) {
                s.needBreak = false;
                s.needPlace = false;
                continue;
            }
            Node a = nodes.get(s.srcIdx);
            Node b = nodes.get(s.dstIdx);
            boolean br = false;
            boolean pl = false;
            switch (s.kind) {
                case TRAVERSE -> {
                    br = !passable(mc, b.x, b.y, b.z) || !passable(mc, b.x, b.y + 1, b.z);
                    pl = !solidFloor(mc, b.x, b.y - 1, b.z);
                }
                case ASCEND -> {
                    br = !passable(mc, b.x, b.y, b.z) || !passable(mc, b.x, b.y + 1, b.z);
                    // A solid block directly above the source column blocks a step-up (the box would
                    // rise through it unless it fully clears the column in one tick). Delegate it to
                    // Baritone's MovementAscend, which breaks that ceiling block, when possible.
                    br = br || !passable(mc, a.x, a.y + 2, a.z);
                    pl = !solidFloor(mc, b.x, b.y - 1, b.z);
                }
                case DIAGONAL -> {
                    int sx = a.x + Integer.signum(b.x - a.x);
                    int sz = a.z + Integer.signum(b.z - a.z);
                    br = !passable(mc, b.x, b.y, b.z) || !passable(mc, b.x, b.y + 1, b.z)
                        || !passable(mc, sx, a.y, a.z) || !passable(mc, sx, a.y + 1, a.z)
                        || !passable(mc, a.x, a.y, sz) || !passable(mc, a.x, a.y + 1, sz);
                    if (s.dy > 0) br = br || !passable(mc, a.x, a.y + 2, a.z);
                    pl = !solidFloor(mc, b.x, b.y - 1, b.z);
                }
                case DESCEND -> {
                    br = !passable(mc, b.x, b.y, b.z) || !passable(mc, b.x, b.y + 1, b.z)
                        || !passable(mc, b.x, b.y + 2, b.z);
                    pl = !solidFloor(mc, b.x, b.y - 1, b.z);
                }
                case FALL -> {
                    int top = Math.max(b.y + 1, a.y + 1);
                    for (int yy = b.y; yy <= top && !br; yy++) {
                        if (!passable(mc, b.x, yy, b.z)) br = true;
                    }
                    pl = !solidFloor(mc, b.x, b.y - 1, b.z);
                }
                case PARKOUR -> {
                    pl = !solidFloor(mc, b.x, b.y - 1, b.z);
                }
                case PILLAR, DOWNWARD -> {
                    br = false;
                    pl = false;
                }
                default -> {
                }
            }
            s.needBreak = br;
            s.needPlace = pl;
            if ((br || pl) && s.kind != Kind.PILLAR && s.kind != Kind.DOWNWARD && !s.synthetic) {
                if (s.srcIdx > 0) critical[s.srcIdx] = true;
            }
        }
    }

    public boolean segmentNeedsDelegate(int segIdx) {
        if (segIdx < 0 || segIdx >= numSegs) return false;
        Seg s = segs.get(segIdx);
        if (s.synthetic || s.kind == Kind.PARKOUR) return false;
        return s.needBreak || s.needPlace || s.kind == Kind.PILLAR || s.kind == Kind.DOWNWARD;
    }

    public String kindsString() {
        StringBuilder b = new StringBuilder();
        for (Seg s : segs) {
            if (b.length() > 0) b.append(',');
            b.append(s.kind.name());
        }
        return b.toString();
    }

    public String positionsJson() {
        StringBuilder b = new StringBuilder();
        b.append('[');
        for (int i = 0; i < numNodes; i++) {
            Node n = nodes.get(i);
            if (i > 0) b.append(',');
            b.append('[').append(n.x).append(',').append(n.y).append(',').append(n.z).append(']');
        }
        b.append(']');
        return b.toString();
    }

    public String movesJson() {
        StringBuilder b = new StringBuilder();
        b.append('[');
        for (int i = 0; i < numSegs; i++) {
            Seg s = segs.get(i);
            if (i > 0) b.append(',');
            b.append('"').append(s.kind.name()).append('"');
        }
        b.append(']');
        return b.toString();
    }

    public String flagsJson() {
        StringBuilder b = new StringBuilder();
        b.append('[');
        for (int i = 0; i < numSegs; i++) {
            Seg s = segs.get(i);
            if (i > 0) b.append(',');
            int f = (s.needBreak ? 1 : 0) | (s.needPlace ? 2 : 0) | (s.special ? 4 : 0) | (s.synthetic ? 8 : 0);
            b.append(f);
        }
        b.append(']');
        return b.toString();
    }

    public String criticalJson() {
        StringBuilder b = new StringBuilder();
        b.append('[');
        for (int i = 0; i < numNodes; i++) {
            if (i > 0) b.append(',');
            b.append(critical[i] ? 1 : 0);
        }
        b.append(']');
        return b.toString();
    }

    public double pathLength() {
        double len = 0;
        for (int i = 0; i + 1 < numNodes; i++) {
            Node a = nodes.get(i);
            Node b = nodes.get(i + 1);
            len += Math.sqrt((a.cx - b.cx) * (a.cx - b.cx) + (a.cy - b.cy) * (a.cy - b.cy) + (a.cz - b.cz) * (a.cz - b.cz));
        }
        return len;
    }
}
