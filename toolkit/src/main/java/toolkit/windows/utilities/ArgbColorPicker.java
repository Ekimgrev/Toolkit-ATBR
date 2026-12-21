package toolkit.windows.utilities;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;

/**
 * A small colour picker for one ARGB colour. Everything (saturation/brightness box, hue slider,
 * alpha slider, R/G/B/A spinners, AARRGGBB hex field and preview) reads from and writes to one
 * {@code argb} value, so the alpha can't get lost between controls.
 */
public final class ArgbColorPicker extends JPanel
{
    private static final int SV_SIZE = 220;
    private static final int BAR_WIDTH = 22;

    private int argb;
    private final int original;
    /** Hue, saturation and brightness are kept separately so hue survives grey/black colours. */
    private float hue, sat, bri;
    private boolean syncing;

    final SvBox svBox = new SvBox();
    final HueBar hueBar = new HueBar();
    final AlphaBar alphaBar = new AlphaBar();
    final JSpinner[] channels = new JSpinner[4]; // A, R, G, B
    final JTextField hex = new JTextField(9);
    final Preview preview = new Preview();

    public ArgbColorPicker(int initialArgb)
    {
        this.original = initialArgb;
        setLayout(new BorderLayout(10, 8));
        setBorder(BorderFactory.createEmptyBorder(10, 10, 6, 10));

        svBox.setName("svBox");
        hueBar.setName("hueBar");
        alphaBar.setName("alphaBar");
        hex.setName("hex");

        JPanel bars = new JPanel(new GridLayout(1, 2, 8, 0));
        bars.add(hueBar);
        bars.add(alphaBar);
        JPanel top = new JPanel(new BorderLayout(8, 0));
        JPanel svHolder = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        svHolder.add(svBox);
        top.add(svHolder, BorderLayout.CENTER);
        top.add(bars, BorderLayout.EAST);
        add(top, BorderLayout.CENTER);

        JPanel inputs = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(2, 3, 2, 3);
        c.anchor = GridBagConstraints.WEST;
        String[] labels = { "A:", "R:", "G:", "B:" };
        String[] tips = { "Alpha: 0 = fully transparent, 255 = opaque.", "Red", "Green", "Blue" };
        for (int i = 0; i < 4; i++)
        {
            JLabel l = new JLabel(labels[i]);
            JSpinner s = new JSpinner(new SpinnerNumberModel(0, 0, 255, 1));
            s.setName("spin" + "ARGB".charAt(i));
            s.setToolTipText(tips[i]);
            l.setToolTipText(tips[i]);
            s.setPreferredSize(new Dimension(64, s.getPreferredSize().height));
            final int index = i;
            s.addChangeListener(e ->
            {
                if (syncing) return;
                int v = ((Number) s.getValue()).intValue();
                int shift = (3 - index) * 8; // A: 24, R: 16, G: 8, B: 0
                setFromRgb((argb & ~(0xff << shift)) | (v << shift), true);
            });
            channels[i] = s;
            c.gridx = i * 2;
            inputs.add(l, c);
            c.gridx = i * 2 + 1;
            inputs.add(s, c);
        }
        c.gridx = 0;
        c.gridy = 1;
        c.gridwidth = 2;
        inputs.add(new JLabel("Hex (AARRGGBB):"), c);
        c.gridx = 2;
        c.gridwidth = 3;
        c.fill = GridBagConstraints.HORIZONTAL;
        hex.setToolTipText("AARRGGBB, or RRGGBB for opaque. Press Enter to apply.");
        hex.addActionListener(e -> applyHex());
        hex.addFocusListener(new FocusAdapter()
        {
            @Override public void focusLost(FocusEvent e) { applyHex(); }
        });
        inputs.add(hex, c);

        preview.setPreferredSize(new Dimension(130, 58));
        JPanel previewBox = new JPanel(new BorderLayout());
        previewBox.setBorder(BorderFactory.createEmptyBorder(3, 12, 3, 3));
        previewBox.add(preview, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(inputs, BorderLayout.WEST);
        bottom.add(previewBox, BorderLayout.EAST);
        add(bottom, BorderLayout.SOUTH);

        setArgb(initialArgb);
    }

    public int getArgb() { return argb; }

    /** Sets the colour from outside and refreshes the hue/saturation/brightness. */
    public void setArgb(int value)
    {
        argb = value;
        float[] hsb = Color.RGBtoHSB((value >> 16) & 0xff, (value >> 8) & 0xff, value & 0xff, null);
        hue = hsb[0];
        sat = hsb[1];
        bri = hsb[2];
        refresh();
    }

    /** Sets a new ARGB chosen through RGB-based controls (spinners, hex). */
    private void setFromRgb(int value, boolean updateHsb)
    {
        if (updateHsb)
        {
            float[] hsb = Color.RGBtoHSB((value >> 16) & 0xff, (value >> 8) & 0xff, value & 0xff, null);
            if (hsb[1] > 0f && hsb[2] > 0f) hue = hsb[0];
            if (hsb[2] > 0f) sat = hsb[1];
            bri = hsb[2];
        }
        argb = value;
        refresh();
    }

    private void setFromHsb(int alpha)
    {
        int rgb = Color.HSBtoRGB(hue, sat, bri) & 0x00ffffff;
        argb = ((alpha & 0xff) << 24) | rgb;
        refresh();
    }

    void applyHex()
    {
        String text = hex.getText().trim();
        if (text.startsWith("#")) text = text.substring(1);
        try
        {
            if (!text.matches("[0-9a-fA-F]{6}|[0-9a-fA-F]{8}")) throw new NumberFormatException();
            long v = Long.parseLong(text, 16);
            if (text.length() == 6) v |= 0xff000000L;
            setFromRgb((int) v, true);
        }
        catch (NumberFormatException ex)
        {
            refresh(); // restore the current value
        }
    }

    private void refresh()
    {
        syncing = true;
        try
        {
            channels[0].setValue((argb >>> 24) & 0xff);
            channels[1].setValue((argb >> 16) & 0xff);
            channels[2].setValue((argb >> 8) & 0xff);
            channels[3].setValue(argb & 0xff);
            hex.setText(String.format("%08X", argb));
        }
        finally { syncing = false; }
        svBox.repaint();
        hueBar.repaint();
        alphaBar.repaint();
        preview.repaint();
    }

    /**
     * Shows the picker as a modal dialog. Returns the chosen ARGB, or null if cancelled.
     */
    public static Integer showDialog(Component parent, String title, int initialArgb)
    {
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog dialog = owner instanceof Dialog d ? new JDialog(d, title, true)
            : new JDialog(owner instanceof Frame f ? f : null, title, true);
        ArgbColorPicker picker = new ArgbColorPicker(initialArgb);
        final boolean[] accepted = { false };

        JButton ok = new JButton("OK");
        JButton cancel = new JButton("Cancel");
        ok.setName("ok");
        cancel.setName("cancel");
        ok.addActionListener(e ->
        {
            // Apply text that was typed but not yet committed.
            for (JSpinner s : picker.channels)
                try { s.commitEdit(); } catch (java.text.ParseException ignored) {}
            picker.applyHex();
            accepted[0] = true;
            dialog.dispose();
        });
        cancel.addActionListener(e -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        buttons.add(ok);
        buttons.add(cancel);

        dialog.getContentPane().setLayout(new BorderLayout());
        dialog.getContentPane().add(picker, BorderLayout.CENTER);
        dialog.getContentPane().add(buttons, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(ok);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),
            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.pack();
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);
        int result = picker.getArgb();
        dialog.dispose();
        return accepted[0] ? result : null;
    }

    static void paintChecker(Graphics2D g2, int w, int h, int check)
    {
        for (int y = 0; y < h; y += check)
            for (int x = 0; x < w; x += check)
            {
                g2.setColor(((x / check) + (y / check)) % 2 == 0 ? Color.WHITE : new Color(0xC0C0C0));
                g2.fillRect(x, y, check, check);
            }
    }

    /** Saturation (left to right) and brightness (top to bottom) for the current hue. */
    final class SvBox extends JComponent
    {
        private BufferedImage image;
        private float imageHue = -1f;

        SvBox()
        {
            setPreferredSize(new Dimension(SV_SIZE, SV_SIZE));
            setMinimumSize(new Dimension(SV_SIZE, SV_SIZE));
            setBorder(BorderFactory.createLineBorder(Color.DARK_GRAY));
            MouseAdapter mouse = new MouseAdapter()
            {
                @Override public void mousePressed(MouseEvent e) { pick(e); }
                @Override public void mouseDragged(MouseEvent e) { pick(e); }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        private void pick(MouseEvent e)
        {
            Insets in = getInsets();
            int w = Math.max(1, getWidth() - in.left - in.right - 1);
            int h = Math.max(1, getHeight() - in.top - in.bottom - 1);
            sat = clamp((e.getX() - in.left) / (float) w);
            bri = 1f - clamp((e.getY() - in.top) / (float) h);
            setFromHsb(argb >>> 24);
        }

        @Override protected void paintComponent(Graphics g)
        {
            Insets in = getInsets();
            int w = getWidth() - in.left - in.right, h = getHeight() - in.top - in.bottom;
            if (w <= 0 || h <= 0) return;
            if (image == null || image.getWidth() != w || image.getHeight() != h || imageHue != hue)
            {
                image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                for (int y = 0; y < h; y++)
                    for (int x = 0; x < w; x++)
                        image.setRGB(x, y, Color.HSBtoRGB(hue, x / (float) Math.max(1, w - 1), 1f - y / (float) Math.max(1, h - 1)));
                imageHue = hue;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.drawImage(image, in.left, in.top, null);
            int cx = in.left + Math.round(sat * (w - 1));
            int cy = in.top + Math.round((1f - bri) * (h - 1));
            g2.setColor(bri > 0.5f && sat < 0.8f || bri > 0.85f ? Color.BLACK : Color.WHITE);
            g2.setStroke(new BasicStroke(1.5f));
            g2.drawOval(cx - 5, cy - 5, 10, 10);
            g2.dispose();
        }
    }

    /** Vertical hue bar, red at the top. */
    final class HueBar extends JComponent
    {
        HueBar()
        {
            setPreferredSize(new Dimension(BAR_WIDTH, SV_SIZE));
            setToolTipText("Hue");
            setBorder(BorderFactory.createLineBorder(Color.DARK_GRAY));
            MouseAdapter mouse = new MouseAdapter()
            {
                @Override public void mousePressed(MouseEvent e) { pick(e); }
                @Override public void mouseDragged(MouseEvent e) { pick(e); }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        private void pick(MouseEvent e)
        {
            Insets in = getInsets();
            int h = Math.max(1, getHeight() - in.top - in.bottom - 1);
            hue = clamp((e.getY() - in.top) / (float) h);
            if (sat == 0f) sat = 1f;
            if (bri == 0f) bri = 1f;
            setFromHsb(argb >>> 24);
        }

        @Override protected void paintComponent(Graphics g)
        {
            Insets in = getInsets();
            int w = getWidth() - in.left - in.right, h = getHeight() - in.top - in.bottom;
            Graphics2D g2 = (Graphics2D) g.create();
            for (int y = 0; y < h; y++)
            {
                g2.setColor(Color.getHSBColor(y / (float) Math.max(1, h - 1), 1f, 1f));
                g2.drawLine(in.left, in.top + y, in.left + w - 1, in.top + y);
            }
            int cy = in.top + Math.round(hue * (h - 1));
            g2.setColor(Color.WHITE);
            g2.drawRect(in.left, cy - 2, w - 1, 4);
            g2.setColor(Color.BLACK);
            g2.drawRect(in.left, cy - 3, w - 1, 6);
            g2.dispose();
        }
    }

    /** Vertical alpha bar: opaque at the top, transparent at the bottom, over a checkerboard. */
    final class AlphaBar extends JComponent
    {
        AlphaBar()
        {
            setPreferredSize(new Dimension(BAR_WIDTH, SV_SIZE));
            setToolTipText("Alpha / opacity: 0 = fully transparent (bottom), 255 = opaque (top).");
            setBorder(BorderFactory.createLineBorder(Color.DARK_GRAY));
            MouseAdapter mouse = new MouseAdapter()
            {
                @Override public void mousePressed(MouseEvent e) { pick(e); }
                @Override public void mouseDragged(MouseEvent e) { pick(e); }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        private void pick(MouseEvent e)
        {
            Insets in = getInsets();
            int h = Math.max(1, getHeight() - in.top - in.bottom - 1);
            int alpha = Math.round((1f - clamp((e.getY() - in.top) / (float) h)) * 255f);
            argb = (alpha << 24) | (argb & 0x00ffffff);
            refresh();
        }

        @Override protected void paintComponent(Graphics g)
        {
            Insets in = getInsets();
            int w = getWidth() - in.left - in.right, h = getHeight() - in.top - in.bottom;
            Graphics2D g2 = (Graphics2D) g.create();
            g2.translate(in.left, in.top);
            paintChecker(g2, w, h, 5);
            int rgb = argb & 0x00ffffff;
            for (int y = 0; y < h; y++)
            {
                int alpha = Math.round((1f - y / (float) Math.max(1, h - 1)) * 255f);
                g2.setColor(new Color((alpha << 24) | rgb, true));
                g2.drawLine(0, y, w - 1, y);
            }
            int cy = Math.round((1f - (argb >>> 24) / 255f) * (h - 1));
            g2.setColor(Color.WHITE);
            g2.drawRect(0, cy - 2, w - 1, 4);
            g2.setColor(Color.BLACK);
            g2.drawRect(0, cy - 3, w - 1, 6);
            g2.dispose();
        }
    }

    /** Current colour (top) and new colour (bottom), both over a checkerboard. */
    final class Preview extends JComponent
    {
        Preview()
        {
            setBorder(BorderFactory.createLineBorder(Color.DARK_GRAY));
            setToolTipText("Top: current colour. Bottom: new colour.");
        }

        @Override protected void paintComponent(Graphics g)
        {
            Insets in = getInsets();
            int w = getWidth() - in.left - in.right, h = getHeight() - in.top - in.bottom;
            Graphics2D g2 = (Graphics2D) g.create();
            g2.translate(in.left, in.top);
            paintChecker(g2, w, h, 6);
            g2.setColor(new Color(original, true));
            g2.fillRect(0, 0, w, h / 2);
            g2.setColor(new Color(argb, true));
            g2.fillRect(0, h / 2, w, h - h / 2);
            g2.dispose();
        }
    }

    private static float clamp(float v) { return v < 0f ? 0f : v > 1f ? 1f : v; }
}
