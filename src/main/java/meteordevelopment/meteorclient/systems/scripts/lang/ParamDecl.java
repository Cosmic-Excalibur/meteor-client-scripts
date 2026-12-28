package meteordevelopment.meteorclient.systems.scripts.lang;

/**
 * A parsed {@code param} declaration.
 *
 * <p>{@link #defaultValue} is a constant literal already normalised to the script's value model:
 * {@code int} → {@link Long}; {@code double} → {@link Double}; {@code bool} → {@link Boolean};
 * {@code string} / {@code item} → {@link String}; {@code blockPos} → list of three {@link Long}s;
 * {@code vec3} → list of three numbers ({@link Long} or {@link Double}, as written);
 * {@code itemList} / {@code blockList} / {@code stringList} → mutable list of {@link String}s;
 * {@code blockPosList} → mutable list of 3-element integer lists (mutable {@link java.util.ArrayList}s).
 * List defaults are mutable {@link java.util.ArrayList}s.</p>
 *
 * <p>When {@link #hasRange} is true, {@link #rangeMin}/{@link #rangeMax} hold the inclusive bounds
 * (numeric bounds for {@code int}/{@code double}, length bounds for strings and lists). The parser
 * validates that the type supports a range, that {@code rangeMin <= rangeMax}, and that the default
 * value satisfies the range. {@link #group} is the optional UI section title from the last
 * {@code group "Title";} directive, or null when the parameter has no section.
 * {@link #line}/{@link #column} point at the {@code param} keyword.</p>
 */
public final class ParamDecl {
    public final String name;
    public final String type;
    public final String description;
    public final Object defaultValue;
    public final boolean hasRange;
    public final double rangeMin, rangeMax;
    public final String group;
    public final int line, column;

    ParamDecl(String name, String type, String description, Object defaultValue,
              boolean hasRange, double rangeMin, double rangeMax, String group, int line, int column) {
        this.name = name;
        this.type = type;
        this.description = description;
        this.defaultValue = defaultValue;
        this.hasRange = hasRange;
        this.rangeMin = rangeMin;
        this.rangeMax = rangeMax;
        this.group = group;
        this.line = line;
        this.column = column;
    }

    @Override
    public String toString() {
        return "param " + name + ": " + type + " = " + defaultValue
            + (hasRange ? " range " + rangeMin + ".." + rangeMax : "")
            + (group != null ? " [group " + group + "]" : "")
            + " (line " + line + ", column " + column + ")";
    }
}
