/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import meteordevelopment.meteorclient.systems.scripts.lang.ScriptContext;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptHostValue;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptNativeFunction;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.Objects;

/** Immutable double vector exposed to scripts. */
public final class VecValue implements ScriptHostValue {
    public final Vec3d vec;

    public VecValue(Vec3d vec) {
        this.vec = vec;
    }

    public VecValue(double x, double y, double z) {
        this(new Vec3d(x, y, z));
    }

    @Override
    public Object getMember(String name, ScriptContext ctx) {
        return switch (name) {
            case "x" -> vec.x;
            case "y" -> vec.y;
            case "z" -> vec.z;
            case "add" -> (ScriptNativeFunction) (args, c) -> {
                if (args.size() < 3) throw new ScriptRuntimeError("vec.add(dx, dy, dz) expects 3 numbers");
                return new VecValue(vec.add(ScriptValues.toDouble(args.get(0), "dx"), ScriptValues.toDouble(args.get(1), "dy"), ScriptValues.toDouble(args.get(2), "dz")));
            };
            case "distanceTo" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("vec.distanceTo(other) expects a vec or pos");
                Object other = args.get(0);
                Vec3d o;
                if (other instanceof VecValue v) o = v.vec;
                else if (other instanceof PosValue p) o = p.center();
                else if (other instanceof List<?> list && list.size() == 3) o = new Vec3d(ScriptValues.toDouble(list.get(0), "x"), ScriptValues.toDouble(list.get(1), "y"), ScriptValues.toDouble(list.get(2), "z"));
                else throw new ScriptRuntimeError("vec.distanceTo(other): expected vec or pos");
                return vec.distanceTo(o);
            };
            case "length" -> (ScriptNativeFunction) (args, c) -> vec.length();
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on vec (available: x, y, z, add, distanceTo, length)");
        };
    }

    @Override
    public Object getIndex(Object key, ScriptContext ctx) {
        int i = ScriptValues.toInt(key, "index");
        return switch (i) {
            case 0 -> vec.x;
            case 1 -> vec.y;
            case 2 -> vec.z;
            default -> throw new ScriptRuntimeError("Vec index out of range: " + i);
        };
    }

    @Override
    public String scriptType() {
        return "vec3";
    }

    @Override
    public String scriptDisplay() {
        return "(" + ScriptValues.formatDouble(vec.x) + ", " + ScriptValues.formatDouble(vec.y) + ", " + ScriptValues.formatDouble(vec.z) + ")";
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof VecValue v && vec.equals(v.vec);
    }

    @Override
    public int hashCode() {
        return Objects.hash(vec);
    }

    @Override
    public String toString() {
        return "VecValue" + scriptDisplay();
    }
}
