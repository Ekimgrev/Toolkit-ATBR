package toolkit.lsharp;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;

/**
 * Turns L# source into tokens. Indentation is significant (like Python): a deeper indent opens
 * a block, a shallower one closes it. Tabs count as 4 spaces. Comments start with # and run to
 * the end of the line. Inside ( ) line breaks are ignored.
 */
public final class Lexer
{
    public static final Set<String> KEYWORDS = Set.of(
        "chip", "and", "or", "not", "xor", "if", "then", "else", "input", "output",
        "sequence", "wait", "until", "loop", "tag", "item");

    private final String src;
    private int pos = 0, line = 1, col = 1;
    private final List<Token> tokens = new ArrayList<>();
    private final List<Diagnostic> errors = new ArrayList<>();

    private Lexer(String src)
    {
        this.src = src.replace("\r\n", "\n").replace('\r', '\n');
    }

    public static List<Token> tokenize(String source) throws LSharpException
    {
        Lexer lexer = new Lexer(source);
        lexer.run();
        if (!lexer.errors.isEmpty()) throw new LSharpException(lexer.errors);
        return lexer.tokens;
    }

    private void run()
    {
        Deque<Integer> indents = new ArrayDeque<>();
        indents.push(0);
        int depth = 0; // parentheses
        Deque<int[]> open = new ArrayDeque<>();
        boolean lineStart = true;
        while (pos < src.length())
        {
            if (lineStart && depth == 0)
            {
                // Measure indentation; skip blank and comment-only lines entirely.
                int width = 0, p = pos;
                while (p < src.length() && (src.charAt(p) == ' ' || src.charAt(p) == '\t'))
                {
                    width += src.charAt(p) == '\t' ? 4 : 1;
                    p++;
                }
                if (p >= src.length()) { pos = p; break; }
                char c = src.charAt(p);
                if (c == '\n' || c == '#')
                {
                    while (p < src.length() && src.charAt(p) != '\n') p++;
                    advanceTo(p);
                    if (pos < src.length()) { pos++; line++; col = 1; }
                    continue;
                }
                advanceTo(p);
                if (width > indents.peek())
                {
                    indents.push(width);
                    tokens.add(new Token(Token.Type.INDENT, "", 0, line, 1));
                }
                else
                {
                    while (width < indents.peek())
                    {
                        indents.pop();
                        tokens.add(new Token(Token.Type.DEDENT, "", 0, line, 1));
                    }
                    if (width != indents.peek())
                        errors.add(Diagnostic.error(line, col, "This line's indentation doesn't match any line above it. Indent it the same as the lines in its block."));
                }
                lineStart = false;
            }
            char c = src.charAt(pos);
            if (c == '\n')
            {
                if (depth == 0)
                {
                    tokens.add(new Token(Token.Type.NEWLINE, "\n", 0, line, col));
                    lineStart = true;
                }
                pos++; line++; col = 1;
                continue;
            }
            if (c == ' ' || c == '\t') { pos++; col++; continue; }
            if (c == '#')
            {
                while (pos < src.length() && src.charAt(pos) != '\n') { pos++; col++; }
                continue;
            }
            int startLine = line, startCol = col;
            if (Character.isLetter(c) || c == '_')
            {
                int s = pos;
                while (pos < src.length() && (Character.isLetterOrDigit(src.charAt(pos)) || src.charAt(pos) == '_')) { pos++; col++; }
                String word = src.substring(s, pos);
                tokens.add(new Token(KEYWORDS.contains(word) ? Token.Type.KEYWORD : Token.Type.IDENT, word, 0, startLine, startCol));
                continue;
            }
            if (Character.isDigit(c) || (c == '.' && pos + 1 < src.length() && Character.isDigit(src.charAt(pos + 1))))
            {
                int s = pos;
                while (pos < src.length() && (Character.isDigit(src.charAt(pos)) || src.charAt(pos) == '.')) { pos++; col++; }
                String text = src.substring(s, pos);
                double value;
                try { value = Double.parseDouble(text); }
                catch (NumberFormatException ex)
                {
                    errors.add(Diagnostic.error(startLine, startCol, "'" + text + "' isn't a number."));
                    value = 0;
                }
                tokens.add(new Token(Token.Type.NUMBER, text, value, startLine, startCol));
                continue;
            }
            if (c == '"')
            {
                StringBuilder sb = new StringBuilder();
                pos++; col++;
                boolean closed = false;
                while (pos < src.length() && src.charAt(pos) != '\n')
                {
                    char d = src.charAt(pos);
                    pos++; col++;
                    if (d == '"') { closed = true; break; }
                    sb.append(d);
                }
                if (!closed) errors.add(Diagnostic.error(startLine, startCol, "This text is missing its closing quote (\")."));
                tokens.add(new Token(Token.Type.STRING, sb.toString(), 0, startLine, startCol));
                continue;
            }
            if (c == '-' && pos + 1 < src.length() && src.charAt(pos + 1) == '>')
            {
                tokens.add(new Token(Token.Type.ARROW, "->", 0, startLine, startCol));
                pos += 2; col += 2;
                continue;
            }
            Token.Type type = switch (c)
            {
                case '(' -> Token.Type.LPAREN;
                case ')' -> Token.Type.RPAREN;
                case ',' -> Token.Type.COMMA;
                case ':' -> Token.Type.COLON;
                case '=' -> Token.Type.EQUALS;
                case '.' -> Token.Type.DOT;
                case '+' -> Token.Type.PLUS;
                case '-' -> Token.Type.MINUS;
                default -> null;
            };
            if (type == null)
            {
                String hint = switch (c)
                {
                    case '&' -> " Use 'and' instead.";
                    case '|' -> " Use 'or' instead.";
                    case '!' -> " Use 'not' instead.";
                    case '^' -> " Use 'xor' instead.";
                    case '{', '}' -> " L# uses indentation (and a ':' at the end of the line) for blocks instead of braces.";
                    case ';' -> " Put each statement on its own line instead.";
                    default -> "";
                };
                boolean doubled = (c == '&' || c == '|') && pos + 1 < src.length() && src.charAt(pos + 1) == c;
                String what = doubled ? "" + c + c : String.valueOf(c);
                errors.add(Diagnostic.error(startLine, startCol, "Unexpected '" + what + "'." + hint));
                int n = doubled ? 2 : 1;
                pos += n; col += n;
                continue;
            }
            if (type == Token.Type.LPAREN) { depth++; open.push(new int[] { startLine, startCol }); }
            if (type == Token.Type.RPAREN && depth > 0) { depth--; open.pop(); }
            tokens.add(new Token(type, String.valueOf(c), 0, startLine, startCol));
            pos++; col++;
        }
        if (!open.isEmpty())
        {
            int[] p = open.peekLast();
            errors.add(Diagnostic.error(p[0], p[1], "This '(' is never closed. Add a ')' to match it."));
        }
        if (!tokens.isEmpty() && tokens.get(tokens.size() - 1).type() != Token.Type.NEWLINE)
            tokens.add(new Token(Token.Type.NEWLINE, "\n", 0, line, col));
        while (indents.peek() > 0)
        {
            indents.pop();
            tokens.add(new Token(Token.Type.DEDENT, "", 0, line, col));
        }
        tokens.add(new Token(Token.Type.EOF, "", 0, line, col));
    }

    private void advanceTo(int p)
    {
        while (pos < p) { pos++; col++; }
    }
}
