package meteordevelopment.meteorclient.systems.scripts.lang;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Built-in methods on strings, lists and maps (LANGUAGE_SPEC 4.4) and their arity tables.
 */
final class BuiltinMethods {
    private static final Map<String, int[]> STRING_ARITY = new LinkedHashMap<>();
    private static final Map<String, int[]> LIST_ARITY = new LinkedHashMap<>();
    private static final Map<String, int[]> MAP_ARITY = new LinkedHashMap<>();

    // Arity entries are {min, max}; max == -1 means unlimited.
    static {
        STRING_ARITY.put("length", new int[]{0, 0});
        STRING_ARITY.put("contains", new int[]{1, 1});
        STRING_ARITY.put("startsWith", new int[]{1, 1});
        STRING_ARITY.put("endsWith", new int[]{1, 1});
        STRING_ARITY.put("indexOf", new int[]{1, 1});
        STRING_ARITY.put("substring", new int[]{1, 2});
        STRING_ARITY.put("slice", new int[]{1, 2});
        STRING_ARITY.put("split", new int[]{1, 1});
        STRING_ARITY.put("trim", new int[]{0, 0});
        STRING_ARITY.put("toLowerCase", new int[]{0, 0});
        STRING_ARITY.put("toUpperCase", new int[]{0, 0});
        STRING_ARITY.put("replace", new int[]{2, 2});
        STRING_ARITY.put("isEmpty", new int[]{0, 0});

        LIST_ARITY.put("length", new int[]{0, 0});
        LIST_ARITY.put("size", new int[]{0, 0});
        LIST_ARITY.put("isEmpty", new int[]{0, 0});
        LIST_ARITY.put("get", new int[]{1, 1});
        LIST_ARITY.put("set", new int[]{2, 2});
        LIST_ARITY.put("add", new int[]{1, 1});
        LIST_ARITY.put("addAll", new int[]{1, 1});
        LIST_ARITY.put("insert", new int[]{2, 2});
        LIST_ARITY.put("removeAt", new int[]{1, 1});
        LIST_ARITY.put("remove", new int[]{1, 1});
        LIST_ARITY.put("contains", new int[]{1, 1});
        LIST_ARITY.put("indexOf", new int[]{1, 1});
        LIST_ARITY.put("clear", new int[]{0, 0});
        LIST_ARITY.put("slice", new int[]{1, 2});
        LIST_ARITY.put("join", new int[]{1, 1});
        LIST_ARITY.put("sort", new int[]{0, 0});
        LIST_ARITY.put("reverse", new int[]{0, 0});

        MAP_ARITY.put("size", new int[]{0, 0});
        MAP_ARITY.put("isEmpty", new int[]{0, 0});
        MAP_ARITY.put("get", new int[]{1, 2});
        MAP_ARITY.put("set", new int[]{2, 2});
        MAP_ARITY.put("has", new int[]{1, 1});
        MAP_ARITY.put("containsKey", new int[]{1, 1});
        MAP_ARITY.put("remove", new int[]{1, 1});
        MAP_ARITY.put("keys", new int[]{0, 0});
        MAP_ARITY.put("values", new int[]{0, 0});
        MAP_ARITY.put("entries", new int[]{0, 0});
        MAP_ARITY.put("clear", new int[]{0, 0});
    }

    private BuiltinMethods() {
    }

    static boolean isStringMethod(String name) {
        return STRING_ARITY.containsKey(name);
    }

    static boolean isListMethod(String name) {
        return LIST_ARITY.containsKey(name);
    }

    static boolean isMapMethod(String name) {
        return MAP_ARITY.containsKey(name);
    }

    /** Comma-separated method names for error messages. */
    static String methodNames(String kind) {
        Map<String, int[]> map = switch (kind) {
            case "string" -> STRING_ARITY;
            case "list" -> LIST_ARITY;
            case "map" -> MAP_ARITY;
            default -> Map.of();
        };
        return String.join(", ", map.keySet());
    }

    /** Returns {min, max} for a method of the given kind, or {@code null} if unknown. */
    static int[] arity(String kind, String name) {
        switch (kind) {
            case "string":
                return STRING_ARITY.get(name);
            case "list":
                return LIST_ARITY.get(name);
            case "map":
                return MAP_ARITY.get(name);
            default:
                return null;
        }
    }

    /** Throws a runtime error with a consistent arity message when {@code got} is outside the range. */
    static void checkArity(String what, int got, int[] arity) {
        int min = arity[0];
        int max = arity[1];
        if (got >= min && (max < 0 || got <= max)) return;

        String expected;
        if (min == 0 && max == 0) {
            expected = "no arguments";
        } else if (min == max) {
            expected = min + (min == 1 ? " argument" : " arguments");
        } else if (max < 0) {
            expected = "at least " + min + " arguments";
        } else {
            expected = min + " to " + max + " arguments";
        }
        throw new ScriptRuntimeError(what + " expects " + expected + ", got " + got);
    }

    /**
     * Invokes a string/list/map method. The caller has already checked cancellation and arity, and
     * arguments are already evaluated script values.
     */
    @SuppressWarnings("unchecked")
    static Object invoke(String kind, Object receiver, String name, List<Object> args) {
        switch (kind) {
            case "string":
                return invokeString((String) receiver, name, args);
            case "list":
                return invokeList((List<Object>) receiver, name, args);
            case "map":
                return invokeMap((Map<String, Object>) receiver, name, args);
            default:
                throw new ScriptRuntimeError("Unknown method kind '" + kind + "'");
        }
    }

    // ------------------------------------------------------------------
    // Strings
    // ------------------------------------------------------------------

    private static Object invokeString(String s, String name, List<Object> args) {
        switch (name) {
            case "length":
                return (long) s.length();
            case "contains":
                return s.contains(Values.requireString(args.get(0), "String.contains()"));
            case "startsWith":
                return s.startsWith(Values.requireString(args.get(0), "String.startsWith()"));
            case "endsWith":
                return s.endsWith(Values.requireString(args.get(0), "String.endsWith()"));
            case "indexOf":
                return (long) s.indexOf(Values.requireString(args.get(0), "String.indexOf()"));
            case "substring": {
                int length = s.length();
                long rawStart = Values.requireLong(args.get(0), "String.substring()");
                long rawEnd = args.size() > 1 ? Values.requireLong(args.get(1), "String.substring()") : length;
                long start = rawStart < 0 ? rawStart + length : rawStart;
                long end = rawEnd < 0 ? rawEnd + length : rawEnd;
                if (start < 0 || end > length || start > end) {
                    throw new ScriptRuntimeError("String.substring() indices out of bounds: start=" + rawStart
                        + ", end=" + rawEnd + ", length=" + length);
                }
                return s.substring((int) start, (int) end);
            }
            case "slice": {
                int length = s.length();
                int start = Values.normalizeSliceIndex(args.get(0), length);
                int end = args.size() > 1 ? Values.normalizeSliceIndex(args.get(1), length) : length;
                if (start >= end) return "";
                return s.substring(start, end);
            }
            case "split":
                return Values.splitString(s, Values.requireString(args.get(0), "String.split()"));
            case "trim":
                return s.trim();
            case "toLowerCase":
                return s.toLowerCase(Locale.ROOT);
            case "toUpperCase":
                return s.toUpperCase(Locale.ROOT);
            case "replace": {
                String oldValue = Values.requireString(args.get(0), "String.replace()");
                String newValue = Values.requireString(args.get(1), "String.replace()");
                return s.replace(oldValue, newValue);
            }
            case "isEmpty":
                return s.isEmpty();
            default:
                throw new ScriptRuntimeError("Unknown string method '" + name + "'");
        }
    }

    // ------------------------------------------------------------------
    // Lists
    // ------------------------------------------------------------------

    private static Object invokeList(List<Object> list, String name, List<Object> args) {
        switch (name) {
            case "length":
            case "size":
                return (long) list.size();
            case "isEmpty":
                return list.isEmpty();
            case "get":
                return list.get(Values.normalizeIndex(args.get(0), list.size(), "List"));
            case "set": {
                int index = Values.normalizeIndex(args.get(0), list.size(), "List");
                list.set(index, args.get(1));
                return null;
            }
            case "add":
                list.add(args.get(0));
                return null;
            case "addAll": {
                if (!(args.get(0) instanceof List<?> other)) {
                    throw new ScriptRuntimeError("List.addAll() expects a list, got " + Values.typeName(args.get(0)));
                }
                list.addAll(other);
                return null;
            }
            case "insert": {
                int index = Values.normalizeInsertIndex(args.get(0), list.size());
                list.add(index, args.get(1));
                return null;
            }
            case "removeAt": {
                int index = Values.normalizeIndex(args.get(0), list.size(), "List");
                return list.remove(index);
            }
            case "remove": {
                Object value = args.get(0);
                for (int i = 0; i < list.size(); i++) {
                    if (Values.equalsValue(list.get(i), value)) {
                        list.remove(i);
                        return Boolean.TRUE;
                    }
                }
                return Boolean.FALSE;
            }
            case "contains": {
                Object value = args.get(0);
                for (Object element : list) {
                    if (Values.equalsValue(element, value)) return Boolean.TRUE;
                }
                return Boolean.FALSE;
            }
            case "indexOf": {
                Object value = args.get(0);
                for (int i = 0; i < list.size(); i++) {
                    if (Values.equalsValue(list.get(i), value)) return (long) i;
                }
                return -1L;
            }
            case "clear":
                list.clear();
                return null;
            case "slice": {
                int length = list.size();
                int start = Values.normalizeSliceIndex(args.get(0), length);
                int end = args.size() > 1 ? Values.normalizeSliceIndex(args.get(1), length) : length;
                if (start >= end) return new ArrayList<>();
                return new ArrayList<>(list.subList(start, end));
            }
            case "join":
                return Values.joinList(list, Values.requireString(args.get(0), "List.join()"));
            case "sort":
                return Values.sortList(list);
            case "reverse":
                Collections.reverse(list);
                return list;
            default:
                throw new ScriptRuntimeError("Unknown list method '" + name + "'");
        }
    }

    // ------------------------------------------------------------------
    // Maps
    // ------------------------------------------------------------------

    private static Object invokeMap(Map<String, Object> map, String name, List<Object> args) {
        switch (name) {
            case "size":
                return (long) map.size();
            case "isEmpty":
                return map.isEmpty();
            case "get": {
                String key = mapKey(args.get(0), "Map.get()");
                if (map.containsKey(key)) return map.get(key);
                return args.size() > 1 ? args.get(1) : null;
            }
            case "set": {
                String key = mapKey(args.get(0), "Map.set()");
                map.put(key, args.get(1));
                return null;
            }
            case "has":
            case "containsKey":
                return map.containsKey(mapKey(args.get(0), "Map." + name + "()"));
            case "remove":
                return map.remove(mapKey(args.get(0), "Map.remove()"));
            case "keys":
                return new ArrayList<>(map.keySet());
            case "values":
                return new ArrayList<>(map.values());
            case "entries": {
                ArrayList<Object> result = new ArrayList<>(map.size());
                for (Map.Entry<String, Object> e : map.entrySet()) {
                    ArrayList<Object> pair = new ArrayList<>(2);
                    pair.add(e.getKey());
                    pair.add(e.getValue());
                    result.add(pair);
                }
                return result;
            }
            case "clear":
                map.clear();
                return null;
            default:
                throw new ScriptRuntimeError("Unknown map method '" + name + "'");
        }
    }

    static String mapKey(Object key, String what) {
        if (key instanceof String s) return s;
        throw new ScriptRuntimeError(what + " key must be a string, got " + Values.typeName(key));
    }
}
