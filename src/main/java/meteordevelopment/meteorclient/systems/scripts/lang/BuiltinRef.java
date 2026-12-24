package meteordevelopment.meteorclient.systems.scripts.lang;

/**
 * Internal reference to a language built-in function, used while evaluating a call target or
 * {@code typeof}. Like {@link FunctionRef}, it is never a script value.
 */
final class BuiltinRef {
    final String name;

    BuiltinRef(String name) {
        this.name = name;
    }
}
