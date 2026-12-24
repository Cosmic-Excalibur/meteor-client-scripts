package meteordevelopment.meteorclient.systems.scripts.lang;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tree-walking interpreter for a parsed {@link ScriptProgram}.
 *
 * <p>Execution is single-threaded and blocking: host-provided functions are expected to block the
 * calling thread for waits and to call back into {@link ScriptContext#checkCancelled()} through the
 * context. The interpreter itself checks cancellation at loop back edges and before every user,
 * built-in or host function call.</p>
 *
 * <p>Error handling: runtime errors are {@link ScriptRuntimeError}s whose location and call stack are
 * attached as they propagate (once per throw site, once per user function frame). Script-level
 * {@code catch} catches runtime errors and {@code throw}n values, binding the catch variable to
 * {@link ScriptRuntimeError#value}; {@link ScriptCancelledException} bypasses {@code catch} but still
 * runs {@code finally}.</p>
 */
public final class Interpreter {
    /** Maximum number of nested user function calls before a runtime error is raised. */
    public static final int MAX_CALL_DEPTH = 256;

    private static final String TOP_LEVEL = "<top-level>";
    private static final BreakSignal BREAK = new BreakSignal();
    private static final ContinueSignal CONTINUE = new ContinueSignal();

    private final ScriptProgram program;
    private final Map<String, Object> globals;
    private final ScriptContext context;

    private final Environment globalEnv = new Environment(null);
    private Environment env = globalEnv;
    private final Deque<Frame> callStack = new ArrayDeque<>();

    public Interpreter(ScriptProgram program, Map<String, Object> hostGlobals, ScriptContext context) {
        if (program == null) throw new IllegalArgumentException("program must not be null");
        this.program = program;
        this.context = context == null ? () -> { } : context;
        this.globals = normalizeGlobals(hostGlobals);
    }

    // ------------------------------------------------------------------
    // Entry point
    // ------------------------------------------------------------------

    /**
     * Executes the top-level statements in order. Top-level functions are not called automatically.
     *
     * @throws ScriptRuntimeError when an uncaught script error occurs
     * @throws ScriptCancelledException when the script is cancelled
     */
    public void run() {
        try {
            for (Stmt statement : program.statements) {
                execStmt(statement);
            }
        } catch (ScriptRuntimeError | ScriptCancelledException e) {
            throw e;
        } catch (RuntimeException e) {
            ScriptRuntimeError wrapped = new ScriptRuntimeError("Internal script error: " + describeException(e));
            wrapped.initCause(e);
            throw wrapped;
        }
    }

    private static Map<String, Object> normalizeGlobals(Map<String, Object> hostGlobals) {
        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        if (hostGlobals == null) return result;
        for (Map.Entry<String, Object> entry : hostGlobals.entrySet()) {
            String name = entry.getKey();
            if (name == null) throw new ScriptRuntimeError("Host global names must not be null");
            try {
                result.put(name, Values.normalizeHostValue(entry.getValue()));
            } catch (ScriptRuntimeError e) {
                throw new ScriptRuntimeError("Invalid host global '" + name + "': " + e.rawMessage());
            }
        }
        return result;
    }

    // ------------------------------------------------------------------
    // Error location / call stack helpers
    // ------------------------------------------------------------------

    private String currentFunction() {
        Frame frame = callStack.peekLast();
        return frame == null ? TOP_LEVEL : frame.function;
    }

    private void checkCancelled() {
        context.checkCancelled();
    }

    private ScriptRuntimeError error(String message) {
        return new ScriptRuntimeError(message);
    }

    /** Creates an error whose location is already fixed at the given position. */
    private ScriptRuntimeError errorAt(String message, int line, int column) {
        ScriptRuntimeError e = new ScriptRuntimeError(message);
        e.setLocation(program.fileName, line, column, currentFunction());
        return e;
    }

    /** Error for assigning to a name that is not a declared variable (function, host global, built-in, unknown). */
    private ScriptRuntimeError assignTargetError(String name, int line, int column) {
        if (program.functions.containsKey(name)) {
            return errorAt("Cannot assign to function '" + name + "' (functions are not first-class values)", line, column);
        }
        if (globals.containsKey(name)) {
            return errorAt("Cannot assign to host global '" + name + "' (use a 'let' variable instead)", line, column);
        }
        if (Builtins.isBuiltin(name)) {
            return errorAt("Cannot assign to built-in function '" + name + "' (functions are not first-class values)", line, column);
        }
        return errorAt("Undefined variable '" + name + "'", line, column);
    }

    private void attachLocation(ScriptRuntimeError e, Expr expr) {
        attachLocation(e, expr.line, expr.column);
    }

    private void attachLocation(ScriptRuntimeError e, Stmt stmt) {
        attachLocation(e, stmt.line, stmt.column);
    }

    private void attachLocation(ScriptRuntimeError e, int line, int column) {
        if (!e.hasLocation()) e.setLocation(program.fileName, line, column, currentFunction());
    }

    /**
     * Attaches one caller frame for an error leaving a user function. Called exactly once per exited
     * function invocation, so frames are never duplicated.
     */
    private void attachCallFrame(ScriptRuntimeError e, String calleeName, Expr.Call call) {
        if (!e.hasLocation()) {
            e.setLocation(program.fileName, call.line, call.column, calleeName);
        }
        e.addCallFrame(currentFunction(), call.line, call.column);
    }

    private static String describeException(Throwable e) {
        String message = e.getMessage();
        if (message == null || message.isEmpty()) return e.toString();
        return e.getClass().getSimpleName() + ": " + message;
    }

    // ------------------------------------------------------------------
    // Statements
    // ------------------------------------------------------------------

    private void execStmt(Stmt stmt) {
        try {
            execStmtImpl(stmt);
        } catch (ScriptRuntimeError e) {
            attachLocation(e, stmt);
            throw e;
        }
    }

    private void execStmtImpl(Stmt stmt) {
        if (stmt instanceof Stmt.Block block) {
            execBlock(block);
        } else if (stmt instanceof Stmt.Let let) {
            execLet(let);
        } else if (stmt instanceof Stmt.If ifStmt) {
            execIf(ifStmt);
        } else if (stmt instanceof Stmt.While whileStmt) {
            execWhile(whileStmt);
        } else if (stmt instanceof Stmt.For forStmt) {
            execFor(forStmt);
        } else if (stmt instanceof Stmt.ForIn forIn) {
            execForIn(forIn);
        } else if (stmt instanceof Stmt.Switch switchStmt) {
            execSwitch(switchStmt);
        } else if (stmt instanceof Stmt.Break) {
            throw BREAK;
        } else if (stmt instanceof Stmt.Continue) {
            throw CONTINUE;
        } else if (stmt instanceof Stmt.Return returnStmt) {
            Object value = returnStmt.value == null ? null : evalValue(returnStmt.value);
            throw new ReturnSignal(value);
        } else if (stmt instanceof Stmt.Throw throwStmt) {
            Object value = evalValue(throwStmt.value);
            throw new ScriptRuntimeError(value, Values.display(value));
        } else if (stmt instanceof Stmt.Try tryStmt) {
            execTry(tryStmt);
        } else if (stmt instanceof Stmt.ExprStmt exprStmt) {
            evalValue(exprStmt.expression);
        } else if (stmt instanceof Stmt.Empty) {
            // nothing
        } else {
            throw new IllegalStateException("Unknown statement node: " + stmt.getClass().getName());
        }
    }

    private void execBlock(Stmt.Block block) {
        Environment previous = env;
        env = new Environment(previous);
        try {
            for (Stmt statement : block.statements) execStmt(statement);
        } finally {
            env = previous;
        }
    }

    private void execLet(Stmt.Let let) {
        if (env.hasLocal(let.name)) {
            throw error("Variable '" + let.name + "' is already declared in this scope");
        }
        Object value = let.init == null ? null : evalValue(let.init);
        env.define(let.name, value);
    }

    private void execIf(Stmt.If ifStmt) {
        if (Values.truthy(evalValue(ifStmt.condition))) {
            execBody(ifStmt.thenBranch);
        } else if (ifStmt.elseBranch != null) {
            execBody(ifStmt.elseBranch);
        }
    }

    /**
     * Executes an if/loop body. Blocks introduce their own scope; a single-statement body is also
     * run in a child scope so that a {@code let} in it cannot leak into (or be redeclared by) the
     * enclosing scope on the next loop iteration.
     */
    private void execBody(Stmt body) {
        if (body instanceof Stmt.Block) {
            execStmt(body);
            return;
        }
        Environment previous = env;
        env = new Environment(previous);
        try {
            execStmt(body);
        } finally {
            env = previous;
        }
    }

    private void execWhile(Stmt.While whileStmt) {
        while (true) {
            checkCancelled(); // loop head / back edge
            if (!Values.truthy(evalValue(whileStmt.condition))) break;
            try {
                execBody(whileStmt.body);
            } catch (BreakSignal ignored) {
                break;
            } catch (ContinueSignal ignored) {
                // next iteration
            }
        }
    }

    private void execFor(Stmt.For forStmt) {
        Environment previous = env;
        env = new Environment(previous);
        try {
            if (forStmt.init != null) execStmt(forStmt.init);
            while (true) {
                checkCancelled(); // loop head / back edge
                if (forStmt.condition != null && !Values.truthy(evalValue(forStmt.condition))) break;
                try {
                    execBody(forStmt.body);
                } catch (BreakSignal ignored) {
                    break;
                } catch (ContinueSignal ignored) {
                    // continue runs the update expression, then re-checks the condition
                }
                if (forStmt.update != null) evalValue(forStmt.update);
            }
        } finally {
            env = previous;
        }
    }

    private void execForIn(Stmt.ForIn forIn) {
        Object iterable = evalValue(forIn.iterable);
        ArrayList<Object> items = Values.iterableSnapshot(iterable); // snapshot for safe mutation during iteration

        Environment previous = env;
        Environment loopEnv = new Environment(previous);
        env = loopEnv;
        try {
            loopEnv.define(forIn.variable, null);
            for (Object item : items) {
                checkCancelled(); // loop head / back edge
                loopEnv.assign(forIn.variable, item);
                try {
                    execBody(forIn.body);
                } catch (BreakSignal ignored) {
                    break;
                } catch (ContinueSignal ignored) {
                    // next element
                }
            }
        } finally {
            env = previous;
        }
    }

    private void execSwitch(Stmt.Switch switchStmt) {
        Object subject = evalValue(switchStmt.subject);

        int defaultIndex = -1;
        int matchIndex = -1;
        for (int i = 0; i < switchStmt.cases.size(); i++) {
            Stmt.Switch.Case c = switchStmt.cases.get(i);
            if (c.label == null) {
                if (defaultIndex < 0) defaultIndex = i;
                continue;
            }
            Object labelValue = evalValue(c.label);
            if (Values.equalsValue(subject, labelValue)) {
                matchIndex = i;
                break; // later case expressions are not evaluated once a match is found
            }
        }

        int start = matchIndex >= 0 ? matchIndex : defaultIndex;
        if (start < 0) return;

        Environment previous = env;
        env = new Environment(previous); // all case bodies share the switch's scope
        try {
            for (int i = start; i < switchStmt.cases.size(); i++) {
                for (Stmt statement : switchStmt.cases.get(i).statements) execStmt(statement);
            }
        } catch (BreakSignal ignored) {
            // break exits the switch; continue propagates to the enclosing loop
        } finally {
            env = previous;
        }
    }

    private void execTry(Stmt.Try tryStmt) {
        Throwable pending = null;
        try {
            try {
                execStmt(tryStmt.tryBlock);
            } catch (ScriptCancelledException | ReturnSignal | BreakSignal | ContinueSignal e) {
                pending = e; // never caught by script catch, but finally must run
            } catch (ScriptRuntimeError e) {
                pending = tryStmt.catchBlock != null ? runCatch(tryStmt, e) : e;
            } catch (RuntimeException e) {
                if (tryStmt.catchBlock != null) {
                    ScriptRuntimeError wrapped = new ScriptRuntimeError(describeException(e));
                    pending = runCatch(tryStmt, wrapped);
                } else {
                    pending = e;
                }
            } catch (Error e) {
                pending = e;
            }
        } finally {
            if (tryStmt.finallyBlock != null) {
                try {
                    execStmt(tryStmt.finallyBlock);
                } catch (RuntimeException e) {
                    pending = e; // an abrupt finally overrides the pending completion
                } catch (Error e) {
                    pending = e;
                }
            }
        }
        if (pending != null) rethrow(pending);
    }

    /** Runs a catch block and returns its abrupt completion (or {@code null} on normal completion). */
    private RuntimeException runCatch(Stmt.Try tryStmt, ScriptRuntimeError error) {
        Environment previous = env;
        Environment catchEnv = new Environment(previous);
        catchEnv.define(tryStmt.catchVariable, error.value);
        env = catchEnv;
        try {
            execStmt(tryStmt.catchBlock);
            return null;
        } catch (RuntimeException e) {
            return e;
        } finally {
            env = previous;
        }
    }

    private static void rethrow(Throwable t) {
        if (t instanceof RuntimeException runtime) throw runtime;
        if (t instanceof Error error) throw error;
        throw new RuntimeException(t);
    }

    // ------------------------------------------------------------------
    // Expressions
    // ------------------------------------------------------------------

    /** Evaluates an expression and attaches the throw location if an error is raised inside it. */
    private Object eval(Expr expr) {
        try {
            return evalImpl(expr);
        } catch (ScriptRuntimeError e) {
            attachLocation(e, expr);
            throw e;
        }
    }

    /** Evaluates an expression that must produce a value (function references are rejected). */
    private Object evalValue(Expr expr) {
        Object value = eval(expr);
        if (value instanceof FunctionRef ref) {
            throw errorAt("Function '" + ref.name + "' cannot be used as a value (functions are not first-class values)",
                expr.line, expr.column);
        }
        if (value instanceof BuiltinRef ref) {
            throw errorAt("Function '" + ref.name + "' cannot be used as a value (functions are not first-class values)",
                expr.line, expr.column);
        }
        return value;
    }

    private Object evalImpl(Expr expr) {
        if (expr instanceof Expr.Literal literal) {
            return literal.value;
        }
        if (expr instanceof Expr.Identifier id) {
            return evalIdentifier(id.name);
        }
        if (expr instanceof Expr.ListLiteral listLiteral) {
            ArrayList<Object> list = new ArrayList<>(listLiteral.elements.size());
            for (Expr element : listLiteral.elements) list.add(evalValue(element));
            return list;
        }
        if (expr instanceof Expr.MapLiteral mapLiteral) {
            LinkedHashMap<String, Object> map = new LinkedHashMap<>();
            for (Expr.MapLiteral.Entry entry : mapLiteral.entries) {
                map.put(entry.key, evalValue(entry.value));
            }
            return map;
        }
        if (expr instanceof Expr.Unary unary) {
            return evalUnary(unary);
        }
        if (expr instanceof Expr.Binary binary) {
            return evalBinary(binary);
        }
        if (expr instanceof Expr.Conditional conditional) {
            if (Values.truthy(evalValue(conditional.condition))) return evalValue(conditional.thenExpr);
            return evalValue(conditional.elseExpr);
        }
        if (expr instanceof Expr.Assign assign) {
            return evalAssign(assign);
        }
        if (expr instanceof Expr.Update update) {
            return evalUpdateTarget(update.target, update.op == Expr.UpdateOp.INCREMENT, update.prefix);
        }
        if (expr instanceof Expr.Call call) {
            return evalCall(call);
        }
        if (expr instanceof Expr.Member member) {
            Object object = evalValue(member.object);
            return getMemberValue(object, member.name);
        }
        if (expr instanceof Expr.Index index) {
            Object object = evalValue(index.object);
            Object key = evalValue(index.index);
            return getIndexValue(object, key);
        }
        throw new IllegalStateException("Unknown expression node: " + expr.getClass().getName());
    }

    private Object evalIdentifier(String name) {
        if (env.isDefined(name)) return env.get(name);
        FunctionDecl function = program.functions.get(name);
        if (function != null) return new FunctionRef(function);
        if (globals.containsKey(name)) return globals.get(name);
        if (Builtins.isBuiltin(name)) return new BuiltinRef(name);
        throw error("Undefined variable '" + name + "'");
    }

    private Object evalUnary(Expr.Unary unary) {
        switch (unary.op) {
            case NEGATE:
                return Values.negate(evalValue(unary.operand));
            case NOT:
                return !Values.truthy(evalValue(unary.operand));
            case AWAIT:
                // async/await are readability markers only; awaiting just evaluates the operand.
                return evalValue(unary.operand);
            case PRE_INCREMENT:
                return evalUpdateTarget(unary.operand, true, true);
            case PRE_DECREMENT:
                return evalUpdateTarget(unary.operand, false, true);
            default:
                throw new IllegalStateException("Unknown unary operator: " + unary.op);
        }
    }

    private Object evalBinary(Expr.Binary binary) {
        switch (binary.op) {
            case ADD: {
                Object left = evalValue(binary.left);
                Object right = evalValue(binary.right);
                return Values.add(left, right);
            }
            case SUBTRACT: {
                Object left = evalValue(binary.left);
                Object right = evalValue(binary.right);
                return Values.subtract(left, right);
            }
            case MULTIPLY: {
                Object left = evalValue(binary.left);
                Object right = evalValue(binary.right);
                return Values.multiply(left, right);
            }
            case DIVIDE: {
                Object left = evalValue(binary.left);
                Object right = evalValue(binary.right);
                return Values.divide(left, right);
            }
            case MODULO: {
                Object left = evalValue(binary.left);
                Object right = evalValue(binary.right);
                return Values.modulo(left, right);
            }
            case LESS:
            case LESS_EQUAL:
            case GREATER:
            case GREATER_EQUAL: {
                Object left = evalValue(binary.left);
                Object right = evalValue(binary.right);
                String op = relationalSymbol(binary.op);
                int cmp = Values.compareValues(left, right, op);
                if (cmp == 2) return Boolean.FALSE; // unordered (NaN)
                switch (binary.op) {
                    case LESS: return cmp < 0;
                    case LESS_EQUAL: return cmp <= 0;
                    case GREATER: return cmp > 0;
                    default: return cmp >= 0;
                }
            }
            case EQUAL: {
                Object left = evalValue(binary.left);
                Object right = evalValue(binary.right);
                return Values.equalsValue(left, right);
            }
            case NOT_EQUAL: {
                Object left = evalValue(binary.left);
                Object right = evalValue(binary.right);
                return !Values.equalsValue(left, right);
            }
            case AND: {
                Object left = evalValue(binary.left);
                if (!Values.truthy(left)) return Boolean.FALSE;
                return Values.truthy(evalValue(binary.right));
            }
            case OR: {
                Object left = evalValue(binary.left);
                if (Values.truthy(left)) return Boolean.TRUE;
                return Values.truthy(evalValue(binary.right));
            }
            case NULLISH: {
                Object left = evalValue(binary.left);
                if (left != null) return left;
                return evalValue(binary.right);
            }
            default:
                throw new IllegalStateException("Unknown binary operator: " + binary.op);
        }
    }

    private static String relationalSymbol(Expr.BinaryOp op) {
        switch (op) {
            case LESS: return "<";
            case LESS_EQUAL: return "<=";
            case GREATER: return ">";
            case GREATER_EQUAL: return ">=";
            default: return String.valueOf(op);
        }
    }

    private Object evalAssign(Expr.Assign assign) {
        Expr target = assign.target;
        if (assign.op == Expr.AssignOp.SET) {
            if (target instanceof Expr.Identifier id) {
                Object value = evalValue(assign.value);
                if (!env.assign(id.name, value)) {
                    throw assignTargetError(id.name, id.line, id.column);
                }
                return value;
            }
            if (target instanceof Expr.Member member) {
                Object object = evalValue(member.object);
                Object value = evalValue(assign.value);
                setMemberValue(object, member.name, value);
                return value;
            }
            if (target instanceof Expr.Index index) {
                Object object = evalValue(index.object);
                Object key = evalValue(index.index);
                Object value = evalValue(assign.value);
                setIndexValue(object, key, value);
                return value;
            }
            throw error("Invalid assignment target");
        }

        if (target instanceof Expr.Identifier id) {
            if (!env.isDefined(id.name)) {
                throw assignTargetError(id.name, id.line, id.column);
            }
            Object oldValue = env.get(id.name);
            Object right = evalValue(assign.value);
            Object result = applyCompound(assign.op, oldValue, right);
            env.assign(id.name, result);
            return result;
        }
        if (target instanceof Expr.Member member) {
            Object object = evalValue(member.object);
            Object oldValue = getMemberValue(object, member.name);
            Object right = evalValue(assign.value);
            Object result = applyCompound(assign.op, oldValue, right);
            setMemberValue(object, member.name, result);
            return result;
        }
        if (target instanceof Expr.Index index) {
            Object object = evalValue(index.object);
            Object key = evalValue(index.index);
            Object oldValue = getIndexValue(object, key);
            Object right = evalValue(assign.value);
            Object result = applyCompound(assign.op, oldValue, right);
            setIndexValue(object, key, result);
            return result;
        }
        throw error("Invalid assignment target");
    }

    private Object applyCompound(Expr.AssignOp op, Object oldValue, Object right) {
        if (op == Expr.AssignOp.ADD) {
            if (oldValue instanceof List<?> oldList && right instanceof List<?> rightList) {
                // list += list appends in place (unlike list + list, which creates a new list).
                @SuppressWarnings("unchecked")
                List<Object> target = (List<Object>) oldList;
                target.addAll(rightList);
                return target;
            }
            return Values.add(oldValue, right);
        }
        switch (op) {
            case SUBTRACT: return Values.subtract(oldValue, right);
            case MULTIPLY: return Values.multiply(oldValue, right);
            case DIVIDE: return Values.divide(oldValue, right);
            case MODULO: return Values.modulo(oldValue, right);
            default: throw new IllegalStateException("Unexpected compound assignment operator: " + op);
        }
    }

    private Object evalUpdateTarget(Expr target, boolean increment, boolean prefix) {
        if (target instanceof Expr.Identifier id) {
            if (!env.isDefined(id.name)) {
                throw assignTargetError(id.name, id.line, id.column);
            }
            Object oldValue = env.get(id.name);
            Object newValue = Values.step(oldValue, increment);
            env.assign(id.name, newValue);
            return prefix ? newValue : oldValue;
        }
        if (target instanceof Expr.Member member) {
            Object object = evalValue(member.object);
            Object oldValue = getMemberValue(object, member.name);
            Object newValue = Values.step(oldValue, increment);
            setMemberValue(object, member.name, newValue);
            return prefix ? newValue : oldValue;
        }
        if (target instanceof Expr.Index index) {
            Object object = evalValue(index.object);
            Object key = evalValue(index.index);
            Object oldValue = getIndexValue(object, key);
            Object newValue = Values.step(oldValue, increment);
            setIndexValue(object, key, newValue);
            return prefix ? newValue : oldValue;
        }
        throw error("Invalid increment/decrement target");
    }

    // ------------------------------------------------------------------
    // Calls
    // ------------------------------------------------------------------

    private ArrayList<Object> evalArguments(Expr.Call call) {
        ArrayList<Object> args = new ArrayList<>(call.arguments.size());
        for (Expr argument : call.arguments) args.add(evalValue(argument));
        return args;
    }

    private Object evalCall(Expr.Call call) {
        Expr callee = call.callee;
        if (callee instanceof Expr.Identifier id) {
            return callIdentifier(id.name, call);
        }
        if (callee instanceof Expr.Member member) {
            Object object = evalValue(member.object);
            return callMember(object, member.name, call);
        }
        Object target = evalValue(callee);
        return callValue(target, call, null);
    }

    private Object callIdentifier(String name, Expr.Call call) {
        if (env.isDefined(name)) {
            return callValue(env.get(name), call, "'" + name + "'");
        }
        FunctionDecl function = program.functions.get(name);
        if (function != null) {
            return invokeUser(function, call);
        }
        if (globals.containsKey(name)) {
            return callValue(globals.get(name), call, "'" + name + "'");
        }
        if (Builtins.isBuiltin(name)) {
            return invokeBuiltin(name, call);
        }
        throw error("Undefined function '" + name + "'");
    }

    private Object callValue(Object value, Expr.Call call, String description) {
        if (value instanceof ScriptNativeFunction function) {
            checkCancelled();
            List<Object> args = evalArguments(call);
            checkCancelled();
            return invokeNative(function, args);
        }
        if (value instanceof FunctionRef ref) {
            return invokeUser(ref.decl, call);
        }
        if (value instanceof BuiltinRef ref) {
            return invokeBuiltin(ref.name, call);
        }
        String what = description == null ? "value" : description;
        throw error("Cannot call " + what + ": it is not a function (got " + Values.typeName(value) + ")");
    }

    private Object invokeBuiltin(String name, Expr.Call call) {
        Builtins.checkArity(name, call.arguments.size());
        checkCancelled();
        if (Builtins.isTypeof(name)) {
            // typeof() may inspect function names even though functions are not first-class values.
            Object value = eval(call.arguments.get(0));
            return Values.typeName(value);
        }
        List<Object> args = evalArguments(call);
        checkCancelled();
        return Builtins.call(name, args);
    }

    private Object invokeUser(FunctionDecl function, Expr.Call call) {
        checkCancelled();
        if (callStack.size() >= MAX_CALL_DEPTH) {
            throw error("Maximum call depth (" + MAX_CALL_DEPTH + ") exceeded while calling '" + function.name + "'");
        }
        List<Object> args = evalArguments(call);
        callStack.addLast(new Frame(function.name, call.line, call.column));
        try {
            Object result = executeFunction(function, args);
            callStack.removeLast();
            return result;
        } catch (ScriptRuntimeError e) {
            callStack.removeLast();
            attachCallFrame(e, function.name, call);
            throw e;
        } catch (RuntimeException e) {
            callStack.removeLast();
            throw e;
        } catch (Error e) {
            callStack.removeLast();
            throw e;
        }
    }

    private Object executeFunction(FunctionDecl function, List<Object> args) {
        Environment previous = env;
        // Functions are lexically scoped to the top-level environment (no closures).
        Environment functionEnv = new Environment(globalEnv);
        for (int i = 0; i < function.params.size(); i++) {
            functionEnv.define(function.params.get(i), i < args.size() ? args.get(i) : null);
        }
        env = functionEnv;
        try {
            execStmt(function.body);
            return null;
        } catch (ReturnSignal signal) {
            return signal.value;
        } finally {
            env = previous;
        }
    }

    private Object invokeNative(ScriptNativeFunction function, List<Object> args) {
        ArrayList<Object> normalized = new ArrayList<>(args.size());
        for (Object arg : args) normalized.add(Values.normalizeForHost(arg));
        Object result;
        try {
            result = function.call(normalized, context);
        } catch (ScriptRuntimeError | ScriptCancelledException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ScriptRuntimeError("Host function error: " + describeException(e));
        }
        // A host function may have mutated a list/map argument with plain Java values (for example
        // Integer or an immutable List). Re-normalise container arguments in place so scripts never
        // observe non-canonical values.
        for (Object arg : normalized) {
            if (arg instanceof ArrayList || arg instanceof LinkedHashMap) {
                Values.normalizeHostValue(arg);
            }
        }
        return Values.normalizeHostValue(result);
    }

    private Object callMember(Object object, String name, Expr.Call call) {
        if (object instanceof String s) {
            return invokeBuiltinMethod("string", s, name, call);
        }
        if (object instanceof List<?> list) {
            return invokeBuiltinMethod("list", list, name, call);
        }
        if (object instanceof Map<?, ?> map) {
            if (BuiltinMethods.isMapMethod(name)) {
                return invokeBuiltinMethod("map", map, name, call);
            }
            return callValue(map.get(name), call, "member '" + name + "'");
        }
        if (object instanceof ScriptHostValue host) {
            checkCancelled();
            Object member = hostGetMember(host, name);
            if (!(member instanceof ScriptNativeFunction function)) {
                throw error("Member '" + name + "' of " + Values.typeName(host) + " is not callable (got " + Values.typeName(member) + ")");
            }
            List<Object> args = evalArguments(call);
            checkCancelled();
            return invokeNative(function, args);
        }
        throw error("Cannot call method '" + name + "' on " + Values.typeName(object));
    }

    private Object invokeBuiltinMethod(String kind, Object receiver, String name, Expr.Call call) {
        int[] arity = BuiltinMethods.arity(kind, name);
        if (arity == null) throw error("Unknown " + kind + " method '" + name + "'");
        BuiltinMethods.checkArity(kind + "." + name + "()", call.arguments.size(), arity);
        checkCancelled();
        List<Object> args = evalArguments(call);
        checkCancelled();
        return BuiltinMethods.invoke(kind, receiver, name, args);
    }

    /** Called when a bound method obtained via member access (for example {@code let f = s.substring}) is invoked. */
    private Object invokeBoundMethod(String kind, Object receiver, String name, List<Object> args) {
        int[] arity = BuiltinMethods.arity(kind, name);
        if (arity == null) throw error("Unknown " + kind + " method '" + name + "'");
        BuiltinMethods.checkArity(kind + "." + name + "()", args.size(), arity);
        return BuiltinMethods.invoke(kind, receiver, name, args);
    }

    // ------------------------------------------------------------------
    // Members and indices
    // ------------------------------------------------------------------

    private Object getMemberValue(Object object, String name) {
        if (object instanceof String s) {
            if (name.equals("length")) return (long) s.length();
            if (BuiltinMethods.isStringMethod(name)) return new BoundMethod(this, "string", s, name);
            throw error("Unknown member '" + name + "' on string (available: " + BuiltinMethods.methodNames("string") + ")");
        }
        if (object instanceof List<?> list) {
            if (name.equals("length") || name.equals("size")) return (long) list.size();
            if (BuiltinMethods.isListMethod(name)) return new BoundMethod(this, "list", list, name);
            throw error("Unknown member '" + name + "' on list (available: " + BuiltinMethods.methodNames("list") + ")");
        }
        if (object instanceof Map<?, ?> map) {
            if (name.equals("size")) return (long) map.size();
            if (BuiltinMethods.isMapMethod(name)) return new BoundMethod(this, "map", map, name);
            return map.get(name); // missing keys read as null
        }
        if (object instanceof ScriptHostValue host) {
            return hostGetMember(host, name);
        }
        if (object == null) {
            throw error("Cannot read member '" + name + "' of null");
        }
        throw error("Cannot read member '" + name + "' of " + Values.typeName(object));
    }

    private void setMemberValue(Object object, String name, Object value) {
        if (object instanceof Map<?, ?> map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> target = (Map<String, Object>) map;
            target.put(name, value);
            return;
        }
        if (object instanceof ScriptHostValue host) {
            hostSetMember(host, name, value);
            return;
        }
        if (object == null) {
            throw error("Cannot set member '" + name + "' of null");
        }
        if (object instanceof List) {
            throw error("Cannot assign to member '" + name + "' of list (use list[index] = value)");
        }
        throw error("Cannot assign to member '" + name + "' of " + Values.typeName(object));
    }

    private Object getIndexValue(Object object, Object key) {
        if (object instanceof List<?> list) {
            int index = Values.normalizeIndex(key, list.size(), "List");
            return list.get(index);
        }
        if (object instanceof String s) {
            int index = Values.normalizeIndex(key, s.length(), "String");
            return String.valueOf(s.charAt(index));
        }
        if (object instanceof Map<?, ?> map) {
            if (!(key instanceof String keyString)) {
                throw error("Map key must be a string, got " + Values.typeName(key));
            }
            return map.get(keyString);
        }
        if (object instanceof ScriptHostValue host) {
            return hostGetIndex(host, key);
        }
        if (object == null) {
            throw error("Cannot index null");
        }
        throw error("Cannot index value of type " + Values.typeName(object) + " with " + Values.typeName(key));
    }

    private void setIndexValue(Object object, Object key, Object value) {
        if (object instanceof List<?> list) {
            int index = Values.normalizeIndex(key, list.size(), "List");
            @SuppressWarnings("unchecked")
            List<Object> target = (List<Object>) list;
            target.set(index, value);
            return;
        }
        if (object instanceof Map<?, ?> map) {
            if (!(key instanceof String keyString)) {
                throw error("Map key must be a string, got " + Values.typeName(key));
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> target = (Map<String, Object>) map;
            target.put(keyString, value);
            return;
        }
        if (object instanceof String) {
            throw error("Cannot assign to a string index: strings are immutable");
        }
        if (object instanceof ScriptHostValue host) {
            hostSetIndex(host, key, value);
            return;
        }
        if (object == null) {
            throw error("Cannot assign to an index of null");
        }
        throw error("Cannot assign to an index of " + Values.typeName(object));
    }

    // ------------------------------------------------------------------
    // Host object bridges
    // ------------------------------------------------------------------

    private Object hostGetMember(ScriptHostValue host, String name) {
        Object value;
        try {
            value = host.getMember(name, context);
        } catch (ScriptRuntimeError | ScriptCancelledException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ScriptRuntimeError("Host error while reading member '" + name + "' of "
                + Values.typeName(host) + ": " + describeException(e));
        }
        return Values.normalizeHostValue(value);
    }

    private void hostSetMember(ScriptHostValue host, String name, Object value) {
        Object normalized = Values.normalizeForHost(value);
        try {
            host.setMember(name, normalized, context);
        } catch (ScriptRuntimeError | ScriptCancelledException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ScriptRuntimeError("Host error while setting member '" + name + "' of "
                + Values.typeName(host) + ": " + describeException(e));
        }
    }

    private Object hostGetIndex(ScriptHostValue host, Object key) {
        Object normalizedKey = Values.normalizeForHost(key);
        Object value;
        try {
            value = host.getIndex(normalizedKey, context);
        } catch (ScriptRuntimeError | ScriptCancelledException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ScriptRuntimeError("Host error while reading an index of "
                + Values.typeName(host) + ": " + describeException(e));
        }
        return Values.normalizeHostValue(value);
    }

    private void hostSetIndex(ScriptHostValue host, Object key, Object value) {
        Object normalizedKey = Values.normalizeForHost(key);
        Object normalizedValue = Values.normalizeForHost(value);
        try {
            host.setIndex(normalizedKey, normalizedValue, context);
        } catch (ScriptRuntimeError | ScriptCancelledException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ScriptRuntimeError("Host error while setting an index of "
                + Values.typeName(host) + ": " + describeException(e));
        }
    }

    // ------------------------------------------------------------------
    // Internal helper types
    // ------------------------------------------------------------------

    private static final class Frame {
        final String function;
        final int line;
        final int column;

        Frame(String function, int line, int column) {
            this.function = function;
            this.line = line;
            this.column = column;
        }
    }

    /** A bound built-in method obtained through member access, e.g. {@code let f = list.get; f(0)}. */
    private static final class BoundMethod implements ScriptNativeFunction {
        private final Interpreter interpreter;
        private final String kind;
        private final Object receiver;
        private final String name;

        BoundMethod(Interpreter interpreter, String kind, Object receiver, String name) {
            this.interpreter = interpreter;
            this.kind = kind;
            this.receiver = receiver;
            this.name = name;
        }

        @Override
        public Object call(List<Object> args, ScriptContext ctx) {
            return interpreter.invokeBoundMethod(kind, receiver, name, args);
        }
    }

    /** Internal control-flow signals; they never carry stack traces. */
    @SuppressWarnings("serial")
    private static final class BreakSignal extends RuntimeException {
        BreakSignal() {
            super(null, null, false, false);
        }
    }

    @SuppressWarnings("serial")
    private static final class ContinueSignal extends RuntimeException {
        ContinueSignal() {
            super(null, null, false, false);
        }
    }

    @SuppressWarnings("serial")
    private static final class ReturnSignal extends RuntimeException {
        final Object value;

        ReturnSignal(Object value) {
            super(null, null, false, false);
            this.value = value;
        }
    }
}
