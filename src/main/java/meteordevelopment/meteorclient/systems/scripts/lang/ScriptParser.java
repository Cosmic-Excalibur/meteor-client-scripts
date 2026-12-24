package meteordevelopment.meteorclient.systems.scripts.lang;

import java.util.List;

/**
 * Entry point for parsing MCScript source code into a {@link ScriptProgram}.
 *
 * <p>This class and the rest of the {@code lang} package only depend on the JDK; the host supplies
 * Minecraft functionality through {@code hostGlobals} passed to {@link Interpreter}.</p>
 */
public final class ScriptParser {
    private ScriptParser() {
    }

    /**
     * Lexes and parses a script.
     *
     * @param source   the script text (UTF-8 decoded; a leading BOM is ignored)
     * @param fileName file name used in error messages (falls back to {@code "<script>"})
     * @return the parsed program
     * @throws ScriptParseException if the source contains a lexical or syntax error; the exception
     *                              carries a 1-based line/column and a message prefixed with
     *                              {@code file:line:column:}
     */
    public static ScriptProgram parse(String source, String fileName) throws ScriptParseException {
        String file = fileName == null ? "<script>" : fileName;
        List<Token> tokens = new Lexer(source, file).tokenize();
        return new Parser(tokens, file).parseProgram();
    }

    /** Convenience overload using {@code "<script>"} as the file name. */
    public static ScriptProgram parse(String source) throws ScriptParseException {
        return parse(source, "<script>");
    }
}
