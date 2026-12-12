package toolkit.windows;

import cwlib.resources.RAnimation;
import cwlib.types.SerializedResource;
import toolkit.utilities.FileChooser;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Animation Skeleton Preview: plays an .anim as a 3D skeleton ({@link SkeletonCanvas}) with Play/Pause,
 * frame stepping, a scrubber, speed, loop, bone labels and camera reset. Opened from right-click
 * .anim &gt; Preview Animation..., Tools &gt; Animation Viewer..., and the Preview... buttons of the
 * animation import and Custom Animation Tweaker forms. Components are named (animPreview...) for the
 * GUI tests.
 */
public final class AnimationPreviewDialog extends JDialog
{
    public static final String TITLE = "Animation Preview";
    public static final String[] SPEEDS = { "0.25\u00d7", "0.5\u00d7", "1\u00d7", "1.5\u00d7", "2\u00d7" };
    private static final double[] SPEED_VALUES = { 0.25, 0.5, 1, 1.5, 2 };
    /** Preview windows that are open (newest last), for the tests. */
    public static final List<AnimationPreviewDialog> OPEN = new ArrayList<>();

    private final SkeletonCanvas canvas = new SkeletonCanvas();
    private final JButton play = new JButton("Play"), back = new JButton("\u25c0|"), forward = new JButton("|\u25b6"),
        reset = new JButton("Reset View"), open = new JButton("Open .anim...");
    private final JSlider slider = new JSlider(0, 0, 0);
    private final JLabel frameLabel = new JLabel(" "), info = new JLabel(" ");
    private final JComboBox<String> speed = new JComboBox<>(SPEEDS);
    private final JCheckBox loop = new JCheckBox("Loop", true), labels = new JCheckBox("Show bone labels", false);
    private final Timer timer;
    private SkeletonPose pose;
    private double time;
    private long lastTick;
    private boolean updating;

    public AnimationPreviewDialog(Window owner, String title, RAnimation animation)
    {
        super(owner, title == null ? TITLE : TITLE + " - " + title, ModalityType.MODELESS);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        name(play, "animPreviewPlay"); name(back, "animPreviewBack"); name(forward, "animPreviewForward");
        name(reset, "animPreviewReset"); name(open, "animPreviewOpen"); name(slider, "animPreviewSlider");
        name(frameLabel, "animPreviewFrame"); name(info, "animPreviewInfo"); name(speed, "animPreviewSpeed");
        name(loop, "animPreviewLoop"); name(labels, "animPreviewLabels");
        play.setToolTipText("Play or pause the animation");
        back.setToolTipText("Step back one frame");
        forward.setToolTipText("Step forward one frame");
        reset.setToolTipText("Frame the whole skeleton again from the default angle");
        open.setToolTipText("Load an .anim file from disk into the viewer");
        slider.setToolTipText("Drag to scrub through the animation's frames");
        frameLabel.setToolTipText("Current frame and time");
        info.setToolTipText("Bones, frames, frame rate and the file's up axis (the preview always stands the skeleton upright)");
        speed.setToolTipText("Playback speed");
        loop.setToolTipText("Loop back to the first frame at the end");
        labels.setToolTipText("Show each bone's name (Sackboy's Bip01 names, or the bone hash in hex if unknown)");
        speed.setSelectedIndex(2);

        timer = new Timer(15, e -> tick());
        play.addActionListener(e -> setPlaying(!isPlaying()));
        back.addActionListener(e -> { setPlaying(false); step(-1); });
        forward.addActionListener(e -> { setPlaying(false); step(1); });
        reset.addActionListener(e -> canvas.resetView());
        labels.addActionListener(e -> canvas.setShowLabels(labels.isSelected()));
        slider.addChangeListener(e -> { if (!updating) { time = slider.getValue() / (double) fps(); showFrame(slider.getValue()); } });
        open.addActionListener(e ->
        {
            File f = FileChooser.openFile("animation.anim", "anim", false);
            if (f == null) return;
            try { loadFile(f); }
            catch (Exception ex) { JOptionPane.showMessageDialog(this, ex.getMessage(), TITLE, JOptionPane.ERROR_MESSAGE); }
        });

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        controls.add(back); controls.add(play); controls.add(forward);
        controls.add(new JLabel("Speed:")); controls.add(speed); controls.add(loop); controls.add(labels);
        controls.add(reset); controls.add(open);
        JPanel scrub = new JPanel(new BorderLayout(8, 0));
        scrub.add(slider, BorderLayout.CENTER);
        frameLabel.setPreferredSize(new Dimension(230, 20));
        scrub.add(frameLabel, BorderLayout.EAST);
        JPanel south = new JPanel(new BorderLayout());
        south.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        south.add(scrub, BorderLayout.NORTH);
        south.add(controls, BorderLayout.CENTER);
        south.add(info, BorderLayout.SOUTH);
        JPanel root = new JPanel(new BorderLayout());
        root.add(canvas, BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);
        setContentPane(root);
        setAnimation(animation);
        pack();
        setLocationRelativeTo(owner);
        OPEN.add(this);
    }

    /** Opens (shows) a preview; anim may be null for an empty viewer with Open .anim... */
    public static AnimationPreviewDialog open(Window owner, String title, RAnimation animation)
    {
        AnimationPreviewDialog d = new AnimationPreviewDialog(owner, title, animation);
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

    // ---------------------------------------------------------------- API

    public void setAnimation(RAnimation animation)
    {
        setPlaying(false);
        pose = animation == null ? null : new SkeletonPose(animation);
        canvas.setPose(pose);
        updating = true;
        slider.setMaximum(pose == null ? 0 : pose.getFrameCount() - 1);
        slider.setValue(0);
        updating = false;
        time = 0;
        boolean has = pose != null;
        for (JComponent c : new JComponent[] { play, back, forward, slider, reset }) c.setEnabled(has);
        info.setText(has ? String.format(Locale.ROOT, "%d bones  \u2022  %d frames  \u2022  %d fps  \u2022  %.2f s  \u2022  file up axis %s  \u2022  " +
            "left = cyan, right = amber, centre = white, pelvis = pink, face = lilac", pose.getBoneCount(), pose.getFrameCount(), pose.getFps(),
            pose.getDuration(), pose.getUpAxis()) : "No animation loaded: use Open .anim...");
        showFrame(0);
    }

    public void loadFile(File file) throws Exception
    {
        RAnimation anim;
        try { anim = new SerializedResource(file.getAbsolutePath()).loadResource(RAnimation.class); }
        catch (Exception ex) { throw new IllegalArgumentException(file.getName() + " isn't an .anim Toolkit can read (" + ex.getMessage() + ")."); }
        setAnimation(anim);
        setTitle(TITLE + " - " + file.getName());
    }

    public void setPlaying(boolean playing)
    {
        if (playing && pose == null) return;
        if (playing)
        {
            if (!loop.isSelected() && getFrame() >= pose.getFrameCount() - 1) { time = 0; showFrame(0); }
            lastTick = System.nanoTime();
            timer.start();
        }
        else timer.stop();
        play.setText(playing ? "Pause" : "Play");
    }

    public boolean isPlaying() { return timer.isRunning(); }

    public void step(int delta)
    {
        if (pose == null) return;
        int f = SkeletonPose.step(getFrame(), delta, pose.getFrameCount(), loop.isSelected());
        time = f / (double) fps();
        showFrame(f);
    }

    public void setFrame(int frame)
    {
        if (pose == null) return;
        int f = Math.max(0, Math.min(pose.getFrameCount() - 1, frame));
        time = f / (double) fps();
        showFrame(f);
    }

    public int getFrame() { return canvas.getFrame(); }
    public SkeletonPose getPose() { return pose; }
    public SkeletonCanvas getCanvas() { return canvas; }
    public double getSpeed() { return SPEED_VALUES[Math.max(0, speed.getSelectedIndex())]; }
    public void setLoop(boolean on) { loop.setSelected(on); }
    public String getFrameText() { return frameLabel.getText(); }

    /** Advances playback by a number of seconds (scaled by Speed), wrapping or stopping at the end. */
    public void advance(double seconds)
    {
        if (pose == null) return;
        int n = pose.getFrameCount();
        time += seconds * getSpeed();
        int f = (int) Math.floor(time * fps() + 1e-6);
        if (f >= n)
        {
            if (loop.isSelected()) { time = time % (n / (double) fps()); f = Math.floorMod((int) Math.floor(time * fps() + 1e-6), n); }
            else { f = n - 1; time = f / (double) fps(); setPlaying(false); }
        }
        showFrame(f);
    }

    // ---------------------------------------------------------------- helpers

    private int fps() { return pose == null ? 30 : pose.getFps(); }

    private void tick()
    {
        long now = System.nanoTime();
        double dt = (now - lastTick) / 1e9;
        lastTick = now;
        advance(Math.min(dt, 0.25));
    }

    private void showFrame(int f)
    {
        canvas.setFrame(f);
        updating = true;
        slider.setValue(f);
        updating = false;
        if (pose == null) { frameLabel.setText("Frame 0 / 0"); return; }
        frameLabel.setText(String.format(Locale.ROOT, "Frame %d / %d  (%.2f / %.2f s)", f + 1, pose.getFrameCount(),
            f / (double) pose.getFps(), pose.getDuration()));
    }

    private static void name(Component c, String n) { c.setName(n); }
}
