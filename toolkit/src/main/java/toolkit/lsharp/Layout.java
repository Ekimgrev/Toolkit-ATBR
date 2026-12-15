package toolkit.lsharp;

import java.util.*;

import toolkit.lsharp.Circuit.Node;
import toolkit.lsharp.Circuit.Src;

/**
 * Places the parts of a circuit on its circuit board, left (inputs) to right (outputs):
 * each part's column is the longest chain of parts feeding it (feedback wires are ignored for
 * this), parts in a column are ordered by where their inputs come from (a few barycentre
 * sweeps, which untangles most crossings), and everything snaps to the board's 52.5-unit grid.
 * Spacing matches real LBP boards: 157.5 between columns, 105 between rows.
 */
public final class Layout
{
    public static final double GRID = 52.5;
    public static final double COLUMN = 157.5;
    /** The scale the game gives logic parts placed on a circuit board. */
    public static final double PART_SCALE = 1.4666666;

    private Layout() { }

    public static void layout(Circuit circuit)
    {
        Set<Circuit> done = Collections.newSetFromMap(new IdentityHashMap<>());
        layout(circuit, done);
    }

    private static void layout(Circuit circuit, Set<Circuit> done)
    {
        if (!done.add(circuit)) return;
        for (Node node : circuit.nodes)
            if (node.kind == Circuit.Kind.CHIP) layout(node.chip, done);

        List<Node> nodes = circuit.nodes;
        int n = nodes.size();
        // Columns: longest path from the inputs, skipping back edges found by a DFS.
        Map<Node, List<Node>> preds = new HashMap<>();
        for (Node node : nodes)
        {
            List<Node> list = new ArrayList<>();
            for (Src s : node.inputs) if (s != null && !s.isInput() && !list.contains(s.node)) list.add(s.node);
            preds.put(node, list);
        }
        // Feedback wires: a DFS along the signal direction, starting from parts fed only by the chip's
        // inputs (or nothing), then the rest in script order; a wire back to a part still on the
        // DFS stack closes a loop (eg. a sequence's "next" wire back to its selector).
        Map<Node, List<Node>> succs = new HashMap<>();
        for (Node node : nodes) succs.put(node, new ArrayList<>());
        for (Node node : nodes) for (Node p : preds.get(node)) succs.get(p).add(node);
        Set<Long> backEdges = new HashSet<>();
        int[] state = new int[n];
        for (Node node : nodes) if (preds.get(node).isEmpty()) dfs(node, succs, state, backEdges);
        for (Node node : nodes) dfs(node, succs, state, backEdges);
        int[] column = new int[n];
        boolean changed = true;
        for (int iter = 0; changed && iter <= n; iter++)
        {
            changed = false;
            for (Node node : nodes)
            {
                int c = 0;
                for (Node p : preds.get(node))
                    if (!backEdges.contains(edge(p, node))) c = Math.max(c, column[p.id] + 1);
                if (c != column[node.id]) { column[node.id] = c; changed = true; }
            }
        }
        int columns = 0;
        for (Node node : nodes) { node.layoutColumn = column[node.id]; columns = Math.max(columns, column[node.id] + 1); }

        // Rows: start in script order, then order each column by the average position of its inputs.
        List<List<Node>> byColumn = new ArrayList<>();
        for (int c = 0; c < columns; c++) byColumn.add(new ArrayList<>());
        for (Node node : nodes) byColumn.get(node.layoutColumn).add(node);
        double[] position = new double[n];
        int inputs = Math.max(1, circuit.inputs.size());
        for (int sweep = 0; sweep < 4; sweep++)
        {
            for (List<Node> col : byColumn)
            {
                for (int i = 0; i < col.size(); i++) position[col.get(i).id] = i / (double) Math.max(1, col.size() - 1 == 0 ? 1 : col.size() - 1);
            }
            for (List<Node> col : byColumn)
            {
                Map<Node, Double> key = new HashMap<>();
                for (int i = 0; i < col.size(); i++)
                {
                    Node node = col.get(i);
                    double sum = 0;
                    int count = 0;
                    for (Src s : node.inputs)
                    {
                        if (s == null) continue;
                        if (s.isInput()) { sum += s.index / (double) Math.max(1, inputs - 1); count++; }
                        else if (s.node.layoutColumn < node.layoutColumn) { sum += position[s.node.id]; count++; }
                    }
                    key.put(node, count == 0 ? position[node.id] : sum / count + i * 1e-6);
                }
                col.sort(Comparator.comparingDouble(key::get));
                for (int i = 0; i < col.size(); i++) position[col.get(i).id] = col.size() == 1 ? 0.5 : i / (double) (col.size() - 1);
            }
        }

        // Coordinates: each part is 2 grid cells tall (more for parts with many ports), 1 cell gap.
        double maxHeight = 0;
        double[] colHeight = new double[columns];
        for (int c = 0; c < columns; c++)
        {
            double h = 0;
            for (Node node : byColumn.get(c)) h += cells(node) * GRID + GRID;
            colHeight[c] = Math.max(0, h - GRID);
            maxHeight = Math.max(maxHeight, colHeight[c]);
        }
        double width = Math.max(0, (columns - 1) * COLUMN);
        double x0 = -width / 2;
        for (int c = 0; c < columns; c++)
        {
            double y = colHeight[c] / 2; // +y is up on a board
            int row = 0;
            for (Node node : byColumn.get(c))
            {
                double h = cells(node) * GRID;
                node.x = snap(x0 + c * COLUMN);
                node.y = snap(y - h / 2);
                node.layoutRow = row++;
                int ports = Math.max(node.inputCount() - (node.kind == Circuit.Kind.CHIP || node.kind == Circuit.Kind.SELECTOR ? 1 : 0), node.outputs);
                node.scaleY = ports > 2 ? Math.ceil(ports / 2.0) : 1;
                y -= h + GRID;
            }
        }
        // Board half-size: the parts plus a margin of 2 cells (ports sit on the board's edge).
        int ports = Math.max(circuit.inputs.size(), circuit.outputs.size());
        circuit.halfWidth = Math.max(5 * GRID, snapUp(width / 2 + 2 * GRID + GRID));
        circuit.halfHeight = Math.max(3 * GRID, snapUp(Math.max(maxHeight / 2, ports * GRID) + 2 * GRID));
    }

    /** Height of a part in grid cells. */
    public static int cells(Node node)
    {
        int ports = Math.max(node.inputCount() - (node.kind == Circuit.Kind.CHIP || node.kind == Circuit.Kind.SELECTOR ? 1 : 0), node.outputs);
        return Math.max(2, ports);
    }

    private static void dfs(Node node, Map<Node, List<Node>> succs, int[] state, Set<Long> back)
    {
        // Iterative DFS along the wires; a wire into a node still on the stack is a feedback wire.
        if (state[node.id] != 0) return;
        Deque<Object[]> stack = new ArrayDeque<>();
        stack.push(new Object[] { node, 0 });
        state[node.id] = 1;
        while (!stack.isEmpty())
        {
            Object[] top = stack.peek();
            Node cur = (Node) top[0];
            int i = (Integer) top[1];
            List<Node> ps = succs.get(cur);
            if (i < ps.size())
            {
                top[1] = i + 1;
                Node p = ps.get(i);
                if (state[p.id] == 1) back.add(edge(cur, p));
                else if (state[p.id] == 0)
                {
                    state[p.id] = 1;
                    stack.push(new Object[] { p, 0 });
                }
            }
            else
            {
                state[cur.id] = 2;
                stack.pop();
            }
        }
    }

    private static long edge(Node from, Node to)
    {
        return ((long) from.id << 32) | (to.id & 0xffffffffL);
    }

    public static double snap(double v)
    {
        return Math.round(v / GRID) * GRID;
    }

    private static double snapUp(double v)
    {
        return Math.ceil(v / GRID - 1e-9) * GRID;
    }

    /** Where chip input port k sits on the board's left edge (and output port k on the right). */
    public static double portY(Circuit circuit, int index, int count)
    {
        double span = (count - 1) * 2 * GRID;
        return snap(span / 2 - index * 2 * GRID);
    }
}
