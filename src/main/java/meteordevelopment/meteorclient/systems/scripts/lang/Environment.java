package meteordevelopment.meteorclient.systems.scripts.lang;

import java.util.HashMap;
import java.util.Map;

/**
 * A lexical scope: a map of variable names to values with a parent scope. Lookups walk outward;
 * declarations always go into the current scope.
 */
final class Environment {
    private final Environment parent;
    private final Map<String, Object> variables = new HashMap<>();

    Environment(Environment parent) {
        this.parent = parent;
    }

    /** True if the variable is declared directly in this scope (not an enclosing one). */
    boolean hasLocal(String name) {
        return variables.containsKey(name);
    }

    /** Declares a variable in this scope. Returns {@code false} if it is already declared here. */
    boolean define(String name, Object value) {
        if (variables.containsKey(name)) return false;
        variables.put(name, value);
        return true;
    }

    /** True if the variable is declared in this scope or any enclosing scope. */
    boolean isDefined(String name) {
        for (Environment env = this; env != null; env = env.parent) {
            if (env.variables.containsKey(name)) return true;
        }
        return false;
    }

    /** Reads a variable; the caller must have checked {@link #isDefined(String)}. */
    Object get(String name) {
        for (Environment env = this; env != null; env = env.parent) {
            if (env.variables.containsKey(name)) return env.variables.get(name);
        }
        throw new IllegalStateException("Variable '" + name + "' is not defined");
    }

    /** Assigns to the nearest enclosing declaration. Returns {@code false} if the name is undeclared. */
    boolean assign(String name, Object value) {
        for (Environment env = this; env != null; env = env.parent) {
            if (env.variables.containsKey(name)) {
                env.variables.put(name, value);
                return true;
            }
        }
        return false;
    }
}
