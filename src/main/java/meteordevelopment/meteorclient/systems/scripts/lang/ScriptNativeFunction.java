package meteordevelopment.meteorclient.systems.scripts.lang;

import java.util.List;

/**
 * A function implemented by the host. It can be supplied as a global (for example {@code sleep}) or
 * returned from host values/functions (for example {@code world.useBlock}).
 *
 * <p>Arguments passed by the interpreter are normalised: integers are {@link Long}, floating point
 * values are {@link Double}, booleans are {@link Boolean}, strings are {@link String}, lists are
 * mutable {@link java.util.ArrayList} and maps are mutable {@link java.util.LinkedHashMap} with
 * string keys and values already in script form; host objects are passed through as
 * {@link ScriptHostValue}.</p>
 *
 * <p>Throw a {@link ScriptRuntimeError} (or {@code IllegalArgumentException} etc., which the
 * interpreter wraps) for script-level failures, and throw {@link ScriptCancelledException} when the
 * operation was cancelled. Returning {@code null} is fine.</p>
 */
@FunctionalInterface
public interface ScriptNativeFunction {
    Object call(List<Object> args, ScriptContext ctx);
}
