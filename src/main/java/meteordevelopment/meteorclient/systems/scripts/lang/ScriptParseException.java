package meteordevelopment.meteorclient.systems.scripts.lang;

/**
 * Thrown when a script cannot be lexed or parsed.
 *
 * <p>Positions are 1-based. {@link #getMessage()} includes the file name and position
 * ({@code file:line:column: reason}) so it can be shown directly to users; the structured fields are
 * available for callers that want to format the error themselves.</p>
 */
@SuppressWarnings("serial")
public final class ScriptParseException extends Exception {
    public final int line;
    public final int column;
    public final String fileName;

    private final String reason;

    public ScriptParseException(String reason, String fileName, int line, int column) {
        super(format(reason, fileName, line, column));
        this.reason = reason == null ? "" : reason;
        this.fileName = fileName == null ? "<script>" : fileName;
        this.line = Math.max(1, line);
        this.column = Math.max(1, column);
    }

    /** The plain reason, without the {@code file:line:column:} prefix. */
    public String reason() {
        return reason;
    }

    private static String format(String reason, String fileName, int line, int column) {
        String file = fileName == null ? "<script>" : fileName;
        return file + ":" + Math.max(1, line) + ":" + Math.max(1, column) + ": " + (reason == null ? "" : reason);
    }
}
