package toolkit.lsharp;

import java.util.List;

/** The syntax tree the parser builds from L# source. Every node knows its line and column. */
public final class Ast
{
    private Ast() { }

    public record Name(String text, int line, int column) { }

    /** A whole file: the chips it defines, plus the top-level (main) chip's statements. */
    public record Program(List<ChipDecl> chips, ChipDecl main, String itemName) { }

    /**
     * A chip: {@code chip name(a, b) -> (x, y):} and its body. The implicit main chip (the file's
     * top-level statements, with input/output lines for its ports) has implicit = true.
     */
    public record ChipDecl(Name name, List<Name> inputs, List<Name> outputs, List<Stmt> body, boolean implicit) { }

    public sealed interface Stmt permits Assign, TagStmt, SequenceStmt, ActionStmt { int line(); int column(); }

    /** {@code x = expr} or {@code a, b = chipcall(...)}. */
    public record Assign(List<Name> targets, Expr value, int line, int column) implements Stmt { }

    /** {@code tag "label" = expr} (optionally {@code tag "label", 3 = expr} for a colour). */
    public record TagStmt(String label, int color, Expr value, int line, int column) implements Stmt { }

    /** {@code s = sequence:} and its indented steps. */
    public record SequenceStmt(Name target, List<Step> steps, boolean loop, int line, int column) implements Stmt { }

    /** A part that does something and gives no signal, on its own line: {@code rotator(90, go)}. */
    public record ActionStmt(Call call, int line, int column) implements Stmt { }

    public enum StepKind { WAIT, UNTIL, HOLD }

    /** One step of a sequence: {@code name: wait 2}, {@code name: until expr} or just {@code name}. */
    public record Step(Name name, StepKind kind, double seconds, Expr until) { }

    public sealed interface Expr permits Ref, Not, Neg, Binary, IfExpr, Call, Num, Str { int line(); int column(); }

    /** A name, optionally with a member: {@code a} or {@code door1.is_open}. */
    public record Ref(Name name, Name member, int line, int column) implements Expr { }

    public record Not(Expr operand, int line, int column) implements Expr { }

    /** {@code -x}: the analog signal reversed. */
    public record Neg(Expr operand, int line, int column) implements Expr { }

    /** {@code and}, {@code or} or {@code xor} over two or more operands; {@code +} / {@code -} over two (analog). */
    public record Binary(String op, List<Expr> operands, int line, int column) implements Expr { }

    public record IfExpr(Expr condition, Expr then, Expr otherwise, int line, int column) implements Expr { }

    /** {@code name(args)}, optionally followed by {@code .member}. */
    public record Call(Name name, List<Expr> args, Name member, int line, int column) implements Expr { }

    public record Num(double value, String text, int line, int column) implements Expr { }

    public record Str(String value, int line, int column) implements Expr { }
}
