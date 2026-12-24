package meteordevelopment.meteorclient.systems.scripts.lang;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Runtime value model for MCScript and the operations on it.
 *
 * <p>Canonical Java representations: {@code null}, {@link Boolean}, {@link Long} (int),
 * {@link Double} (double), {@link String}, {@link ArrayList} (list), {@link LinkedHashMap} with
 * string keys (map), {@link ScriptHostValue} (host object) and {@link ScriptNativeFunction} (host or
 * bound method function). User-defined functions are not values.</p>
 */
final class Values {
    private static final double LONG_LIMIT = 0x1p63; // 2^63, exactly representable as a double

    private Values() {
    }

    // ------------------------------------------------------------------
    // Types, truthiness, display
    // ------------------------------------------------------------------

    static String typeName(Object v) {
        if (v == null) return "null";
        if (v instanceof Boolean) return "bool";
        if (v instanceof Long) return "int";
        if (v instanceof Double) return "double";
        if (v instanceof String) return "string";
        if (v instanceof List) return "list";
        if (v instanceof Map) return "map";
        if (v instanceof ScriptHostValue host) {
            String type = host.scriptType();
            return type == null || type.isEmpty() ? "object" : type;
        }
        if (v instanceof FunctionRef || v instanceof BuiltinRef || v instanceof ScriptNativeFunction) return "function";
        return "object";
    }

    static boolean isNumber(Object v) {
        return v instanceof Long || v instanceof Double;
    }

    /** Truthiness rules from LANGUAGE_SPEC 4.2. */
    static boolean truthy(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean b) return b;
        if (v instanceof Long l) return l != 0L;
        if (v instanceof Double d) return d != 0.0; // NaN is not 0.0 and is therefore truthy
        if (v instanceof String s) return !s.isEmpty();
        if (v instanceof List<?> l) return !l.isEmpty();
        if (v instanceof Map<?, ?> m) return !m.isEmpty();
        return true; // host objects, functions
    }

    /** Display string rules from LANGUAGE_SPEC 4.4. */
    static String display(Object v) {
        StringBuilder sb = new StringBuilder();
        appendDisplay(sb, v);
        return sb.toString();
    }

    private static void appendDisplay(StringBuilder sb, Object v) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof Boolean b) {
            sb.append(b ? "true" : "false");
        } else if (v instanceof Long l) {
            sb.append(l.longValue());
        } else if (v instanceof Double d) {
            sb.append(formatDouble(d));
        } else if (v instanceof String s) {
            sb.append(s);
        } else if (v instanceof List<?> list) {
            sb.append('[');
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(", ");
                appendDisplay(sb, list.get(i));
            }
            sb.append(']');
        } else if (v instanceof Map<?, ?> map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (!first) sb.append(", ");
                first = false;
                appendDisplay(sb, e.getKey());
                sb.append(": ");
                appendDisplay(sb, e.getValue());
            }
            sb.append('}');
        } else if (v instanceof ScriptHostValue host) {
            String s = host.scriptDisplay();
            sb.append(s == null ? "null" : s);
        } else if (v instanceof FunctionRef ref) {
            sb.append("<function ").append(ref.name).append('>');
        } else if (v instanceof BuiltinRef ref) {
            sb.append("<function ").append(ref.name).append('>');
        } else if (v instanceof ScriptNativeFunction) {
            sb.append("<function>");
        } else {
            sb.append(v);
        }
    }

    /**
     * Formats a double without unnecessary fractional zeros: {@code 1.0 -> "1"}, {@code 1.5 -> "1.5"},
     * {@code -0.0 -> "0"}, non-finite values as {@code NaN}/{@code Infinity}/{@code -Infinity}.
     */
    static String formatDouble(double d) {
        if (Double.isNaN(d)) return "NaN";
        if (Double.isInfinite(d)) return d > 0 ? "Infinity" : "-Infinity";
        return BigDecimal.valueOf(d).stripTrailingZeros().toPlainString();
    }

    // ------------------------------------------------------------------
    // Equality and comparison
    // ------------------------------------------------------------------

    /**
     * Equality rules from LANGUAGE_SPEC 4.3: numbers by numeric value (including long/double mixes),
     * strings by content, booleans by value, null to itself, lists/maps by reference, host values via
     * {@link Objects#equals}, different kinds never equal.
     */
    static boolean equalsValue(Object a, Object b) {
        if (a == null || b == null) return a == b;
        if (isNumber(a)) {
            if (!isNumber(b)) return false;
            return numCompare(a, b) == 0;
        }
        if (a instanceof Boolean) return b instanceof Boolean && a.equals(b);
        if (a instanceof String) return b instanceof String && a.equals(b);
        if (a instanceof List) return b instanceof List && a == b;
        if (a instanceof Map) return b instanceof Map && a == b;
        if (a instanceof ScriptHostValue) return b instanceof ScriptHostValue && Objects.equals(a, b);
        if (a instanceof ScriptNativeFunction || a instanceof FunctionRef || a instanceof BuiltinRef) {
            return (b instanceof ScriptNativeFunction || b instanceof FunctionRef || b instanceof BuiltinRef) && a == b;
        }
        return false;
    }

    /**
     * Numeric comparison of two numbers. Returns -1, 0 or 1, or 2 when the comparison is unordered
     * (either side is NaN). Long/double comparisons are exact (no lossy conversion).
     */
    static int numCompare(Object a, Object b) {
        if (a instanceof Long la && b instanceof Long lb) return Long.compare(la, lb);
        if (a instanceof Double da && b instanceof Double db) {
            double x = da.doubleValue();
            double y = db.doubleValue();
            if (x < y) return -1;
            if (x > y) return 1;
            if (x == y) return 0;
            return 2; // at least one NaN
        }
        if (a instanceof Long la && b instanceof Double db) return compareLongDouble(la, db);
        if (a instanceof Double da && b instanceof Long lb) return -compareLongDouble(lb, da);
        throw new ScriptRuntimeError("Expected numbers, got " + typeName(a) + " and " + typeName(b));
    }

    private static int compareLongDouble(long l, double d) {
        if (Double.isNaN(d)) return 2;
        if (d == Double.POSITIVE_INFINITY) return -1;
        if (d == Double.NEGATIVE_INFINITY) return 1;
        return BigDecimal.valueOf(l).compareTo(new BigDecimal(d));
    }

    /**
     * Comparison for {@code < <= > >=}: numbers numerically, strings lexicographically (UTF-16 code
     * units), anything else raises a runtime error. Returns 2 for unordered numeric comparisons.
     */
    static int compareValues(Object a, Object b, String operator) {
        if (isNumber(a) && isNumber(b)) return numCompare(a, b);
        if (a instanceof String sa && b instanceof String sb) return sa.compareTo(sb);
        throw new ScriptRuntimeError("Cannot compare " + typeName(a) + " and " + typeName(b) + " with '" + operator + "'");
    }

    // ------------------------------------------------------------------
    // Arithmetic
    // ------------------------------------------------------------------

    static double asDouble(Object v) {
        if (v instanceof Double d) return d;
        if (v instanceof Long l) return (double) l;
        throw new ScriptRuntimeError("Expected a number, got " + typeName(v));
    }

    static Object add(Object a, Object b) {
        if (a instanceof String || b instanceof String) return display(a) + display(b);
        if (a instanceof List<?> la && b instanceof List<?> lb) {
            ArrayList<Object> result = new ArrayList<>(la.size() + lb.size());
            result.addAll(la);
            result.addAll(lb);
            return result;
        }
        if (isNumber(a) && isNumber(b)) {
            if (a instanceof Long la && b instanceof Long lb) return la + lb;
            return asDouble(a) + asDouble(b);
        }
        throw new ScriptRuntimeError("Cannot apply '+' to " + typeName(a) + " and " + typeName(b));
    }

    static Object subtract(Object a, Object b) {
        if (isNumber(a) && isNumber(b)) {
            if (a instanceof Long la && b instanceof Long lb) return la - lb;
            return asDouble(a) - asDouble(b);
        }
        throw new ScriptRuntimeError("Cannot apply '-' to " + typeName(a) + " and " + typeName(b));
    }

    static Object multiply(Object a, Object b) {
        if (isNumber(a) && isNumber(b)) {
            if (a instanceof Long la && b instanceof Long lb) return la * lb;
            return asDouble(a) * asDouble(b);
        }
        throw new ScriptRuntimeError("Cannot apply '*' to " + typeName(a) + " and " + typeName(b));
    }

    static Object divide(Object a, Object b) {
        if (isNumber(a) && isNumber(b)) {
            if (a instanceof Long la && b instanceof Long lb) {
                if (lb == 0L) throw new ScriptRuntimeError("Division by zero");
                return la / lb; // truncates toward zero
            }
            double divisor = asDouble(b);
            if (divisor == 0.0) throw new ScriptRuntimeError("Division by zero");
            return asDouble(a) / divisor;
        }
        throw new ScriptRuntimeError("Cannot apply '/' to " + typeName(a) + " and " + typeName(b));
    }

    static Object modulo(Object a, Object b) {
        if (isNumber(a) && isNumber(b)) {
            if (a instanceof Long la && b instanceof Long lb) {
                if (lb == 0L) throw new ScriptRuntimeError("Division by zero");
                return la % lb; // remainder, sign follows the dividend
            }
            double divisor = asDouble(b);
            if (divisor == 0.0) throw new ScriptRuntimeError("Division by zero");
            return asDouble(a) % divisor;
        }
        throw new ScriptRuntimeError("Cannot apply '%' to " + typeName(a) + " and " + typeName(b));
    }

    static Object negate(Object v) {
        if (v instanceof Long l) return -l;
        if (v instanceof Double d) return -d;
        throw new ScriptRuntimeError("Cannot apply unary '-' to " + typeName(v));
    }

    /** Computes {@code old + 1} or {@code old - 1} for {@code ++}/{@code --}, preserving the numeric type. */
    static Object step(Object old, boolean increment) {
        if (old instanceof Long l) return increment ? l + 1L : l - 1L;
        if (old instanceof Double d) return increment ? d + 1.0 : d - 1.0;
        throw new ScriptRuntimeError("Cannot " + (increment ? "increment" : "decrement") + " value of type " + typeName(old));
    }

    // ------------------------------------------------------------------
    // Explicit conversions: int(x), double(x)
    // ------------------------------------------------------------------

    static long toInt(Object v) {
        if (v instanceof Long l) return l;
        if (v instanceof Double d) {
            if (Double.isNaN(d)) throw new ScriptRuntimeError("Cannot convert NaN to int");
            if (Double.isInfinite(d)) throw new ScriptRuntimeError("Cannot convert " + formatDouble(d) + " to int");
            if (d < -LONG_LIMIT || d >= LONG_LIMIT) {
                throw new ScriptRuntimeError("Cannot convert double " + formatDouble(d) + " to int (out of 64-bit integer range)");
            }
            return (long) d.doubleValue(); // truncates toward zero
        }
        if (v instanceof Boolean b) return b ? 1L : 0L;
        if (v instanceof String s) {
            String trimmed = s.trim();
            if (!trimmed.isEmpty()) {
                try {
                    return Long.parseLong(trimmed);
                } catch (NumberFormatException ignored) {
                }
            }
            throw new ScriptRuntimeError("Cannot convert string " + quote(s) + " to int");
        }
        throw new ScriptRuntimeError("Cannot convert " + typeName(v) + " to int");
    }

    static double toDouble(Object v) {
        if (v instanceof Double d) return d;
        if (v instanceof Long l) return (double) l;
        if (v instanceof Boolean b) return b ? 1.0 : 0.0;
        if (v instanceof String s) {
            String trimmed = s.trim();
            if (!trimmed.isEmpty()) {
                try {
                    return Double.parseDouble(trimmed);
                } catch (NumberFormatException ignored) {
                }
            }
            throw new ScriptRuntimeError("Cannot convert string " + quote(s) + " to double");
        }
        throw new ScriptRuntimeError("Cannot convert " + typeName(v) + " to double");
    }

    // ------------------------------------------------------------------
    // Collection helpers
    // ------------------------------------------------------------------

    /** Snapshots a list (elements), string (characters) or map (keys in insertion order) for for-in. */
    static ArrayList<Object> iterableSnapshot(Object v) {
        if (v instanceof List<?> list) return new ArrayList<>(list);
        if (v instanceof String s) {
            ArrayList<Object> chars = new ArrayList<>(s.length());
            for (int i = 0; i < s.length(); i++) chars.add(String.valueOf(s.charAt(i)));
            return chars;
        }
        if (v instanceof Map<?, ?> map) return new ArrayList<>(map.keySet());
        throw new ScriptRuntimeError("Cannot iterate over " + typeName(v) + " (expected list, string, or map)");
    }

    static int normalizeIndex(Object key, int length, String what) {
        if (!(key instanceof Long raw)) {
            throw new ScriptRuntimeError(what + " index must be an integer, got " + typeName(key));
        }
        long index = raw < 0 ? raw + length : raw;
        if (index < 0 || index >= length) {
            throw new ScriptRuntimeError(what + " index " + raw + " out of bounds for length " + length);
        }
        return (int) index;
    }

    static int normalizeInsertIndex(Object key, int length) {
        if (!(key instanceof Long raw)) {
            throw new ScriptRuntimeError("List insert index must be an integer, got " + typeName(key));
        }
        long index = raw < 0 ? raw + length : raw;
        if (index < 0 || index > length) {
            throw new ScriptRuntimeError("List insert index " + raw + " out of bounds for length " + length);
        }
        return (int) index;
    }

    /** JS-style slice index: negative counts from the end, out-of-range values are clamped. */
    static int normalizeSliceIndex(Object key, int length) {
        if (!(key instanceof Long raw)) {
            throw new ScriptRuntimeError("slice() indices must be integers, got " + typeName(key));
        }
        long index = raw < 0 ? raw + length : raw;
        if (index < 0) index = 0;
        if (index > length) index = length;
        return (int) index;
    }

    static long requireLong(Object v, String what) {
        if (v instanceof Long l) return l;
        throw new ScriptRuntimeError(what + " expects an integer, got " + typeName(v));
    }

    static String requireString(Object v, String what) {
        if (v instanceof String s) return s;
        throw new ScriptRuntimeError(what + " expects a string, got " + typeName(v));
    }

    static ArrayList<Object> splitString(String s, String separator) {
        ArrayList<Object> result = new ArrayList<>();
        if (separator.isEmpty()) {
            for (int i = 0; i < s.length(); i++) result.add(String.valueOf(s.charAt(i)));
            return result;
        }
        int start = 0;
        while (true) {
            int index = s.indexOf(separator, start);
            if (index < 0) {
                result.add(s.substring(start));
                break;
            }
            result.add(s.substring(start, index));
            start = index + separator.length();
        }
        return result;
    }

    static String joinList(List<?> list, String separator) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(separator);
            sb.append(display(list.get(i)));
        }
        return sb.toString();
    }

    /** In-place sort: all-number or all-string lists only; returns the same list. */
    static List<Object> sortList(List<Object> list) {
        if (list.isEmpty()) return list;

        boolean allNumbers = true;
        boolean allStrings = true;
        for (Object v : list) {
            if (!isNumber(v)) allNumbers = false;
            if (!(v instanceof String)) allStrings = false;
        }

        if (allNumbers) {
            list.sort(Values::compareForSortNumbers);
            return list;
        }
        if (allStrings) {
            list.sort((a, b) -> ((String) a).compareTo((String) b));
            return list;
        }

        StringBuilder types = new StringBuilder();
        for (Object v : list) {
            String t = typeName(v);
            if (types.indexOf(t) < 0) {
                if (types.length() > 0) types.append(", ");
                types.append(t);
            }
        }
        throw new ScriptRuntimeError("Cannot sort list: elements must be all numbers or all strings (found " + types + ")");
    }

    private static int compareForSortNumbers(Object a, Object b) {
        int c = numCompare(a, b);
        if (c != 2) return c;
        boolean an = a instanceof Double da && da.isNaN();
        boolean bn = b instanceof Double db && db.isNaN();
        if (an && bn) return 0;
        return an ? 1 : -1; // NaN sorts after every real number
    }

    static String quote(String s) {
        String text = s.length() > 32 ? s.substring(0, 29) + "..." : s;
        return "\"" + text + "\"";
    }

    // ------------------------------------------------------------------
    // Host boundary normalisation
    // ------------------------------------------------------------------

    /**
     * Converts a value coming from the host (a host function return value, a host value member/index,
     * or an entry of {@code hostGlobals}) into the script value model.
     *
     * <p>Numbers become {@link Long}/{@link Double}; {@link ArrayList} and {@link LinkedHashMap}
     * instances are kept (so scripts and hosts can share mutable state) and their contents normalised
     * in place; other lists/maps (including immutable ones) are copied into fresh mutable
     * {@link ArrayList}/{@link LinkedHashMap}s. Host objects and native functions pass through
     * unchanged.</p>
     */
    static Object normalizeHostValue(Object value) {
        if (value == null) return null;
        if (value instanceof Boolean || value instanceof String || value instanceof Long || value instanceof Double) return value;
        if (value instanceof ScriptHostValue || value instanceof ScriptNativeFunction) return value;
        if (value instanceof Integer || value instanceof Short || value instanceof Byte) return ((Number) value).longValue();
        if (value instanceof Float) return ((Number) value).doubleValue();
        if (value instanceof Character ch) return String.valueOf(ch);
        if (value instanceof Number number) return normalizeOtherNumber(number);
        if (value instanceof ArrayList<?> list) return normalizeArrayList(list);
        if (value instanceof List<?> list) return normalizeListCopy(list);
        if (value instanceof LinkedHashMap<?, ?> map) return normalizeLinkedHashMap(map);
        if (value instanceof Map<?, ?> map) return normalizeMapCopy(map);
        throw new ScriptRuntimeError("Host supplied an unsupported value of type " + value.getClass().getName()
            + " (expected null, Boolean, Number, String, List, Map, ScriptHostValue or ScriptNativeFunction)");
    }

    private static Object normalizeOtherNumber(Number number) {
        if (number instanceof BigInteger big) {
            try {
                return big.longValueExact();
            } catch (ArithmeticException e) {
                return big.doubleValue();
            }
        }
        if (number instanceof BigDecimal big) {
            try {
                return big.longValueExact();
            } catch (ArithmeticException e) {
                return big.doubleValue();
            }
        }
        if (number instanceof java.util.concurrent.atomic.AtomicLong || number instanceof java.util.concurrent.atomic.AtomicInteger) {
            return number.longValue();
        }
        return number.doubleValue();
    }

    @SuppressWarnings("unchecked")
    private static Object normalizeArrayList(ArrayList<?> list) {
        ArrayList<Object> target = (ArrayList<Object>) list;
        int size = target.size();
        Object[] normalized = new Object[size];
        for (int i = 0; i < size; i++) normalized[i] = normalizeHostValue(target.get(i));
        try {
            for (int i = 0; i < size; i++) target.set(i, normalized[i]);
            return target;
        } catch (UnsupportedOperationException e) {
            ArrayList<Object> copy = new ArrayList<>(size);
            for (Object v : normalized) copy.add(v);
            return copy;
        }
    }

    private static ArrayList<Object> normalizeListCopy(List<?> list) {
        ArrayList<Object> copy = new ArrayList<>(list.size());
        for (Object v : list) copy.add(normalizeHostValue(v));
        return copy;
    }

    @SuppressWarnings("unchecked")
    private static Object normalizeLinkedHashMap(LinkedHashMap<?, ?> map) {
        LinkedHashMap<String, Object> target = (LinkedHashMap<String, Object>) map;
        List<Map.Entry<String, Object>> normalized = new ArrayList<>(target.size());
        for (Map.Entry<?, ?> e : target.entrySet()) {
            Object key = e.getKey();
            if (!(key instanceof String stringKey)) {
                throw new ScriptRuntimeError("Host map keys must be strings, got " + hostKeyDescription(key));
            }
            normalized.add(new java.util.AbstractMap.SimpleImmutableEntry<>(stringKey, normalizeHostValue(e.getValue())));
        }
        try {
            for (Map.Entry<String, Object> e : normalized) target.put(e.getKey(), e.getValue());
            return target;
        } catch (UnsupportedOperationException e) {
            LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : normalized) copy.put(entry.getKey(), entry.getValue());
            return copy;
        }
    }

    private static LinkedHashMap<String, Object> normalizeMapCopy(Map<?, ?> map) {
        LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : map.entrySet()) {
            Object key = e.getKey();
            if (!(key instanceof String stringKey)) {
                throw new ScriptRuntimeError("Host map keys must be strings, got " + hostKeyDescription(key));
            }
            copy.put(stringKey, normalizeHostValue(e.getValue()));
        }
        return copy;
    }

    private static String hostKeyDescription(Object key) {
        if (key == null) return "null";
        return key.getClass().getSimpleName() + " (" + key + ")";
    }

    /**
     * Converts a script value into the representation passed to host functions. Lists/maps are passed
     * by reference as their canonical mutable {@link ArrayList}/{@link LinkedHashMap} instances so
     * that host mutations are visible to the script.
     */
    static Object normalizeForHost(Object value) {
        if (value == null || value instanceof Boolean || value instanceof String
            || value instanceof Long || value instanceof Double
            || value instanceof ArrayList || value instanceof LinkedHashMap
            || value instanceof ScriptHostValue || value instanceof ScriptNativeFunction) {
            return value;
        }
        if (value instanceof List<?> list) {
            ArrayList<Object> copy = new ArrayList<>(list.size());
            for (Object v : list) copy.add(normalizeForHost(v));
            return copy;
        }
        if (value instanceof Map<?, ?> map) {
            LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (!(e.getKey() instanceof String key)) {
                    throw new ScriptRuntimeError("Map keys must be strings, got " + typeName(e.getKey()));
                }
                copy.put(key, normalizeForHost(e.getValue()));
            }
            return copy;
        }
        if (value instanceof FunctionRef || value instanceof BuiltinRef) {
            throw new ScriptRuntimeError("Functions are not first-class values and cannot be passed to host functions");
        }
        throw new ScriptRuntimeError("Cannot pass value of type " + typeName(value) + " to a host function");
    }
}
