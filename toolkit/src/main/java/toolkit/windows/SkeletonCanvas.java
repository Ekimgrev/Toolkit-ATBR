package toolkit.windows;

import org.joml.Vector3f;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Pure Swing/Java2D 3D viewport for {@link SkeletonPose}: perspective projection, an orbit camera
 * (left-drag orbits, right/middle/Shift-drag pans, the wheel zooms), a ground grid, origin axes,
 * depth-sorted tapered bones and joint dots (left = cyan, right = amber, centre = white/teal,
 * pelvis highlighted) and optional bone labels. No OpenGL, so it works inside modal dialogs and
 * headless test servers alike.
 */
public final class SkeletonCanvas extends JComponent
{
    public static final Color BG_TOP = new Color(0x2a2f37), BG_BOTTOM = new Color(0x15181d);
    public static final Color LEFT = new Color(0x4fc3f7), RIGHT = new Color(0xffb347), CENTER = new Color(0xd8f3ee),
        ROOT = new Color(0xff5c8a), HELPER = new Color(0x7d8794), FACE = new Color(0xb9a6e8);
    private static final double FOV = Math.toRadians(40);

    private SkeletonPose pose;
    private int frame;
    private boolean labels;
    private double yaw = Math.toRadians(-30), pitch = Math.toRadians(15), distance = 10, panX, panY;
    private final Vector3f target = new Vector3f();
    private double radius = 1, groundY;
    private Point last;

    public SkeletonCanvas()
    {
        setName("animPreviewCanvas");
        setPreferredSize(new Dimension(720, 520));
        setToolTipText("Left-drag to orbit, right- or middle-drag (or Shift+drag) to pan, scroll to zoom");
        setFocusable(true);
        MouseAdapter mouse = new MouseAdapter()
        {
            @Override public void mousePressed(MouseEvent e) { last = e.getPoint(); requestFocusInWindow(); }
            @Override public void mouseDragged(MouseEvent e)
            {
                if (last == null) { last = e.getPoint(); return; }
                int dx = e.getX() - last.x, dy = e.getY() - last.y;
                last = e.getPoint();
                boolean pan = SwingUtilities.isRightMouseButton(e) || SwingUtilities.isMiddleMouseButton(e) || e.isShiftDown();
                if (pan) { panX += dx; panY += dy; }
                else orbit(dx * 0.01, dy * 0.01);
                repaint();
            }
            @Override public void mouseWheelMoved(MouseWheelEvent e) { zoom(Math.pow(1.12, e.getPreciseWheelRotation())); }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
    }

    // ---------------------------------------------------------------- API

    public void setPose(SkeletonPose pose) { this.pose = pose; frame = 0; resetView(); }
    public SkeletonPose getPose() { return pose; }
    public void setFrame(int frame) { this.frame = frame; repaint(); }
    public int getFrame() { return frame; }
    public void setShowLabels(boolean labels) { this.labels = labels; repaint(); }
    public boolean isShowLabels() { return labels; }
    public void orbit(double dYaw, double dPitch)
    {
        yaw += dYaw;
        pitch = Math.max(-1.5, Math.min(1.5, pitch + dPitch));
        repaint();
    }
    public void zoom(double factor) { distance = Math.max(radius * 0.05, Math.min(radius * 200, distance * factor)); repaint(); }
    public void pan(double dx, double dy) { panX += dx; panY += dy; repaint(); }
    public double getDistance() { return distance; }
    public double getYaw() { return yaw; }

    /** Frames the whole animation's bounding box from a front three-quarter view. */
    public void resetView()
    {
        yaw = Math.toRadians(-30); pitch = Math.toRadians(15); panX = panY = 0;
        if (pose == null) { target.set(0); radius = 1; distance = 4; groundY = 0; repaint(); return; }
        // Frame the skeleton on the current frame at the size of its largest pose, so root motion doesn't shrink it.
        Vector3f lo = pose.getFrameMin(frame), hi = pose.getFrameMax(frame);
        target.set(lo).add(hi).mul(0.5f);
        radius = Math.max(1e-3, pose.getFrameRadius());
        distance = radius / Math.tan(FOV / 2) * 1.25;
        groundY = pose.getMin().y;
        repaint();
    }

    // ---------------------------------------------------------------- projection

    /** Screen x, y and depth (distance in front of the camera) of a point, for this size. */
    public double[] project(Vector3f p, int w, int h)
    {
        double px = p.x - target.x, py = p.y - target.y, pz = p.z - target.z;
        double cy = Math.cos(yaw), sy = Math.sin(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch);
        double x1 = px * cy + pz * sy, z1 = -px * sy + pz * cy;
        double y2 = py * cp - z1 * sp, z2 = py * sp + z1 * cp;
        double d = distance - z2;
        double f = (h / 2.0) / Math.tan(FOV / 2);
        double dd = Math.max(d, 1e-6);
        return new double[] { w / 2.0 + panX + f * x1 / dd, h / 2.0 + panY - f * y2 / dd, d };
    }

    private double scale(double depth, int h) { return (h / 2.0) / Math.tan(FOV / 2) / Math.max(depth, 1e-6); }

    // ---------------------------------------------------------------- painting

    @Override
    protected void paintComponent(Graphics g0)
    {
        paintScene((Graphics2D) g0, getWidth(), getHeight());
    }

    public BufferedImage renderImage(int w, int h)
    {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        paintScene(g, w, h);
        g.dispose();
        return img;
    }

    private void paintScene(Graphics2D g, int w, int h)
    {
        g = (Graphics2D) g.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, BG_TOP, 0, h, BG_BOTTOM));
        g.fillRect(0, 0, w, h);
        if (pose == null)
        {
            g.setColor(new Color(0xa0a8b4));
            String s = "Open an .anim to preview its skeleton";
            g.drawString(s, (w - g.getFontMetrics().stringWidth(s)) / 2, h / 2);
            g.dispose();
            return;
        }
        drawGrid(g, w, h);
        drawAxes(g, w, h);
        drawSkeleton(g, w, h);
        g.dispose();
    }

    private void line3(Graphics2D g, Vector3f a, Vector3f b, int w, int h)
    {
        double near = distance * 0.02;
        double[] pa = project(a, w, h), pb = project(b, w, h);
        if (pa[2] < near && pb[2] < near) return;
        if (pa[2] < near || pb[2] < near)
        {
            double t = (near - pa[2]) / (pb[2] - pa[2]);
            Vector3f m = new Vector3f(a).lerp(b, (float) t);
            if (pa[2] < near) pa = project(m, w, h); else pb = project(m, w, h);
        }
        g.drawLine((int) Math.round(pa[0]), (int) Math.round(pa[1]), (int) Math.round(pb[0]), (int) Math.round(pb[1]));
    }

    private void drawGrid(Graphics2D g, int w, int h)
    {
        double raw = radius / 3, mag = Math.pow(10, Math.floor(Math.log10(raw)));
        double step = raw / mag >= 5 ? 5 * mag : raw / mag >= 2 ? 2 * mag : mag;
        int n = (int) Math.ceil(radius * 2.2 / step);
        double cx = Math.round(target.x / step) * step, cz = Math.round(target.z / step) * step;
        float y = (float) groundY;
        g.setStroke(new BasicStroke(1f));
        for (int i = -n; i <= n; i++)
        {
            g.setColor(i == 0 ? new Color(0x4a5260) : new Color(0x323842));
            float x = (float) (cx + i * step), z = (float) (cz + i * step);
            line3(g, new Vector3f(x, y, (float) (cz - n * step)), new Vector3f(x, y, (float) (cz + n * step)), w, h);
            line3(g, new Vector3f((float) (cx - n * step), y, z), new Vector3f((float) (cx + n * step), y, z), w, h);
        }
    }

    private void drawAxes(Graphics2D g, int w, int h)
    {
        float len = (float) (radius * 0.35);
        Vector3f o = new Vector3f(0, (float) groundY, 0);
        Object[][] axes = { { new Vector3f(len, 0, 0), new Color(0xe5534b), "X" }, { new Vector3f(0, len, 0), new Color(0x57ab5a), "Y" },
            { new Vector3f(0, 0, len), new Color(0x539bf5), "Z" } };
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setFont(getFont() == null ? new Font(Font.SANS_SERIF, Font.BOLD, 11) : getFont().deriveFont(Font.BOLD, 11f));
        for (Object[] a : axes)
        {
            Vector3f end = new Vector3f(o).add((Vector3f) a[0]);
            g.setColor((Color) a[1]);
            line3(g, o, end, w, h);
            double[] p = project(end, w, h);
            if (p[2] > distance * 0.02) g.drawString((String) a[2], (int) p[0] + 3, (int) p[1] - 3);
        }
    }

    public static Color color(SkeletonPose.Side side)
    {
        return switch (side) { case LEFT -> LEFT; case RIGHT -> RIGHT; case ROOT -> ROOT; case HELPER -> HELPER; case FACE -> FACE; default -> CENTER; };
    }

    private static Color shade(Color c, double t)
    {
        t = Math.max(0, Math.min(1, t));
        double k = 1 - 0.45 * t;
        return new Color((int) (c.getRed() * k), (int) (c.getGreen() * k), (int) (c.getBlue() * k));
    }

    private void drawSkeleton(Graphics2D g, int w, int h)
    {
        Vector3f[] pts = pose.getFrame(frame);
        int n = pts.length;
        double[][] p = new double[n][];
        double minD = Double.MAX_VALUE, maxD = -Double.MAX_VALUE;
        for (int i = 0; i < n; i++) { p[i] = project(pts[i], w, h); minD = Math.min(minD, p[i][2]); maxD = Math.max(maxD, p[i][2]); }
        double span = Math.max(1e-6, maxD - minD);
        double near = distance * 0.02;
        double unit = radius * 0.035;

        record Item(double depth, int bone, boolean joint) { }
        List<Item> items = new ArrayList<>();
        for (int i = 0; i < n; i++)
        {
            if (p[i][2] < near) continue;
            items.add(new Item(p[i][2], i, true));
            int par = pose.getParent(i);
            if (par >= 0 && p[par][2] >= near && pts[par].distance(pts[i]) > radius * 1e-4)
                items.add(new Item((p[i][2] + p[par][2]) / 2 + 1e-9, i, false));
        }
        items.sort(Comparator.comparingDouble(Item::depth).reversed());
        for (Item it : items)
        {
            int i = it.bone;
            SkeletonPose.Side side = pose.getSide(i);
            double fade = (it.depth - minD) / span;
            if (it.joint)
            {
                double r = Math.max(2.0, unit * (side == SkeletonPose.Side.ROOT ? 0.75 : 0.5) * scale(p[i][2], h));
                if (side == SkeletonPose.Side.HELPER || side == SkeletonPose.Side.FACE) r = Math.max(1.5, r * 0.55);
                Color c = shade(color(side), fade);
                g.setColor(c);
                g.fill(new Ellipse2D.Double(p[i][0] - r, p[i][1] - r, 2 * r, 2 * r));
                g.setColor(shade(Color.WHITE, fade * 0.8 + 0.2));
                g.fill(new Ellipse2D.Double(p[i][0] - r * 0.45, p[i][1] - r * 0.6, r * 0.6, r * 0.6));
            }
            else
            {
                int par = pose.getParent(i);
                SkeletonPose.Side ps = pose.getSide(par);
                boolean helper = side == SkeletonPose.Side.HELPER || ps == SkeletonPose.Side.HELPER;
                if (side == SkeletonPose.Side.FACE && !helper)
                {
                    // Face, eye and zip bones: thin lines so they don't read as limbs.
                    Color fc = shade(FACE, fade);
                    g.setColor(new Color(fc.getRed(), fc.getGreen(), fc.getBlue(), 170));
                    g.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.drawLine((int) p[par][0], (int) p[par][1], (int) p[i][0], (int) p[i][1]);
                    continue;
                }
                Color c = shade(color(helper ? SkeletonPose.Side.HELPER : side == SkeletonPose.Side.ROOT ? SkeletonPose.Side.CENTER : side), fade);
                if (helper)
                {
                    g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 150));
                    g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[] { 4f, 4f }, 0f));
                    g.drawLine((int) p[par][0], (int) p[par][1], (int) p[i][0], (int) p[i][1]);
                    continue;
                }
                double wa = Math.max(1.5, unit * 0.42 * scale(p[par][2], h)), wb = Math.max(0.8, unit * 0.14 * scale(p[i][2], h));
                double dx = p[i][0] - p[par][0], dy = p[i][1] - p[par][1], len = Math.hypot(dx, dy);
                if (len < 0.5) continue;
                double nx = -dy / len, ny = dx / len;
                // Tapered stick: wide at the parent joint, thin at the child, with a slight bulge a quarter along.
                double qx = p[par][0] + dx * 0.22, qy = p[par][1] + dy * 0.22, wq = wa * 1.35;
                Path2D.Double path = new Path2D.Double();
                path.moveTo(p[par][0] + nx * wa * 0.6, p[par][1] + ny * wa * 0.6);
                path.lineTo(qx + nx * wq, qy + ny * wq);
                path.lineTo(p[i][0] + nx * wb, p[i][1] + ny * wb);
                path.lineTo(p[i][0] - nx * wb, p[i][1] - ny * wb);
                path.lineTo(qx - nx * wq, qy - ny * wq);
                path.lineTo(p[par][0] - nx * wa * 0.6, p[par][1] - ny * wa * 0.6);
                path.closePath();
                g.setPaint(new GradientPaint((float) (qx + nx * wq), (float) (qy + ny * wq), c.brighter(),
                    (float) (qx - nx * wq), (float) (qy - ny * wq), shade(c, 0.7)));
                g.fill(path);
                g.setColor(shade(c, 0.9));
                g.setStroke(new BasicStroke(0.8f));
                g.draw(path);
            }
        }
        if (labels)
        {
            g.setFont(getFont() == null ? new Font(Font.SANS_SERIF, Font.PLAIN, 10) : getFont().deriveFont(Font.PLAIN, 10f));
            for (int i = 0; i < n; i++)
            {
                if (p[i][2] < near || pose.getSide(i) == SkeletonPose.Side.HELPER) continue;
                if (pose.getSide(i) == SkeletonPose.Side.FACE && !pose.getName(i).startsWith("bone_")) continue;
                String s = pose.getName(i).replace("Bip01 ", "");
                int x = (int) p[i][0] + 6, y = (int) p[i][1] - 4;
                g.setColor(new Color(0, 0, 0, 150));
                g.drawString(s, x + 1, y + 1);
                g.setColor(color(pose.getSide(i)).brighter());
                g.drawString(s, x, y);
            }
        }
    }
}
