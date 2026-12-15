package toolkit.lsharp;

import java.util.ArrayList;
import java.util.List;

/**
 * A compiled chip: its input and output ports, the logic parts on its circuit board and the
 * wires between them. This is the signal graph; {@link Layout} gives each part a place on the
 * board and {@link PlanWriter} turns it into game Things.
 */
public final class Circuit
{
    /** The LBP logic part a node becomes. */
    public enum Kind
    {
        AND("AND"), OR("OR"), XOR("XOR"), NOT("NOT"), TIMER("Timer"), COUNTER("Counter"),
        SELECTOR("Selector"), TAG_SENSOR("Tag Sensor"), TAG("Tag"), CHIP("Microchip"), ALWAYS_ON("Battery"),
        SPLIT("Splitter"), COMBINE("Combiner"), RANDOM("Randomiser"), PROXIMITY("Player Sensor"),
        ROTATOR("Rotator"), MOVER("Advanced Mover");

        public final String label;

        Kind(String label) { this.label = label; }
    }

    /** Where a wire starts: a node's output, or one of the chip's input ports. */
    public static final class Src
    {
        public final Node node;   // null for a chip input port
        public final int index;   // node output index, or chip input port index

        private Src(Node node, int index)
        {
            this.node = node;
            this.index = index;
        }

        public static Src of(Node node, int output) { return new Src(node, output); }

        public static Src input(int port) { return new Src(null, port); }

        public boolean isInput() { return node == null; }

        @Override
        public boolean equals(Object o)
        {
            return o instanceof Src s && s.node == node && s.index == index;
        }

        @Override
        public int hashCode() { return (node == null ? 0 : node.id * 31) + index; }
    }

    public static final class Node
    {
        public final int id;
        public final Kind kind;
        /** Name shown on the part (the script identifier it computes), may be empty. */
        public String label = "";
        /** One source per input port (game port numbering, see {@link #gamePort}); null = unwired. */
        public final List<Src> inputs = new ArrayList<>();
        public int outputs = 1;
        /** Timer seconds, counter target, selector size. */
        public double param;
        /** Extra settings: randomiser {on min, on max, off min, off max} in frames; mover {x, y} speed; sensor {radius, angle}. */
        public double[] values = new double[0];
        /** Tag/tag sensor label and colour. */
        public String text = "";
        public int color;
        /** For CHIP nodes: the chip placed here (each call is its own copy). */
        public Circuit chip;
        /** Source position the node came from. */
        public int line, column;
        /** Filled by Layout: column/row and board position (game units, board centre = 0,0). */
        public int layoutColumn, layoutRow;
        public double x, y, scaleY = 1;

        Node(int id, Kind kind)
        {
            this.id = id;
            this.kind = kind;
        }

        /** Number of input ports the part has in the game (including unwired ones). */
        public int inputCount()
        {
            return switch (kind)
            {
                case AND, OR, XOR, NOT -> Math.max(1, inputs.size());
                case TAG -> 1;
                case TIMER, COUNTER -> 2;
                case SELECTOR -> outputs + 1;
                case TAG_SENSOR, ALWAYS_ON, PROXIMITY -> 0;
                case SPLIT, RANDOM, ROTATOR, MOVER -> 1;
                case COMBINE -> 2;
                case CHIP -> chip.inputs.size() + 1;
            };
        }

        public void setInput(int port, Src src)
        {
            while (inputs.size() <= port) inputs.add(null);
            inputs.set(port, src);
        }

        public String title()
        {
            String base = kind == Kind.CHIP ? chip.name : kind.label;
            return label.isEmpty() || label.equals(base) ? base : base + " " + label;
        }
    }

    public final String name;
    public final List<String> inputs = new ArrayList<>();
    public final List<String> outputs = new ArrayList<>();
    public final List<Node> nodes = new ArrayList<>();
    /** What drives each output port (null = nothing). */
    public final List<Src> outputDrivers = new ArrayList<>();
    /** Board half-size from Layout (game units). */
    public double halfWidth = 262.5, halfHeight = 157.5;

    public Circuit(String name)
    {
        this.name = name;
    }

    public Node add(Kind kind, int line, int column)
    {
        Node node = new Node(nodes.size(), kind);
        node.line = line;
        node.column = column;
        nodes.add(node);
        return node;
    }

    /** Every part on this board and, recursively, inside its chips. */
    public int totalParts()
    {
        int n = 0;
        for (Node node : nodes) n += 1 + (node.kind == Kind.CHIP ? node.chip.totalParts() : 0);
        return n;
    }

    /** Wires on this board and, recursively, inside its chips. */
    public int totalWires()
    {
        int n = 0;
        for (Node node : nodes)
        {
            for (Src s : node.inputs) if (s != null) n++;
            if (node.kind == Kind.CHIP) n += node.chip.totalWires();
        }
        for (Src s : outputDrivers) if (s != null) n++;
        return n;
    }
}
