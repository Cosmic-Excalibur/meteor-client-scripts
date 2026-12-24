package meteordevelopment.meteorclient.systems.scripts.lang;

import java.util.List;

/**
 * Expression AST nodes. Every node carries a 1-based source position used for runtime error
 * locations: for calls/member/index expressions the position of the base expression, for operators
 * the position of the operator token.
 */
public abstract class Expr {
    public final int line;
    public final int column;

    protected Expr(int line, int column) {
        this.line = line;
        this.column = column;
    }

    /** A constant literal: {@link Long}, {@link Double}, {@link Boolean}, {@link String} or {@code null}. */
    public static final class Literal extends Expr {
        public final Object value;

        public Literal(Object value, int line, int column) {
            super(line, column);
            this.value = value;
        }
    }

    /** List literal {@code [a, b, ...]}; evaluated to a fresh mutable list each time. */
    public static final class ListLiteral extends Expr {
        public final List<Expr> elements;

        public ListLiteral(List<Expr> elements, int line, int column) {
            super(line, column);
            this.elements = List.copyOf(elements);
        }
    }

    /** Map literal {@code {a: 1, "b": 2}}; evaluated to a fresh mutable map each time. */
    public static final class MapLiteral extends Expr {
        public final List<Entry> entries;

        public MapLiteral(List<Entry> entries, int line, int column) {
            super(line, column);
            this.entries = List.copyOf(entries);
        }

        public static final class Entry {
            public final String key;
            public final Expr value;
            public final int line;
            public final int column;

            public Entry(String key, Expr value, int line, int column) {
                this.key = key;
                this.value = value;
                this.line = line;
                this.column = column;
            }
        }
    }

    /** A variable or function-name reference. */
    public static final class Identifier extends Expr {
        public final String name;

        public Identifier(String name, int line, int column) {
            super(line, column);
            this.name = name;
        }
    }

    public enum UnaryOp {
        NEGATE, NOT, AWAIT, PRE_INCREMENT, PRE_DECREMENT
    }

    public static final class Unary extends Expr {
        public final UnaryOp op;
        public final Expr operand;

        public Unary(UnaryOp op, Expr operand, int line, int column) {
            super(line, column);
            this.op = op;
            this.operand = operand;
        }
    }

    public enum BinaryOp {
        ADD, SUBTRACT, MULTIPLY, DIVIDE, MODULO,
        LESS, LESS_EQUAL, GREATER, GREATER_EQUAL,
        EQUAL, NOT_EQUAL,
        AND, OR, NULLISH
    }

    public static final class Binary extends Expr {
        public final BinaryOp op;
        public final Expr left;
        public final Expr right;

        public Binary(BinaryOp op, Expr left, Expr right, int line, int column) {
            super(line, column);
            this.op = op;
            this.left = left;
            this.right = right;
        }
    }

    /** Ternary {@code condition ? thenExpr : elseExpr}. */
    public static final class Conditional extends Expr {
        public final Expr condition;
        public final Expr thenExpr;
        public final Expr elseExpr;

        public Conditional(Expr condition, Expr thenExpr, Expr elseExpr, int line, int column) {
            super(line, column);
            this.condition = condition;
            this.thenExpr = thenExpr;
            this.elseExpr = elseExpr;
        }
    }

    public enum AssignOp {
        SET, ADD, SUBTRACT, MULTIPLY, DIVIDE, MODULO
    }

    /** Assignment or compound assignment; {@code target} is always a variable, member or index. */
    public static final class Assign extends Expr {
        public final AssignOp op;
        public final Expr target;
        public final Expr value;

        public Assign(AssignOp op, Expr target, Expr value, int line, int column) {
            super(line, column);
            this.op = op;
            this.target = target;
            this.value = value;
        }
    }

    public enum UpdateOp {
        INCREMENT, DECREMENT
    }

    /** Prefix or postfix {@code ++}/{@code --}; {@code target} is always a variable, member or index. */
    public static final class Update extends Expr {
        public final UpdateOp op;
        public final Expr target;
        public final boolean prefix;

        public Update(UpdateOp op, Expr target, boolean prefix, int line, int column) {
            super(line, column);
            this.op = op;
            this.target = target;
            this.prefix = prefix;
        }
    }

    /** Call expression {@code callee(arguments...)}. */
    public static final class Call extends Expr {
        public final Expr callee;
        public final List<Expr> arguments;

        public Call(Expr callee, List<Expr> arguments, int line, int column) {
            super(line, column);
            this.callee = callee;
            this.arguments = List.copyOf(arguments);
        }
    }

    /** Member access {@code object.name}. */
    public static final class Member extends Expr {
        public final Expr object;
        public final String name;

        public Member(Expr object, String name, int line, int column) {
            super(line, column);
            this.object = object;
            this.name = name;
        }
    }

    /** Index access {@code object[index]}. */
    public static final class Index extends Expr {
        public final Expr object;
        public final Expr index;

        public Index(Expr object, Expr index, int line, int column) {
            super(line, column);
            this.object = object;
            this.index = index;
        }
    }
}
