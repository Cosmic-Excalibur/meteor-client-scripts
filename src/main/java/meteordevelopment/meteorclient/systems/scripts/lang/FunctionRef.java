package meteordevelopment.meteorclient.systems.scripts.lang;

/**
 * Internal reference to a user-defined function used while evaluating a call target or
 * {@code typeof}. It is never a script value: using it anywhere else raises an error.
 */
final class FunctionRef {
    final FunctionDecl decl;
    final String name;

    FunctionRef(FunctionDecl decl) {
        this.decl = decl;
        this.name = decl.name;
    }
}
