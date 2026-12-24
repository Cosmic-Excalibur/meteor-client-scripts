/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import meteordevelopment.meteorclient.systems.scripts.lang.ScriptHostValue;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Conversion helpers between script values (Long/Double/String/List/Map/host values) and Java/MC values. */
public final class ScriptValues {
    private ScriptValues() {}

    // ------------------------------------------------------------------
    // Number / bool / string
    // ------------------------------------------------------------------

    public static long toLong(Object value, String what) {
        if (value instanceof Long l) return l;
        if (value instanceof Integer i) return i;
        if (value instanceof Short s) return s;
        if (value instanceof Byte b) return b;
        if (value instanceof Double d) {
            if (d == Math.rint(d) && !d.isInfinite() && d >= Long.MIN_VALUE && d <= Long.MAX_VALUE) return d.longValue();
        }
        throw new ScriptRuntimeError(what + ": expected an integer, got " + typeName(value));
    }

    public static int toInt(Object value, String what) {
        long l = toLong(value, what);
        if (l < Integer.MIN_VALUE || l > Integer.MAX_VALUE) throw new ScriptRuntimeError(what + ": integer out of range: " + l);
        return (int) l;
    }

    public static double toDouble(Object value, String what) {
        if (value instanceof Number n) return n.doubleValue();
        throw new ScriptRuntimeError(what + ": expected a number, got " + typeName(value));
    }

    /** Strict boolean conversion used for settings; only accepts real booleans. */
    public static boolean toStrictBool(Object value, String what) {
        if (value instanceof Boolean b) return b;
        throw new ScriptRuntimeError(what + ": expected a boolean, got " + typeName(value));
    }

    /** Script truthiness. */
    public static boolean truthy(Object value) {
        if (value == null) return false;
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.doubleValue() != 0.0;
        if (value instanceof String s) return !s.isEmpty();
        if (value instanceof List<?> l) return !l.isEmpty();
        if (value instanceof Map<?, ?> m) return !m.isEmpty();
        return true;
    }

    public static String toStr(Object value) {
        if (value == null) return "null";
        if (value instanceof String s) return s;
        if (value instanceof Boolean b) return b.toString();
        if (value instanceof Long || value instanceof Integer) return value.toString();
        if (value instanceof Double d) return formatDouble(d);
        if (value instanceof Float f) return formatDouble(f.doubleValue());
        if (value instanceof List<?> list) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append(toStr(list.get(i)));
            }
            return sb.append(']').toString();
        }
        if (value instanceof Map<?, ?> map) {
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(toStr(e.getKey())).append(": ").append(toStr(e.getValue()));
            }
            return sb.append('}').toString();
        }
        if (value instanceof ScriptHostValue host) return host.scriptDisplay();
        return String.valueOf(value);
    }

    public static String formatDouble(double d) {
        if (d == Math.rint(d) && !Double.isInfinite(d) && Math.abs(d) < 1e15) return Long.toString((long) d);
        return Double.toString(d);
    }

    public static String typeName(Object value) {
        if (value == null) return "null";
        if (value instanceof Boolean) return "bool";
        if (value instanceof Long || value instanceof Integer) return "int";
        if (value instanceof Number) return "double";
        if (value instanceof String) return "string";
        if (value instanceof List<?>) return "list";
        if (value instanceof Map<?, ?>) return "map";
        if (value instanceof ScriptHostValue h) return h.scriptType();
        return value.getClass().getSimpleName();
    }

    // ------------------------------------------------------------------
    // Containers
    // ------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    public static List<Object> toList(Object value, String what) {
        if (value instanceof List<?> l) return (List<Object>) l;
        throw new ScriptRuntimeError(what + ": expected a list, got " + typeName(value));
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> toMap(Object value, String what) {
        if (value instanceof Map<?, ?> m) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) result.put(String.valueOf(e.getKey()), e.getValue());
            return result;
        }
        throw new ScriptRuntimeError(what + ": expected a map, got " + typeName(value));
    }

    // ------------------------------------------------------------------
    // Positions
    // ------------------------------------------------------------------

    public static BlockPos toBlockPos(Object value, String what) {
        if (value instanceof PosValue p) return p.pos;
        if (value instanceof BlockPos p) return p;
        if (value instanceof VecValue v) return BlockPos.ofFloored(v.vec);
        if (value instanceof List<?> list && list.size() == 3) {
            return new BlockPos(toInt(list.get(0), what + ".x"), toInt(list.get(1), what + ".y"), toInt(list.get(2), what + ".z"));
        }
        if (value instanceof Map<?, ?> map) {
            return new BlockPos(toInt(map.get("x"), what + ".x"), toInt(map.get("y"), what + ".y"), toInt(map.get("z"), what + ".z"));
        }
        throw new ScriptRuntimeError(what + ": expected a block position like pos(x, y, z), got " + typeName(value));
    }

    public static Vec3d toVec3d(Object value, String what) {
        if (value instanceof VecValue v) return v.vec;
        if (value instanceof PosValue p) return p.center();
        if (value instanceof Vec3d v) return v;
        if (value instanceof List<?> list && list.size() == 3) {
            return new Vec3d(toDouble(list.get(0), what + ".x"), toDouble(list.get(1), what + ".y"), toDouble(list.get(2), what + ".z"));
        }
        if (value instanceof Map<?, ?> map) {
            return new Vec3d(toDouble(map.get("x"), what + ".x"), toDouble(map.get("y"), what + ".y"), toDouble(map.get("z"), what + ".z"));
        }
        throw new ScriptRuntimeError(what + ": expected a vector like vec(x, y, z), got " + typeName(value));
    }

    public static Vector3d toVector3d(Object value, String what) {
        Vec3d v = toVec3d(value, what);
        return new Vector3d(v.x, v.y, v.z);
    }

    // ------------------------------------------------------------------
    // Directions
    // ------------------------------------------------------------------

    public static Direction toDirection(Object value, String what) {
        if (value instanceof String s) {
            return switch (s.trim().toLowerCase()) {
                case "north", "-z" -> Direction.NORTH;
                case "south", "+z" -> Direction.SOUTH;
                case "west", "-x" -> Direction.WEST;
                case "east", "+x" -> Direction.EAST;
                case "up", "top", "+y" -> Direction.UP;
                case "down", "bottom", "-y" -> Direction.DOWN;
                default -> throw new ScriptRuntimeError(what + ": unknown direction '" + s + "' (valid: north, south, east, west, up, down)");
            };
        }
        if (value instanceof VecValue v) return Direction.getFacing(v.vec.x, v.vec.y, v.vec.z);
        if (value instanceof List<?> list && list.size() == 3) {
            return Direction.getFacing(toDouble(list.get(0), what), toDouble(list.get(1), what), toDouble(list.get(2), what));
        }
        if (value instanceof Map<?, ?> map) {
            return Direction.getFacing(toDouble(map.get("x"), what), toDouble(map.get("y"), what), toDouble(map.get("z"), what));
        }
        throw new ScriptRuntimeError(what + ": expected a direction string or vector, got " + typeName(value));
    }

    public static Direction directionTowardPlayer(BlockPos pos) {
        var mc = meteordevelopment.meteorclient.MeteorClient.mc;
        if (mc.player == null) return Direction.UP;
        Vec3d eye = mc.player.getEyePos();
        double dx = eye.x - (pos.getX() + 0.5);
        double dy = eye.y - (pos.getY() + 0.5);
        double dz = eye.z - (pos.getZ() + 0.5);
        double ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz);
        if (ay >= ax && ay >= az) return dy >= 0 ? Direction.UP : Direction.DOWN;
        if (ax >= az) return dx >= 0 ? Direction.EAST : Direction.WEST;
        return dz >= 0 ? Direction.SOUTH : Direction.NORTH;
    }

    public static String directionName(Direction d) {
        return d.getName();
    }

    // ------------------------------------------------------------------
    // Registry ids
    // ------------------------------------------------------------------

    public static Identifier identifier(String id) {
        if (id == null) return null;
        id = id.trim();
        if (id.isEmpty()) return null;
        if (!id.contains(":")) id = "minecraft:" + id;
        return Identifier.tryParse(id);
    }

    public static String normalizeId(String id) {
        Identifier identifier = identifier(id);
        return identifier == null ? id : identifier.toString();
    }

    public static Item parseItem(String id, String what) {
        Identifier identifier = identifier(id);
        if (identifier == null || !Registries.ITEM.containsId(identifier)) {
            throw new ScriptRuntimeError(what + ": unknown item id '" + id + "'");
        }
        return Registries.ITEM.get(identifier);
    }

    public static Block parseBlock(String id, String what) {
        Identifier identifier = identifier(id);
        if (identifier == null || !Registries.BLOCK.containsId(identifier)) {
            throw new ScriptRuntimeError(what + ": unknown block id '" + id + "'");
        }
        return Registries.BLOCK.get(identifier);
    }

    public static String itemId(Item item) {
        return Registries.ITEM.getId(item).toString();
    }

    public static String blockId(Block block) {
        return Registries.BLOCK.getId(block).toString();
    }

    public static String itemId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "minecraft:air";
        return Registries.ITEM.getId(stack.getItem()).toString();
    }

    public static <T> T idFromRegistry(Registry<T> registry, String id) {
        Identifier identifier = identifier(id);
        if (identifier == null || !registry.containsId(identifier)) return null;
        return registry.get(identifier);
    }

    // ------------------------------------------------------------------
    // Misc
    // ------------------------------------------------------------------

    public static List<Object> mutableList(Object... values) {
        List<Object> list = new ArrayList<>(values.length);
        for (Object value : values) list.add(value);
        return list;
    }

    public static Map<String, Object> mutableMap() {
        return new LinkedHashMap<>();
    }

    public static Object normalizeJsNumber(Number n) {
        if (n instanceof Integer || n instanceof Long || n instanceof Short || n instanceof Byte) return n.longValue();
        return n.doubleValue();
    }
}
