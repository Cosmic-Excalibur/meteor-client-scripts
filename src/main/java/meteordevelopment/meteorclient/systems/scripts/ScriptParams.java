/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.settings.BlockListSetting;
import meteordevelopment.meteorclient.settings.BlockPosListSetting;
import meteordevelopment.meteorclient.settings.BlockPosSetting;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.ItemListSetting;
import meteordevelopment.meteorclient.settings.ItemSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringListSetting;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.settings.Vector3dSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.scripts.api.ItemValue;
import meteordevelopment.meteorclient.systems.scripts.api.PosValue;
import meteordevelopment.meteorclient.systems.scripts.api.ScriptValues;
import meteordevelopment.meteorclient.systems.scripts.api.VecValue;
import meteordevelopment.meteorclient.systems.scripts.lang.ParamDecl;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptProgram;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.util.math.BlockPos;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Maps script {@code param} declarations onto Meteor settings and converts values between the
 * script world and setting types.
 */
public final class ScriptParams {
    private ScriptParams() {}

    public enum Type {
        INT("int"),
        DOUBLE("double"),
        BOOL("bool"),
        STRING("string"),
        BLOCK_POS("blockPos"),
        BLOCK_POS_LIST("blockPosList"),
        VEC3("vec3"),
        ITEM("item"),
        ITEM_LIST("itemList"),
        BLOCK_LIST("blockList"),
        STRING_LIST("stringList");

        public final String keyword;

        Type(String keyword) {
            this.keyword = keyword;
        }

        public static Type fromKeyword(String keyword) {
            for (Type t : values()) {
                if (t.keyword.equals(keyword)) return t;
            }
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Validation at import time
    // ------------------------------------------------------------------

    public static void validateProgram(ScriptProgram program) {
        Set<String> names = new LinkedHashSet<>();
        for (ParamDecl decl : program.params) {
            String where = "param '" + decl.name + "'" + (decl.line > 0 ? " (line " + decl.line + ")" : "");
            if (decl.name == null || decl.name.isBlank()) throw new IllegalArgumentException(where + ": missing name");
            if (!names.add(decl.name)) throw new IllegalArgumentException(where + ": duplicate parameter name");
            if (decl.description == null) throw new IllegalArgumentException(where + ": missing description string");

            Type type = Type.fromKeyword(decl.type);
            if (type == null) {
                throw new IllegalArgumentException(where + ": unknown type '" + decl.type + "' (valid types: int, double, bool, string, blockPos, blockPosList, vec3, item, itemList, blockList, stringList)");
            }

            if (decl.hasRange) {
                if (!Double.isFinite(decl.rangeMin) || !Double.isFinite(decl.rangeMax)) {
                    throw new IllegalArgumentException(where + ": range bounds must be finite numbers");
                }
                if (decl.rangeMin > decl.rangeMax) {
                    throw new IllegalArgumentException(where + ": range min " + ScriptValues.formatDouble(decl.rangeMin) + " is greater than max " + ScriptValues.formatDouble(decl.rangeMax));
                }
                if (type == Type.BOOL || type == Type.BLOCK_POS || type == Type.VEC3 || type == Type.ITEM) {
                    throw new IllegalArgumentException(where + ": type '" + type.keyword + "' does not support range");
                }
                if (type == Type.INT) {
                    if (decl.rangeMin != Math.rint(decl.rangeMin) || decl.rangeMax != Math.rint(decl.rangeMax)) {
                        throw new IllegalArgumentException(where + ": int range bounds must be integers");
                    }
                    if (decl.rangeMin < Integer.MIN_VALUE || decl.rangeMin > Integer.MAX_VALUE
                        || decl.rangeMax < Integer.MIN_VALUE || decl.rangeMax > Integer.MAX_VALUE) {
                        throw new IllegalArgumentException(where + ": int range bounds must fit in a 32-bit signed integer");
                    }
                }
            }

            try {
                convertDefault(type, decl);
                validateDefaultRange(type, decl, decl.defaultValue);
            } catch (ScriptRuntimeError | IllegalArgumentException e) {
                throw new IllegalArgumentException(where + ": " + e.getMessage());
            }
        }
    }

    private static void validateDefaultRange(Type type, ParamDecl decl, Object value) {
        if (!decl.hasRange) return;
        String problem = validateRange(type, decl, value);
        if (problem != null) throw new IllegalArgumentException(problem);
    }

    /** Validates a raw default literal against its declared type and returns its setting value. */
    public static Object convertDefault(Type type, ParamDecl decl) {
        Object v = decl.defaultValue;
        if (v == null) throw new IllegalArgumentException("default value is required");

        return switch (type) {
            case INT -> {
                if (!(v instanceof Long l)) throw new IllegalArgumentException("default must be an integer literal");
                if (l < Integer.MIN_VALUE || l > Integer.MAX_VALUE) throw new IllegalArgumentException("default integer out of range: " + l);
                yield l.intValue();
            }
            case DOUBLE -> {
                if (v instanceof Long l) yield l.doubleValue();
                if (v instanceof Double d) yield d;
                throw new IllegalArgumentException("default must be a number");
            }
            case BOOL -> {
                if (v instanceof Boolean b) yield b;
                throw new IllegalArgumentException("default must be true or false");
            }
            case STRING -> {
                if (v instanceof String s) yield s;
                throw new IllegalArgumentException("default must be a string");
            }
            case BLOCK_POS -> {
                List<?> list = asNumberList(v, 3, "blockPos default must be [x, y, z]");
                yield new BlockPos(intOf(list.get(0)), intOf(list.get(1)), intOf(list.get(2)));
            }
            case BLOCK_POS_LIST -> blockPosList(v, "blockPosList default must be a list of [x, y, z] integer lists");
            case VEC3 -> {
                List<?> list = asNumberList(v, 3, "vec3 default must be [x, y, z]");
                yield new Vector3d(numOf(list.get(0)), numOf(list.get(1)), numOf(list.get(2)));
            }
            case ITEM -> {
                if (!(v instanceof String s)) throw new IllegalArgumentException("item default must be an item id string");
                yield ScriptValues.parseItem(s, "default item");
            }
            case ITEM_LIST -> {
                List<String> ids = stringList(v, "itemList default must be a list of item id strings");
                List<Item> items = new ArrayList<>(ids.size());
                for (String id : ids) items.add(ScriptValues.parseItem(id, "default itemList"));
                yield items;
            }
            case BLOCK_LIST -> {
                List<String> ids = stringList(v, "blockList default must be a list of block id strings");
                List<Block> blocks = new ArrayList<>(ids.size());
                for (String id : ids) blocks.add(ScriptValues.parseBlock(id, "default blockList"));
                yield blocks;
            }
            case STRING_LIST -> new ArrayList<>(stringList(v, "stringList default must be a list of strings"));
        };
    }

    private static List<?> asNumberList(Object v, int size, String message) {
        if (!(v instanceof List<?> list) || list.size() != size) throw new IllegalArgumentException(message);
        for (Object o : list) {
            if (!(o instanceof Number)) throw new IllegalArgumentException(message);
        }
        return list;
    }

    private static List<BlockPos> blockPosList(Object v, String message) {
        if (!(v instanceof List<?> list)) throw new IllegalArgumentException(message);
        List<BlockPos> result = new ArrayList<>(list.size());
        for (Object element : list) {
            if (!(element instanceof List<?> point) || point.size() != 3) throw new IllegalArgumentException(message);
            try {
                result.add(new BlockPos(intOf(point.get(0)), intOf(point.get(1)), intOf(point.get(2))));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(message + " (" + e.getMessage() + ")");
            }
        }
        return result;
    }

    private static List<String> stringList(Object v, String message) {
        if (!(v instanceof List<?> list)) throw new IllegalArgumentException(message);
        List<String> result = new ArrayList<>(list.size());
        for (Object o : list) {
            if (!(o instanceof String s)) throw new IllegalArgumentException(message);
            result.add(s);
        }
        return result;
    }

    private static int intOf(Object o) {
        if (o instanceof Long l) {
            if (l < Integer.MIN_VALUE || l > Integer.MAX_VALUE) throw new IllegalArgumentException("coordinate out of int range: " + l);
            return l.intValue();
        }
        if (o instanceof Double d && d == Math.rint(d)) return d.intValue();
        throw new IllegalArgumentException("expected an integer coordinate, got " + o);
    }

    private static double numOf(Object o) {
        if (o instanceof Number n) return n.doubleValue();
        throw new IllegalArgumentException("expected a number, got " + o);
    }

    // ------------------------------------------------------------------
    // Range helpers
    // ------------------------------------------------------------------

    private static String validateRange(Type type, ParamDecl decl, Object value) {
        if (!decl.hasRange) return null;

        switch (type) {
            case INT -> {
                long l = ScriptValues.toLong(value, "int value");
                if (l < decl.rangeMin || l > decl.rangeMax) {
                    return "value " + l + " is out of range " + fmt(decl.rangeMin) + ".." + fmt(decl.rangeMax);
                }
            }
            case DOUBLE -> {
                double d = ScriptValues.toDouble(value, "double value");
                if (d < decl.rangeMin || d > decl.rangeMax) {
                    return "value " + ScriptValues.formatDouble(d) + " is out of range " + fmt(decl.rangeMin) + ".." + fmt(decl.rangeMax);
                }
            }
            case STRING -> {
                int len = ((String) value).length();
                if (len < decl.rangeMin || len > decl.rangeMax) {
                    return "string length " + len + " is out of range " + fmt(decl.rangeMin) + ".." + fmt(decl.rangeMax);
                }
            }
            case ITEM_LIST, BLOCK_LIST, STRING_LIST, BLOCK_POS_LIST -> {
                int size = ((List<?>) value).size();
                if (size < decl.rangeMin || size > decl.rangeMax) {
                    return "list size " + size + " is out of range " + fmt(decl.rangeMin) + ".." + fmt(decl.rangeMax);
                }
            }
            default -> {
            }
        }

        return null;
    }

    private static String fmt(double d) {
        return ScriptValues.formatDouble(d);
    }

    // ------------------------------------------------------------------
    // Settings creation
    // ------------------------------------------------------------------

    public static void buildSettings(ScriptModule module, ScriptProgram program, Map<String, Setting<?>> out) {
        if (program.params.isEmpty()) return;

        SettingGroup sg = module.settings.createGroup("Parameters");

        for (ParamDecl decl : program.params) {
            Type type = Type.fromKeyword(decl.type);
            if (type == null) continue;

            String description = decl.description;
            if (decl.hasRange) {
                description = description + " (range: " + fmt(decl.rangeMin) + ".." + fmt(decl.rangeMax) + ")";
            }

            Setting<?> setting = switch (type) {
                case INT -> {
                    IntSetting.Builder b = new IntSetting.Builder().name(decl.name).description(description).defaultValue((Integer) convertDefault(type, decl));
                    if (decl.hasRange) b.range((int) decl.rangeMin, (int) decl.rangeMax).sliderRange((int) decl.rangeMin, (int) decl.rangeMax);
                    else b.noSlider();
                    yield b.build();
                }
                case DOUBLE -> {
                    DoubleSetting.Builder b = new DoubleSetting.Builder().name(decl.name).description(description).defaultValue((Double) convertDefault(type, decl));
                    if (decl.hasRange) b.range(decl.rangeMin, decl.rangeMax).sliderRange(decl.rangeMin, decl.rangeMax);
                    else b.noSlider();
                    yield b.build();
                }
                case BOOL -> new BoolSetting.Builder().name(decl.name).description(description).defaultValue((Boolean) convertDefault(type, decl)).build();
                case STRING -> {
                    String def = (String) convertDefault(type, decl);
                    AtomicReference<Setting<?>> ref = new AtomicReference<>();
                    Object[] lastValid = { def };
                    boolean[] reverting = { false };
                    int maxLen = decl.hasRange ? (int) decl.rangeMax : Integer.MAX_VALUE;
                    StringSetting.Builder b = new StringSetting.Builder()
                        .name(decl.name)
                        .description(description)
                        .defaultValue(def)
                        .filter((text, c) -> text.length() < maxLen);
                    if (decl.hasRange) {
                        b.onChanged(v -> checkAndRevert(decl, type, v, ref, lastValid, reverting));
                    }
                    StringSetting s = b.build();
                    ref.set(s);
                    yield s;
                }
                case BLOCK_POS -> new BlockPosSetting.Builder().name(decl.name).description(description).defaultValue((BlockPos) convertDefault(type, decl)).build();
                case BLOCK_POS_LIST -> {
                    @SuppressWarnings("unchecked")
                    List<BlockPos> def = (List<BlockPos>) convertDefault(type, decl);
                    AtomicReference<Setting<?>> ref = new AtomicReference<>();
                    Object[] lastValid = { new ArrayList<>(def) };
                    boolean[] reverting = { false };
                    BlockPosListSetting.Builder b = new BlockPosListSetting.Builder().name(decl.name).description(description).defaultValue(new ArrayList<>(def));
                    if (decl.hasRange) b.onChanged(v -> checkAndRevert(decl, type, v, ref, lastValid, reverting));
                    BlockPosListSetting s = b.build();
                    ref.set(s);
                    yield s;
                }
                case VEC3 -> new Vector3dSetting.Builder().name(decl.name).description(description).defaultValue((Vector3d) convertDefault(type, decl)).noSlider().build();
                case ITEM -> new ItemSetting.Builder().name(decl.name).description(description).defaultValue((Item) convertDefault(type, decl)).build();
                case ITEM_LIST -> {
                    @SuppressWarnings("unchecked")
                    List<Item> def = (List<Item>) convertDefault(type, decl);
                    AtomicReference<Setting<?>> ref = new AtomicReference<>();
                    Object[] lastValid = { new ArrayList<>(def) };
                    boolean[] reverting = { false };
                    ItemListSetting.Builder b = new ItemListSetting.Builder().name(decl.name).description(description).defaultValue(new ArrayList<>(def));
                    if (decl.hasRange) b.onChanged(v -> checkAndRevert(decl, type, v, ref, lastValid, reverting));
                    ItemListSetting s = b.build();
                    ref.set(s);
                    yield s;
                }
                case BLOCK_LIST -> {
                    @SuppressWarnings("unchecked")
                    List<Block> def = (List<Block>) convertDefault(type, decl);
                    AtomicReference<Setting<?>> ref = new AtomicReference<>();
                    Object[] lastValid = { new ArrayList<>(def) };
                    boolean[] reverting = { false };
                    BlockListSetting.Builder b = new BlockListSetting.Builder().name(decl.name).description(description).defaultValue(new ArrayList<>(def));
                    if (decl.hasRange) b.onChanged(v -> checkAndRevert(decl, type, v, ref, lastValid, reverting));
                    BlockListSetting s = b.build();
                    ref.set(s);
                    yield s;
                }
                case STRING_LIST -> {
                    @SuppressWarnings("unchecked")
                    List<String> def = (List<String>) convertDefault(type, decl);
                    AtomicReference<Setting<?>> ref = new AtomicReference<>();
                    Object[] lastValid = { new ArrayList<>(def) };
                    boolean[] reverting = { false };
                    StringListSetting.Builder b = new StringListSetting.Builder().name(decl.name).description(description).defaultValue(new ArrayList<>(def));
                    if (decl.hasRange) b.onChanged(v -> checkAndRevert(decl, type, v, ref, lastValid, reverting));
                    StringListSetting s = b.build();
                    ref.set(s);
                    yield s;
                }
            };

            if (setting == null) continue;

            setting.module = module;
            setting.section = decl.group;
            sg.add(setting);
            out.put(decl.name, setting);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void checkAndRevert(ParamDecl decl, Type type, Object value, AtomicReference<Setting<?>> ref, Object[] lastValid, boolean[] reverting) {
        if (reverting[0] || ref.get() == null) return;

        String problem = validateRange(type, decl, value);
        if (problem != null) {
            reverting[0] = true;
            try {
                Object previous = copyValue(lastValid[0]);
                ((Setting) ref.get()).set(previous);
            } catch (Exception e) {
                MeteorClient.LOG.warn("Failed to revert out-of-range parameter '{}'", decl.name, e);
            } finally {
                reverting[0] = false;
            }

            MeteorClient.LOG.warn("Parameter '{}' was reset: {}", decl.name, problem);
            return;
        }

        lastValid[0] = copyValue(value);
    }

    private static Object copyValue(Object value) {
        if (value instanceof List<?> list) return new ArrayList<>(list);
        if (value instanceof Vector3d v) return new Vector3d(v);
        return value;
    }

    // ------------------------------------------------------------------
    // Script <-> setting conversion
    // ------------------------------------------------------------------

    public static Object readScriptValue(Setting<?> setting) {
        Object raw = setting.getRawValue();
        return toScriptValue(setting, raw);
    }

    public static Object toScriptValue(Setting<?> setting, Object raw) {
        if (setting instanceof IntSetting) return ((Number) raw).longValue();
        if (setting instanceof DoubleSetting) return ((Number) raw).doubleValue();
        if (setting instanceof BoolSetting) return raw;
        if (setting instanceof StringSetting) return raw;
        if (setting instanceof BlockPosSetting) return new PosValue((BlockPos) raw);
        if (setting instanceof Vector3dSetting) {
            Vector3d v = (Vector3d) raw;
            return new VecValue(v.x, v.y, v.z);
        }
        if (setting instanceof ItemSetting) return ScriptValues.itemId((Item) raw);
        if (setting instanceof ItemListSetting) {
            List<Object> result = new ArrayList<>();
            for (Object item : (List<?>) raw) result.add(ScriptValues.itemId((Item) item));
            return result;
        }
        if (setting instanceof BlockListSetting) {
            List<Object> result = new ArrayList<>();
            for (Object block : (List<?>) raw) result.add(ScriptValues.blockId((Block) block));
            return result;
        }
        if (setting instanceof StringListSetting) {
            return new ArrayList<>((List<?>) raw);
        }
        if (setting instanceof BlockPosListSetting) {
            List<Object> result = new ArrayList<>();
            for (Object pos : (List<?>) raw) result.add(new PosValue((BlockPos) pos));
            return result;
        }
        if (setting instanceof EnumSetting<?>) return String.valueOf(raw);
        return ScriptValues.toStr(raw);
    }

    /** Converts a script value into the Java type expected by the setting. */
    public static Object toSettingValue(Setting<?> setting, Object value, String what) {
        if (value == null) throw new ScriptRuntimeError(what + ": null is not a valid value");

        if (setting instanceof IntSetting s) {
            long l = ScriptValues.toLong(value, what);
            if (l < s.min || l > s.max) throw new ScriptRuntimeError(what + ": value " + l + " is out of range " + s.min + ".." + s.max);
            return (int) l;
        }
        if (setting instanceof DoubleSetting s) {
            double d = ScriptValues.toDouble(value, what);
            if (d < s.min || d > s.max) throw new ScriptRuntimeError(what + ": value " + ScriptValues.formatDouble(d) + " is out of range " + ScriptValues.formatDouble(s.min) + ".." + ScriptValues.formatDouble(s.max));
            return d;
        }
        if (setting instanceof BoolSetting) return ScriptValues.toStrictBool(value, what);
        if (setting instanceof StringSetting) {
            if (value instanceof String s) return s;
            throw new ScriptRuntimeError(what + ": expected a string, got " + ScriptValues.typeName(value));
        }
        if (setting instanceof BlockPosSetting) return ScriptValues.toBlockPos(value, what);
        if (setting instanceof Vector3dSetting) return ScriptValues.toVector3d(value, what);
        if (setting instanceof ItemSetting) return toItem(value, what);
        if (setting instanceof ItemListSetting) {
            List<Object> list = ScriptValues.toList(value, what);
            List<Item> items = new ArrayList<>(list.size());
            for (int i = 0; i < list.size(); i++) items.add(toItem(list.get(i), what + "[" + i + "]"));
            return items;
        }
        if (setting instanceof BlockListSetting) {
            List<Object> list = ScriptValues.toList(value, what);
            List<Block> blocks = new ArrayList<>(list.size());
            for (int i = 0; i < list.size(); i++) blocks.add(toBlock(list.get(i), what + "[" + i + "]"));
            return blocks;
        }
        if (setting instanceof StringListSetting) {
            List<Object> list = ScriptValues.toList(value, what);
            List<String> strings = new ArrayList<>(list.size());
            for (int i = 0; i < list.size(); i++) strings.add(ScriptValues.toStr(list.get(i)));
            return strings;
        }
        if (setting instanceof BlockPosListSetting) {
            List<Object> list = ScriptValues.toList(value, what);
            List<BlockPos> positions = new ArrayList<>(list.size());
            for (int i = 0; i < list.size(); i++) positions.add(ScriptValues.toBlockPos(list.get(i), what + "[" + i + "]"));
            return positions;
        }
        if (setting instanceof EnumSetting<?> s) {
            if (value instanceof String str) {
                for (String suggestion : s.getSuggestions()) {
                    if (suggestion.equalsIgnoreCase(str)) {
                        Object def = s.getDefaultValue();
                        if (def instanceof Enum<?> e) {
                            @SuppressWarnings({"unchecked", "rawtypes"})
                            Object parsed = Enum.valueOf((Class<? extends Enum>) e.getClass(), suggestion);
                            return parsed;
                        }
                    }
                }
                throw new ScriptRuntimeError(what + ": invalid option '" + str + "' (valid: " + String.join(", ", s.getSuggestions()) + ")");
            }
            throw new ScriptRuntimeError(what + ": expected one of " + String.join(", ", s.getSuggestions()));
        }

        throw new ScriptRuntimeError(what + ": setting '" + setting.name + "' has type " + setting.getClass().getSimpleName() + " which scripts cannot modify");
    }

    private static Item toItem(Object value, String what) {
        if (value instanceof Item item) return item;
        if (value instanceof ItemValue itemValue) return itemValue.stack.getItem();
        if (value instanceof String s) return ScriptValues.parseItem(s, what);
        throw new ScriptRuntimeError(what + ": expected an item id or item, got " + ScriptValues.typeName(value));
    }

    private static Block toBlock(Object value, String what) {
        if (value instanceof Block block) return block;
        if (value instanceof String s) return ScriptValues.parseBlock(s, what);
        throw new ScriptRuntimeError(what + ": expected a block id, got " + ScriptValues.typeName(value));
    }

    // ------------------------------------------------------------------
    // Script parameter access (params.* / self.getParam / self.setParam)
    // ------------------------------------------------------------------

    public static ParamDecl findDecl(ScriptModule module, String name) {
        if (module.definition().program == null) return null;
        for (ParamDecl decl : module.definition().program.params) {
            if (decl.name.equals(name)) return decl;
        }
        return null;
    }

    public static Object getParam(ScriptModule module, String name) {
        Setting<?> setting = module.paramSettings().get(name);
        if (setting == null) {
            throw new ScriptRuntimeError("Unknown parameter '" + name + "' (available: " + String.join(", ", module.paramSettings().keySet()) + ")");
        }
        ParamDecl decl = findDecl(module, name);
        Object raw = setting.getRawValue();
        if (decl != null) {
            String problem = validateRange(Type.fromKeyword(decl.type), decl, raw);
            if (problem != null) throw new ScriptRuntimeError("Parameter '" + name + "': " + problem);
        }
        return toScriptValue(setting, raw);
    }

    public static void setParam(ScriptModule module, String name, Object scriptValue) {
        Setting<?> setting = module.paramSettings().get(name);
        if (setting == null) {
            throw new ScriptRuntimeError("Unknown parameter '" + name + "' (available: " + String.join(", ", module.paramSettings().keySet()) + ")");
        }
        ParamDecl decl = findDecl(module, name);
        Type type = decl == null ? null : Type.fromKeyword(decl.type);

        Object converted = toSettingValue(setting, scriptValue, "parameter '" + name + "'");
        if (decl != null) {
            String problem = validateRange(type, decl, converted);
            if (problem != null) throw new ScriptRuntimeError("Parameter '" + name + "': " + problem);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        boolean ok = ((Setting) setting).set(converted);
        if (!ok) throw new ScriptRuntimeError("Parameter '" + name + "': value rejected by the setting");
    }

    public static String validateCurrent(ScriptModule module) {
        if (module.definition().program == null) return "Script has no program";
        for (ParamDecl decl : module.definition().program.params) {
            Setting<?> setting = module.paramSettings().get(decl.name);
            if (setting == null) return "missing setting for parameter '" + decl.name + "'";
            Object raw = setting.getRawValue();
            Type type = Type.fromKeyword(decl.type);
            String problem;
            try {
                problem = validateRange(type, decl, raw);
            } catch (Exception e) {
                problem = e.getMessage();
            }
            if (problem != null) return "parameter '" + decl.name + "': " + problem;
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Module borrowing / module parameter overrides
    // ------------------------------------------------------------------

    /**
     * Snapshots every setting of a module (deep-copying mutable values) so that borrowed execution
     * cannot mutate the module's real settings, even through direct list/vector mutation.
     */
    public static Map<Setting<?>, Object> snapshotSettings(Module module) {
        Map<Setting<?>, Object> snapshot = new IdentityHashMap<>();
        for (SettingGroup group : module.settings) {
            for (Setting<?> setting : group) {
                Object raw = setting.getRawValue();
                if (raw == null) continue;
                if (setting instanceof ItemListSetting || setting instanceof BlockListSetting || setting instanceof StringListSetting || setting instanceof BlockPosListSetting) {
                    snapshot.put(setting, new ArrayList<>((List<?>) raw));
                } else if (setting instanceof Vector3dSetting v) {
                    Vector3d vec = v.getRawValue();
                    snapshot.put(setting, new Vector3d(vec.x, vec.y, vec.z));
                } else {
                    snapshot.put(setting, raw);
                }
            }
        }
        return snapshot;
    }

    /**
     * Builds the override map for a borrowed module: a full snapshot of its settings plus the
     * script-supplied overrides.
     */
    public static Map<Setting<?>, Object> buildOverrides(Module module, Object rawOverrides) {
        Map<Setting<?>, Object> overrides = snapshotSettings(module);

        if (rawOverrides == null) return overrides;

        Map<String, Object> map = ScriptValues.toMap(rawOverrides, "overrides");
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            Setting<?> setting = module.settings.get(entry.getKey());
            if (setting == null) {
                List<String> names = new ArrayList<>();
                for (SettingGroup group : module.settings) for (Setting<?> s : group) names.add(s.name);
                throw new ScriptRuntimeError("Module '" + module.name + "' has no setting '" + entry.getKey() + "' (available: " + String.join(", ", names) + ")");
            }

            String what = "override '" + entry.getKey() + "' for module '" + module.name + "'";
            Object converted = toSettingValue(setting, entry.getValue(), what);

            if (module instanceof ScriptModule sm) {
                ParamDecl decl = findDecl(sm, setting.name);
                if (decl != null) {
                    String problem = validateRange(Type.fromKeyword(decl.type), decl, converted);
                    if (problem != null) throw new ScriptRuntimeError(what + ": " + problem);
                }
            }

            overrides.put(setting, converted);
        }

        return overrides;
    }

    /** Applies a script value to a module setting (used by modules.set / module.set). */
    public static void setModuleSetting(Module module, String settingName, Object scriptValue) {
        Setting<?> setting = module.settings.get(settingName);
        if (setting == null) {
            List<String> names = new ArrayList<>();
            for (SettingGroup group : module.settings) for (Setting<?> s : group) names.add(s.name);
            throw new ScriptRuntimeError("Module '" + module.name + "' has no setting '" + settingName + "' (available: " + String.join(", ", names) + ")");
        }

        String what = "setting '" + settingName + "' of module '" + module.name + "'";
        Object converted = toSettingValue(setting, scriptValue, what);

        if (module instanceof ScriptModule sm) {
            ParamDecl decl = findDecl(sm, settingName);
            if (decl != null) {
                String problem = validateRange(Type.fromKeyword(decl.type), decl, converted);
                if (problem != null) throw new ScriptRuntimeError(what + ": " + problem);
            }
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        boolean ok = ((Setting) setting).set(converted);
        if (!ok) throw new ScriptRuntimeError(what + ": value rejected by the setting");
    }

    /**
     * Reads a module setting as a script value. While the module is borrowed by this script this
     * returns the temporary override value; use {@link #getModuleSettingRaw} to inspect the real
     * (stored) value without overrides.
     */
    public static Object getModuleSetting(Module module, String settingName) {
        Setting<?> setting = moduleSetting(module, settingName);
        return toScriptValue(setting, setting.get());
    }

    /** Reads a module setting's real stored value, ignoring any temporary borrow overrides. */
    public static Object getModuleSettingRaw(Module module, String settingName) {
        Setting<?> setting = moduleSetting(module, settingName);
        return toScriptValue(setting, setting.getRawValue());
    }

    private static Setting<?> moduleSetting(Module module, String settingName) {
        Setting<?> setting = module.settings.get(settingName);
        if (setting == null) {
            List<String> names = new ArrayList<>();
            for (SettingGroup group : module.settings) for (Setting<?> s : group) names.add(s.name);
            throw new ScriptRuntimeError("Module '" + module.name + "' has no setting '" + settingName + "' (available: " + String.join(", ", names) + ")");
        }
        return setting;
    }

    public static List<String> settingNames(Module module) {
        List<String> names = new ArrayList<>();
        for (SettingGroup group : module.settings) for (Setting<?> s : group) names.add(s.name);
        return names;
    }

    /** Human-readable summary of a setting's current value (used by module.info). */
    public static String describeSetting(Setting<?> setting) {
        return ScriptValues.toStr(toScriptValue(setting, setting.getRawValue()));
    }

    @SuppressWarnings("unused")
    private static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }
}
