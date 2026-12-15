package toolkit.lsharp;

import java.util.*;

import toolkit.lsharp.Ast.*;
import toolkit.lsharp.Circuit.Kind;
import toolkit.lsharp.Circuit.Node;
import toolkit.lsharp.Circuit.Src;

/**
 * Compiles L# to a {@link Circuit}: every expression becomes a logic part and every name a wire.
 * The code is a description of a circuit, not a list of steps, so statement order doesn't matter
 * and a name can be used before (or inside) its own definition, which is how feedback loops are
 * written. Chips are compiled once; each call places its own copy of the chip.
 */
public final class Compiler
{
    /** LBP runs logic at 30 frames a second; timer lengths are stored in frames. */
    public static final int FRAMES_PER_SECOND = 30;
    public static final int MAX_SELECTOR_OUTPUTS = 10;

    public static final Set<String> BUILTINS = Set.of("toggle", "latch", "timer", "wait", "counter", "selector", "tag_sensor",
        "battery", "split", "combine", "min", "max", "random", "proximity", "rotator", "mover");
    /** Built-ins that do something instead of giving a signal; they stand on their own line. */
    public static final Set<String> ACTIONS = Set.of("rotator", "mover");
    /** One small grid square in game units (speeds and radii in L# are in grid squares). */
    public static final double GRID = 52.5;

    /** The result: the main chip's circuit, the item name (if the script sets one) and warnings. */
    public record Result(Circuit circuit, String itemName, List<Diagnostic> warnings, Program program) { }

    private final Program program;
    private final Map<String, ChipDecl> chips = new LinkedHashMap<>();
    private final Map<String, Circuit> compiled = new HashMap<>();
    private final List<Diagnostic> errors = new ArrayList<>();
    private final List<Diagnostic> warnings = new ArrayList<>();

    private Compiler(Program program)
    {
        this.program = program;
    }

    /** Parses, compiles and lays out a script. */
    public static Result compile(String source) throws LSharpException
    {
        Program program = Parser.parse(source);
        Compiler compiler = new Compiler(program);
        Circuit circuit = compiler.run();
        if (!compiler.errors.isEmpty()) throw new LSharpException(sorted(compiler.errors));
        Layout.layout(circuit);
        return new Result(circuit, program.itemName(), sorted(compiler.warnings), program);
    }

    private static List<Diagnostic> sorted(List<Diagnostic> list)
    {
        List<Diagnostic> copy = new ArrayList<>(list);
        copy.sort(Comparator.comparingInt(Diagnostic::line).thenComparingInt(Diagnostic::column));
        return copy;
    }

    private Circuit run()
    {
        for (ChipDecl chip : program.chips())
        {
            String name = chip.name().text();
            if (chips.containsKey(name))
                error(chip.name(), "There's already a chip called '" + name + "' (line " + chips.get(name).name().line() + "). Give this one another name.");
            else if (BUILTINS.contains(name))
                error(chip.name(), "'" + name + "' is a built-in part in L#; give your chip another name.");
            else chips.put(name, chip);
        }
        ChipDecl main = program.main();
        if (main == null)
        {
            main = chips.get("main");
            if (main == null && !chips.isEmpty()) main = new ArrayList<>(chips.values()).get(chips.size() - 1);
        }
        if (main == null)
        {
            errors.add(Diagnostic.error(1, 1, "There's nothing to compile yet. Start with something like:\n" +
                                              "input a, b\noutput lamp\nlamp = a and b"));
            return null;
        }
        if (!checkRecursion()) return null;
        Circuit circuit = compileChip(main);
        if (circuit != null && circuit.outputs.isEmpty() && errors.isEmpty() &&
            circuit.nodes.stream().noneMatch(n -> n.kind == Kind.ROTATOR || n.kind == Kind.MOVER))
            warnings.add(Diagnostic.warning(main.name().line(), main.name().column(),
                (main.implicit() ? "The script" : "Chip '" + main.name().text() + "'") +
                " has no outputs, so nothing outside the chip can use its result. Add an 'output' line."));
        return circuit;
    }

    // ----------------------------------------------------------------- recursion

    private boolean checkRecursion()
    {
        Map<String, List<Call>> calls = new HashMap<>();
        for (ChipDecl chip : chips.values())
        {
            List<Call> list = new ArrayList<>();
            for (Stmt s : chip.body()) collectCalls(s, list);
            calls.put(chip.name().text(), list);
        }
        Map<String, Integer> state = new HashMap<>(); // 1 = visiting, 2 = done
        for (String name : chips.keySet())
            if (!visit(name, calls, state, new ArrayDeque<>())) return false;
        return true;
    }

    private boolean visit(String name, Map<String, List<Call>> calls, Map<String, Integer> state, Deque<String> path)
    {
        Integer s = state.get(name);
        if (s != null && s == 2) return true;
        state.put(name, 1);
        path.addLast(name);
        for (Call call : calls.getOrDefault(name, List.of()))
        {
            String callee = call.name().text();
            if (!chips.containsKey(callee)) continue;
            Integer cs = state.get(callee);
            if (cs != null && cs == 1)
            {
                List<String> cycle = new ArrayList<>();
                boolean on = false;
                for (String p : path) { if (p.equals(callee)) on = true; if (on) cycle.add(p); }
                cycle.add(callee);
                String chain = String.join(" -> ", cycle);
                errors.add(Diagnostic.error(call.line(), call.column(), cycle.size() == 2 ?
                    "Chip '" + callee + "' calls itself. A chip can't contain a copy of itself (it would be infinitely big). " +
                    "For repeating behaviour, use a sequence with 'loop' or a timer wired back to its own input." :
                    "Chips call each other in a circle (" + chain + "). A chip can't end up containing a copy of itself; " +
                    "break the circle, eg. with a sequence that loops."));
                return false;
            }
            if (!visit(callee, calls, state, path)) return false;
        }
        path.removeLast();
        state.put(name, 2);
        return true;
    }

    private static void collectCalls(Stmt s, List<Call> out)
    {
        if (s instanceof Assign a) collectCalls(a.value(), out);
        else if (s instanceof TagStmt t) collectCalls(t.value(), out);
        else if (s instanceof ActionStmt a) collectCalls(a.call(), out);
        else if (s instanceof SequenceStmt q)
            for (Step step : q.steps()) if (step.until() != null) collectCalls(step.until(), out);
    }

    private static void collectCalls(Expr e, List<Call> out)
    {
        if (e instanceof Call c) { out.add(c); for (Expr a : c.args()) collectCalls(a, out); }
        else if (e instanceof Not n) collectCalls(n.operand(), out);
        else if (e instanceof Neg n) collectCalls(n.operand(), out);
        else if (e instanceof Binary b) { for (Expr o : b.operands()) collectCalls(o, out); }
        else if (e instanceof IfExpr i) { collectCalls(i.condition(), out); collectCalls(i.then(), out); collectCalls(i.otherwise(), out); }
    }

    // ----------------------------------------------------------------- one chip

    /** A value: a wire source now, or a name to look up once the whole chip is read. */
    private record Val(Src src, Ref pending) { }

    private enum BindKind { INPUT, VALUE, MULTI }

    private static final class Binding
    {
        BindKind kind;
        Name name;
        int port;            // INPUT
        Val value;           // VALUE
        Node node;           // MULTI
        List<String> members; // MULTI
        boolean used;
        boolean poisoned; // its definition had an error (already reported)
        boolean resolving;
        Src resolved;
    }

    private final class ChipContext
    {
        final Circuit circuit;
        final ChipDecl decl;
        final Map<String, Binding> scope = new LinkedHashMap<>();
        final List<Object[]> pending = new ArrayList<>(); // {Node, port, Ref}
        Node alwaysOn;

        ChipContext(Circuit circuit, ChipDecl decl)
        {
            this.circuit = circuit;
            this.decl = decl;
        }
    }

    private Circuit compileChip(ChipDecl decl)
    {
        String key = decl.implicit() ? "\u0000main" : decl.name().text();
        Circuit done = compiled.get(key);
        if (done != null) return done;
        Circuit circuit = new Circuit(decl.implicit() ? "main" : decl.name().text());
        ChipContext cx = new ChipContext(circuit, decl);

        Set<String> ports = new HashSet<>();
        for (Name in : decl.inputs())
        {
            if (!ports.add(in.text())) { error(in, "'" + in.text() + "' is listed twice."); continue; }
            Binding b = new Binding();
            b.kind = BindKind.INPUT;
            b.name = in;
            b.port = circuit.inputs.size();
            circuit.inputs.add(in.text());
            cx.scope.put(in.text(), b);
        }
        for (Name out : decl.outputs())
        {
            if (!ports.add(out.text()))
            {
                error(out, "'" + out.text() + "' is already " + (circuit.inputs.contains(out.text()) ? "an input" : "listed") +
                           ". A port can't be both an input and an output.");
                continue;
            }
            circuit.outputs.add(out.text());
            circuit.outputDrivers.add(null);
        }

        for (Stmt stmt : decl.body()) statement(cx, stmt);

        // Resolve every name used before it was defined, then drive the outputs.
        for (Object[] p : cx.pending)
        {
            Src src = resolve(cx, (Ref) p[2]);
            if (src != null) ((Node) p[0]).setInput((Integer) p[1], src);
        }
        for (int i = 0; i < circuit.outputs.size(); i++)
        {
            String out = circuit.outputs.get(i);
            Binding b = cx.scope.get(out);
            Name where = decl.outputs().stream().filter(n -> n.text().equals(out)).findFirst().orElse(decl.name());
            if (b == null)
            {
                error(where, "Output '" + out + "' is never given a value. Add a line like: " + out + " = ...");
                continue;
            }
            b.used = true;
            if (b.kind == BindKind.MULTI && b.members.size() != 1)
            {
                error(b.name, "Output '" + out + "' is given a part that has " + b.members.size() + " outputs" + listOf(b.members) +
                              " Pick one, eg. " + out + " = " + (b.node.kind == Kind.CHIP ? b.node.chip.name + "(...)." : "s.") +
                              (b.members.isEmpty() ? "?" : b.members.get(0)));
                continue;
            }
            Src src = resolve(cx, new Ref(where, null, where.line(), where.column()));
            if (src == null) continue;
            if (src.isInput())
            {
                // A wire can't go straight from an input port to an output port: pass it through a one-input OR.
                Node buffer = circuit.add(Kind.OR, where.line(), where.column());
                buffer.label = out;
                buffer.setInput(0, src);
                src = Src.of(buffer, 0);
            }
            else if (src.node.label.isEmpty()) src.node.label = out;
            circuit.outputDrivers.set(i, src);
        }
        for (Binding b : cx.scope.values())
            if (!b.used && b.kind != BindKind.INPUT && !circuit.outputs.contains(b.name.text()))
                warnings.add(Diagnostic.warning(b.name.line(), b.name.column(), "'" + b.name.text() + "' is never used."));
        for (Binding b : cx.scope.values())
            if (!b.used && b.kind == BindKind.INPUT)
                warnings.add(Diagnostic.warning(b.name.line(), b.name.column(), "Input '" + b.name.text() + "' is never used."));
        compiled.put(key, circuit);
        return circuit;
    }

    private void statement(ChipContext cx, Stmt stmt)
    {
        if (stmt instanceof Assign a) assign(cx, a);
        else if (stmt instanceof TagStmt t)
        {
            {
                Node tag = cx.circuit.add(Kind.TAG, t.line(), t.column());
                tag.text = t.label();
                tag.label = t.label();
                tag.color = t.color();
                if (t.color() < 0 || t.color() > 15)
                    error(t.line(), t.column(), "Tag colours go from 0 to 15.");
                connect(cx, tag, 0, eval(cx, t.value()));
            }
        }
        else if (stmt instanceof SequenceStmt q) sequence(cx, q);
        else if (stmt instanceof ActionStmt a)
        {
            Call call = a.call();
            String fn = call.name().text();
            if (!ACTIONS.contains(fn))
            {
                if (BUILTINS.contains(fn) || chips.containsKey(fn))
                    error(call.line(), call.column(), fn + "(...) gives a signal, so on its own it does nothing: give it a name, eg. x = " + fn + "(...)");
                else error(call.name(), "There's no part called '" + fn + "'." + suggest(fn, cx));
                return;
            }
            if (call.member() != null) { error(call.member(), fn + "(...) has no outputs."); return; }
            builtin(cx, call);
        }
    }

    /** Names of a multi-output built-in's outputs, or null if it has one output. */
    private static List<String> builtinMembers(String fn, Node node)
    {
        if (fn.equals("split")) return List.of("pos", "neg");
        if (fn.equals("selector") || (fn.equals("random") && node.outputs > 1))
        {
            List<String> names = new ArrayList<>();
            for (int i = 0; i < node.outputs; i++) names.add("out" + i);
            return names;
        }
        return null;
    }

    private void assign(ChipContext cx, Assign a)
    {
        for (Name target : a.targets()) if (!checkTarget(cx, target)) return;
        if (a.targets().size() > 1)
        {
            if (!(a.value() instanceof Call call) || call.member() != null || !chips.containsKey(call.name().text()))
            {
                error(a.line(), a.column(), "Only a call to a chip with several outputs can be given several names, eg. open, moving = door(a, b)");
                return;
            }
            Node node = chipCall(cx, call);
            if (node == null) { poison(cx, a.targets()); return; }
            if (node.chip.outputs.size() != a.targets().size())
            {
                error(call.line(), call.column(), "Chip '" + call.name().text() + "' has " + node.chip.outputs.size() + " output(s) (" +
                    String.join(", ", node.chip.outputs) + "), but " + a.targets().size() + " names are given.");
                return;
            }
            node.label = String.join(",", a.targets().stream().map(Name::text).toList());
            for (int i = 0; i < a.targets().size(); i++)
                bindValue(cx, a.targets().get(i), new Val(Src.of(node, i), null));
            return;
        }
        Name target = a.targets().get(0);
        // A chip call, selector or sequence bound to one name keeps all its outputs (name.output).
        if (a.value() instanceof Call call && call.member() == null)
        {
            String fn = call.name().text();
            if (chips.containsKey(fn))
            {
                Node node = chipCall(cx, call);
                if (node == null) { poison(cx, a.targets()); return; }
                node.label = target.text();
                bindMulti(cx, target, node, node.chip.outputs);
                return;
            }
            if (fn.equals("selector") || fn.equals("split") || fn.equals("random"))
            {
                Node node = builtin(cx, call);
                if (node == null) { poison(cx, a.targets()); return; }
                node.label = target.text();
                List<String> names = builtinMembers(fn, node);
                if (names == null) bindValue(cx, target, new Val(Src.of(node, 0), null));
                else bindMulti(cx, target, node, names);
                return;
            }
        }
        Val v = eval(cx, a.value());
        if (v == null) { poison(cx, a.targets()); return; }
        if (v.src() != null && v.src().node != null && v.src().node.label.isEmpty()) v.src().node.label = target.text();
        bindValue(cx, target, v);
    }

    /** Binds names whose definition failed, so later uses don't add more errors. */
    private void poison(ChipContext cx, List<Name> names)
    {
        for (Name n : names)
        {
            if (cx.scope.containsKey(n.text())) continue;
            Binding b = new Binding();
            b.kind = BindKind.VALUE;
            b.name = n;
            b.poisoned = true;
            b.used = true;
            cx.scope.put(n.text(), b);
        }
    }

    private boolean checkTarget(ChipContext cx, Name target)
    {
        if (target.text().equals("on"))
        {
            error(target, "'on' is the always-on signal in L#, so it can't be given a value. Use another name.");
            return false;
        }
        Binding existing = cx.scope.get(target.text());
        if (existing != null)
        {
            if (existing.kind == BindKind.INPUT)
                error(target, "'" + target.text() + "' is an input of this chip, so it can't be given a value here. Use another name.");
            else
                error(target, "'" + target.text() + "' already has a value (line " + existing.name.line() + "). " +
                              "A name is one wire, so it can only be defined once; combine the values with 'or'.");
            return false;
        }
        if (BUILTINS.contains(target.text()) || chips.containsKey(target.text()))
            warnings.add(Diagnostic.warning(target.line(), target.column(), "'" + target.text() + "' is also the name of " +
                (chips.containsKey(target.text()) ? "a chip" : "a built-in part") + "; consider another name."));
        return true;
    }

    private void bindValue(ChipContext cx, Name name, Val v)
    {
        Binding b = new Binding();
        b.kind = BindKind.VALUE;
        b.name = name;
        b.value = v;
        cx.scope.put(name.text(), b);
    }

    private void bindMulti(ChipContext cx, Name name, Node node, List<String> members)
    {
        Binding b = new Binding();
        b.kind = BindKind.MULTI;
        b.name = name;
        b.node = node;
        b.members = members;
        cx.scope.put(name.text(), b);
    }

    private void sequence(ChipContext cx, SequenceStmt q)
    {
        if (!checkTarget(cx, q.target())) return;
        List<Step> steps = q.steps();
        if (steps.isEmpty()) return;
        if (steps.size() > MAX_SELECTOR_OUTPUTS)
        {
            error(q.line(), q.column(), "A sequence can have at most " + MAX_SELECTOR_OUTPUTS + " steps (it's built on one selector). Split it into two sequences.");
            return;
        }
        if (steps.size() < 2)
        {
            error(q.line(), q.column(), "A sequence needs at least 2 steps.");
            return;
        }
        Set<String> seen = new HashSet<>();
        List<String> names = new ArrayList<>();
        for (Step step : steps)
        {
            if (!seen.add(step.name().text())) error(step.name(), "Step '" + step.name().text() + "' is listed twice.");
            names.add(step.name().text());
        }
        Node selector = cx.circuit.add(Kind.SELECTOR, q.line(), q.column());
        selector.label = q.target().text();
        selector.outputs = steps.size();
        selector.param = steps.size();
        List<Val> done = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++)
        {
            Step step = steps.get(i);
            boolean last = i == steps.size() - 1;
            Src active = Src.of(selector, i);
            Val finished = null;
            switch (step.kind())
            {
                case WAIT ->
                {
                    Node timer = timerNode(cx, step.seconds(), step.name().line(), step.name().column());
                    if (timer == null) continue;
                    timer.label = step.name().text();
                    timer.setInput(0, active);
                    // Reset the timer from its own output (as game-saved logic does), so it's ready for the next round.
                    timer.setInput(1, Src.of(timer, 0));
                    finished = new Val(Src.of(timer, 0), null);
                }
                case UNTIL ->
                {
                    Node and = cx.circuit.add(Kind.AND, step.name().line(), step.name().column());
                    and.label = step.name().text() + " done";
                    and.setInput(0, active);
                    connect(cx, and, 1, eval(cx, step.until()));
                    finished = new Val(Src.of(and, 0), null);
                }
                case HOLD ->
                {
                    if (!last || q.loop())
                        error(step.name(), "Step '" + step.name().text() + "' never finishes, so the sequence would stop here. " +
                                           "Give it 'wait <seconds>' or 'until <signal>' (only the last step of a sequence without 'loop' may wait forever).");
                }
            }
            if (finished == null) continue;
            if (last && !q.loop())
            {
                warnings.add(Diagnostic.warning(step.name().line(), step.name().column(), "The last step's '" +
                    (step.kind() == StepKind.WAIT ? "wait" : "until") + "' does nothing because the sequence doesn't 'loop'; it stays on '" +
                    step.name().text() + "'. Add 'loop' as the last line to go back to the first step."));
                continue;
            }
            done.add(finished);
        }
        if (done.size() == 1) connect(cx, selector, 0, done.get(0));
        else if (done.size() > 1)
        {
            Node or = cx.circuit.add(Kind.OR, q.line(), q.column());
            or.label = q.target().text() + " next";
            for (int i = 0; i < done.size(); i++) connect(cx, or, i, done.get(i));
            selector.setInput(0, Src.of(or, 0));
        }
        bindMulti(cx, q.target(), selector, names);
    }

    // ----------------------------------------------------------------- expressions

    private Val eval(ChipContext cx, Expr e)
    {
        if (e instanceof Ref r) return new Val(null, r);
        if (e instanceof Not n)
        {
            {
                Node node = cx.circuit.add(Kind.NOT, n.line(), n.column());
                connect(cx, node, 0, eval(cx, n.operand()));
                return new Val(Src.of(node, 0), null);
            }
        }
        if (e instanceof Neg n) return negate(cx, eval(cx, n.operand()), n.line(), n.column());
        if (e instanceof Binary b && (b.op().equals("+") || b.op().equals("-")))
        {
            // Analog maths with the Direction Combiner: output = (+ input) - (- input).
            Val left = eval(cx, b.operands().get(0)), right = eval(cx, b.operands().get(1));
            if (b.op().equals("+")) right = negate(cx, right, b.line(), b.column());
            Node comb = cx.circuit.add(Kind.COMBINE, b.line(), b.column());
            connect(cx, comb, 0, left);
            connect(cx, comb, 1, right);
            return new Val(Src.of(comb, 0), null);
        }
        if (e instanceof Binary b)
        {
            {
                if (b.op().equals("xor"))
                {
                    // XOR gates take two inputs: chain a xor b xor c as (a xor b) xor c.
                    Val acc = eval(cx, b.operands().get(0));
                    for (int i = 1; i < b.operands().size(); i++)
                    {
                        Node node = cx.circuit.add(Kind.XOR, b.line(), b.column());
                        connect(cx, node, 0, acc);
                        connect(cx, node, 1, eval(cx, b.operands().get(i)));
                        acc = new Val(Src.of(node, 0), null);
                    }
                    return acc;
                }
                Kind kind = b.op().equals("and") ? Kind.AND : Kind.OR;
                Node node = cx.circuit.add(kind, b.line(), b.column());
                int port = 0;
                for (Expr operand : b.operands()) connect(cx, node, port++, eval(cx, operand));
                return new Val(Src.of(node, 0), null);
            }
        }
        if (e instanceof IfExpr i)
        {
            {
                // if c then a else b  =  (c and a) or (not c and b)
                Val c = eval(cx, i.condition());
                Node notC = cx.circuit.add(Kind.NOT, i.line(), i.column());
                connect(cx, notC, 0, c);
                Node whenOn = cx.circuit.add(Kind.AND, i.line(), i.column());
                connect(cx, whenOn, 0, c);
                connect(cx, whenOn, 1, eval(cx, i.then()));
                Node whenOff = cx.circuit.add(Kind.AND, i.line(), i.column());
                whenOff.setInput(0, Src.of(notC, 0));
                connect(cx, whenOff, 1, eval(cx, i.otherwise()));
                Node or = cx.circuit.add(Kind.OR, i.line(), i.column());
                or.setInput(0, Src.of(whenOn, 0));
                or.setInput(1, Src.of(whenOff, 0));
                return new Val(Src.of(or, 0), null);
            }
        }
        if (e instanceof Call c)
        {
            {
                String fn = c.name().text();
                if (chips.containsKey(fn))
                {
                    Node node = chipCall(cx, c);
                    if (node == null) return null;
                    List<String> outs = node.chip.outputs;
                    if (c.member() != null)
                    {
                        int idx = outs.indexOf(c.member().text());
                        if (idx < 0)
                        {
                            error(c.member(), "Chip '" + fn + "' has no output '" + c.member().text() + "'" + listOf(outs));
                            return null;
                        }
                        return new Val(Src.of(node, idx), null);
                    }
                    if (outs.size() != 1)
                    {
                        error(c.line(), c.column(), outs.isEmpty() ? "Chip '" + fn + "' has no outputs, so it can't be used as a value." :
                            "Chip '" + fn + "' has " + outs.size() + " outputs (" + String.join(", ", outs) + "). Name the call and pick one, " +
                            "eg. d = " + fn + "(...) then d." + outs.get(0) + ", or write " + fn + "(...)." + outs.get(0));
                        return null;
                    }
                    return new Val(Src.of(node, 0), null);
                }
                if (BUILTINS.contains(fn))
                {
                    Node node = builtin(cx, c);
                    if (node == null) return null;
                    int out = switch (fn) { case "toggle", "latch" -> 1; default -> 0; };
                    if (ACTIONS.contains(fn))
                    {
                        error(c.line(), c.column(), fn + "(...) moves things and gives no signal. Put it on its own line, eg. " + fn + "(..., go)");
                        return null;
                    }
                    List<String> members = builtinMembers(fn, node);
                    if (members != null)
                    {
                        if (c.member() == null)
                        {
                            error(c.line(), c.column(), fn + "(...) has several outputs (" + String.join(", ", members) + "). Name it (s = " + fn + "(...)) and use s." + members.get(0) + ", or write " + fn + "(...)." + members.get(0));
                            return null;
                        }
                        out = members.indexOf(c.member().text());
                        if (out < 0) { error(c.member(), fn + "(...) has no output '" + c.member().text() + "'" + listOf(members)); return null; }
                    }
                    else if (c.member() != null)
                    {
                        error(c.member(), fn + "(...) has one output, so it has no '." + c.member().text() + "'.");
                        return null;
                    }
                    return new Val(Src.of(node, out), null);
                }
                String suggestion = suggest(fn, cx);
                error(c.name(), "There's no chip or built-in part called '" + fn + "'." + suggestion);
                return null;
            }
        }
        if (e instanceof Num n)
        {
            error(n.line(), n.column(), "A number can't be used as a signal here. Numbers are for settings, eg. timer(2, start) or counter(5, up).");
            return null;
        }
        Str str = (Str) e;
        error(str.line(), str.column(), "Text can't be used as a signal here. Text is for labels, eg. tag_sensor(\"door\").");
        return null;
    }

    private int memberIndex(Name member, int outputs)
    {
        String m = member.text();
        if (m.startsWith("out"))
        {
            try
            {
                int i = Integer.parseInt(m.substring(3));
                if (i >= 0 && i < outputs) return i;
            }
            catch (NumberFormatException ignored) { }
        }
        error(member, "This selector's outputs are out0 to out" + (outputs - 1) + ".");
        return -1;
    }

    private Node chipCall(ChipContext cx, Call c)
    {
        ChipDecl decl = chips.get(c.name().text());
        Circuit chip = compileChip(decl);
        if (chip == null) return null;
        if (c.args().size() != decl.inputs().size())
        {
            error(c.line(), c.column(), "Chip '" + decl.name().text() + "' takes " + decl.inputs().size() + " input(s)" +
                (decl.inputs().isEmpty() ? "" : " (" + String.join(", ", decl.inputs().stream().map(Name::text).toList()) + ")") +
                ", but " + c.args().size() + " " + (c.args().size() == 1 ? "is" : "are") + " given.");
            return null;
        }
        Node node = cx.circuit.add(Kind.CHIP, c.line(), c.column());
        node.chip = chip;
        node.outputs = chip.outputs.size();
        node.label = decl.name().text();
        // Port 0 of a microchip is its on/off input (left unwired: always on); its own inputs start at port 1.
        for (int i = 0; i < c.args().size(); i++) connect(cx, node, i + 1, eval(cx, c.args().get(i)));
        return node;
    }

    private Node builtin(ChipContext cx, Call c)
    {
        String fn = c.name().text();
        List<Expr> args = c.args();
        switch (fn)
        {
            case "toggle":
            {
                if (!arity(c, 1, 1, "toggle(signal): flips its output each time the signal turns on")) return null;
                // A 2-output selector: each pulse on its cycle input (port 0) moves to the other output.
                Node sel = selectorNode(cx, 2, c);
                connect(cx, sel, 0, eval(cx, args.get(0)));
                return sel;
            }
            case "latch":
            {
                if (!arity(c, 2, 2, "latch(set, reset): turns on when set turns on, off when reset turns on")) return null;
                // Selector port 1+k selects output k: set -> output 1 (on), reset -> output 0 (off).
                Node sel = selectorNode(cx, 2, c);
                connect(cx, sel, 2, eval(cx, args.get(0)));
                connect(cx, sel, 1, eval(cx, args.get(1)));
                return sel;
            }
            case "timer":
            case "wait":
            {
                if (!arity(c, 2, 3, fn + "(seconds, start[, reset]): turns on once start has been on for that long")) return null;
                Double seconds = number(args.get(0), "the time in seconds");
                if (seconds == null) return null;
                Node timer = timerNode(cx, seconds, c.line(), c.column());
                if (timer == null) return null;
                connect(cx, timer, 0, eval(cx, args.get(1)));
                if (args.size() > 2) connect(cx, timer, 1, eval(cx, args.get(2)));
                return timer;
            }
            case "counter":
            {
                if (!arity(c, 2, 3, "counter(target, up[, reset]): turns on after up has turned on 'target' times")) return null;
                Double target = number(args.get(0), "the target count");
                if (target == null) return null;
                if (target < 1 || target != Math.floor(target) || target > 999)
                {
                    error(args.get(0).line(), args.get(0).column(), "The target count must be a whole number from 1 to 999.");
                    return null;
                }
                Node counter = cx.circuit.add(Kind.COUNTER, c.line(), c.column());
                counter.param = target;
                connect(cx, counter, 0, eval(cx, args.get(1)));
                if (args.size() > 2) connect(cx, counter, 1, eval(cx, args.get(2)));
                return counter;
            }
            case "selector":
            {
                if (!arity(c, 2, 2, "selector(outputs, next): moves to the next output each time 'next' turns on")) return null;
                Double n = number(args.get(0), "the number of outputs");
                if (n == null) return null;
                if (n < 2 || n > MAX_SELECTOR_OUTPUTS || n != Math.floor(n))
                {
                    error(args.get(0).line(), args.get(0).column(), "A selector has 2 to " + MAX_SELECTOR_OUTPUTS + " outputs.");
                    return null;
                }
                Node sel = selectorNode(cx, n.intValue(), c);
                connect(cx, sel, 0, eval(cx, args.get(1)));
                return sel;
            }
            case "tag_sensor":
            {
                if (!arity(c, 1, 2, "tag_sensor(\"label\"[, colour]): on while a tag with that label is nearby")) return null;
                if (!(args.get(0) instanceof Str label))
                {
                    error(args.get(0).line(), args.get(0).column(), "tag_sensor needs the tag's label in quotes, eg. tag_sensor(\"door\").");
                    return null;
                }
                int color = 0;
                if (args.size() > 1)
                {
                    Double col = number(args.get(1), "the tag colour (0-15)");
                    if (col == null) return null;
                    color = col.intValue();
                    if (color < 0 || color > 15) { error(args.get(1).line(), args.get(1).column(), "Tag colours go from 0 to 15."); return null; }
                }
                Node sensor = cx.circuit.add(Kind.TAG_SENSOR, c.line(), c.column());
                sensor.text = label.value();
                sensor.label = label.value();
                sensor.color = color;
                return sensor;
            }
            case "battery":
            {
                if (!arity(c, 1, 1, "battery(percent): a constant signal from -100 to 100 (%)")) return null;
                Double pct = number(args.get(0), "the battery's strength in %, -100 to 100");
                if (pct == null) return null;
                if (pct < -100 || pct > 100) { error(args.get(0).line(), args.get(0).column(), "A battery goes from -100 to 100 (%)."); return null; }
                Node bat = cx.circuit.add(Kind.ALWAYS_ON, c.line(), c.column());
                bat.param = pct / 100.0;
                bat.label = trim(pct) + "%";
                return bat;
            }
            case "split":
            {
                if (!arity(c, 1, 1, "split(signal): .pos is its positive part, .neg its negative part")) return null;
                Node split = cx.circuit.add(Kind.SPLIT, c.line(), c.column());
                split.outputs = 2;
                connect(cx, split, 0, eval(cx, args.get(0)));
                return split;
            }
            case "combine":
            {
                if (!arity(c, 2, 2, "combine(plus, minus): plus minus minus, from -100% to 100%")) return null;
                Node comb = cx.circuit.add(Kind.COMBINE, c.line(), c.column());
                connect(cx, comb, 0, eval(cx, args.get(0)));
                connect(cx, comb, 1, eval(cx, args.get(1)));
                return comb;
            }
            case "min":
            case "max":
            {
                if (c.args().size() < 2) { error(c.line(), c.column(), fn + " needs at least 2 signals, eg. " + fn + "(a, b)"); return null; }
                // LBP's gates are analog: AND gives the smallest input, OR the largest.
                Node gate = cx.circuit.add(fn.equals("min") ? Kind.AND : Kind.OR, c.line(), c.column());
                for (int i = 0; i < args.size(); i++) connect(cx, gate, i, eval(cx, args.get(i)));
                return gate;
            }
            case "random":
            {
                String usage = "random(outputs, on, off[, enable]) or random(outputs, on_min, on_max, off_min, off_max[, enable]); times in seconds";
                int nums = 0;
                while (nums < args.size() && args.get(nums) instanceof Num) nums++;
                if ((nums != 3 && nums != 5) || args.size() - nums > 1)
                {
                    error(c.line(), c.column(), "random takes 3 or 5 numbers and an optional enable signal. Usage: " + usage);
                    return null;
                }
                double n = ((Num) args.get(0)).value();
                if (n < 1 || n > MAX_SELECTOR_OUTPUTS || n != Math.floor(n))
                {
                    error(args.get(0).line(), args.get(0).column(), "A randomiser has 1 to " + MAX_SELECTOR_OUTPUTS + " outputs.");
                    return null;
                }
                double[] t = new double[4];
                for (int i = 0; i < 4; i++)
                {
                    Num num = (Num) args.get(nums == 3 ? 1 + i / 2 : 1 + i);
                    if (num.value() < 0 || num.value() > 3600) { error(num.line(), num.column(), "Randomiser times go from 0 to 3600 seconds."); return null; }
                    t[i] = Math.round(num.value() * FRAMES_PER_SECOND);
                }
                if (t[0] > t[1] || t[2] > t[3]) { error(c.line(), c.column(), "Each minimum time must be no more than its maximum."); return null; }
                Node rnd = cx.circuit.add(Kind.RANDOM, c.line(), c.column());
                rnd.outputs = (int) n;
                rnd.param = n;
                rnd.values = t;
                if (args.size() > nums) connect(cx, rnd, 0, eval(cx, args.get(nums)));
                return rnd;
            }
            case "proximity":
            {
                if (!arity(c, 1, 2, "proximity(radius[, angle]): on while a player is within radius grid squares (angle in degrees, 360 = all round)")) return null;
                Double radius = number(args.get(0), "the radius in grid squares");
                if (radius == null) return null;
                double angle = 360;
                if (args.size() > 1)
                {
                    Double a = number(args.get(1), "the sensing angle in degrees");
                    if (a == null) return null;
                    angle = a;
                }
                if (radius <= 0 || radius > 1000) { error(args.get(0).line(), args.get(0).column(), "The radius goes from above 0 to 1000 grid squares."); return null; }
                if (angle <= 0 || angle > 360) { error(c.line(), c.column(), "The angle goes from above 0 to 360 degrees."); return null; }
                Node sensor = cx.circuit.add(Kind.PROXIMITY, c.line(), c.column());
                sensor.values = new double[] { radius * GRID, angle / 2 };
                return sensor;
            }
            case "rotator":
            {
                if (!arity(c, 2, 2, "rotator(degrees_per_second, signal): spins the object the chip is on (speed scaled by the signal)")) return null;
                Double speed = number(args.get(0), "the speed in degrees per second");
                if (speed == null) return null;
                if (Math.abs(speed) > 3600) { error(args.get(0).line(), args.get(0).column(), "Rotator speeds go up to 3600 degrees per second."); return null; }
                Node rot = cx.circuit.add(Kind.ROTATOR, c.line(), c.column());
                rot.outputs = 0;
                rot.param = Math.toRadians(speed);
                rot.label = trim(speed) + "°/s";
                connect(cx, rot, 0, eval(cx, args.get(1)));
                return rot;
            }
            case "mover":
            {
                if (!arity(c, 3, 3, "mover(x_speed, y_speed, signal): moves the object the chip is on, in grid squares per second (scaled by the signal)")) return null;
                Double x = number(args.get(0), "the left/right speed in grid squares per second");
                Double y = x == null ? null : number(args.get(1), "the up/down speed in grid squares per second");
                if (y == null) return null;
                if (Math.abs(x) > 100 || Math.abs(y) > 100) { error(c.line(), c.column(), "Mover speeds go up to 100 grid squares per second."); return null; }
                Node mov = cx.circuit.add(Kind.MOVER, c.line(), c.column());
                mov.outputs = 0;
                mov.values = new double[] { x * GRID, y * GRID };
                mov.label = trim(x) + "," + trim(y);
                connect(cx, mov, 0, eval(cx, args.get(2)));
                return mov;
            }
            default:
                return null;
        }
    }

    /** -x: split the signal and cross its halves into a combiner (the Creator's Toolkit's own way to reverse a direction). */
    private Val negate(ChipContext cx, Val v, int line, int column)
    {
        if (v == null) return null;
        Node split = cx.circuit.add(Kind.SPLIT, line, column);
        split.outputs = 2;
        connect(cx, split, 0, v);
        Node comb = cx.circuit.add(Kind.COMBINE, line, column);
        comb.setInput(0, Src.of(split, 1));
        comb.setInput(1, Src.of(split, 0));
        comb.label = "-";
        return new Val(Src.of(comb, 0), null);
    }

    private Node selectorNode(ChipContext cx, int outputs, Call c)
    {
        Node sel = cx.circuit.add(Kind.SELECTOR, c.line(), c.column());
        sel.outputs = outputs;
        sel.param = outputs;
        return sel;
    }

    private Node timerNode(ChipContext cx, double seconds, int line, int column)
    {
        int frames = (int) Math.round(seconds * FRAMES_PER_SECOND);
        if (seconds <= 0 || frames < 1)
        {
            error(line, column, "A timer needs a time above 0 seconds (the shortest is 1 frame, 1/30 s).");
            return null;
        }
        if (seconds > 3600)
        {
            error(line, column, "Timers in L# go up to 3600 seconds.");
            return null;
        }
        if (Math.abs(frames - seconds * FRAMES_PER_SECOND) > 1e-6)
            warnings.add(Diagnostic.warning(line, column, String.format(Locale.ROOT,
                "The game counts time in frames (1/30 s), so %s s becomes %.2f s.", trim(seconds), frames / (double) FRAMES_PER_SECOND)));
        Node timer = cx.circuit.add(Kind.TIMER, line, column);
        timer.param = frames / (double) FRAMES_PER_SECOND;
        return timer;
    }

    private static String trim(double d)
    {
        return d == Math.floor(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    private boolean arity(Call c, int min, int max, String usage)
    {
        int n = c.args().size();
        if (n >= min && n <= max) return true;
        error(c.line(), c.column(), c.name().text() + " takes " + (min == max ? String.valueOf(min) : min + " or " + max) +
                                    " value(s), but " + n + " " + (n == 1 ? "is" : "are") + " given. Usage: " + usage);
        return false;
    }

    private Double number(Expr e, String what)
    {
        if (e instanceof Num n) return n.value();
        error(e.line(), e.column(), "Expected a number here (" + what + ").");
        return null;
    }

    private void connect(ChipContext cx, Node node, int port, Val v)
    {
        if (v == null) return;
        if (v.src() != null) node.setInput(port, v.src());
        else
        {
            node.setInput(port, null);
            cx.pending.add(new Object[] { node, port, v.pending() });
        }
    }

    /** Looks a name up once the whole chip has been read (so names can be used before they're defined). */
    private Src resolve(ChipContext cx, Ref ref)
    {
        Binding b = cx.scope.get(ref.name().text());
        if (b == null && ref.name().text().equals("on") && ref.member() == null)
        {
            // 'on' is a constant: one Always On part per chip, shared by everything that uses it.
            if (cx.alwaysOn == null)
            {
                cx.alwaysOn = cx.circuit.add(Kind.ALWAYS_ON, ref.line(), ref.column());
                cx.alwaysOn.label = "on";
                cx.alwaysOn.param = 1;
            }
            return Src.of(cx.alwaysOn, 0);
        }
        if (b == null)
        {
            error(ref.name(), "'" + ref.name().text() + "' isn't defined in " +
                (cx.decl.implicit() ? "this script" : "chip '" + cx.decl.name().text() + "'") + "." + suggest(ref.name().text(), cx));
            return null;
        }
        b.used = true;
        if (b.poisoned) return null;
        switch (b.kind)
        {
            case INPUT:
                if (ref.member() != null) { error(ref.member(), "Input '" + b.name.text() + "' is a single signal; it has no '." + ref.member().text() + "'."); return null; }
                return Src.input(b.port);
            case MULTI:
            {
                if (ref.member() == null)
                {
                    if (b.members.size() == 1) return Src.of(b.node, 0);
                    error(ref.name(), "'" + b.name.text() + "' has several outputs" + listOf(b.members) + " Pick one, eg. " + b.name.text() + "." +
                        (b.members.isEmpty() ? "?" : b.members.get(0)));
                    return null;
                }
                int idx = b.members.indexOf(ref.member().text());
                if (idx < 0)
                {
                    error(ref.member(), "'" + b.name.text() + "' has no output '" + ref.member().text() + "'" + listOf(b.members));
                    return null;
                }
                return Src.of(b.node, idx);
            }
            default:
            {
                if (ref.member() != null)
                {
                    error(ref.member(), "'" + b.name.text() + "' is a single signal; it has no '." + ref.member().text() + "'.");
                    return null;
                }
                if (b.resolved != null) return b.resolved;
                if (b.value.src() != null) return b.resolved = b.value.src();
                if (b.resolving)
                {
                    error(b.name, "'" + b.name.text() + "' is defined as itself (through other names only), so it has no part to come from.");
                    return null;
                }
                b.resolving = true;
                Src s = resolve(cx, b.value.pending());
                b.resolving = false;
                return b.resolved = s;
            }
        }
    }

    private static String listOf(List<String> names)
    {
        return names.isEmpty() ? " (it has none)." : " (it has: " + String.join(", ", names) + ").";
    }

    private String suggest(String name, ChipContext cx)
    {
        String best = null;
        int bestDistance = 3;
        List<String> candidates = new ArrayList<>(cx.scope.keySet());
        candidates.addAll(chips.keySet());
        candidates.addAll(BUILTINS);
        for (String c : candidates)
        {
            int d = distance(name.toLowerCase(Locale.ROOT), c.toLowerCase(Locale.ROOT));
            if (d < bestDistance) { bestDistance = d; best = c; }
        }
        return best == null ? "" : " Did you mean '" + best + "'?";
    }

    private static int distance(String a, String b)
    {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++)
        {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++)
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }

    private void error(Name name, String message)
    {
        error(name.line(), name.column(), message);
    }

    private void error(int line, int column, String message)
    {
        errors.add(Diagnostic.error(line, column, message));
    }
}
