package meteordevelopment.meteorclient.systems.scripts.lang;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure-Java self test for the MCScript language layer. No JUnit required.
 *
 * <pre>
 * mkdir -p /tmp/langtest
 * javac -d /tmp/langtest $(find src/main/java/meteordevelopment/meteorclient/systems/scripts/lang -name '*.java') \
 *     src/test/java/meteordevelopment/meteorclient/systems/scripts/lang/LangSelfTest.java
 * java -cp /tmp/langtest meteordevelopment.meteorclient.systems.scripts.lang.LangSelfTest
 * </pre>
 */
public final class LangSelfTest {
    private static int passed;
    private static int failed;
    private static final List<String> failures = new ArrayList<>();

    private static final ScriptContext NO_CANCEL = () -> { };

    public static void main(String[] args) {
        long start = System.nanoTime();

        // Lexing, metadata, params
        test("empty scripts, comments, BOM, CRLF", LangSelfTest::testEmptyAndComments);
        test("string literals and escapes", LangSelfTest::testStringsAndEscapes);
        test("lexer error positions", LangSelfTest::testLexerErrors);
        test("parse error positions", LangSelfTest::testParseErrors);
        test("number literals and collection literals", LangSelfTest::testLiteralsAndNumbers);
        test("metadata blocks", LangSelfTest::testMetadata);
        test("parameter declarations", LangSelfTest::testParams);
        test("parameter errors", LangSelfTest::testParamErrors);
        test("parameter groups and blockPosList", LangSelfTest::testParamGroups);
        test("parameter group errors", LangSelfTest::testParamGroupErrors);

        // Expressions and values
        test("arithmetic", LangSelfTest::testArithmetic);
        test("arithmetic errors", LangSelfTest::testArithmeticErrors);
        test("string concatenation and list addition", LangSelfTest::testAddAndLists);
        test("equality", LangSelfTest::testEquality);
        test("truthiness, logical operators, nullish", LangSelfTest::testTruthinessAndLogic);
        test("comparison", LangSelfTest::testComparison);
        test("operator precedence", LangSelfTest::testPrecedence);
        test("assignments and increment/decrement", LangSelfTest::testAssignmentsAndUpdates);
        test("display strings", LangSelfTest::testDisplay);

        // Statements and control flow
        test("if/else", LangSelfTest::testIfElse);
        test("while, break, continue", LangSelfTest::testWhile);
        test("for (three-part)", LangSelfTest::testFor);
        test("for-in", LangSelfTest::testForIn);
        test("switch with fallthrough", LangSelfTest::testSwitch);
        test("empty statements", LangSelfTest::testEmptyStatements);
        test("functions and hoisting", LangSelfTest::testFunctions);
        test("recursion and call depth", LangSelfTest::testRecursion);
        test("async and await", LangSelfTest::testAsyncAwait);
        test("scopes and shadowing", LangSelfTest::testScope);
        test("try/catch/finally", LangSelfTest::testTryCatchFinally);

        // Built-in methods and functions
        test("string methods", LangSelfTest::testStringMethods);
        test("list methods", LangSelfTest::testListMethods);
        test("map methods", LangSelfTest::testMapMethods);
        test("string/list/map indexing", LangSelfTest::testIndexing);
        test("built-in conversions", LangSelfTest::testBuiltinConversions);
        test("built-in math functions", LangSelfTest::testBuiltinMath);
        test("built-in range/random", LangSelfTest::testBuiltinRangeRandom);
        test("built-in collection functions", LangSelfTest::testBuiltinCollectionFunctions);
        test("fail and assert", LangSelfTest::testFailAssert);

        // Host integration
        test("host globals", LangSelfTest::testHostGlobals);
        test("host values", LangSelfTest::testHostValue);
        test("host value default members", LangSelfTest::testHostValueDefaults);
        test("host function arguments", LangSelfTest::testHostFunctionArgs);
        test("host return values", LangSelfTest::testHostReturns);
        test("host errors and native functions", LangSelfTest::testHostErrorsAndNative);
        test("functions are not first-class values", LangSelfTest::testFunctionNotFirstClass);

        // Errors and cancellation
        test("runtime error locations and stack", LangSelfTest::testErrorLocations);
        test("throw values and catch binding", LangSelfTest::testThrowValues);
        test("cancellation in loops", LangSelfTest::testCancellationLoops);
        test("cancellation at calls", LangSelfTest::testCancellationCalls);
        test("cancellation with try/catch/finally", LangSelfTest::testCancellationTryFinally);
        test("additional edge cases", LangSelfTest::testAdditionalEdgeCases);

        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        System.out.println();
        System.out.println("==================================================");
        if (failed == 0) {
            System.out.println("ALL TESTS PASSED: " + passed + " passed, 0 failed (" + elapsedMs + " ms)");
        } else {
            System.out.println("TESTS FAILED: " + passed + " passed, " + failed + " failed (" + elapsedMs + " ms)");
            for (String failure : failures) {
                System.out.println();
                System.out.println(failure);
            }
            System.exit(1);
        }
    }

    // ==================================================================
    // Harness
    // ==================================================================

    @FunctionalInterface
    private interface TestBody {
        void run() throws Exception;
    }

    private static void test(String name, TestBody body) {
        try {
            body.run();
            passed++;
            System.out.print('.');
        } catch (Throwable t) {
            failed++;
            System.out.print('F');
            StringBuilder sb = new StringBuilder();
            sb.append("FAILED: ").append(name).append('\n').append("  ").append(t);
            StackTraceElement[] trace = t.getStackTrace();
            for (int i = 0; i < Math.min(trace.length, 12); i++) {
                sb.append("\n    at ").append(trace[i]);
            }
            failures.add(sb.toString());
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void eq(Object actual, Object expected, String what) {
        if (!valueEquals(actual, expected)) {
            throw new AssertionError(what + ": expected <" + repr(expected) + "> but got <" + repr(actual) + ">");
        }
    }

    private static void eq(long actual, long expected, String what) {
        if (actual != expected) throw new AssertionError(what + ": expected " + expected + " but got " + actual);
    }

    private static void eq(int actual, int expected, String what) {
        if (actual != expected) throw new AssertionError(what + ": expected " + expected + " but got " + actual);
    }

    private static void checkDouble(Object actual, double expected, String what) {
        if (!(actual instanceof Double d)) throw new AssertionError(what + ": expected double " + expected + " but got " + repr(actual));
        if (Double.compare(d, expected) != 0) throw new AssertionError(what + ": expected " + expected + " but got " + d);
    }

    private static boolean valueEquals(Object a, Object b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        if (a instanceof Long la && b instanceof Long lb) return la.longValue() == lb.longValue();
        if (a instanceof Double da && b instanceof Double db) return Double.compare(da, db) == 0;
        if (a instanceof Number && b instanceof Number) return ((Number) a).doubleValue() == ((Number) b).doubleValue();
        if (a instanceof List<?> la && b instanceof List<?> lb) {
            if (la.size() != lb.size()) return false;
            for (int i = 0; i < la.size(); i++) {
                if (!valueEquals(la.get(i), lb.get(i))) return false;
            }
            return true;
        }
        if (a instanceof Map<?, ?> ma && b instanceof Map<?, ?> mb) {
            if (ma.size() != mb.size()) return false;
            for (Map.Entry<?, ?> e : ma.entrySet()) {
                if (!mb.containsKey(e.getKey())) return false;
                if (!valueEquals(e.getValue(), mb.get(e.getKey()))) return false;
            }
            return true;
        }
        return Objects.equals(a, b);
    }

    private static String repr(Object value) {
        if (value == null) return "null";
        if (value instanceof String s) return "\"" + s + "\"";
        if (value instanceof Long l) return l + "L";
        if (value instanceof Double d) return d + "d";
        if (value instanceof List<?> || value instanceof Map<?, ?>) return value + " (" + value.getClass().getSimpleName() + ")";
        return String.valueOf(value);
    }

    private static List<Object> list(Object... items) {
        return new ArrayList<>(Arrays.asList(items));
    }

    private static Map<String, Object> map(Object... keyValues) {
        LinkedHashMap<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) map.put((String) keyValues[i], keyValues[i + 1]);
        return map;
    }

    private static Map<String, Object> globals(Object... keyValues) {
        return map(keyValues);
    }

    private static ScriptProgram parse(String source) {
        return parse(source, "test.mcs");
    }

    private static ScriptProgram parse(String source, String fileName) {
        try {
            return ScriptParser.parse(source, fileName);
        } catch (ScriptParseException e) {
            throw new AssertionError("Unexpected parse error: " + e.getMessage(), e);
        }
    }

    private static void run(String source) {
        run(source, new LinkedHashMap<>(), NO_CANCEL);
    }

    private static void run(String source, Map<String, Object> hostGlobals) {
        run(source, hostGlobals, NO_CANCEL);
    }

    private static void run(String source, Map<String, Object> hostGlobals, ScriptContext context) {
        ScriptProgram program = parse(source);
        new Interpreter(program, hostGlobals, context).run();
    }

    /** Evaluates a single expression by passing its value to a host capture function. */
    private static Object evalExpr(String expression) {
        return evalExpr(expression, new LinkedHashMap<>());
    }

    private static Object evalExpr(String expression, Map<String, Object> hostGlobals) {
        Object[] slot = new Object[1];
        hostGlobals.put("__capture", (ScriptNativeFunction) (args, ctx) -> {
            if (args.size() != 1) throw new ScriptRuntimeError("__capture expects 1 argument");
            slot[0] = args.get(0);
            return null;
        });
        run("__capture(" + expression + ");", hostGlobals);
        return slot[0];
    }

    /** Runs a script and returns every value passed to the injected {@code __cap(...)} host function. */
    private static List<Object> captureAll(String source, Map<String, Object> hostGlobals) {
        List<Object> captured = new ArrayList<>();
        hostGlobals.put("__cap", (ScriptNativeFunction) (args, ctx) -> {
            if (args.size() != 1) throw new ScriptRuntimeError("__cap expects 1 argument");
            captured.add(args.get(0));
            return null;
        });
        run(source, hostGlobals);
        return captured;
    }

    private static List<Object> captureAll(String source) {
        return captureAll(source, new LinkedHashMap<>());
    }

    private static ScriptRuntimeError expectRuntimeError(String source, String... parts) {
        return expectRuntimeError(source, new LinkedHashMap<>(), parts);
    }

    private static ScriptRuntimeError expectRuntimeError(String source, Map<String, Object> hostGlobals, String... parts) {
        try {
            run(source, hostGlobals);
        } catch (ScriptRuntimeError e) {
            String message = e.formattedMessage();
            for (String part : parts) {
                check(message.contains(part), "runtime error message should contain <" + part + "> but was:\n" + message);
            }
            return e;
        } catch (Throwable t) {
            throw new AssertionError("expected ScriptRuntimeError but got " + t, t);
        }
        throw new AssertionError("expected ScriptRuntimeError but script completed:\n" + source);
    }

    private static ScriptRuntimeError expectExprError(String expression, String... parts) {
        return expectRuntimeError("let __result = " + expression + ";", parts);
    }

    private static ScriptParseException expectParseError(String source, int line, int column, String... parts) {
        try {
            ScriptParser.parse(source, "test.mcs");
        } catch (ScriptParseException e) {
            eq(e.line, line, "parse error line (message: " + e.getMessage() + ")");
            eq(e.column, column, "parse error column (message: " + e.getMessage() + ")");
            eq(e.fileName, "test.mcs", "parse error file name");
            String message = e.getMessage();
            check(message.startsWith("test.mcs:" + line + ":" + column + ":"),
                "parse error message should start with file:line:column, was: " + message);
            for (String part : parts) {
                check(message.contains(part), "parse error message should contain <" + part + "> but was: " + message);
            }
            return e;
        }
        throw new AssertionError("expected a parse error at " + line + ":" + column + " but parsing succeeded:\n" + source);
    }

    private static void expectCancelled(String source, Map<String, Object> hostGlobals, ScriptContext context) {
        try {
            run(source, hostGlobals, context);
        } catch (ScriptCancelledException expected) {
            return;
        } catch (Throwable t) {
            throw new AssertionError("expected ScriptCancelledException but got " + t, t);
        }
        throw new AssertionError("expected ScriptCancelledException but script completed:\n" + source);
    }

    // ==================================================================
    // Lexing, metadata, params
    // ==================================================================

    private static void testEmptyAndComments() {
        // Empty / comment-only scripts parse and run without doing anything.
        eq(parse("").statements.size(), 0, "empty program statements");
        eq(parse("").params.size(), 0, "empty program params");
        eq(parse("").metadata.size(), 0, "empty program metadata");
        eq(parse("  // only a comment\n/* and a block comment */\n").statements.size(), 0, "comment-only statements");
        run("");
        run("// nothing\n");

        // BOM + comments + Chinese text + CRLF line endings.
        String source = "\uFEFF// 中文注释\r\nscript \"中文标题\" {\r\n    description: \"描述\";\r\n}\r\n"
            + "/* 块注释 /* 不嵌套 */\r\nparam x: int = 5 \"参数\" /* inline */;\r\n"
            + "let total = 5 + 1; // 行尾注释\r\n__cap(total);\r\n";
        List<Object> captured = captureAll(source);
        eq(captured.size(), 1, "captured count");
        eq(captured.get(0), 6L, "value after BOM/CRLF/comments");
        ScriptProgram program = parse(source, "bom.mcs");
        eq(program.fileName, "bom.mcs", "fileName");
        eq(program.metadata.get("name"), "中文标题", "metadata title");
        eq(program.metadata.get("description"), "描述", "metadata description");
        eq(program.params.size(), 1, "params count");
        eq(program.params.get(0).name, "x", "param name");
        eq(program.params.get(0).defaultValue, 5L, "param default");

        // Block comments do not nest: the first */ closes the comment.
        eq(evalExpr("1 /* a /* b */ + 2"), 3L, "block comment is not nested");
        // Comment markers inside strings are ordinary text.
        eq(evalExpr("\"http://example.com/*x*/\""), "http://example.com/*x*/", "comment markers in string");
        // A leading BOM does not shift columns.
        expectParseError("\uFEFF@", 1, 1, "Unexpected character '@'");
        // CRLF and lone CR count as single newlines.
        expectParseError("let x = 1;\r\nlet y = @;", 2, 9, "Unexpected character '@'");
        expectParseError("let x = 1;\rlet y = @;", 2, 9, "Unexpected character '@'");
        // Chinese identifier characters are not valid identifiers.
        expectParseError("let 变量 = 1;", 1, 5, "Unexpected character U+53D8");
    }

    private static void testStringsAndEscapes() {
        eq(evalExpr("\"hello\""), "hello", "double-quoted string");
        eq(evalExpr("'hello'"), "hello", "single-quoted string");
        eq(evalExpr("\"中文内容\""), "中文内容", "Chinese string");
        eq(evalExpr("'你好'"), "你好", "Chinese single-quoted string");
        eq(evalExpr("\"a\\nb\""), "a\nb", "\\n escape");
        eq(evalExpr("\"a\\tb\""), "a\tb", "\\t escape");
        eq(evalExpr("\"a\\rb\""), "a\rb", "\\r escape");
        eq(evalExpr("\"a\\\\b\""), "a\\b", "\\\\ escape");
        eq(evalExpr("\"a\\\"b\""), "a\"b", "\\\" escape");
        eq(evalExpr("'a\\'b'"), "a'b", "\\' escape");
        eq(evalExpr("\"a\\0b\""), "a\0b", "\\0 escape");
        eq(evalExpr("\"\\u4e2d\\u6587\""), "中文", "\\uXXXX escape");
        eq(evalExpr("\"\\u0041\\u0042\""), "AB", "\\uXXXX ASCII escape");
        eq(evalExpr("\"http://x/y\""), "http://x/y", "slashes in string");
        eq(evalExpr("'it\\'s ok'"), "it's ok", "single quote escape");
        // Empty string is valid.
        eq(evalExpr("\"\""), "", "empty string");
        eq(evalExpr("''"), "", "empty single-quoted string");
        // Multi-line strings are not allowed.
        expectParseError("let s = \"abc\n\";", 1, 9, "Unterminated string literal");
        expectParseError("let s = \"abc", 1, 9, "Unterminated string literal");
        // Invalid escapes.
        expectParseError("let s = \"a\\qb\";", 1, 11, "Invalid escape sequence");
        expectParseError("let s = \"\\u12G4\";", 1, 10, "Invalid unicode escape");
        expectParseError("let s = \"\\u12\";", 1, 10, "Invalid unicode escape");
        expectParseError("let s = \"abc\\", 1, 9, "Unterminated string literal");
    }

    private static void testLexerErrors() {
        expectParseError("let x = 1;\n@", 2, 1, "Unexpected character '@'");
        expectParseError("let x = 1; #", 1, 12, "Unexpected character '#'");
        expectParseError("let x = 1 & 2;", 1, 11, "Unexpected character '&'", "&&");
        expectParseError("let x = 1 | 2;", 1, 11, "Unexpected character '|'", "||");
        expectParseError("let x = 1;\n/* never closed\n", 2, 1, "Unterminated block comment");
        expectParseError("/* never closed", 1, 1, "Unterminated block comment");
        expectParseError("let s = \"abc", 1, 9, "Unterminated string literal");
        // An unterminated string reports the position of the opening quote.
        expectParseError("let s = 'abc\nlet y = 1;", 1, 9, "Unterminated string literal");
        // Error message and fields of ScriptParseException.
        try {
            ScriptParser.parse("let x = @;", "custom.mcs");
            throw new AssertionError("expected parse error");
        } catch (ScriptParseException e) {
            eq(e.fileName, "custom.mcs", "custom file name");
            eq(e.line, 1, "custom line");
            eq(e.column, 9, "custom column");
            check(e.reason().contains("Unexpected character '@'"), "reason() should contain the plain reason: " + e.reason());
            check(e.getMessage().startsWith("custom.mcs:1:9:"), "message should start with file:line:col: " + e.getMessage());
        }
    }

    private static void testParseErrors() {
        // Missing semicolons.
        expectParseError("let x = 1\nlet y = 2;", 2, 1, "Expected ';' after let declaration", "found 'let'");
        expectParseError("foo()", 1, 6, "Expected ';' after expression", "end of file");
        expectParseError("let x = 1; let y = 2", 1, 21, "Expected ';' after let declaration", "end of file");
        // Unbalanced delimiters / malformed constructs.
        expectParseError("if (true) {\n    let x = 1;\n", 3, 1, "Expected '}' to close the block opened at", "end of file");
        expectParseError("let x = (1 + 2;", 1, 15, "Expected ')' to close parenthesized expression", "found ';'");
        expectParseError("let x = [1, 2;", 1, 14, "Expected ']' to close list literal", "found ';'");
        expectParseError("let m = {a: 1;", 1, 14, "Expected '}' to close map literal", "found ';'");
        expectParseError("let m = {1: 2};", 1, 10, "Expected a map key (identifier or string)", "found number '1'");
        expectParseError("if true {}", 1, 4, "Expected '(' after 'if'", "found 'true'");
        expectParseError("while 1 {}", 1, 7, "Expected '(' after 'while'", "found number '1'");
        expectParseError("for (x in y) {}", 1, 6, "for-in loops require 'let'");
        expectParseError("let = 1;", 1, 5, "Expected variable name after 'let'", "found '='");
        expectParseError("throw;", 1, 6, "Expected expression", "found ';'");
        expectParseError("function f() { return }", 1, 23, "Expected ';' after 'return'", "found '}'");
        // Assignment / update targets.
        expectParseError("1 = 2;", 1, 3, "Invalid assignment target");
        expectParseError("foo() = 1;", 1, 7, "Invalid assignment target");
        expectParseError("1++;", 1, 2, "Invalid increment target");
        expectParseError("let x = 1; ++(x + 1);", 1, 12, "Invalid increment target");
        expectParseError("let x = 1; x++++;", 1, 15, "Invalid increment target");
        // Control-flow context restrictions.
        expectParseError("return 1;", 1, 1, "Cannot use 'return' outside of a function");
        expectParseError("return;", 1, 1, "Cannot use 'return' outside of a function");
        expectParseError("break;", 1, 1, "Cannot use 'break' outside of a loop or switch");
        expectParseError("continue;", 1, 1, "Cannot use 'continue' outside of a loop");
        expectParseError("switch (1) {\n    case 1:\n        continue;\n}", 3, 9, "Cannot use 'continue' outside of a loop");
        expectParseError("function f() {\n    break;\n}", 2, 5, "Cannot use 'break' outside of a loop or switch");
        expectParseError("function f() {\n    continue;\n}", 2, 5, "Cannot use 'continue' outside of a loop");
        // Function / script / param placement.
        expectParseError("function f() {\n    function g() {}\n}", 2, 5, "Function declarations are only allowed at the top level");
        expectParseError("{ function f() {} }", 1, 3, "Function declarations are only allowed at the top level");
        expectParseError("if (true) function f() {}", 1, 11, "Function declarations are only allowed at the top level");
        expectParseError("function f() {\n    param x: int = 1 \"d\";\n}", 2, 5, "Parameter declarations are only allowed at the top level");
        expectParseError("function f() {\n    script \"x\" {}\n}", 2, 5, "The 'script' metadata block is only allowed at the top level");
        expectParseError("async let x = 1;", 1, 7, "Expected 'function' after 'async'", "found 'let'");
        // Metadata errors.
        expectParseError("script \"T\" {\n    title: \"x\";\n}", 2, 5, "Unknown metadata field 'title'", "description, details, author, version");
        expectParseError("script \"a\" {}\nscript \"b\" {}", 2, 1, "Duplicate 'script' metadata block");
        expectParseError("script \"a\" {\n    author: \"x\";\n    author: \"y\";\n}", 3, 5, "Duplicate metadata field 'author'");
        expectParseError("script { }", 1, 8, "Expected script title string", "found '{'");
        expectParseError("script \"a\" {\n    author \"x\";\n}", 2, 12, "Expected ':' after metadata field 'author'");
        expectParseError("script \"a\" {\n    author: 5;\n}", 2, 13, "Expected string value for metadata field 'author'");
        expectParseError("script \"a\" {\n    author: \"x\"\n}", 3, 1, "Expected ';' after metadata field 'author'");
        // try/catch/finally shape.
        expectParseError("try { let x = 1; }", 1, 19, "Expected 'catch' or 'finally' after try block");
        expectParseError("try { } catch { }", 1, 15, "Expected '(' after 'catch'");
        expectParseError("try { } catch (e) {", 1, 20, "Expected '}' to close the block opened at", "end of file");
        expectParseError("try { } catch (e) { } finally", 1, 30, "Expected '{' to start finally block");
        // switch shape.
        expectParseError("switch (1) { foo(); }", 1, 14, "Expected 'case' or 'default' in switch body", "identifier 'foo'");
        expectParseError("switch (1) { default: break; default: break; }", 1, 30, "Duplicate 'default' label in switch");
        expectParseError("switch (1) {\n    case 1\n}", 3, 1, "Expected ':' after case value");
        // Function declaration shape.
        expectParseError("function f( { }", 1, 13, "Expected parameter name", "found '{'");
        expectParseError("function f(a, ) {}", 1, 15, "Expected parameter name", "found ')'");
        expectParseError("function f() let x = 1;", 1, 14, "Expected '{' to start the body of function 'f'", "found 'let'");
        // Misc.
        expectParseError("let x = 1..2;", 1, 10, "Expected ';' after let declaration", "found '..'");
        expectParseError("let x = 1e3;", 1, 10, "Expected ';' after let declaration", "found identifier 'e3'");
        expectParseError("let x = 9223372036854775808;", 1, 9, "Integer literal '9223372036854775808' is out of 64-bit range");
        expectParseError("let x = -9223372036854775809;", 1, 10, "Integer literal '-9223372036854775809' is out of 64-bit range");
        expectParseError("let x = 1.5; let y = 1.5.2;", 1, 26, "Expected member name after '.'", "found number '2'");
        // Parse error positions are reported for the offending token, not the line start.
        expectParseError("let x = 1;\nlet y = (2 + 3;\n", 2, 15, "Expected ')' to close parenthesized expression");
    }

    private static void testLiteralsAndNumbers() {
        eq(evalExpr("42"), 42L, "integer literal");
        eq(evalExpr("0"), 0L, "zero literal");
        eq(evalExpr("3.14"), 3.14, "float literal");
        eq(evalExpr("0.0"), 0.0, "zero float literal");
        eq(evalExpr("-5"), -5L, "negative integer folded");
        eq(evalExpr("- 5"), -5L, "negative integer with space");
        eq(evalExpr("-2.5"), -2.5, "negative float");
        eq(evalExpr("9223372036854775807"), Long.MAX_VALUE, "long max literal");
        eq(evalExpr("-9223372036854775808"), Long.MIN_VALUE, "long min literal");
        expectParseError("let x = --5;", 1, 9, "Invalid decrement target");
        eq(evalExpr("- -5"), 5L, "double negation with space");
        eq(evalExpr("true"), Boolean.TRUE, "true literal");
        eq(evalExpr("false"), Boolean.FALSE, "false literal");
        eq(evalExpr("null"), null, "null literal");
        eq(evalExpr("[1, \"a\", true, null, 2.5]"), list(1L, "a", true, null, 2.5), "list literal");
        eq(evalExpr("[]"), list(), "empty list literal");
        eq(evalExpr("[1, 2,]"), list(1L, 2L), "list literal trailing comma");
        eq(evalExpr("[[1], [2, 3]]"), list(list(1L), list(2L, 3L)), "nested list literal");
        eq(evalExpr("{a: 1, \"b-c\": 2}"), map("a", 1L, "b-c", 2L), "map literal");
        eq(evalExpr("{}"), map(), "empty map literal");
        eq(evalExpr("{a: 1, b: 2,}"), map("a", 1L, "b", 2L), "map literal trailing comma");
        eq(evalExpr("{a: 1, a: 2}"), map("a", 2L), "map literal duplicate key: last wins");
        eq(evalExpr("{a: [1, 2], b: {c: 3}}"), map("a", list(1L, 2L), "b", map("c", 3L)), "nested map literal");

        // Multi-line literals with trailing commas.
        List<Object> captured = captureAll("""
            let l = [
                1,
                2,
            ];
            let m = {
                a: 1,
                "b-key": 2,
            };
            __cap(l);
            __cap(m);
            """);
        eq(captured.get(0), list(1L, 2L), "multi-line list literal");
        eq(captured.get(1), map("a", 1L, "b-key", 2L), "multi-line map literal");

        // List and map literals are fresh mutable values on every evaluation.
        captured = captureAll("""
            let lists = [];
            let maps = [];
            for (let i = 0; i < 3; i++) {
                lists.add([i]);
                maps.add({v: i});
            }
            lists[0].add(99);
            maps[0].v = 99;
            __cap(lists);
            __cap(maps);
            """);
        eq(captured.get(0), list(list(0L, 99L), list(1L), list(2L)), "fresh list literals per evaluation");
        eq(captured.get(1), list(map("v", 99L), map("v", 1L), map("v", 2L)), "fresh map literals per evaluation");

        // Map keys are inserted in source order.
        eq(captureAll("let m = {z: 1, a: 2}; __cap(keys(m));").get(0), list("z", "a"), "map key insertion order");
    }

    private static void testMetadata() {
        ScriptProgram program = parse("""
            script "Test Script 中文" {
                description: "desc 中文";
                author: "me";
                version: "1.2.3";
            }
            param x: int = 1 "d";
            """, "meta.mcs");
        eq(program.fileName, "meta.mcs", "fileName");
        eq(program.metadata.size(), 4, "metadata size");
        eq(program.metadata.get("name"), "Test Script 中文", "metadata name");
        eq(program.metadata.get("description"), "desc 中文", "metadata description");
        eq(program.metadata.get("author"), "me", "metadata author");
        eq(program.metadata.get("version"), "1.2.3", "metadata version");
        eq(program.params.size(), 1, "params size");
        eq(program.statements.size(), 0, "statements size");

        // Empty metadata block: only "name" is present.
        ScriptProgram simple = parse("script \"Simple\" {}");
        eq(simple.metadata.size(), 1, "only name present");
        eq(simple.metadata.get("name"), "Simple", "simple name");
        // Omitted metadata block: metadata is empty (runtime derives the title from the file name).
        ScriptProgram none = parse("let x = 1;");
        eq(none.metadata.size(), 0, "no metadata keys without script block");
        // Empty title is preserved as an empty string; callers fall back to the file name.
        eq(parse("script \"\" {}").metadata.get("name"), "", "empty title");
        // Order is flexible: metadata may appear after statements and params.
        ScriptProgram late = parse("let x = 1;\nparam p: int = 2 \"d\";\nscript \"Late\" { author: \"a\"; }");
        eq(late.metadata.get("name"), "Late", "late metadata name");
        eq(late.metadata.get("author"), "a", "late metadata author");
        eq(late.statements.size(), 1, "late metadata statements");
        eq(late.params.size(), 1, "late metadata params");
        // Comments and other whitespace inside the metadata block are fine.
        ScriptProgram spaced = parse("// c\nscript \"S\" { /* x */ description: \"d\" ; author: \"a\" ; }");
        eq(spaced.metadata.get("description"), "d", "spaced metadata description");
        eq(spaced.metadata.get("author"), "a", "spaced metadata author");
    }

    private static void testParams() {
        ScriptProgram program = parse("""
            script "P" { description: "params"; }
            param pos1: blockPos = [27, 98, -29] "line pos";
            param interval: int = 60 "poll interval" range 20..1200;
            param scale: double = -0.25 "scale" range -1.0..1.0;
            param ratio: double = 2 "ratio";
            param flag: bool = false "flag";
            param label: string = "hello 中文" "label" range 2..10;
            param itemId: item = "minecraft:string" "item";
            param items: itemList = ["minecraft:raw_iron", "minecraft:diamond",] "items" range 1..4;
            param blocks: blockList = ["minecraft:iron_ore", "minecraft:deepslate_iron_ore"] "blocks";
            param names: stringList = [] "names" range 0..3;
            """, "params.mcs");
        eq(program.params.size(), 10, "param count");

        ParamDecl pos1 = program.params.get(0);
        eq(pos1.name, "pos1", "pos1 name");
        eq(pos1.type, "blockPos", "pos1 type");
        eq(pos1.description, "line pos", "pos1 description");
        eq(pos1.defaultValue, list(27L, 98L, -29L), "pos1 default");
        check(pos1.defaultValue instanceof ArrayList, "pos1 default should be an ArrayList");
        check(!pos1.hasRange, "pos1 hasRange");
        eq(pos1.rangeMin, 0.0, "pos1 rangeMin");
        eq(pos1.rangeMax, 0.0, "pos1 rangeMax");
        eq(pos1.line, 2, "pos1 line");
        eq(pos1.column, 1, "pos1 column");

        ParamDecl interval = program.params.get(1);
        eq(interval.name, "interval", "interval name");
        eq(interval.type, "int", "interval type");
        eq(interval.description, "poll interval", "interval description");
        eq(interval.defaultValue, 60L, "interval default");
        check(interval.hasRange, "interval hasRange");
        eq(interval.rangeMin, 20.0, "interval rangeMin");
        eq(interval.rangeMax, 1200.0, "interval rangeMax");
        eq(interval.line, 3, "interval line");

        ParamDecl scale = program.params.get(2);
        eq(scale.defaultValue, -0.25, "scale default");
        check(scale.defaultValue instanceof Double, "scale default type");
        check(scale.hasRange, "scale hasRange");
        eq(scale.rangeMin, -1.0, "scale rangeMin");
        eq(scale.rangeMax, 1.0, "scale rangeMax");

        ParamDecl ratio = program.params.get(3);
        check(ratio.defaultValue instanceof Double, "int literal default for double param becomes Double");
        eq(ratio.defaultValue, 2.0, "ratio default");
        check(!ratio.hasRange, "ratio hasRange");

        eq(program.params.get(4).defaultValue, false, "flag default");
        ParamDecl label = program.params.get(5);
        eq(label.defaultValue, "hello 中文", "label default");
        check(label.hasRange, "label hasRange");
        eq(label.rangeMin, 2.0, "label rangeMin");
        eq(label.rangeMax, 10.0, "label rangeMax");

        eq(program.params.get(6).defaultValue, "minecraft:string", "item default");
        ParamDecl items = program.params.get(7);
        eq(items.defaultValue, list("minecraft:raw_iron", "minecraft:diamond"), "itemList default (trailing comma)");
        check(items.hasRange, "items hasRange");
        eq(items.rangeMin, 1.0, "items rangeMin");
        eq(items.rangeMax, 4.0, "items rangeMax");
        eq(program.params.get(8).defaultValue, list("minecraft:iron_ore", "minecraft:deepslate_iron_ore"), "blockList default");
        ParamDecl names = program.params.get(9);
        eq(names.defaultValue, list(), "stringList empty default");
        check(names.hasRange, "names hasRange");
        eq(names.rangeMin, 0.0, "names rangeMin");
        eq(names.rangeMax, 3.0, "names rangeMax");

        // Negative range bounds and default values.
        ScriptProgram negative = parse("""
            param a: int = -5 "d" range -10..-1;
            param b: int = 10 "d" range -10..10;
            param c: blockPos = [-1, 0, 2] "d";
            param v: vec3 = [1, 2.5, -3] "d";
            param d: double = -5 "d";
            param s: string = "abc" "d" range 3..3;
            param e: double = 0.5 "d" range 0..1;
            """);
        eq(negative.params.get(0).defaultValue, -5L, "negative int default");
        eq(negative.params.get(0).rangeMin, -10.0, "negative range min");
        eq(negative.params.get(0).rangeMax, -1.0, "negative range max");
        eq(negative.params.get(1).defaultValue, 10L, "int default with negative range min");
        eq(negative.params.get(2).defaultValue, list(-1L, 0L, 2L), "negative blockPos");
        eq(negative.params.get(3).defaultValue, list(1L, 2.5, -3L), "mixed vec3 keeps literal number types");
        eq(negative.params.get(4).defaultValue, -5.0, "negative double default from int literal");
        check(negative.params.get(4).defaultValue instanceof Double, "double default type");
        eq(negative.params.get(5).rangeMin, 3.0, "string range min");
        eq(negative.params.get(5).rangeMax, 3.0, "string range max");
        eq(negative.params.get(6).rangeMin, 0.0, "double int range min");
        eq(negative.params.get(6).rangeMax, 1.0, "double int range max");

        // Integral double range bounds are accepted for int/string/list params; fractional bounds are not.
        ScriptProgram integralBounds = parse("""
            param f: int = 5 "d" range 0.0..10.0;
            param g: string = "abc" "d" range 1.0..5.0;
            param h: double = 0.5 "d" range -1.5..1.5;
            """);
        eq(integralBounds.params.get(0).rangeMin, 0.0, "integral float bound for int min");
        eq(integralBounds.params.get(0).rangeMax, 10.0, "integral float bound for int max");
        eq(integralBounds.params.get(1).rangeMin, 1.0, "integral float bound for string min");
        eq(integralBounds.params.get(1).rangeMax, 5.0, "integral float bound for string max");
        eq(integralBounds.params.get(2).rangeMin, -1.5, "fractional double range min");
        eq(integralBounds.params.get(2).rangeMax, 1.5, "fractional double range max");

        // Order is flexible: params may follow executable statements and functions, and default
        // list literals may contain negative numbers and trailing commas.
        ScriptProgram mixed = parse("""
            let a = 1;
            function f() { return 2; }
            param nums: stringList = ["x", "y",] "d";
            param zero: int = 0 "d" range 0..0;
            """);
        eq(mixed.params.size(), 2, "params after statements");
        eq(mixed.params.get(0).defaultValue, list("x", "y"), "trailing comma default list");
        eq(mixed.params.get(1).defaultValue, 0L, "zero default");
        eq(mixed.statements.size(), 1, "statements kept");
        // Empty description string is legal.
        eq(parse("param x: int = 1 \"\";").params.get(0).description, "", "empty description");
        // Defaults are independent mutable lists per param.
        ScriptProgram twoLists = parse("param a: stringList = [\"x\"] \"d\"; param b: stringList = [\"x\"] \"d\";");
        check(twoLists.params.get(0).defaultValue != twoLists.params.get(1).defaultValue, "separate default list instances");
    }

    private static void testParamErrors() {
        expectParseError("param x: float = 1.0 \"d\";", 1, 10, "Unknown parameter type 'float'", "blockPos");
        expectParseError("param x: int = 5;", 1, 17, "Expected description string for parameter 'x'", "found ';'");
        expectParseError("param x: int = 1 \"a\";\nparam x: int = 2 \"b\";", 2, 7, "Duplicate parameter name 'x'");
        expectParseError("param range: int = 1 \"d\";", 1, 7, "Expected parameter name, found 'range'");
        expectParseError("param x: int = 1.5 \"d\";", 1, 16, "must be an integer, got double");
        expectParseError("param x: int = \"abc\" \"d\";", 1, 16, "must be an integer, got string");
        expectParseError("param x: int = null \"d\";", 1, 16, "must be an integer, got null");
        expectParseError("param x: bool = 1 \"d\";", 1, 17, "must be a boolean, got int");
        expectParseError("param x: string = 5 \"d\";", 1, 19, "must be a string, got int");
        expectParseError("param x: item = true \"d\";", 1, 17, "must be a string, got bool");
        expectParseError("param x: blockPos = [1, 2] \"d\";", 1, 21, "must have exactly 3 elements, got 2");
        expectParseError("param x: blockPos = [1, 2.5, 3] \"d\";", 1, 21, "must contain only integers, got double");
        expectParseError("param x: blockPos = {x: 1} \"d\";", 1, 21, "Map literals are not supported as parameter defaults");
        expectParseError("param x: vec3 = [1, 2] \"d\";", 1, 17, "must have exactly 3 elements, got 2");
        expectParseError("param x: itemList = [1, 2] \"d\";", 1, 21, "must contain only strings, got int");
        expectParseError("param x: stringList = \"abc\" \"d\";", 1, 23, "must be a list of strings, got string");
        expectParseError("param x: int = -true \"d\";", 1, 17, "Expected a number after '-' in literal", "found 'true'");
        // Range restrictions and validation.
        expectParseError("param x: bool = true \"d\" range 0..1;", 1, 26, "range is not allowed for parameter type 'bool'");
        expectParseError("param x: blockPos = [1, 2, 3] \"d\" range 0..1;", 1, 35, "range is not allowed for parameter type 'blockPos'");
        expectParseError("param x: vec3 = [1, 2, 3] \"d\" range 0..1;", 1, 31, "range is not allowed for parameter type 'vec3'");
        expectParseError("param x: item = \"a\" \"d\" range 0..1;", 1, 25, "range is not allowed for parameter type 'item'");
        expectParseError("param x: int = 5 \"d\" range 10..1;", 1, 22, "Range minimum (10) must not be greater than maximum (1)");
        expectParseError("param x: double = 1.0 \"d\" range 2.0..1.0;", 1, 27, "Range minimum (2.0) must not be greater than maximum (1.0)");
        expectParseError("param x: int = 5 \"d\" range 1..3;", 1, 16, "Default value for parameter 'x' (5) is outside range 1..3");
        expectParseError("param x: double = 2.5 \"d\" range 0.0..1.0;", 1, 19, "Default value for parameter 'x' (2.5) is outside range 0.0..1.0");
        expectParseError("param x: string = \"abc\" \"d\" range 1..2;", 1, 19, "Default length for parameter 'x' (3) is outside range 1..2");
        expectParseError("param x: stringList = [\"a\", \"b\", \"c\"] \"d\" range 1..2;", 1, 23, "Default length for parameter 'x' (3) is outside range 1..2");
        expectParseError("param x: int = 5 \"d\" range 1.5..10;", 1, 28, "Range bounds for parameter 'x' of type int must be integers");
        expectParseError("param x: string = \"a\" \"d\" range 0.5..2;", 1, 33, "Range bounds for parameter 'x' of type string must be integers");
        expectParseError("param x: int = 5 \"d\" range -;", 1, 29, "Expected a number after '-' in range");
        expectParseError("param x: int = 5 \"d\" range 1..;", 1, 31, "Expected a number in range", "found ';'");
        expectParseError("param x: int = 5 \"d\" range 1..3", 1, 32, "Expected ';' after parameter declaration 'x'", "end of file");
        expectParseError("param x: int \"d\";", 1, 14, "Expected '=' and a default value for parameter 'x'", "found string literal");
        // Param declarations are only allowed at the top level.
        expectParseError("function f() {\n    param x: int = 1 \"d\";\n}", 2, 5, "Parameter declarations are only allowed at the top level");
        expectParseError("if (true) {\n    param x: int = 1 \"d\";\n}", 2, 5, "Parameter declarations are only allowed at the top level");
    }


    private static void testParamGroups() {
        ScriptProgram grouped = parse("""
            param before: int = 1 "before any group";
            group "Storage";
            param points: blockPosList = [[1, 64, -2], [3, 70, 4]] "storage points" range 0..4;
            param emptyPoints: blockPosList = [] "empty list is allowed" range 0..2;
            group "Movement & Speed";
            param speed: double = 0.5 "speed";
            """, "groups.mcs");
        eq(grouped.params.size(), 4, "grouped param count");
        eq(grouped.params.get(0).group, null, "param before any group has no group");
        eq(grouped.params.get(1).group, "Storage", "first grouped param");
        eq(grouped.params.get(2).group, "Storage", "sticky group applies to following params");
        eq(grouped.params.get(3).group, "Movement & Speed", "next group title");

        ParamDecl points = grouped.params.get(1);
        eq(points.type, "blockPosList", "blockPosList type");
        eq(points.defaultValue, list(list(1L, 64L, -2L), list(3L, 70L, 4L)), "blockPosList default");
        check(points.defaultValue instanceof ArrayList, "blockPosList default is ArrayList");
        check(((List<?>) points.defaultValue).get(0) instanceof ArrayList, "blockPosList point is ArrayList");
        check(points.hasRange, "blockPosList hasRange");
        eq(points.rangeMin, 0.0, "blockPosList range min");
        eq(points.rangeMax, 4.0, "blockPosList range max");

        ParamDecl emptyPoints = grouped.params.get(2);
        eq(emptyPoints.defaultValue, list(), "empty blockPosList default");
        check(emptyPoints.defaultValue instanceof ArrayList, "empty blockPosList default is ArrayList");
        check(emptyPoints.hasRange, "empty blockPosList hasRange");

        // `group` is contextual: it remains usable as an identifier when not followed by a string.
        ScriptProgram identifier = parse("let group = 1;\nfunction f() { return group; }\nparam x: int = 2 \"d\";");
        eq(identifier.params.size(), 1, "group remains usable as identifier");
        eq(identifier.params.get(0).group, null, "identifier group does not create a section");
        eq(identifier.statements.size(), 1, "statement count with group identifier");

        // Consecutive params in a section share it; the same title after another section repeats.
        ScriptProgram repeated = parse("""
            group "A";
            param p1: int = 1 "d";
            group "B";
            param p2: int = 2 "d";
            group "A";
            param p3: int = 3 "d";
            """);
        eq(repeated.params.get(0).group, "A", "p1 group");
        eq(repeated.params.get(1).group, "B", "p2 group");
        eq(repeated.params.get(2).group, "A", "p3 group");
    }

    private static void testParamGroupErrors() {
        expectParseError("param x: blockPosList = \"abc\" \"d\";", 1, 25, "must be a list of [x, y, z] integer lists");
        expectParseError("param x: blockPosList = [1, 2, 3] \"d\";", 1, 25, "must contain only [x, y, z] integer lists");
        expectParseError("param x: blockPosList = [[1, 2]] \"d\";", 1, 25, "must contain only [x, y, z] integer lists");
        expectParseError("param x: blockPosList = [[1, 2, 3.5]] \"d\";", 1, 25, "must contain only integer coordinates, got double");
        expectParseError("param x: blockPosList = [[1, 2, 3]] \"d\" range 2..4;", 1, 25, "Default length for parameter 'x' (1) is outside range 2..4");
        expectParseError("group \"\";\nparam x: int = 1 \"d\";", 1, 7, "Group title must not be blank");
        expectParseError("group \"Empty\";", 1, 1, "Group 'Empty' must contain at least one parameter");
        expectParseError("group \"A\"; group \"B\";\nparam x: int = 1 \"d\";", 1, 1, "Group 'A' must contain at least one parameter");
        expectParseError("group \"A\" param x: int = 1 \"d\";", 1, 11, "Expected ';' after group declaration");
    }

    // ==================================================================
    // Expressions and values
    // ==================================================================

    private static void testArithmetic() {
        eq(evalExpr("1 + 2"), 3L, "int add");
        eq(evalExpr("5 - 8"), -3L, "int subtract");
        eq(evalExpr("6 * 7"), 42L, "int multiply");
        eq(evalExpr("7 / 2"), 3L, "integer division truncates toward zero");
        eq(evalExpr("-7 / 2"), -3L, "negative integer division truncates toward zero");
        eq(evalExpr("7 / -2"), -3L, "negative divisor division");
        eq(evalExpr("7 % 2"), 1L, "integer modulo");
        eq(evalExpr("-7 % 2"), -1L, "negative integer modulo");
        eq(evalExpr("7 % -2"), 1L, "modulo with negative divisor");
        eq(evalExpr("7 / 2.0"), 3.5, "double division");
        eq(evalExpr("7.0 / 2"), 3.5, "double/int division");
        eq(evalExpr("7.5 % 2"), 1.5, "double modulo");
        eq(evalExpr("1 + 2.5"), 3.5, "int/double add");
        eq(evalExpr("2.5 * 2"), 5.0, "double/int multiply");
        eq(evalExpr("1.0 + 2.0"), 3.0, "double add");
        eq(evalExpr("2 * 3.0"), 6.0, "int * double result is double");
        eq(evalExpr("5 - 10.5"), -5.5, "int - double");
        eq(evalExpr("-5"), -5L, "unary minus int");
        eq(evalExpr("-2.5"), -2.5, "unary minus double");
        eq(evalExpr("abs(-9223372036854775808)"), Long.MIN_VALUE, "Long.MIN_VALUE absolute value wraps");
        // Integer/double equality after arithmetic.
        check(Boolean.TRUE.equals(evalExpr("1 + 2 == 3.0")), "1 + 2 == 3.0");
        check(Boolean.TRUE.equals(evalExpr("1 / 2 == 0")), "integer division result is int");
        check(Boolean.TRUE.equals(evalExpr("1 / 2.0 == 0.5")), "double division result is double");
    }

    private static void testArithmeticErrors() {
        expectExprError("1 / 0", "Division by zero");
        expectExprError("1 % 0", "Division by zero");
        expectExprError("1.0 / 0.0", "Division by zero");
        expectExprError("1 / 0.0", "Division by zero");
        expectExprError("1.0 / -0.0", "Division by zero");
        expectExprError("1.0 % 0.0", "Division by zero");
        expectExprError("\"a\" - 1", "Cannot apply '-' to string and int");
        expectExprError("1 * \"a\"", "Cannot apply '*' to int and string");
        expectExprError("true + 1", "Cannot apply '+' to bool and int");
        expectExprError("null + 1", "Cannot apply '+' to null and int");
        expectExprError("[] - []", "Cannot apply '-' to list and list");
        expectExprError("- \"a\"", "Cannot apply unary '-' to string");
        expectExprError("- true", "Cannot apply unary '-' to bool");
        expectExprError("- null", "Cannot apply unary '-' to null");
        // Error location points at the operator.
        ScriptRuntimeError e = expectRuntimeError("let a = 1;\nlet b = 0;\nlet c = a / b;", "Division by zero", "test.mcs:3:11", "at <top-level>");
        eq(e.value, "Division by zero", "runtime error value is the message");
    }

    private static void testAddAndLists() {
        eq(evalExpr("\"a\" + 1"), "a1", "string + int");
        eq(evalExpr("1 + \"a\""), "1a", "int + string");
        eq(evalExpr("\"x\" + true"), "xtrue", "string + bool");
        eq(evalExpr("\"x\" + null"), "xnull", "string + null");
        eq(evalExpr("\"x\" + 2.5"), "x2.5", "string + double");
        eq(evalExpr("\"x\" + [1, 2]"), "x[1, 2]", "string + list display");
        eq(evalExpr("\"x\" + {a: 1}"), "x{a: 1}", "string + map display");
        eq(evalExpr("\"a\" + \"b\" + \"c\""), "abc", "string concatenation chain");
        eq(evalExpr("1 + 2 + \"x\""), "3x", "left-associative mixed +");
        eq(evalExpr("\"x\" + 1 + 2"), "x12", "left-associative string +");
        eq(evalExpr("[1, 2] + [3]"), list(1L, 2L, 3L), "list + list returns a new list");
        eq(evalExpr("[] + []"), list(), "empty list + empty list");

        List<Object> captured = captureAll("""
            let a = [1, 2];
            let b = a;
            let c = a + [3];
            __cap(a.slice(0));
            __cap(c.slice(0));
            __cap(a == c);
            a += [4];
            __cap(a.slice(0));
            __cap(b.slice(0));
            __cap(a == b);
            __cap(c.slice(0));
            """);
        eq(captured.get(0), list(1L, 2L), "list + list does not modify the left operand");
        eq(captured.get(1), list(1L, 2L, 3L), "list + list result");
        eq(captured.get(2), false, "list + list creates a new list");
        eq(captured.get(3), list(1L, 2L, 4L), "list += list modifies the left list");
        eq(captured.get(4), list(1L, 2L, 4L), "list += list is visible through aliases");
        eq(captured.get(5), true, "list += list keeps identity");
        eq(captured.get(6), list(1L, 2L, 3L), "earlier list + result is unaffected");

        // list += itself appends a copy of its current contents.
        eq(captureAll("let l = [1, 2]; l += l; __cap(l);").get(0), list(1L, 2L, 1L, 2L), "list += itself");

        // String += produces a new string.
        captured = captureAll("""
            let s = "a";
            let t = s;
            s += "b";
            s += 1;
            __cap(s);
            __cap(t);
            """);
        eq(captured.get(0), "ab1", "string += chain");
        eq(captured.get(1), "a", "string += does not mutate aliases");

        // Objects are concatenated with their display strings.
        captured = captureAll("""
            let m = {k: 2};
            let r = "m=" + m;
            __cap(r);
            """, new LinkedHashMap<>());
        eq(captured.get(0), "m={k: 2}", "map concatenation");

        // Non-string, non-list addition of mismatched types errors.
        expectExprError("[1] + 1", "Cannot apply '+' to list and int");
        expectExprError("{} + {}", "Cannot apply '+' to map and map");
    }

    private static void testEquality() {
        eq(evalExpr("1 == 1"), true, "int equality");
        eq(evalExpr("1 == 1.0"), true, "int/double equality");
        eq(evalExpr("1.0 == 1"), true, "double/int equality");
        eq(evalExpr("1 != 2"), true, "int inequality");
        eq(evalExpr("1 != 1.0"), false, "int/double inequality");
        eq(evalExpr("0 == -0.0"), true, "negative zero equality");
        eq(evalExpr("\"a\" == \"a\""), true, "string content equality");
        eq(evalExpr("\"a\" == \"b\""), false, "string inequality");
        eq(evalExpr("\"1\" == 1"), false, "string vs int");
        eq(evalExpr("1 == \"1\""), false, "int vs string");
        eq(evalExpr("true == true"), true, "bool equality");
        eq(evalExpr("true == false"), false, "bool inequality");
        eq(evalExpr("true == 1"), false, "bool vs int");
        eq(evalExpr("null == null"), true, "null equality");
        eq(evalExpr("null == false"), false, "null vs false");
        eq(evalExpr("null == 0"), false, "null vs 0");
        eq(evalExpr("null != null"), false, "null inequality");
        eq(evalExpr("[] == []"), false, "distinct lists are not equal");
        eq(evalExpr("{} == {}"), false, "distinct maps are not equal");
        eq(evalExpr("[1, 2] == [1, 2]"), false, "distinct equal-content lists are not equal");
        eq(evalExpr("{a: 1} == {a: 1}"), false, "distinct equal-content maps are not equal");
        eq(evalExpr("[] == {}"), false, "list vs map");
        eq(evalExpr("[] == null"), false, "list vs null");
        // Exact long/double comparison (no precision loss).
        eq(evalExpr("9007199254740993 == 9007199254740992.0"), false, "exact long/double equality");
        eq(evalExpr("9007199254740993 > 9007199254740992.0"), true, "exact long/double comparison");
        // NaN is not equal to itself.
        eq(evalExpr("sqrt(-1) == sqrt(-1)"), false, "NaN == NaN is false");
        eq(evalExpr("sqrt(-1) != sqrt(-1)"), true, "NaN != NaN is true");

        HostThing box = new HostThing("box", 7);
        HostThing same = new HostThing("box", 7);
        HostThing other = new HostThing("other", 7);
        Map<String, Object> g = globals("box", box, "same", same, "other", other);
        List<Object> captured = captureAll("""
            let l = [1];
            let alias = l;
            let m = {a: 1};
            let malias = m;
            __cap(l == alias);
            __cap(m == malias);
            __cap(box == box);
            __cap(box == same);
            __cap(box == other);
            __cap(box == {});
            __cap(box == "box");
            __cap(box != other);
            """, g);
        eq(captured.get(0), true, "same list reference is equal");
        eq(captured.get(1), true, "same map reference is equal");
        eq(captured.get(2), true, "host object equal to itself");
        eq(captured.get(3), true, "host objects use Objects.equals");
        eq(captured.get(4), false, "host objects with different fields are not equal");
        eq(captured.get(5), false, "host object vs map");
        eq(captured.get(6), false, "host object vs string");
        eq(captured.get(7), true, "host object !=");
    }

    private static void testTruthinessAndLogic() {
        // Falsy values.
        for (String expr : List.of("false", "null", "0", "0.0", "-0.0", "\"\"", "[]", "{}")) {
            eq(evalExpr("bool(" + expr + ")"), false, "bool(" + expr + ") should be false");
            eq(evalExpr("!" + expr), true, "!" + expr + " should be true");
        }
        // Truthy values.
        for (String expr : List.of("true", "1", "-1", "0.1", "\"0\"", "\"false\"", "[0]", "{a: null}", "sqrt(-1)")) {
            eq(evalExpr("bool(" + expr + ")"), true, "bool(" + expr + ") should be true");
            eq(evalExpr("!" + expr), false, "!" + expr + " should be false");
        }

        // && and || return booleans (not operands), and short-circuit.
        eq(evalExpr("2 && 3"), true, "2 && 3 is bool true");
        eq(evalExpr("0 || \"x\""), true, "0 || \"x\" is bool true");
        eq(evalExpr("\"\" && 1"), false, "\"\" && 1");
        eq(evalExpr("null || 0"), false, "null || 0");
        eq(evalExpr("\"x\" && \"y\""), true, "truthy && truthy");
        eq(evalExpr("0 && 1"), false, "falsy &&");
        eq(evalExpr("1 || 0"), true, "truthy ||");
        eq(evalExpr("!true"), false, "!true");
        eq(evalExpr("!0"), true, "!0");
        eq(evalExpr("!!\"x\""), true, "!!\"x\"");
        // Short-circuit: the right operand is not evaluated.
        eq(evalExpr("false && (1 / 0 == 0)"), false, "&& short circuit");
        eq(evalExpr("true || (1 / 0 == 0)"), true, "|| short circuit");
        check(Boolean.TRUE.equals(evalExpr("0 || 1 || (1 / 0 == 0)")), "|| short circuit after truthy");
        check(Boolean.FALSE.equals(evalExpr("1 && 0 && (1 / 0 == 0)")), "&& short circuit after falsy");

        // ?? returns the left value unless it is null, and short-circuits.
        eq(evalExpr("null ?? 5"), 5L, "null ?? 5");
        eq(evalExpr("0 ?? 5"), 0L, "0 ?? 5");
        eq(evalExpr("false ?? 5"), false, "false ?? 5");
        eq(evalExpr("\"\" ?? 5"), "", "\"\" ?? 5");
        eq(evalExpr("[] ?? 5"), list(), "[] ?? 5");
        eq(evalExpr("null ?? null"), null, "null ?? null");
        eq(evalExpr("null ?? 1 ?? 2"), 1L, "?? chain");
        eq(evalExpr("1 ?? (1 / 0)"), 1L, "?? short circuit");
        eq(evalExpr("null ?? [1, 2]"), list(1L, 2L), "?? returns the right value");

        // ?? precedence: || binds tighter than ??, and ?? binds tighter than ternary.
        eq(evalExpr("null ?? false || true"), true, "null ?? (false || true)");
        eq(evalExpr("false || true ?? 5"), true, "(false || true) ?? 5");
        eq(evalExpr("0 ?? 5 || false"), 0L, "0 ?? (5 || false)");
        eq(evalExpr("null ?? false ? \"a\" : \"b\""), "b", "(null ?? false) ? ...");

        // Side-effect based short-circuit checks through a host state object.
        StateHost state = new StateHost();
        state.values.put("zero", null);
        state.values.put("calls", 0L);
        state.method("bump", (args, ctx) -> {
            state.values.put("calls", (Long) state.values.get("calls") + 1L);
            return Boolean.TRUE;
        });
        Map<String, Object> g = globals("state", state);
        List<Object> captured = captureAll("""
            let a = false && state.bump();
            let b = true || state.bump();
            let c = state.zero ?? state.bump();
            let d = 1 ?? state.bump();
            let e = 0 || state.bump();
            __cap([a, b, c, d, e]);
            """, g);
        eq(captured.get(0), list(false, true, true, 1L, true), "short-circuit / nullish results");
        eq(state.values.get("calls"), 2L, "bump called exactly twice (?? and 0 ||)");

        // Ternary uses truthiness and evaluates only the selected branch.
        eq(evalExpr("true ? 1 : 2"), 1L, "ternary true");
        eq(evalExpr("false ? 1 : 2"), 2L, "ternary false");
        eq(evalExpr("0 ? 1 : 2"), 2L, "ternary falsy condition");
        eq(evalExpr("\"x\" ? 1 : 2"), 1L, "ternary truthy condition");
        eq(evalExpr("false ? 1 : true ? 2 : 3"), 2L, "ternary right associative");
        eq(evalExpr("true ? false ? 1 : 2 : 3"), 2L, "nested ternary in then branch");
        eq(evalExpr("true ? 1 : (1 / 0)"), 1L, "ternary only evaluates selected branch");
        // Assignment is allowed in ternary branches.
        List<Object> ternary = captureAll("""
            let x = 0;
            let y = true ? x = 1 : x = 2;
            let z = false ? x = 3 : x = 4;
            __cap([x, y, z]);
            """);
        eq(ternary.get(0), list(4L, 1L, 4L), "assignments inside ternary branches");
    }

    private static void testComparison() {
        eq(evalExpr("1 < 2"), true, "int <");
        eq(evalExpr("2 < 2"), false, "int < equal");
        eq(evalExpr("2 <= 2"), true, "int <=");
        eq(evalExpr("3 > 2"), true, "int >");
        eq(evalExpr("2 >= 3"), false, "int >=");
        eq(evalExpr("1 < 1.5"), true, "int < double");
        eq(evalExpr("1.5 > 1"), true, "double > int");
        eq(evalExpr("2.0 >= 2"), true, "double >= int");
        eq(evalExpr("-1 < 0"), true, "negative < zero");
        eq(evalExpr("\"a\" < \"b\""), true, "string <");
        eq(evalExpr("\"abc\" < \"abd\""), true, "string prefix comparison");
        eq(evalExpr("\"Z\" < \"a\""), true, "UTF-16 code unit ordering");
        eq(evalExpr("\"b\" >= \"b\""), true, "string >=");
        eq(evalExpr("\"a\" > \"B\""), true, "lowercase after uppercase");
        // Chained relational operators compare booleans, which is an error.
        expectExprError("1 < 2 < 3", "Cannot compare bool and int with '<'");
    }

    private static void testPrecedence() {
        eq(evalExpr("1 + 2 * 3"), 7L, "* before +");
        eq(evalExpr("(1 + 2) * 3"), 9L, "parentheses");
        eq(evalExpr("-2 * 3"), -6L, "unary minus before *");
        eq(evalExpr("10 - 3 - 2"), 5L, "- left associative");
        eq(evalExpr("10 / 2 * 3"), 15L, "/ and * left associative");
        eq(evalExpr("1 + 2 * 3 == 7"), true, "arithmetic before equality");
        eq(evalExpr("1 < 2 == true"), true, "relational before equality");
        eq(evalExpr("1 == 1 && 2 == 2"), true, "equality before &&");
        eq(evalExpr("true || false && false"), true, "&& before ||");
        eq(evalExpr("false && false || true"), true, "&& before || (2)");
        eq(evalExpr("false || true && false"), false, "&& binds tighter than ||");
        eq(evalExpr("!false == true"), true, "! before ==");
        eq(evalExpr("!(false == true)"), true, "parenthesized !");
        eq(evalExpr("!0 && 1"), true, "! before &&");
        eq(evalExpr("1 + 2 < 4"), true, "+ before <");
        eq(evalExpr("2 * 3 < 7"), true, "* before <");
        eq(evalExpr("1 + 1 == 2 ? \"y\" : \"n\""), "y", "ternary condition precedence");
        eq(evalExpr("null ?? 0 ? \"a\" : \"b\""), "b", "?? before ternary");
        eq(evalExpr("1 < 2 && 3 > 2 || false"), true, "relational/&&/|| precedence");
        // Assignment is right associative and lower than ternary.
        List<Object> captured = captureAll("""
            let a = 0;
            let b = 0;
            let c = 0;
            a = b = 3;
            __cap([a, b]);
            c = true ? 5 : 6;
            __cap(c);
            let d = 1;
            d += 2 * 3;
            __cap(d);
            """);
        eq(captured.get(0), list(3L, 3L), "right-associative assignment");
        eq(captured.get(1), 5L, "assignment of ternary");
        eq(captured.get(2), 7L, "compound assignment evaluates RHS with full precedence");
        // Prefix/postfix ++ are postfix/highest precedence operators.
        eq(evalExpr("1 + 2 * 3 - 4 / 2"), 5L, "mixed arithmetic precedence");
    }

    private static void testAssignmentsAndUpdates() {
        List<Object> captured = captureAll("""
            let a = 10;
            __cap(a = 5);
            __cap(a);
            __cap(a += 2);
            __cap(a -= 1);
            __cap(a *= 3);
            __cap(a /= 2);
            __cap(a %= 7);
            __cap(a);
            """);
        eq(captured, list(5L, 5L, 7L, 6L, 18L, 9L, 2L, 2L), "assignment and compound assignment results");

        captured = captureAll("""
            let x = 1;
            __cap(x++);
            __cap(x);
            __cap(++x);
            __cap(x--);
            __cap(--x);
            __cap(x);
            let d = 1.5;
            __cap(d++);
            __cap(d);
            __cap(++d);
            d += 0.5;
            __cap(d);
            """);
        eq(captured, list(1L, 2L, 3L, 3L, 1L, 1L, 1.5, 2.5, 3.5, 4.0), "postfix/prefix/compound on int and double");

        // Increment/decrement work on members and indexes; compound `+=` mutates lists in place.
        captured = captureAll("""
            let m = {x: 1};
            m.x++;
            __cap(m.x);
            ++m.x;
            __cap(m.x);
            m.x += 10;
            __cap(m.x);
            let l = [10, 20];
            l[0]++;
            __cap(l[0]);
            --l[-1];
            __cap(l[1]);
            l[1] += 5;
            __cap(l[1]);
            let mm = {list: [1]};
            let alias = mm.list;
            mm.list += [2];
            __cap(alias);
            __cap(mm.list == alias);
            """);
        eq(captured, list(2L, 3L, 13L, 11L, 19L, 24L, list(1L, 2L), true),
            "member/index updates and in-place list += through a member");

        // `a = b = c` evaluates right to left.
        captured = captureAll("""
            let a = 0;
            let b = 0;
            a = b = 7;
            __cap([a, b]);
            """);
        eq(captured.get(0), list(7L, 7L), "assignment chain");

        // Index/member target expressions are evaluated only once.
        StateHost state = new StateHost();
        state.values.put("calls", 0L);
        state.method("next", (args, ctx) -> {
            long n = (Long) state.values.get("calls");
            state.values.put("calls", n + 1L);
            return 0L;
        });
        List<Object> viaHost = captureAll("""
            let l = [1, 2];
            l[state.next()]++;
            __cap(l);
            __cap(state.calls);
            """, globals("state", state));
        eq(viaHost.get(0), list(2L, 2L), "index target evaluated once before increment");
        eq(viaHost.get(1), 1L, "index expression evaluated exactly once");

        // Errors on non-numeric updates and undefined targets.
        expectRuntimeError("let s = \"a\"; s++;", "Cannot increment value of type string");
        expectRuntimeError("let b = true; b--;", "Cannot decrement value of type bool");
        expectRuntimeError("let m = {x: null}; m.x++;", "Cannot increment value of type null");
        ScriptRuntimeError e = expectRuntimeError("nope = 1;", "Undefined variable 'nope'", "test.mcs:1:1");
        eq(e.value, "Undefined variable 'nope'", "assignment to undeclared variable");
        expectRuntimeError("nope += 1;", "Undefined variable 'nope'", "test.mcs:1:1");
        expectRuntimeError("nope++;", "Undefined variable 'nope'", "test.mcs:1:1");
        eq(captureAll("let x = 1; x += \"a\"; __cap(x);").get(0), "1a", "int += string concatenates");
        expectRuntimeError("let x = 1; x -= \"a\";", "Cannot apply '-' to int and string");
    }

    private static void testDisplay() {
        eq(evalExpr("str(null)"), "null", "str(null)");
        eq(evalExpr("str(true)"), "true", "str(true)");
        eq(evalExpr("str(false)"), "false", "str(false)");
        eq(evalExpr("str(42)"), "42", "str(int)");
        eq(evalExpr("str(-7)"), "-7", "str(negative int)");
        eq(evalExpr("str(1.0)"), "1", "str(1.0) strips .0");
        eq(evalExpr("str(1.5)"), "1.5", "str(1.5)");
        eq(evalExpr("str(0.0)"), "0", "str(0.0)");
        eq(evalExpr("str(-0.0)"), "0", "str(-0.0)");
        eq(evalExpr("str(2.25)"), "2.25", "str(2.25)");
        eq(evalExpr("str(100.0)"), "100", "str(100.0)");
        eq(evalExpr("str(0.1 + 0.2)"), "0.30000000000000004", "str preserves double representation");
        eq(evalExpr("str(\"hi\")"), "hi", "str(string)");
        eq(evalExpr("str([1, \"a\", true, null, 2.5])"), "[1, a, true, null, 2.5]", "str(list)");
        eq(evalExpr("str({a: 1, b: \"x\"})"), "{a: 1, b: x}", "str(map)");
        eq(evalExpr("str([])"), "[]", "str(empty list)");
        eq(evalExpr("str({})"), "{}", "str(empty map)");
        eq(evalExpr("str([[1], {k: [2]}])"), "[[1], {k: [2]}]", "str(nested collections)");
        eq(evalExpr("\"\" + 1.0"), "1", "float display in concatenation");
        eq(evalExpr("\"\" + [1, 2]"), "[1, 2]", "list display in concatenation");
        eq(evalExpr("str(1 / 2.0)"), "0.5", "str(double division)");

        HostThing thing = new HostThing("box", 7);
        List<Object> captured = captureAll("""
            __cap(str(thing));
            __cap("t=" + thing);
            __cap(str([thing]));
            """, globals("thing", thing));
        eq(captured.get(0), "Thing(box)", "str(host) uses scriptDisplay");
        eq(captured.get(1), "t=Thing(box)", "host display in concatenation");
        eq(captured.get(2), "[Thing(box)]", "host display inside list");
        eq(thing.scriptType(), "thing", "host scriptType");
    }

    // ==================================================================
    // Statements and control flow
    // ==================================================================

    private static void testIfElse() {
        List<Object> captured = captureAll("""
            let out = [];
            if (true) out.add("a");
            if (false) out.add("b"); else out.add("c");
            let x = 1;
            if (x == 1) {
                out.add("one");
            } else if (x == 2) {
                out.add("two");
            } else {
                out.add("other");
            }
            if (0) out.add("falsy"); else out.add("else-for-0");
            if ("x") { out.add("truthy-string"); }
            // Dangling else binds to the nearest if.
            let y = 0;
            if (false) if (true) y = 1; else y = 2;
            out.add(y);
            __cap(out);
            """);
        eq(captured.get(0), list("a", "c", "one", "else-for-0", "truthy-string", 0L), "if/else behaviour (dangling else binds to inner if)");

        // Nested blocks and scoping inside branches.
        eq(captureAll("""
            let x = 1;
            if (true) {
                let x = 2;
                __cap(x);
            }
            __cap(x);
            """), list(2L, 1L), "block scope inside if");
        // Single-statement bodies execute in a child scope (assignment reaches outer vars).
        eq(captureAll("""
            let x = 0;
            if (true) x = 5;
            __cap(x);
            """).get(0), 5L, "single-statement if body assignment");
    }

    private static void testWhile() {
        eq(captureAll("""
            let sum = 0;
            let i = 1;
            while (i <= 10) {
                sum += i;
                i++;
            }
            __cap(sum);
            """).get(0), 55L, "while sum 1..10");

        eq(captureAll("""
            let n = 0;
            while (true) {
                n++;
                if (n == 4) break;
            }
            __cap(n);
            """).get(0), 4L, "while + break");

        eq(captureAll("""
            let out = [];
            let i = 0;
            while (i < 6) {
                i++;
                if (i % 2 == 0) continue;
                out.add(i);
            }
            __cap(out);
            """).get(0), list(1L, 3L, 5L), "while + continue");

        // Nested loops: break/continue affect only the innermost loop.
        eq(captureAll("""
            let out = [];
            for (let i = 0; i < 3; i++) {
                for (let j = 0; j < 3; j++) {
                    if (j == 1) break;
                    out.add(i * 10 + j);
                }
            }
            __cap(out);
            """).get(0), list(0L, 10L, 20L), "nested break");

        eq(captureAll("""
            let out = [];
            for (let i = 0; i < 3; i++) {
                for (let j = 0; j < 3; j++) {
                    if (j == 1) continue;
                    out.add(i * 10 + j);
                }
            }
            __cap(out);
            """).get(0), list(0L, 2L, 10L, 12L, 20L, 22L), "nested continue");

        // while body can be a single statement; child scope avoids redeclaration on loop back edge.
        eq(captureAll("""
            let n = 0;
            while (n < 3) n++;
            __cap(n);
            """).get(0), 3L, "single-statement while body");
        eq(captureAll("""
            let out = [];
            let i = 0;
            while (i < 3) {
                let local = i * 2;
                out.add(local);
                i++;
            }
            __cap(out);
            """).get(0), list(0L, 2L, 4L), "let declared in while block is fresh each iteration");

        // A while loop over a falsy condition never executes its body.
        eq(captureAll("let n = 0; while (0) n++; __cap(n);").get(0), 0L, "while false body skipped");
        eq(captureAll("let n = 0; while (n < 3) { n++; } __cap(n);").get(0), 3L, "while normal");
    }

    private static void testFor() {
        eq(captureAll("""
            let sum = 0;
            for (let i = 0; i < 5; i++) {
                sum += i;
            }
            __cap(sum);
            """).get(0), 10L, "for sum");

        // continue still runs the update expression.
        eq(captureAll("""
            let n = 0;
            for (let i = 0; i < 4; i++) {
                if (i % 2 == 0) continue;
                n++;
            }
            __cap(n);
            """).get(0), 2L, "continue in for runs update");

        // break leaves the loop and skips update.
        eq(captureAll("""
            let i = 0;
            let last = -1;
            for (let j = 0; j < 10; j++) {
                i++;
                last = j;
                if (j == 2) break;
            }
            __cap(i);
            __cap(last);
            """), list(3L, 2L), "break in for");

        // Mixed int/double update and multiple expressions.
        eq(captureAll("""
            let total = 0;
            for (let i = 0; i < 3; i++) {
                for (let j = 0; j < 2; j++) {
                    total++;
                }
            }
            __cap(total);
            """).get(0), 6L, "nested for loops");

        // Init expression (no let), empty init/condition/update, and body single statement.
        eq(captureAll("""
            let i = 0;
            for (i = 0; i < 3; i++) { }
            __cap(i);
            """).get(0), 3L, "for with expression init");
        eq(captureAll("""
            let n = 0;
            for (;;) {
                n++;
                if (n == 3) break;
            }
            __cap(n);
            """).get(0), 3L, "for (;;) with break");
        eq(captureAll("""
            let n = 0;
            for (let i = 0; i < 3; i++) n += i;
            __cap(n);
            """).get(0), 3L, "for with single-statement body");
        eq(captureAll("""
            for (let i = 0; i < 3; i++) let x = i;
            __cap("done");
            """).get(0), "done", "for body with let is scoped per iteration");
        eq(captureAll("""
            let x = 0;
            for (let i = 0; i < 3; i = i + 1) { x = i; }
            __cap(x);
            """).get(0), 2L, "for with explicit update assignment");

        // Initializer `let` is scoped to the loop.
        expectRuntimeError("for (let i = 0; i < 1; i++) { }\ni;", "Undefined variable 'i'", "test.mcs:2:1");
        // Initializer variable is visible in condition/update/body.
        eq(captureAll("""
            let out = [];
            for (let i = 0; i < 3; i++) { out.add(i); }
            __cap(out);
            """).get(0), list(0L, 1L, 2L), "loop variable visible in body");
    }

    private static void testForIn() {
        eq(captureAll("""
            let out = [];
            for (let x in [3, 4, 5]) out.add(x);
            __cap(out);
            """).get(0), list(3L, 4L, 5L), "for-in list");

        eq(captureAll("""
            let out = [];
            for (let c in "abc") out.add(c);
            __cap(out);
            """).get(0), list("a", "b", "c"), "for-in string chars");

        eq(captureAll("""
            let m = {b: 2, a: 1, c: 3};
            let out = [];
            for (let k in m) out.add(k);
            __cap(out);
            """).get(0), list("b", "a", "c"), "for-in map keys in insertion order");

        eq(captureAll("""
            let out = [];
            for (let x in [1, 2, 3, 4, 5]) {
                if (x == 2) continue;
                if (x == 5) break;
                out.add(x);
            }
            __cap(out);
            """).get(0), list(1L, 3L, 4L), "for-in break/continue");

        eq(captureAll("""
            let out = [];
            for (let x in []) { out.add(x); }
            __cap(out);
            """).get(0), list(), "for-in empty list");
        expectRuntimeError("for (let x in []) { }\nx;", "Undefined variable 'x'", "test.mcs:2:1");

        // Iteration uses a snapshot: mutating the list inside the loop does not break iteration.
        eq(captureAll("""
            let l = [1, 2, 3];
            let out = [];
            for (let x in l) {
                out.add(x);
                l.add(99);
            }
            __cap(out);
            __cap(l.length);
            """), list(list(1L, 2L, 3L), 6L), "for-in list snapshot");

        eq(captureAll("""
            let l = [1, 2, 3];
            for (let x in l) {
                l.remove(x);
            }
            __cap(l);
            """).get(0), list(), "removing elements during for-in is safe");

        // Iteration variable can be reassigned inside the body; next iteration overwrites it.
        eq(captureAll("""
            let out = [];
            for (let x in [1, 2]) {
                x = x * 10;
                out.add(x);
            }
            __cap(out);
            """).get(0), list(10L, 20L), "for-in variable reassignment");

        // Non-iterable values error clearly.
        expectRuntimeError("for (let x in 123) { }", "Cannot iterate over int", "expected list, string, or map");
        expectRuntimeError("for (let x in null) { }", "Cannot iterate over null");
        expectRuntimeError("for (let x in {a: 1}.a) { }", "Cannot iterate over int");
    }

    private static void testSwitch() {
        // Fallthrough until break.
        eq(captureAll("""
            let out = [];
            switch (1) {
                case 1: out.add("one");
                case 2: out.add("two"); break;
                case 3: out.add("three"); break;
                default: out.add("def");
            }
            __cap(out);
            """).get(0), list("one", "two"), "switch fallthrough");

        eq(captureAll("""
            let out = [];
            switch (2) {
                case 1: out.add("one");
                case 2: out.add("two"); break;
                case 3: out.add("three"); break;
                default: out.add("def");
            }
            __cap(out);
            """).get(0), list("two"), "switch match in the middle");

        eq(captureAll("""
            let out = [];
            switch (3) {
                case 1: out.add("one"); break;
                case 2: out.add("two"); break;
                default: out.add("def");
            }
            __cap(out);
            """).get(0), list("def"), "switch default");

        eq(captureAll("""
            let out = [];
            switch (9) {
                case 1: out.add("one"); break;
                case 2: out.add("two"); break;
            }
            __cap(out);
            """).get(0), list(), "switch without match or default");

        // default positioned before matching cases does not interfere with matching.
        eq(captureAll("""
            let out = [];
            switch (1) {
                default: out.add("def");
                case 1: out.add("one"); break;
                case 2: out.add("two");
            }
            __cap(out);
            """).get(0), list("one"), "switch default before matching case");

        // No match, default before cases: starts at default and falls through the following cases.
        eq(captureAll("""
            let out = [];
            switch (9) {
                default: out.add("def");
                case 1: out.add("one");
                case 2: out.add("two"); break;
            }
            __cap(out);
            """).get(0), list("def", "one", "two"), "switch default fallthrough");

        // String labels, expression labels, numeric cross-type matching.
        eq(captureAll("""
            let out = [];
            let a = 2;
            switch ("b") {
                case "a": out.add("A"); break;
                case "b": out.add("B"); break;
                case "c": out.add("C"); break;
            }
            switch (a) {
                case 1 + 1: out.add("sum"); break;
                case a: out.add("var"); break;
            }
            switch (1) {
                case 1.0: out.add("numeric-equal"); break;
                default: out.add("no");
            }
            __cap(out);
            """).get(0), list("B", "sum", "numeric-equal"), "switch labels");

        // Case expressions are evaluated in order only until a match is found.
        eq(captureAll("""
            let out = [];
            function next() { out.add("eval"); return 2; }
            switch (1) {
                case 1: out.add("one"); break;
                case next(): out.add("two"); break;
            }
            __cap(out);
            """).get(0), list("one"), "case expressions after a match are not evaluated");
        eq(captureAll("""
            let out = [];
            function next() { out.add("eval"); return 2; }
            switch (2) {
                case 1: out.add("one"); break;
                case next(): out.add("two"); break;
            }
            __cap(out);
            """).get(0), list("eval", "two"), "case expressions evaluated until match");

        // break inside switch exits the switch; continue inside switch targets the outer loop.
        eq(captureAll("""
            let out = [];
            for (let i = 0; i < 3; i++) {
                switch (i) {
                    case 1: continue;
                    case 2: break;
                    default: out.add("d" + i);
                }
                out.add("after" + i);
            }
            __cap(out);
            """).get(0), list("d0", "after0", "after2"), "continue in switch targets enclosing loop; break exits switch");

        // Nested switch: break exits the inner switch only.
        eq(captureAll("""
            let out = [];
            switch (1) {
                case 1:
                    switch (2) {
                        case 2: out.add("inner"); break;
                        default: out.add("bad");
                    }
                    out.add("outer-after-inner"); break;
                default: out.add("bad");
            }
            __cap(out);
            """).get(0), list("inner", "outer-after-inner"), "nested switch break");

        // All case bodies share the switch's block scope, which shadows the outer scope.
        eq(captureAll("""
            let x = 1;
            switch (1) {
                case 1:
                    let x = 2;
                    __cap(x);
                    break;
            }
            __cap(x);
            """), list(2L, 1L), "switch scope");

        // Empty switch, empty case body.
        eq(captureAll("let out = []; switch (1) { } switch (1) { case 1: } __cap(out);").get(0), list(), "empty switch");
    }

    private static void testEmptyStatements() {
        eq(captureAll("""
            ;
            let x = 1;;
            if (true); else;
            while (false);
            for (let i = 0; i < 2; i++);
            for (let v in [1, 2]);
            ;
            __cap(x);
            """).get(0), 1L, "empty statements are legal");
        eq(parse(";;;").statements.size(), 3, "empty statements are AST statements");
    }

    private static void testFunctions() {
        // Hoisting: functions can be called before their declaration.
        eq(captureAll("""
            __cap(fact(5));
            function fact(n) {
                if (n <= 1) return 1;
                return n * fact(n - 1);
            }
            """).get(0), 120L, "function hoisting and recursion");

        // Parameter handling: missing arguments are null, extra arguments are ignored.
        eq(captureAll("""
            function f(a, b) { return [a, b]; }
            __cap(f(1));
            __cap(f(1, 2, 3));
            __cap(f());
            """), list(list(1L, null), list(1L, 2L), list(null, null)), "argument binding");

        eq(captureAll("""
            function noReturn() { let x = 1; }
            function bareReturn() { return; }
            function explicitNull() { return null; }
            __cap(noReturn());
            __cap(bareReturn());
            __cap(explicitNull());
            """), list(null, null, null), "functions without a value return null");

        // Top-level variables are visible inside functions; functions see the top-level scope, not
        // the caller's local scope.
        eq(captureAll("""
            let base = 10;
            function addBase(x) { return x + base; }
            __cap(addBase(5));
            function outer() {
                let local = 99;
                return inner();
            }
            function inner() { return base; }
            __cap(outer());
            """), list(15L, 10L), "functions access top-level variables only");

        // Function locals are not visible outside the function.
        expectRuntimeError("""
            function f() { let secret = 1; return secret; }
            f();
            secret;
            """, "Undefined variable 'secret'", "test.mcs:3:1");

        // A function called before a top-level let initializer has run cannot see the variable yet.
        expectRuntimeError("""
            function f() { return later; }
            f();
            let later = 1;
            """, "Undefined variable 'later'");

        // Functions can mutate top-level variables.
        eq(captureAll("""
            let counter = 0;
            function bump() { counter = counter + 1; }
            bump();
            bump();
            __cap(counter);
            """).get(0), 2L, "function mutating top-level variable");

        // Parameters shadow top-level variables without changing them.
        eq(captureAll("""
            let x = 1;
            function f(x) { x = 5; return x; }
            __cap(f(2));
            __cap(x);
            """), list(5L, 1L), "parameter shadows top-level variable");

        // return from loops and nested blocks.
        eq(captureAll("""
            function find(list, value) {
                for (let i = 0; i < list.length; i++) {
                    if (list[i] == value) return i;
                }
                return -1;
            }
            __cap(find([5, 6, 7], 7));
            __cap(find([5], 9));
            function early(n) {
                let i = 0;
                while (true) {
                    i++;
                    if (i == n) return i * 10;
                }
            }
            __cap(early(3));
            """), list(2L, -1L, 30L), "return from loops");

        // Mutual recursion.
        eq(captureAll("""
            __cap(isEven(10));
            __cap(isOdd(10));
            __cap(isOdd(7));
            function isEven(n) {
                if (n == 0) return true;
                return isOdd(n - 1);
            }
            function isOdd(n) {
                if (n == 0) return false;
                return isEven(n - 1);
            }
            """), list(true, false, true), "mutual recursion");

        // A script that only declares functions does not run them; main is not called automatically.
        List<Object> auto = captureAll("""
            function main() { __cap("ran"); }
            """);
        eq(auto.size(), 0, "main is not called automatically");
        eq(captureAll("""
            function main() { __cap("ran"); }
            main();
            """).get(0), "ran", "explicit main call");
        eq(parse("function main() { return 1; }").statements.size(), 0, "functions are not statements");

        // Functions cannot be redeclared; parameters cannot be duplicated.
        expectParseError("function f() {}\nfunction f() {}", 2, 10, "Duplicate function declaration 'f'");
        expectParseError("function f(a, a) {}", 1, 15, "Duplicate parameter 'a' in function 'f'");

        // Function names are ordinary identifiers at call sites; a local variable of the same name
        // shadows the function.
        eq(captureAll("""
            function f() { return 1; }
            function g() {
                let f = 5;
                return f;
            }
            __cap(g());
            """).get(0), 5L, "local variable shadows function name");
        expectRuntimeError("""
            function f() { return 1; }
            function g() {
                let f = 5;
                return f();
            }
            g();
            """, "Cannot call 'f': it is not a function", "got int");

        // Calling a non-function errors before evaluating arguments.
        expectRuntimeError("let x = 5; x();", "Cannot call 'x': it is not a function", "got int");

        // Nested function declarations and anonymous functions are not supported.
        expectParseError("function f() {\n    let g = function() {};\n}", 2, 13, "Expected expression, found 'function'");
    }

    private static void testRecursion() {
        eq(captureAll("""
            function fib(n) {
                if (n < 2) return n;
                return fib(n - 1) + fib(n - 2);
            }
            __cap(fib(10));
            function sum(n) {
                if (n == 0) return 0;
                return n + sum(n - 1);
            }
            __cap(sum(255));
            """), list(55L, 32640L), "recursion up to depth 256");

        // Exactly 256 nested calls are allowed.
        eq(captureAll("""
            function down(n) {
                if (n == 0) return 0;
                return 1 + down(n - 1);
            }
            __cap(down(255));
            """), list(255L), "recursion at maximum allowed depth");

        // Depth limit: the 257th nested call fails with a clear error.
        ScriptRuntimeError depth = expectRuntimeError("""
            function down(n) {
                if (n == 0) return 0;
                return 1 + down(n - 1);
            }
            down(256);
            """, "Maximum call depth (256) exceeded while calling 'down'", "test.mcs:3:16",
            "at down() test.mcs:3:16", "at <top-level> test.mcs:5:1");
        check(depth.formattedMessage().contains("at down()"), "depth error carries a call stack");
        check(depth.formattedMessage().contains("<top-level>"), "depth error reaches the top-level frame");

        // Infinite recursion is caught by the depth limit, not a Java StackOverflowError.
        ScriptRuntimeError infinite = expectRuntimeError("""
            function f() { return f(); }
            f();
            """, "Maximum call depth (256) exceeded while calling 'f'");
        eq(infinite.value, infinite.rawMessage(), "depth error value is its message");
    }

    private static void testAsyncAwait() {
        List<Object> slept = new ArrayList<>();
        Map<String, Object> g = globals("sleep", (ScriptNativeFunction) (args, ctx) -> {
            slept.add(args.get(0));
            return null;
        });
        List<Object> captured = captureAll("""
            async function work(x) {
                await sleep(10);
                return await (x + 1);
            }
            function plain(x) { return x * 2; }
            __cap(await work(4));
            __cap(await plain(21));
            await sleep(5);
            """, g);
        eq(captured, list(5L, 42L), "async/await results");
        eq(slept, list(10L, 5L), "host sleep calls via await");

        // await is a unary operator: it binds tighter than binary operators.
        eq(evalExpr("await 1 + 2"), 3L, "await binds tighter than +");
        eq(evalExpr("await (1 + 2)"), 3L, "parenthesized await operand");
        eq(evalExpr("1 + await 2"), 3L, "await in right operand");
        eq(evalExpr("!await false"), true, "await with !");
        eq(captureAll("""
            let x = 1;
            __cap(await (x = 5));
            __cap(x);
            """), list(5L, 5L), "await with parenthesized assignment");
        expectParseError("await x = 5;", 1, 9, "Invalid assignment target");
        eq(evalExpr("await [1, 2]"), list(1L, 2L), "await on a value");
        eq(evalExpr("await {a: 1}"), map("a", 1L), "await on a map");
        eq(evalExpr("await null"), null, "await null");
        eq(evalExpr("await -5"), -5L, "await with unary minus");

        // await can appear at the top level and inside conditions/loops.
        eq(captureAll("""
            let n = 0;
            while (await (n < 3)) n++;
            __cap(n);
            """).get(0), 3L, "await in while condition");
        expectParseError("await;", 1, 6, "Expected expression", "found ';'");
        expectParseError("async function f() { await }\n", 1, 28, "Expected expression", "found '}'");
        // `await` may only be used as an operator; it cannot be a variable name.
        expectParseError("let await = 1;", 1, 5, "Expected variable name after 'let'", "found 'await'");
        expectParseError("let async = 1;", 1, 5, "Expected variable name after 'let'", "found 'async'");
    }

    private static void testScope() {
        eq(captureAll("""
            let x = 1;
            {
                let x = 2;
                __cap(x);
                {
                    let x = 3;
                    __cap(x);
                }
                __cap(x);
            }
            __cap(x);
            """), list(2L, 3L, 2L, 1L), "block shadowing");

        eq(captureAll("""
            let x = 1;
            {
                x = 2;
                __cap(x);
            }
            __cap(x);
            """), list(2L, 2L), "assignment without shadow reaches the outer scope");

        eq(captureAll("""
            let x = 1;
            {
                let x = x + 1;
                __cap(x);
            }
            __cap(x);
            """), list(2L, 1L), "initializer resolves the outer variable before declaring the new one");

        eq(captureAll("""
            {
                let x = 1;
            }
            let x = 2;
            __cap(x);
            """).get(0), 2L, "redeclaration in a sibling scope is allowed");

        // Same-scope redeclaration is a runtime error at the second declaration.
        ScriptRuntimeError dup = expectRuntimeError("""
            let x = 1;
            let x = 2;
            """, "Variable 'x' is already declared in this scope", "test.mcs:2:1");
        eq(dup.value, "Variable 'x' is already declared in this scope", "redeclaration error value");
        expectRuntimeError("let x = 1; { let x = 2; } let x = 3;", "Variable 'x' is already declared in this scope", "test.mcs:1:27");

        // let without an initializer.
        eq(captureAll("""
            let x;
            __cap(x);
            x = 5;
            __cap(x);
            """), list(null, 5L), "let without initializer");

        // Undefined variables and functions.
        ScriptRuntimeError undef = expectRuntimeError("let x = missing;", "Undefined variable 'missing'", "test.mcs:1:9");
        eq(undef.value, "Undefined variable 'missing'", "undefined variable error value");
        expectRuntimeError("missing;", "Undefined variable 'missing'", "test.mcs:1:1");
        expectRuntimeError("missing();", "Undefined function 'missing'", "test.mcs:1:1");
        expectExprError("typeof(missing)", "Undefined variable 'missing'");

        // catch and for-in variables are scoped to their construct.
        expectRuntimeError("try { throw \"x\"; } catch (e) { }\ne;", "Undefined variable 'e'", "test.mcs:2:1");
        expectRuntimeError("for (let v in [1]) { }\nv;", "Undefined variable 'v'", "test.mcs:2:1");

        // A loop body block's let does not leak to the next iteration.
        eq(captureAll("""
            let out = [];
            for (let i = 0; i < 3; i++) {
                let local = i;
                out.add(local);
            }
            __cap(out);
            """).get(0), list(0L, 1L, 2L), "loop block let is fresh per iteration");

        // A single-statement if body with let gets its own scope and does not leak.
        captureAll("""
            if (true) let temp = 1;
            """);
        expectRuntimeError("if (true) let temp = 1;\ntemp;", "Undefined variable 'temp'", "test.mcs:2:1");
    }

    private static void testTryCatchFinally() {
        eq(captureAll("""
            let out = [];
            try {
                out.add("try");
                throw "boom";
                out.add("unreachable");
            } catch (e) {
                out.add("caught:" + e);
            } finally {
                out.add("finally");
            }
            __cap(out);
            """).get(0), list("try", "caught:boom", "finally"), "try/catch/finally ordering");

        // Runtime errors are catchable; the catch variable is the error message string.
        eq(captureAll("""
            let out = [];
            try { let x = 1 / 0; } catch (e) { out.add(e); }
            try { fail("failure"); } catch (e) { out.add(e); }
            try { assert(false); } catch (e) { out.add(e); }
            try { assert(false, "custom"); } catch (e) { out.add(e); }
            __cap(out);
            """).get(0), list("Division by zero", "failure", "Assertion failed", "custom"), "catch binds runtime error messages");

        // try/finally without catch still runs finally and propagates the error.
        StateHost state = new StateHost();
        ScriptRuntimeError e = expectRuntimeError("""
            try {
                fail("kept");
            } finally {
                state.finallyRan = true;
            }
            """, globals("state", state), "kept");
        eq(e.value, "kept", "try/finally error value");
        eq(state.values.get("finallyRan"), true, "finally runs without catch");

        // finally runs on return, and return in finally overrides the pending return.
        eq(captureAll("""
            let out = [];
            function f() {
                try {
                    out.add("try");
                    return 1;
                } finally {
                    out.add("fin");
                }
            }
            __cap(f());
            __cap(out);
            function g() {
                try { return 1; } finally { return 2; }
            }
            __cap(g());
            """), list(1L, list("try", "fin"), 2L), "finally on return and return override");

        // return inside catch still runs finally.
        eq(captureAll("""
            let out = [];
            function f() {
                try { fail("x"); }
                catch (e) { return "fromCatch"; }
                finally { out.add("fin"); }
            }
            __cap(f());
            __cap(out);
            """), list("fromCatch", list("fin")), "return in catch with finally");

        // Error thrown in catch propagates; error thrown in finally overrides pending error.
        eq(captureAll("""
            try {
                try { fail("a"); } catch (e) { fail("b"); }
            } catch (e) {
                __cap("caught:" + e);
            }
            """).get(0), "caught:b", "error thrown in catch");
        eq(captureAll("""
            try {
                try { fail("a"); } finally { fail("b"); }
            } catch (e) {
                __cap("caught:" + e);
            }
            """).get(0), "caught:b", "error thrown in finally overrides the pending error");

        // Nested try/catch/finally ordering.
        eq(captureAll("""
            let out = [];
            try {
                try {
                    out.add("t1");
                    throw "x";
                } finally {
                    out.add("f1");
                }
            } catch (e) {
                out.add("c2:" + e);
            } finally {
                out.add("f2");
            }
            __cap(out);
            """).get(0), list("t1", "f1", "c2:x", "f2"), "nested try/finally ordering");

        // finally runs for break and continue.
        eq(captureAll("""
            let out = [];
            for (let i = 0; i < 3; i++) {
                try {
                    if (i == 1) continue;
                    if (i == 2) break;
                    out.add("body" + i);
                } finally {
                    out.add("fin" + i);
                }
            }
            __cap(out);
            """).get(0), list("body0", "fin0", "fin1", "fin2"), "finally runs on break/continue");

        // try/finally on normal completion; empty blocks; catch can shadow outer variables.
        eq(captureAll("""
            let out = [];
            try { out.add("a"); } finally { out.add("b"); }
            try { } catch (e) { out.add("never"); }
            let e = "outer";
            try { throw "inner"; } catch (e) { out.add(e); }
            __cap(e);
            __cap(out);
            """), list("outer", list("a", "b", "inner")), "finally normal completion and catch scope");

        // Catch binding preserves non-string thrown values.
        eq(captureAll("""
            let out = [];
            try { throw 42; } catch (e) { out.add(e); }
            try { throw [1, 2]; } catch (e) { out.add(e); }
            try { throw {a: 1}; } catch (e) { out.add(e); }
            try { throw null; } catch (e) { out.add(e); }
            __cap(out);
            """).get(0), list(42L, list(1L, 2L), map("a", 1L), null), "catch binds thrown values");

        // A thrown map/list is catchable and its value is the original reference.
        eq(captureAll("""
            let m = {a: 1};
            try { throw m; } catch (e) { __cap(e == m); }
            """).get(0), true, "caught value keeps identity");

        // try/catch in a function; error location inside the function.
        expectRuntimeError("""
            function f() {
                try { fail("inner"); } finally { let x = 1; }
            }
            f();
            """, "inner", "test.mcs:2:11", "at f() test.mcs:2:11", "at <top-level> test.mcs:4:1");
    }

    private static void testFailAssert() {
        ScriptRuntimeError fail = expectRuntimeError("fail(\"boom\");", "boom", "test.mcs:1:1", "at <top-level> test.mcs:1:1");
        eq(fail.value, "boom", "fail error value");
        eq(fail.rawMessage(), "boom", "fail raw message");
        eq(fail.formattedMessage(), "boom\n  at <top-level> test.mcs:1:1", "fail formatted message");
        check(fail.getMessage().equals(fail.formattedMessage()), "getMessage() returns formatted message");
        eq(expectRuntimeError("fail(123);", "123").value, "123", "fail non-string message uses display string");
        eq(expectRuntimeError("fail([1, 2]);", "[1, 2]").value, "[1, 2]", "fail list message");

        ScriptRuntimeError assertion = expectRuntimeError("assert(false);", "Assertion failed", "test.mcs:1:1");
        eq(assertion.value, "Assertion failed", "default assertion message");
        eq(expectRuntimeError("assert(false, \"custom message\");", "custom message").value, "custom message", "custom assertion message");
        eq(expectRuntimeError("assert(0, 42);", "42").value, "42", "assert non-string message");
        eq(expectRuntimeError("assert(null, \"null cond\");", "null cond").value, "null cond", "assert null condition");
        eq(expectRuntimeError("assert(\"\", \"empty\");", "empty").value, "empty", "assert empty string condition");
        eq(expectRuntimeError("assert([], \"empty list\");", "empty list").value, "empty list", "assert empty list condition");
        eq(expectRuntimeError("assert({}, \"empty map\");", "empty map").value, "empty map", "assert empty map condition");

        eq(captureAll("""
            let out = [];
            assert(true);
            assert(1);
            assert("x");
            assert([1]);
            assert({a: 1});
            __cap(out.length);
            """).get(0), 0L, "assert passes for truthy values");

        // Arguments are evaluated before failure; a caught fail continues execution.
        eq(captureAll("""
            let out = [];
            function note(v) { out.add(v); return v; }
            try { fail(note("arg")); } catch (e) { out.add("caught"); }
            out.add("after");
            __cap(out);
            """).get(0), list("arg", "caught", "after"), "fail evaluates its argument before throwing");

        expectRuntimeError("fail();", "fail() expects 1 argument, got 0");
        expectRuntimeError("assert();", "assert() expects 1 to 2 arguments, got 0");
        expectRuntimeError("assert(true, \"a\", \"b\");", "assert() expects 1 to 2 arguments, got 3");
    }

    // ==================================================================
    // Built-in methods and functions
    // ==================================================================

    private static void testStringMethods() {
        eq(evalExpr("\"Hello\".length"), 5L, "string .length property");
        eq(evalExpr("\"Hello\".length()"), 5L, "string .length() method");
        eq(evalExpr("\"中文\".length"), 2L, "string length in UTF-16 units");
        eq(evalExpr("\"abc\".contains(\"b\")"), true, "contains");
        eq(evalExpr("\"abc\".contains(\"z\")"), false, "contains missing");
        eq(evalExpr("\"abc\".startsWith(\"ab\")"), true, "startsWith");
        eq(evalExpr("\"abc\".startsWith(\"bc\")"), false, "startsWith false");
        eq(evalExpr("\"abc\".endsWith(\"bc\")"), true, "endsWith");
        eq(evalExpr("\"abc\".endsWith(\"ab\")"), false, "endsWith false");
        eq(evalExpr("\"abcabc\".indexOf(\"bc\")"), 1L, "indexOf");
        eq(evalExpr("\"abc\".indexOf(\"z\")"), -1L, "indexOf missing");
        eq(evalExpr("\"abc\".indexOf(\"\")"), 0L, "indexOf empty");
        eq(evalExpr("\"abcdef\".substring(1, 4)"), "bcd", "substring(start, end)");
        eq(evalExpr("\"abcdef\".substring(2)"), "cdef", "substring(start)");
        eq(evalExpr("\"abcdef\".substring(6)"), "", "substring at length");
        eq(evalExpr("\"abcdef\".substring(-3)"), "def", "substring negative start");
        eq(evalExpr("\"abcdef\".substring(1, -1)"), "bcde", "substring negative end");
        eq(evalExpr("\"abcdef\".slice(1, 4)"), "bcd", "slice(start, end)");
        eq(evalExpr("\"abcdef\".slice(-3)"), "def", "slice negative");
        eq(evalExpr("\"abcdef\".slice(1, -1)"), "bcde", "slice negative end");
        eq(evalExpr("\"abcdef\".slice(10)"), "", "slice clamps past end");
        eq(evalExpr("\"abcdef\".slice(-10, 2)"), "ab", "slice clamps negative");
        eq(evalExpr("\"abcdef\".slice(2, 100)"), "cdef", "slice clamps end");
        eq(evalExpr("\"abcdef\".slice(3, 1)"), "", "slice start > end");
        eq(evalExpr("\"a,b,c\".split(\",\")"), list("a", "b", "c"), "split");
        eq(evalExpr("\"a,b,,c\".split(\",\")"), list("a", "b", "", "c"), "split keeps empty segments");
        eq(evalExpr("\"abc\".split(\"\")"), list("a", "b", "c"), "split empty separator");
        eq(evalExpr("\"\".split(\",\")"), list(""), "split empty string");
        eq(evalExpr("\"\".split(\"\")"), list(), "split empty string with empty separator");
        eq(evalExpr("\"  hi \\t\".trim()"), "hi", "trim");
        eq(evalExpr("\"AbC\".toLowerCase()"), "abc", "toLowerCase");
        eq(evalExpr("\"AbC\".toUpperCase()"), "ABC", "toUpperCase");
        eq(evalExpr("\"a-b-a\".replace(\"a\", \"x\")"), "x-b-x", "replace all");
        eq(evalExpr("\"a.b\".replace(\".\", \"-\")"), "a-b", "replace is literal, not regex");
        eq(evalExpr("\"\".isEmpty()"), true, "isEmpty true");
        eq(evalExpr("\" \".isEmpty()"), false, "isEmpty false");
        eq(evalExpr("\"aba\".split(\"b\")"), list("a", "a"), "split on char");

        // Errors.
        expectExprError("\"abc\".substring(4)", "substring() indices out of bounds", "start=4");
        expectExprError("\"abc\".substring(0, 4)", "substring() indices out of bounds");
        expectExprError("\"abc\".substring(2, 1)", "substring() indices out of bounds");
        expectExprError("\"abc\".substring(-10)", "substring() indices out of bounds");
        expectExprError("\"abc\".substring(\"a\")", "String.substring() expects an integer, got string");
        expectExprError("\"abc\".slice(\"a\")", "slice() indices must be integers, got string");
        expectExprError("\"abc\".contains(1)", "String.contains() expects a string, got int");
        expectExprError("\"abc\".startsWith(1)", "expects a string");
        expectExprError("\"abc\".endsWith(1)", "expects a string");
        expectExprError("\"abc\".indexOf(1)", "expects a string");
        expectExprError("\"abc\".split(1)", "expects a string");
        expectExprError("\"abc\".replace(1, \"x\")", "expects a string");
        expectExprError("\"abc\".replace(\"a\", 1)", "expects a string");
        expectExprError("\"abc\".trim(1)", "string.trim() expects no arguments, got 1");
        expectExprError("\"abc\".substring()", "string.substring() expects 1 to 2 arguments, got 0");
        expectExprError("\"abc\".substring(1, 2, 3)", "string.substring() expects 1 to 2 arguments, got 3");
        expectExprError("\"abc\".length(1)", "string.length() expects no arguments, got 1");
        expectExprError("\"abc\".unknown", "Unknown member 'unknown' on string", "available:");
        expectExprError("\"abc\".unknown()", "Unknown string method 'unknown'");
        expectExprError("\"abc\".get(0)", "Unknown string method 'get'");
        expectExprError("\"abc\".length = 5", "Cannot assign to member 'length' of string");
        expectRuntimeError("let s = \"abc\"; s[0] = \"x\";", "strings are immutable", "test.mcs:1:21");
    }

    private static void testListMethods() {
        eq(evalExpr("[1, 2, 3].length"), 3L, "list .length property");
        eq(evalExpr("[1, 2, 3].length()"), 3L, "list .length() method");
        eq(evalExpr("[1, 2, 3].size()"), 3L, "list .size()");
        eq(evalExpr("[1, 2, 3].size"), 3L, "list .size property");
        eq(evalExpr("[].isEmpty()"), true, "empty list isEmpty");
        eq(evalExpr("[1].isEmpty()"), false, "non-empty list isEmpty");
        eq(evalExpr("[10, 20, 30].get(0)"), 10L, "list get");
        eq(evalExpr("[10, 20, 30].get(-1)"), 30L, "list get negative");
        eq(evalExpr("[10, 20, 30].get(-3)"), 10L, "list get most-negative valid");
        eq(captureAll("let l = [1, 2, 3]; l.set(0, 10); l.set(-1, 30); __cap(l);").get(0), list(10L, 2L, 30L), "list set");

        eq(captureAll("""
            let l = [];
            l.add(1);
            __cap(l.slice(0));
            l.addAll([2, 3]);
            __cap(l.slice(0));
            l.insert(0, 0);
            __cap(l.slice(0));
            l.insert(-1, 99);
            __cap(l.slice(0));
            __cap(l.removeAt(0));
            __cap(l.removeAt(-1));
            __cap(l.slice(0));
            __cap(l.remove(2));
            __cap(l.remove(12345));
            __cap(l.slice(0));
            __cap(l.contains(3));
            __cap(l.contains(99));
            __cap(l.indexOf(3));
            __cap(l.indexOf(99));
            l.clear();
            __cap(l.slice(0));
            __cap(l.isEmpty());
            """), list(
            list(1L),
            list(1L, 2L, 3L),
            list(0L, 1L, 2L, 3L),
            list(0L, 1L, 2L, 99L, 3L),
            0L,
            3L,
            list(1L, 2L, 99L),
            true,
            false,
            list(1L, 99L),
            false,
            true,
            -1L,
            1L,
            list(),
            true
        ), "list mutators");

        // remove/contains/indexOf use equality semantics (1 == 1.0).
        eq(captureAll("""
            let l = [1, "a", 2.0];
            __cap(l.contains(1.0));
            __cap(l.indexOf(2));
            __cap(l.remove(2.0));
            __cap(l);
            """), list(true, 2L, true, list(1L, "a")), "list equality semantics");

        // slice returns a new list; negatives and clamping supported.
        eq(captureAll("""
            let l = [1, 2, 3, 4];
            let s1 = l.slice(1, 3);
            let s2 = l.slice(-2);
            let s3 = l.slice(-10, 2);
            let s4 = l.slice(3, 1);
            let s5 = l.slice(1, 100);
            s1.add(99);
            __cap([s1, s2, s3, s4, s5, l]);
            """).get(0), list(
            list(2L, 3L, 99L), list(3L, 4L), list(1L, 2L), list(), list(2L, 3L, 4L), list(1L, 2L, 3L, 4L)
        ), "list slice");

        // join and sort.
        eq(evalExpr("[1, \"a\", true].join(\"-\")"), "1-a-true", "list join");
        eq(evalExpr("[].join(\",\")"), "", "empty list join");
        eq(captureAll("""
            let l = [3, 1, 2];
            let r = l.sort();
            __cap(l);
            __cap(r == l);
            let m = [2, 1.5, 3];
            m.sort();
            __cap(m);
            let s = ["b", "a", "c"];
            s.sort();
            __cap(s);
            let e = [];
            e.sort();
            __cap(e);
            let rev = [1, 2, 3];
            let rr = rev.reverse();
            __cap(rev);
            __cap(rr == rev);
            """), list(
            list(1L, 2L, 3L), true, list(1.5, 2L, 3L), list("a", "b", "c"), list(), list(3L, 2L, 1L), true
        ), "list sort and reverse");

        eq(evalExpr("[10, 2, 1].sort()"), list(1L, 2L, 10L), "sort is numeric not lexicographic");
        expectExprError("[1, \"a\"].sort()", "Cannot sort list", "found int, string");
        expectExprError("[true].sort()", "Cannot sort list", "found bool");
        expectExprError("[null].sort()", "Cannot sort list", "found null");
        expectExprError("[{a: 1}].sort()", "Cannot sort list", "found map");
        expectExprError("[1, [2]].sort()", "Cannot sort list", "found int, list");

        // Errors and edge cases.
        expectExprError("[].get(0)", "List index 0 out of bounds for length 0");
        expectExprError("[1].get(5)", "List index 5 out of bounds for length 1");
        expectExprError("[1].get(-2)", "List index -2 out of bounds for length 1");
        expectExprError("[1].get(1.0)", "List index must be an integer, got double");
        expectExprError("[1].get(\"0\")", "List index must be an integer, got string");
        expectExprError("[1].set(5, 0)", "List index 5 out of bounds for length 1");
        expectExprError("[1].removeAt(5)", "List index 5 out of bounds for length 1");
        expectExprError("[1, 2].insert(5, 0)", "List insert index 5 out of bounds for length 2");
        expectExprError("[1].insert(-5, 0)", "List insert index -5 out of bounds for length 1");
        expectExprError("[1].addAll(\"x\")", "List.addAll() expects a list, got string");
        expectExprError("[1].join(5)", "List.join() expects a string, got int");
        expectExprError("[1].add()", "list.add() expects 1 argument, got 0");
        expectExprError("[1].add(1, 2)", "list.add() expects 1 argument, got 2");
        expectExprError("[1].unknown", "Unknown member 'unknown' on list", "available:");
        expectExprError("[1].length = 3", "Cannot assign to member 'length' of list");
        eq(captureAll("let l = [1]; l.insert(1, 2); l.insert(-2, 0); __cap(l);").get(0), list(0L, 1L, 2L), "insert at end and negative index");
    }

    private static void testMapMethods() {
        eq(evalExpr("{a: 1, b: 2}.size"), 2L, "map .size property");
        eq(evalExpr("{a: 1, b: 2}.size()"), 2L, "map .size() method");
        eq(evalExpr("{}.isEmpty()"), true, "empty map isEmpty");
        eq(evalExpr("{a: 1}.isEmpty()"), false, "non-empty map isEmpty");
        eq(evalExpr("{a: 1, b: 2}.get(\"a\")"), 1L, "map get");
        eq(evalExpr("{a: 1}.get(\"missing\")"), null, "map get missing");
        eq(evalExpr("{a: 1}.get(\"missing\", 42)"), 42L, "map get default");
        eq(evalExpr("{a: 1}.get(\"a\", 42)"), 1L, "map get present ignores default");
        eq(evalExpr("{a: null}.get(\"a\", 42)"), null, "map get present-null ignores default");

        eq(captureAll("""
            let m = {a: 1, b: 2};
            __cap(m.keys());
            __cap(m.values());
            __cap(m.entries());
            __cap(m.has("a"));
            __cap(m.containsKey("b"));
            __cap(m.has("z"));
            __cap(m.remove("b"));
            __cap(m.remove("z"));
            __cap(str(m));
            __cap(m.keys());
            m.set("c", 3);
            __cap(m.get("c"));
            __cap(m.size);
            m.clear();
            __cap(str(m));
            __cap(m.isEmpty());
            """), list(
            list("a", "b"),
            list(1L, 2L),
            list(list("a", 1L), list("b", 2L)),
            true,
            true,
            false,
            2L,
            null,
            "{a: 1}",
            list("a"),
            3L,
            2L,
            "{}",
            true
        ), "map methods");

        // Member/index read, write and missing-key semantics.
        eq(captureAll("""
            let m = {a: 1};
            __cap(m.a);
            __cap(m.zzz);
            __cap(m["a"]);
            __cap(m["zzz"]);
            m.b = 2;
            __cap(m.b);
            m["c"] = 3;
            __cap(m["c"]);
            __cap(m.keys());
            __cap(m.size);
            """), list(1L, null, 1L, null, 2L, 3L, list("a", "b", "c"), 3L), "map member/index access");

        // Map methods obtained as bound functions can be stored and invoked later.
        eq(captureAll("""
            let m = {a: 1};
            let get = m.get;
            let set = m.set;
            set("b", 2);
            __cap(get("a"));
            __cap(get("b"));
            __cap(typeof(get));
            """), list(1L, 2L, "function"), "bound map methods");

        // keys()/values()/entries() return fresh mutable lists; values() reflects current values.
        eq(captureAll("""
            let m = {a: 1, b: 2};
            let ks = m.keys();
            let vs = m.values();
            ks.add("z");
            vs.add(99);
            __cap(m.size);
            __cap(m.keys());
            """), list(2L, list("a", "b")), "keys/values are copies");

        // for-in iterates keys; map member/key writes can happen during iteration.
        eq(captureAll("""
            let m = {b: 2, a: 1};
            let out = [];
            for (let k in m) out.add(k + "=" + m[k]);
            __cap(out);
            """).get(0), list("b=2", "a=1"), "for-in map with lookups");

        // Errors.
        expectExprError("{}.get(1)", "Map.get() key must be a string, got int");
        expectExprError("{}.set(1, 2)", "Map.set() key must be a string, got int");
        expectExprError("{}.has(1)", "Map.has() key must be a string, got int");
        expectExprError("{}.containsKey(1)", "Map.containsKey() key must be a string, got int");
        expectExprError("{}.remove(1)", "Map.remove() key must be a string, got int");
        expectExprError("{}.get()", "map.get() expects 1 to 2 arguments, got 0");
        expectExprError("{}.set(\"a\")", "map.set() expects 2 arguments, got 1");
        expectExprError("{}.keys(1)", "map.keys() expects no arguments, got 1");
        expectRuntimeError("let m = {}; let x = m[1];", "Map key must be a string, got int", "test.mcs:1:21");
        expectRuntimeError("let m = {}; m[1] = 2;", "Map key must be a string, got int", "test.mcs:1:18");
        // Method names take precedence over map keys on member access; bracket access reads keys.
        eq(captureAll("""
            let m = {get: 123, size: 456};
            __cap(m["get"]);
            __cap(m.size);
            __cap(m.get("size"));
            """), list(123L, 2L, 456L), "map method/builtin property precedence over keys");
        eq(captureAll("let m = {a: 1}; m.size = 9; __cap(m[\"size\"]); __cap(m.size);"), list(9L, 2L), "member write to builtin-named map key");
    }

    private static void testIndexing() {
        eq(evalExpr("[10, 20, 30][0]"), 10L, "list index 0");
        eq(evalExpr("[10, 20, 30][2]"), 30L, "list index positive");
        eq(evalExpr("[10, 20, 30][-1]"), 30L, "list index -1");
        eq(evalExpr("[10, 20, 30][-3]"), 10L, "list index -len");
        eq(evalExpr("\"abc\"[0]"), "a", "string index 0");
        eq(evalExpr("\"abc\"[2]"), "c", "string index positive");
        eq(evalExpr("\"abc\"[-1]"), "c", "string index -1");
        eq(evalExpr("\"中文\"[1]"), "文", "string index with Chinese");
        eq(captureAll("""
            let l = [1, 2, 3];
            l[0] = 10;
            l[-1] = 30;
            l[1] += 5;
            __cap(l);
            """).get(0), list(10L, 7L, 30L), "list index assignment and compound assignment");

        eq(captureAll("""
            let m = {a: 1};
            __cap(m["a"]);
            __cap(m["missing"]);
            m["b"] = 2;
            m["a"] += 10;
            __cap(m);
            """), list(1L, null, map("a", 11L, "b", 2L)), "map index access");

        expectExprError("[1, 2][2]", "List index 2 out of bounds for length 2");
        expectExprError("[1, 2][-3]", "List index -3 out of bounds for length 2");
        expectRuntimeError("let l = [1, 2]; l[2] = 3;", "List index 2 out of bounds for length 2", "test.mcs:1:22");
        expectRuntimeError("let l = []; l[0] = 1;", "List index 0 out of bounds for length 0");
        expectExprError("[1, 2][1.0]", "List index must be an integer, got double");
        expectExprError("[1, 2][\"0\"]", "List index must be an integer, got string");
        expectExprError("\"abc\"[3]", "String index 3 out of bounds for length 3");
        expectExprError("\"abc\"[-4]", "String index -4 out of bounds for length 3");
        expectExprError("\"abc\"[1.0]", "String index must be an integer, got double");
        expectRuntimeError("let x = 5; x[0];", "Cannot index value of type int");
        expectRuntimeError("let x = null; x[0];", "Cannot index null");
        expectRuntimeError("let x = true; x[0] = 1;", "Cannot assign to an index of bool");
        expectRuntimeError("let x = null; x[0] = 1;", "Cannot assign to an index of null");
        // Indexing a string returns a one-character string.
        eq(evalExpr("typeof(\"abc\"[0])"), "string", "string index type");
        // List index errors are reported at the index expression.
        expectRuntimeError("let l = [1, 2];\nlet x = l[5];", "List index 5 out of bounds for length 2", "test.mcs:2:9");
    }

    private static void testBuiltinConversions() {
        eq(evalExpr("int(\"12\")"), 12L, "int(string)");
        eq(evalExpr("int(\" -7 \")"), -7L, "int(string) trims whitespace");
        eq(evalExpr("int(\"+5\")"), 5L, "int(string) leading plus");
        eq(evalExpr("int(1.9)"), 1L, "int(double) truncates toward zero");
        eq(evalExpr("int(-1.9)"), -1L, "int(negative double) truncates toward zero");
        eq(evalExpr("int(12)"), 12L, "int(int)");
        eq(evalExpr("int(true)"), 1L, "int(bool)");
        eq(evalExpr("int(false)"), 0L, "int(false)");
        eq(evalExpr("double(\"1.5\")"), 1.5, "double(string)");
        eq(evalExpr("double(\" -2.5 \")"), -2.5, "double(string) trims whitespace");
        eq(evalExpr("double(2)"), 2.0, "double(int)");
        eq(evalExpr("double(2.5)"), 2.5, "double(double)");
        eq(evalExpr("double(true)"), 1.0, "double(bool)");
        eq(evalExpr("double(false)"), 0.0, "double(false)");
        eq(evalExpr("bool(0)"), false, "bool(0)");
        eq(evalExpr("bool(1)"), true, "bool(1)");
        eq(evalExpr("bool(\"\")"), false, "bool(empty string)");
        eq(evalExpr("bool(\"false\")"), true, "bool(non-empty string)");
        eq(evalExpr("bool(null)"), false, "bool(null)");
        eq(evalExpr("bool([])"), false, "bool(empty list)");
        eq(evalExpr("bool({})"), false, "bool(empty map)");
        eq(evalExpr("bool([0])"), true, "bool(non-empty list)");
        eq(evalExpr("bool(0.0)"), false, "bool(0.0)");
        eq(evalExpr("bool(0.1)"), true, "bool(0.1)");
        eq(evalExpr("int(9007199254740993)"), 9007199254740993L, "int(int) exact");

        expectExprError("int(\"abc\")", "Cannot convert string \"abc\" to int");
        expectExprError("int(\"1.5\")", "Cannot convert string \"1.5\" to int");
        expectExprError("int(\"\")", "Cannot convert string \"\" to int");
        expectExprError("double(\"abc\")", "Cannot convert string \"abc\" to double");
        expectExprError("double(\"\")", "Cannot convert string \"\" to double");
        expectExprError("int(null)", "Cannot convert null to int");
        expectExprError("double(null)", "Cannot convert null to double");
        expectExprError("int([1])", "Cannot convert list to int");
        expectExprError("double({})", "Cannot convert map to double");
        expectExprError("int(sqrt(-1))", "Cannot convert NaN to int");
        expectExprError("int(pow(10, 30))", "out of 64-bit integer range");
        expectExprError("int()", "int() expects 1 argument, got 0");
        expectExprError("double(1, 2)", "double() expects 1 argument, got 2");
        expectExprError("bool()", "bool() expects 1 argument, got 0");
    }

    private static void testBuiltinMath() {
        eq(evalExpr("abs(-5)"), 5L, "abs(int)");
        eq(evalExpr("abs(5)"), 5L, "abs(positive int)");
        eq(evalExpr("abs(-2.5)"), 2.5, "abs(double)");
        check(evalExpr("abs(-5)") instanceof Long, "abs(int) keeps int type");
        check(evalExpr("abs(-2.5)") instanceof Double, "abs(double) keeps double type");
        eq(evalExpr("floor(2.7)"), 2L, "floor positive");
        eq(evalExpr("floor(-2.1)"), -3L, "floor negative");
        eq(evalExpr("floor(5)"), 5L, "floor int");
        eq(evalExpr("ceil(2.1)"), 3L, "ceil positive");
        eq(evalExpr("ceil(-2.9)"), -2L, "ceil negative");
        eq(evalExpr("ceil(5)"), 5L, "ceil int");
        eq(evalExpr("round(2.4)"), 2L, "round down");
        eq(evalExpr("round(2.5)"), 3L, "round half up");
        eq(evalExpr("round(-2.5)"), -2L, "round negative half toward +infinity");
        eq(evalExpr("round(5)"), 5L, "round int");
        check(evalExpr("floor(2.7)") instanceof Long, "floor returns int");
        check(evalExpr("ceil(2.1)") instanceof Long, "ceil returns int");
        check(evalExpr("round(2.5)") instanceof Long, "round returns int");
        checkDouble(evalExpr("sqrt(9)"), 3.0, "sqrt perfect square");
        checkDouble(evalExpr("sqrt(2)"), Math.sqrt(2.0), "sqrt irrational");
        checkDouble(evalExpr("sqrt(9)"), 3.0, "sqrt returns double");
        check(evalExpr("sqrt(9)") instanceof Double, "sqrt type is double");
        checkDouble(evalExpr("pow(2, 10)"), 1024.0, "pow ints");
        checkDouble(evalExpr("pow(2, 0.5)"), Math.sqrt(2.0), "pow fractional");
        checkDouble(evalExpr("pow(2, -1)"), 0.5, "pow negative exponent");
        check(evalExpr("pow(2, 3)") instanceof Double, "pow returns double");
        check(Double.isNaN((Double) evalExpr("sqrt(-1)")), "sqrt(-1) is NaN");

        eq(evalExpr("min(3, 1, 2)"), 1L, "min ints");
        eq(evalExpr("max(3, 1, 2)"), 3L, "max ints");
        eq(evalExpr("min(3, 2.5)"), 2.5, "min mixed");
        eq(evalExpr("max(3, 2.5)"), 3L, "max mixed");
        eq(evalExpr("min(2, 2.0)"), 2L, "min tie keeps the first argument's type");
        eq(evalExpr("min(\"b\", \"a\", \"c\")"), "a", "min strings");
        eq(evalExpr("max(\"b\", \"a\", \"c\")"), "c", "max strings");
        eq(evalExpr("min(\"10\", \"2\")"), "10", "string min is lexicographic");
        eq(evalExpr("max(1.5, 2)"), 2L, "max returns the selected argument");
        check(Double.isNaN((Double) evalExpr("min(1, sqrt(-1))")), "min with NaN is NaN");

        eq(evalExpr("clamp(5, 0, 10)"), 5L, "clamp in range");
        eq(evalExpr("clamp(-1, 0, 10)"), 0L, "clamp below");
        eq(evalExpr("clamp(15, 0, 10)"), 10L, "clamp above");
        eq(evalExpr("clamp(5, 0.0, 10.0)"), 5L, "clamp preserves in-range value");
        eq(evalExpr("clamp(0.5, 0, 1)"), 0.5, "clamp fractional");
        eq(evalExpr("clamp(5, 5, 5)"), 5L, "clamp degenerate range");

        expectExprError("abs(\"x\")", "abs() expects a number, got string");
        expectExprError("floor(\"x\")", "floor() expects a number, got string");
        expectExprError("ceil(null)", "ceil() expects a number, got null");
        expectExprError("round([1])", "round() expects a number, got list");
        expectExprError("sqrt(true)", "sqrt() expects a number, got bool");
        expectExprError("pow(\"x\", 2)", "pow() expects a number, got string");
        expectExprError("pow(2, \"x\")", "pow() expects a number, got string");
        expectExprError("min(1)", "min() expects at least 2 arguments, got 1");
        expectExprError("max(1, \"a\")", "max() arguments must be all numbers or all strings");
        expectExprError("min(true, false)", "min() arguments must be all numbers or all strings");
        expectExprError("clamp(5, 10, 0)", "clamp() requires lo <= hi", "10 > 0");
        expectExprError("clamp(\"a\", 0, 1)", "clamp() expects numbers");
        expectExprError("pow(2)", "pow() expects 2 arguments, got 1");
        expectExprError("floor()", "floor() expects 1 argument, got 0");
        expectExprError("abs(1, 2)", "abs() expects 1 argument, got 2");
    }

    private static void testBuiltinRangeRandom() {
        eq(evalExpr("range(3)"), list(0L, 1L, 2L), "range(n)");
        eq(evalExpr("range(0)"), list(), "range(0)");
        eq(evalExpr("range(-3)"), list(), "range(negative)");
        eq(evalExpr("range(1, 4)"), list(1L, 2L, 3L), "range(a, b)");
        eq(evalExpr("range(4, 1)"), list(), "range(a, b) with a > b");
        eq(evalExpr("range(1, 1)"), list(), "range(a, a)");
        eq(evalExpr("range(1, 7, 2)"), list(1L, 3L, 5L), "range(a, b, step)");
        eq(evalExpr("range(5, 0, -2)"), list(5L, 3L, 1L), "range negative step");
        eq(evalExpr("range(-2, 2)"), list(-2L, -1L, 0L, 1L), "range negative start");
        check(evalExpr("range(1, 2)") instanceof ArrayList, "range returns a mutable list");
        eq(evalExpr("range(1, 4, -1)"), list(), "range with wrong-direction step");
        expectExprError("range(1, 4, 0)", "range() step must not be 0");
        expectExprError("range(1.5)", "range() expects an integer, got double");
        expectExprError("range(\"3\")", "range() expects an integer, got string");
        expectExprError("range()", "range() expects 1 to 3 arguments, got 0");
        expectExprError("range(1, 2, 3, 4)", "range() expects 1 to 3 arguments, got 4");

        eq(evalExpr("random() >= 0.0 && random() < 1.0"), true, "random() in [0, 1)");
        check(evalExpr("random()") instanceof Double, "random() returns double");
        eq(captureAll("let ok = true; for (let i = 0; i < 200; i++) { let r = random(); if (r < 0.0 || r >= 1.0) ok = false; } __cap(ok);").get(0), true, "random bounds over 200 samples");
        expectExprError("random(1)", "random() expects no arguments, got 1");

        eq(captureAll("""
            let ok = true;
            let seen = {};
            for (let i = 0; i < 500; i++) {
                let r = randInt(3, 5);
                if (r < 3 || r > 5) ok = false;
                seen.set("" + r, true);
            }
            __cap(ok);
            __cap(keys(seen).sort());
            __cap(randInt(7, 7));
            """), list(true, list("3", "4", "5"), 7L), "randInt inclusive bounds");
        expectExprError("randInt(5, 3)", "randInt() requires lo <= hi", "5 > 3");
        expectExprError("randInt(1.0, 2)", "randInt() expects an integer, got double");
        expectExprError("randInt(1)", "randInt() expects 2 arguments, got 1");
    }

    private static void testBuiltinCollectionFunctions() {
        eq(evalExpr("len(\"abc\")"), 3L, "len(string)");
        eq(evalExpr("len(\"中文\")"), 2L, "len(Chinese string)");
        eq(evalExpr("len([1, 2])"), 2L, "len(list)");
        eq(evalExpr("len({a: 1, b: 2})"), 2L, "len(map)");
        eq(evalExpr("join([1, \"a\", true], \"-\")"), "1-a-true", "join()");
        eq(evalExpr("join([], \",\")"), "", "join empty");
        eq(evalExpr("split(\"a,b,c\", \",\")"), list("a", "b", "c"), "split()");
        eq(evalExpr("split(\"abc\", \"\")"), list("a", "b", "c"), "split() empty separator");
        eq(evalExpr("contains(\"hello\", \"ell\")"), true, "contains(string)");
        eq(evalExpr("contains(\"hello\", \"xyz\")"), false, "contains(string) false");
        eq(evalExpr("contains([1, 2, 3], 2)"), true, "contains(list)");
        eq(evalExpr("contains([1, 2, 3], 2.0)"), true, "contains(list) numeric equality");
        eq(evalExpr("contains([1, 2], 9)"), false, "contains(list) false");
        eq(evalExpr("contains({a: 1}, \"a\")"), true, "contains(map)");
        eq(evalExpr("contains({a: 1}, \"b\")"), false, "contains(map) false");
        eq(evalExpr("keys({b: 2, a: 1})"), list("b", "a"), "keys()");
        eq(evalExpr("values({b: 2, a: 1})"), list(2L, 1L), "values()");
        eq(evalExpr("typeof(keys({a: 1}))"), "list", "keys() returns a list");

        // Mutating keys()/values() results does not affect the map.
        eq(captureAll("""
            let m = {a: 1};
            keys(m).add("z");
            values(m).add(9);
            __cap(m);
            """).get(0), map("a", 1L), "keys/values copies");

        // maps returned in keys order are consistent with display / iteration.
        eq(captureAll("""
            let m = {z: 1, y: 2};
            __cap(str(m));
            __cap(values(m));
            """), list("{z: 1, y: 2}", list(1L, 2L)), "map order consistency");

        expectExprError("len(123)", "len() expects a string, list, or map, got int");
        expectExprError("len(null)", "len() expects a string, list, or map, got null");
        expectExprError("len()", "len() expects 1 argument, got 0");
        expectExprError("join(\"abc\", \",\")", "join() expects a list as first argument, got string");
        expectExprError("join([1])", "join() expects 2 arguments, got 1");
        expectExprError("split(1, \",\")", "split() expects a string, got int");
        expectExprError("split(\"a\", 1)", "split() expects a string, got int");
        expectExprError("contains(\"abc\", 1)", "contains() on a string expects a string value, got int");
        expectExprError("contains({a: 1}, 1)", "contains() on a map expects a string key, got int");
        expectExprError("contains(123, 1)", "contains() expects a string, list, or map as first argument, got int");
        expectExprError("contains([1])", "contains() expects 2 arguments, got 1");
        expectExprError("keys(\"abc\")", "keys() expects a map, got string");
        expectExprError("values([1])", "values() expects a map, got list");
        expectExprError("str()", "str() expects 1 argument, got 0");
        expectExprError("str(1, 2)", "str() expects 1 argument, got 2");
    }

    // ==================================================================
    // Host integration
    // ==================================================================

    private static void testHostGlobals() {
        ArrayList<Object> mutableList = new ArrayList<>(List.of(1L));
        LinkedHashMap<String, Object> mutableMap = new LinkedHashMap<>();
        mutableMap.put("a", 1L);
        List<Object> immutableList = List.of(1, 2L);
        Map<String, Object> immutableMap = Map.of("x", 1);

        Map<String, Object> g = globals(
            "PI", 3.14,
            "COUNT", 7,
            "NAME", "world",
            "FLAG", true,
            "NOTHING", null,
            "MUT_LIST", mutableList,
            "MUT_MAP", mutableMap,
            "IMM_LIST", immutableList,
            "IMM_MAP", immutableMap
        );

        List<Object> captured = captureAll("""
            __cap(PI);
            __cap(COUNT);
            __cap(NAME);
            __cap(FLAG);
            __cap(NOTHING);
            __cap(MUT_LIST);
            __cap(MUT_MAP);
            __cap(IMM_LIST);
            __cap(IMM_MAP);
            __cap(typeof(COUNT));
            __cap(typeof(PI));
            __cap(typeof(NAME));
            __cap(typeof(FLAG));
            __cap(typeof(NOTHING));
            """, g);
        eq(captured.get(0), 3.14, "double global");
        eq(captured.get(1), 7L, "Integer global normalized to Long");
        check(captured.get(1) instanceof Long, "Integer global becomes Long");
        eq(captured.get(2), "world", "string global");
        eq(captured.get(3), true, "boolean global");
        eq(captured.get(4), null, "null global");
        eq(captured.get(5), list(1L), "ArrayList global");
        eq(captured.get(6), map("a", 1L), "LinkedHashMap global");
        eq(captured.get(7), list(1L, 2L), "immutable List global copied and normalized");
        eq(captured.get(8), map("x", 1L), "immutable Map global copied and normalized");
        eq(captured.get(9), "int", "typeof int global");
        eq(captured.get(10), "double", "typeof double global");
        eq(captured.get(11), "string", "typeof string global");
        eq(captured.get(12), "bool", "typeof bool global");
        eq(captured.get(13), "null", "typeof null global");

        // Mutable globals keep their identity: script writes are visible to the host.
        run("""
            MUT_LIST.add(2);
            MUT_LIST[0] = 10;
            MUT_MAP.b = 2;
            MUT_MAP["a"] = 11;
            """, g);
        eq(mutableList, list(10L, 2L), "script mutations visible in host ArrayList global");
        eq(mutableMap, map("a", 11L, "b", 2L), "script mutations visible in host LinkedHashMap global");

        // Immutable globals are copied to mutable containers by the interpreter.
        eq(captureAll("""
            IMM_LIST.add(3);
            IMM_LIST[0] = 9;
            __cap(IMM_LIST);
            IMM_MAP.y = 2;
            IMM_MAP["x"] = 9;
            __cap(IMM_MAP);
            __cap(typeof(IMM_LIST));
            __cap(typeof(IMM_MAP));
            """, g), list(list(9L, 2L, 3L), map("x", 9L, "y", 2L), "list", "map"), "immutable globals become mutable copies");
        eq(immutableList, List.of(1, 2L), "original immutable list untouched");
        eq(immutableMap, Map.of("x", 1), "original immutable map untouched");

        // Local variables shadow host globals; top-level let is a local declaration.
        eq(captureAll("""
            let PI = 1;
            __cap(PI);
            """, globals("PI", 3.14)).get(0), 1L, "local variable shadows host global");
        eq(captureAll("""
            function f() { return COUNT + 1; }
            __cap(f());
            """, globals("COUNT", 41L)).get(0), 42L, "functions can read host globals");

        // Host native functions shadow language built-ins; user functions shadow host globals.
        eq(captureAll("""
            __cap(len("abc"));
            let f = len;
            __cap(f("xyz"));
            """, globals("len", (ScriptNativeFunction) (args, ctx) -> 99L)).get(0), 99L, "host global native overrides builtin");
        eq(captureAll("""
            function len(x) { return 7; }
            __cap(len("abc"));
            """, globals("len", (ScriptNativeFunction) (args, ctx) -> 99L)).get(0), 7L, "user function overrides host global");
        // A top-level variable shadows the builtin for reads and calls.
        expectRuntimeError("""
            let len = 5;
            len("abc");
            """, "Cannot call 'len': it is not a function", "got int");
        eq(captureAll("""
            let len = 5;
            __cap(len);
            """).get(0), 5L, "variable shadows builtin for reads");

        // Invalid host globals fail fast with a clear message.
        Map<Object, Object> badKeyMap = new LinkedHashMap<>();
        badKeyMap.put(1, "x");
        try {
            new Interpreter(parse(""), globals("badMap", badKeyMap), NO_CANCEL);
            throw new AssertionError("expected invalid host global error");
        } catch (ScriptRuntimeError e) {
            check(e.rawMessage().contains("Invalid host global 'badMap'"), "bad global message: " + e.rawMessage());
            check(e.rawMessage().contains("Host map keys must be strings"), "bad global key message: " + e.rawMessage());
        }
        try {
            new Interpreter(parse(""), globals("badValue", new Object()), NO_CANCEL);
            throw new AssertionError("expected unsupported host global error");
        } catch (ScriptRuntimeError e) {
            check(e.rawMessage().contains("Invalid host global 'badValue'"), "bad value message: " + e.rawMessage());
            check(e.rawMessage().contains("unsupported value"), "bad value type message: " + e.rawMessage());
        }
    }

    private static void testHostValue() {
        HostThing thing = new HostThing("box", 7);
        Map<String, Object> g = globals("thing", thing);

        List<Object> captured = captureAll("""
            __cap(thing.name);
            __cap(thing.value);
            __cap(thing.self == thing);
            __cap(thing.nested.name);
            __cap(thing.describe());
            thing.setValue(11);
            __cap(thing.value);
            __cap(thing.describe());
            thing.name = "renamed";
            __cap(thing.name);
            __cap(typeof(thing));
            __cap(str(thing));
            """, g);
        eq(captured.get(0), "box", "host member string");
        eq(captured.get(1), 7L, "host member long");
        eq(captured.get(2), true, "host self identity");
        eq(captured.get(3), "nested", "host member returning host value");
        eq(captured.get(4), "Thing(box,7)", "host method call");
        eq(captured.get(5), 11L, "host method mutating state");
        eq(captured.get(6), "Thing(box,11)", "host method sees mutation");
        eq(captured.get(7), "renamed", "host member assignment");
        eq(captured.get(8), "thing", "typeof uses scriptType()");
        eq(captured.get(9), "Thing(renamed)", "str uses scriptDisplay()");
        eq(thing.name, "renamed", "host object mutated");

        // Host methods and members used through expressions.
        eq(captureAll("""
            __cap(thing.describe() + "!");
            __cap(thing.name);
            __cap(thing.value + 1);
            """, globals("thing", new HostThing("box", 7))), list("Thing(box,7)!", "box", 8L), "host values in expressions");

        // Index access for host objects (e.g. container slots).
        HostThing slots = new HostThing("slots", 0);
        Map<String, Object> sg = globals("slots", slots);
        List<Object> slotResults = captureAll("""
            slots[0] = "a";
            slots[0] = slots[0] + "b";
            slots[1] = 42;
            __cap(slots[0]);
            __cap(slots[1]);
            __cap(slots.slots);
            __cap(typeof(slots));
            """, sg);
        eq(slotResults.get(0), "ab", "host getIndex/setIndex");
        eq(slotResults.get(1), 42L, "host setIndex number");
        eq(slotResults.get(2), list("ab", 42L), "host slots list");
        eq(slots.slots, list("ab", 42L), "host slots updated");
        // Host getIndex errors are wrapped with context.
        expectRuntimeError("let x = slots[9];", sg, "Host error while reading an index of thing", "IndexOutOfBoundsException");
        expectRuntimeError("let x = slots[\"x\"];", sg, "thing index must be an integer", "test.mcs:1:9");
        expectRuntimeError("slots[\"x\"] = 1;", sg, "thing index must be an integer", "test.mcs:1:12");

        // Missing members raise ScriptRuntimeError from the host value, with a script location.
        ScriptRuntimeError missing = expectRuntimeError("let x = thing.missing;", g,
            "has no member 'missing'", "test.mcs:1:9", "at <top-level> test.mcs:1:9");
        eq(missing.value, "Host 'thing' has no member 'missing' (available: name, value, slots, setValue, describe, self, nested)",
            "host error value");
        // Missing method.
        expectRuntimeError("thing.missing();", g, "has no member 'missing'", "test.mcs:1:1");
        // Non-callable member.
        expectRuntimeError("thing.value();", g, "Member 'value' of thing is not callable", "got int");
        // Read-only member.
        expectRuntimeError("thing.value = 9;", g, "Cannot set member 'value' on thing");
        // Member access on null / primitives.
        expectExprError("null.x", "Cannot read member 'x' of null");
        expectRuntimeError("let x = 5; x.y;", "Cannot read member 'y' of int", "test.mcs:1:12");
        expectRuntimeError("let x = true; x.y;", "Cannot read member 'y' of bool");
        expectRuntimeError("let x = null; x.y = 1;", "Cannot set member 'y' of null");
    }

    private static void testHostValueDefaults() {
        MinimalHost minimal = new MinimalHost();
        Map<String, Object> g = globals("minimal", minimal);
        eq(evalExpr("minimal.x", g), 5L, "minimal host member");
        eq(evalExpr("typeof(minimal)", g), "minimal", "minimal scriptType");
        eq(evalExpr("str(minimal)", g), "Minimal()", "minimal scriptDisplay");
        eq(evalExpr("minimal == minimal", g), true, "minimal equality identity");
        eq(evalExpr("minimal == 5", g), false, "host value vs int");

        expectRuntimeError("minimal.x = 1;", g, "Cannot set member 'x' on minimal value");
        expectRuntimeError("minimal[0];", g, "Cannot index minimal value", "indexing is not supported");
        expectRuntimeError("minimal[0] = 1;", g, "Cannot assign to an index of minimal value", "indexing is not supported");
        expectRuntimeError("minimal.missing;", g, "minimal has no member 'missing'");

        // A host value whose getMember returns a native function is callable as a method.
        ScriptHostValue methodHost = new ScriptHostValue() {
            @Override
            public Object getMember(String name, ScriptContext ctx) {
                if (name.equals("greet")) {
                    return (ScriptNativeFunction) (args, c) -> "hi " + args.get(0);
                }
                throw new ScriptRuntimeError("no member " + name);
            }

            @Override
            public String scriptType() {
                return "greeter";
            }
        };
        Map<String, Object> mg = globals("greeter", methodHost);
        eq(evalExpr("greeter.greet(\"bob\")", mg), "hi bob", "host method call");
        eq(captureAll("let f = greeter.greet; __cap(f(\"amy\"));", mg).get(0), "hi amy", "host method stored in a variable");
        eq(captureAll("__cap(typeof(greeter.greet));", mg).get(0), "function", "typeof host method is function");
        expectRuntimeError("greeter.greet();", mg, "Host function error", "IndexOutOfBoundsException");
    }

    private static void testHostFunctionArgs() {
        HostThing thing = new HostThing("arg", 3);
        List<Object> seen = new ArrayList<>();
        List<Object> mutated = new ArrayList<>();
        Map<String, Object> g = globals(
            "thing", thing,
            "inspect", (ScriptNativeFunction) (args, ctx) -> {
                seen.addAll(args);
                return null;
            },
            "appendOne", (ScriptNativeFunction) (args, ctx) -> {
                @SuppressWarnings("unchecked")
                List<Object> list = (List<Object>) args.get(0);
                list.add(1L);
                return null;
            },
            "mutateMap", (ScriptNativeFunction) (args, ctx) -> {
                @SuppressWarnings("unchecked")
                Map<String, Object> map = (Map<String, Object>) args.get(0);
                map.put("added", 5L);
                return null;
            },
            "swap", (ScriptNativeFunction) (args, ctx) -> {
                mutated.addAll(args);
                return args.get(1);
            }
        );

        run("""
            inspect(1, 2.5, true, "s", null, [1, 2], {a: 1}, thing);
            let l = [];
            appendOne(l);
            let m = {};
            mutateMap(m);
            """, g);

        eq(seen.size(), 8, "argument count");
        check(seen.get(0) instanceof Long && ((Long) seen.get(0)) == 1L, "int argument is Long");
        check(seen.get(1) instanceof Double && ((Double) seen.get(1)) == 2.5, "double argument is Double");
        check(seen.get(2) instanceof Boolean && ((Boolean) seen.get(2)), "bool argument is Boolean");
        check("s".equals(seen.get(3)), "string argument is String");
        check(seen.get(4) == null, "null argument");
        check(seen.get(5) instanceof ArrayList, "list argument is ArrayList");
        eq(seen.get(5), list(1L, 2L), "list argument contents");
        check(seen.get(6) instanceof LinkedHashMap, "map argument is LinkedHashMap");
        eq(seen.get(6), map("a", 1L), "map argument contents");
        check(seen.get(7) == thing, "host object passed through");

        // Mutations of list/map arguments by the host are visible to the script (reference semantics).
        eq(captureAll("""
            let l = [];
            appendOne(l);
            let m = {};
            mutateMap(m);
            __cap(l);
            __cap(m);
            """, g), list(list(1L), map("added", 5L)), "host mutations of list/map args are visible");

        // Host functions may return any script value, including their own arguments.
        eq(evalExpr("swap(1, \"two\")", g), "two", "host returns argument");
        eq(mutated, list(1L, "two"), "host received normalized arguments");
        // Native functions can be stored and passed back to host.
        Map<String, Object> ng = globals(
            "makeAdder", (ScriptNativeFunction) (args, ctx) -> {
                long base = (Long) args.get(0);
                return (ScriptNativeFunction) (inner, c) -> base + (Long) inner.get(0);
            },
            "callWith", (ScriptNativeFunction) (args, ctx) -> {
                ScriptNativeFunction fn = (ScriptNativeFunction) args.get(0);
                return fn.call(list(args.get(1)), ctx);
            }
        );
        eq(captureAll("""
            let add5 = makeAdder(5);
            __cap(add5(10));
            __cap(makeAdder(2)(3));
            __cap(callWith(add5, 1));
            __cap(typeof(add5));
            let f = add5;
            __cap(f(0));
            """, ng), list(15L, 5L, 6L, "function", 5L), "native function values");
    }

    private static void testHostReturns() {
        ArrayList<Object> returnedList = new ArrayList<>(List.of(1L));
        LinkedHashMap<String, Object> returnedMap = new LinkedHashMap<>();
        returnedMap.put("a", 1L);
        HostThing returnedThing = new HostThing("returned", 4);

        Map<String, Object> g = new LinkedHashMap<>();
        g.put("rInt", (ScriptNativeFunction) (args, ctx) -> 7);
        g.put("rShort", (ScriptNativeFunction) (args, ctx) -> (short) 3);
        g.put("rByte", (ScriptNativeFunction) (args, ctx) -> (byte) 2);
        g.put("rLong", (ScriptNativeFunction) (args, ctx) -> 9L);
        g.put("rFloat", (ScriptNativeFunction) (args, ctx) -> 1.5f);
        g.put("rDouble", (ScriptNativeFunction) (args, ctx) -> 2.5d);
        g.put("rBigIntegerSmall", (ScriptNativeFunction) (args, ctx) -> java.math.BigInteger.valueOf(12));
        g.put("rBigIntegerBig", (ScriptNativeFunction) (args, ctx) -> java.math.BigInteger.ONE.shiftLeft(80));
        g.put("rBigDecimalSmall", (ScriptNativeFunction) (args, ctx) -> new java.math.BigDecimal("15"));
        g.put("rBigDecimalFrac", (ScriptNativeFunction) (args, ctx) -> new java.math.BigDecimal("1.25"));
        g.put("rBool", (ScriptNativeFunction) (args, ctx) -> Boolean.TRUE);
        g.put("rString", (ScriptNativeFunction) (args, ctx) -> "text");
        g.put("rChar", (ScriptNativeFunction) (args, ctx) -> 'c');
        g.put("rNull", (ScriptNativeFunction) (args, ctx) -> null);
        g.put("rImmList", (ScriptNativeFunction) (args, ctx) -> List.of(1, 2L, 3.5));
        g.put("rImmMap", (ScriptNativeFunction) (args, ctx) -> Map.of("x", 1, "y", "two"));
        g.put("rNested", (ScriptNativeFunction) (args, ctx) -> Map.of("list", List.of(1, 2), "inner", Map.of("k", "v")));
        g.put("rArrList", (ScriptNativeFunction) (args, ctx) -> returnedList);
        g.put("rLinkedMap", (ScriptNativeFunction) (args, ctx) -> returnedMap);
        g.put("rThing", (ScriptNativeFunction) (args, ctx) -> returnedThing);

        List<Object> captured = captureAll("""
            __cap(rInt());
            __cap(rShort());
            __cap(rByte());
            __cap(rLong());
            __cap(rFloat());
            __cap(rDouble());
            __cap(rBigIntegerSmall());
            __cap(rBigIntegerBig());
            __cap(rBigDecimalSmall());
            __cap(rBigDecimalFrac());
            __cap(rBool());
            __cap(rString());
            __cap(rChar());
            __cap(rNull());
            __cap(rImmList());
            __cap(rImmMap());
            __cap(rThing().name);
            __cap(typeof(rThing()));
            __cap(rNested().list[0]);
            __cap(rNested().inner.k);
            __cap(rNested().list);
            __cap(rNested().inner);
            """, g);

        eq(captured.get(0), 7L, "Integer -> Long");
        check(captured.get(0) instanceof Long, "Integer return becomes Long");
        eq(captured.get(1), 3L, "Short -> Long");
        eq(captured.get(2), 2L, "Byte -> Long");
        eq(captured.get(3), 9L, "Long stays Long");
        eq(captured.get(4), 1.5, "Float -> Double");
        check(captured.get(4) instanceof Double, "Float return becomes Double");
        eq(captured.get(5), 2.5, "Double stays Double");
        eq(captured.get(6), 12L, "small BigInteger -> Long");
        check(captured.get(7) instanceof Double, "huge BigInteger -> Double");
        eq(captured.get(8), 15L, "integral BigDecimal -> Long");
        eq(captured.get(9), 1.25, "fractional BigDecimal -> Double");
        eq(captured.get(10), true, "Boolean return");
        eq(captured.get(11), "text", "String return");
        eq(captured.get(12), "c", "Character -> String");
        eq(captured.get(13), null, "null return");
        eq(captured.get(14), list(1L, 2L, 3.5), "immutable List copied and normalized");
        eq(captured.get(15), map("x", 1L, "y", "two"), "immutable Map copied and normalized");
        eq(captured.get(16), "returned", "host value return");
        eq(captured.get(17), "thing", "typeof host value return");
        eq(captured.get(18), 1L, "nested immutable list element");
        eq(captured.get(19), "v", "nested immutable map value");
        eq(captured.get(20), list(1L, 2L), "nested immutable list");
        eq(captured.get(21), map("k", "v"), "nested immutable map");

        // Returned immutable containers are mutable in scripts and independent of the host originals.
        eq(captureAll("""
            let l = rImmList();
            l.add(4);
            __cap(l);
            let m = rImmMap();
            m.z = 3;
            __cap(m);
            let n = rNested();
            n.list.add(3);
            n.inner.extra = "e";
            __cap(n.list);
            __cap(n.inner);
            """, g), list(
            list(1L, 2L, 3.5, 4L),
            map("x", 1L, "y", "two", "z", 3L),
            list(1L, 2L, 3L),
            map("k", "v", "extra", "e")
        ), "immutable return values are copied into mutable containers");

        // Mutable ArrayList/LinkedHashMap returns keep their identity: script mutations are visible
        // to the host object that was returned.
        eq(captureAll("""
            let l = rArrList();
            l.add(2);
            __cap(l);
            let m = rLinkedMap();
            m.b = 2;
            __cap(m);
            """, g), list(list(1L, 2L), map("a", 1L, "b", 2L)), "mutable return values keep identity");
        eq(returnedList, list(1L, 2L), "host sees script mutation of returned ArrayList");
        eq(returnedMap, map("a", 1L, "b", 2L), "host sees script mutation of returned LinkedHashMap");

        // Unsupported return types and non-string map keys fail clearly.
        Map<String, Object> bad = new LinkedHashMap<>();
        bad.put("rObject", (ScriptNativeFunction) (args, ctx) -> new Object());
        Map<Object, Object> badKeyMap = new LinkedHashMap<>();
        badKeyMap.put(1, "x");
        bad.put("rBadMap", (ScriptNativeFunction) (args, ctx) -> badKeyMap);
        bad.put("rHashMap", (ScriptNativeFunction) (args, ctx) -> new java.util.HashMap<>(Map.of("a", 1)));
        expectRuntimeError("let x = rObject();", bad, "unsupported value", "java.lang.Object");
        expectRuntimeError("let x = rBadMap();", bad, "Host map keys must be strings, got Integer (1)");
        eq(captureAll("let m = rHashMap(); m.b = 2; __cap(m);", bad).get(0), map("a", 1L, "b", 2L), "HashMap return copied to LinkedHashMap");
    }

    private static void testHostErrorsAndNative() {
        HostThing thing = new HostThing("box", 7);
        Map<String, Object> g = globals(
            "thing", thing,
            "boom", (ScriptNativeFunction) (args, ctx) -> {
                throw new IllegalStateException("kaput");
            },
            "hostFail", (ScriptNativeFunction) (args, ctx) -> {
                throw new ScriptRuntimeError(99L, "host boom");
            },
            "hostCancel", (ScriptNativeFunction) (args, ctx) -> {
                throw new ScriptCancelledException();
            }
        );

        // Unexpected host exceptions are wrapped as script runtime errors with location and stack.
        ScriptRuntimeError wrapped = expectRuntimeError("boom();", g,
            "Host function error: IllegalStateException: kaput", "test.mcs:1:1", "at <top-level> test.mcs:1:1");
        eq(wrapped.value, "Host function error: IllegalStateException: kaput", "wrapped host error value");
        eq(captureAll("try { boom(); } catch (e) { __cap(e); }", g).get(0),
            "Host function error: IllegalStateException: kaput", "wrapped host error is catchable");

        // Host-thrown ScriptRuntimeError keeps its value and message.
        ScriptRuntimeError hostError = expectRuntimeError("hostFail();", g, "host boom", "test.mcs:1:1");
        eq(hostError.value, 99L, "host error value preserved");
        eq(hostError.rawMessage(), "host boom", "host error message preserved");
        eq(captureAll("try { hostFail(); } catch (e) { __cap(e); }", g).get(0), 99L, "catch binds host error value");

        // Host-thrown cancellation bypasses catch but runs finally.
        StateHost state = new StateHost();
        Map<String, Object> cg = globals("hostCancel", (ScriptNativeFunction) (args, ctx) -> {
            throw new ScriptCancelledException();
        }, "state", state);
        expectCancelled("""
            try {
                hostCancel();
                state.after = true;
            } catch (e) {
                state.caught = true;
            } finally {
                state.finallyRan = true;
            }
            """, cg, NO_CANCEL);
        check(!state.values.containsKey("caught"), "catch must not catch host-thrown cancellation");
        check(!state.values.containsKey("after"), "statements after a cancelled call must not run");
        eq(state.values.get("finallyRan"), true, "finally must run for host-thrown cancellation");

        // Host member/index exceptions are wrapped too.
        expectRuntimeError("let x = thing.value[0];", g, "Cannot index value of type int");
        ScriptHostValue throwingHost = new ScriptHostValue() {
            @Override
            public Object getMember(String name, ScriptContext ctx) {
                if (name.equals("boom")) throw new IllegalStateException("member exploded");
                throw new ScriptRuntimeError("no member " + name);
            }

            @Override
            public Object getIndex(Object key, ScriptContext ctx) {
                throw new IllegalStateException("index exploded");
            }

            @Override
            public void setMember(String name, Object value, ScriptContext ctx) {
                throw new IllegalStateException("set exploded");
            }

            @Override
            public void setIndex(Object key, Object value, ScriptContext ctx) {
                throw new IllegalStateException("setIndex exploded");
            }

            @Override
            public String scriptType() {
                return "flaky";
            }
        };
        Map<String, Object> fg = globals("flaky", throwingHost);
        expectRuntimeError("flaky.boom;", fg, "Host error while reading member 'boom' of flaky: IllegalStateException: member exploded");
        expectRuntimeError("flaky.missing;", fg, "no member missing");
        expectRuntimeError("let x = flaky[0];", fg, "Host error while reading an index of flaky: IllegalStateException: index exploded");
        expectRuntimeError("flaky.x = 1;", fg, "Host error while setting member 'x' of flaky: IllegalStateException: set exploded");
        expectRuntimeError("flaky[0] = 1;", fg, "Host error while setting an index of flaky: IllegalStateException: setIndex exploded");

        // Native functions can read the context and call checkCancelled.
        CountingContext ctx = new CountingContext(0);
        List<Object> progress = new ArrayList<>();
        Map<String, Object> pg = globals("tick", (ScriptNativeFunction) (args, c) -> {
            c.checkCancelled();
            progress.add("tick");
            return progress.size();
        });
        eq(captureAll("""
            function loop(n) {
                let total = 0;
                for (let i = 0; i < n; i++) {
                    total = total + tick();
                }
                return total;
            }
            __cap(loop(4));
            """, pg), list(10L), "native function receives context and is called repeatedly");
        eq(progress.size(), 4, "native tick count");
    }

    private static void testFunctionNotFirstClass() {
        // User functions cannot be used as values.
        expectRuntimeError("function foo() { return 1; }\nlet f = foo;",
            "Function 'foo' cannot be used as a value", "not first-class", "test.mcs:2:9");
        expectRuntimeError("let f = len;", "Function 'len' cannot be used as a value", "test.mcs:1:9");
        expectRuntimeError("function foo() { return 1; }\nfunction bar() { let f = foo; }\nbar();",
            "Function 'foo' cannot be used as a value", "test.mcs:2:26", "at bar() test.mcs:2:26", "at <top-level> test.mcs:3:1");
        expectRuntimeError("function foo() { return 1; }\nlet l = [foo];", "cannot be used as a value", "test.mcs:2:10");
        expectRuntimeError("function foo() { return 1; }\nlet m = {a: foo};", "cannot be used as a value", "test.mcs:2:13");
        expectRuntimeError("function foo() { return 1; }\nfoo + 1;", "cannot be used as a value", "test.mcs:2:1");
        expectRuntimeError("function foo() { return 1; }\nif (foo) { }", "cannot be used as a value", "test.mcs:2:5");
        expectRuntimeError("function foo() { return 1; }\nthrow foo;", "cannot be used as a value", "test.mcs:2:7");
        expectRuntimeError("function foo() { return 1; }\nfunction g() { return foo; }\ng();", "cannot be used as a value", "test.mcs:2:23");
        expectRuntimeError("function foo() { return 1; }\nlet x = foo.bar;", "cannot be used as a value", "test.mcs:2:9");
        expectRuntimeError("function foo() { return 1; }\nlet x = foo == foo;", "cannot be used as a value", "test.mcs:2:9");
        expectRuntimeError("function foo() { return 1; }\nlet m = {}; m.a = foo;", "cannot be used as a value", "test.mcs:2:19");
        expectRuntimeError("function foo() { return 1; }\nlet m = {}; m[0] = foo;", "cannot be used as a value", "test.mcs:2:20");
        expectRuntimeError("function foo() { return 1; }\nstr(foo);", "cannot be used as a value", "test.mcs:2:5");
        expectRuntimeError("function foo() { return 1; }\nlet x = !foo;", "cannot be used as a value", "test.mcs:2:10");
        expectRuntimeError("function foo() { return 1; }\nlet x = foo;", "test.mcs:2:9");

        // typeof() sees function names even though functions are not values.
        eq(evalExpr("typeof(len)"), "function", "typeof builtin function");
        eq(captureAll("""
            function foo() { return 1; }
            __cap(typeof(foo));
            __cap(typeof(foo) == "function");
            """), list("function", true), "typeof user function");

        // Native functions are ordinary callable values, unlike user functions.
        Map<String, Object> nativeGlobals = globals("__native", (ScriptNativeFunction) (args, ctx) -> ((Long) args.get(0)) + 1L);
        eq(captureAll("""
            let f = __native;
            __cap(f(1));
            __cap(typeof(__native));
            __cap(typeof(f));
            """, nativeGlobals), list(2L, "function", "function"), "native functions are values");

        // User functions remain callable, including via parentheses (which do not make a value).
        eq(captureAll("""
            function foo() { return 41; }
            __cap(foo() + 1);
            __cap((foo)());
            """), list(42L, 41L), "user functions remain callable");
    }

    // ==================================================================
    // Errors and cancellation
    // ==================================================================

    private static void testErrorLocations() {
        String stackSource = """
            function inner() {
                fail("boom");
            }
            function main() {
                inner();
            }
            main();
            """;
        ScriptRuntimeError e = expectRuntimeError(stackSource, "boom", "test.mcs:2:5", "at inner() test.mcs:2:5",
            "at main() test.mcs:5:5", "at <top-level> test.mcs:7:1");
        eq(e.value, "boom", "error value");
        eq(e.rawMessage(), "boom", "raw message");
        eq(e.formattedMessage(), "boom\n  at inner() test.mcs:2:5\n  at main() test.mcs:5:5\n  at <top-level> test.mcs:7:1",
            "exact formatted message");
        check(e.getMessage().equals(e.formattedMessage()), "getMessage() == formattedMessage()");
        eq(e.formattedMessage().split("\n").length, 4, "frame count");

        // Each frame appears exactly once (no duplication through try/finally).
        String withFinally = """
            function f() {
                try {
                    fail("y");
                } finally {
                    let a = 1;
                }
            }
            f();
            """;
        ScriptRuntimeError once = expectRuntimeError(withFinally, "y", "test.mcs:3:9");
        String message = once.formattedMessage();
        eq(countOccurrences(message, "at f()"), 1, "f frame appears once: " + message);
        eq(countOccurrences(message, "<top-level>"), 1, "top-level frame appears once: " + message);
        eq(message.split("\n").length, 3, "formatted lines for f(): " + message);
        check(message.contains("  at f() test.mcs:3:9"), "f frame location: " + message);
        check(message.contains("  at <top-level> test.mcs:8:1"), "top-level frame location: " + message);

        // An error caught and rethrown via `throw e` gets a fresh location at the throw site.
        String rethrow = """
            function inner() {
                fail("first");
            }
            function outer() {
                try {
                    inner();
                } catch (err) {
                    throw "second";
                }
            }
            outer();
            """;
        ScriptRuntimeError second = expectRuntimeError(rethrow, "second", "at outer() test.mcs:8:9", "at <top-level> test.mcs:11:1");
        check(!second.formattedMessage().contains("first"), "caught error message is not part of the new error");
        eq(second.value, "second", "rethrow value");

        // Error thrown at top level has only the top-level frame.
        ScriptRuntimeError top = expectRuntimeError("throw \"top\";", "top", "test.mcs:1:1");
        eq(top.formattedMessage(), "top\n  at <top-level> test.mcs:1:1", "top-level formatted message");

        // Error in a catch block is located at the catch's throw site.
        ScriptRuntimeError inCatch = expectRuntimeError("""
            try {
                fail("a");
            } catch (e) {
                fail("b");
            }
            """, "b", "test.mcs:4:5", "at <top-level> test.mcs:4:5");
        eq(inCatch.formattedMessage(), "b\n  at <top-level> test.mcs:4:5", "error in catch formatted");

        // Error location for an undefined function call.
        ScriptRuntimeError undef = expectRuntimeError("missing();", "Undefined function 'missing'", "test.mcs:1:1");
        eq(undef.formattedMessage(), "Undefined function 'missing'\n  at <top-level> test.mcs:1:1", "undefined function location");

        // Error location inside nested call arguments.
        ScriptRuntimeError argError = expectRuntimeError("""
            function f(x) { return x; }
            f(1 / 0);
            """, "Division by zero", "test.mcs:2:5", "at <top-level> test.mcs:2:5");
        check(!argError.formattedMessage().contains("at f()"), "callee frame is not added when argument evaluation fails");
        eq(argError.formattedMessage(), "Division by zero\n  at <top-level> test.mcs:2:5", "argument error frame");

        // Error inside a nested call argument within a function.
        ScriptRuntimeError innerArg = expectRuntimeError("""
            function id(x) { return x; }
            function outer() { return id(1 / 0); }
            outer();
            """, "Division by zero", "test.mcs:2:32", "at outer() test.mcs:2:32", "at <top-level> test.mcs:3:1");
        eq(innerArg.formattedMessage(), "Division by zero\n  at outer() test.mcs:2:32\n  at <top-level> test.mcs:3:1", "nested argument error frames");

        // The parser file name is used in runtime error messages too.
        ScriptProgram otherProgram;
        try {
            otherProgram = ScriptParser.parse("fail(\"x\");", "other.mcs");
        } catch (ScriptParseException impossible) {
            throw new AssertionError(impossible);
        }
        try {
            new Interpreter(otherProgram, Map.of(), NO_CANCEL).run();
            throw new AssertionError("expected runtime error");
        } catch (ScriptRuntimeError err) {
            check(err.formattedMessage().contains("other.mcs:1:1"), "runtime error uses script file name: " + err.formattedMessage());
        }
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int index = 0;
        while ((index = haystack.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }

    private static void testThrowValues() {
        // throw arbitrary values; catch binds exactly the thrown value.
        eq(captureAll("""
            let out = [];
            try { throw "text"; } catch (e) { out.add(e); }
            try { throw 42; } catch (e) { out.add(e); }
            try { throw 4.5; } catch (e) { out.add(e); }
            try { throw true; } catch (e) { out.add(e); }
            try { throw null; } catch (e) { out.add(e); }
            try { throw [1, 2]; } catch (e) { out.add(e); }
            try { throw {a: 1}; } catch (e) { out.add(e); }
            __cap(out);
            """).get(0), list("text", 42L, 4.5, true, null, list(1L, 2L), map("a", 1L)), "throw/catch arbitrary values");

        // Uncaught throw: error.value is the thrown value, message is its display string.
        ScriptRuntimeError uncaughtString = expectRuntimeError("throw \"boom\";", "boom", "test.mcs:1:1");
        eq(uncaughtString.value, "boom", "uncaught string value");
        eq(uncaughtString.rawMessage(), "boom", "uncaught string message");
        ScriptRuntimeError uncaughtInt = expectRuntimeError("throw 42;", "42", "test.mcs:1:1");
        eq(uncaughtInt.value, 42L, "uncaught int value");
        eq(uncaughtInt.rawMessage(), "42", "uncaught int message");
        ScriptRuntimeError uncaughtList = expectRuntimeError("throw [1, \"a\"];", "[1, a]", "test.mcs:1:1");
        eq(uncaughtList.value, list(1L, "a"), "uncaught list value");
        ScriptRuntimeError uncaughtNull = expectRuntimeError("throw null;", "null");
        eq(uncaughtNull.value, null, "uncaught null value");

        // throw inside a function gets the function's frame.
        ScriptRuntimeError inFunction = expectRuntimeError("""
            function f() {
                throw "oops";
            }
            f();
            """, "oops", "test.mcs:2:5", "at f() test.mcs:2:5", "at <top-level> test.mcs:4:1");
        eq(inFunction.value, "oops", "throw in function value");
        eq(inFunction.formattedMessage(), "oops\n  at f() test.mcs:2:5\n  at <top-level> test.mcs:4:1", "throw in function formatted");

        // A thrown host value preserves its identity; message uses scriptDisplay.
        HostThing thing = new HostThing("thrown", 1);
        Map<String, Object> g = globals("thing", thing);
        List<Object> identity = captureAll("""
            try { throw thing; } catch (e) { __cap(e == thing); }
            """, g);
        eq(identity.get(0), true, "thrown host value identity");
        ScriptRuntimeError hostThrown = expectRuntimeError("throw thing;", g, "Thing(thrown)", "test.mcs:1:1");
        eq(hostThrown.value, thing, "uncaught host value");

        // Errors thrown from runtime operations carry message values.
        ScriptRuntimeError div = expectRuntimeError("let x = 1 / 0;", "Division by zero");
        eq(div.value, "Division by zero", "runtime error value is its message");
        check(div.value instanceof String, "runtime error value is a String");
        eq(expectRuntimeError("fail(\"failed\");", "failed").value, "failed", "fail value");
    }

    private static void testCancellationLoops() {
        // Pure computation loop: cancellation is polled at the loop back edge.
        StateHost state = new StateHost();
        CountingContext ctx = new CountingContext(3);
        expectCancelled("""
            try {
                while (true) { }
            } catch (e) {
                state.caught = true;
            } finally {
                state.finallyRan = true;
            }
            """, globals("state", state), ctx);
        check(!state.values.containsKey("caught"), "catch must not catch cancellation");
        eq(state.values.get("finallyRan"), true, "finally runs on cancellation");
        check(ctx.checks >= 3, "loop back edge polled checkCancelled (checks=" + ctx.checks + ")");

        // for loop back edge.
        CountingContext forCtx = new CountingContext(5);
        expectCancelled("""
            try {
                for (let i = 0; i < 100000; i++) { }
            } finally {
                state.finallyRan = true;
            }
            """, globals("state", state), forCtx);
        check(forCtx.checks >= 5, "for loop polls checkCancelled");

        // for-in loop back edge.
        CountingContext forInCtx = new CountingContext(3);
        expectCancelled("""
            try {
                for (let x in [1, 2, 3, 4, 5]) { }
            } finally {
                state.finallyRan = true;
            }
            """, globals("state", state), forInCtx);
        check(forInCtx.checks >= 3, "for-in loop polls checkCancelled");

        // Nested loops and while inside for get cancelled too.
        CountingContext nestedCtx = new CountingContext(4);
        expectCancelled("""
            for (let i = 0; i < 100; i++) {
                for (let j = 0; j < 100; j++) { }
            }
            """, new LinkedHashMap<>(), nestedCtx);

        // A loop with a failing condition after many checks still cancels first.
        CountingContext loopCtx = new CountingContext(10);
        expectCancelled("""
            let n = 0;
            while (n < 1000000) { n++; }
            """, new LinkedHashMap<>(), loopCtx);

        // Cancellation inside a loop breaks out of the loop and runs all enclosing finally blocks.
        StateHost outer = new StateHost();
        expectCancelled("""
            try {
                try {
                    for (let i = 0; i < 100000; i++) {
                        outer.body = i;
                    }
                } finally {
                    outer.innerFinally = true;
                }
            } finally {
                outer.outerFinally = true;
            }
            """, globals("outer", outer), new CountingContext(4));
        eq(outer.values.get("innerFinally"), true, "inner finally runs on cancellation");
        eq(outer.values.get("outerFinally"), true, "outer finally runs on cancellation");
    }

    private static void testCancellationCalls() {
        // User function call: checkCancelled is polled before the body runs.
        StateHost state = new StateHost();
        CountingContext userCtx = new CountingContext(1);
        expectCancelled("""
            function f() { state.inFunction = true; }
            try {
                f();
            } finally {
                state.finallyRan = true;
            }
            """, globals("state", state), userCtx);
        check(!state.values.containsKey("inFunction"), "cancelled user function body must not run");
        eq(state.values.get("finallyRan"), true, "finally runs when a user call is cancelled");

        // Built-in call.
        StateHost builtinState = new StateHost();
        CountingContext builtinCtx = new CountingContext(1);
        expectCancelled("""
            try {
                len("abc");
            } finally {
                builtinState.finallyRan = true;
            }
            """, globals("builtinState", builtinState), builtinCtx);
        eq(builtinState.values.get("finallyRan"), true, "finally runs when a built-in call is cancelled");

        // Host native function: not invoked once cancelled.
        boolean[] hostCalled = {false};
        StateHost hostState = new StateHost();
        Map<String, Object> hg = globals(
            "hostFn", (ScriptNativeFunction) (args, ctx) -> {
                hostCalled[0] = true;
                return null;
            },
            "state", hostState
        );
        expectCancelled("""
            try {
                hostFn();
            } finally {
                state.finallyRan = true;
            }
            """, hg, new CountingContext(1));
        check(!hostCalled[0], "host function must not be called when already cancelled");
        eq(hostState.values.get("finallyRan"), true, "finally runs when a host call is cancelled");

        // Host method call: getMember/invoke not reached.
        boolean[] methodCalled = {false};
        StateHost hostObject = new StateHost();
        hostObject.method("go", (args, ctx) -> {
            methodCalled[0] = true;
            return null;
        });
        StateHost methodState = new StateHost();
        expectCancelled("""
            try {
                hostObject.go();
            } finally {
                methodState.finallyRan = true;
            }
            """, globals("hostObject", hostObject, "methodState", methodState), new CountingContext(1));
        check(!methodCalled[0], "host method must not be called when already cancelled");
        eq(methodState.values.get("finallyRan"), true, "finally runs when a host method call is cancelled");

        // Cancellation raised by a host function through the context.
        StateHost inside = new StateHost();
        Map<String, Object> ig = globals(
            "slow", (ScriptNativeFunction) (args, ctx) -> {
                ctx.checkCancelled(); // third check: after callValue's two checks
                inside.values.put("afterCheck", true);
                return null;
            },
            "state", inside
        );
        expectCancelled("""
            try {
                slow();
            } catch (e) {
                state.caught = true;
            } finally {
                state.finallyRan = true;
            }
            """, ig, new CountingContext(3));
        check(!inside.values.containsKey("afterCheck"), "host body must stop at ctx.checkCancelled");
        check(!inside.values.containsKey("caught"), "catch must not catch cancellation raised in a host call");
        eq(inside.values.get("finallyRan"), true, "finally runs for host-raised cancellation");

        // checkCancelled is polled at all call kinds and loops (non-cancelling context).
        StateHost counter = new StateHost();
        counter.method("noop", (args, ctx) -> null);
        CountingContext countCtx = new CountingContext(0);
        run("""
            function f() { return 1; }
            let a = len([1]);
            let b = f();
            noop();
            counter.noop();
            for (let i = 0; i < 3; i++) { }
            for (let x in [1, 2]) { }
            while (false) { }
            """, globals("counter", counter, "noop", (ScriptNativeFunction) (args, ctx) -> null), countCtx);
        check(countCtx.checks >= 10, "checkCancelled polled at loops and calls (checks=" + countCtx.checks + ")");

        // A cancelled context aborts before a built-in method call.
        StateHost methodCallState = new StateHost();
        expectCancelled("""
            try {
                let s = "abc";
                s.substring(1);
            } finally {
                methodCallState.finallyRan = true;
            }
            """, globals("methodCallState", methodCallState), new CountingContext(1));
        eq(methodCallState.values.get("finallyRan"), true, "finally runs when a built-in method call is cancelled");
    }

    private static void testCancellationTryFinally() {
        // finally statements that only touch host state still run; a host call inside finally throws
        // cancellation again and is not executed.
        StateHost state = new StateHost();
        boolean[] hit = {false};
        state.method("hit", (args, ctx) -> {
            hit[0] = true;
            return null;
        });
        expectCancelled("""
            try {
                while (true) { }
            } finally {
                state.entered = true;
                state.hit();
                state.afterHit = true;
            }
            """, globals("state", state), new CountingContext(1));
        eq(state.values.get("entered"), true, "finally statements before the call run");
        check(!hit[0], "host call inside finally is not executed after cancellation");
        check(!state.values.containsKey("afterHit"), "statements after the cancelled call in finally do not run");

        // A user function call inside finally is also cancelled.
        StateHost userState = new StateHost();
        expectCancelled("""
            function cleanup() { userState.cleaned = true; }
            try {
                while (true) { }
            } finally {
                cleanup();
            }
            """, globals("userState", userState), new CountingContext(1));
        check(!userState.values.containsKey("cleaned"), "user function in finally is not executed after cancellation");

        // Nested finally blocks all run.
        StateHost nested = new StateHost();
        expectCancelled("""
            try {
                try {
                    while (true) { }
                } finally {
                    nested.inner = true;
                }
            } finally {
                nested.outer = true;
            }
            """, globals("nested", nested), new CountingContext(2));
        eq(nested.values.get("inner"), true, "inner finally runs");
        eq(nested.values.get("outer"), true, "outer finally runs");

        // Cancellation thrown while handling a script error still bypasses catch and runs finally.
        StateHost mixed = new StateHost();
        CountingContext ctx = new CountingContext(1);
        expectCancelled("""
            try {
                while (true) { }
            } catch (e) {
                mixed.caught = true;
            } finally {
                mixed.finallyRan = true;
            }
            """, globals("mixed", mixed), ctx);
        check(!mixed.values.containsKey("caught"), "catch not entered for cancellation");
        eq(mixed.values.get("finallyRan"), true, "finally entered for cancellation");

        // Cancellation is propagated as ScriptCancelledException (not wrapped into a script error).
        try {
            run("""
                try {
                    while (true) { }
                } finally {
                    let x = 1;
                }
                """, new LinkedHashMap<>(), new CountingContext(1));
            throw new AssertionError("expected cancellation");
        } catch (ScriptCancelledException expected) {
            check(expected.getMessage() != null, "cancellation exception has a message");
        } catch (ScriptRuntimeError wrong) {
            throw new AssertionError("cancellation must not be wrapped into ScriptRuntimeError", wrong);
        }
    }

    // ==================================================================
    // Additional edge cases
    // ==================================================================

    private static void testAdditionalEdgeCases() {
        // `range` is a soft keyword: it is the built-in function in expression position.
        eq(evalExpr("typeof(range)"), "function", "typeof(range)");
        eq(captureAll("""
            let out = [];
            for (let x in range(3)) out.add(x);
            __cap(out);
            __cap(range(2, 5, 2));
            """), list(list(0L, 1L, 2L), list(2L, 4L)), "range() in for-in and as a value-producing call");
        eq(captureAll("let out = []; for (let x in range(0, 4, 2)) out.add(x); __cap(out);").get(0), list(0L, 2L), "range() with step in for-in");

        // switch inside a function: return exits the function and still runs finally.
        eq(captureAll("""
            function classify(x) {
                switch (x) {
                    case 1:
                        try { return "one"; } finally { __cap("fin1"); }
                    case 2:
                        return "two";
                    default:
                        return "other";
                }
            }
            __cap(classify(1));
            __cap(classify(2));
            __cap(classify(9));
            """), list("fin1", "one", "two", "other"), "return from switch inside function with finally");

        // Ternary expressions in case labels and map values.
        eq(captureAll("""
            let out = [];
            switch (2) {
                case (1 < 2 ? 2 : 3): out.add("match"); break;
                default: out.add("no");
            }
            __cap(out.slice(0));
            __cap({a: true ? 1 : 2, b: false ? 3 : 4});
            switch (7) {
                default: out.add("default-only");
            }
            __cap(out);
            """), list(list("match"), map("a", 1L, "b", 4L), list("match", "default-only")), "ternary in case labels/map values; default-only switch");

        // Loop variables shadow outer variables and leave them untouched.
        eq(captureAll("""
            let i = 100;
            for (let i = 0; i < 2; i++) { }
            __cap(i);
            let x = 5;
            for (let x in [1, 2, 3]) { }
            __cap(x);
            let j = 9;
            for (j = 0; j < 3; j++) { }
            __cap(j);
            """), list(100L, 5L, 3L), "for/for-in loop variables shadow outer variables");

        // break/continue are not caught by catch blocks; finally still runs.
        eq(captureAll("""
            let out = [];
            for (let i = 0; i < 4; i++) {
                try {
                    if (i == 1) continue;
                    if (i == 3) break;
                    out.add(i);
                } catch (e) {
                    out.add("caught");
                } finally {
                    out.add("fin" + i);
                }
            }
            __cap(out);
            """).get(0), list(0L, "fin0", "fin1", 2L, "fin2", "fin3"), "break/continue pass through catch but run finally");

        // Functions may contain loops with break/continue and return from inside them.
        eq(captureAll("""
            function firstEven(list) {
                for (let i = 0; i < list.length; i++) {
                    if (list[i] % 2 != 0) continue;
                    return list[i];
                }
                return null;
            }
            __cap(firstEven([1, 3, 4, 6]));
            __cap(firstEven([1, 3, 5]));
            """), list(4L, null), "break/continue/return inside function loops");

        // Trailing commas are accepted in call argument lists (leniency beyond the spec).
        eq(evalExpr("len(\"abcd\",)"), 4L, "trailing comma in call args");
        eq(evalExpr("max(1, 3, 2,)"), 3L, "trailing comma in multi-arg call");

        // Native functions are ordinary values: they can live in lists/maps and be called there.
        Map<String, Object> ng = globals("__inc", (ScriptNativeFunction) (args, ctx) -> ((Long) args.get(0)) + 1L);
        eq(captureAll("""
            let m = {f: __inc};
            __cap(m.f(10));
            __cap(m["f"](20));
            let l = [__inc, 5];
            __cap(l[0](30));
            __cap(typeof(m.f));
            __cap(contains(l, __inc));
            """, ng), list(11L, 21L, 31L, "function", true), "native functions in maps/lists");

        // Host member/index errors thrown as ScriptRuntimeError are catchable and bind the message.
        HostThing thing = new HostThing("box", 7);
        eq(captureAll("""
            let out = [];
            try { thing.missing; } catch (e) { out.add(e); }
            try { thing.value(); } catch (e) { out.add(e); }
            try { thing.value = 1; } catch (e) { out.add(e); }
            try { thing.setValue("bad"); } catch (e) { out.add(e); }
            __cap(out);
            """, globals("thing", thing)), list(list(
                "Host 'thing' has no member 'missing' (available: name, value, slots, setValue, describe, self, nested)",
                "Member 'value' of thing is not callable (got int)",
                "Cannot set member 'value' on thing",
                "setValue expects one integer"
            )), "host errors are catchable and bind the error message");

        // An error thrown before any expression is evaluated inside a function still gets its frame.
        ScriptRuntimeError redeclare = expectRuntimeError("""
            function f() {
                let x = 1;
                let x = 2;
            }
            f();
            """, "Variable 'x' is already declared in this scope", "test.mcs:3:5",
            "at f() test.mcs:3:5", "at <top-level> test.mcs:5:1");
        eq(redeclare.formattedMessage(), "Variable 'x' is already declared in this scope\n  at f() test.mcs:3:5\n  at <top-level> test.mcs:5:1",
            "redeclaration error stack");

        // Assignment to non-variables gives a precise error.
        expectRuntimeError("function foo() { return 1; }\nfoo = 2;", "Cannot assign to function 'foo'", "test.mcs:2:1");
        expectRuntimeError("function foo() { return 1; }\nfoo += 1;", "Cannot assign to function 'foo'", "test.mcs:2:1");
        expectRuntimeError("function foo() { return 1; }\nfoo++;", "Cannot assign to function 'foo'", "test.mcs:2:1");
        expectRuntimeError("params = 5;", globals("params", new StateHost()), "Cannot assign to host global 'params'", "test.mcs:1:1");
        expectRuntimeError("len = 5;", "Cannot assign to built-in function 'len'", "test.mcs:1:1");
        expectRuntimeError("range = 5;", "Cannot assign to built-in function 'range'", "test.mcs:1:1");
        eq(captureAll("let x = 1; x = 2; x = 3; __cap(x);").get(0), 3L, "repeated reassignment");

        // while condition can contain an assignment.
        eq(captureAll("""
            let x = 0;
            while ((x = x + 1) < 4) { }
            __cap(x);
            """).get(0), 4L, "assignment in while condition");

        // Host containers returned from functions behave like script lists/maps (methods work).
        Map<String, Object> hg = new LinkedHashMap<>();
        hg.put("rList", (ScriptNativeFunction) (args, ctx) -> new ArrayList<>(List.of(1L, 2L)));
        hg.put("rMap", (ScriptNativeFunction) (args, ctx) -> {
            LinkedHashMap<String, Object> m = new LinkedHashMap<>();
            m.put("k", 7L);
            return m;
        });
        eq(captureAll("""
            let l = rList();
            l.add(3);
            __cap(l.join("-"));
            let m = rMap();
            __cap(m.size + ":" + m.get("k"));
            __cap(m.has("k"));
            """, hg), list("1-2-3", "1:7", true), "host-returned containers support built-in methods");

        // Host-thrown ScriptRuntimeError values are normalised into script values.
        Map<String, Object> thrownGlobals = globals(
            "throwInt", (ScriptNativeFunction) (args, ctx) -> {
                throw new ScriptRuntimeError(42, "code");
            },
            "throwList", (ScriptNativeFunction) (args, ctx) -> {
                throw new ScriptRuntimeError(List.of(1, "a"), "items");
            }
        );
        eq(captureAll("""
            let out = [];
            try { throwInt(); } catch (e) { out.add(e); }
            try { throwList(); } catch (e) { out.add(e); }
            try { throwList(); } catch (e) { out.add(e[0] + 1); }
            __cap(out);
            """, thrownGlobals).get(0), list(42L, list(1L, "a"), 2L), "host-thrown ScriptRuntimeError values are normalised");
        ScriptRuntimeError thrownInt = expectRuntimeError("throwInt();", thrownGlobals, "code", "test.mcs:1:1");
        eq(thrownInt.value, 42L, "uncaught host-thrown integer value is normalised");

        // Host mutations of container arguments with plain Java values are re-normalised.
        Map<String, Object> rawGlobals = globals(
            "appendRaw", (ScriptNativeFunction) (args, ctx) -> {
                @SuppressWarnings("unchecked")
                List<Object> l = (List<Object>) args.get(0);
                l.add(1); // Integer
                l.add(List.of("x", 2)); // immutable list with Integer
                l.add(new java.util.HashMap<>(Map.of("k", 3)));
                return null;
            },
            "putRaw", (ScriptNativeFunction) (args, ctx) -> {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) args.get(0);
                m.put("n", 4); // Integer
                return null;
            }
        );
        eq(captureAll("""
            let l = [];
            appendRaw(l);
            __cap(l.slice(0));
            __cap(l[0] + 1);
            __cap(typeof(l[0]));
            __cap(l[1][1] == 2);
            __cap(l[1][1] + 1);
            __cap(l[2].k);
            let m = {};
            putRaw(m);
            __cap(m.n == 4);
            __cap(m.n + 1);
            """, rawGlobals), list(
            list(1L, list("x", 2L), map("k", 3L)),
            2L, "int", true, 3L, 3L, true, 5L
        ), "host mutations with raw Java values are re-normalised");

        // Keyword tokens are accepted as map keys and as member names after '.' (host values may
        // expose members named like keywords, e.g. module.script).
        eq(captureAll("""
            let module = {script: true, active: false, in: 1, default: 2, range: 3, null: 4};
            __cap(module.script);
            __cap(module.active);
            __cap(module.in);
            __cap(module.default);
            __cap(module.range);
            __cap(module["script"]);
            __cap(module.null);
            __cap({if: 1, else: 2}.if);
            """, new LinkedHashMap<>()), list(true, false, 1L, 2L, 3L, true, 4L, 1L),
            "keyword tokens usable as map keys and member names after '.'");

        // Host values may expose members named like keywords (e.g. ModuleValue's "script" flag).
        ScriptHostValue keywordHost = new ScriptHostValue() {
            @Override
            public Object getMember(String name, ScriptContext ctx) {
                if (name.equals("script")) return true;
                if (name.equals("range")) return 3L;
                throw new ScriptRuntimeError("keywordHost has no member '" + name + "'");
            }

            @Override
            public String scriptType() {
                return "module";
            }
        };
        eq(captureAll("""
            let m = keywordHost;
            __cap(m.script);
            __cap(m.range);
            __cap(typeof(m));
            __cap(m.script == true);
            """, globals("keywordHost", keywordHost)), list(true, 3L, "module", true),
            "host members named like keywords are reachable with '.'");

        // BOM-only source and comment at end of file without newline.
        eq(parse("\uFEFF").statements.size(), 0, "BOM-only program");
        eq(captureAll("let x = 1; __cap(x); // trailing comment without newline").get(0), 1L, "comment at EOF");
        eq(parse("let x = 1; /* trailing block comment */").statements.size(), 1, "block comment at EOF");

        // A function reference is not a value even when used as a bare expression.
        expectRuntimeError("function foo() { return 1; }\nfoo;", "Function 'foo' cannot be used as a value");
        // Passing a user function to a host function is rejected before the host call runs.
        boolean[] called = {false};
        Map<String, Object> sinkGlobals = globals("sink", (ScriptNativeFunction) (args, ctx) -> {
            called[0] = true;
            return null;
        });
        expectRuntimeError("function foo() { return 1; }\nsink(foo);", sinkGlobals, "cannot be used as a value", "test.mcs:2:6");
        check(!called[0], "host function must not run when an argument is a function reference");
    }

    // ==================================================================
    // Test support types
    // ==================================================================

    /** A plain host value used to exercise member access, methods, equality and index access. */
    private static final class HostThing implements ScriptHostValue {
        String name;
        long value;
        final List<Object> slots = new ArrayList<>();

        HostThing(String name, long value) {
            this.name = name;
            this.value = value;
        }

        @Override
        public Object getMember(String member, ScriptContext ctx) {
            switch (member) {
                case "name":
                    return name;
                case "value":
                    return value;
                case "slots":
                    return slots;
                case "setValue":
                    return (ScriptNativeFunction) (args, c) -> {
                        if (args.size() != 1 || !(args.get(0) instanceof Long l)) {
                            throw new ScriptRuntimeError("setValue expects one integer");
                        }
                        value = l;
                        return null;
                    };
                case "describe":
                    return (ScriptNativeFunction) (args, c) -> "Thing(" + name + "," + value + ")";
                case "self":
                    return this;
                case "nested":
                    return new HostThing("nested", 1);
                default:
                    throw new ScriptRuntimeError("Host 'thing' has no member '" + member
                        + "' (available: name, value, slots, setValue, describe, self, nested)");
            }
        }

        @Override
        public void setMember(String member, Object newValue, ScriptContext ctx) {
            if (member.equals("name")) {
                name = String.valueOf(newValue);
                return;
            }
            throw new ScriptRuntimeError("Cannot set member '" + member + "' on thing");
        }

        @Override
        public Object getIndex(Object key, ScriptContext ctx) {
            if (!(key instanceof Long index)) throw new ScriptRuntimeError("thing index must be an integer");
            return slots.get(index.intValue());
        }

        @Override
        public void setIndex(Object key, Object newValue, ScriptContext ctx) {
            if (!(key instanceof Long index)) throw new ScriptRuntimeError("thing index must be an integer");
            int i = index.intValue();
            while (slots.size() <= i) slots.add(null);
            slots.set(i, newValue);
        }

        @Override
        public String scriptType() {
            return "thing";
        }

        @Override
        public String scriptDisplay() {
            return "Thing(" + name + ")";
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof HostThing t && t.name.equals(name) && t.value == value;
        }

        @Override
        public int hashCode() {
            return Objects.hash(name, value);
        }
    }

    /** A host value that only overrides getMember, exercising the default members. */
    private static final class MinimalHost implements ScriptHostValue {
        @Override
        public Object getMember(String name, ScriptContext ctx) {
            if (name.equals("x")) return 5L;
            throw new ScriptRuntimeError("minimal has no member '" + name + "'");
        }

        @Override
        public String scriptType() {
            return "minimal";
        }

        @Override
        public String scriptDisplay() {
            return "Minimal()";
        }
    }

    /**
     * A host object used for observing script side effects and cancellation: arbitrary fields via
     * member get/set plus a small table of native methods. Member access does not poll cancellation,
     * so it can be used to record that a {@code finally} block ran.
     */
    private static final class StateHost implements ScriptHostValue {
        final Map<String, Object> values = new LinkedHashMap<>();
        final Map<String, ScriptNativeFunction> methods = new LinkedHashMap<>();

        StateHost method(String name, ScriptNativeFunction fn) {
            methods.put(name, fn);
            return this;
        }

        @Override
        public Object getMember(String name, ScriptContext ctx) {
            if (methods.containsKey(name)) return methods.get(name);
            if (values.containsKey(name)) return values.get(name);
            throw new ScriptRuntimeError("State has no member '" + name + "'");
        }

        @Override
        public void setMember(String name, Object value, ScriptContext ctx) {
            values.put(name, value);
        }

        @Override
        public String scriptType() {
            return "state";
        }

        @Override
        public String scriptDisplay() {
            return "State" + values;
        }
    }

    /** A context that counts checkCancelled() calls and throws once the configured count is reached. */
    private static final class CountingContext implements ScriptContext {
        int checks;
        final int cancelAt;

        CountingContext(int cancelAt) {
            this.cancelAt = cancelAt;
        }

        @Override
        public void checkCancelled() {
            checks++;
            if (cancelAt > 0 && checks >= cancelAt) throw new ScriptCancelledException();
        }
    }
}
