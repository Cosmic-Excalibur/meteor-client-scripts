package meteordevelopment.meteorclient.systems.scripts.lang;

import java.util.List;

/** A hoisted top-level function declaration. Functions are not first-class values. */
final class FunctionDecl {
    final String name;
    final List<String> params;
    final Stmt.Block body;
    final int line;
    final int column;

    FunctionDecl(String name, List<String> params, Stmt.Block body, int line, int column) {
        this.name = name;
        this.params = List.copyOf(params);
        this.body = body;
        this.line = line;
        this.column = column;
    }
}
