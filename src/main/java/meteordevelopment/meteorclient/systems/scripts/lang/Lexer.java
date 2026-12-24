package meteordevelopment.meteorclient.systems.scripts.lang;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Hand-written lexer for MCScript. Source is a Java string (already decoded from UTF-8); a leading
 * BOM is ignored. Comments ({@code //} and {@code /* ... *&#47;}) and whitespace are skipped.
 * Positions are 1-based; columns count UTF-16 code units.
 */
final class Lexer {
    private static final Map<String, Token.Type> KEYWORDS = new HashMap<>();

    static {
        String[] words = {
            "script", "param", "range", "function", "async", "await", "let", "if", "else", "while",
            "for", "in", "switch", "case", "default", "break", "continue", "return", "throw", "try",
            "catch", "finally", "true", "false", "null"
        };
        for (String word : words) {
            KEYWORDS.put(word, Token.Type.valueOf(word.toUpperCase(Locale.ROOT)));
        }
    }

    private final String source;
    private final String fileName;
    private int pos;
    private int line = 1;
    private int column = 1;

    Lexer(String source, String fileName) {
        this.source = source == null ? "" : source;
        this.fileName = fileName == null ? "<script>" : fileName;
        // Ignore a leading UTF-8 BOM without shifting the first token's column.
        if (!this.source.isEmpty() && this.source.charAt(0) == '\uFEFF') pos = 1;
    }

    List<Token> tokenize() throws ScriptParseException {
        List<Token> tokens = new ArrayList<>();
        while (true) {
            skipWhitespaceAndComments();
            if (pos >= source.length()) {
                tokens.add(new Token(Token.Type.EOF, "", null, line, column));
                return tokens;
            }
            tokens.add(nextToken());
        }
    }

    // ------------------------------------------------------------------
    // Whitespace / comments
    // ------------------------------------------------------------------

    private void skipWhitespaceAndComments() throws ScriptParseException {
        while (pos < source.length()) {
            char c = peek(0);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f' || Character.isWhitespace(c)) {
                advance();
                continue;
            }
            if (c == '/' && peek(1) == '/') {
                advance();
                advance();
                while (pos < source.length() && peek(0) != '\n' && peek(0) != '\r') advance();
                continue;
            }
            if (c == '/' && peek(1) == '*') {
                int startLine = line;
                int startColumn = column;
                advance();
                advance();
                boolean closed = false;
                while (pos < source.length()) {
                    if (peek(0) == '*' && peek(1) == '/') {
                        advance();
                        advance();
                        closed = true;
                        break;
                    }
                    advance();
                }
                if (!closed) {
                    throw new ScriptParseException("Unterminated block comment", fileName, startLine, startColumn);
                }
                continue;
            }
            return;
        }
    }

    // ------------------------------------------------------------------
    // Tokens
    // ------------------------------------------------------------------

    private Token nextToken() throws ScriptParseException {
        int startLine = line;
        int startColumn = column;
        char c = peek(0);

        if (isIdentStart(c)) return identifier(startLine, startColumn);
        if (c >= '0' && c <= '9') return number(startLine, startColumn);
        if (c == '"' || c == '\'') return string(startLine, startColumn);

        advance(); // consume the token's first character
        switch (c) {
            case '+':
                if (match('=')) return token(Token.Type.PLUSEQ, "+=", startLine, startColumn);
                if (match('+')) return token(Token.Type.PLUSPLUS, "++", startLine, startColumn);
                return token(Token.Type.PLUS, "+", startLine, startColumn);
            case '-':
                if (match('=')) return token(Token.Type.MINUSEQ, "-=", startLine, startColumn);
                if (match('-')) return token(Token.Type.MINUSMINUS, "--", startLine, startColumn);
                return token(Token.Type.MINUS, "-", startLine, startColumn);
            case '*':
                if (match('=')) return token(Token.Type.STAREQ, "*=", startLine, startColumn);
                return token(Token.Type.STAR, "*", startLine, startColumn);
            case '/':
                if (match('=')) return token(Token.Type.SLASHEQ, "/=", startLine, startColumn);
                return token(Token.Type.SLASH, "/", startLine, startColumn);
            case '%':
                if (match('=')) return token(Token.Type.PERCENTEQ, "%=", startLine, startColumn);
                return token(Token.Type.PERCENT, "%", startLine, startColumn);
            case '=':
                if (match('=')) return token(Token.Type.EQEQ, "==", startLine, startColumn);
                return token(Token.Type.EQ, "=", startLine, startColumn);
            case '!':
                if (match('=')) return token(Token.Type.NEQ, "!=", startLine, startColumn);
                return token(Token.Type.BANG, "!", startLine, startColumn);
            case '<':
                if (match('=')) return token(Token.Type.LE, "<=", startLine, startColumn);
                return token(Token.Type.LT, "<", startLine, startColumn);
            case '>':
                if (match('=')) return token(Token.Type.GE, ">=", startLine, startColumn);
                return token(Token.Type.GT, ">", startLine, startColumn);
            case '&':
                if (match('&')) return token(Token.Type.ANDAND, "&&", startLine, startColumn);
                throw new ScriptParseException("Unexpected character '&' (bitwise '&' is not supported; use '&&')", fileName, startLine, startColumn);
            case '|':
                if (match('|')) return token(Token.Type.OROR, "||", startLine, startColumn);
                throw new ScriptParseException("Unexpected character '|' (bitwise '|' is not supported; use '||')", fileName, startLine, startColumn);
            case '?':
                if (match('?')) return token(Token.Type.NULLISH, "??", startLine, startColumn);
                return token(Token.Type.QUESTION, "?", startLine, startColumn);
            case ':':
                return token(Token.Type.COLON, ":", startLine, startColumn);
            case '(':
                return token(Token.Type.LPAREN, "(", startLine, startColumn);
            case ')':
                return token(Token.Type.RPAREN, ")", startLine, startColumn);
            case '[':
                return token(Token.Type.LBRACKET, "[", startLine, startColumn);
            case ']':
                return token(Token.Type.RBRACKET, "]", startLine, startColumn);
            case '{':
                return token(Token.Type.LBRACE, "{", startLine, startColumn);
            case '}':
                return token(Token.Type.RBRACE, "}", startLine, startColumn);
            case ',':
                return token(Token.Type.COMMA, ",", startLine, startColumn);
            case ';':
                return token(Token.Type.SEMICOLON, ";", startLine, startColumn);
            case '.':
                if (match('.')) return token(Token.Type.DOTDOT, "..", startLine, startColumn);
                return token(Token.Type.DOT, ".", startLine, startColumn);
            default:
                throw new ScriptParseException("Unexpected character " + describeChar(c), fileName, startLine, startColumn);
        }
    }

    private Token identifier(int startLine, int startColumn) {
        int start = pos;
        while (pos < source.length() && isIdentPart(peek(0))) advance();
        String text = source.substring(start, pos);
        Token.Type keyword = KEYWORDS.get(text);
        return new Token(keyword == null ? Token.Type.IDENT : keyword, text, null, startLine, startColumn);
    }

    private Token number(int startLine, int startColumn) {
        int start = pos;
        while (pos < source.length() && isDigit(peek(0))) advance();
        boolean isFloat = false;
        if (peek(0) == '.' && isDigit(peek(1))) {
            isFloat = true;
            advance(); // '.'
            while (pos < source.length() && isDigit(peek(0))) advance();
        }
        String text = source.substring(start, pos);
        return new Token(isFloat ? Token.Type.FLOAT : Token.Type.INT, text, null, startLine, startColumn);
    }

    private Token string(int startLine, int startColumn) throws ScriptParseException {
        int start = pos;
        char quote = advance();
        StringBuilder sb = new StringBuilder();
        while (true) {
            if (pos >= source.length()) {
                throw new ScriptParseException("Unterminated string literal", fileName, startLine, startColumn);
            }
            char c = peek(0);
            if (c == '\n' || c == '\r') {
                throw new ScriptParseException("Unterminated string literal (strings cannot span lines)", fileName, startLine, startColumn);
            }
            if (c == quote) {
                advance();
                break;
            }
            if (c == '\\') {
                int escLine = line;
                int escColumn = column;
                advance(); // backslash
                if (pos >= source.length()) {
                    throw new ScriptParseException("Unterminated string literal", fileName, startLine, startColumn);
                }
                char e = peek(0);
                switch (e) {
                    case '\\': sb.append('\\'); advance(); break;
                    case '"': sb.append('"'); advance(); break;
                    case '\'': sb.append('\''); advance(); break;
                    case 'n': sb.append('\n'); advance(); break;
                    case 'r': sb.append('\r'); advance(); break;
                    case 't': sb.append('\t'); advance(); break;
                    case '0': sb.append('\0'); advance(); break;
                    case 'u': {
                        advance(); // 'u'
                        int value = 0;
                        for (int i = 0; i < 4; i++) {
                            if (pos >= source.length()) {
                                throw new ScriptParseException("Unterminated unicode escape in string literal", fileName, escLine, escColumn);
                            }
                            char h = peek(0);
                            int digit = Character.digit(h, 16);
                            if (digit < 0) {
                                throw new ScriptParseException("Invalid unicode escape in string literal (expected \\uXXXX with 4 hex digits)", fileName, escLine, escColumn);
                            }
                            value = value * 16 + digit;
                            advance();
                        }
                        sb.append((char) value);
                        break;
                    }
                    default:
                        throw new ScriptParseException("Invalid escape sequence '\\" + describeChar(e) + "' in string literal", fileName, escLine, escColumn);
                }
            } else {
                sb.append(advance());
            }
        }
        String raw = source.substring(start, pos);
        return new Token(Token.Type.STRING, raw, sb.toString(), startLine, startColumn);
    }

    // ------------------------------------------------------------------
    // Low-level helpers
    // ------------------------------------------------------------------

    private Token token(Token.Type type, String text, int startLine, int startColumn) {
        return new Token(type, text, null, startLine, startColumn);
    }

    /** Consumes the next character if it equals {@code expected}. */
    private boolean match(char expected) {
        if (pos < source.length() && source.charAt(pos) == expected) {
            advance();
            return true;
        }
        return false;
    }

    /** Returns the character at {@code offset} ahead, or {@code '\0'} past the end. */
    private char peek(int offset) {
        int index = pos + offset;
        return index < source.length() ? source.charAt(index) : '\0';
    }

    /**
     * Consumes one character and updates the position. CRLF and lone CR are treated as a single
     * newline; the returned character is {@code '\n'} for any line break.
     */
    private char advance() {
        char c = source.charAt(pos++);
        if (c == '\r') {
            if (pos < source.length() && source.charAt(pos) == '\n') pos++;
            line++;
            column = 1;
            return '\n';
        }
        if (c == '\n') {
            line++;
            column = 1;
            return '\n';
        }
        column++;
        return c;
    }

    private static boolean isIdentStart(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_';
    }

    private static boolean isIdentPart(char c) {
        return isIdentStart(c) || (c >= '0' && c <= '9');
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static String describeChar(char c) {
        if (c >= 0x20 && c < 0x7f) return "'" + c + "'";
        return String.format(Locale.ROOT, "U+%04X", (int) c);
    }
}
