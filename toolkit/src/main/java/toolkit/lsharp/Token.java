package toolkit.lsharp;

/** One lexical token of L# source. */
public record Token(Type type, String text, double number, int line, int column)
{
    public enum Type
    {
        IDENT, NUMBER, STRING, KEYWORD,
        LPAREN, RPAREN, COMMA, COLON, ARROW, EQUALS, DOT, PLUS, MINUS,
        NEWLINE, INDENT, DEDENT, EOF
    }

    public boolean is(Type type, String text)
    {
        return this.type == type && this.text.equals(text);
    }

    public boolean isKeyword(String word)
    {
        return type == Type.KEYWORD && text.equals(word);
    }

    public String describe()
    {
        return switch (type)
        {
            case NEWLINE -> "the end of the line";
            case INDENT -> "an indented line";
            case DEDENT -> "the end of the indented block";
            case EOF -> "the end of the file";
            case STRING -> "\"" + text + "\"";
            default -> "'" + text + "'";
        };
    }
}
