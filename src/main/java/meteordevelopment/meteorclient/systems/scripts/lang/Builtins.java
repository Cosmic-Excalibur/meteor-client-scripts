package meteordevelopment.meteorclient.systems.scripts.lang;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Language built-in global functions (LANGUAGE_SPEC 5.4). They do not depend on Minecraft.
 * {@code sleep} and the Minecraft namespaces are supplied by the host.
 */
final class Builtins {
    private static final Map<String, int[]> ARITY = new LinkedHashMap<>();
    private static final Set<String> NAMES;

    static {
        ARITY.put("len", new int[]{1, 1});
        ARITY.put("str", new int[]{1, 1});
        ARITY.put("int", new int[]{1, 1});
        ARITY.put("double", new int[]{1, 1});
        ARITY.put("bool", new int[]{1, 1});
        ARITY.put("typeof", new int[]{1, 1});
        ARITY.put("abs", new int[]{1, 1});
        ARITY.put("floor", new int[]{1, 1});
        ARITY.put("ceil", new int[]{1, 1});
        ARITY.put("round", new int[]{1, 1});
        ARITY.put("sqrt", new int[]{1, 1});
        ARITY.put("pow", new int[]{2, 2});
        ARITY.put("min", new int[]{2, -1});
        ARITY.put("max", new int[]{2, -1});
        ARITY.put("clamp", new int[]{3, 3});
        ARITY.put("random", new int[]{0, 0});
        ARITY.put("randInt", new int[]{2, 2});
        ARITY.put("range", new int[]{1, 3});
        ARITY.put("join", new int[]{2, 2});
        ARITY.put("split", new int[]{2, 2});
        ARITY.put("contains", new int[]{2, 2});
        ARITY.put("keys", new int[]{1, 1});
        ARITY.put("values", new int[]{1, 1});
        ARITY.put("fail", new int[]{1, 1});
        ARITY.put("assert", new int[]{1, 2});
        NAMES = java.util.Collections.unmodifiableSet(new LinkedHashSet<>(ARITY.keySet()));
    }

    private Builtins() {
    }

    static boolean isBuiltin(String name) {
        return ARITY.containsKey(name);
    }

    static boolean isTypeof(String name) {
        return "typeof".equals(name);
    }

    static int[] arity(String name) {
        return ARITY.get(name);
    }

    /** Checks the argument count before any argument is evaluated. */
    static void checkArity(String name, int count) {
        BuiltinMethods.checkArity(name + "()", count, ARITY.get(name));
    }

    /**
     * Calls a built-in. Arguments are already evaluated script values; {@code typeof} is handled by
     * the interpreter because it may inspect non-value function references.
     */
    static Object call(String name, List<Object> args) {
        switch (name) {
            case "len":
                return len(args.get(0));
            case "str":
                return Values.display(args.get(0));
            case "int":
                return Values.toInt(args.get(0));
            case "double":
                return Values.toDouble(args.get(0));
            case "bool":
                return Values.truthy(args.get(0));
            case "typeof":
                return Values.typeName(args.get(0));
            case "abs": {
                Object v = requireNumber(args.get(0), "abs()");
                if (v instanceof Long l) return Math.abs(l);
                return Math.abs(((Double) v).doubleValue());
            }
            case "floor":
                return roundLike(args.get(0), "floor()", 0);
            case "ceil":
                return roundLike(args.get(0), "ceil()", 1);
            case "round":
                return roundLike(args.get(0), "round()", 2);
            case "sqrt":
                return Math.sqrt(requireNumber(args.get(0), "sqrt()").doubleValue());
            case "pow": {
                double base = requireNumber(args.get(0), "pow()").doubleValue();
                double exponent = requireNumber(args.get(1), "pow()").doubleValue();
                return Math.pow(base, exponent);
            }
            case "min":
                return minMax(true, args);
            case "max":
                return minMax(false, args);
            case "clamp":
                return clamp(args.get(0), args.get(1), args.get(2));
            case "random":
                return ThreadLocalRandom.current().nextDouble();
            case "randInt":
                return randInt(args.get(0), args.get(1));
            case "range":
                return range(args);
            case "join": {
                if (!(args.get(0) instanceof List<?> list)) {
                    throw new ScriptRuntimeError("join() expects a list as first argument, got " + Values.typeName(args.get(0)));
                }
                return Values.joinList(list, Values.requireString(args.get(1), "join()"));
            }
            case "split":
                return Values.splitString(
                    Values.requireString(args.get(0), "split()"),
                    Values.requireString(args.get(1), "split()"));
            case "contains":
                return contains(args.get(0), args.get(1));
            case "keys":
                return keys(args.get(0));
            case "values":
                return values(args.get(0));
            case "fail": {
                String message = Values.display(args.get(0));
                throw new ScriptRuntimeError(message);
            }
            case "assert": {
                if (Values.truthy(args.get(0))) return null;
                String message = args.size() > 1 ? Values.display(args.get(1)) : "Assertion failed";
                throw new ScriptRuntimeError(message);
            }
            default:
                throw new ScriptRuntimeError("Unknown built-in function '" + name + "'");
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Number requireNumber(Object v, String what) {
        if (v instanceof Number n) return n;
        throw new ScriptRuntimeError(what + " expects a number, got " + Values.typeName(v));
    }

    private static long len(Object v) {
        if (v instanceof String s) return s.length();
        if (v instanceof List<?> l) return l.size();
        if (v instanceof Map<?, ?> m) return m.size();
        throw new ScriptRuntimeError("len() expects a string, list, or map, got " + Values.typeName(v));
    }

    /** Shared implementation of floor/ceil/round: 0 = floor, 1 = ceil, 2 = round. */
    private static Object roundLike(Object v, String name, int mode) {
        if (v instanceof Long l) return l;
        if (v instanceof Double d) {
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                throw new ScriptRuntimeError(name + " cannot convert " + Values.formatDouble(d) + " to int");
            }
            double result;
            if (mode == 0) result = Math.floor(d);
            else if (mode == 1) result = Math.ceil(d);
            else result = (double) Math.round(d);
            if (result < -0x1p63 || result >= 0x1p63) {
                throw new ScriptRuntimeError(name + " result cannot be represented as a 64-bit integer");
            }
            return (long) result;
        }
        throw new ScriptRuntimeError(name + " expects a number, got " + Values.typeName(v));
    }

    private static Object minMax(boolean min, List<Object> args) {
        String name = min ? "min()" : "max()";
        boolean allNumbers = true;
        boolean allStrings = true;
        for (Object v : args) {
            if (!Values.isNumber(v)) allNumbers = false;
            if (!(v instanceof String)) allStrings = false;
        }
        if (!allNumbers && !allStrings) {
            throw new ScriptRuntimeError(name + " arguments must be all numbers or all strings");
        }

        Object best = args.get(0);
        for (int i = 1; i < args.size(); i++) {
            Object candidate = args.get(i);
            int cmp;
            if (allNumbers) {
                cmp = Values.numCompare(candidate, best);
                if (cmp == 2) return Double.NaN; // NaN propagates
            } else {
                cmp = ((String) candidate).compareTo((String) best);
            }
            if (min ? cmp < 0 : cmp > 0) best = candidate;
        }
        return best;
    }

    private static Object clamp(Object x, Object lo, Object hi) {
        if (!Values.isNumber(x) || !Values.isNumber(lo) || !Values.isNumber(hi)) {
            throw new ScriptRuntimeError("clamp() expects numbers, got "
                + Values.typeName(x) + ", " + Values.typeName(lo) + ", " + Values.typeName(hi));
        }
        int bounds = Values.numCompare(lo, hi);
        if (bounds == 2) throw new ScriptRuntimeError("clamp() bounds must not be NaN");
        if (bounds > 0) {
            throw new ScriptRuntimeError("clamp() requires lo <= hi, got " + Values.display(lo) + " > " + Values.display(hi));
        }
        if (Values.numCompare(x, lo) == 2) return x; // NaN stays NaN
        if (Values.numCompare(x, lo) < 0) return lo;
        if (Values.numCompare(x, hi) > 0) return hi;
        return x;
    }

    private static Object randInt(Object loValue, Object hiValue) {
        long lo = Values.requireLong(loValue, "randInt()");
        long hi = Values.requireLong(hiValue, "randInt()");
        if (lo > hi) {
            throw new ScriptRuntimeError("randInt() requires lo <= hi, got " + lo + " > " + hi);
        }
        if (lo == hi) return lo;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        if (hi == Long.MAX_VALUE) {
            return random.nextLong(lo, Long.MAX_VALUE) + (random.nextBoolean() ? 1L : 0L);
        }
        return random.nextLong(lo, hi + 1L);
    }

    private static ArrayList<Object> range(List<Object> args) {
        long start;
        long end;
        long step = 1L;
        if (args.size() == 1) {
            start = 0L;
            end = Values.requireLong(args.get(0), "range()");
        } else if (args.size() == 2) {
            start = Values.requireLong(args.get(0), "range()");
            end = Values.requireLong(args.get(1), "range()");
        } else {
            start = Values.requireLong(args.get(0), "range()");
            end = Values.requireLong(args.get(1), "range()");
            step = Values.requireLong(args.get(2), "range()");
        }
        if (step == 0L) throw new ScriptRuntimeError("range() step must not be 0");

        ArrayList<Object> result = new ArrayList<>();
        if (step > 0) {
            for (long i = start; i < end; ) {
                result.add(i);
                if (i > Long.MAX_VALUE - step) break;
                i += step;
            }
        } else {
            for (long i = start; i > end; ) {
                result.add(i);
                if (i < Long.MIN_VALUE - step) break;
                i += step;
            }
        }
        return result;
    }

    private static Object contains(Object container, Object value) {
        if (container instanceof String s) {
            if (!(value instanceof String v)) {
                throw new ScriptRuntimeError("contains() on a string expects a string value, got " + Values.typeName(value));
            }
            return s.contains(v);
        }
        if (container instanceof List<?> list) {
            for (Object element : list) {
                if (Values.equalsValue(element, value)) return Boolean.TRUE;
            }
            return Boolean.FALSE;
        }
        if (container instanceof Map<?, ?> map) {
            if (!(value instanceof String key)) {
                throw new ScriptRuntimeError("contains() on a map expects a string key, got " + Values.typeName(value));
            }
            return map.containsKey(key);
        }
        throw new ScriptRuntimeError("contains() expects a string, list, or map as first argument, got " + Values.typeName(container));
    }

    private static ArrayList<Object> keys(Object mapValue) {
        if (!(mapValue instanceof Map<?, ?> map)) {
            throw new ScriptRuntimeError("keys() expects a map, got " + Values.typeName(mapValue));
        }
        return new ArrayList<>(map.keySet());
    }

    private static ArrayList<Object> values(Object mapValue) {
        if (!(mapValue instanceof Map<?, ?> map)) {
            throw new ScriptRuntimeError("values() expects a map, got " + Values.typeName(mapValue));
        }
        return new ArrayList<>(map.values());
    }
}
