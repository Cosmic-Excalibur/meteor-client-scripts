/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts;

import meteordevelopment.meteorclient.systems.scripts.lang.ScriptParseException;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptParser;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptProgram;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Source-level {@code import} expander for MCScript files.
 *
 * <p>An import is a standalone top-level line:</p>
 *
 * <pre>import "libs/common.mcs";</pre>
 *
 * <p>Paths are relative to the scripts folder (the folder that contains the scripts; a missing
 * {@code .mcs} suffix is appended). The imported file is expanded at the position of the import
 * line. Shared libraries are normally placed in {@code scripts/libs/}; because the Scripts page only
 * scans regular {@code .mcs} files directly in the scripts folder, files in {@code libs/} are never
 * listed or imported as script modules. Imports may be nested and are included once; circular
 * imports are rejected.</p>
 *
 * <p>Library files must not contain a {@code script "..." { ... }} metadata block or {@code param}
 * declarations (those belong to the main script); they may contain functions, constants and other
 * top-level declarations. Reading a library also validates its syntax and reports errors using the
 * library's original file name and line numbers.</p>
 *
 * <p>Because libraries are inlined, the parser sees a single source. {@link LineMap} remembers the
 * original file/line of every generated line and is used both to remap parse errors and to rewrite
 * runtime error locations back to the library file and line.</p>
 */
public final class ScriptImports {
    private static final Pattern IMPORT = Pattern.compile(
        "^import\\s+(?:\"([^\"]+)\"|'([^']+)')\\s*;?\\s*(?://.*)?$");

    private ScriptImports() {}

    /** Original file (relative to the scripts folder) and 1-based line of one generated line. */
    public static final class Origin {
        public final String file;
        public final int line;

        Origin(String file, int line) {
            this.file = file;
            this.line = line;
        }
    }

    /** Maps generated source line numbers back to their original files/lines. */
    public static final class LineMap {
        private final List<Origin> origins;
        private final boolean hasImports;

        LineMap(List<Origin> origins, boolean hasImports) {
            this.origins = origins;
            this.hasImports = hasImports;
        }

        public boolean hasImports() {
            return hasImports;
        }

        /** Remaps a parse error produced while parsing the expanded source. */
        public ScriptParseException remap(ScriptParseException e) {
            Origin origin = origin(e.line);
            if (origin == null) return e;
            return new ScriptParseException(e.reason(), origin.file, origin.line, e.column);
        }

        /**
         * Rewrites locations (e.g. {@code main.mcs:12:5}) in a formatted runtime error message to the
         * original file/line, so errors inside imported functions point at the library.
         */
        public String mapFormatted(String message, String mainFile) {
            if (!hasImports || message == null || mainFile == null) return message;

            // Rewrite each location in one pass; replacing iteratively would cascade when a mapped
            // original line number happens to equal another generated line number.
            Matcher matcher = Pattern.compile(Pattern.quote(mainFile) + ":(\\d+):(\\d+)").matcher(message);
            StringBuilder sb = new StringBuilder();
            while (matcher.find()) {
                int generatedLine = Integer.parseInt(matcher.group(1));
                Origin origin = origin(generatedLine);
                String replacement = origin == null
                    ? mainFile + ":" + generatedLine
                    : origin.file + ":" + origin.line;
                matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement + ":" + matcher.group(2)));
            }
            matcher.appendTail(sb);
            return sb.toString();
        }

        private Origin origin(int line) {
            if (line < 1 || line > origins.size()) return null;
            return origins.get(line - 1);
        }
    }

    public static final class Result {
        public final String source;
        public final LineMap lineMap;

        Result(String source, LineMap lineMap) {
            this.source = source;
            this.lineMap = lineMap;
        }
    }

    private static final class Expanded {
        final String source;
        final List<Origin> origins;

        Expanded(String source, List<Origin> origins) {
            this.source = source;
            this.origins = origins;
        }
    }

    private static final class State {
        boolean inBlockComment;
        int braceDepth;
    }

    /**
     * Expands all imports of {@code scriptFile}.
     *
     * @param scriptFile the top-level script file
     * @param scriptsDir the scripts folder; imports are resolved relative to this folder
     * @throws ScriptParseException if an imported library fails to parse
     * @throws IllegalArgumentException for missing/invalid/cyclic imports or invalid library contents
     * @throws IOException if a file cannot be read
     */
    public static Result expand(File scriptFile, File scriptsDir) throws IOException, ScriptParseException {
        Path root = scriptsDir.toPath().toAbsolutePath().normalize();
        Path main = scriptFile.toPath().toAbsolutePath().normalize();

        Set<Path> included = new LinkedHashSet<>();
        Deque<Path> stack = new ArrayDeque<>();
        Expanded expanded = expandFile(main, main, root, stack, included, false);

        return new Result(expanded.source, new LineMap(expanded.origins, !included.isEmpty()));
    }

    private static Expanded expandFile(Path file, Path main, Path root, Deque<Path> stack, Set<Path> included, boolean library)
        throws IOException, ScriptParseException {
        String rel = relative(root, file);
        if (stack.contains(file)) {
            throw new IllegalArgumentException(rel + ":1: Circular import: " + cycleChain(stack, root, file));
        }
        stack.push(file);

        String raw = Files.readString(file, StandardCharsets.UTF_8);
        if (raw.startsWith("\uFEFF")) raw = raw.substring(1);
        raw = raw.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = raw.split("\n", -1);

        StringBuilder out = new StringBuilder(raw.length() + 64);
        List<Origin> origins = new ArrayList<>(lines.length);
        State state = new State();

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int lineNo = i + 1;
            String trimmed = line.stripLeading();

            if (!state.inBlockComment && isImportStart(trimmed)) {
                if (state.braceDepth != 0) {
                    throw error(rel, lineNo, "Import directives are only allowed at the top level of a script");
                }

                Matcher matcher = IMPORT.matcher(trimmed);
                if (!matcher.matches()) {
                    throw error(rel, lineNo, "Invalid import directive; expected: import \"libs/name.mcs\";");
                }

                String importPath = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
                Path target = resolveImport(root, rel, lineNo, importPath);

                if (stack.contains(target)) {
                    throw error(rel, lineNo, "Circular import: " + cycleChain(stack, root, target));
                }

                String targetRel = relative(root, target);
                if (included.contains(target)) {
                    appendLine(out, origins, "// import already included: " + targetRel, rel, lineNo);
                    continue;
                }

                included.add(target);
                Expanded lib = expandFile(target, main, root, stack, included, true);
                appendLine(out, origins, "// begin import \"" + targetRel + "\"", rel, lineNo);
                out.append(lib.source);
                origins.addAll(lib.origins);
                appendLine(out, origins, "// end import \"" + targetRel + "\"", rel, lineNo);
                continue;
            }

            scanLine(line, state);
            appendLine(out, origins, line, rel, lineNo);
        }

        stack.pop();

        String source = out.toString();
        if (library) validateLibrary(file, rel, source, origins);
        return new Expanded(source, origins);
    }

    private static void validateLibrary(Path file, String rel, String source, List<Origin> origins) throws ScriptParseException {
        ScriptProgram program;
        try {
            program = ScriptParser.parse(source, rel);
        } catch (ScriptParseException e) {
            throw new LineMap(origins, true).remap(e);
        }

        if (!program.metadata.isEmpty()) {
            throw error(rel, 1, "Library files must not contain a 'script' metadata block; put it in the main script");
        }
        if (!program.params.isEmpty()) {
            throw error(rel, 1, "Library files must not declare params; put param declarations in the main script");
        }
    }

    private static Path resolveImport(Path root, String currentRel, int lineNo, String rawPath) {
        String path = rawPath.trim().replace('\\', '/');
        if (path.isEmpty()) throw error(currentRel, lineNo, "Empty import path");

        if (path.startsWith("/") || path.matches("^[A-Za-z]:.*")) {
            throw error(currentRel, lineNo, "Import path must be relative to the scripts folder: " + rawPath);
        }

        if (!path.endsWith(".mcs")) path = path + ".mcs";

        Path target = root.resolve(path).normalize();
        if (!target.startsWith(root)) {
            throw error(currentRel, lineNo, "Import path escapes the scripts folder: " + rawPath);
        }
        if (!Files.isRegularFile(target)) {
            throw error(currentRel, lineNo, "Imported file not found: " + path + " (relative to the scripts folder)");
        }
        return target;
    }

    private static boolean isImportStart(String trimmed) {
        if (!trimmed.startsWith("import")) return false;
        if (trimmed.length() == 6) return true;
        char next = trimmed.charAt(6);
        return !Character.isLetterOrDigit(next) && next != '_';
    }

    private static void scanLine(String line, State state) {
        boolean inBlock = state.inBlockComment;
        boolean inString = false;
        boolean escaped = false;
        int depth = state.braceDepth;

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            char next = i + 1 < line.length() ? line.charAt(i + 1) : '\0';

            if (inBlock) {
                if (c == '*' && next == '/') {
                    inBlock = false;
                    i++;
                }
                continue;
            }
            if (inString) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') inString = false;
                continue;
            }

            if (c == '/' && next == '/') break;
            if (c == '/' && next == '*') {
                inBlock = true;
                i++;
                continue;
            }
            if (c == '"') {
                inString = true;
                continue;
            }
            if (c == '{') depth++;
            else if (c == '}') depth = Math.max(0, depth - 1);
        }

        state.inBlockComment = inBlock;
        state.braceDepth = depth;
    }

    private static void appendLine(StringBuilder out, List<Origin> origins, String line, String file, int lineNo) {
        out.append(line).append('\n');
        origins.add(new Origin(file, lineNo));
    }

    private static String cycleChain(Deque<Path> stack, Path root, Path next) {
        List<String> chain = new ArrayList<>();
        for (Path p : stack) chain.add(0, relative(root, p));
        chain.add(relative(root, next));
        return String.join(" -> ", chain);
    }

    private static String relative(Path root, Path file) {
        try {
            return root.relativize(file).toString().replace('\\', '/');
        } catch (IllegalArgumentException e) {
            return file.getFileName().toString();
        }
    }

    private static IllegalArgumentException error(String file, int line, String message) {
        return new IllegalArgumentException(file + ":" + line + ": " + message);
    }
}
