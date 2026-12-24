/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import meteordevelopment.meteorclient.systems.scripts.lang.ScriptContext;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptHostValue;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptNativeFunction;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.Objects;

/** Immutable integer block position exposed to scripts. */
public final class PosValue implements ScriptHostValue {
    public final BlockPos pos;

    public PosValue(BlockPos pos) {
        this.pos = pos;
    }

    public PosValue(int x, int y, int z) {
        this(new BlockPos(x, y, z));
    }

    @Override
    public Object getMember(String name, ScriptContext ctx) {
        return switch (name) {
            case "x" -> (long) pos.getX();
            case "y" -> (long) pos.getY();
            case "z" -> (long) pos.getZ();
            case "add", "offset" -> (ScriptNativeFunction) (args, c) -> {
                if (args.size() < 3) throw new ScriptRuntimeError("pos." + name + "(dx, dy, dz) expects 3 numbers");
                return new PosValue(pos.add(ScriptValues.toInt(args.get(0), "dx"), ScriptValues.toInt(args.get(1), "dy"), ScriptValues.toInt(args.get(2), "dz")));
            };
            case "above" -> (ScriptNativeFunction) (args, c) -> new PosValue(pos.up(args.isEmpty() ? 1 : ScriptValues.toInt(args.get(0), "n")));
            case "below" -> (ScriptNativeFunction) (args, c) -> new PosValue(pos.down(args.isEmpty() ? 1 : ScriptValues.toInt(args.get(0), "n")));
            case "north" -> (ScriptNativeFunction) (args, c) -> new PosValue(pos.north(args.isEmpty() ? 1 : ScriptValues.toInt(args.get(0), "n")));
            case "south" -> (ScriptNativeFunction) (args, c) -> new PosValue(pos.south(args.isEmpty() ? 1 : ScriptValues.toInt(args.get(0), "n")));
            case "east" -> (ScriptNativeFunction) (args, c) -> new PosValue(pos.east(args.isEmpty() ? 1 : ScriptValues.toInt(args.get(0), "n")));
            case "west" -> (ScriptNativeFunction) (args, c) -> new PosValue(pos.west(args.isEmpty() ? 1 : ScriptValues.toInt(args.get(0), "n")));
            case "distanceTo" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("pos.distanceTo(other) expects a position");
                Object other = args.get(0);
                if (other instanceof PosValue p) return Math.sqrt(pos.getSquaredDistance(p.pos));
                if (other instanceof VecValue v) return Math.sqrt(pos.getSquaredDistance(v.vec));
                if (other instanceof List<?> list && list.size() == 3) {
                    double dx = pos.getX() + 0.5 - ScriptValues.toDouble(list.get(0), "x");
                    double dy = pos.getY() - ScriptValues.toDouble(list.get(1), "y");
                    double dz = pos.getZ() + 0.5 - ScriptValues.toDouble(list.get(2), "z");
                    return Math.sqrt(dx * dx + dy * dy + dz * dz);
                }
                throw new ScriptRuntimeError("pos.distanceTo(other): expected pos or vec");
            };
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on block position (available: x, y, z, add, above, below, north, south, east, west, distanceTo)");
        };
    }

    @Override
    public Object getIndex(Object key, ScriptContext ctx) {
        int i = ScriptValues.toInt(key, "index");
        return switch (i) {
            case 0 -> (long) pos.getX();
            case 1 -> (long) pos.getY();
            case 2 -> (long) pos.getZ();
            default -> throw new ScriptRuntimeError("Block position index out of range: " + i);
        };
    }

    public Vec3d center() {
        return Vec3d.ofCenter(pos);
    }

    @Override
    public String scriptType() {
        return "blockPos";
    }

    @Override
    public String scriptDisplay() {
        return "(" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")";
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PosValue p && pos.equals(p.pos);
    }

    @Override
    public int hashCode() {
        return Objects.hash(pos);
    }

    @Override
    public String toString() {
        return "PosValue" + scriptDisplay();
    }
}
