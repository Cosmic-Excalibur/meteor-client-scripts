package meteordevelopment.meteorclient.systems.scripts.lang;

/**
 * Host-provided execution context. The interpreter calls {@link #checkCancelled()} at loop back
 * edges and before user, built-in and host function calls.
 */
@FunctionalInterface
public interface ScriptContext {
    /**
     * Returns immediately when the script may keep running, or throws {@link ScriptCancelledException}
     * when it has been cancelled.
     */
    void checkCancelled();
}
