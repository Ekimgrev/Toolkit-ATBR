package toolkit.windows.utilities;

import cwlib.resources.RTexture;
import cwlib.util.Images;
import toolkit.utilities.FileChooser;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * SDF Texture Previewer: shows a signed-distance-field texture (a .tex from the tree, or a .png/.jpg/.dds/.tex
 * from disk) as the game's shader would draw it, with the shape and animation/reveal channels selectable
 * (not every SDF stores them in the same channels), invert options, threshold and edge softness, and playback
 * of the reveal animation (play/pause, scrub, speed, loop). Can show the raw texture beside the result.
 * The rendering math is in {@link SdfRenderer}. Components are named (sdf...) for the GUI tests.
 */
public final class SdfPreviewer extends JDialog
{
    public static final String TITLE = "SDF Texture Previewer";
    public static final String[] SPEEDS = { "0.25\u00d7", "0.5\u00d7", "1\u00d7", "2\u00d7", "4\u00d7" };
    private static final double[] SPEED_VALUES = { 0.25, 0.5, 1, 2, 4 };
    /** Seconds for one reveal at 1x. */
    private static final double BASE_SECONDS = 2.0;
    /** Preview windows that are open (newest last), for the tests. */
    public static final List<SdfPreviewer> OPEN = new ArrayList<>();

    private final SdfRenderer.Options options = new SdfRenderer.Options();
    private int[] source;
    private int width, height;
    private String sourceName;

    /** Largest rendered side (keeps huge windows fast). */
    public static final int MAX_RENDER_SIDE = 1280;
    private SdfRenderer.ScaledSampler sampler;
    private int outW, outH;
    private BufferedImage rendered, rawImage;
    private int[] renderedPixels, rawPixels;

    private final Canvas canvas = new Canvas();
    private final JComboBox<String> shapeChannel = new JComboBox<>(SdfRenderer.SHAPE_CHANNELS);
    private final JComboBox<String> animationChannel = new JComboBox<>(SdfRenderer.ANIMATION_CHANNELS);
    private final JCheckBox invertShape = new JCheckBox("Invert shape");
    private final JCheckBox invertAnimation = new JCheckBox("Invert animation");
    private final JSlider threshold = new JSlider(0, 100, 50);
    private final JSlider softness = new JSlider(0, 150, 4);
    private final JLabel thresholdLabel = new JLabel("0.50"), softnessLabel = new JLabel("0.04");
    private final JButton play = new JButton("Play");
    private final JSlider progress = new JSlider(0, 1000, 1000);
    private final JLabel progressLabel = new JLabel("100%");
    private final JComboBox<String> speed = new JComboBox<>(SPEEDS);
    private final JCheckBox loop = new JCheckBox("Loop", true);
    private final JComboBox<String> background = new JComboBox<>(SdfRenderer.BACKGROUNDS);
    private final JComboBox<String> fill = new JComboBox<>(new String[] { "White", "Cyan", "Black", "Custom..." });
    private final JCheckBox showRaw = new JCheckBox("Show raw beside");
    private final JButton load = new JButton("Load Image...");
    private final JLabel info = new JLabel(" ");
    private final Timer timer;
    private double position = 1;
    private long lastTick;
    private int customFill = 0xFFFFC040;
    private int lastFillIndex = 0;
    private boolean updating;

    public SdfPreviewer(Window owner, String title, BufferedImage image)
    {
        super(owner, title == null ? TITLE : TITLE + " - " + title, ModalityType.MODELESS);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        this.sourceName = title;

        name(shapeChannel, "sdfShapeChannel"); name(animationChannel, "sdfAnimationChannel");
        name(invertShape, "sdfInvertShape"); name(invertAnimation, "sdfInvertAnimation");
        name(threshold, "sdfThreshold"); name(softness, "sdfSoftness"); name(play, "sdfPlay");
        name(progress, "sdfProgress"); name(speed, "sdfSpeed"); name(loop, "sdfLoop");
        name(background, "sdfBackground"); name(fill, "sdfFill"); name(showRaw, "sdfShowRaw");
        name(load, "sdfLoad"); name(canvas, "sdfCanvas"); name(info, "sdfInfo");

        shapeChannel.setToolTipText("Channel that stores the shape's signed distance field (usually Red)");
        animationChannel.setToolTipText("Channel that stores the draw order of the reveal animation (usually Green), or None");
        invertShape.setToolTipText("Turn on if the shape is stored the other way round (inside darker than outside)");
        invertAnimation.setToolTipText("Turn on if the reveal runs from bright to dark instead of dark to bright");
        threshold.setToolTipText("Shape channel value at the edge of the shape (0.00 - 1.00)");
        softness.setToolTipText("Width of the soft edge (anti-aliasing) around the threshold, 0.00 - 1.50");
        play.setToolTipText("Play or pause the reveal animation");
        progress.setToolTipText("Scrub through the reveal animation (0% - 100%)");
        speed.setToolTipText("Playback speed");
        loop.setToolTipText("Start the reveal again when it finishes");
        background.setToolTipText("Background behind the shape");
        fill.setToolTipText("Colour of the shape");
        showRaw.setToolTipText("Show the original texture beside the rendered SDF");
        load.setToolTipText("Open a .png, .jpg, .dds or .tex file from disk");
        animationChannel.setSelectedIndex(2);
        speed.setSelectedIndex(2);

        shapeChannel.addActionListener(e -> { options.shapeChannel = shapeChannel.getSelectedIndex(); redraw(); });
        animationChannel.addActionListener(e ->
        {
            options.animationChannel = animationChannel.getSelectedIndex() - 1;
            updateAnimationEnabled();
            redraw();
        });
        invertShape.addActionListener(e -> { options.invertShape = invertShape.isSelected(); redraw(); });
        invertAnimation.addActionListener(e -> { options.invertAnimation = invertAnimation.isSelected(); redraw(); });
        threshold.addChangeListener(e ->
        {
            options.threshold = threshold.getValue() / 100f;
            thresholdLabel.setText(String.format(Locale.ROOT, "%.2f", options.threshold));
            redraw();
        });
        softness.addChangeListener(e ->
        {
            options.softness = softness.getValue() / 100f;
            softnessLabel.setText(String.format(Locale.ROOT, "%.2f", options.softness));
            redraw();
        });
        progress.addChangeListener(e ->
        {
            if (updating) return;
            setPlaying(false);
            position = progress.getValue() / 1000.0;
            redraw();
        });
        play.addActionListener(e -> setPlaying(!isPlaying()));
        background.addActionListener(e -> { options.background = background.getSelectedIndex(); redraw(); });
        fill.addActionListener(e -> chooseFill());
        showRaw.addActionListener(e -> { canvas.revalidate(); redraw(); });
        load.addActionListener(e -> loadFromDisk());

        timer = new Timer(16, e -> tick());

        JPanel controls = new JPanel();
        controls.setLayout(new BoxLayout(controls, BoxLayout.Y_AXIS));
        controls.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        controls.add(row(new JLabel("Shape channel:"), shapeChannel, invertShape));
        controls.add(row(new JLabel("Animation channel:"), animationChannel, invertAnimation));
        controls.add(row(new JLabel("Threshold:"), sized(threshold, 160), thresholdLabel,
            new JLabel("   Edge softness:"), sized(softness, 120), softnessLabel));
        controls.add(row(play, progress, progressLabel, new JLabel("Speed:"), speed, loop));
        controls.add(row(new JLabel("Background:"), background, new JLabel("Fill:"), fill, showRaw, load));
        info.setBorder(BorderFactory.createEmptyBorder(2, 4, 0, 0));
        controls.add(row(info));

        JPanel root = new JPanel(new BorderLayout());
        root.add(canvas, BorderLayout.CENTER);
        root.add(controls, BorderLayout.SOUTH);
        setContentPane(root);
        addWindowListener(new WindowAdapter()
        {
            @Override public void windowClosed(WindowEvent e) { timer.stop(); }
        });

        setImage(image, title);
        updateAnimationEnabled();
        setSize(760, 640);
        setLocationRelativeTo(owner);
        OPEN.add(this);
    }

    private static JPanel row(Component... components)
    {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        for (Component c : components) p.add(c);
        p.setAlignmentX(LEFT_ALIGNMENT);
        return p;
    }

    private static JComponent sized(JComponent c, int w)
    {
        c.setPreferredSize(new Dimension(w, c.getPreferredSize().height));
        return c;
    }

    private static void name(Component c, String name) { c.setName(name); }

    /** Opens (shows) the previewer; image may be null for an empty previewer with Load Image... */
    public static SdfPreviewer open(Window owner, String title, BufferedImage image)
    {
        SdfPreviewer d = new SdfPreviewer(owner, title, image);
        d.setVisible(true);
        return d;
    }

    @Override
    public void dispose()
    {
        timer.stop();
        OPEN.remove(this);
        super.dispose();
    }

    // ---------------------------------------------------------------- image

    /** Shows an image (null clears). */
    public void setImage(BufferedImage image, String name)
    {
        setPlaying(false);
        this.sourceName = name;
        if (image == null)
        {
            source = null; width = height = 0;
            rendered = rawImage = null; renderedPixels = rawPixels = null;
            info.setText("No image loaded. Use Load Image... to open a .png, .jpg, .dds or .tex file.");
        }
        else
        {
            width = image.getWidth();
            height = image.getHeight();
            source = SdfRenderer.argb(image);
            sampler = null;
            rendered = rawImage = null;
            info.setText((name == null ? "Image" : name) + ": " + width + " \u00d7 " + height);
        }
        position = 1;
        redraw();
    }

    /** Loads a .tex/.dds/.gtf or a normal image file. */
    public static BufferedImage readImage(File file) throws Exception
    {
        String lower = file.getName().toLowerCase(Locale.ROOT);
        byte[] data = Files.readAllBytes(file.toPath());
        if (lower.endsWith(".tex") || lower.endsWith(".dds") || lower.endsWith(".gtf"))
        {
            BufferedImage image;
            try { image = new RTexture(data).getImage(); }
            catch (Exception ex) { image = Images.fromDDS(data); }
            if (image == null) throw new IllegalArgumentException("Couldn't decode " + file.getName() + " as a texture");
            return image;
        }
        BufferedImage image = ImageIO.read(file);
        if (image == null)
        {
            // Maybe a texture without the usual extension.
            try { image = new RTexture(data).getImage(); } catch (Exception ignored) { }
        }
        if (image == null) throw new IllegalArgumentException("Couldn't read " + file.getName() + " as an image");
        return image;
    }

    private void loadFromDisk()
    {
        File f = FileChooser.openFile("texture.png", "png,jpg,jpeg,bmp,gif,dds,tex,gtf", false);
        if (f == null) return;
        try
        {
            BufferedImage image = readImage(f);
            setTitle(TITLE + " - " + f.getName());
            setImage(image, f.getName());
        }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(this, ex.getMessage(), TITLE, JOptionPane.ERROR_MESSAGE);
        }
    }

    private void chooseFill()
    {
        int index = fill.getSelectedIndex();
        switch (index)
        {
            case 0 -> options.fill = 0xFFFFFFFF;
            case 1 -> options.fill = 0xFF40E0FF;
            case 2 -> options.fill = 0xFF000000;
            default ->
            {
                Integer picked = ArgbColorPicker.showDialog(this, "SDF Fill Colour", customFill);
                Color chosen = picked == null ? null : new Color(picked, true);
                if (chosen == null)
                {
                    updating = true;
                    fill.setSelectedIndex(lastFillIndex);
                    updating = false;
                    return;
                }
                customFill = chosen.getRGB();
                options.fill = customFill;
            }
        }
        lastFillIndex = fill.getSelectedIndex();
        redraw();
    }

    // ---------------------------------------------------------------- animation

    public boolean isPlaying() { return timer.isRunning(); }

    public void setPlaying(boolean playing)
    {
        if (playing && source != null && options.animationChannel != SdfRenderer.CHANNEL_NONE)
        {
            if (position >= 1) position = 0;
            lastTick = System.nanoTime();
            timer.start();
            play.setText("Pause");
            redraw();
        }
        else
        {
            timer.stop();
            play.setText("Play");
        }
    }

    private void tick()
    {
        long now = System.nanoTime();
        double dt = (now - lastTick) / 1e9;
        lastTick = now;
        position += dt * SPEED_VALUES[Math.max(0, speed.getSelectedIndex())] / BASE_SECONDS;
        if (position >= 1)
        {
            if (loop.isSelected()) position = position % 1.0;
            else
            {
                position = 1;
                setPlaying(false);
            }
        }
        redraw();
    }

    private void updateAnimationEnabled()
    {
        boolean on = options.animationChannel != SdfRenderer.CHANNEL_NONE;
        if (!on) setPlaying(false);
        for (Component c : new Component[] { invertAnimation, play, progress, speed, loop }) c.setEnabled(on);
    }

    /** Current reveal progress, 0..1. */
    public double getProgress() { return position; }

    public SdfRenderer.Options getOptions() { return options; }

    public BufferedImage getRendered() { return rendered; }

    public String getSourceName() { return sourceName; }

    public boolean isShowingRaw() { return showRaw.isSelected(); }

    // ---------------------------------------------------------------- drawing

    private void redraw()
    {
        options.progress = (float) position;
        updating = true;
        progress.setValue((int) Math.round(position * 1000));
        updating = false;
        progressLabel.setText(Math.round(position * 100) + "%");
        if (source != null)
        {
            ensureOutputSize();
            if (rendered != null)
            {
                SdfRenderer.renderScaled(source, sampler, options, renderedPixels);
                if (showRaw.isSelected()) SdfRenderer.renderRawScaled(source, sampler, options.background, rawPixels);
            }
        }
        canvas.repaint();
    }

    /** Size of one preview area (half the canvas when the raw texture is shown beside). */
    private int areaWidth()
    {
        boolean raw = showRaw.isSelected();
        int gap = raw ? 8 : 0;
        return Math.max(1, (canvas.getWidth() - gap) / (raw ? 2 : 1));
    }

    /**
     * The size the image is drawn at: fitted to the preview area, keeping its aspect ratio, enlarged by whole
     * numbers when small, and capped at {@link #MAX_RENDER_SIDE} per side.
     */
    int[] displaySize()
    {
        int areaW = canvas.getWidth() > 0 ? areaWidth() : 640;
        int areaH = canvas.getHeight() > 0 ? canvas.getHeight() : 440;
        double scale = Math.min(areaW / (double) width, areaH / (double) height);
        if (scale > 1) scale = Math.max(1, Math.floor(scale));
        int w = Math.max(1, (int) Math.round(width * scale));
        int h = Math.max(1, (int) Math.round(height * scale));
        int longest = Math.max(w, h);
        if (longest > MAX_RENDER_SIDE)
        {
            double k = MAX_RENDER_SIDE / (double) longest;
            w = Math.max(1, (int) Math.round(w * k));
            h = Math.max(1, (int) Math.round(h * k));
        }
        return new int[] { w, h };
    }

    /** Allocates the output images and sampler for the current display size, if it changed. */
    private void ensureOutputSize()
    {
        if (source == null) return;
        int[] d = displaySize();
        if (rendered != null && d[0] == outW && d[1] == outH && sampler != null && sampler.matches(width, height, outW, outH))
            return;
        outW = d[0];
        outH = d[1];
        sampler = new SdfRenderer.ScaledSampler(width, height, outW, outH);
        rendered = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_ARGB);
        rawImage = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_ARGB);
        renderedPixels = ((DataBufferInt) rendered.getRaster().getDataBuffer()).getData();
        rawPixels = ((DataBufferInt) rawImage.getRaster().getDataBuffer()).getData();
    }

    /** Output size of the last render (for tests). */
    public Dimension getOutputSize() { return new Dimension(outW, outH); }

    /** Draws the rendered image (and the raw one beside it) 1:1, or scaled if the panel is larger than the cap. */
    private final class Canvas extends JPanel
    {
        Canvas()
        {
            setPreferredSize(new Dimension(640, 440));
            setBackground(new Color(0x202020));
            addComponentListener(new java.awt.event.ComponentAdapter()
            {
                @Override public void componentResized(java.awt.event.ComponentEvent e)
                {
                    if (source == null) return;
                    int[] d = displaySize();
                    if (d[0] != outW || d[1] != outH) redraw();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g)
        {
            super.paintComponent(g);
            if (source != null && rendered == null) redraw();
            if (rendered == null)
            {
                g.setColor(Color.LIGHT_GRAY);
                String text = "No image loaded";
                g.drawString(text, (getWidth() - g.getFontMetrics().stringWidth(text)) / 2, getHeight() / 2);
                return;
            }
            boolean raw = showRaw.isSelected() && rawImage != null;
            int gap = raw ? 8 : 0;
            int areaW = (getWidth() - gap) / (raw ? 2 : 1);
            drawFit((Graphics2D) g, rendered, 0, areaW);
            if (raw) drawFit((Graphics2D) g, rawImage, areaW + gap, areaW);
        }

        private void drawFit(Graphics2D g, BufferedImage image, int x0, int areaW)
        {
            int w = image.getWidth(), h = image.getHeight();
            if (w > areaW || h > getHeight())
            {
                double scale = Math.min(areaW / (double) w, getHeight() / (double) h);
                w = Math.max(1, (int) Math.round(w * scale));
                h = Math.max(1, (int) Math.round(h * scale));
            }
            int x = x0 + (areaW - w) / 2, y = (getHeight() - h) / 2;
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, w == image.getWidth() && h == image.getHeight() ?
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(image, x, y, w, h, null);
        }
    }
}
