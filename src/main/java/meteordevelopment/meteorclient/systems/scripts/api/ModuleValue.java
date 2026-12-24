/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.ModuleBorrow;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.scripts.ScriptModule;
import meteordevelopment.meteorclient.systems.scripts.ScriptParams;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptContext;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptHostValue;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptNativeFunction;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Handle to a Meteor module (built-in or script) exposed to scripts. */
public final class ModuleValue implements ScriptHostValue {
    private final Module module;
    private final ScriptApi api;

    public ModuleValue(Module module, ScriptApi api) {
        this.module = module;
        this.api = api;
    }

    public Module module() {
        return module;
    }

    private boolean isSelf() {
        return api.runtime().getModule() == module;
    }

    private void ensureNotSelf(String action) {
        if (isSelf()) throw new ScriptRuntimeError("Cannot " + action + " the currently running script module through modules." + action + "(); use self.disable() instead");
    }

    private Map<Setting<?>, Object> overrides(Object raw) {
        if (module instanceof ScriptModule) {
            throw new ScriptRuntimeError("Module '" + module.name + "' is a script module and cannot be borrowed or run as a sub-module");
        }
        return ScriptParams.buildOverrides(module, raw);
    }

    @Override
    public Object getMember(String name, ScriptContext ctx) {
        return switch (name) {
            case "name" -> module.name;
            case "title" -> module.title;
            case "description" -> module.description;
            case "category" -> module.category.name;
            case "active" -> module.isActive();
            case "borrowed" -> ModuleBorrow.isAttached(module);
            case "script" -> module instanceof ScriptModule;
            case "scriptId" -> module instanceof ScriptModule sm ? sm.scriptId() : null;
            case "file" -> module instanceof ScriptModule sm ? sm.definition().fileName : null;
            case "running" -> module instanceof ScriptModule sm && sm.isRunning();
            case "settings", "settingNames", "params" -> ScriptParams.settingNames(module);
            case "get", "getParam" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("module.get(settingName) expects a setting name");
                return ScriptParams.getModuleSetting(module, String.valueOf(args.get(0)));
            };
            case "getRaw", "getParamRaw" -> (ScriptNativeFunction) (args, c) -> {
                if (args.isEmpty()) throw new ScriptRuntimeError("module.getRaw(settingName) expects a setting name");
                return ScriptParams.getModuleSettingRaw(module, String.valueOf(args.get(0)));
            };
            case "set", "setParam" -> (ScriptNativeFunction) (args, c) -> {
                if (args.size() < 2) throw new ScriptRuntimeError("module.set(settingName, value) expects 2 arguments");
                String settingName = String.valueOf(args.get(0));
                Object value = args.get(1);
                if (!isSelf() && ModuleBorrow.isAttached(module)) {
                    throw new ScriptRuntimeError("Module '" + module.name + "' is currently borrowed by a script; detach it before changing its settings");
                }
                return api.client(() -> {
                    ScriptParams.setModuleSetting(module, settingName, value);
                    return ScriptParams.getModuleSetting(module, settingName);
                });
            };
            case "has" -> (ScriptNativeFunction) (args, c) -> !args.isEmpty() && module.settings.get(String.valueOf(args.get(0))) != null;
            case "activate" -> (ScriptNativeFunction) (args, c) -> activate();
            case "deactivate" -> (ScriptNativeFunction) (args, c) -> deactivate();
            case "toggle" -> (ScriptNativeFunction) (args, c) -> toggle();
            case "run" -> (ScriptNativeFunction) (args, c) -> {
                ensureNotSelf("run");
                Object raw = args.isEmpty() ? null : args.get(0);
                Map<Setting<?>, Object> ov = overrides(raw);
                api.client(() -> {
                    try {
                        ModuleBorrow.runOnce(module, ov);
                    } catch (RuntimeException e) {
                        throw new ScriptRuntimeError("Module '" + module.name + "' failed while running: " + e.getMessage());
                    }
                    return null;
                });
                return true;
            };
            case "attach" -> (ScriptNativeFunction) (args, c) -> attach(args.isEmpty() ? null : args.get(0));
            case "detach" -> (ScriptNativeFunction) (args, c) -> detach();
            case "info" -> (ScriptNativeFunction) (args, c) -> {
                api.chat(module.title, args.isEmpty() ? "" : ScriptValues.toStr(args.get(0)), Formatting.GRAY);
                return null;
            };
            case "warn" -> (ScriptNativeFunction) (args, c) -> {
                api.chat(module.title, args.isEmpty() ? "" : ScriptValues.toStr(args.get(0)), Formatting.YELLOW);
                return null;
            };
            case "error" -> (ScriptNativeFunction) (args, c) -> {
                api.chat(module.title, args.isEmpty() ? "" : ScriptValues.toStr(args.get(0)), Formatting.RED);
                return null;
            };
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on module (available: name, title, description, category, active, borrowed, script, scriptId, file, running, settings, get(), getRaw(), set(), has(), activate(), deactivate(), toggle(), run(), attach(), detach(), info(), warn(), error())");
        };
    }

    @Override
    public void setMember(String name, Object value, ScriptContext ctx) {
        if (name.equals("active")) {
            if (ScriptValues.toStrictBool(value, "module.active")) activate();
            else deactivate();
            return;
        }
        throw new ScriptRuntimeError("Cannot set member '" + name + "' on module (only 'active' is writable)");
    }

    public boolean activate() {
        if (isSelf()) return true;
        if (ModuleBorrow.isAttached(module)) {
            throw new ScriptRuntimeError("Module '" + module.name + "' is currently borrowed by a script; detach it before activating it");
        }
        return api.client(() -> {
            if (!module.isActiveRaw()) module.toggle();
            if (module instanceof ScriptModule sm && sm.definition().error != null) {
                throw new ScriptRuntimeError("Cannot activate script module '" + module.title + "': " + sm.definition().error);
            }
            return module.isActiveRaw();
        });
    }

    public boolean deactivate() {
        if (isSelf()) {
            api.selfStop();
            return true; // unreachable
        }
        if (ModuleBorrow.isAttached(module)) {
            throw new ScriptRuntimeError("Module '" + module.name + "' is currently borrowed by a script; detach it before deactivating it");
        }
        return api.client(() -> {
            if (module.isActiveRaw()) module.toggle();
            return !module.isActiveRaw();
        });
    }

    public boolean toggle() {
        if (isSelf()) {
            api.selfStop();
            return true; // unreachable
        }
        if (ModuleBorrow.isAttached(module)) {
            throw new ScriptRuntimeError("Module '" + module.name + "' is currently borrowed by a script; detach it before toggling it");
        }
        return api.client(() -> {
            module.toggle();
            return module.isActiveRaw();
        });
    }

    private boolean attach(Object rawOverrides) {
        ensureNotSelf("attach");
        Map<Setting<?>, Object> ov = overrides(rawOverrides);
        api.client(() -> {
            try {
                ModuleBorrow.attach(module, api.runtime().getOwner(), ov);
            } catch (IllegalStateException e) {
                throw new ScriptRuntimeError(e.getMessage());
            } catch (RuntimeException e) {
                throw new ScriptRuntimeError("Failed to attach module '" + module.name + "': " + e.getMessage());
            }
            return null;
        });
        return true;
    }

    private boolean detach() {
        ensureNotSelf("detach");
        return api.client(() -> {
            ModuleBorrow.Attachment attachment = ModuleBorrow.getAttachment(module);
            if (attachment == null) throw new ScriptRuntimeError("Module '" + module.name + "' is not attached");
            if (attachment.owner != api.runtime().getOwner()) throw new ScriptRuntimeError("Module '" + module.name + "' is attached by another script");
            ModuleBorrow.detach(attachment);
            return true;
        });
    }

    @Override
    public String scriptType() {
        return "module";
    }

    @Override
    public String scriptDisplay() {
        return "Module(" + module.name + (module.isActiveRaw() ? " active" : "") + ")";
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ModuleValue m && m.module == module;
    }

    @Override
    public int hashCode() {
        return Objects.hash(module.name);
    }

    @Override
    public String toString() {
        return "ModuleValue[" + module.name + "]";
    }
}
