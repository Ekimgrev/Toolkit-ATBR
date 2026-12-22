import configurations.Config;
import cwlib.types.data.GUID;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import cwlib.util.Images;
import gr.zdimensions.jsquish.Squish.CompressionType;
import toolkit.windows.Toolkit;
import toolkit.windows.utilities.SdfPreviewer;
import toolkit.windows.utilities.SdfRenderer;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/**
 * GUI test of the SDF Texture Previewer and the reorganized right-click menus, under xvfb, with synthetic data:
 *   xvfb-run -a java -cp toolkit.jar tests/GuiSdfPreviewer.java [screenshot-dir]
 */
public class GuiSdfPreviewer
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;
    static File shots;

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static void onEdt(Runnable r) throws Exception { EventQueue.invokeAndWait(r); }

    /** Synthetic SDF: red = distance from centre (bright inside), green = angle-like draw order, blue unused. */
    static BufferedImage sdf(int n)
    {
        BufferedImage img = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < n; y++)
            for (int x = 0; x < n; x++)
            {
                double dx = x - n / 2.0, dy = y - n / 2.0;
                double d = Math.sqrt(dx * dx + dy * dy) / (n / 2.0);
                int r = (int) Math.round(Math.max(0, Math.min(1, 0.5 + (0.6 - d) * 2)) * 255);
                double ang = (Math.atan2(dy, dx) + Math.PI) / (2 * Math.PI);
                int g = (int) Math.round(ang * 255);
                img.setRGB(x, y, 0xFF000000 | (r << 16) | (g << 8) | 0x40);
            }
        return img;
    }

    static Component find(Container root, String name)
    {
        for (Component c : root.getComponents())
        {
            if (name.equals(c.getName())) return c;
            if (c instanceof JMenu m) { Component f = find(m.getPopupMenu(), name); if (f != null) return f; }
            if (c instanceof Container cc) { Component f = find(cc, name); if (f != null) return f; }
        }
        return null;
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

    static List<String> topLevel(JPopupMenu menu)
    {
        List<String> out = new ArrayList<>();
        for (Component c : menu.getComponents())
        {
            if (!c.isVisible()) continue;
            if (c instanceof JSeparator) out.add("-");
            else if (c instanceof JMenuItem m) out.add(m.getText());
        }
        return out;
    }

    static boolean tidy(Component[] cs)
    {
        boolean lastSep = true, any = false;
        for (Component c : cs)
        {
            if (!c.isVisible()) continue;
            if (c instanceof JSeparator) { if (lastSep) return false; lastSep = true; continue; }
            if (c instanceof JMenu m)
            {
                boolean child = false;
                for (Component k : m.getMenuComponents()) if (k.isVisible() && !(k instanceof JSeparator)) child = true;
                if (!child || !tidy(m.getMenuComponents())) return false;
            }
            lastSep = false; any = true;
        }
        return !(lastSep && any);
    }

    static FileNode node(Mod db, String path)
    {
        for (FileNode n : all(db.getRoot(), new ArrayList<>()))
            if (n.getEntry() != null && path.equals(n.getEntry().getPath())) return n;
        return null;
    }

    static List<FileNode> all(FileNode n, List<FileNode> out)
    {
        out.add(n);
        for (int i = 0; i < n.getChildCount(); i++) all((FileNode) n.getChildAt(i), out);
        return out;
    }

    static JPopupMenu rightClick(JTree tree, FileNode node) throws Exception
    {
        Rectangle[] b = { null };
        onEdt(() ->
        {
            TreePath p = new TreePath(node.getPath());
            tree.expandPath(p.getParentPath());
            tree.scrollPathToVisible(p);
            b[0] = tree.getPathBounds(p);
        });
        Thread.sleep(300);
        onEdt(() ->
        {
            MouseEvent e = new MouseEvent(tree, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), MouseEvent.BUTTON3_DOWN_MASK,
                b[0].x + 10, b[0].y + b[0].height / 2, 1, true, MouseEvent.BUTTON3);
            for (var l : tree.getMouseListeners()) l.mousePressed(e);
        });
        Thread.sleep(500);
        JPopupMenu[] menu = { null };
        onEdt(() ->
        {
            try
            {
                var f = Toolkit.class.getDeclaredField("entryContext");
                f.setAccessible(true);
                menu[0] = (JPopupMenu) f.get(Toolkit.INSTANCE);
            }
            catch (Exception ex) { throw new RuntimeException(ex); }
        });
        return menu[0];
    }

    static boolean popupWith(Container root)
    {
        for (Component c : root.getComponents())
        {
            if (c instanceof JPopupMenu pm && pm.isVisible() && findItem(pm.getComponents(), "Preview as SDF...") != null) return true;
            if (c instanceof Container cc && popupWith(cc)) return true;
        }
        return false;
    }

    static void shot(Window w, String name) throws Exception
    {
        if (shots == null) return;
        BufferedImage img = new BufferedImage(w.getWidth(), w.getHeight(), BufferedImage.TYPE_INT_ARGB);
        onEdt(() -> w.paint(img.getGraphics()));
        ImageIO.write(img, "png", new File(shots, name));
    }

    static int centre(BufferedImage img) { return img.getRGB(img.getWidth() / 2, img.getHeight() / 2); }
    static int corner(BufferedImage img) { return img.getRGB(1, 1); }

    public static void main(String[] args) throws Exception
    {
        if (args.length > 0) { shots = new File(args[0]); shots.mkdirs(); }
        Path work = Files.createTempDirectory("sdf-gui");
        BufferedImage sdfImage = sdf(64);
        Mod mod = new Mod();
        mod.add("gamedata/test/sdf_icons.tex", Images.toTEX(sdfImage, CompressionType.DXT5, false, true), new GUID(992001));
        mod.add("gamedata/test/notes.bin", "not a texture".getBytes(), new GUID(992002));
        File modFile = work.resolve("sdf.mod").toFile();
        mod.save(modFile);
        File png = work.resolve("sdf.png").toFile();
        ImageIO.write(sdfImage, "png", png);

        Config.path = work.resolve("config.json");
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        cwlib.singleton.ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        Mod[] db = { null };
        onEdt(() -> { db[0] = new Mod(modFile); tk.addTab(db[0]); tk.updateWorkspace(); });
        Thread.sleep(800);

        // ---- experimental gating (Enable Experimental Features is off by default)
        boolean[] def = { true }, tv = { true };
        onEdt(() -> def[0] = Config.instance.enableExperimentalFeatures);
        check(!def[0], "Enable Experimental Features is off by default");
        onEdt(() -> tv[0] = toolsVisible(tk));
        check(!tv[0], "Tools > SDF Texture Previewer... is hidden while experimental features are off");
        JTree tree0 = db[0].getTree();
        JPopupMenu offMenu = rightClick(tree0, node(db[0], "gamedata/test/sdf_icons.tex"));
        boolean[] offItem = { true }, offTidy = { false };
        List<String> offTop = new ArrayList<>();
        onEdt(() -> { offItem[0] = findItem(offMenu.getComponents(), "Preview as SDF...") != null; offTidy[0] = tidy(offMenu.getComponents()); offTop.addAll(topLevel(offMenu)); offMenu.setVisible(false); });
        OUT.println("  texture menu (experimental off): " + offTop);
        check(!offItem[0], "Tree right-click Preview as SDF... is hidden while experimental features are off");
        check(offTidy[0] && !offTop.isEmpty() && !offTop.get(0).equals("-"), "No leading or extra separator when Preview as SDF... is hidden");
        JLabel[] texLabel0 = { null };
        onEdt(() ->
        {
            try
            {
                var f = Toolkit.class.getDeclaredField("texture");
                f.setAccessible(true);
                texLabel0[0] = (JLabel) f.get(tk);
            }
            catch (Exception ex) { throw new RuntimeException(ex); }
        });
        Thread.sleep(400);
        rightClickPreview(texLabel0[0]);
        boolean[] offPreview = { true };
        onEdt(() -> { for (Window w : Window.getWindows()) if (w.isShowing()) offPreview[0] &= !popupWith(w); hidePopups(); });
        check(offPreview[0], "Overview texture preview right-click offers nothing while experimental features are off");

        onEdt(() -> { Config.instance.enableExperimentalFeatures = true; tk.updateExperimentalVisibility(); });
        onEdt(() -> tv[0] = toolsVisible(tk));
        check(tv[0], "Tools > SDF Texture Previewer... shows when experimental features are on");

        // ---- Tools menu
        boolean[] tools = { false };
        onEdt(() ->
        {
            for (int i = 0; i < tk.getJMenuBar().getMenuCount(); i++)
            {
                JMenu m = tk.getJMenuBar().getMenu(i);
                if (m != null && "Tools".equals(m.getText()) && find(m.getPopupMenu(), "sdfPreviewer") != null) tools[0] = true;
            }
        });
        check(tools[0], "Tools > SDF Texture Previewer... exists");

        // ---- right-click the texture
        JTree tree = db[0].getTree();
        JPopupMenu menu = rightClick(tree, node(db[0], "gamedata/test/sdf_icons.tex"));
        List<String> top = new ArrayList<>();
        JMenuItem[] sdfItem = { null };
        boolean[] tidyOk = { false };
        onEdt(() -> { top.addAll(topLevel(menu)); sdfItem[0] = findItem(menu.getComponents(), "Preview as SDF..."); tidyOk[0] = tidy(menu.getComponents()); });
        OUT.println("  texture menu: " + top);
        check(sdfItem[0] != null && sdfItem[0].isVisible(), "A texture's right-click menu has Preview as SDF...");
        check(sdfItem[0] != null && sdfItem[0].getToolTipText() != null, "...with a tooltip");
        check(!top.isEmpty() && top.get(0).equals("Preview as SDF..."), "...at the top, with the other preview actions");
        check(top.contains("Copy / Info") && top.contains("Edit"), "The menu groups Copy / Info and Edit");
        check(!top.contains("Copy Hash (SHA1)") && !top.contains("Replace...") && !top.contains("Duplicate"),
            "Copy Hash, Replace... and Duplicate are no longer top-level");
        check(tidyOk[0], "No empty submenu or bad separator in the texture menu");
        shot(tk, "texture-menu.png");

        onEdt(() -> sdfItem[0].doClick());
        Thread.sleep(800);
        SdfPreviewer[] pv = { null };
        onEdt(() -> { if (!SdfPreviewer.OPEN.isEmpty()) pv[0] = SdfPreviewer.OPEN.get(SdfPreviewer.OPEN.size() - 1); });
        check(pv[0] != null && pv[0].isVisible(), "Preview as SDF... opens the SDF Texture Previewer");
        if (pv[0] == null) { OUT.println("FAILURES: " + (failures + 1)); System.exit(1); }
        SdfPreviewer p = pv[0];
        check(p.getTitle().contains("sdf_icons.tex"), "The title names the texture: " + p.getTitle());

        @SuppressWarnings("unchecked")
        JComboBox<String>[] shape = new JComboBox[1], anim = new JComboBox[1];
        JSlider[] prog = { null }, thr = { null };
        JButton[] play = { null };
        JCheckBox[] raw = { null }, invShape = { null };
        onEdt(() ->
        {
            shape[0] = (JComboBox<String>) find(p.getRootPane(), "sdfShapeChannel");
            anim[0] = (JComboBox<String>) find(p.getRootPane(), "sdfAnimationChannel");
            prog[0] = (JSlider) find(p.getRootPane(), "sdfProgress");
            thr[0] = (JSlider) find(p.getRootPane(), "sdfThreshold");
            play[0] = (JButton) find(p.getRootPane(), "sdfPlay");
            raw[0] = (JCheckBox) find(p.getRootPane(), "sdfShowRaw");
            invShape[0] = (JCheckBox) find(p.getRootPane(), "sdfInvertShape");
        });
        check(shape[0] != null && shape[0].getSelectedIndex() == 0, "Shape channel defaults to Red (R)");
        check(anim[0] != null && anim[0].getSelectedIndex() == 2, "Animation channel defaults to Green (G)");
        check(thr[0] != null && thr[0].getValue() == 50, "Threshold defaults to 0.50");

        // Rendered result: centre of the disc is filled white, corner is background.
        int[] c0 = { 0 }, k0 = { 0 };
        onEdt(() -> { c0[0] = centre(p.getRendered()); k0[0] = corner(p.getRendered()); });
        check(c0[0] == 0xFFFFFFFF, "Centre of the shape is filled white at progress 100%: " + Integer.toHexString(c0[0]));
        check(k0[0] == SdfRenderer.background(1, 1, SdfRenderer.BACKGROUND_DARK), "Outside is the dark background");

        onEdt(() -> prog[0].setValue(0));
        onEdt(() -> c0[0] = centre(p.getRendered()));
        check(c0[0] != 0xFFFFFFFF, "Progress 0% hides the reveal animation");
        onEdt(() -> anim[0].setSelectedIndex(0));
        onEdt(() -> c0[0] = centre(p.getRendered()));
        check(c0[0] == 0xFFFFFFFF, "Animation channel None shows the whole shape regardless of progress");
        onEdt(() -> { anim[0].setSelectedIndex(2); prog[0].setValue(1000); });

        onEdt(() -> invShape[0].doClick());
        onEdt(() -> { c0[0] = centre(p.getRendered()); k0[0] = corner(p.getRendered()); });
        check(c0[0] != 0xFFFFFFFF && k0[0] == 0xFFFFFFFF, "Invert shape swaps inside and outside");
        onEdt(() -> invShape[0].doClick());

        onEdt(() -> shape[0].setSelectedIndex(2));
        onEdt(() -> c0[0] = centre(p.getRendered()));
        check(c0[0] != 0xFFFFFFFF, "Shape channel Blue (B) (constant 0x40) gives no shape at threshold 0.50");
        onEdt(() -> shape[0].setSelectedIndex(0));

        // Playback
        onEdt(() -> play[0].doClick());
        Thread.sleep(600);
        boolean[] playing = { false };
        double[] pos = { 0 };
        onEdt(() -> { playing[0] = p.isPlaying(); pos[0] = p.getProgress(); });
        check(playing[0] && pos[0] > 0 && pos[0] < 1, "Play starts the reveal animation (progress " + Math.round(pos[0] * 100) + "%)");
        onEdt(() -> play[0].doClick());
        onEdt(() -> playing[0] = p.isPlaying());
        check(!playing[0], "Pause stops it");

        onEdt(() -> raw[0].doClick());
        check(p.isShowingRaw(), "Show raw beside can be turned on");
        Thread.sleep(300);
        shot(p, "sdf-previewer.png");
        onEdt(() -> raw[0].doClick());
        shot(p, "sdf-previewer-rendered.png");

        // ---- high-res rendering at the displayed size, resize, softness range
        JSlider[] soft = { null };
        Dimension[] outSize = { null };
        onEdt(() ->
        {
            soft[0] = (JSlider) find(p.getRootPane(), "sdfSoftness");
            outSize[0] = p.getOutputSize();
                    });
        check(soft[0] != null && soft[0].getMaximum() == 150, "Edge softness slider goes up to 1.50 (max " + (soft[0] == null ? null : soft[0].getMaximum() / 100.0) + ")");
        check(soft[0] != null && soft[0].getValue() == 4, "Edge softness still defaults to 0.04");
        BufferedImage[] rend = { null };
        onEdt(() -> rend[0] = p.getRendered());
        check(outSize[0].width > 64 && rend[0].getWidth() == outSize[0].width && rend[0].getHeight() == outSize[0].height,
            "The SDF is rendered at the displayed preview size (" + outSize[0].width + "x" + outSize[0].height + " for a 64x64 texture)");
        // Smooth edge: count partial pixels along the rendered outline.
        int[] partialHi = { 0 };
        onEdt(() ->
        {
            BufferedImage img = p.getRendered();
            for (int y = 0; y < img.getHeight(); y++)
                for (int x = 0; x < img.getWidth(); x++)
                {
                    int r = (img.getRGB(x, y) >> 16) & 0xFF;
                    if (r > 0x40 && r < 0xE0) partialHi[0]++;
                }
        });
        check(partialHi[0] > 0, "The enlarged SDF has anti-aliased edge pixels (" + partialHi[0] + ")");
        onEdt(() -> soft[0].setValue(150));
        onEdt(() -> rend[0] = p.getRendered());
        check(rend[0] != null, "Softness 1.50 renders");
        shot(p, "sdf-previewer-softness-150.png");
        onEdt(() -> soft[0].setValue(4));
        Dimension[] before = { outSize[0] };
        onEdt(() -> p.setSize(p.getWidth() + 300, p.getHeight() + 200));
        Thread.sleep(600);
        onEdt(() -> outSize[0] = p.getOutputSize());
        check(outSize[0].width > before[0].width, "Resizing the window bigger re-renders at the new displayed size (" + before[0].width + " -> " + outSize[0].width + ")");
        check(outSize[0].width <= SdfPreviewer.MAX_RENDER_SIDE && outSize[0].height <= SdfPreviewer.MAX_RENDER_SIDE, "Rendered size is capped at " + SdfPreviewer.MAX_RENDER_SIDE);
        shot(p, "sdf-previewer-highres.png");

        // Closing stops the timer
        onEdt(() -> play[0].doClick());
        onEdt(() -> p.dispose());
        Thread.sleep(300);
        onEdt(() -> playing[0] = p.isPlaying());
        check(!playing[0] && !SdfPreviewer.OPEN.contains(p), "Closing the window stops the animation timer");

        // ---- texture preview area right-click
        onEdt(() -> menu.setVisible(false));
        JPopupMenu again = rightClick(tree, node(db[0], "gamedata/test/sdf_icons.tex"));
        Thread.sleep(500);
        JLabel[] texLabel = { null };
        onEdt(() ->
        {
            again.setVisible(false);
            try
            {
                var f = Toolkit.class.getDeclaredField("texture");
                f.setAccessible(true);
                texLabel[0] = (JLabel) f.get(tk);
            }
            catch (Exception ex) { throw new RuntimeException(ex); }
        });
        boolean[] icon = { false };
        onEdt(() -> icon[0] = texLabel[0].getIcon() != null);
        check(icon[0], "The texture preview shows the selected texture");
        rightClickPreview(texLabel[0]);
        Thread.sleep(400);
        boolean[] previewMenu = { false };
        onEdt(() ->
        {
            for (Window w : Window.getWindows())
                if (w.isShowing()) previewMenu[0] |= popupWith(w);
        });
        check(previewMenu[0], "Right-clicking the texture preview offers Preview as SDF...");
        onEdt(() -> hidePopups());

        // tree menu still has the item after the preview popup borrowed it
        JPopupMenu third = rightClick(tree, node(db[0], "gamedata/test/sdf_icons.tex"));
        boolean[] still = { false };
        onEdt(() -> still[0] = findItem(third.getComponents(), "Preview as SDF...") != null);
        check(still[0], "The tree's texture menu still has Preview as SDF... afterwards");
        onEdt(() -> third.setVisible(false));

        // ---- non-texture
        JPopupMenu other = rightClick(tree, node(db[0], "gamedata/test/notes.bin"));
        boolean[] none = { false };
        onEdt(() -> none[0] = findItem(other.getComponents(), "Preview as SDF...") == null);
        check(none[0], "Not on a non-texture (notes.bin)");
        onEdt(() -> other.setVisible(false));

        // ---- loading a PNG from disk
        BufferedImage[] loaded = { null };
        try { loaded[0] = SdfPreviewer.readImage(png); } catch (Exception ex) { OUT.println("  " + ex); }
        check(loaded[0] != null && loaded[0].getWidth() == 64, "Load Image... can read a PNG");
        SdfPreviewer[] empty = { null };
        onEdt(() -> empty[0] = SdfPreviewer.open(tk, null, null));
        check(empty[0].isVisible() && empty[0].getRendered() == null, "Tools-style empty previewer opens without an image");
        onEdt(() -> empty[0].setImage(loaded[0], "sdf.png"));
        check(empty[0].getRendered() != null, "...and shows an image once loaded");
        onEdt(() -> empty[0].dispose());

        OUT.println(failures == 0 ? "GUI SDF PREVIEWER PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static boolean toolsVisible(Toolkit tk)
    {
        for (int i = 0; i < tk.getJMenuBar().getMenuCount(); i++)
        {
            JMenu m = tk.getJMenuBar().getMenu(i);
            if (m == null || !"Tools".equals(m.getText())) continue;
            for (Component c : m.getMenuComponents())
                if (c instanceof JMenuItem it && "sdfPreviewer".equals(it.getName())) return it.isVisible();
        }
        return false;
    }

    static void rightClickPreview(JLabel label) throws Exception
    {
        onEdt(() ->
        {
            MouseEvent e = new MouseEvent(label, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 5, 5, 1, true, MouseEvent.BUTTON3);
            for (var l : label.getMouseListeners()) { l.mousePressed(e); l.mouseReleased(e); }
        });
        Thread.sleep(400);
    }

    static void hidePopups()
    {
        for (Window w : Window.getWindows())
            if (w instanceof RootPaneContainer r)
                for (Component c : r.getLayeredPane().getComponents()) if (c instanceof JPopupMenu pm) pm.setVisible(false);
    }
}
