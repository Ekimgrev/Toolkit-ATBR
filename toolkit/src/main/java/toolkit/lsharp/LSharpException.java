package toolkit.lsharp;

import java.util.List;

/** Thrown when L# source has errors; carries every error found (with line and column). */
public class LSharpException extends Exception
{
    private final List<Diagnostic> diagnostics;

    public LSharpException(List<Diagnostic> diagnostics)
    {
        super(diagnostics.isEmpty() ? "L# error" : diagnostics.get(0).toString());
        this.diagnostics = List.copyOf(diagnostics);
    }

    public LSharpException(int line, int column, String message)
    {
        this(List.of(Diagnostic.error(line, column, message)));
    }

    public List<Diagnostic> getDiagnostics()
    {
        return diagnostics;
    }

    public Diagnostic first()
    {
        return diagnostics.get(0);
    }
}
