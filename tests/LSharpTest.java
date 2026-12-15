import cwlib.enums.Part;
import cwlib.enums.SwitchType;
import cwlib.resources.RPlan;
import cwlib.structs.things.Thing;
import cwlib.structs.things.components.switches.SwitchOutput;
import cwlib.structs.things.components.switches.SwitchTarget;
import cwlib.structs.things.parts.PMicrochip;
import cwlib.structs.things.parts.PPhysicsTweak;
import cwlib.structs.things.parts.PSwitch;
import cwlib.structs.things.parts.PSwitchKey;
import cwlib.types.SerializedResource;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;
import cwlib.types.mods.ModPlatform;
import toolkit.lsharp.*;
import toolkit.lsharp.Circuit.Kind;
import toolkit.lsharp.Circuit.Node;
import toolkit.lsharp.Circuit.Src;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Headless tests for L#: the parser (good scripts and friendly errors with line/column), the
 * compiler (what each construct becomes, recursion and arity errors), the layout, and a round
 * trip (every example written to a PS4 mod, reopened with cwlib, parts and wires checked against
 * the compiled circuit). Optional reference plans saved by the game (eg. a level's logic) are
 * compared field by field with what L# writes for the same part types.
 *
 *   java -cp toolkit.jar tests/LSharpTest.java [work-dir] [reference.plan|reference.mod ...]
 */
public class LSharpTest
{
    static int failures = 0;

    static void check(boolean ok, String what)
    {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception
    {
        Path work = args.length > 0 ? Path.of(args[0]) : Files.createTempDirectory("lsharp-test");
        Files.createDirectories(work);
        parser();
        compiler();
        layout();
        phase2();
        roundTrip(work);
        for (int i = 1; i < args.length; i++) reference(new File(args[i]));
        System.out.println(failures == 0 ? "ALL L# CHECKS PASSED" : failures + " FAILURE(S)");
        System.exit(failures == 0 ? 0 : 1);
    }

    // ----------------------------------------------------------------- parser

    static Diagnostic error(String src)
    {
        try
        {
            Compiler.compile(src);
            return null;
        }
        catch (LSharpException ex)
        {
            return ex.first();
        }
    }

    static void expectError(String src, int line, int col, String fragment)
    {
        Diagnostic d = error(src);
        check(d != null && d.line() == line && (col <= 0 || d.column() == col) && d.message().contains(fragment),
            "error at " + line + ":" + col + " containing \"" + fragment + "\" -> " + d);
    }

    static void parser() throws Exception
    {
        Ast.Program p = Parser.parse("# comment\ninput a, b\noutput lamp\nlamp = a and b or not a\n");
        check(p.main() != null && p.main().inputs().size() == 2 && p.main().outputs().size() == 1, "inputs/outputs parsed");
        Ast.Assign as = (Ast.Assign) p.main().body().get(0);
        check(as.value() instanceof Ast.Binary b && b.op().equals("or") && b.operands().size() == 2 &&
              b.operands().get(0) instanceof Ast.Binary and && and.op().equals("and"), "'and' binds tighter than 'or'");
        Ast.Program chips = Parser.parse("chip f(x) -> (y, z):\n    y = x\n    z = not x\n\ninput a\noutput o\no = f(a).y\n");
        check(chips.chips().size() == 1 && chips.chips().get(0).outputs().size() == 2, "chip with 2 outputs parsed");
        Ast.Program seq = Parser.parse("output a\ns = sequence:\n    A: wait 1.5\n    B: until a\n    loop\na = s.A\n");
        Ast.SequenceStmt sq = (Ast.SequenceStmt) seq.main().body().get(0);
        check(sq.steps().size() == 2 && sq.loop() && sq.steps().get(0).seconds() == 1.5 && sq.steps().get(1).kind() == Ast.StepKind.UNTIL, "sequence parsed");
        check(Parser.parse("item \"My chip\"\noutput o\no = on\n").itemName().equals("My chip"), "item name parsed");

        expectError("input a\noutput o\no = a && a\n", 3, 7, "Use 'and'");
        expectError("input a\noutput o\no = (a and a\n", 3, 5, "never closed");
        expectError("input a\noutput o\no = a b\n", 3, 7, "end of the line");
        expectError("output o\nchip f(a) -> (b)\n    b = a\n", 2, 17, "':'");
        expectError("output o\no = \"x\n", 2, 5, "closing quote");
        expectError("output o\n  o = on\n", 2, 1, "indented");
        expectError("output if\n", 1, 8, "reserved");
    }

    // ----------------------------------------------------------------- compiler

    static Map<Kind, Integer> kinds(Circuit c)
    {
        Map<Kind, Integer> m = new EnumMap<>(Kind.class);
        for (Node n : c.nodes) m.merge(n.kind, 1, Integer::sum);
        return m;
    }

    static void compiler() throws Exception
    {
        Compiler.Result r = Compiler.compile("input a, b, c\noutput o\no = a and b and c\n");
        Node and = r.circuit().nodes.get(0);
        check(r.circuit().nodes.size() == 1 && and.kind == Kind.AND && and.inputCount() == 3, "a and b and c -> one 3-input AND");
        check(and.inputs.get(2).isInput() && and.inputs.get(2).index == 2, "third operand wired from input port 2");
        check(r.circuit().outputDrivers.get(0).node == and, "output driven by the AND");

        r = Compiler.compile("input a, b\noutput o\no = if a then b else not b\n");
        check(kinds(r.circuit()).equals(Map.of(Kind.NOT, 2, Kind.AND, 2, Kind.OR, 1)), "if/then/else -> (c and a) or (not c and b): " + kinds(r.circuit()));

        r = Compiler.compile("input a\noutput o\no = a\n");
        check(r.circuit().nodes.size() == 1 && r.circuit().nodes.get(0).kind == Kind.OR, "input straight to output goes through a 1-input OR");

        r = Compiler.compile("output o\nt = timer(2, on, t)\no = toggle(t)\n");
        Node timer = r.circuit().nodes.stream().filter(n -> n.kind == Kind.TIMER).findFirst().get();
        check(Math.round(timer.param * 30) == 60, "timer(2) = 60 frames");
        check(timer.inputs.get(1) != null && timer.inputs.get(1).node == timer, "timer reset wired to itself (feedback allowed)");
        // Every timer L# writes (timer/wait, the self-resetting blink, sequence wait steps, inside chips)
        // counts forwards: Input Action "Start Counting Forwards".
        int timers = 0, forwards = 0;
        for (Examples.Example ex : Examples.ALL)
            for (Thing th : PlanWriter.things(Compiler.compile(ex.source()).circuit(), ex.title(), "grevlar"))
                if (th != null && th.hasPart(Part.SWITCH) && ((PSwitch) th.getPart(Part.SWITCH)).type == SwitchType.TIMER)
                {
                    PSwitch s = th.getPart(Part.SWITCH);
                    timers++;
                    if (s.behavior.getValue() == 2 &&
                        s.manualActivation.activation == 1f && s.manualActivation.ternary == 1 && s.timerCount == 0f) forwards++;
                }
        check(timers == 4 && forwards == timers, "all " + timers + " example timers (blink + 3 sequence steps) count forwards (Start Counting Forwards = behavior 2, direction +1): " + forwards);
        Node toggle = r.circuit().nodes.stream().filter(n -> n.kind == Kind.SELECTOR).findFirst().get();
        check(toggle.outputs == 2 && r.circuit().outputDrivers.get(0).index == 1 && toggle.inputs.get(0).node == timer,
            "toggle -> 2-output selector: cycle port 0, value = output 1");
        check(kinds(r.circuit()).get(Kind.ALWAYS_ON) == 1, "'on' -> one Always On part");

        r = Compiler.compile("input s, x\noutput o\no = latch(s, x)\n");
        Node latch = r.circuit().nodes.get(0);
        check(latch.inputs.get(2).index == 0 && latch.inputs.get(1).index == 1, "latch: set -> port 2 (selects output 1), reset -> port 1");

        r = Compiler.compile("input u, z\noutput o\no = counter(5, u, z)\n");
        check(r.circuit().nodes.get(0).kind == Kind.COUNTER && r.circuit().nodes.get(0).param == 5, "counter target 5, up port 0, reset port 1");

        r = Compiler.compile("chip door(o, c) -> (is_open, moving):\n    is_open = latch(o, c)\n    moving = o or c\n" +
                             "input a, b\noutput x, y\nd = door(a, b)\nx = d.is_open\ny = d.moving\nd2 = door(b, a)\n");
        long chipsPlaced = r.circuit().nodes.stream().filter(n -> n.kind == Kind.CHIP).count();
        check(chipsPlaced == 2, "each call places its own copy of the chip (" + chipsPlaced + ")");
        Node d = r.circuit().nodes.get(0);
        check(d.inputs.get(0) == null && d.inputs.get(1).index == 0 && d.inputs.get(2).index == 1, "chip call: port 0 (on/off) unwired, inputs from port 1");
        check(r.circuit().outputDrivers.get(1).node == d && r.circuit().outputDrivers.get(1).index == 1, "d.moving = chip output 1");
        check(r.warnings().stream().anyMatch(w -> w.message().contains("'d2' is never used")), "unused name warned");

        r = Compiler.compile("output a, b, c\ns = sequence:\n    A: wait 1\n    B: until a\n    C: wait 2\n    loop\na = s.A\nb = s.B\nc = s.C\n");
        Map<Kind, Integer> k = kinds(r.circuit());
        check(k.get(Kind.SELECTOR) == 1 && k.get(Kind.TIMER) == 2 && k.get(Kind.AND) == 1 && k.get(Kind.OR) == 1, "sequence -> selector + timers + until AND + OR advance: " + k);
        Node sel = r.circuit().nodes.get(0);
        check(sel.inputs.get(0) != null && sel.inputs.get(0).node.kind == Kind.OR && sel.inputs.get(0).node.inputs.size() == 3, "all 3 steps' done signals advance the selector (loop)");
        r = Compiler.compile("output a\ns = sequence:\n    A: wait 1\n    B\na = s.B\n");
        check(r.circuit().nodes.get(0).inputs.get(0).node.kind == Kind.TIMER, "without loop: last step holds, one done signal goes straight to the cycle port");

        expectError("chip f(a) -> (b):\n    b = f(a)\noutput o\no = f(on)\n", 2, 9, "calls itself");
        expectError("chip f(a) -> (b):\n    b = g(a)\nchip g(a) -> (b):\n    b = f(a)\noutput o\no = f(on)\n", 4, 9, "circle");
        expectError("input a\noutput o\no = tiemr(1, a)\n", 3, 5, "Did you mean 'timer'");
        expectError("input a\noutput o\no = a and lamp\n", 3, 11, "'lamp' isn't defined");
        expectError("input a\noutput o\no = timer(1)\n", 3, 5, "takes 2 or 3");
        expectError("chip f(a, b) -> (x, y):\n    x = a\n    y = b\noutput o\no = f(on, on)\n", 5, 1, "2 outputs");
        expectError("input a\noutput o\no = a\no = not a\n", 4, 1, "already has a value");
        expectError("input a\noutput o\na = on\no = a\n", 3, 1, "is an input");
        expectError("output o\n", 1, 8, "never given a value");
        expectError("output o\nx = y\ny = x\no = x\n", 2, 1, "defined as itself");
        expectError("output o\ns = sequence:\n    A\n    B: wait 1\n    loop\no = s.A\n", 3, 5, "never finishes");
        expectError("output o\no = counter(0, on)\n", 2, 13, "whole number");
        expectError("", 1, 1, "nothing to compile");
    }

    // ----------------------------------------------------------------- layout

    static void layout() throws Exception
    {
        Compiler.Result r = Compiler.compile("input a, b\noutput o\nx = a and b\ny = not x\no = y or a\n");
        Map<String, Node> byLabel = new HashMap<>();
        for (Node n : r.circuit().nodes) byLabel.put(n.label, n);
        check(byLabel.get("x").layoutColumn == 0 && byLabel.get("y").layoutColumn == 1 && byLabel.get("o").layoutColumn == 2,
            "columns run inputs to outputs");
        boolean grid = true, inside = true;
        for (Node n : r.circuit().nodes)
        {
            grid &= Math.abs(n.x / Layout.GRID - Math.round(n.x / Layout.GRID)) < 1e-9 && Math.abs(n.y / Layout.GRID - Math.round(n.y / Layout.GRID)) < 1e-9;
            inside &= Math.abs(n.x) < r.circuit().halfWidth && Math.abs(n.y) < r.circuit().halfHeight;
        }
        check(grid, "parts snap to the 52.5 board grid");
        check(inside, "parts are inside the board");
        Set<String> spots = new HashSet<>();
        for (Node n : r.circuit().nodes) spots.add(n.x + "," + n.y);
        check(spots.size() == r.circuit().nodes.size(), "no two parts share a spot");
        r = Compiler.compile(Examples.ALL.get(4).source());
        check(r.circuit().nodes.get(0).kind == Kind.SELECTOR && r.circuit().nodes.get(0).layoutColumn == 0, "a sequence's selector comes first (the loop wire is the feedback one)");
    }

    // ----------------------------------------------------------------- round trip

    static void roundTrip(Path work) throws Exception
    {
        List<PlanWriter.Item> items = new ArrayList<>();
        Map<String, Circuit> circuits = new LinkedHashMap<>();
        for (Examples.Example ex : Examples.ALL)
        {
            Compiler.Result r = Compiler.compile(ex.source());
            check(r.itemName().equals(ex.title()), "example names itself: " + ex.title());
            items.add(new PlanWriter.Item(ex.title(), "test", r.circuit()));
            circuits.put(ex.title(), r.circuit());
        }
        PlanWriter.Options options = new PlanWriter.Options();
        options.title = "L# Tests";
        options.author = "grevlar";
        File out = work.resolve("lsharp-roundtrip.mod").toFile();
        PlanWriter.export(items, options, out);
        File out2 = work.resolve("lsharp-roundtrip2.mod").toFile();
        PlanWriter.export(items, options, out2);

        Mod mod = new Mod(out);
        check(mod.getConfig().getPlatform() == ModPlatform.PS4, "config.json platform is PS4");
        String config = new String(readZipEntry(out, "config.json"));
        check(config.contains("\"platform\": \"ps4\""), "config.json says \"platform\": \"ps4\"");
        check(!mod.getConfig().ID.equals(new Mod(out2).getConfig().ID), "every export gets its own mod ID");
        Set<Long> guids1 = new HashSet<>(), guids2 = new HashSet<>();
        for (FileDBRow row : mod) if (row.getPath().endsWith(".plan")) guids1.add(row.getGUID().getValue());
        for (FileDBRow row : new Mod(out2)) if (row.getPath().endsWith(".plan")) guids2.add(row.getGUID().getValue());
        check(guids1.size() == items.size() && Collections.disjoint(guids1, guids2), "fresh plan GUIDs (" + guids1.size() + " plans, none reused by a second export)");
        boolean range = guids1.stream().allMatch(g -> g >= 0x900000L && g < 0xF00000L);
        check(range, "plan GUIDs are above the games' range");

        int plans = 0;
        for (FileDBRow row : mod)
        {
            if (!row.getPath().endsWith(".plan")) continue;
            plans++;
            SerializedResource res = new SerializedResource(mod.extract(row.getSHA1()));
            RPlan plan = res.loadResource(RPlan.class);
            String name = plan.inventoryData.userCreatedDetails.name;
            Circuit c = circuits.get(name);
            check(c != null, "plan " + row.getPath() + " is the item \"" + name + "\"");
            if (c == null) continue;
            check(res.getRevision().getHead() == 0x021803F9, name + ": LBP3 PS4 revision r35128313");
            check(plan.inventoryData.icon != null && mod.get(plan.inventoryData.icon.getSHA1()) != null, name + ": icon is in the mod");
            check("grevlar".equals(String.valueOf(plan.inventoryData.creator)), name + ": creator set");
            Thing[] things = plan.getThings();
            Thing top = null;
            for (Thing t : things) if (t != null && t.parent == null && t.hasPart(Part.MICROCHIP)) top = t;
            check(top != null && top.hasPart(Part.POS), name + ": one top-level microchip with a position");
            if (top == null) continue;
            check(((PMicrochip) top.getPart(Part.MICROCHIP)).name.equals(name), name + ": the chip is named after the item");
            List<String> problems = new ArrayList<>();
            compare(c, top, problems, name);
            check(problems.isEmpty(), name + ": every part and wire matches the compiled circuit (" + c.totalParts() + " parts, " + c.totalWires() + " wires)" +
                (problems.isEmpty() ? "" : " " + problems));
            int uids = 0;
            Set<Integer> seen = new HashSet<>();
            for (Thing t : things) if (t != null) { uids++; seen.add(t.UID); }
            check(seen.size() == uids, name + ": UIDs are unique");
            // Re-saving the reopened plan reproduces it byte for byte (it reads back exactly).
            RPlan again = new RPlan(PlanWriter.PS4_REVISION, PlanWriter.PS4_COMPRESSION, things, plan.inventoryData);
            byte[] reThings = again.thingData;
            check(Arrays.equals(reThings, plan.thingData), name + ": thing data re-serializes identically");
        }
        check(plans == Examples.ALL.size(), "the mod has one plan per example (" + plans + ")");
    }

    static byte[] readZipEntry(File zip, String name) throws Exception
    {
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(zip))
        {
            return z.getInputStream(z.getEntry(name)).readAllBytes();
        }
    }

    /** Checks a written microchip Thing against the circuit it came from (recursively). */
    static void compare(Circuit c, Thing chip, List<String> problems, String where)
    {
        PSwitch chipSwitch = chip.getPart(Part.SWITCH);
        PMicrochip mc = chip.getPart(Part.MICROCHIP);
        Thing board = mc.circuitBoardThing;
        PSwitch boardSwitch = board.getPart(Part.SWITCH);
        if (chipSwitch.type != SwitchType.MICROCHIP) problems.add(where + ": chip switch type " + chipSwitch.type);
        if (boardSwitch.type != SwitchType.CIRCUIT_BOARD) problems.add(where + ": board type " + boardSwitch.type);
        if (boardSwitch.outputs.length != c.inputs.size()) problems.add(where + ": board outputs " + boardSwitch.outputs.length + " != inputs " + c.inputs.size());
        if (chipSwitch.outputs.length != c.outputs.size()) problems.add(where + ": chip outputs " + chipSwitch.outputs.length + " != " + c.outputs.size());
        for (int i = 0; i < c.inputs.size(); i++)
            if (!c.inputs.get(i).equals(boardSwitch.outputs[i].userDefinedName)) problems.add(where + ": input port name " + i);
        if (mc.components.length != c.nodes.size()) { problems.add(where + ": components " + mc.components.length + " != " + c.nodes.size()); return; }
        Map<Node, Thing> things = new HashMap<>();
        for (int i = 0; i < c.nodes.size(); i++)
        {
            Node n = c.nodes.get(i);
            Thing t = mc.components[i].thing;
            things.put(n, t);
            if (t.parent != board) problems.add(where + ": part " + i + " parent");
            if (Math.abs(mc.components[i].x - n.x) > 1e-3 || Math.abs(mc.components[i].y - n.y) > 1e-3) problems.add(where + ": part " + i + " position");
            SwitchType expected = switch (n.kind)
            {
                case AND -> SwitchType.AND; case OR -> SwitchType.OR; case XOR -> SwitchType.XOR; case NOT -> SwitchType.NOT;
                case TIMER -> SwitchType.TIMER; case COUNTER -> SwitchType.COUNTDOWN; case SELECTOR -> SwitchType.SELECTOR;
                case TAG_SENSOR -> SwitchType.KEY; case CHIP -> SwitchType.MICROCHIP; case ALWAYS_ON -> SwitchType.ALWAYS_ON; case TAG -> null;
                case SPLIT -> SwitchType.SIGN_SPLIT; case COMBINE -> SwitchType.DIRECTION; case RANDOM -> SwitchType.RANDOM;
                case PROXIMITY -> SwitchType.PROXIMITY; case ROTATOR, MOVER -> null;
            };
            if (n.kind == Kind.ROTATOR || n.kind == Kind.MOVER)
            {
                if (!t.hasPart(Part.PHYSICS_TWEAK)) problems.add(where + ": tweaker " + i);
                continue;
            }
            if (n.kind == Kind.TAG)
            {
                PSwitchKey key = t.getPart(Part.SWITCH_KEY);
                if (key == null || !n.text.equals(key.name)) problems.add(where + ": tag " + i);
                continue;
            }
            PSwitch sw = t.getPart(Part.SWITCH);
            if (sw == null || sw.type != expected) { problems.add(where + ": part " + i + " is " + (sw == null ? null : sw.type) + " not " + expected); continue; }
            int bullets = switch (n.kind)
            {
                case AND, OR, XOR, NOT -> n.inputCount();
                case TIMER -> (int) Math.round(n.param * 30);
                case COUNTER -> (int) n.param;
                case SELECTOR, RANDOM -> n.outputs;
                default -> 1;
            };
            if (sw.bulletsRequired != bullets) problems.add(where + ": part " + i + " bulletsRequired " + sw.bulletsRequired + " != " + bullets);
            if (sw.outputs.length != n.outputs) problems.add(where + ": part " + i + " outputs " + sw.outputs.length);
        }
        // Wires: collect what the file says and what the circuit says, as "from -> to:port" strings.
        Set<String> expected = new TreeSet<>(), actual = new TreeSet<>();
        Map<Thing, String> ids = new HashMap<>();
        ids.put(board, "board");
        for (int i = 0; i < c.nodes.size(); i++) ids.put(things.get(c.nodes.get(i)), "n" + i);
        for (int i = 0; i < c.nodes.size(); i++)
        {
            Node n = c.nodes.get(i);
            for (int port = 0; port < n.inputs.size(); port++)
            {
                Src s = n.inputs.get(port);
                if (s == null) continue;
                expected.add((s.isInput() ? "board." + s.index : "n" + s.node.id + "." + s.index) + "->n" + i + ":" + port);
            }
        }
        for (int k = 0; k < c.outputDrivers.size(); k++)
        {
            Src s = c.outputDrivers.get(k);
            if (s != null) expected.add((s.isInput() ? "board." + s.index : "n" + s.node.id + "." + s.index) + "->board:" + k);
        }
        collect("board", boardSwitch.outputs, ids, actual);
        for (int i = 0; i < c.nodes.size(); i++)
        {
            PSwitch sw = things.get(c.nodes.get(i)).getPart(Part.SWITCH);
            if (sw != null) collect("n" + i, sw.outputs, ids, actual);
        }
        if (!expected.equals(actual)) problems.add(where + ": wires differ\n   expected " + expected + "\n   written  " + actual);
        for (int i = 0; i < c.nodes.size(); i++)
            if (c.nodes.get(i).kind == Kind.CHIP) compare(c.nodes.get(i).chip, things.get(c.nodes.get(i)), problems, where + "/" + c.nodes.get(i).chip.name);
    }

    static void collect(String from, SwitchOutput[] outputs, Map<Thing, String> ids, Set<String> into)
    {
        for (int o = 0; o < outputs.length; o++)
            for (SwitchTarget t : outputs[o].targetList)
            {
                String id = ids.get(t.thing);
                into.add(from + "." + o + "->" + (id == null ? "outside" : id) + ":" + t.port);
            }
    }

    // ----------------------------------------------------------------- phase 2: analog, randomiser, sensors, movers

    static Node only(Circuit c, Kind kind)
    {
        return c.nodes.stream().filter(n -> n.kind == kind).findFirst().orElse(null);
    }

    static Map<Kind, Thing> thingsByKind(Circuit c) throws Exception
    {
        Thing[] things = PlanWriter.things(c, "p2", "grevlar");
        Map<Long, Kind> byPlan = Map.of(73155L, Kind.XOR, 77783L, Kind.SPLIT, 73657L, Kind.COMBINE, 73799L, Kind.RANDOM,
            31752L, Kind.PROXIMITY, 73978L, Kind.ROTATOR, 78192L, Kind.MOVER, 78607L, Kind.ALWAYS_ON);
        Map<Kind, Thing> out = new EnumMap<>(Kind.class);
        for (Thing th : things) if (th != null && th.planGUID != null && byPlan.containsKey(th.planGUID.getValue())) out.putIfAbsent(byPlan.get(th.planGUID.getValue()), th);
        return out;
    }

    static void phase2() throws Exception
    {
        // Parsing: unary minus, + and -, actions on their own line.
        Ast.Program p = Parser.parse("input a, b, c\noutput o\no = a + b - c\nrotator(-90, a)\n");
        Ast.Assign as = (Ast.Assign) p.main().body().get(0);
        check(as.value() instanceof Ast.Binary b && b.op().equals("-") && b.operands().get(0) instanceof Ast.Binary inner && inner.op().equals("+"),
            "a + b - c parses as (a + b) - c");
        check(p.main().body().get(1) instanceof Ast.ActionStmt act && act.call().args().get(0) instanceof Ast.Num n && n.value() == -90,
            "rotator(-90, a) is an action statement with a negative number");
        as = (Ast.Assign) Parser.parse("input a, b\noutput o\no = not a + b\n").main().body().get(0);
        check(as.value() instanceof Ast.Not nt && nt.operand() instanceof Ast.Binary, "'not' is looser than '+': not (a + b)");

        // Analog maths.
        Compiler.Result r = Compiler.compile("input a, b\noutput o\no = a - b\n");
        check(kinds(r.circuit()).equals(Map.of(Kind.COMBINE, 1)) && only(r.circuit(), Kind.COMBINE).inputs.get(0).index == 0 &&
              only(r.circuit(), Kind.COMBINE).inputs.get(1).index == 1, "a - b -> one Direction Combiner, a on + (port 0), b on - (port 1)");
        r = Compiler.compile("input a\noutput o\no = -a\n");
        Node split = only(r.circuit(), Kind.SPLIT), comb = only(r.circuit(), Kind.COMBINE);
        check(split != null && comb != null && comb.inputs.get(0).node == split && comb.inputs.get(0).index == 1 && comb.inputs.get(1).index == 0,
            "-a -> splitter with its halves crossed into a combiner");
        r = Compiler.compile("input a, b\noutput o\no = a + b\n");
        check(kinds(r.circuit()).equals(Map.of(Kind.SPLIT, 1, Kind.COMBINE, 2)), "a + b -> a - (-b): " + kinds(r.circuit()));
        r = Compiler.compile("input a, b\noutput lo, hi\nlo = min(a, b)\nhi = max(a, b, a)\n");
        check(kinds(r.circuit()).equals(Map.of(Kind.AND, 1, Kind.OR, 1)) && only(r.circuit(), Kind.OR).inputCount() == 3, "min -> AND, max -> OR (3 inputs)");
        r = Compiler.compile("output h, q\nh = battery(50)\nq = battery(-25)\n");
        check(r.circuit().nodes.stream().filter(n -> n.kind == Kind.ALWAYS_ON).map(n -> n.param).toList().containsAll(List.of(0.5, -0.25)), "battery(50) = 0.5, battery(-25) = -0.25");
        r = Compiler.compile("input x\noutput p, n\ns = split(x)\np = s.pos\nn = s.neg\n");
        check(r.circuit().outputDrivers.get(0).index == 0 && r.circuit().outputDrivers.get(1).index == 1, "split: .pos = output 0, .neg = output 1");

        // Randomiser, sensor, movers.
        r = Compiler.compile("input e\noutput a, b\nr = random(2, 0.5, 1, 0, 2, e)\na = r.out0\nb = r.out1\n");
        Node rnd = only(r.circuit(), Kind.RANDOM);
        check(rnd.outputs == 2 && Arrays.equals(rnd.values, new double[] { 15, 30, 0, 60 }) && rnd.inputs.get(0).isInput(), "random(2, 0.5, 1, 0, 2, e): times in frames, enable on port 0");
        r = Compiler.compile("output a\na = random(1, 1, 2)\n");
        check(Arrays.equals(only(r.circuit(), Kind.RANDOM).values, new double[] { 30, 30, 60, 60 }), "random(1, on, off): one output used directly, min = max");
        r = Compiler.compile("output n\nn = proximity(4, 90)\n");
        check(Arrays.equals(only(r.circuit(), Kind.PROXIMITY).values, new double[] { 210, 45 }), "proximity(4, 90): radius 4 x 52.5, angleRange 45 (half the angle)");
        r = Compiler.compile("input go\nrotator(90, go)\nmover(2, -1, go)\n");
        check(Math.abs(only(r.circuit(), Kind.ROTATOR).param - Math.PI / 2) < 1e-9 && Arrays.equals(only(r.circuit(), Kind.MOVER).values, new double[] { 105, -52.5 }),
            "rotator 90 deg/s = pi/2 rad/s; mover (2, -1) squares/s = (105, -52.5)");
        check(r.warnings().stream().noneMatch(w -> w.message().contains("no outputs")), "a script that only moves things doesn't warn about having no outputs");

        // Friendly errors.
        expectError("input go\noutput o\no = rotator(90, go)\n", 3, 5, "gives no signal");
        expectError("input a\nsplit(a)\n", 2, 1, "gives a signal");
        expectError("output o\no = battery(150)\n", 2, 13, "-100 to 100");
        expectError("output o\no = random(2, 1)\n", 2, 5, "3 or 5 numbers");
        expectError("input a\noutput o\no = split(a) and a\n", 3, 5, "several outputs");
        expectError("input a\noutput o\no = split(a).up\n", 3, 14, "no output 'up'");
        expectError("input a\nrotater(90, a)\n", 2, 1, "Did you mean 'rotator'");

        // Game Things.
        Map<Kind, Thing> th = thingsByKind(Compiler.compile(
            "input a, b, go\noutput x, s, m, r, n, bt\nx = a xor b\ns = a - b\nm = -a\nr = random(3, 1, 0.5).out1\nn = proximity(4)\nbt = battery(-25)\n" +
            "rotator(90, go)\nmover(2, 0, go)\n").circuit());
        check(th.keySet().containsAll(EnumSet.of(Kind.XOR, Kind.SPLIT, Kind.COMBINE, Kind.RANDOM, Kind.PROXIMITY, Kind.ROTATOR, Kind.MOVER, Kind.ALWAYS_ON)),
            "every new part is written with its game plan GUID: " + th.keySet());
        PSwitch x = th.get(Kind.XOR).getPart(Part.SWITCH);
        check(x.type == SwitchType.XOR && x.bulletsRequired == 2, "XOR: plan g73155, type XOR, 2 inputs");
        PSwitch sp = th.get(Kind.SPLIT).getPart(Part.SWITCH);
        check(sp.type == SwitchType.SIGN_SPLIT && sp.outputs.length == 2, "splitter: SIGN_SPLIT with 2 outputs");
        check(((PSwitch) th.get(Kind.COMBINE).getPart(Part.SWITCH)).type == SwitchType.DIRECTION, "combiner: DIRECTION");
        PSwitch rs = th.get(Kind.RANDOM).getPart(Part.SWITCH);
        check(rs.type == SwitchType.RANDOM && rs.bulletsRequired == 3 && rs.outputs.length == 3 && rs.randomOnTimeMin == 30 && rs.randomOnTimeMax == 30 &&
              rs.randomOffTimeMin == 15 && rs.randomOffTimeMax == 15 && rs.randomPattern == 0, "randomiser: outputs, on/off times in frames, One at a Time");
        PSwitch ps = th.get(Kind.PROXIMITY).getPart(Part.SWITCH);
        check(ps.type == SwitchType.PROXIMITY && ps.radius == 210f && ps.angleRange == 180f && ps.colorIndex == 3, "player sensor: radius 210, angleRange 180");
        PSwitch bt = th.get(Kind.ALWAYS_ON).getPart(Part.SWITCH);
        check(Math.abs(bt.manualActivation.activation + 0.25f) < 1e-6 && bt.manualActivation.ternary == -1, "battery(-25): activation -0.25, ternary -1");
        PPhysicsTweak rot = th.get(Kind.ROTATOR).getPart(Part.PHYSICS_TWEAK);
        check(rot.configuration == 1 && Math.abs(rot.velRange - Math.PI / 2) < 1e-6 && rot.isLBP2PhysicsTweak && rot.gridSnap == 3, "rotator: configuration 1, velRange in rad/s, LBP3 tweaker defaults");
        PPhysicsTweak mov = th.get(Kind.MOVER).getPart(Part.PHYSICS_TWEAK);
        check(mov.configuration == 8 && mov.middleVel.x == 105f && mov.middleVel.y == 0f && mov.velRange == 28f, "advanced mover: configuration 8, middleVel = (x, y) speed");
        Thing[] all = PlanWriter.things(Compiler.compile("input go\nrotator(90, go)\n").circuit(), "w", "grevlar");
        boolean wired = false;
        for (Thing t2 : all) if (t2 != null && t2.hasPart(Part.SWITCH) && ((PSwitch) t2.getPart(Part.SWITCH)).type == SwitchType.CIRCUIT_BOARD)
            for (SwitchOutput o : ((PSwitch) t2.getPart(Part.SWITCH)).outputs)
                for (SwitchTarget tg : o.targetList) if (tg.thing != null && tg.thing.hasPart(Part.PHYSICS_TWEAK) && tg.port == 0) wired = true;
        check(wired, "the chip's input is wired to the rotator's port 0");
    }

    // ----------------------------------------------------------------- reference data

    static final String[] FIELDS = { "radius", "angleRange", "logicType", "behavior", "randomBehavior", "randomOnTimeMin",
        "randomOnTimeMax", "randomOffTimeMin", "userDefinedColour", "playSwitchAudio", "colorIndex", "activationHoldTime",
        "inverted", "requireAll", "hideInPlayMode", "includeTouching", "playerMode", "stickerSwitchMode", "isLbp3Switch" };

    /** Compares the switches L# writes with the same part types in a plan the game saved. */
    static void reference(File file) throws Exception
    {
        List<Thing[]> sets = new ArrayList<>();
        List<String> names = new ArrayList<>();
        byte[] data = Files.readAllBytes(file.toPath());
        if (data.length > 2 && data[0] == 'P' && data[1] == 'K')
        {
            Mod m = new Mod(file);
            for (FileDBRow row : m)
                if (row.getPath().endsWith(".plan"))
                {
                    SerializedResource res = new SerializedResource(m.extract(row.getSHA1()));
                    sets.add(res.loadResource(RPlan.class).getThings());
                    names.add(file.getName() + " (r" + res.getRevision().getHead() + ")");
                }
        }
        else
        {
            SerializedResource res = new SerializedResource(data);
            sets.add(res.loadResource(RPlan.class).getThings());
            names.add(file.getName() + " (r" + res.getRevision().getHead() + ")");
        }
        // What L# writes for each part type.
        Compiler.Result r = Compiler.compile("chip c(a) -> (b):\n    b = not a\ninput a, b, u\noutput o1, o2, o3, o4, o5, o6, o7\n" +
            "o1 = a and b\no2 = a or b\no3 = timer(4, a)\no4 = counter(1, u)\no5 = toggle(a)\no6 = c(b) and on\no7 = tag_sensor(\"x\")\n" +
            "output o8, o9, o10, o11\no8 = a xor b\no9 = -a\no10 = random(1, 1, 1, u)\no11 = proximity(4)\nrotator(90, a)\nmover(1, 0, a)\n");
        Thing[] ours = PlanWriter.things(r.circuit(), "ref", "grevlar");
        Map<SwitchType, PSwitch> mine = new EnumMap<>(SwitchType.class);
        Map<SwitchType, Thing> mineThings = new EnumMap<>(SwitchType.class);
        for (Thing t : ours) if (t != null && t.hasPart(Part.SWITCH)) { PSwitch s = t.getPart(Part.SWITCH); mine.putIfAbsent(s.type, s); mineThings.putIfAbsent(s.type, t); }
        Map<Long, PPhysicsTweak> myTweaks = new HashMap<>();
        for (Thing t : ours) if (t != null && t.hasPart(Part.PHYSICS_TWEAK)) myTweaks.put(t.planGUID.getValue(), t.getPart(Part.PHYSICS_TWEAK));
        for (int k = 0; k < sets.size(); k++)
        {
            boolean lbp3 = names.get(k).contains("r35128313");
            Set<Long> seen = new HashSet<>();
            for (Thing t : sets.get(k))
            {
                if (t == null || !t.hasPart(Part.PHYSICS_TWEAK) || t.planGUID == null || !myTweaks.containsKey(t.planGUID.getValue()) || !seen.add(t.planGUID.getValue())) continue;
                PPhysicsTweak theirs = t.getPart(Part.PHYSICS_TWEAK), mine2 = myTweaks.get(t.planGUID.getValue());
                List<String> diffs = new ArrayList<>();
                String[] fields = lbp3 ? new String[] { "configuration", "accelStrength", "followerPlayerMode", "maxRange", "angleRange", "stabiliser",
                    "shardPhysicsAudio", "isLBP2PhysicsTweak", "canPush", "gridSnap", "gridStrength", "tweakGravity", "localSpace", "behavior" } : new String[] { "configuration" };
                for (String f : fields)
                {
                    Field fl = PPhysicsTweak.class.getField(f);
                    if (!Objects.equals(fl.get(theirs), fl.get(mine2))) diffs.add(f + " " + fl.get(theirs) + " vs " + fl.get(mine2));
                }
                check(diffs.isEmpty(), names.get(k) + ": L#'s physics tweaker g" + t.planGUID.getValue() + " matches the game's" + (lbp3 ? "" : " (configuration; older revision)") + (diffs.isEmpty() ? "" : " " + diffs));
            }
            Map<SwitchType, Thing> theirs = new EnumMap<>(SwitchType.class);
            // Per part type, prefer a reference part with the same plan (the packs also have gadgets built on microchips).
            for (Thing t : sets.get(k))
            {
                if (t == null || !t.hasPart(Part.SWITCH)) continue;
                SwitchType type = ((PSwitch) t.getPart(Part.SWITCH)).type;
                Thing old = theirs.get(type), mineT = mineThings.get(type);
                boolean matches = mineT != null && Objects.equals(t.planGUID, mineT.planGUID);
                if (old == null || (matches && !Objects.equals(old.planGUID, mineT.planGUID))) theirs.put(type, t);
            }
            for (Map.Entry<SwitchType, PSwitch> e : mine.entrySet())
            {
                Thing ref = theirs.get(e.getKey());
                if (ref == null) continue;
                // A plan whose only microchips are other gadgets' (eg. a controlinator's) has no plain microchip to compare.
                if ((e.getKey() == SwitchType.MICROCHIP || e.getKey() == SwitchType.CIRCUIT_BOARD) &&
                    !Objects.equals(ref.planGUID, mineThings.get(e.getKey()).planGUID)) continue;
                PSwitch rs = ref.getPart(Part.SWITCH);
                List<String> diffs = new ArrayList<>();
                if (ref.planGUID != null && !ref.planGUID.equals(mineThings.get(e.getKey()).planGUID)) diffs.add("planGUID " + ref.planGUID + " vs " + mineThings.get(e.getKey()).planGUID);
                if (lbp3)
                    for (String f : FIELDS)
                    {
                        if (e.getKey() == SwitchType.TIMER && f.equals("behavior")) continue; // that plan's timers are Start Counting Backwards (3); L# writes Start Counting Forwards (2)
                        if (e.getKey() == SwitchType.KEY && (f.equals("colorIndex") || f.equals("inverted"))) continue; // the tag's colour, the sensor's Invert setting
                        if (e.getKey() == SwitchType.MICROCHIP || e.getKey() == SwitchType.CIRCUIT_BOARD) if (f.equals("userDefinedColour")) continue; // chip colour is a choice
                        Field fl = PSwitch.class.getField(f);
                        if (!Objects.equals(fl.get(rs), fl.get(e.getValue()))) diffs.add(f + " " + fl.get(rs) + " vs " + fl.get(e.getValue()));
                    }
                if (e.getKey() == SwitchType.NOT && rs.bulletsRequired != e.getValue().bulletsRequired) diffs.add("bulletsRequired");
                check(diffs.isEmpty(), names.get(k) + ": L#'s " + e.getKey() + " matches the game's" + (lbp3 ? "" : " (plan GUID; older revision)") + (diffs.isEmpty() ? "" : " " + diffs));
            }
        }
    }
}
