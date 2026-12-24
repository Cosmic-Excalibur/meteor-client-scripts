package meteordevelopment.meteorclient.systems.scripts.lang;

import java.util.ArrayList;
import java.util.List;

/**
 * A script-level runtime error.
 *
 * <p>{@link #value} is the value associated with the error: for {@code throw expr} it is the thrown
 * value, for ordinary runtime errors (division by zero, {@code fail}, {@code assert}, host failures,
 * ...) it is the error message string. A script {@code catch} clause binds its variable to
 * {@link #value}.</p>
 *
 * <p>The interpreter attaches the throw location and, as the error propagates out of user function
 * calls, the script call stack. Each location/frame is attached at most once. Use
 * {@link #formattedMessage()} (or {@link #getMessage()}, which returns the same text) to obtain the
 * user-facing message:</p>
 *
 * <pre>
 * boom
 *   at inner() demo.mcs:2:5
 *   at main() demo.mcs:5:5
 *   at &lt;top-level&gt; demo.mcs:7:1
 * </pre>
 */
@SuppressWarnings("serial")
public final class ScriptRuntimeError extends RuntimeException {
    private static final String TOP_LEVEL = "<top-level>";

    /** The thrown value, or the error message string for ordinary runtime errors. */
    public final Object value;

    private final String rawMessage;
    private String fileName = "<script>";
    private int line = -1;
    private int column = -1;
    private String throwFunction = TOP_LEVEL;
    private final List<String> frames = new ArrayList<>();

    public ScriptRuntimeError(String message) {
        this((Object) message, message);
    }

    public ScriptRuntimeError(Object value, String message) {
        super(message == null ? String.valueOf(value) : message);
        this.value = normalizeValue(value);
        this.rawMessage = message == null ? String.valueOf(value) : message;
    }

    /**
     * Normalises host-supplied thrown values (for example an {@code Integer} literal or an immutable
     * list) into script values when possible, so a catch variable always sees canonical values.
     * Unsupported objects are kept as-is.
     */
    private static Object normalizeValue(Object value) {
        if (value == null) return null;
        try {
            Object normalized = Values.normalizeHostValue(value);
            if (normalized instanceof FunctionRef || normalized instanceof BuiltinRef) return value;
            return normalized;
        } catch (RuntimeException e) {
            return value;
        }
    }

    /** The original error message, without location or call stack. */
    public String rawMessage() {
        return rawMessage;
    }

    /**
     * The full user-facing message: the raw message followed by the throw location and script call
     * stack (innermost first). If the interpreter never attached a location, just the raw message.
     */
    public String formattedMessage() {
        if (line < 0 && frames.isEmpty()) return rawMessage;

        StringBuilder sb = new StringBuilder(rawMessage);
        if (line >= 0) {
            sb.append('\n');
            appendFrame(sb, throwFunction, line, column);
        }
        for (String frame : frames) {
            sb.append('\n').append(frame);
        }
        return sb.toString();
    }

    @Override
    public String getMessage() {
        return formattedMessage();
    }

    // ------------------------------------------------------------------
    // Interpreter-internal location/stack attachment
    // ------------------------------------------------------------------

    boolean hasLocation() {
        return line >= 0;
    }

    /** Attaches the throw site exactly once; later calls are ignored. */
    void setLocation(String fileName, int line, int column, String function) {
        if (this.line >= 0) return;
        this.fileName = fileName == null ? "<script>" : fileName;
        this.line = Math.max(1, line);
        this.column = Math.max(1, column);
        this.throwFunction = function == null ? TOP_LEVEL : function;
    }

    /** Appends one caller frame; called once per user function that the error propagates out of. */
    void addCallFrame(String function, int callLine, int callColumn) {
        StringBuilder sb = new StringBuilder();
        appendFrame(sb, function, Math.max(1, callLine), Math.max(1, callColumn));
        frames.add(sb.toString());
    }

    private void appendFrame(StringBuilder sb, String function, int frameLine, int frameColumn) {
        String fn = (function == null || function.isEmpty() || function.equals(TOP_LEVEL)) ? TOP_LEVEL : function + "()";
        sb.append("  at ").append(fn).append(' ').append(fileName).append(':').append(frameLine).append(':').append(frameColumn);
    }

    int locationLine() {
        return line;
    }

    int locationColumn() {
        return column;
    }

    String throwFunction() {
        return throwFunction;
    }

    List<String> frames() {
        return frames;
    }
}
