package meteordevelopment.meteorclient.systems.scripts.lang;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The result of parsing a {@code .mcs} source file.
 *
 * <p>{@link #metadata} only contains the keys that were actually written in the optional
 * {@code script "title" { ... }} block: {@code "name"} (the title), {@code "description"},
 * {@code "author"} and {@code "version"}, all {@link String}s pointing into the map in that order.
 * {@link #params} holds the declared parameters in source order and {@link #statements} holds the
 * top-level executable statements in source order. Top-level function declarations are not executable
 * statements; they are hoisted and kept internally by {@link Interpreter}.</p>
 */
public final class ScriptProgram {
    public final String fileName;
    public final Map<String, Object> metadata;
    public final List<ParamDecl> params;
    public final List<Stmt> statements;

    /** Hoisted top-level functions, in declaration order. */
    final Map<String, FunctionDecl> functions;

    ScriptProgram(String fileName, Map<String, Object> metadata, List<ParamDecl> params,
                  List<Stmt> statements, Map<String, FunctionDecl> functions) {
        this.fileName = fileName == null ? "<script>" : fileName;
        this.metadata = Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
        this.params = Collections.unmodifiableList(List.copyOf(params));
        this.statements = Collections.unmodifiableList(List.copyOf(statements));
        this.functions = Collections.unmodifiableMap(new LinkedHashMap<>(functions));
    }
}
