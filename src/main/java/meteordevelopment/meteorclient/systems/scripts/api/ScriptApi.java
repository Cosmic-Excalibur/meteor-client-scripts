/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.ModuleBorrow;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.scripts.ScriptManager;
import meteordevelopment.meteorclient.systems.scripts.ScriptModule;
import meteordevelopment.meteorclient.systems.scripts.ScriptParams;
import meteordevelopment.meteorclient.systems.scripts.ScriptRuntime;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptCancelledException;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptContext;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptHostValue;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptNativeFunction;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Builds the host globals for one script run: {@code world}, {@code player}, {@code inv},
 * {@code container}, {@code craft}, {@code modules}, {@code self}, {@code params}, {@code chat},
 * {@code log}, {@code os}, {@code http}, {@code json}, {@code items} and helper functions.
 */
public final class ScriptApi {
    private final ScriptRuntime runtime;
    private final ScriptModule module;
    private final WorldApi worldApi;
    private final PlayerApi playerApi;
    private final InventoryApi inventoryApi;
    private final ContainerApi containerApi;
    private final CraftApi craftApi;
    private final SystemApi systemApi;

    private final ScriptHostValue selfValue = new SelfValue();
    private final ScriptHostValue paramsValue = new ParamsValue();
    private final ScriptHostValue modulesValue = new ModulesValue();
    private final ScriptHostValue chatValue = new ChatValue();
    private final ScriptHostValue logValue = new LogValue();
    private final ScriptHostValue cacheValue = new CacheValue();

    /** In-memory script cache shared across deactivations within this client session (per script id). */
    private static final Map<String, String> MEMORY_CACHE = new ConcurrentHashMap<>();

    public ScriptApi(ScriptRuntime runtime) {
        this.runtime = runtime;
        this.module = runtime.getModule();
        this.worldApi = new WorldApi(this);
        this.playerApi = new PlayerApi(this);
        this.inventoryApi = new InventoryApi(this);
        this.containerApi = new ContainerApi(this);
        this.craftApi = new CraftApi(this);
        this.systemApi = new SystemApi(this);
    }

    public ScriptRuntime runtime() {
        return runtime;
    }

    public ScriptModule module() {
        return module;
    }

    public ScriptManager manager() {
        return ScriptManager.get();
    }

    public WorldApi world() {
        return worldApi;
    }

    public PlayerApi player() {
        return playerApi;
    }

    public InventoryApi inv() {
        return inventoryApi;
    }

    public ContainerApi container() {
        return containerApi;
    }

    public CraftApi craft() {
        return craftApi;
    }

    public <T> T client(ScriptRuntime.ClientTask<T> task) {
        return runtime.callOnClient(task);
    }

    public Map<String, Object> createGlobals() {
        Map<String, Object> globals = new LinkedHashMap<>();

        globals.put("world", worldApi);
        globals.put("player", playerApi);
        globals.put("inv", inventoryApi);
        globals.put("container", containerApi);
        globals.put("craft", craftApi);
        globals.put("modules", modulesValue);
        globals.put("self", selfValue);
        globals.put("params", paramsValue);
        globals.put("chat", chatValue);
        globals.put("log", logValue);
        globals.put("cache", cacheValue);
        globals.put("os", systemApi.os());
        globals.put("http", systemApi.http());
        globals.put("json", systemApi.json());
        globals.put("items", systemApi.items());

        globals.put("sleep", (ScriptNativeFunction) (args, c) -> {
            if (args.isEmpty()) throw new ScriptRuntimeError("sleep(ticks) expects a tick count");
            long ticks = ScriptValues.toLong(args.get(0), "sleep(ticks)");
            if (ticks < 0) throw new ScriptRuntimeError("sleep(ticks): ticks must be >= 0");
            runtime.sleepTicks(ticks);
            return null;
        });
        globals.put("sleepMillis", (ScriptNativeFunction) (args, c) -> {
            if (args.isEmpty()) throw new ScriptRuntimeError("sleepMillis(ms) expects milliseconds");
            long ms = ScriptValues.toLong(args.get(0), "sleepMillis(ms)");
            if (ms < 0) throw new ScriptRuntimeError("sleepMillis(ms): ms must be >= 0");
            runtime.sleepMillis(ms);
            return null;
        });

        ScriptNativeFunction posFn = (args, c) -> new PosValue(positionArgs(args, "pos"));
        ScriptNativeFunction vecFn = (args, c) -> new VecValue(vectorArgs(args, "vec"));
        globals.put("pos", posFn);
        globals.put("blockPos", posFn);
        globals.put("vec", vecFn);
        globals.put("vec3", vecFn);

        return globals;
    }

    // ------------------------------------------------------------------
    // Shared helpers
    // ------------------------------------------------------------------

    public void selfStop() {
        runtime.requestSelfStop();
        throw new ScriptCancelledException();
    }

    public void chat(String prefix, String message, Formatting color) {
        runtime.callOnClient(() -> {
            if (mc.player == null && mc.world == null) {
                MeteorClient.LOG.info("[Script: {}] {}", prefix, message);
                return null;
            }

            MutableText text = Text.empty()
                .append(Text.literal("[").formatted(Formatting.GRAY))
                .append(Text.literal(prefix).formatted(Formatting.LIGHT_PURPLE))
                .append(Text.literal("] ").formatted(Formatting.GRAY))
                .append(Text.literal(message == null ? "" : message).formatted(color));
            ChatUtils.sendMsg(text);
            return null;
        });
    }

    private static PosValue parsePosFromObject(Object value, String what) {
        return new PosValue(ScriptValues.toBlockPos(value, what));
    }

    private static VecValue parseVecFromObject(Object value, String what) {
        return new VecValue(ScriptValues.toVec3d(value, what));
    }

    private static net.minecraft.util.math.BlockPos positionArgs(List<Object> args, String what) {
        if (args.size() == 1) return ScriptValues.toBlockPos(args.get(0), what);
        if (args.size() >= 3) return new net.minecraft.util.math.BlockPos(ScriptValues.toInt(args.get(0), what + ".x"), ScriptValues.toInt(args.get(1), what + ".y"), ScriptValues.toInt(args.get(2), what + ".z"));
        throw new ScriptRuntimeError(what + "(x, y, z) expects 3 numbers or a position");
    }

    private static net.minecraft.util.math.Vec3d vectorArgs(List<Object> args, String what) {
        if (args.size() == 1) return ScriptValues.toVec3d(args.get(0), what);
        if (args.size() >= 3) return new net.minecraft.util.math.Vec3d(ScriptValues.toDouble(args.get(0), what + ".x"), ScriptValues.toDouble(args.get(1), what + ".y"), ScriptValues.toDouble(args.get(2), what + ".z"));
        throw new ScriptRuntimeError(what + "(x, y, z) expects 3 numbers or a vector");
    }

    private Module resolveModule(String query) {
        Module m = ScriptManager.get().findModule(query);
        if (m == null) {
            List<String> names = new ArrayList<>();
            for (Module module : Modules.get().getAll()) names.add(module.name);
            names.sort(String::compareToIgnoreCase);
            throw new ScriptRuntimeError("Unknown module '" + query + "'");
        }
        return m;
    }

    private ModuleValue moduleValue(String query) {
        return new ModuleValue(resolveModule(query), this);
    }

    private static Object callMember(ScriptHostValue value, String member, List<Object> args, ScriptContext ctx) {
        Object fn = value.getMember(member, ctx);
        if (!(fn instanceof ScriptNativeFunction nativeFn)) throw new ScriptRuntimeError("Member '" + member + "' is not callable");
        return nativeFn.call(args, ctx);
    }

    // ------------------------------------------------------------------
    // self / params
    // ------------------------------------------------------------------

    private final class SelfValue implements ScriptHostValue {
        @Override
        public Object getMember(String name, ScriptContext ctx) {
            return switch (name) {
                case "name" -> module.name;
                case "id", "scriptId" -> module.scriptId();
                case "title" -> module.title;
                case "description" -> module.description;
                case "file" -> module.definition().fileName;
                case "params" -> paramsValue;
                case "active", "running" -> true;
                case "module" -> new ModuleValue(module, ScriptApi.this);
                case "info" -> (ScriptNativeFunction) (args, c) -> {
                    chat(module.title, args.isEmpty() ? "" : ScriptValues.toStr(args.get(0)), Formatting.GRAY);
                    return null;
                };
                case "warn" -> (ScriptNativeFunction) (args, c) -> {
                    chat(module.title, args.isEmpty() ? "" : ScriptValues.toStr(args.get(0)), Formatting.YELLOW);
                    return null;
                };
                case "error" -> (ScriptNativeFunction) (args, c) -> {
                    chat(module.title, args.isEmpty() ? "" : ScriptValues.toStr(args.get(0)), Formatting.RED);
                    return null;
                };
                case "disable", "stop" -> (ScriptNativeFunction) (args, c) -> {
                    selfStop();
                    return null;
                };
                case "getParam" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.isEmpty()) throw new ScriptRuntimeError("self.getParam(name) expects a parameter name");
                    return ScriptParams.getParam(module, String.valueOf(args.get(0)));
                };
                case "setParam" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.size() < 2) throw new ScriptRuntimeError("self.setParam(name, value) expects 2 arguments");
                    ScriptParams.setParam(module, String.valueOf(args.get(0)), args.get(1));
                    return null;
                };
                case "paramNames" -> (ScriptNativeFunction) (args, c) -> new ArrayList<Object>(module.paramSettings().keySet());
                default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on self (available: name, id, title, description, file, params, active, running, module, info(), warn(), error(), disable(), stop(), getParam(), setParam(), paramNames())");
            };
        }

        @Override
        public String scriptType() {
            return "self";
        }

        @Override
        public String scriptDisplay() {
            return "self(" + module.title + ")";
        }
    }

    private final class ParamsValue implements ScriptHostValue {
        @Override
        public Object getMember(String name, ScriptContext ctx) {
            return ScriptParams.getParam(module, name);
        }

        @Override
        public void setMember(String name, Object value, ScriptContext ctx) {
            ScriptParams.setParam(module, name, value);
        }

        @Override
        public Object getIndex(Object key, ScriptContext ctx) {
            return ScriptParams.getParam(module, String.valueOf(key));
        }

        @Override
        public void setIndex(Object key, Object value, ScriptContext ctx) {
            ScriptParams.setParam(module, String.valueOf(key), value);
        }

        @Override
        public String scriptType() {
            return "params";
        }

        @Override
        public String scriptDisplay() {
            return "params(" + module.paramSettings().keySet() + ")";
        }
    }

    // ------------------------------------------------------------------
    // modules
    // ------------------------------------------------------------------

    private final class ModulesValue implements ScriptHostValue {
        @Override
        public Object getMember(String name, ScriptContext ctx) {
            return switch (name) {
                case "get" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.isEmpty()) throw new ScriptRuntimeError("modules.get(name) expects a module name");
                    return moduleValue(String.valueOf(args.get(0)));
                };
                case "find" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.isEmpty()) throw new ScriptRuntimeError("modules.find(query) expects a query");
                    List<Object> result = new ArrayList<>();
                    for (Module m : ScriptManager.get().findModules(String.valueOf(args.get(0)))) result.add(new ModuleValue(m, ScriptApi.this));
                    return result;
                };
                case "exists" -> (ScriptNativeFunction) (args, c) -> !args.isEmpty() && ScriptManager.get().findModule(String.valueOf(args.get(0))) != null;
                case "list", "all" -> (ScriptNativeFunction) (args, c) -> {
                    String category = args.isEmpty() || args.get(0) == null ? null : String.valueOf(args.get(0));
                    List<Object> result = new ArrayList<>();
                    for (Module m : Modules.get().getAll()) {
                        if (category != null && !m.category.name.equalsIgnoreCase(category)) continue;
                        result.add(new ModuleValue(m, ScriptApi.this));
                    }
                    result.sort((a, b) -> ((ModuleValue) a).module().name.compareToIgnoreCase(((ModuleValue) b).module().name));
                    return result;
                };
                case "byCategory" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.isEmpty()) throw new ScriptRuntimeError("modules.byCategory(name) expects a category name");
                    String category = String.valueOf(args.get(0));
                    List<Object> result = new ArrayList<>();
                    for (Module m : Modules.get().getAll()) {
                        if (m.category.name.equalsIgnoreCase(category)) result.add(new ModuleValue(m, ScriptApi.this));
                    }
                    return result;
                };
                case "active", "isActive" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.isEmpty()) throw new ScriptRuntimeError("modules.active(name) expects a module name");
                    return resolveModule(String.valueOf(args.get(0))).isActive();
                };
                case "activate" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.isEmpty()) throw new ScriptRuntimeError("modules.activate(name) expects a module name");
                    return callMember(moduleValue(String.valueOf(args.get(0))), "activate", List.of(), c);
                };
                case "deactivate" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.isEmpty()) throw new ScriptRuntimeError("modules.deactivate(name) expects a module name");
                    return callMember(moduleValue(String.valueOf(args.get(0))), "deactivate", List.of(), c);
                };
                case "toggle" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.isEmpty()) throw new ScriptRuntimeError("modules.toggle(name) expects a module name");
                    return callMember(moduleValue(String.valueOf(args.get(0))), "toggle", List.of(), c);
                };
                case "getSetting", "getParam" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.size() < 2) throw new ScriptRuntimeError("modules.getSetting(moduleName, settingName) expects 2 arguments");
                    Module target = resolveModule(String.valueOf(args.get(0)));
                    return ScriptParams.getModuleSetting(target, String.valueOf(args.get(1)));
                };
                case "getRawSetting", "getRawParam" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.size() < 2) throw new ScriptRuntimeError("modules.getRawSetting(moduleName, settingName) expects 2 arguments");
                    Module target = resolveModule(String.valueOf(args.get(0)));
                    return ScriptParams.getModuleSettingRaw(target, String.valueOf(args.get(1)));
                };
                case "setSetting", "setParam" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.size() < 3) throw new ScriptRuntimeError("modules.setSetting(moduleName, settingName, value) expects 3 arguments");
                    Module target = resolveModule(String.valueOf(args.get(0)));
                    String settingName = String.valueOf(args.get(1));
                    Object value = args.get(2);
                    if (!(target instanceof ScriptModule) && ModuleBorrow.isAttached(target)) {
                        throw new ScriptRuntimeError("Module '" + target.name + "' is currently borrowed by a script; detach it before changing its settings");
                    }
                    return client(() -> {
                        ScriptParams.setModuleSetting(target, settingName, value);
                        return ScriptParams.getModuleSetting(target, settingName);
                    });
                };
                case "set" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.size() < 3) throw new ScriptRuntimeError("modules.set(moduleName, settingName, value) expects 3 arguments");
                    Module target = resolveModule(String.valueOf(args.get(0)));
                    String settingName = String.valueOf(args.get(1));
                    Object value = args.get(2);
                    if (!(target instanceof ScriptModule) && ModuleBorrow.isAttached(target)) {
                        throw new ScriptRuntimeError("Module '" + target.name + "' is currently borrowed by a script; detach it before changing its settings");
                    }
                    return client(() -> {
                        ScriptParams.setModuleSetting(target, settingName, value);
                        return ScriptParams.getModuleSetting(target, settingName);
                    });
                };
                case "run" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.isEmpty()) throw new ScriptRuntimeError("modules.run(name, overrides?) expects a module name");
                    ModuleValue mv = moduleValue(String.valueOf(args.get(0)));
                    List<Object> runArgs = args.size() > 1 ? List.of(args.get(1)) : List.of();
                    return callMember(mv, "run", runArgs, c);
                };
                case "attach" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.isEmpty()) throw new ScriptRuntimeError("modules.attach(name, overrides?) expects a module name");
                    ModuleValue mv = moduleValue(String.valueOf(args.get(0)));
                    List<Object> attachArgs = args.size() > 1 ? List.of(args.get(1)) : List.of();
                    return callMember(mv, "attach", attachArgs, c);
                };
                case "detach" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.isEmpty()) throw new ScriptRuntimeError("modules.detach(name) expects a module name");
                    return callMember(moduleValue(String.valueOf(args.get(0))), "detach", List.of(), c);
                };
                case "detachAll" -> (ScriptNativeFunction) (args, c) -> {
                    client(() -> {
                        ModuleBorrow.detachAll(runtime.getOwner());
                        return null;
                    });
                    return true;
                };
                default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on modules (available: get(), find(), exists(), list(), byCategory(), active(), activate(), deactivate(), toggle(), set(), setSetting(), getSetting(), getRawSetting(), run(), attach(), detach(), detachAll())");
            };
        }

        @Override
        public String scriptType() {
            return "modules";
        }

        @Override
        public String scriptDisplay() {
            return "modules";
        }
    }

    // ------------------------------------------------------------------
    // chat / log
    // ------------------------------------------------------------------

    private final class ChatValue implements ScriptHostValue {
        @Override
        public Object getMember(String name, ScriptContext ctx) {
            return switch (name) {
                case "info" -> (ScriptNativeFunction) (args, c) -> {
                    chat(module.title, args.isEmpty() ? "" : ScriptValues.toStr(args.get(0)), Formatting.GRAY);
                    return null;
                };
                case "warn", "warning" -> (ScriptNativeFunction) (args, c) -> {
                    chat(module.title, args.isEmpty() ? "" : ScriptValues.toStr(args.get(0)), Formatting.YELLOW);
                    return null;
                };
                case "error", "err" -> (ScriptNativeFunction) (args, c) -> {
                    chat(module.title, args.isEmpty() ? "" : ScriptValues.toStr(args.get(0)), Formatting.RED);
                    return null;
                };
                case "say", "send" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.isEmpty()) throw new ScriptRuntimeError("chat.send(message) expects a message");
                    String msg = ScriptValues.toStr(args.get(0));
                    client(() -> {
                        if (mc.player == null) throw new ScriptRuntimeError("Not in game");
                        ChatUtils.sendPlayerMsg(msg);
                        return null;
                    });
                    return null;
                };
                case "command", "cmd" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.isEmpty()) throw new ScriptRuntimeError("chat.command(command) expects a command");
                    String cmd = ScriptValues.toStr(args.get(0));
                    if (cmd.startsWith("/")) cmd = cmd.substring(1);
                    String finalCmd = cmd;
                    client(() -> {
                        if (mc.player == null) throw new ScriptRuntimeError("Not in game");
                        mc.player.networkHandler.sendChatCommand(finalCmd);
                        return null;
                    });
                    return null;
                };
                default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on chat (available: info(), warn(), error(), send(), command())");
            };
        }

        @Override
        public String scriptType() {
            return "chat";
        }

        @Override
        public String scriptDisplay() {
            return "chat";
        }
    }

    private final class LogValue implements ScriptHostValue {
        private String format(List<Object> args) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < args.size(); i++) {
                if (i > 0) sb.append(' ');
                sb.append(ScriptValues.toStr(args.get(i)));
            }
            return sb.toString();
        }

        @Override
        public Object getMember(String name, ScriptContext ctx) {
            return switch (name) {
                case "info" -> (ScriptNativeFunction) (args, c) -> {
                    // Verbose info logging is opt-in through the script's debug parameter; errors
                    // and warnings below are always written.
                    if (runtime.isDebugEnabled()) MeteorClient.LOG.info("[Script: {}] {}", module.title, format(args));
                    return null;
                };
                case "warn", "warning" -> (ScriptNativeFunction) (args, c) -> {
                    MeteorClient.LOG.warn("[Script: {}] {}", module.title, format(args));
                    return null;
                };
                case "error", "err" -> (ScriptNativeFunction) (args, c) -> {
                    MeteorClient.LOG.error("[Script: {}] {}", module.title, format(args));
                    return null;
                };
                case "debug" -> (ScriptNativeFunction) (args, c) -> {
                    if (runtime.isDebugEnabled()) MeteorClient.LOG.info("[Script: {}] {}", module.title, format(args));
                    return null;
                };
                default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on log (available: info(), warn(), error(), debug())");
            };
        }

        @Override
        public String scriptType() {
            return "log";
        }

        @Override
        public String scriptDisplay() {
            return "log";
        }
    }

    // ------------------------------------------------------------------
    // cache: in-memory key/value store (persists across script activations)
    // ------------------------------------------------------------------

    private final class CacheValue implements ScriptHostValue {
        private String key(String name) {
            return module.scriptId() + ":" + name;
        }

        @Override
        public Object getMember(String name, ScriptContext ctx) {
            return switch (name) {
                case "get", "read" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.isEmpty()) throw new ScriptRuntimeError("cache.get(key) expects a key");
                    return MEMORY_CACHE.get(key(ScriptValues.toStr(args.get(0))));
                };
                case "set", "write" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.size() < 2) throw new ScriptRuntimeError("cache.set(key, value) expects a key and a value");
                    String value = ScriptValues.toStr(args.get(1));
                    if (value == null) MEMORY_CACHE.remove(key(ScriptValues.toStr(args.get(0))));
                    else MEMORY_CACHE.put(key(ScriptValues.toStr(args.get(0))), value);
                    return null;
                };
                case "delete", "remove" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.isEmpty()) throw new ScriptRuntimeError("cache.delete(key) expects a key");
                    return MEMORY_CACHE.remove(key(ScriptValues.toStr(args.get(0)))) != null;
                };
                case "has" -> (ScriptNativeFunction) (args, c) -> {
                    if (args.isEmpty()) throw new ScriptRuntimeError("cache.has(key) expects a key");
                    return MEMORY_CACHE.containsKey(key(ScriptValues.toStr(args.get(0))));
                };
                case "keys" -> (ScriptNativeFunction) (args, c) -> {
                    String prefix = module.scriptId() + ":";
                    List<Object> keys = new ArrayList<>();
                    for (String k : MEMORY_CACHE.keySet()) if (k.startsWith(prefix)) keys.add(k.substring(prefix.length()));
                    return keys;
                };
                case "clear" -> (ScriptNativeFunction) (args, c) -> {
                    String prefix = module.scriptId() + ":";
                    MEMORY_CACHE.keySet().removeIf(k -> k.startsWith(prefix));
                    return null;
                };
                default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on cache (available: get(), set(), delete(), has(), keys(), clear())");
            };
        }

        @Override
        public String scriptType() {
            return "cache";
        }

        @Override
        public String scriptDisplay() {
            return "cache";
        }
    }
}
