package toolkit.lsharp;

import java.util.ArrayList;
import java.util.List;

import toolkit.lsharp.Ast.*;
import toolkit.lsharp.Token.Type;

/**
 * Recursive-descent parser for L#. Grammar (phase 1):
 * <pre>
 * program  := { chipdef | stmt }
 * chipdef  := 'chip' NAME '(' [names] ')' ['->' ('(' names ')' | NAME)] ':' NEWLINE INDENT {stmt} DEDENT
 * stmt     := 'input' names | 'output' names | 'item' STRING          (top level only)
 *           | 'tag' STRING [',' NUMBER] '=' expr
 *           | names '=' 'sequence' ':' NEWLINE INDENT {step} DEDENT
 *           | names '=' expr
 * step     := NAME [':' ('wait' NUMBER | 'until' expr)] | 'loop'
 * expr     := 'if' expr 'then' expr 'else' expr | or
 * or       := xor {'or' xor};  xor := and {'xor' and};  and := not {'and' not}
 * not      := 'not' not | primary
 * primary  := NUMBER | STRING | '(' expr ')' | NAME ['(' [args] ')'] ['.' NAME] | 'wait' '(' args ')'
 * </pre>
 */
public final class Parser
{
    private final List<Token> tokens;
    private int index = 0;
    private final List<Diagnostic> errors = new ArrayList<>();

    private Parser(List<Token> tokens)
    {
        this.tokens = tokens;
    }

    public static Program parse(String source) throws LSharpException
    {
        Parser parser = new Parser(Lexer.tokenize(source));
        Program program = parser.program();
        if (!parser.errors.isEmpty()) throw new LSharpException(parser.errors);
        return program;
    }

    /** Thrown inside the parser to abandon one statement; the parser then skips to the next line. */
    private static final class Bail extends RuntimeException
    {
        Bail() { super(null, null, false, false); }
    }

    private Program program()
    {
        List<ChipDecl> chips = new ArrayList<>();
        List<Stmt> body = new ArrayList<>();
        List<Name> inputs = new ArrayList<>(), outputs = new ArrayList<>();
        String item = null;
        while (peek().type() != Type.EOF)
        {
            Token t = peek();
            try
            {
                if (t.type() == Type.NEWLINE) { next(); continue; }
                if (t.type() == Type.INDENT)
                {
                    error(t, "This line is indented, but there's no block above it to belong to. Remove the indentation, or end the line above with ':' to start a block.");
                    skipBlock();
                    continue;
                }
                if (t.type() == Type.DEDENT) { next(); continue; }
                if (t.isKeyword("chip")) { chips.add(chipDef()); continue; }
                if (t.isKeyword("input") || t.isKeyword("output"))
                {
                    next();
                    List<Name> names = names("a port name");
                    (t.isKeyword("input") ? inputs : outputs).addAll(names);
                    endOfLine();
                    continue;
                }
                if (t.isKeyword("item"))
                {
                    next();
                    Token s = expect(Type.STRING, "the item's name in quotes, eg. item \"My chip\"");
                    item = s.text();
                    endOfLine();
                    continue;
                }
                body.add(statement());
            }
            catch (Bail bail)
            {
                recover();
            }
        }
        ChipDecl main = null;
        if (!body.isEmpty() || !inputs.isEmpty() || !outputs.isEmpty())
            main = new ChipDecl(new Name("main", 1, 1), inputs, outputs, body, true);
        return new Program(chips, main, item);
    }

    private ChipDecl chipDef()
    {
        next(); // chip
        Token nameTok = expect(Type.IDENT, "the chip's name, eg. chip door(open, close) -> (is_open):");
        Name name = new Name(nameTok.text(), nameTok.line(), nameTok.column());
        expect(Type.LPAREN, "'(' and the chip's inputs, eg. chip " + name.text() + "(a, b) -> (out):");
        List<Name> inputs = peek().type() == Type.RPAREN ? new ArrayList<>() : names("an input name");
        expect(Type.RPAREN, "')' after the chip's inputs");
        List<Name> outputs = new ArrayList<>();
        if (peek().type() == Type.ARROW)
        {
            next();
            if (peek().type() == Type.LPAREN)
            {
                next();
                outputs = names("an output name");
                expect(Type.RPAREN, "')' after the chip's outputs");
            }
            else outputs = names("an output name");
        }
        expect(Type.COLON, "':' at the end of the chip line (the chip's body goes on the indented lines below)");
        expect(Type.NEWLINE, "the end of the line after ':'");
        if (peek().type() != Type.INDENT)
        {
            error(peek(), "Chip '" + name.text() + "' needs a body: put its statements on indented lines below it.");
            return new ChipDecl(name, inputs, outputs, List.of(), false);
        }
        next();
        List<Stmt> body = new ArrayList<>();
        while (peek().type() != Type.DEDENT && peek().type() != Type.EOF)
        {
            Token t = peek();
            if (t.type() == Type.NEWLINE) { next(); continue; }
            try
            {
                if (t.isKeyword("chip"))
                {
                    error(t, "Chips can't be defined inside other chips. Define '" + peekAhead(1).text() + "' at the top level (no indentation) and call it from here.");
                    throw new Bail();
                }
                if (t.isKeyword("input") || t.isKeyword("output"))
                {
                    error(t, "Inside a chip, inputs and outputs go in the chip line: chip " + name.text() + "(inputs) -> (outputs):");
                    throw new Bail();
                }
                if (t.type() == Type.INDENT)
                {
                    error(t, "This line is indented more than the lines above it.");
                    skipBlock();
                    continue;
                }
                body.add(statement());
            }
            catch (Bail bail)
            {
                recover();
            }
        }
        if (peek().type() == Type.DEDENT) next();
        return new ChipDecl(name, inputs, outputs, body, false);
    }

    private Stmt statement()
    {
        Token first = peek();
        if (first.isKeyword("tag"))
        {
            next();
            Token label = expect(Type.STRING, "the tag's label in quotes, eg. tag \"door\" = open");
            int color = 0;
            if (peek().type() == Type.COMMA)
            {
                next();
                Token c = expect(Type.NUMBER, "the tag's colour number (0-15)");
                color = (int) c.number();
            }
            expect(Type.EQUALS, "'=' and the signal that turns the tag on");
            Expr value = expr();
            endOfLine();
            return new TagStmt(label.text(), color, value, first.line(), first.column());
        }
        if (first.type() != Type.IDENT)
        {
            if (first.type() == Type.KEYWORD)
                error(first, "'" + first.text() + "' is a reserved word in L#, so it can't start a statement here." +
                             (first.isKeyword("if") ? " To pick between two signals write: x = if c then a else b" : ""));
            else error(first, "A statement starts with the name it defines, eg. lamp = a and b. Found " + first.describe() + ".");
            throw new Bail();
        }
        List<Name> targets = names("a name");
        Token eq = peek();
        if (eq.type() != Type.EQUALS)
        {
            if (eq.type() == Type.LPAREN && targets.size() == 1)
            {
                // A part that only does something (rotator, mover) stands on its own line.
                Expr call = call(targets.get(0), first);
                endOfLine();
                return new ActionStmt((Call) call, first.line(), first.column());
            }
            error(eq, "Expected '=' after '" + targets.get(targets.size() - 1).text() + "' (eg. " + first.text() + " = a and b), found " + eq.describe() + ".");
            throw new Bail();
        }
        next();
        if (peek().isKeyword("sequence"))
        {
            Token seq = next();
            if (targets.size() != 1)
            {
                error(seq, "A sequence gets one name, eg. s = sequence:");
                throw new Bail();
            }
            return sequence(targets.get(0), seq);
        }
        Expr value = expr();
        endOfLine();
        return new Assign(targets, value, first.line(), first.column());
    }

    private SequenceStmt sequence(Name target, Token seq)
    {
        expect(Type.COLON, "':' after sequence (the steps go on the indented lines below)");
        expect(Type.NEWLINE, "the end of the line after 'sequence:'");
        if (peek().type() != Type.INDENT)
        {
            error(peek(), "A sequence needs steps on indented lines below it, eg.\n    red: wait 1\n    green: wait 2");
            throw new Bail();
        }
        next();
        List<Step> steps = new ArrayList<>();
        boolean loop = false;
        while (peek().type() != Type.DEDENT && peek().type() != Type.EOF)
        {
            Token t = peek();
            if (t.type() == Type.NEWLINE) { next(); continue; }
            if (t.isKeyword("loop"))
            {
                next();
                loop = true;
                endOfLine();
                if (peek().type() != Type.DEDENT && peek().type() != Type.EOF)
                    error(peek(), "'loop' must be the last line of the sequence.");
                continue;
            }
            Token nameTok = expect(Type.IDENT, "a step name, eg. red: wait 1");
            Name name = new Name(nameTok.text(), nameTok.line(), nameTok.column());
            if (peek().type() != Type.COLON)
            {
                endOfLine();
                steps.add(new Step(name, StepKind.HOLD, 0, null));
                continue;
            }
            next();
            Token how = peek();
            if (how.isKeyword("wait"))
            {
                next();
                Token n = expect(Type.NUMBER, "how many seconds to wait, eg. wait 1.5");
                endOfLine();
                steps.add(new Step(name, StepKind.WAIT, n.number(), null));
            }
            else if (how.isKeyword("until"))
            {
                next();
                Expr e = expr();
                endOfLine();
                steps.add(new Step(name, StepKind.UNTIL, 0, e));
            }
            else
            {
                error(how, "After '" + name.text() + ":' write 'wait <seconds>' or 'until <signal>'.");
                throw new Bail();
            }
        }
        if (peek().type() == Type.DEDENT) next();
        if (steps.isEmpty()) error(seq, "This sequence has no steps.");
        return new SequenceStmt(target, steps, loop, target.line(), target.column());
    }

    // ----------------------------------------------------------------- expressions

    private Expr expr()
    {
        Token t = peek();
        if (t.isKeyword("if"))
        {
            next();
            Expr c = expr();
            expectKeyword("then", "'then' after the condition: if c then a else b");
            Expr a = expr();
            expectKeyword("else", "'else' and the value when the condition is off: if c then a else b");
            Expr b = expr();
            return new IfExpr(c, a, b, t.line(), t.column());
        }
        return binary(0);
    }

    private static final String[] OPS = { "or", "xor", "and" };

    private Expr binary(int level)
    {
        if (level >= OPS.length) return unary();
        Token start = peek();
        Expr left = binary(level + 1);
        if (!peek().isKeyword(OPS[level])) return left;
        List<Expr> operands = new ArrayList<>();
        operands.add(left);
        while (peek().isKeyword(OPS[level]))
        {
            next();
            operands.add(binary(level + 1));
        }
        return new Binary(OPS[level], operands, start.line(), start.column());
    }

    private Expr unary()
    {
        Token t = peek();
        if (t.isKeyword("not"))
        {
            next();
            return new Not(unary(), t.line(), t.column());
        }
        return additive();
    }

    /** {@code a + b - c}: analog adding and subtracting, tighter than 'not', 'and', 'or'. */
    private Expr additive()
    {
        Token start = peek();
        Expr left = negation();
        while (peek().type() == Type.PLUS || peek().type() == Type.MINUS)
        {
            Token op = next();
            Expr right = negation();
            left = new Binary(op.type() == Type.PLUS ? "+" : "-", List.of(left, right), start.line(), start.column());
        }
        return left;
    }

    private Expr negation()
    {
        Token t = peek();
        if (t.type() == Type.MINUS)
        {
            next();
            if (peek().type() == Type.NUMBER)
            {
                Token n = next();
                return new Num(-n.number(), "-" + n.text(), t.line(), t.column());
            }
            return new Neg(negation(), t.line(), t.column());
        }
        return primary();
    }

    private Expr primary()
    {
        Token t = next();
        switch (t.type())
        {
            case NUMBER:
                return new Num(t.number(), t.text(), t.line(), t.column());
            case STRING:
                return new Str(t.text(), t.line(), t.column());
            case LPAREN:
            {
                Expr e = expr();
                expect(Type.RPAREN, "')' to close the '(' at line " + t.line() + ", column " + t.column());
                return e;
            }
            case IDENT:
            {
                Name name = new Name(t.text(), t.line(), t.column());
                if (peek().type() == Type.LPAREN) return call(name, t);
                Name member = member();
                return new Ref(name, member, t.line(), t.column());
            }
            case KEYWORD:
                if (t.isKeyword("wait") && peek().type() == Type.LPAREN)
                    return call(new Name("wait", t.line(), t.column()), t);
                if (t.isKeyword("sequence"))
                    error(t, "A sequence must be on its own line: s = sequence:");
                else error(t, "'" + t.text() + "' is a reserved word and can't be used as a value here.");
                throw new Bail();
            default:
                error(t, "Expected a signal (a name, a chip call or parentheses), found " + t.describe() + ".");
                throw new Bail();
        }
    }

    private Expr call(Name name, Token t)
    {
        next(); // (
        List<Expr> args = new ArrayList<>();
        if (peek().type() != Type.RPAREN)
        {
            args.add(expr());
            while (peek().type() == Type.COMMA)
            {
                next();
                args.add(expr());
            }
        }
        expect(Type.RPAREN, "')' to close the call to " + name.text() + "(");
        Name member = member();
        return new Call(name, args, member, t.line(), t.column());
    }

    private Name member()
    {
        if (peek().type() != Type.DOT) return null;
        next();
        Token m = expect(Type.IDENT, "an output name after '.', eg. door1.is_open");
        return new Name(m.text(), m.line(), m.column());
    }

    // ----------------------------------------------------------------- helpers

    private List<Name> names(String what)
    {
        List<Name> names = new ArrayList<>();
        do
        {
            if (!names.isEmpty()) next(); // comma
            Token t = peek();
            if (t.type() != Type.IDENT)
            {
                if (t.type() == Type.KEYWORD) error(t, "'" + t.text() + "' is a reserved word in L#; pick another name.");
                else error(t, "Expected " + what + ", found " + t.describe() + ".");
                throw new Bail();
            }
            next();
            names.add(new Name(t.text(), t.line(), t.column()));
        }
        while (peek().type() == Type.COMMA);
        return names;
    }

    private Token peek()
    {
        return tokens.get(Math.min(index, tokens.size() - 1));
    }

    private Token peekAhead(int n)
    {
        return tokens.get(Math.min(index + n, tokens.size() - 1));
    }

    private Token next()
    {
        Token t = peek();
        if (index < tokens.size() - 1) index++;
        return t;
    }

    private Token expect(Type type, String what)
    {
        Token t = peek();
        if (t.type() != type)
        {
            error(t, "Expected " + what + ", found " + t.describe() + ".");
            throw new Bail();
        }
        return next();
    }

    private void expectKeyword(String word, String what)
    {
        Token t = peek();
        if (!t.isKeyword(word))
        {
            error(t, "Expected " + what + ", found " + t.describe() + ".");
            throw new Bail();
        }
        next();
    }

    private void endOfLine()
    {
        Token t = peek();
        if (t.type() == Type.NEWLINE) { next(); return; }
        if (t.type() == Type.EOF || t.type() == Type.DEDENT) return;
        error(t, "Expected the end of the line, found " + t.describe() + "." +
                 (t.type() == Type.IDENT || t.type() == Type.NUMBER ? " Did you forget 'and'/'or' or a comma?" : ""));
        throw new Bail();
    }

    /** After an error: skip the rest of this line (and any block it opened). */
    private void recover()
    {
        while (peek().type() != Type.NEWLINE && peek().type() != Type.EOF && peek().type() != Type.DEDENT) next();
        if (peek().type() == Type.NEWLINE) next();
        if (peek().type() == Type.INDENT) skipBlock();
    }

    private void skipBlock()
    {
        int depth = 0;
        do
        {
            Token t = next();
            if (t.type() == Type.INDENT) depth++;
            else if (t.type() == Type.DEDENT) depth--;
            else if (t.type() == Type.EOF) return;
        }
        while (depth > 0);
    }

    private void error(Token t, String message)
    {
        // One error per line keeps cascades out of the list.
        for (Diagnostic d : errors) if (d.line() == t.line()) return;
        errors.add(Diagnostic.error(t.line(), t.column(), message));
    }
}
