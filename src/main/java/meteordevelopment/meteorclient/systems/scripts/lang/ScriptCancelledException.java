package meteordevelopment.meteorclient.systems.scripts.lang;

/**
 * Thrown when a running script is cancelled (its module was disabled, the player left the world, ...).
 *
 * <p>Cancellation is never caught by script-level {@code try/catch}; {@code finally} blocks still run.
 * The interpreter raises this exception whenever {@link ScriptContext#checkCancelled()} does, at loop
 * back edges and before function calls.</p>
 */
@SuppressWarnings("serial")
public final class ScriptCancelledException extends RuntimeException {
    public ScriptCancelledException() {
        super("Script cancelled");
    }

    public ScriptCancelledException(String message) {
        super(message == null ? "Script cancelled" : message);
    }
}
