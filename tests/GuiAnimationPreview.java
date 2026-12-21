import configurations.Config;
import cwlib.enums.CompressionFlags;
import cwlib.io.imports.anim.*;
import cwlib.resources.RAnimation;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.animation.AnimBone;
import cwlib.structs.animation.Locator;
import cwlib.types.data.GUID;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector4f;
import toolkit.functions.AnimationImportCallbacks;
import toolkit.templates.CustomAnimationTweaker;
import toolkit.windows.*;
import toolkit.windows.Toolkit;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.Math;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;

/**
 * 3D Animation Skeleton Preview, under xvfb:
 *   xvfb-run -a -s "-screen 0 1600x1000x24" java -cp toolkit.jar tests/GuiAnimationPreview.java [work-dir] [screenshot.png]
 * A synthetic Sackboy-like Bip01 skeleton animation (Z-up and Y-up) always runs. The private reference files
 * /workspace/anim-debug/anim-tweaker.bin and mixamo-sample.fbx are used when present (skipped otherwise; never
 * copied or committed).
 */
public class GuiAnimationPreview
{
    static final java.io.PrintStream OUT = System.out;
    static int failures = 0;
    static final File PRIVATE_TWEAKER = new File("/workspace/anim-debug/anim-tweaker.bin");
    static final File PRIVATE_FBX = new File("/workspace/anim-debug/mixamo-sample.fbx");

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "  ok   " : "  FAIL ") + what);
        if (!ok) failures++;
    }

    // ---------- synthetic Bip01 humanoid: Z-up, left = +X, facing -Y (units like Sackboy's) ----------
    record B(String name, String parent, float x, float y, float z) { }

    static List<B> skeleton()
    {
        List<B> b = new ArrayList<>();
        b.add(new B("Dummy01", null, 0, 0, 0)); b.add(new B("Bip01", "Dummy01", 0, 0, 0));
        b.add(new B("Bip01 Footsteps", "Bip01", 0, 0, 0)); b.add(new B("Bip01 Pelvis", "Bip01", 0, 0, 40));
        b.add(new B("Bip01 Spine", "Bip01 Pelvis", 0, 0, 8)); b.add(new B("Bip01 Spine1", "Bip01 Spine", 0, 0, 8));
        b.add(new B("Bip01 Neck", "Bip01 Spine1", 0, 0, 10)); b.add(new B("Bip01 Head", "Bip01 Neck", 0, 0, 6));
        for (int s = 0; s < 2; s++)
        {
            String S = s == 0 ? "L" : "R"; float m = s == 0 ? 1 : -1;
            b.add(new B("Bip01 " + S + " Clavicle", "Bip01 Spine1", 3 * m, 0, 8)); b.add(new B("Bip01 " + S + " UpperArm", "Bip01 " + S + " Clavicle", 6 * m, 0, 0));
            b.add(new B("Bip01 " + S + " Forearm", "Bip01 " + S + " UpperArm", 10 * m, 0, 0)); b.add(new B("Bip01 " + S + " Hand", "Bip01 " + S + " Forearm", 9 * m, 0, 0));
            b.add(new B("Bip01 " + S + " Thigh", "Bip01 Pelvis", 5 * m, 0, -2)); b.add(new B("Bip01 " + S + " Calf", "Bip01 " + S + " Thigh", 0, 0, -18));
            b.add(new B("Bip01 " + S + " Foot", "Bip01 " + S + " Calf", 0, 0, -17)); b.add(new B("Bip01 " + S + " Toe0", "Bip01 " + S + " Foot", 0, -6, -3));
        }
        return b;
    }

    static final int FRAMES = 24;

    /** A walk-and-wave cycle; yUp turns the whole thing (Dummy01) so +Z becomes +Y. */
    static RAnimation synthetic(boolean yUp)
    {
        List<B> s = skeleton();
        int n = s.size();
        Map<String, Integer> idx = new HashMap<>();
        for (int i = 0; i < n; i++) idx.put(s.get(i).name, i);
        AnimBone[] bones = new AnimBone[n];
        for (int i = 0; i < n; i++)
            bones[i] = new AnimBone(RAnimation.calculateAnimationHash(s.get(i).name), s.get(i).parent == null ? -1 : idx.get(s.get(i).parent), -1, -1);
        for (int i = n - 1; i >= 0; i--)
        {
            int p = bones[i].parent;
            if (p < 0) continue;
            bones[i].nextSibling = bones[p].firstChild;
            bones[p].firstChild = i;
        }
        String[] rotNames = { "Bip01 L UpperArm", "Bip01 L Forearm", "Bip01 R UpperArm", "Bip01 L Thigh", "Bip01 R Thigh", "Bip01 L Calf", "Bip01 R Calf", "Bip01 Spine1" };
        int[] rot = new int[rotNames.length];
        for (int i = 0; i < rot.length; i++) rot[i] = idx.get(rotNames[i]);
        int pelvis = idx.get("Bip01 Pelvis");
        RAnimation a = new RAnimation();
        a.bones = bones; a.numFrames = FRAMES; a.fps = 24; a.loopStart = 0; a.morphCount = 0; a.fat = false;
        a.posOffset = new Vector4f(0, 0, 0, 1); a.posScale = new Vector4f(1, 1, 1, 1); a.locators = new Locator[0];
        a.rotBonesAnimated = new byte[rot.length];
        for (int i = 0; i < rot.length; i++) a.rotBonesAnimated[i] = (byte) rot[i];
        a.posBonesAnimated = new byte[] { (byte) pelvis };
        a.scaledBonesAnimated = new byte[0]; a.morphsAnimated = new byte[0]; a.packedMorph = new float[0];
        a.packedRotation = new Vector4f[n + rot.length * (FRAMES - 1)];
        a.packedPosition = new Vector4f[n + (FRAMES - 1)];
        a.packedScale = new Vector4f[n];
        for (int f = 0; f < FRAMES; f++)
        {
            double ph = 2 * Math.PI * f / FRAMES, swing = Math.sin(ph);
            Quaternionf[] q = {
                new Quaternionf().rotateY((float) (-1.1 - 0.5 * swing)),        // L arm raised, waving
                new Quaternionf().rotateY((float) (-0.6 - 0.6 * Math.max(0, swing))),
                new Quaternionf().rotateY((float) (-1.2)).rotateX((float) (0.5 * swing)), // R arm down, swinging
                new Quaternionf().rotateX((float) (0.55 * swing)),
                new Quaternionf().rotateX((float) (-0.55 * swing)),
                new Quaternionf().rotateX((float) (-0.6 * Math.max(0, -swing))),
                new Quaternionf().rotateX((float) (-0.6 * Math.max(0, swing))),
                new Quaternionf().rotateZ((float) (0.15 * swing)) };
            Vector3f pel = new Vector3f(0, 0, (float) (40 + 1.5 * Math.abs(Math.cos(ph))));
            if (f == 0)
            {
                for (int i = 0; i < n; i++)
                {
                    B b = s.get(i);
                    a.packedPosition[i] = new Vector4f(b.x, b.y, b.z, 1);
                    Quaternionf r = new Quaternionf();
                    if (i == 0 && yUp) r.rotateX((float) (-Math.PI / 2));
                    a.packedRotation[i] = new Vector4f(r.x, r.y, r.z, r.w);
                    a.packedScale[i] = new Vector4f(1, 1, 1, 1);
                }
                for (int i = 0; i < rot.length; i++) a.packedRotation[rot[i]] = new Vector4f(q[i].x, q[i].y, q[i].z, q[i].w);
                a.packedPosition[pelvis] = new Vector4f(pel, 1);
            }
            else
            {
                for (int i = 0; i < rot.length; i++) a.packedRotation[n + (f - 1) * rot.length + i] = new Vector4f(q[i].x, q[i].y, q[i].z, q[i].w);
                a.packedPosition[n + (f - 1)] = new Vector4f(pel, 1);
            }
        }
        return a;
    }

    static int idx(SkeletonPose p, String name)
    {
        for (int i = 0; i < p.getBoneCount(); i++) if (p.getName(i).equals(name)) return i;
        return -1;
    }

    /** Finite everywhere, upright (head over pelvis over feet) and non-degenerate on every frame. */
    static void checkUpright(String what, SkeletonPose p)
    {
        int bad = 0, notUp = 0;
        int pel = idx(p, "Bip01 Pelvis"), head = idx(p, "Bip01 Head"), lf = idx(p, "Bip01 L Foot"), rf = idx(p, "Bip01 R Foot");
        for (int f = 0; f < p.getFrameCount(); f++)
        {
            Vector3f[] w = p.getFrame(f);
            for (Vector3f v : w) if (!Float.isFinite(v.x) || !Float.isFinite(v.y) || !Float.isFinite(v.z)) bad++;
            if (pel >= 0 && head >= 0 && !(w[head].y > w[pel].y)) notUp++;
            if (pel >= 0 && lf >= 0 && rf >= 0 && !(w[pel].y > Math.min(w[lf].y, w[rf].y))) notUp++;
        }
        Vector3f ext = p.getMax().sub(p.getMin());
        check(bad == 0 && p.getNonFiniteCount() == 0, what + ": zero NaN / infinite joint positions over " + p.getFrameCount() + " frames");
        check(pel >= 0 && head >= 0 && notUp == 0, what + ": stands upright on every frame (head above pelvis above feet; file up axis " + p.getUpAxis() + ")");
        check(ext.y > 1e-3 && ext.x > 1e-3 && ext.z > 1e-4 && ext.y >= ext.x * 0.5, String.format(Locale.ROOT,
            "%s: non-degenerate bounds, tallest upright (%.2f x %.2f x %.2f)", what, ext.x, ext.y, ext.z));
    }

    public static void main(String[] args)
    {
        try { run(args); }
        catch (Throwable t) { t.printStackTrace(OUT); OUT.println("FAILED with " + t); System.exit(1); }
    }

    static void run(String[] args) throws Exception
    {
        Path work = (args.length > 0 ? new File(args[0]) : Files.createTempDirectory("gui-anim-preview").toFile()).toPath().toAbsolutePath();
        File shotFile = new File(args.length > 1 ? args[1] : "/workspace/out/final/screenshots/animation-preview.png");
        Files.createDirectories(work);
        Config.path = work.resolve("config.json");
        Config.initialize();
        toolkit.Launcher.installLookAndFeel();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        ResourceSystem.GUI_MODE = true;

        // ---------------------------------------------------------------- math
        OUT.println("Synthetic Bip01 skeleton (Z-up)");
        RAnimation zAnim = synthetic(false);
        SkeletonPose z = new SkeletonPose(zAnim);
        check(z.getBoneCount() == 24 && z.getFrameCount() == FRAMES && z.getFps() == 24, "24 bones, 24 frames, 24 fps");
        check(z.getUpAxis().equals("+Z"), "up axis detected as +Z (" + z.getUpAxis() + ")");
        checkUpright("Z-up synthetic", z);
        int lHand = idx(z, "Bip01 L Hand"), rHand = idx(z, "Bip01 R Hand"), lFore = idx(z, "Bip01 L Forearm"), lToe = idx(z, "Bip01 L Toe0"), lFoot = idx(z, "Bip01 L Foot");
        Vector3f[] f0 = z.getFrame(0);
        check(f0[lHand].x > 0 && f0[rHand].x < 0, "character's left on +X, right on -X (left/right not swapped)");
        check(f0[lToe].z > f0[lFoot].z, "facing +Z (toes point at the camera's default side)");
        double maxErr = 0;
        for (int f = 0; f < FRAMES; f++)
        {
            Vector3f[] w = z.getFrame(f);
            maxErr = Math.max(maxErr, Math.abs(w[lHand].distance(w[lFore]) - 9));
            maxErr = Math.max(maxErr, Math.abs(w[idx(z, "Bip01 L Calf")].distance(w[idx(z, "Bip01 L Thigh")]) - 18));
        }
        check(maxErr < 1e-3, String.format(Locale.ROOT, "parent -> child bone lengths kept on every frame (max error %.2e)", maxErr));
        boolean hier = true;
        for (int i = 0; i < z.getBoneCount(); i++) if (z.getParent(i) != zAnim.bones[i].parent) hier = false;
        check(hier && z.getParent(idx(z, "Bip01 L Hand")) == lFore, "hierarchy follows the file (L Hand's parent is L Forearm)");
        check(z.getFrame(0)[lHand].distance(z.getFrame(FRAMES / 4)[lHand]) > 1, "frames differ (the arm waves)");
        Vector3f raw = z.computeWorld(5)[lHand], turned = z.getOrientation().transform(new Vector3f(raw));
        check(turned.distance(z.getFrame(5)[lHand]) < 1e-4, "upright positions are the file's world positions turned");

        OUT.println("Synthetic Bip01 skeleton (Y-up)");
        SkeletonPose y = new SkeletonPose(synthetic(true));
        check(y.getUpAxis().equals("+Y"), "up axis detected as +Y (" + y.getUpAxis() + ")");
        checkUpright("Y-up synthetic", y);
        double same = 0;
        for (int f = 0; f < FRAMES; f++) for (int i = 0; i < y.getBoneCount(); i++) same = Math.max(same, y.getFrame(f)[i].distance(z.getFrame(f)[i]));
        check(same < 1e-3, String.format(Locale.ROOT, "Y-up and Z-up versions preview the same upright pose (max diff %.2e)", same));

        OUT.println("Bone names and playback stepping");
        check(SkeletonPose.boneName(RAnimation.calculateAnimationHash("Bip01 L Thigh")).equals("Bip01 L Thigh"), "Bip01 hash -> name");
        check(SkeletonPose.boneName(RAnimation.calculateAnimationHash("bone_eye_left")).equals("bone_eye_left"), "face bone hash -> name");
        check(SkeletonPose.boneName(0x1234abcd).equals("bone_1234abcd"), "unknown hash shows as hex: " + SkeletonPose.boneName(0x1234abcd));
        check(SkeletonPose.side("Bip01 L Hand") == SkeletonPose.Side.LEFT && SkeletonPose.side("Bip01 R Calf") == SkeletonPose.Side.RIGHT &&
              SkeletonPose.side("Bip01 Pelvis") == SkeletonPose.Side.ROOT && SkeletonPose.side("Bip01 Head") == SkeletonPose.Side.CENTER, "left/right/centre/pelvis colouring groups");
        check(SkeletonPose.step(23, 1, 24, true) == 0 && SkeletonPose.step(0, -1, 24, true) == 23 && SkeletonPose.step(23, 1, 24, false) == 23 &&
              SkeletonPose.step(0, -1, 24, false) == 0 && SkeletonPose.step(5, 1, 24, false) == 6, "step forward/back wraps when looping, clamps otherwise");

        // ---------------------------------------------------------------- private files
        RAnimation showcase = zAnim;
        String showcaseLabel = "synthetic walk + wave";
        CustomAnimationTweaker.Base base = null;
        if (PRIVATE_TWEAKER.isFile())
        {
            OUT.println("Private reference: the .anim inside anim-tweaker.bin");
            CustomAnimationTweaker.Request rq = new CustomAnimationTweaker.Request();
            rq.base = CustomAnimationTweaker.BaseKind.MOD;
            rq.baseFile = PRIVATE_TWEAKER;
            base = CustomAnimationTweaker.loadBase(rq);
            check(base.animation != null, "base animation loaded");
            if (base.animation != null)
            {
                SkeletonPose bp = new SkeletonPose(base.animation);
                OUT.println("       " + bp.getBoneCount() + " bones, " + bp.getFrameCount() + " frames, " + bp.getFps() + " fps, up " + bp.getUpAxis());
                check(bp.getBoneCount() == 43, "43 Sackboy bones");
                checkUpright("anim-tweaker.bin .anim", bp);
                BufferedImage img = render(bp, bp.getFrameCount() / 2);
                check(coloured(img, SkeletonCanvas.LEFT) > 30 && coloured(img, SkeletonCanvas.RIGHT) > 30, "renders left (cyan) and right (amber) limbs");
            }
        }
        else OUT.println("  skip /workspace/anim-debug/anim-tweaker.bin not present");
        if (PRIVATE_FBX.isFile() && base != null && base.animation != null)
        {
            OUT.println("Private reference: mixamo-sample.fbx retargeted onto that skeleton");
            CustomAnimationTweaker.Request rq = new CustomAnimationTweaker.Request();
            rq.source = CustomAnimationTweaker.SourceKind.IMPORT;
            rq.base = CustomAnimationTweaker.BaseKind.MOD;
            rq.baseFile = PRIVATE_TWEAKER;
            rq.animationFile = PRIVATE_FBX;
            RAnimation ra = CustomAnimationTweaker.previewAnimation(rq);
            SkeletonPose rp = new SkeletonPose(ra);
            OUT.println("       " + rp.getBoneCount() + " bones, " + rp.getFrameCount() + " frames, " + rp.getFps() + " fps, up " + rp.getUpAxis());
            check(rp.getFrameCount() > 300, "hundreds of frames (" + rp.getFrameCount() + ")");
            checkUpright("retargeted mixamo-sample.fbx", rp);
            BufferedImage img = render(rp, rp.getFrameCount() / 3);
            check(coloured(img, SkeletonCanvas.LEFT) > 30 && coloured(img, SkeletonCanvas.RIGHT) > 30, "renders left (cyan) and right (amber) limbs");
            showcase = ra;
            showcaseLabel = "mixamo-sample.fbx (retargeted onto Sackboy)";
        }
        else OUT.println("  skip /workspace/anim-debug/mixamo-sample.fbx retarget not present");

        // ---------------------------------------------------------------- dialog
        OUT.println("Preview dialog");
        AnimationPreviewDialog[] dd = { null };
        final RAnimation sc = showcase;
        final String scl = showcaseLabel;
        onEdt(() -> { dd[0] = AnimationPreviewDialog.open(null, scl, sc); dd[0].setSize(1100, 760); dd[0].validate(); });
        AnimationPreviewDialog d = dd[0];
        int frames = d.getPose().getFrameCount();
        onEdt(() -> { d.setLoop(true); d.setFrame(frames - 1); d.step(1); });
        check(d.getFrame() == 0, "Step Forward at the last frame loops to 0");
        onEdt(() -> d.step(-1));
        check(d.getFrame() == frames - 1, "Step Back at frame 0 loops to the last frame");
        onEdt(() -> { d.setLoop(false); d.step(1); });
        check(d.getFrame() == frames - 1, "without Loop, Step Forward stops at the last frame");
        onEdt(() -> { d.setFrame(0); d.advance(1.0 / d.getPose().getFps() * 3 + 1e-4); });
        check(d.getFrame() == 3, "advancing 3 frames of time at 1x lands on frame 3 (" + d.getFrame() + ")");
        onEdt(() -> { JComboBox<?> sp = find(d, "animPreviewSpeed", JComboBox.class); sp.setSelectedIndex(4); d.setFrame(0); d.advance(1.0 / d.getPose().getFps() * 3 + 1e-4); });
        check(d.getFrame() == 6 && d.getSpeed() == 2, "at 2x the same time covers 6 frames");
        onEdt(() -> { d.setLoop(false); d.setFrame(frames - 2); d.setPlaying(true); d.advance(10); });
        check(d.getFrame() == frames - 1 && !d.isPlaying(), "playback without Loop stops at the end");
        onEdt(() -> { d.setLoop(true); d.setFrame(frames - 1); d.advance(1.5 / d.getPose().getFps() / 2); });
        check(d.getFrame() >= 0 && d.getFrame() < frames, "playback with Loop wraps round");
        JComboBox<?> speeds = find(d, "animPreviewSpeed", JComboBox.class);
        List<String> sl = new ArrayList<>();
        for (int i = 0; speeds != null && i < speeds.getItemCount(); i++) sl.add(String.valueOf(speeds.getItemAt(i)));
        check(sl.equals(List.of("0.25\u00d7", "0.5\u00d7", "1\u00d7", "1.5\u00d7", "2\u00d7")), "speed choices " + sl);
        onEdt(() -> { speeds.setSelectedIndex(2); d.setFrame(4); });
        check(d.getFrameText().startsWith("Frame 5 / " + frames) && d.getFrameText().contains(" s)"), "frame label: " + d.getFrameText());
        JSlider slider = find(d, "animPreviewSlider", JSlider.class);
        onEdt(() -> slider.setValue(7));
        check(d.getFrame() == 7, "scrubber moves the frame");
        JLabel info = find(d, "animPreviewInfo", JLabel.class);
        check(info != null && info.getText().contains(d.getPose().getBoneCount() + " bones") && info.getText().contains(frames + " frames") &&
              info.getText().contains("fps"), "info bar: " + (info == null ? "-" : info.getText()));
        List<String> missing = new ArrayList<>();
        for (String n : new String[] { "animPreviewCanvas", "animPreviewPlay", "animPreviewBack", "animPreviewForward", "animPreviewSlider",
            "animPreviewFrame", "animPreviewSpeed", "animPreviewLoop", "animPreviewLabels", "animPreviewReset", "animPreviewOpen", "animPreviewInfo" })
        {
            JComponent c = find(d, n, JComponent.class);
            if (c == null || c.getToolTipText() == null || c.getToolTipText().isBlank()) missing.add(n);
        }
        check(missing.isEmpty(), "every preview control exists with a tooltip " + missing);
        SkeletonCanvas canvas = d.getCanvas();
        double dist0 = canvas.getDistance();
        onEdt(() -> { canvas.orbit(0.8, 0.2); canvas.zoom(0.5); canvas.pan(40, 10); });
        check(Math.abs(canvas.getDistance() - dist0 * 0.5) < 1e-6, "zoom changes the camera distance");
        onEdt(canvas::resetView);
        check(Math.abs(canvas.getDistance() - dist0) < 1e-6, "Reset View re-frames the skeleton");
        check(dist0 > 0 && Double.isFinite(dist0), "camera framed at a finite distance (" + dist0 + ")");
        // Mouse: wheel zoom and left-drag orbit through the real listeners.
        onEdt(() ->
        {
            double yaw0 = canvas.getYaw();
            MouseEvent press = new MouseEvent(canvas, MouseEvent.MOUSE_PRESSED, 0, MouseEvent.BUTTON1_DOWN_MASK, 100, 100, 1, false, MouseEvent.BUTTON1);
            MouseEvent drag = new MouseEvent(canvas, MouseEvent.MOUSE_DRAGGED, 0, MouseEvent.BUTTON1_DOWN_MASK, 160, 100, 1, false, MouseEvent.BUTTON1);
            for (var l : canvas.getMouseListeners()) l.mousePressed(press);
            for (var l : canvas.getMouseMotionListeners()) l.mouseDragged(drag);
            check(Math.abs(canvas.getYaw() - yaw0 - 0.6) < 1e-6, "left-drag orbits");
            java.awt.event.MouseWheelEvent wheel = new java.awt.event.MouseWheelEvent(canvas, MouseEvent.MOUSE_WHEEL, 0, 0, 100, 100, 0, false,
                java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, 1);
            double before = canvas.getDistance();
            for (var l : canvas.getMouseWheelListeners()) l.mouseWheelMoved(wheel);
            check(canvas.getDistance() > before, "scroll wheel zooms");
            canvas.resetView();
        });

        // Screenshot mid-pose with labels off for a clean look (labels checked separately).
        JCheckBox lab = find(d, "animPreviewLabels", JCheckBox.class);
        onEdt(() -> { lab.doClick(); });
        BufferedImage labelled = canvas.renderImage(900, 600);
        check(canvas.isShowLabels(), "Show bone labels toggles labels on");
        onEdt(() -> lab.doClick());
        BufferedImage plain = canvas.renderImage(900, 600);
        check(diff(labelled, plain) > 200, "labels draw text on the viewport");
        onEdt(() -> { d.setFrame(sc == zAnim ? FRAMES / 4 : frames / 3); canvas.resetView(); });
        BufferedImage mid = canvas.renderImage(900, 600);
        check(coloured(mid, SkeletonCanvas.LEFT) > 30 && coloured(mid, SkeletonCanvas.RIGHT) > 30 && coloured(mid, SkeletonCanvas.ROOT) > 5,
            "viewport shows left, right and pelvis colours");
        shotFile.getParentFile().mkdirs();
        onEdt(() ->
        {
            BufferedImage img = new BufferedImage(d.getContentPane().getWidth(), d.getContentPane().getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            d.getContentPane().paint(g);
            g.dispose();
            ImageIO.write(img, "png", shotFile);
        });
        check(shotFile.isFile() && shotFile.length() > 10000, "screenshot " + shotFile + " (" + showcaseLabel + ")");

        // Open .anim (loadFile) on an empty viewer.
        File animFile = work.resolve("wave.anim").toFile();
        Files.write(animFile.toPath(), AnimationImportCallbacks.build(zAnim, AnimationImportCallbacks.DEFAULT_REVISION, CompressionFlags.USE_ALL_COMPRESSION));
        onEdt(() -> { dd[0] = AnimationPreviewDialog.open(null, null, null); });
        AnimationPreviewDialog empty = dd[0];
        check(empty.getPose() == null && find(empty, "animPreviewOpen", JButton.class) != null, "empty viewer offers Open .anim...");
        onEdt(() -> empty.loadFile(animFile));
        check(empty.getPose() != null && empty.getPose().getBoneCount() == 24 && empty.getPose().getFrameCount() == FRAMES,
            "Open .anim loads a saved .anim (round trip)");
        checkUpright("wave.anim round trip", empty.getPose());
        onEdt(() -> { empty.dispose(); d.dispose(); });

        // ---------------------------------------------------------------- import dialog Preview...
        OUT.println("Import dialog Preview...");
        TargetSkeleton target = TargetSkeleton.fromAnimation(zAnim, "synthetic.anim");
        AnimationImportDialog[] idl = { null };
        onEdt(() -> { idl[0] = new AnimationImportDialog(null, "Import", target, null); idl[0].setModalityType(Dialog.ModalityType.MODELESS); idl[0].setVisible(true); });
        AnimationImportDialog id = idl[0];
        JButton ip = find(id, "animPreview", JButton.class);
        check(ip != null && "Preview...".equals(ip.getText()) && ip.getToolTipText() != null && ip.getToolTipText().contains("nothing is saved"),
            "Import dialog has Preview... with a tooltip");
        onEdt(() -> id.setSource(mixamoRig(), "synthetic-mixamo"));
        int before = AnimationPreviewDialog.OPEN.size();
        onEdt(() -> ip.doClick());
        check(AnimationPreviewDialog.OPEN.size() == before + 1, "Preview... opens the skeleton preview");
        if (AnimationPreviewDialog.OPEN.size() == before + 1)
        {
            AnimationPreviewDialog pv = AnimationPreviewDialog.OPEN.get(AnimationPreviewDialog.OPEN.size() - 1);
            check(pv.getPose().getBoneCount() == target.size() && pv.getPose().getFrameCount() > 1 && id.getResult() == null,
                "...of the in-memory retarget (" + pv.getPose().getFrameCount() + " frames), nothing imported");
            checkUpright("retargeted synthetic Mixamo", pv.getPose());
            onEdt(pv::dispose);
        }
        onEdt(id::dispose);

        // ---------------------------------------------------------------- Custom Animation Tweaker Preview...
        OUT.println("Custom Animation Tweaker Preview...");
        CustomAnimationTweakerPanel[] cp = { null };
        JFrame[] holder = { null };
        onEdt(() -> { cp[0] = new CustomAnimationTweakerPanel(); holder[0] = new JFrame(); holder[0].setContentPane(cp[0]); holder[0].pack(); holder[0].setVisible(true); });
        CustomAnimationTweakerPanel panel = cp[0];
        JButton pb = find(panel, "catPreview", JButton.class);
        check(pb != null && "Preview...".equals(pb.getText()) && pb.getToolTipText() != null && !pb.getToolTipText().isBlank(),
            "Custom Animation Tweaker form has Preview... with a tooltip");
        onEdt(() ->
        {
            JComboBox<?> src = find(panel, "catSource", JComboBox.class);
            src.setSelectedItem(CustomAnimationTweaker.SourceKind.ANIM);
            find(panel, "catAnimation", JTextField.class).setText(animFile.getAbsolutePath());
        });
        RAnimation[] pa = { null };
        onEdt(() -> pa[0] = panel.previewAnimation());
        check(pa[0] != null && pa[0].bones.length == 24 && pa[0].numFrames == FRAMES, "Preview... of an .anim reads it as it is");
        before = AnimationPreviewDialog.OPEN.size();
        onEdt(() -> pb.doClick());
        check(AnimationPreviewDialog.OPEN.size() == before + 1, "Preview... opens the skeleton preview");
        if (AnimationPreviewDialog.OPEN.size() == before + 1) onEdt(() -> AnimationPreviewDialog.OPEN.get(AnimationPreviewDialog.OPEN.size() - 1).dispose());
        if (PRIVATE_FBX.isFile() && PRIVATE_TWEAKER.isFile())
        {
            onEdt(() ->
            {
                find(panel, "catSource", JComboBox.class).setSelectedItem(CustomAnimationTweaker.SourceKind.IMPORT);
                find(panel, "catAnimation", JTextField.class).setText(PRIVATE_FBX.getAbsolutePath());
                find(panel, "catBase", JComboBox.class).setSelectedItem(CustomAnimationTweaker.BaseKind.MOD);
                find(panel, "catBaseFile", JTextField.class).setText(PRIVATE_TWEAKER.getAbsolutePath());
                pa[0] = panel.previewAnimation();
            });
            check(pa[0] != null && pa[0].bones.length == 43 && pa[0].numFrames > 300, "Preview... retargets the Mixamo .fbx onto the base's skeleton in memory");
        }
        onEdt(() -> holder[0].dispose());

        // ---------------------------------------------------------------- Toolkit entry points
        OUT.println("Toolkit");
        Mod mod = new Mod();
        mod.add("gamedata/test/wave.anim", Files.readAllBytes(animFile.toPath()), new GUID(990301));
        File modFile = work.resolve("preview.mod").toFile();
        mod.save(modFile);
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        Mod[] db = { null };
        onEdt(() -> { db[0] = new Mod(modFile); tk.addTab(db[0]); tk.updateWorkspace(); });
        JPopupMenu menu = rightClick(tk, db[0].getTree(), node(db[0], "gamedata/test/wave.anim"));
        JMenuItem item = menuItem(menu, "Preview Animation...");
        check(item != null, "an .anim's right-click menu has Preview Animation...: " + names(menu));
        check(item != null && item.getToolTipText() != null && item.getToolTipText().contains("3D skeleton"), "...with a tooltip");
        before = AnimationPreviewDialog.OPEN.size();
        final int b0 = before;
        if (item != null)
        {
            click(menu, "Preview Animation...");
            waitFor(() -> AnimationPreviewDialog.OPEN.size() == b0 + 1, "Preview Animation... to open");
            AnimationPreviewDialog pv = AnimationPreviewDialog.OPEN.get(AnimationPreviewDialog.OPEN.size() - 1);
            check(pv.getPose().getBoneCount() == 24 && pv.getTitle().contains("wave.anim"), "...shows the entry: " + pv.getTitle());
            onEdt(pv::dispose);
        }
        else onEdt(() -> menu.setVisible(false));
        JMenuItem[] tools = { null };
        onEdt(() -> tools[0] = findMenuItem(tk.getJMenuBar(), "Animation Viewer..."));
        check(tools[0] != null && tools[0].getToolTipText() != null && !tools[0].getToolTipText().isBlank(), "Tools > Animation Viewer... exists, with a tooltip");
        before = AnimationPreviewDialog.OPEN.size();
        final int b1 = before;
        if (tools[0] != null)
        {
            EventQueue.invokeLater(tools[0]::doClick);
            waitFor(() -> AnimationPreviewDialog.OPEN.size() == b1 + 1, "Tools > Animation Viewer... to open");
            AnimationPreviewDialog ev = AnimationPreviewDialog.OPEN.get(AnimationPreviewDialog.OPEN.size() - 1);
            check(ev.isShowing() && ev.getPose() == null, "...an empty viewer");
            onEdt(ev::dispose);
        }

        OUT.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    /** A tiny Mixamo-named rig (Y-up, cm) with a 1 s arm wave, built in memory. */
    static SourceRig mixamoRig()
    {
        String[][] j = { { "Hips", null, "0", "100", "0" }, { "Spine", "Hips", "0", "10", "0" }, { "Spine1", "Spine", "0", "10", "0" },
            { "Spine2", "Spine1", "0", "10", "0" }, { "Neck", "Spine2", "0", "15", "0" }, { "Head", "Neck", "0", "10", "0" },
            { "LeftShoulder", "Spine2", "5", "12", "0" }, { "LeftArm", "LeftShoulder", "10", "0", "0" }, { "LeftForeArm", "LeftArm", "25", "0", "0" },
            { "LeftHand", "LeftForeArm", "25", "0", "0" }, { "RightShoulder", "Spine2", "-5", "12", "0" }, { "RightArm", "RightShoulder", "-10", "0", "0" },
            { "RightForeArm", "RightArm", "-25", "0", "0" }, { "RightHand", "RightForeArm", "-25", "0", "0" },
            { "LeftUpLeg", "Hips", "9", "-5", "0" }, { "LeftLeg", "LeftUpLeg", "0", "-45", "0" }, { "LeftFoot", "LeftLeg", "0", "-45", "0" },
            { "LeftToeBase", "LeftFoot", "0", "-5", "10" }, { "RightUpLeg", "Hips", "-9", "-5", "0" }, { "RightLeg", "RightUpLeg", "0", "-45", "0" },
            { "RightFoot", "RightLeg", "0", "-45", "0" }, { "RightToeBase", "RightFoot", "0", "-5", "10" } };
        SourceRig rig = new SourceRig("synthetic");
        for (String[] b : j)
        {
            SourceRig.Bone bone = new SourceRig.Bone("mixamorig:" + b[0]);
            if (b[1] != null) bone.parent = rig.indexOf("mixamorig:" + b[1]);
            rig.bones.add(bone);
        }
        rig.clips.add(new SourceRig.Clip("Wave", 0, 1.0, 30));
        int leftArm = rig.indexOf("mixamorig:LeftArm");
        rig.sampler = (bone, clip, time) ->
        {
            String[] b = j[bone];
            Quaterniond r = new Quaterniond();
            if (clip != null && bone == leftArm) r.rotateZ(0.8 + 0.4 * Math.sin(2 * Math.PI * time));
            return new SourceRig.Trs(new Vector3d(Double.parseDouble(b[2]), Double.parseDouble(b[3]), Double.parseDouble(b[4])), r, new Vector3d(1, 1, 1));
        };
        return rig;
    }

    static BufferedImage render(SkeletonPose p, int frame)
    {
        SkeletonCanvas c = new SkeletonCanvas();
        c.setPose(p);
        c.setFrame(frame);
        return c.renderImage(800, 600);
    }

    static int coloured(BufferedImage img, Color want)
    {
        int n = 0;
        for (int yy = 0; yy < img.getHeight(); yy += 1)
            for (int xx = 0; xx < img.getWidth(); xx += 1)
            {
                Color c = new Color(img.getRGB(xx, yy));
                double s = Math.abs(c.getRed() - want.getRed()) + Math.abs(c.getGreen() - want.getGreen()) + Math.abs(c.getBlue() - want.getBlue());
                // Shaded copies of the colour (darker with distance) count too.
                double k = (c.getRed() + c.getGreen() + c.getBlue()) / (double) Math.max(1, want.getRed() + want.getGreen() + want.getBlue());
                double s2 = Math.abs(c.getRed() - want.getRed() * k) + Math.abs(c.getGreen() - want.getGreen() * k) + Math.abs(c.getBlue() - want.getBlue() * k);
                if (s < 40 || (k > 0.5 && s2 < 30)) n++;
            }
        return n;
    }

    static int diff(BufferedImage a, BufferedImage b)
    {
        int n = 0;
        for (int yy = 0; yy < a.getHeight(); yy++) for (int xx = 0; xx < a.getWidth(); xx++) if (a.getRGB(xx, yy) != b.getRGB(xx, yy)) n++;
        return n;
    }

    @SuppressWarnings("unchecked")
    static <T extends Component> T find(Container root, String name, Class<T> type)
    {
        for (Component c : root.getComponents())
        {
            if (name.equals(c.getName()) && type.isInstance(c)) return (T) c;
            if (c instanceof Container k) { T f = find(k, name, type); if (f != null) return f; }
        }
        return null;
    }

    static JMenuItem findMenuItem(MenuElement root, String text)
    {
        for (MenuElement element : root.getSubElements())
        {
            if (element instanceof JMenuItem m && text.equals(m.getText())) return m;
            JMenuItem found = findMenuItem(element, text);
            if (found != null) return found;
        }
        return null;
    }

    static FileNode node(cwlib.types.databases.FileDB db, String path)
    {
        FileNode node = (FileNode) db.getTree().getModel().getRoot();
        for (String part : path.split("/"))
        {
            FileNode next = null;
            for (int i = 0; i < node.getChildCount(); i++)
                if (((FileNode) node.getChildAt(i)).getName().equals(part)) next = (FileNode) node.getChildAt(i);
            if (next == null) throw new IllegalStateException("No " + part + " in " + path);
            node = next;
        }
        return node;
    }

    static List<String> names(JPopupMenu menu)
    {
        List<String> items = new ArrayList<>();
        collectNames(menu.getComponents(), items);
        return items;
    }

    static JMenuItem menuItem(JPopupMenu menu, String text)
    {
        return findItem(menu.getComponents(), text);
    }

    static JPopupMenu rightClick(Toolkit tk, JTree tree, FileNode node) throws Exception
    {
        Rectangle[] bounds = { null };
        onEdt(() ->
        {
            TreePath path = new TreePath(node.getPath());
            tree.expandPath(path.getParentPath());
            tree.scrollPathToVisible(path);
            bounds[0] = tree.getPathBounds(path);
        });
        Thread.sleep(300);
        onEdt(() ->
        {
            MouseEvent e = new MouseEvent(tree, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), MouseEvent.BUTTON3_DOWN_MASK,
                bounds[0].x + 10, bounds[0].y + bounds[0].height / 2, 1, true, MouseEvent.BUTTON3);
            for (var l : tree.getMouseListeners()) l.mousePressed(e);
        });
        Thread.sleep(500);
        JPopupMenu[] menu = { null };
        onEdt(() ->
        {
            for (var element : MenuSelectionManager.defaultManager().getSelectedPath())
                if (element instanceof JPopupMenu p) menu[0] = p;
            if (menu[0] == null)
                for (Window w : Window.getWindows())
                    if (w.isShowing() && w instanceof RootPaneContainer r)
                        for (JPopupMenu p : find(r.getRootPane().getLayeredPane(), JPopupMenu.class)) if (p.isShowing()) menu[0] = p;
            if (menu[0] == null)
                for (Window w : Window.getWindows())
                    if (w.isShowing() && w instanceof RootPaneContainer r && w != tk)
                        for (JPopupMenu p : find(r.getRootPane(), JPopupMenu.class)) if (p.isShowing()) menu[0] = p;
        });
        if (menu[0] == null) throw new IllegalStateException("No popup menu showed");
        return menu[0];
    }

    static void click(JPopupMenu menu, String text) throws Exception
    {
        JMenuItem[] item = { null };
        onEdt(() -> item[0] = menuItem(menu, text));
        onEdt(() -> menu.setVisible(false));
        EventQueue.invokeLater(item[0]::doClick);
    }

    static void shot(Window window, File file) throws Exception
    {
        Thread.sleep(700);
        Rectangle[] r = { null };
        onEdt(() -> { window.toFront(); r[0] = window.getBounds(); });
        Thread.sleep(300);
        ImageIO.write(new Robot().createScreenCapture(r[0]), "png", file);
        OUT.println("  screenshot " + file);
    }

    static void waitFor(java.util.function.BooleanSupplier condition, String what) throws Exception
    {
        long end = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < end)
        {
            if (condition.getAsBoolean()) return;
            Thread.sleep(100);
        }
        throw new IllegalStateException("Timed out waiting for " + what);
    }

    interface Action { void run() throws Exception; }

    static void onEdt(Action action) throws Exception
    {
        Exception[] error = { null };
        EventQueue.invokeAndWait(() -> { try { action.run(); } catch (Exception ex) { error[0] = ex; } });
        if (error[0] != null) throw error[0];
    }

    static <T extends Component> List<T> find(Container root, Class<T> type)
    {
        ArrayList<T> found = new ArrayList<>();
        for (Component c : root.getComponents())
        {
            if (type.isInstance(c)) found.add(type.cast(c));
            if (c instanceof Container container) found.addAll(find(container, type));
        }
        return found;
    }

    static void collectNames(Component[] cs, List<String> items)
    {
        for (Component c : cs)
            if (c instanceof JMenuItem m) { items.add(m.getText()); if (m instanceof JMenu sub) collectNames(sub.getMenuComponents(), items); }
    }

    static JMenuItem findItem(Component[] cs, String text)
    {
        for (Component c : cs)
            if (c instanceof JMenuItem m)
            {
                if (text.equals(m.getText())) return m;
                if (m instanceof JMenu sub) { JMenuItem f = findItem(sub.getMenuComponents(), text); if (f != null) return f; }
            }
        return null;
    }
}
