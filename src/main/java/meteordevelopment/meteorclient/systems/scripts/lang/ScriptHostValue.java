package meteordevelopment.meteorclient.systems.scripts.lang;

/**
 * An opaque host object exposed to scripts (for example {@code world}, {@code player}, a block, an
 * entity, an item stack, a module or a position).
 *
 * <p>Scripts access members with {@code value.member} and elements with {@code value[index]}. Members
 * that represent methods should be returned as a {@link ScriptNativeFunction}; the interpreter invokes
 * it when the script writes {@code value.method(args)}.</p>
 *
 * <p>{@link #getMember} must throw {@link ScriptRuntimeError} when the member does not exist (listing
 * the available members if convenient). {@code typeName} is what {@code typeof} reports and
 * {@code scriptDisplay} is what {@code str} and string concatenation use.</p>
 */
public interface ScriptHostValue {
    /** Reads a member. Missing members must throw {@link ScriptRuntimeError}. */
    Object getMember(String name, ScriptContext ctx);

    /** Assigns a member. Host values that do not support member assignment keep the default. */
    default void setMember(String name, Object value, ScriptContext ctx) {
        throw new ScriptRuntimeError("Cannot set member '" + name + "' on " + scriptType() + " value");
    }

    /** Reads an element (for example a container slot). Host values that do not support indexing keep the default. */
    default Object getIndex(Object key, ScriptContext ctx) {
        throw new ScriptRuntimeError("Cannot index " + scriptType() + " value (indexing is not supported)");
    }

    /** Writes an element. Host values that do not support indexing keep the default. */
    default void setIndex(Object key, Object value, ScriptContext ctx) {
        throw new ScriptRuntimeError("Cannot assign to an index of " + scriptType() + " value (indexing is not supported)");
    }

    /** The type name reported by {@code typeof(x)}. */
    default String scriptType() {
        return "object";
    }

    /** The display string used by {@code str(x)} and string concatenation. */
    default String scriptDisplay() {
        return String.valueOf(this);
    }
}
