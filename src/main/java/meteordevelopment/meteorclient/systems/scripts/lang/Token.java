package meteordevelopment.meteorclient.systems.scripts.lang;

/** A lexical token with a 1-based source position. */
final class Token {
    enum Type {
        // literals / names
        INT, FLOAT, STRING, IDENT,
        // keywords
        SCRIPT, PARAM, RANGE, FUNCTION, ASYNC, AWAIT, LET, IF, ELSE, WHILE, FOR, IN,
        SWITCH, CASE, DEFAULT, BREAK, CONTINUE, RETURN, THROW, TRY, CATCH, FINALLY,
        TRUE, FALSE, NULL,
        // operators and punctuation
        PLUS, MINUS, STAR, SLASH, PERCENT,
        EQ, EQEQ, NEQ, LT, LE, GT, GE,
        ANDAND, OROR, BANG, NULLISH, QUESTION, COLON,
        PLUSEQ, MINUSEQ, STAREQ, SLASHEQ, PERCENTEQ,
        PLUSPLUS, MINUSMINUS,
        LPAREN, RPAREN, LBRACKET, RBRACKET, LBRACE, RBRACE,
        COMMA, SEMICOLON, DOT, DOTDOT,
        EOF
    }

    final Type type;
    /** Raw lexeme: for strings the literal including quotes, for numbers the digits. */
    final String text;
    /** Decoded string value for {@link Type#STRING}; {@code null} otherwise. */
    final Object value;
    final int line;
    final int column;

    Token(Type type, String text, Object value, int line, int column) {
        this.type = type;
        this.text = text == null ? "" : text;
        this.value = value;
        this.line = line;
        this.column = column;
    }

    String describe() {
        switch (type) {
            case EOF:
                return "end of file";
            case IDENT:
                return "identifier '" + text + "'";
            case STRING:
                return "string literal " + abbreviate(text);
            case INT:
            case FLOAT:
                return "number '" + text + "'";
            default:
                return "'" + text + "'";
        }
    }

    private static String abbreviate(String s) {
        if (s.length() <= 24) return s;
        return s.substring(0, 21) + "...";
    }
}
