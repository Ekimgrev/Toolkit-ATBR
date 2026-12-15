package toolkit.lsharp;

/** A compiler message tied to a line and column of the L# source (both 1-based). */
public record Diagnostic(int line, int column, String message, boolean warning)
{
    public static Diagnostic error(int line, int column, String message)
    {
        return new Diagnostic(line, column, message, false);
    }

    public static Diagnostic warning(int line, int column, String message)
    {
        return new Diagnostic(line, column, message, true);
    }

    @Override
    public String toString()
    {
        return (warning ? "warning" : "error") + " at line " + line + ", column " + column + ": " + message;
    }
}
