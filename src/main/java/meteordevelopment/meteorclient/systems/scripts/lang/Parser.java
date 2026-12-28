package meteordevelopment.meteorclient.systems.scripts.lang;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Recursive-descent parser for MCScript. Produces a {@link ScriptProgram} or throws
 * {@link ScriptParseException} with a 1-based line/column.
 *
 * <p>Besides the grammar, the parser enforces the static restrictions from LANGUAGE_SPEC:
 * {@code return} only inside functions, {@code break}/{@code continue} only inside loops/switches,
 * function declarations and {@code script}/{@code param} only at the top level, valid assignment and
 * increment targets, metadata fields, parameter types/defaults/ranges, and duplicate names.</p>
 */
final class Parser {
    private static final Set<String> PARAM_TYPES = Set.of(
        "int", "double", "bool", "string", "blockPos", "blockPosList", "vec3", "item", "itemList", "blockList", "stringList");
    private static final Set<String> METADATA_FIELDS = Set.of("description", "details", "author", "version");
    private static final Set<String> RANGE_TYPES = Set.of("int", "double", "string", "itemList", "blockList", "stringList", "blockPosList");
    /**
     * Keyword tokens are not identifiers, but host values may expose members named like keywords
     * (for example a module's {@code script} flag) and map keys may use identifier-like keywords.
     * After a '.' or in map-key position such tokens are accepted as names.
     */
    private static final Set<Token.Type> KEYWORD_TYPES = EnumSet.range(Token.Type.SCRIPT, Token.Type.NULL);

    private final List<Token> tokens;
    private final String fileName;
    private int pos;

    private final Map<String, FunctionDecl> functions = new LinkedHashMap<>();
    private final List<ParamDecl> params = new ArrayList<>();
    private final Set<String> paramNames = new HashSet<>();
    private final Map<String, Object> metadata = new LinkedHashMap<>();
    private final List<Stmt> statements = new ArrayList<>();
    private boolean hasMetadata;
    private String currentGroup;
    private int groupParamCount;
    private Token currentGroupToken;

    private int loopDepth;
    private int switchDepth;
    private int functionDepth;

    Parser(List<Token> tokens, String fileName) {
        this.tokens = tokens;
        this.fileName = fileName == null ? "<script>" : fileName;
    }

    // ------------------------------------------------------------------
    // Program
    // ------------------------------------------------------------------

    ScriptProgram parseProgram() throws ScriptParseException {
        while (!check(Token.Type.EOF)) {
            Token t = peek();
            // `group "Title";` is a contextual top-level directive (not a keyword so scripts may
            // still use `group` as an identifier). It applies to all following params.
            if (t.type == Token.Type.IDENT && t.text.equals("group") && peek(1).type == Token.Type.STRING) {
                parseGroupDecl();
                continue;
            }
            switch (t.type) {
                case SCRIPT:
                    parseMetadata();
                    break;
                case PARAM:
                    parseParamDecl();
                    break;
                case FUNCTION:
                    parseFunctionDecl(false);
                    break;
                case ASYNC:
                    parseFunctionDecl(true);
                    break;
                default:
                    statements.add(parseStatement());
                    break;
            }
        }
        if (currentGroup != null && groupParamCount == 0) {
            throw error(currentGroupToken, "Group '" + currentGroup + "' must contain at least one parameter");
        }
        return new ScriptProgram(fileName, metadata, params, statements, functions);
    }

    private void parseGroupDecl() throws ScriptParseException {
        if (currentGroup != null && groupParamCount == 0) {
            throw error(currentGroupToken, "Group '" + currentGroup + "' must contain at least one parameter");
        }
        Token groupTok = advance(); // contextual 'group' identifier
        Token titleTok = expect(Token.Type.STRING, "group title string after 'group'");
        String title = (String) titleTok.value;
        if (title == null || title.isBlank()) {
            throw error(titleTok, "Group title must not be blank");
        }
        expect(Token.Type.SEMICOLON, "';' after group declaration");
        currentGroup = title;
        currentGroupToken = groupTok;
        groupParamCount = 0;
    }

    // ------------------------------------------------------------------
    // Top-level declarations
    // ------------------------------------------------------------------

    private void parseMetadata() throws ScriptParseException {
        Token scriptTok = expect(Token.Type.SCRIPT, "'script'");
        if (hasMetadata) {
            throw error(scriptTok, "Duplicate 'script' metadata block (only one is allowed)");
        }
        Token titleTok = expect(Token.Type.STRING, "script title string after 'script'");
        metadata.put("name", titleTok.value);
        expect(Token.Type.LBRACE, "'{' after script title");

        Set<String> seenFields = new HashSet<>();
        while (!check(Token.Type.RBRACE)) {
            if (check(Token.Type.EOF)) {
                throw error(peek(), "Expected '}' to close the script metadata block, found end of file");
            }
            Token keyTok = expectIdent("metadata field name");
            String key = keyTok.text;
            if (!METADATA_FIELDS.contains(key)) {
                throw error(keyTok, "Unknown metadata field '" + key + "' (allowed: description, details, author, version)");
            }
            if (!seenFields.add(key)) {
                throw error(keyTok, "Duplicate metadata field '" + key + "'");
            }
            expect(Token.Type.COLON, "':' after metadata field '" + key + "'");
            Token valueTok = expect(Token.Type.STRING, "string value for metadata field '" + key + "'");
            metadata.put(key, valueTok.value);
            expect(Token.Type.SEMICOLON, "';' after metadata field '" + key + "'");
        }
        expect(Token.Type.RBRACE, "'}' to close the script metadata block");
        hasMetadata = true;
    }

    private void parseParamDecl() throws ScriptParseException {
        Token paramTok = expect(Token.Type.PARAM, "'param'");
        Token nameTok = expectIdent("parameter name");
        String name = nameTok.text;
        if (!paramNames.add(name)) {
            throw error(nameTok, "Duplicate parameter name '" + name + "'");
        }

        expect(Token.Type.COLON, "':' after parameter name '" + name + "'");
        Token typeTok = expectIdent("parameter type");
        String type = typeTok.text;
        if (!PARAM_TYPES.contains(type)) {
            throw error(typeTok, "Unknown parameter type '" + type
                + "' (expected one of: int, double, bool, string, blockPos, blockPosList, vec3, item, itemList, blockList, stringList)");
        }

        expect(Token.Type.EQ, "'=' and a default value for parameter '" + name + "'");
        Token defaultTok = peek();
        Object literal = parseLiteral();

        expect(Token.Type.STRING, "description string for parameter '" + name + "' (the default must be a single constant literal)");
        String description = (String) tokens.get(pos - 1).value;

        boolean hasRange = false;
        Token rangeTok = null;
        SignedNumber rangeMinNum = null;
        SignedNumber rangeMaxNum = null;
        if (check(Token.Type.RANGE)) {
            rangeTok = advance();
            if (!RANGE_TYPES.contains(type)) {
                throw error(rangeTok, "range is not allowed for parameter type '" + type + "'");
            }
            hasRange = true;
            rangeMinNum = parseSignedNumber("range");
            expect(Token.Type.DOTDOT, "'..' in range");
            rangeMaxNum = parseSignedNumber("range");
        }

        expect(Token.Type.SEMICOLON, "';' after parameter declaration '" + name + "'");

        Object defaultValue = validateParamDefault(name, type, literal, defaultTok);
        boolean rangeOk = hasRange;
        double rangeMin = 0.0;
        double rangeMax = 0.0;
        if (hasRange) {
            // double bounds may be fractional; int/string/list bounds must be integral (a literal
            // such as 1.0 is accepted for convenience and treated as 1).
            boolean integerBounds = !type.equals("double");
            long minLong = 0L;
            long maxLong = 0L;
            double minValue;
            double maxValue;
            if (integerBounds) {
                Long minIntegral = rangeMinNum.integralLong();
                if (minIntegral == null) {
                    throw error(rangeMinNum.numberToken, "Range bounds for parameter '" + name + "' of type " + type + " must be integers");
                }
                Long maxIntegral = rangeMaxNum.integralLong();
                if (maxIntegral == null) {
                    throw error(rangeMaxNum.numberToken, "Range bounds for parameter '" + name + "' of type " + type + " must be integers");
                }
                minLong = minIntegral;
                maxLong = maxIntegral;
                minValue = (double) minLong;
                maxValue = (double) maxLong;
            } else {
                minValue = rangeMinNum.doubleValue;
                maxValue = rangeMaxNum.doubleValue;
            }
            if (minValue > maxValue) {
                throw error(rangeTok, "Range minimum (" + rangeMinNum.text() + ") must not be greater than maximum (" + rangeMaxNum.text() + ")");
            }
            validateParamDefaultInRange(name, type, defaultValue, minLong, maxLong, minValue, maxValue,
                rangeMinNum.text(), rangeMaxNum.text(), defaultTok);
            rangeMin = minValue;
            rangeMax = maxValue;
        }

        params.add(new ParamDecl(name, type, description, defaultValue, rangeOk, rangeMin, rangeMax, currentGroup, paramTok.line, paramTok.column));
        if (currentGroup != null) groupParamCount++;
    }

    private Object validateParamDefault(String name, String type, Object literal, Token defaultTok) throws ScriptParseException {
        switch (type) {
            case "int":
                if (literal instanceof Long) return literal;
                throw error(defaultTok, "Default value for parameter '" + name + "' must be an integer, got " + Values.typeName(literal));
            case "double":
                if (literal instanceof Double) return literal;
                if (literal instanceof Long l) return (double) l;
                throw error(defaultTok, "Default value for parameter '" + name + "' must be a number, got " + Values.typeName(literal));
            case "bool":
                if (literal instanceof Boolean) return literal;
                throw error(defaultTok, "Default value for parameter '" + name + "' must be a boolean, got " + Values.typeName(literal));
            case "string":
            case "item":
                if (literal instanceof String) return literal;
                throw error(defaultTok, "Default value for parameter '" + name + "' must be a string, got " + Values.typeName(literal));
            case "blockPos": {
                if (!(literal instanceof List<?> list)) {
                    throw error(defaultTok, "Default value for parameter '" + name + "' of type blockPos must be a list of 3 integers, got " + Values.typeName(literal));
                }
                if (list.size() != 3) {
                    throw error(defaultTok, "Default value for parameter '" + name + "' of type blockPos must have exactly 3 elements, got " + list.size());
                }
                ArrayList<Object> result = new ArrayList<>(3);
                for (Object element : list) {
                    if (!(element instanceof Long)) {
                        throw error(defaultTok, "Default value for parameter '" + name + "' of type blockPos must contain only integers, got " + Values.typeName(element));
                    }
                    result.add(element);
                }
                return result;
            }
            case "blockPosList": {
                if (!(literal instanceof List<?> list)) {
                    throw error(defaultTok, "Default value for parameter '" + name + "' of type blockPosList must be a list of [x, y, z] integer lists, got " + Values.typeName(literal));
                }
                ArrayList<Object> result = new ArrayList<>(list.size());
                for (Object element : list) {
                    if (!(element instanceof List<?> point) || point.size() != 3) {
                        throw error(defaultTok, "Default value for parameter '" + name + "' of type blockPosList must contain only [x, y, z] integer lists");
                    }
                    ArrayList<Object> coords = new ArrayList<>(3);
                    for (Object coordinate : point) {
                        if (!(coordinate instanceof Long)) {
                            throw error(defaultTok, "Default value for parameter '" + name + "' of type blockPosList must contain only integer coordinates, got " + Values.typeName(coordinate));
                        }
                        coords.add(coordinate);
                    }
                    result.add(coords);
                }
                return result;
            }
            case "vec3": {
                if (!(literal instanceof List<?> list)) {
                    throw error(defaultTok, "Default value for parameter '" + name + "' of type vec3 must be a list of 3 numbers, got " + Values.typeName(literal));
                }
                if (list.size() != 3) {
                    throw error(defaultTok, "Default value for parameter '" + name + "' of type vec3 must have exactly 3 elements, got " + list.size());
                }
                ArrayList<Object> result = new ArrayList<>(3);
                for (Object element : list) {
                    if (!Values.isNumber(element)) {
                        throw error(defaultTok, "Default value for parameter '" + name + "' of type vec3 must contain only numbers, got " + Values.typeName(element));
                    }
                    result.add(element);
                }
                return result;
            }
            case "itemList":
            case "blockList":
            case "stringList": {
                if (!(literal instanceof List<?> list)) {
                    throw error(defaultTok, "Default value for parameter '" + name + "' of type " + type + " must be a list of strings, got " + Values.typeName(literal));
                }
                ArrayList<Object> result = new ArrayList<>(list.size());
                for (Object element : list) {
                    if (!(element instanceof String)) {
                        throw error(defaultTok, "Default value for parameter '" + name + "' of type " + type + " must contain only strings, got " + Values.typeName(element));
                    }
                    result.add(element);
                }
                return result;
            }
            default:
                throw new IllegalStateException("Unhandled parameter type: " + type);
        }
    }

    private void validateParamDefaultInRange(String name, String type, Object defaultValue,
                                             long minLong, long maxLong, double minValue, double maxValue,
                                             String minText, String maxText, Token defaultTok) throws ScriptParseException {
        switch (type) {
            case "int": {
                long value = (Long) defaultValue;
                if (value < minLong || value > maxLong) {
                    throw error(defaultTok, "Default value for parameter '" + name + "' (" + value
                        + ") is outside range " + minText + ".." + maxText);
                }
                return;
            }
            case "double": {
                double value = (Double) defaultValue;
                if (value < minValue || value > maxValue) {
                    throw error(defaultTok, "Default value for parameter '" + name + "' (" + Values.formatDouble(value)
                        + ") is outside range " + minText + ".." + maxText);
                }
                return;
            }
            case "string": {
                int length = ((String) defaultValue).length();
                if (length < minLong || length > maxLong) {
                    throw error(defaultTok, "Default length for parameter '" + name + "' (" + length
                        + ") is outside range " + minText + ".." + maxText);
                }
                return;
            }
            default: {
                int length = ((List<?>) defaultValue).size();
                if (length < minLong || length > maxLong) {
                    throw error(defaultTok, "Default length for parameter '" + name + "' (" + length
                        + ") is outside range " + minText + ".." + maxText);
                }
            }
        }
    }

    private void parseFunctionDecl(boolean async) throws ScriptParseException {
        Token startTok = peek();
        if (async) {
            advance();
            if (!check(Token.Type.FUNCTION)) {
                throw error(peek(), "Expected 'function' after 'async', found " + peek().describe());
            }
        }
        expect(Token.Type.FUNCTION, "'function'");
        Token nameTok = expectIdent("function name");
        String name = nameTok.text;
        if (functions.containsKey(name)) {
            throw error(nameTok, "Duplicate function declaration '" + name + "'");
        }

        expect(Token.Type.LPAREN, "'(' after function name '" + name + "'");
        List<String> parameterNames = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (!check(Token.Type.RPAREN)) {
            while (true) {
                Token parameterTok = expectIdent("parameter name");
                if (!seen.add(parameterTok.text)) {
                    throw error(parameterTok, "Duplicate parameter '" + parameterTok.text + "' in function '" + name + "'");
                }
                parameterNames.add(parameterTok.text);
                if (match(Token.Type.COMMA)) continue;
                break;
            }
        }
        expect(Token.Type.RPAREN, "')' after parameter list of function '" + name + "'");

        if (!check(Token.Type.LBRACE)) {
            throw error(peek(), "Expected '{' to start the body of function '" + name + "', found " + peek().describe());
        }

        int savedLoop = loopDepth;
        int savedSwitch = switchDepth;
        int savedFunction = functionDepth;
        loopDepth = 0;
        switchDepth = 0;
        functionDepth = savedFunction + 1;
        Stmt.Block body;
        try {
            body = parseBlock();
        } finally {
            loopDepth = savedLoop;
            switchDepth = savedSwitch;
            functionDepth = savedFunction;
        }

        functions.put(name, new FunctionDecl(name, parameterNames, body,
            async ? startTok.line : nameTok.line, async ? startTok.column : nameTok.column));
    }

    // ------------------------------------------------------------------
    // Statements
    // ------------------------------------------------------------------

    private Stmt.Block parseBlock() throws ScriptParseException {
        Token open = expect(Token.Type.LBRACE, "'{'");
        List<Stmt> body = new ArrayList<>();
        while (!check(Token.Type.RBRACE)) {
            if (check(Token.Type.EOF)) {
                throw error(peek(), "Expected '}' to close the block opened at " + open.line + ":" + open.column + ", found end of file");
            }
            body.add(parseStatement());
        }
        expect(Token.Type.RBRACE, "'}'");
        return new Stmt.Block(body, open.line, open.column);
    }

    private Stmt parseStatement() throws ScriptParseException {
        Token t = peek();
        switch (t.type) {
            case LBRACE:
                return parseBlock();
            case LET: {
                advance();
                Stmt.Let let = parseLetAfterKeyword(t);
                expect(Token.Type.SEMICOLON, "';' after let declaration");
                return let;
            }
            case IF:
                return parseIf();
            case WHILE:
                return parseWhile();
            case FOR:
                return parseFor();
            case SWITCH:
                return parseSwitch();
            case BREAK: {
                advance();
                if (loopDepth == 0 && switchDepth == 0) {
                    throw error(t, "Cannot use 'break' outside of a loop or switch");
                }
                expect(Token.Type.SEMICOLON, "';' after 'break'");
                return new Stmt.Break(t.line, t.column);
            }
            case CONTINUE: {
                advance();
                if (loopDepth == 0) {
                    throw error(t, "Cannot use 'continue' outside of a loop");
                }
                expect(Token.Type.SEMICOLON, "';' after 'continue'");
                return new Stmt.Continue(t.line, t.column);
            }
            case RETURN:
                return parseReturn();
            case THROW: {
                advance();
                Expr value = parseExpression();
                expect(Token.Type.SEMICOLON, "';' after throw statement");
                return new Stmt.Throw(value, t.line, t.column);
            }
            case TRY:
                return parseTry();
            case SEMICOLON:
                advance();
                return new Stmt.Empty(t.line, t.column);
            case FUNCTION:
            case ASYNC:
                throw error(t, "Function declarations are only allowed at the top level");
            case SCRIPT:
                throw error(t, "The 'script' metadata block is only allowed at the top level");
            case PARAM:
                throw error(t, "Parameter declarations are only allowed at the top level");
            default:
                return parseExprStatement();
        }
    }

    private Stmt.Let parseLetAfterKeyword(Token letTok) throws ScriptParseException {
        Token nameTok = expectIdent("variable name after 'let'");
        Expr init = null;
        if (match(Token.Type.EQ)) init = parseExpression();
        return new Stmt.Let(nameTok.text, init, letTok.line, letTok.column);
    }

    private Stmt parseExprStatement() throws ScriptParseException {
        Token start = peek();
        Expr expression = parseExpression();
        expect(Token.Type.SEMICOLON, "';' after expression");
        return new Stmt.ExprStmt(expression, start.line, start.column);
    }

    private Stmt parseIf() throws ScriptParseException {
        Token t = expect(Token.Type.IF, "'if'");
        expect(Token.Type.LPAREN, "'(' after 'if'");
        Expr condition = parseExpression();
        expect(Token.Type.RPAREN, "')' after if condition");
        Stmt thenBranch = parseStatement();
        Stmt elseBranch = null;
        if (match(Token.Type.ELSE)) elseBranch = parseStatement();
        return new Stmt.If(condition, thenBranch, elseBranch, t.line, t.column);
    }

    private Stmt parseWhile() throws ScriptParseException {
        Token t = expect(Token.Type.WHILE, "'while'");
        expect(Token.Type.LPAREN, "'(' after 'while'");
        Expr condition = parseExpression();
        expect(Token.Type.RPAREN, "')' after while condition");
        loopDepth++;
        Stmt body;
        try {
            body = parseStatement();
        } finally {
            loopDepth--;
        }
        return new Stmt.While(condition, body, t.line, t.column);
    }

    private Stmt parseFor() throws ScriptParseException {
        Token forTok = expect(Token.Type.FOR, "'for'");
        expect(Token.Type.LPAREN, "'(' after 'for'");

        // for (let x in expr) body
        if (check(Token.Type.LET) && peek(1).type == Token.Type.IDENT && peek(2).type == Token.Type.IN) {
            advance(); // let
            Token varTok = advance(); // identifier
            advance(); // in
            Expr iterable = parseExpression();
            expect(Token.Type.RPAREN, "')' after for-in expression");
            loopDepth++;
            Stmt body;
            try {
                body = parseStatement();
            } finally {
                loopDepth--;
            }
            return new Stmt.ForIn(varTok.text, iterable, body, forTok.line, forTok.column);
        }
        if (check(Token.Type.IDENT) && peek(1).type == Token.Type.IN) {
            throw error(peek(), "for-in loops require 'let', e.g. for (let x in list)");
        }

        Stmt init = null;
        if (!check(Token.Type.SEMICOLON)) {
            if (check(Token.Type.LET)) {
                Token letTok = advance();
                init = parseLetAfterKeyword(letTok);
            } else {
                Token start = peek();
                Expr initExpr = parseExpression();
                init = new Stmt.ExprStmt(initExpr, start.line, start.column);
            }
        }
        expect(Token.Type.SEMICOLON, "';' after for-loop initializer");

        Expr condition = null;
        if (!check(Token.Type.SEMICOLON)) condition = parseExpression();
        expect(Token.Type.SEMICOLON, "';' after for-loop condition");

        Expr update = null;
        if (!check(Token.Type.RPAREN)) update = parseExpression();
        expect(Token.Type.RPAREN, "')' after for-loop header");

        loopDepth++;
        Stmt body;
        try {
            body = parseStatement();
        } finally {
            loopDepth--;
        }
        return new Stmt.For(init, condition, update, body, forTok.line, forTok.column);
    }

    private Stmt parseSwitch() throws ScriptParseException {
        Token switchTok = expect(Token.Type.SWITCH, "'switch'");
        expect(Token.Type.LPAREN, "'(' after 'switch'");
        Expr subject = parseExpression();
        expect(Token.Type.RPAREN, "')' after switch value");
        expect(Token.Type.LBRACE, "'{' to start switch body");

        List<Stmt.Switch.Case> cases = new ArrayList<>();
        boolean hasDefault = false;
        switchDepth++;
        try {
            while (!check(Token.Type.RBRACE)) {
                if (check(Token.Type.EOF)) {
                    throw error(peek(), "Expected '}' to close switch opened at " + switchTok.line + ":" + switchTok.column + ", found end of file");
                }
                if (check(Token.Type.CASE)) {
                    Token caseTok = advance();
                    Expr label = parseExpression();
                    expect(Token.Type.COLON, "':' after case value");
                    List<Stmt> body = parseSwitchCaseBody();
                    cases.add(new Stmt.Switch.Case(label, body, caseTok.line, caseTok.column));
                } else if (check(Token.Type.DEFAULT)) {
                    Token defaultTok = advance();
                    if (hasDefault) throw error(defaultTok, "Duplicate 'default' label in switch");
                    hasDefault = true;
                    expect(Token.Type.COLON, "':' after 'default'");
                    List<Stmt> body = parseSwitchCaseBody();
                    cases.add(new Stmt.Switch.Case(null, body, defaultTok.line, defaultTok.column));
                } else {
                    throw error(peek(), "Expected 'case' or 'default' in switch body, found " + peek().describe());
                }
            }
            expect(Token.Type.RBRACE, "'}' to close switch");
        } finally {
            switchDepth--;
        }
        return new Stmt.Switch(subject, cases, switchTok.line, switchTok.column);
    }

    private List<Stmt> parseSwitchCaseBody() throws ScriptParseException {
        List<Stmt> body = new ArrayList<>();
        while (!check(Token.Type.CASE) && !check(Token.Type.DEFAULT) && !check(Token.Type.RBRACE)) {
            if (check(Token.Type.EOF)) {
                throw error(peek(), "Expected '}' to close switch body, found end of file");
            }
            body.add(parseStatement());
        }
        return body;
    }

    private Stmt parseReturn() throws ScriptParseException {
        Token t = expect(Token.Type.RETURN, "'return'");
        if (functionDepth == 0) {
            throw error(t, "Cannot use 'return' outside of a function");
        }
        if (match(Token.Type.SEMICOLON)) {
            return new Stmt.Return(null, t.line, t.column);
        }
        if (check(Token.Type.RBRACE) || check(Token.Type.EOF)) {
            throw error(peek(), "Expected ';' after 'return', found " + peek().describe());
        }
        Expr value = parseExpression();
        expect(Token.Type.SEMICOLON, "';' after return statement");
        return new Stmt.Return(value, t.line, t.column);
    }

    private Stmt parseTry() throws ScriptParseException {
        Token tryTok = expect(Token.Type.TRY, "'try'");
        if (!check(Token.Type.LBRACE)) {
            throw error(peek(), "Expected '{' after 'try', found " + peek().describe());
        }
        Stmt.Block tryBlock = parseBlock();

        String catchVariable = null;
        Stmt.Block catchBlock = null;
        Stmt.Block finallyBlock = null;

        if (match(Token.Type.CATCH)) {
            expect(Token.Type.LPAREN, "'(' after 'catch'");
            Token varTok = expectIdent("catch variable name");
            catchVariable = varTok.text;
            expect(Token.Type.RPAREN, "')' after catch variable");
            if (!check(Token.Type.LBRACE)) {
                throw error(peek(), "Expected '{' to start catch block, found " + peek().describe());
            }
            catchBlock = parseBlock();
        }
        if (match(Token.Type.FINALLY)) {
            if (!check(Token.Type.LBRACE)) {
                throw error(peek(), "Expected '{' to start finally block, found " + peek().describe());
            }
            finallyBlock = parseBlock();
        }
        if (catchBlock == null && finallyBlock == null) {
            throw error(peek(), "Expected 'catch' or 'finally' after try block, found " + peek().describe());
        }
        return new Stmt.Try(tryBlock, catchVariable, catchBlock, finallyBlock, tryTok.line, tryTok.column);
    }

    // ------------------------------------------------------------------
    // Expressions (precedence climbing; lowest precedence at the bottom)
    // ------------------------------------------------------------------

    private Expr parseExpression() throws ScriptParseException {
        return parseAssignment();
    }

    private Expr parseAssignment() throws ScriptParseException {
        Expr left = parseConditional();
        Token op = peek();
        Expr.AssignOp assignOp;
        switch (op.type) {
            case EQ: assignOp = Expr.AssignOp.SET; break;
            case PLUSEQ: assignOp = Expr.AssignOp.ADD; break;
            case MINUSEQ: assignOp = Expr.AssignOp.SUBTRACT; break;
            case STAREQ: assignOp = Expr.AssignOp.MULTIPLY; break;
            case SLASHEQ: assignOp = Expr.AssignOp.DIVIDE; break;
            case PERCENTEQ: assignOp = Expr.AssignOp.MODULO; break;
            default: return left;
        }
        if (!isAssignable(left)) {
            throw error(op, "Invalid assignment target (expected a variable, member access, or index expression)");
        }
        advance();
        Expr right = parseAssignment();
        return new Expr.Assign(assignOp, left, right, op.line, op.column);
    }

    private Expr parseConditional() throws ScriptParseException {
        Expr condition = parseNullish();
        if (check(Token.Type.QUESTION)) {
            Token q = advance();
            Expr thenExpr = parseAssignment();
            expect(Token.Type.COLON, "':' in conditional expression");
            Expr elseExpr = parseAssignment();
            return new Expr.Conditional(condition, thenExpr, elseExpr, q.line, q.column);
        }
        return condition;
    }

    private Expr parseNullish() throws ScriptParseException {
        Expr left = parseOr();
        while (check(Token.Type.NULLISH)) {
            Token op = advance();
            Expr right = parseOr();
            left = new Expr.Binary(Expr.BinaryOp.NULLISH, left, right, op.line, op.column);
        }
        return left;
    }

    private Expr parseOr() throws ScriptParseException {
        Expr left = parseAnd();
        while (check(Token.Type.OROR)) {
            Token op = advance();
            Expr right = parseAnd();
            left = new Expr.Binary(Expr.BinaryOp.OR, left, right, op.line, op.column);
        }
        return left;
    }

    private Expr parseAnd() throws ScriptParseException {
        Expr left = parseEquality();
        while (check(Token.Type.ANDAND)) {
            Token op = advance();
            Expr right = parseEquality();
            left = new Expr.Binary(Expr.BinaryOp.AND, left, right, op.line, op.column);
        }
        return left;
    }

    private Expr parseEquality() throws ScriptParseException {
        Expr left = parseRelational();
        while (check(Token.Type.EQEQ) || check(Token.Type.NEQ)) {
            Token op = advance();
            Expr right = parseRelational();
            left = new Expr.Binary(op.type == Token.Type.EQEQ ? Expr.BinaryOp.EQUAL : Expr.BinaryOp.NOT_EQUAL,
                left, right, op.line, op.column);
        }
        return left;
    }

    private Expr parseRelational() throws ScriptParseException {
        Expr left = parseAdditive();
        while (check(Token.Type.LT) || check(Token.Type.LE) || check(Token.Type.GT) || check(Token.Type.GE)) {
            Token op = advance();
            Expr.BinaryOp binaryOp;
            switch (op.type) {
                case LT: binaryOp = Expr.BinaryOp.LESS; break;
                case LE: binaryOp = Expr.BinaryOp.LESS_EQUAL; break;
                case GT: binaryOp = Expr.BinaryOp.GREATER; break;
                default: binaryOp = Expr.BinaryOp.GREATER_EQUAL; break;
            }
            Expr right = parseAdditive();
            left = new Expr.Binary(binaryOp, left, right, op.line, op.column);
        }
        return left;
    }

    private Expr parseAdditive() throws ScriptParseException {
        Expr left = parseMultiplicative();
        while (check(Token.Type.PLUS) || check(Token.Type.MINUS)) {
            Token op = advance();
            Expr right = parseMultiplicative();
            left = new Expr.Binary(op.type == Token.Type.PLUS ? Expr.BinaryOp.ADD : Expr.BinaryOp.SUBTRACT,
                left, right, op.line, op.column);
        }
        return left;
    }

    private Expr parseMultiplicative() throws ScriptParseException {
        Expr left = parseUnary();
        while (check(Token.Type.STAR) || check(Token.Type.SLASH) || check(Token.Type.PERCENT)) {
            Token op = advance();
            Expr.BinaryOp binaryOp;
            switch (op.type) {
                case STAR: binaryOp = Expr.BinaryOp.MULTIPLY; break;
                case SLASH: binaryOp = Expr.BinaryOp.DIVIDE; break;
                default: binaryOp = Expr.BinaryOp.MODULO; break;
            }
            Expr right = parseUnary();
            left = new Expr.Binary(binaryOp, left, right, op.line, op.column);
        }
        return left;
    }

    private Expr parseUnary() throws ScriptParseException {
        Token t = peek();
        switch (t.type) {
            case MINUS: {
                advance();
                // Fold a directly negated integer literal so that -9223372036854775808 parses.
                if (check(Token.Type.INT)) {
                    Token number = advance();
                    try {
                        return new Expr.Literal(Long.parseLong("-" + number.text), t.line, t.column);
                    } catch (NumberFormatException e) {
                        throw error(number, "Integer literal '-" + number.text + "' is out of 64-bit range");
                    }
                }
                return new Expr.Unary(Expr.UnaryOp.NEGATE, parseUnary(), t.line, t.column);
            }
            case BANG:
                advance();
                return new Expr.Unary(Expr.UnaryOp.NOT, parseUnary(), t.line, t.column);
            case AWAIT:
                advance();
                return new Expr.Unary(Expr.UnaryOp.AWAIT, parseUnary(), t.line, t.column);
            case PLUSPLUS:
            case MINUSMINUS: {
                advance();
                boolean increment = t.type == Token.Type.PLUSPLUS;
                Expr operand = parseUnary();
                if (!isAssignable(operand)) {
                    throw error(t, "Invalid " + (increment ? "increment" : "decrement")
                        + " target (expected a variable, member access, or index expression)");
                }
                return new Expr.Update(increment ? Expr.UpdateOp.INCREMENT : Expr.UpdateOp.DECREMENT,
                    operand, true, t.line, t.column);
            }
            default:
                return parsePostfix();
        }
    }

    private Expr parsePostfix() throws ScriptParseException {
        Expr expr = parsePrimary();
        while (true) {
            Token t = peek();
            switch (t.type) {
                case LPAREN: {
                    advance();
                    List<Expr> arguments = new ArrayList<>();
                    if (!check(Token.Type.RPAREN)) {
                        while (true) {
                            arguments.add(parseExpression());
                            if (match(Token.Type.COMMA)) {
                                if (check(Token.Type.RPAREN)) break; // allow trailing comma in argument lists
                                continue;
                            }
                            break;
                        }
                    }
                    expect(Token.Type.RPAREN, "')' to close argument list");
                    expr = new Expr.Call(expr, arguments, expr.line, expr.column);
                    break;
                }
                case LBRACKET: {
                    advance();
                    Expr index = parseExpression();
                    expect(Token.Type.RBRACKET, "']' after index expression");
                    expr = new Expr.Index(expr, index, expr.line, expr.column);
                    break;
                }
                case DOT: {
                    advance();
                    Token name = expectName("member name after '.'");
                    expr = new Expr.Member(expr, name.text, expr.line, expr.column);
                    break;
                }
                case PLUSPLUS:
                case MINUSMINUS: {
                    advance();
                    boolean increment = t.type == Token.Type.PLUSPLUS;
                    if (!isAssignable(expr)) {
                        throw error(t, "Invalid " + (increment ? "increment" : "decrement")
                            + " target (expected a variable, member access, or index expression)");
                    }
                    expr = new Expr.Update(increment ? Expr.UpdateOp.INCREMENT : Expr.UpdateOp.DECREMENT,
                        expr, false, t.line, t.column);
                    break;
                }
                default:
                    return expr;
            }
        }
    }

    private Expr parsePrimary() throws ScriptParseException {
        Token t = peek();
        switch (t.type) {
            case INT:
                advance();
                return new Expr.Literal(parseLongLiteral(t), t.line, t.column);
            case FLOAT:
                advance();
                return new Expr.Literal(parseFloatLiteral(t), t.line, t.column);
            case STRING:
                advance();
                return new Expr.Literal(t.value, t.line, t.column);
            case TRUE:
                advance();
                return new Expr.Literal(Boolean.TRUE, t.line, t.column);
            case FALSE:
                advance();
                return new Expr.Literal(Boolean.FALSE, t.line, t.column);
            case NULL:
                advance();
                return new Expr.Literal(null, t.line, t.column);
            case IDENT:
                advance();
                return new Expr.Identifier(t.text, t.line, t.column);
            case LPAREN: {
                advance();
                Expr inner = parseExpression();
                expect(Token.Type.RPAREN, "')' to close parenthesized expression");
                return inner;
            }
            case LBRACKET:
                return parseListLiteral();
            case LBRACE:
                return parseMapLiteral();
            case RANGE:
                // `range` is a keyword for parameter ranges, but also the name of the built-in
                // range() function. In expression position it is treated as that function name.
                advance();
                return new Expr.Identifier("range", t.line, t.column);
            default:
                throw error(t, "Expected expression, found " + t.describe());
        }
    }

    private Expr.ListLiteral parseListLiteral() throws ScriptParseException {
        Token open = expect(Token.Type.LBRACKET, "'['");
        List<Expr> elements = new ArrayList<>();
        if (!check(Token.Type.RBRACKET)) {
            while (true) {
                elements.add(parseExpression());
                if (match(Token.Type.COMMA)) {
                    if (check(Token.Type.RBRACKET)) break; // trailing comma
                    continue;
                }
                break;
            }
        }
        expect(Token.Type.RBRACKET, "']' to close list literal");
        return new Expr.ListLiteral(elements, open.line, open.column);
    }

    private Expr.MapLiteral parseMapLiteral() throws ScriptParseException {
        Token open = expect(Token.Type.LBRACE, "'{'");
        List<Expr.MapLiteral.Entry> entries = new ArrayList<>();
        if (!check(Token.Type.RBRACE)) {
            while (true) {
                Token keyTok = peek();
                String key;
                if (keyTok.type == Token.Type.IDENT || KEYWORD_TYPES.contains(keyTok.type)) {
                    advance();
                    key = keyTok.text;
                } else if (keyTok.type == Token.Type.STRING) {
                    advance();
                    key = (String) keyTok.value;
                } else {
                    throw error(keyTok, "Expected a map key (identifier or string), found " + keyTok.describe());
                }
                expect(Token.Type.COLON, "':' after map key '" + key + "'");
                Expr value = parseExpression();
                entries.add(new Expr.MapLiteral.Entry(key, value, keyTok.line, keyTok.column));
                if (match(Token.Type.COMMA)) {
                    if (check(Token.Type.RBRACE)) break; // trailing comma
                    continue;
                }
                break;
            }
        }
        expect(Token.Type.RBRACE, "'}' to close map literal");
        return new Expr.MapLiteral(entries, open.line, open.column);
    }

    // ------------------------------------------------------------------
    // Constant literals for parameter defaults
    // ------------------------------------------------------------------

    private Object parseLiteral() throws ScriptParseException {
        Token t = peek();
        switch (t.type) {
            case INT:
                advance();
                return parseLongLiteral(t);
            case FLOAT:
                advance();
                return parseFloatLiteral(t);
            case STRING:
                advance();
                return t.value;
            case TRUE:
                advance();
                return Boolean.TRUE;
            case FALSE:
                advance();
                return Boolean.FALSE;
            case NULL:
                advance();
                return null;
            case MINUS: {
                advance();
                Token number = peek();
                if (number.type == Token.Type.INT) {
                    advance();
                    try {
                        return Long.parseLong("-" + number.text);
                    } catch (NumberFormatException e) {
                        throw error(number, "Integer literal '-" + number.text + "' is out of 64-bit range");
                    }
                }
                if (number.type == Token.Type.FLOAT) {
                    advance();
                    double value = Double.parseDouble("-" + number.text);
                    if (Double.isInfinite(value)) {
                        throw error(number, "Floating-point literal '-" + number.text + "' is out of range");
                    }
                    return value;
                }
                throw error(number, "Expected a number after '-' in literal, found " + number.describe());
            }
            case LBRACKET:
                return parseLiteralList();
            case LBRACE:
                throw error(t, "Map literals are not supported as parameter defaults (use a list)");
            default:
                throw error(t, "Expected a constant literal (number, string, true, false, null, or list), found " + t.describe());
        }
    }

    private ArrayList<Object> parseLiteralList() throws ScriptParseException {
        expect(Token.Type.LBRACKET, "'['");
        ArrayList<Object> list = new ArrayList<>();
        if (!check(Token.Type.RBRACKET)) {
            while (true) {
                list.add(parseLiteral());
                if (match(Token.Type.COMMA)) {
                    if (check(Token.Type.RBRACKET)) break; // trailing comma
                    continue;
                }
                break;
            }
        }
        expect(Token.Type.RBRACKET, "']' to close the list literal");
        return list;
    }

    private static final class SignedNumber {
        final Token numberToken;
        final boolean negative;
        final boolean integer;
        final long longValue;
        final double doubleValue;

        SignedNumber(Token numberToken, boolean negative, boolean integer, long longValue, double doubleValue) {
            this.numberToken = numberToken;
            this.negative = negative;
            this.integer = integer;
            this.longValue = longValue;
            this.doubleValue = doubleValue;
        }

        String text() {
            return (negative ? "-" : "") + numberToken.text;
        }

        /** Returns the value as a long when it is integral and in 64-bit range, otherwise {@code null}. */
        Long integralLong() {
            if (integer) return longValue;
            double d = doubleValue;
            if (Double.isFinite(d) && d == Math.rint(d) && d >= -0x1p63 && d < 0x1p63) return (long) d;
            return null;
        }
    }

    private SignedNumber parseSignedNumber(String what) throws ScriptParseException {
        boolean negative = false;
        Token minusTok = null;
        if (check(Token.Type.MINUS)) {
            minusTok = advance();
            negative = true;
        }
        Token number = peek();
        if (number.type == Token.Type.INT || number.type == Token.Type.FLOAT) {
            advance();
            String text = (negative ? "-" : "") + number.text;
            if (number.type == Token.Type.INT) {
                try {
                    long value = Long.parseLong(text);
                    return new SignedNumber(number, negative, true, value, (double) value);
                } catch (NumberFormatException e) {
                    throw error(number, "Integer literal '" + text + "' is out of 64-bit range");
                }
            }
            double value = Double.parseDouble(text);
            if (Double.isInfinite(value)) {
                throw error(number, "Floating-point literal '" + text + "' is out of range");
            }
            return new SignedNumber(number, negative, false, 0L, value);
        }
        if (minusTok != null) {
            throw error(number, "Expected a number after '-' in " + what + ", found " + number.describe());
        }
        throw error(number, "Expected a number in " + what + ", found " + number.describe());
    }

    private Long parseLongLiteral(Token t) throws ScriptParseException {
        try {
            return Long.parseLong(t.text);
        } catch (NumberFormatException e) {
            throw error(t, "Integer literal '" + t.text + "' is out of 64-bit range");
        }
    }

    private Double parseFloatLiteral(Token t) throws ScriptParseException {
        double value = Double.parseDouble(t.text);
        if (Double.isInfinite(value)) {
            throw error(t, "Floating-point literal '" + t.text + "' is out of range");
        }
        return value;
    }

    // ------------------------------------------------------------------
    // Token helpers
    // ------------------------------------------------------------------

    private static boolean isAssignable(Expr expr) {
        return expr instanceof Expr.Identifier || expr instanceof Expr.Member || expr instanceof Expr.Index;
    }

    private Token peek() {
        return tokens.get(Math.min(pos, tokens.size() - 1));
    }

    private Token peek(int offset) {
        return tokens.get(Math.min(pos + offset, tokens.size() - 1));
    }

    private boolean check(Token.Type type) {
        return peek().type == type;
    }

    private Token advance() {
        Token t = peek();
        if (t.type != Token.Type.EOF) pos++;
        return t;
    }

    private boolean match(Token.Type type) {
        if (!check(type)) return false;
        advance();
        return true;
    }

    private Token expect(Token.Type type, String what) throws ScriptParseException {
        Token t = peek();
        if (t.type != type) {
            throw error(t, "Expected " + what + ", found " + t.describe());
        }
        return advance();
    }

    private Token expectIdent(String what) throws ScriptParseException {
        Token t = peek();
        if (t.type != Token.Type.IDENT) {
            throw error(t, "Expected " + what + ", found " + t.describe());
        }
        return advance();
    }

    /** Like {@link #expectIdent} but also accepts keyword tokens (used for member names after '.'). */
    private Token expectName(String what) throws ScriptParseException {
        Token t = peek();
        if (t.type != Token.Type.IDENT && !KEYWORD_TYPES.contains(t.type)) {
            throw error(t, "Expected " + what + ", found " + t.describe());
        }
        return advance();
    }

    private ScriptParseException error(Token tok, String message) {
        return new ScriptParseException(message, fileName, tok.line, tok.column);
    }
}
