package toolkit.lsharp;

import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.*;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

import javax.swing.*;

import toolkit.lsharp.Circuit.Kind;
import toolkit.lsharp.Circuit.Node;
import toolkit.lsharp.Circuit.Src;

/**
 * A 2D drawing of a laid-out circuit board, the way it'll be placed in the game: input ports on
 * the left edge, output ports on the right, parts at their board positions, straight wires (the
 * game draws wires straight). Double-click a microchip to look inside; Back returns.
 */
public class CircuitPreview extends JPanel
{
    private Circuit root, shown;
    private final Deque<Circuit> trail = new ArrayDeque<>();
    private final Map<Node, Rectangle2D> boxes = new HashMap<>();
    private double scale = 1, ox, oy;

    public CircuitPreview()
    {
        setBackground(new Color(0x23262b));
        setPreferredSize(new Dimension(560, 420));
        setToolTipText("");
        addMouseListener(new MouseAdapter()
        {
            @Override
            public void mouseClicked(MouseEvent e)
            {
                if (e.getClickCount() == 2 && shown != null)
                {
                    Node node = nodeAt(e.getPoint());
                    if (node != null && node.kind == Kind.CHIP)
                    {
                        trail.push(shown);
                        shown = node.chip;
                        repaint();
                    }
                    else if (node == null && !trail.isEmpty())
                    {
                        shown = trail.pop();
                        repaint();
                    }
                }
            }
        });
    }

    public void setCircuit(Circuit circuit)
    {
        root = circuit;
        shown = circuit;
        trail.clear();
        repaint();
    }

    public Circuit getShown()
    {
        return shown;
    }

    private Node nodeAt(Point p)
    {
        for (Map.Entry<Node, Rectangle2D> e : boxes.entrySet())
            if (e.getValue().contains(p)) return e.getKey();
        return null;
    }

    @Override
    public String getToolTipText(MouseEvent event)
    {
        Node node = nodeAt(event.getPoint());
        if (node == null) return trail.isEmpty() ? null : "Double-click empty space to go back";
        StringBuilder sb = new StringBuilder("<html><b>").append(escape(node.title())).append("</b>");
        switch (node.kind)
        {
            case TIMER -> sb.append("<br>").append(String.format(java.util.Locale.ROOT, "%.2f s (%d frames)", node.param, Math.round(node.param * 30)));
            case COUNTER -> sb.append("<br>target ").append((int) node.param);
            case SELECTOR -> sb.append("<br>").append(node.outputs).append(" outputs");
            case ALWAYS_ON -> sb.append("<br>").append(Math.round(node.param * 100)).append("%");
            case RANDOM -> sb.append("<br>").append(node.outputs).append(" output(s), on ").append(node.values[0] / 30).append("-").append(node.values[1] / 30)
                .append(" s, off ").append(node.values[2] / 30).append("-").append(node.values[3] / 30).append(" s");
            case PROXIMITY -> sb.append("<br>radius ").append(node.values[0] / Compiler.GRID).append(" squares");
            case CHIP -> sb.append("<br>inputs: ").append(escape(String.join(", ", node.chip.inputs)))
                .append("<br>outputs: ").append(escape(String.join(", ", node.chip.outputs)))
                .append("<br><i>double-click to look inside</i>");
            default -> { }
        }
        sb.append("<br>from line ").append(node.line);
        return sb.append("</html>").toString();
    }

    private static String escape(String s)
    {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static Color colour(Kind kind)
    {
        return switch (kind)
        {
            case AND -> new Color(0x4f8fd6);
            case OR -> new Color(0x46b07c);
            case XOR -> new Color(0x2fa3a3);
            case NOT -> new Color(0xd26b5b);
            case TIMER -> new Color(0xd8a13a);
            case COUNTER -> new Color(0xc7832e);
            case SELECTOR -> new Color(0x9a6fd0);
            case TAG_SENSOR, TAG -> new Color(0xc9c255);
            case CHIP -> new Color(0x5d6b7a);
            case ALWAYS_ON -> new Color(0x7fbf3f);
            case SPLIT, COMBINE -> new Color(0x5fb0d8);
            case RANDOM -> new Color(0xd85fa8);
            case PROXIMITY -> new Color(0xc9c255);
            case ROTATOR, MOVER -> new Color(0xe07b39);
        };
    }

    @Override
    protected void paintComponent(Graphics graphics)
    {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        boxes.clear();
        if (shown == null)
        {
            g.setColor(new Color(0x9aa3ad));
            g.drawString("Compile to see the circuit board here.", 20, 30);
            g.dispose();
            return;
        }
        Circuit c = shown;
        int w = getWidth(), h = getHeight();
        double bw = c.halfWidth * 2 + 160, bh = c.halfHeight * 2 + 60;
        scale = Math.min((w - 20) / bw, (h - 50) / bh);
        ox = w / 2.0;
        oy = (h + 24) / 2.0;

        // Title.
        g.setColor(new Color(0xdfe5ea));
        g.setFont(getFont().deriveFont(Font.BOLD, 13f));
        String title = (trail.isEmpty() ? "" : "Inside ") + "chip '" + c.name + "': " + c.nodes.size() + " parts" +
                       (trail.isEmpty() ? "" : "   (double-click empty space to go back)");
        g.drawString(title, 10, 18);

        // Board with its 52.5 grid.
        Rectangle2D board = rect(-c.halfWidth, c.halfHeight, c.halfWidth, -c.halfHeight);
        g.setColor(new Color(0x2f5d45));
        g.fill(new RoundRectangle2D.Double(board.getX(), board.getY(), board.getWidth(), board.getHeight(), 14, 14));
        g.setColor(new Color(0x3a6e53));
        for (double x = -c.halfWidth; x <= c.halfWidth + 1e-6; x += Layout.GRID)
            g.draw(new Line2D.Double(px(x), py(c.halfHeight), px(x), py(-c.halfHeight)));
        for (double y = -c.halfHeight; y <= c.halfHeight + 1e-6; y += Layout.GRID)
            g.draw(new Line2D.Double(px(-c.halfWidth), py(y), px(c.halfWidth), py(y)));

        Font small = getFont().deriveFont(Font.PLAIN, (float) Math.max(9, Math.min(13, 11 * scale * 1.6)));
        g.setFont(small);
        FontMetrics fm = g.getFontMetrics();

        // Node boxes.
        double partW = 2 * Layout.GRID * 0.9;
        for (Node node : c.nodes)
        {
            double hh = Layout.cells(node) * Layout.GRID * 0.9;
            boxes.put(node, rect(node.x - partW / 2, node.y + hh / 2, node.x + partW / 2, node.y - hh / 2));
        }
        // Wires first, under the parts.
        g.setStroke(new BasicStroke((float) Math.max(1.5, 3 * scale)));
        for (Node node : c.nodes)
        {
            int count = node.inputCount();
            for (int port = 0; port < node.inputs.size(); port++)
            {
                Src s = node.inputs.get(port);
                if (s == null) continue;
                Point2D to = inPoint(node, port, count);
                drawWire(g, from(c, s), to, s.node != null && s.node.layoutColumn >= node.layoutColumn);
            }
        }
        for (int k = 0; k < c.outputDrivers.size(); k++)
        {
            Src s = c.outputDrivers.get(k);
            if (s == null) continue;
            drawWire(g, from(c, s), new Point2D.Double(px(c.halfWidth), py(Layout.portY(c, k, c.outputs.size()))), false);
        }
        // Parts.
        g.setStroke(new BasicStroke(1.2f));
        for (Node node : c.nodes)
        {
            Rectangle2D r = boxes.get(node);
            g.setColor(colour(node.kind));
            g.fill(new RoundRectangle2D.Double(r.getX(), r.getY(), r.getWidth(), r.getHeight(), 8, 8));
            g.setColor(node.kind == Kind.CHIP ? new Color(0xffffff) : new Color(0x15181c));
            g.draw(new RoundRectangle2D.Double(r.getX(), r.getY(), r.getWidth(), r.getHeight(), 8, 8));
            String kind = node.kind == Kind.CHIP ? node.chip.name : node.kind.label;
            g.setColor(Color.WHITE);
            drawCentered(g, fm, kind, r.getCenterX(), r.getCenterY() - (node.label.isEmpty() ? 0 : fm.getHeight() / 2.0) + fm.getAscent() / 2.0 - 1);
            if (!node.label.isEmpty() && !node.label.equals(kind))
            {
                g.setColor(new Color(0xfff3b0));
                drawCentered(g, fm, fit(fm, node.label, r.getWidth() + 30), r.getCenterX(), r.getCenterY() + fm.getHeight() / 2.0 + fm.getAscent() / 2.0 - 1);
            }
            // Port dots.
            g.setColor(new Color(0xe8e8e8));
            int count = node.inputCount();
            for (int i = 0; i < count; i++) dot(g, inPoint(node, i, count));
            for (int i = 0; i < node.outputs; i++) dot(g, outPoint(node, i));
        }
        // Board ports.
        for (int k = 0; k < c.inputs.size(); k++)
        {
            Point2D p = new Point2D.Double(px(-c.halfWidth), py(Layout.portY(c, k, c.inputs.size())));
            port(g, fm, p, c.inputs.get(k), true);
        }
        for (int k = 0; k < c.outputs.size(); k++)
        {
            Point2D p = new Point2D.Double(px(c.halfWidth), py(Layout.portY(c, k, c.outputs.size())));
            port(g, fm, p, c.outputs.get(k), false);
        }
        g.dispose();
    }

    private void port(Graphics2D g, FontMetrics fm, Point2D p, String name, boolean input)
    {
        g.setColor(new Color(0xf2c14e));
        g.fill(new Ellipse2D.Double(p.getX() - 6, p.getY() - 6, 12, 12));
        g.setColor(new Color(0xdfe5ea));
        double x = input ? p.getX() - 10 - fm.stringWidth(name) : p.getX() + 10;
        g.drawString(name, (float) x, (float) (p.getY() + fm.getAscent() / 2.0 - 1));
    }

    private void drawWire(Graphics2D g, Point2D a, Point2D b, boolean feedback)
    {
        g.setColor(feedback ? new Color(0xff9d5c) : new Color(0xf5f0d8));
        if (!feedback)
        {
            g.draw(new Line2D.Double(a, b));
            return;
        }
        // Feedback wires loop back over the top so they don't hide the forward ones.
        double lift = 40 * Math.max(0.5, scale * 1.4);
        Path2D path = new Path2D.Double();
        path.moveTo(a.getX(), a.getY());
        path.curveTo(a.getX() + lift, a.getY() - lift * 1.5, b.getX() - lift, b.getY() - lift * 1.5, b.getX(), b.getY());
        g.draw(path);
    }

    private Point2D from(Circuit c, Src s)
    {
        if (s.isInput()) return new Point2D.Double(px(-c.halfWidth), py(Layout.portY(c, s.index, c.inputs.size())));
        return outPoint(s.node, s.index);
    }

    private Point2D inPoint(Node node, int port, int count)
    {
        Rectangle2D r = boxes.get(node);
        return new Point2D.Double(r.getMinX(), r.getMinY() + r.getHeight() * (port + 1) / (count + 1));
    }

    private Point2D outPoint(Node node, int index)
    {
        Rectangle2D r = boxes.get(node);
        return new Point2D.Double(r.getMaxX(), r.getMinY() + r.getHeight() * (index + 1) / (node.outputs + 1));
    }

    private static void dot(Graphics2D g, Point2D p)
    {
        g.fill(new Ellipse2D.Double(p.getX() - 3, p.getY() - 3, 6, 6));
    }

    private static void drawCentered(Graphics2D g, FontMetrics fm, String s, double cx, double baselineMid)
    {
        g.drawString(s, (float) (cx - fm.stringWidth(s) / 2.0), (float) baselineMid);
    }

    private static String fit(FontMetrics fm, String s, double width)
    {
        if (fm.stringWidth(s) <= width) return s;
        while (s.length() > 1 && fm.stringWidth(s + "...") > width) s = s.substring(0, s.length() - 1);
        return s + "...";
    }

    private double px(double x) { return ox + x * scale; }

    private double py(double y) { return oy - y * scale; }

    private Rectangle2D rect(double x0, double y0, double x1, double y1)
    {
        double ax = px(x0), ay = py(y0), bx = px(x1), by = py(y1);
        return new Rectangle2D.Double(Math.min(ax, bx), Math.min(ay, by), Math.abs(bx - ax), Math.abs(by - ay));
    }
}
