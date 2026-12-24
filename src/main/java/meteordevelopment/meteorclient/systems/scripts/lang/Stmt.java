package meteordevelopment.meteorclient.systems.scripts.lang;

import java.util.List;

/**
 * Statement AST nodes. Every node carries the 1-based position of its first token, used for runtime
 * error locations when an error is not tied to a more specific expression.
 */
public abstract class Stmt {
    public final int line;
    public final int column;

    protected Stmt(int line, int column) {
        this.line = line;
        this.column = column;
    }

    /** A {@code { ... }} block; introduces a new lexical scope. */
    public static final class Block extends Stmt {
        public final List<Stmt> statements;

        public Block(List<Stmt> statements, int line, int column) {
            super(line, column);
            this.statements = List.copyOf(statements);
        }
    }

    /** {@code let name = init;} or {@code let name;}. */
    public static final class Let extends Stmt {
        public final String name;
        public final Expr init;

        public Let(String name, Expr init, int line, int column) {
            super(line, column);
            this.name = name;
            this.init = init;
        }
    }

    public static final class If extends Stmt {
        public final Expr condition;
        public final Stmt thenBranch;
        public final Stmt elseBranch;

        public If(Expr condition, Stmt thenBranch, Stmt elseBranch, int line, int column) {
            super(line, column);
            this.condition = condition;
            this.thenBranch = thenBranch;
            this.elseBranch = elseBranch;
        }
    }

    public static final class While extends Stmt {
        public final Expr condition;
        public final Stmt body;

        public While(Expr condition, Stmt body, int line, int column) {
            super(line, column);
            this.condition = condition;
            this.body = body;
        }
    }

    /**
     * C-style {@code for (init; condition; update) body}. {@code init} is {@code null}, a
     * {@link Let} declaration (scoped to the loop) or an {@link ExprStmt}.
     */
    public static final class For extends Stmt {
        public final Stmt init;
        public final Expr condition;
        public final Expr update;
        public final Stmt body;

        public For(Stmt init, Expr condition, Expr update, Stmt body, int line, int column) {
            super(line, column);
            this.init = init;
            this.condition = condition;
            this.update = update;
            this.body = body;
        }
    }

    /** {@code for (let variable in iterable) body}. */
    public static final class ForIn extends Stmt {
        public final String variable;
        public final Expr iterable;
        public final Stmt body;

        public ForIn(String variable, Expr iterable, Stmt body, int line, int column) {
            super(line, column);
            this.variable = variable;
            this.iterable = iterable;
            this.body = body;
        }
    }

    /** {@code switch (subject) { case ...: ... default: ... }} with C-style fallthrough. */
    public static final class Switch extends Stmt {
        public final Expr subject;
        public final List<Case> cases;

        public Switch(Expr subject, List<Case> cases, int line, int column) {
            super(line, column);
            this.subject = subject;
            this.cases = List.copyOf(cases);
        }

        /** One case/default group; {@code label} is {@code null} for {@code default}. */
        public static final class Case {
            public final Expr label;
            public final List<Stmt> statements;
            public final int line;
            public final int column;

            public Case(Expr label, List<Stmt> statements, int line, int column) {
                this.label = label;
                this.statements = List.copyOf(statements);
                this.line = line;
                this.column = column;
            }
        }
    }

    public static final class Break extends Stmt {
        public Break(int line, int column) {
            super(line, column);
        }
    }

    public static final class Continue extends Stmt {
        public Continue(int line, int column) {
            super(line, column);
        }
    }

    public static final class Return extends Stmt {
        public final Expr value;

        public Return(Expr value, int line, int column) {
            super(line, column);
            this.value = value;
        }
    }

    public static final class Throw extends Stmt {
        public final Expr value;

        public Throw(Expr value, int line, int column) {
            super(line, column);
            this.value = value;
        }
    }

    /** {@code try { } catch (variable) { } finally { }}; catch and finally blocks are optional but not both. */
    public static final class Try extends Stmt {
        public final Block tryBlock;
        public final String catchVariable;
        public final Block catchBlock;
        public final Block finallyBlock;

        public Try(Block tryBlock, String catchVariable, Block catchBlock, Block finallyBlock, int line, int column) {
            super(line, column);
            this.tryBlock = tryBlock;
            this.catchVariable = catchVariable;
            this.catchBlock = catchBlock;
            this.finallyBlock = finallyBlock;
        }
    }

    public static final class ExprStmt extends Stmt {
        public final Expr expression;

        public ExprStmt(Expr expression, int line, int column) {
            super(line, column);
            this.expression = expression;
        }
    }

    /** An empty statement {@code ;}. */
    public static final class Empty extends Stmt {
        public Empty(int line, int column) {
            super(line, column);
        }
    }
}
