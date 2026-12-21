
import cwlib.types.save.LittleProfile;
import cwlib.types.save.LittleProfile.Colour;
import toolkit.windows.utilities.LittleProfileEditor;
import toolkit.windows.utilities.ArgbColorPicker;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;

/**
 * GUI check for little profile transparency: Pick... (ARGB colour picker) keeps the chosen alpha, typed
 * AARRGGBB keeps alpha, the swatch shows transparency, and repeated saves work.
 *
 *   java -cp toolkit.jar GuiLittleProfileAlpha.java [sample little profile] [outdir]
 *
 * Skipped when no sample is given (or LITTLE_PROFILE_SAMPLE is unset).
 */
public class GuiLittleProfileAlpha
{
    static int failures = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) failures++; }
    static String h(int v) { return String.format("%08X", v); }

    static java.util.List<Component> all(Container c)
    {
        java.util.List<Component> o = new ArrayList<>();
        for (Component k : c.getComponents()) { o.add(k); if (k instanceof Container cc) o.addAll(all(cc)); }
        return o;
    }

    static LittleProfileEditor editor;
    static java.util.List<JTextField> fields = new ArrayList<>();
    static java.util.List<JButton> picks = new ArrayList<>();
    static java.util.List<LittleProfileEditor.Swatch> swatches = new ArrayList<>();
    static JButton saveBtn;

    static void openEditor(File f) throws Exception
    {
        SwingUtilities.invokeAndWait(() -> {
            editor = new LittleProfileEditor(null, new LittleProfile(f));
            editor.setVisible(true);
            fields = new ArrayList<>(); picks = new ArrayList<>(); swatches = new ArrayList<>();
            for (Component k : all(editor))
            {
                if (k instanceof JTextField t && "JPanel".equals(t.getParent().getClass().getSimpleName())) fields.add(t);
                if (k instanceof LittleProfileEditor.Swatch s) swatches.add(s);
                if (k instanceof JButton b) { if (b.getText().startsWith("Pick")) picks.add(b); if (b.getText().startsWith("Save (")) saveBtn = b; }
            }
        });
    }

    static void closeAll() throws Exception { SwingUtilities.invokeAndWait(() -> { for (Window w : Window.getWindows()) w.dispose(); }); }
    static void save() throws Exception { SwingUtilities.invokeAndWait(() -> saveBtn.doClick()); }

    static int[] colours(File f)
    {
        LittleProfile p = new LittleProfile(f);
        Colour[] cs = p.storedColours();
        int[] r = new int[cs.length];
        for (int i = 0; i < cs.length; i++) r[i] = p.getColour(cs[i]);
        return r;
    }

    /** Clicks Pick... on a row; while the chooser is open, sets its colour (with alpha) and presses OK. */
    static int[] pick(int row, int argb) throws Exception
    {
        final int[] seen = { 0, 0 }; // chooser initial colour, chooser colour after setting
        final Throwable[] err = new Throwable[1];
        Thread t = new Thread(() -> {
            try
            {
                JDialog dlg = null;
                for (int i = 0; i < 100 && dlg == null; i++)
                {
                    Thread.sleep(100);
                    for (Window w : Window.getWindows())
                        if (w instanceof JDialog d && d.isShowing() && find(d, ArgbColorPicker.class) != null) dlg = d;
                }
                if (dlg == null) throw new RuntimeException("chooser dialog not found");
                JDialog d = dlg;
                SwingUtilities.invokeAndWait(() -> {
                    ArgbColorPicker ch = find(d, ArgbColorPicker.class);
                    seen[0] = ch.getArgb();
                    ch.setArgb(argb);
                    seen[1] = ch.getArgb();
                    findButton(d, "OK").doClick();
                });
            }
            catch (Throwable e) { err[0] = e; }
        });
        t.start();
        SwingUtilities.invokeAndWait(() -> picks.get(row).doClick());
        t.join();
        if (err[0] != null) throw new RuntimeException(err[0]);
        return seen;
    }

    @SuppressWarnings("unchecked")
    static <T> T find(Container c, Class<T> type) { for (Component k : all(c)) if (type.isInstance(k)) return (T) k; return null; }
    static JButton findButton(Container c, String text) { for (Component k : all(c)) if (k instanceof JButton b && text.equals(b.getText())) return b; return null; }

    /** Paints a swatch and returns the colour of a pixel inside it. */
    static int swatchPixel(LittleProfileEditor.Swatch s) throws Exception
    {
        final int[] px = new int[1];
        SwingUtilities.invokeAndWait(() -> {
            BufferedImage img = new BufferedImage(Math.max(1, s.getWidth()), Math.max(1, s.getHeight()), BufferedImage.TYPE_INT_ARGB);
            Graphics g = img.getGraphics();
            s.paint(g);
            g.dispose();
            px[0] = img.getRGB(s.getWidth() / 2, s.getHeight() / 2) & 0xffffff;
        });
        return px[0];
    }

    public static void main(String[] args) throws Exception
    {
        String samplePath = args.length > 0 ? args[0] : System.getenv("LITTLE_PROFILE_SAMPLE");
        if (samplePath == null || !new File(samplePath).isFile())
        {
            System.out.println("SKIPPED GuiLittleProfileAlpha: no sample little profile given");
            return;
        }
        try { toolkit.Launcher.installLookAndFeel(); } catch (Throwable ignored) {}
        File sample = new File(samplePath).getAbsoluteFile();
        File dir = new File(args.length > 1 ? args[1] : Files.createTempDirectory("gui-little-alpha").toString()).getAbsoluteFile();
        dir.mkdirs();
        byte[] orig = Files.readAllBytes(sample.toPath());
        int[] oc = colours(sample);

        // typed AARRGGBB
        for (int a : new int[] { 0x80, 0x00, 0x40 })
        {
            int v = (a << 24) | (oc[0] & 0xffffff);
            File f = new File(dir, "hex_" + h(v) + ".bin"); Files.write(f.toPath(), orig);
            openEditor(f);
            SwingUtilities.invokeAndWait(() -> fields.get(0).setText(h(v)));
            save(); closeAll();
            check(colours(f)[0] == v, "typed " + h(v) + " -> saved " + h(colours(f)[0]));
        }

        // Pick... with a semi-transparent colour
        {
            File f = new File(dir, "pick.bin"); Files.write(f.toPath(), orig);
            openEditor(f);
            int[] seen = pick(0, 0x80112233);
            String[] field = new String[1];
            SwingUtilities.invokeAndWait(() -> field[0] = fields.get(0).getText());
            save(); closeAll();
            check(colours(f)[0] == 0x80112233, "Pick... chose 80112233 (chooser showed " + h(seen[1]) + ", field " + field[0] + ") -> saved " + h(colours(f)[0]));
        }

        // Pick... with a fully transparent colour
        {
            File f = new File(dir, "pick0.bin"); Files.write(f.toPath(), orig);
            openEditor(f);
            pick(2, 0x00445566);
            save(); closeAll();
            check(colours(f)[2] == 0x00445566, "Pick... chose 00445566 -> saved tertiary " + h(colours(f)[2]));
        }

        // Pick... starts from the current colour including its alpha, and keeping it keeps alpha
        {
            File f = new File(dir, "pickkeep.bin"); Files.write(f.toPath(), orig);
            openEditor(f);
            SwingUtilities.invokeAndWait(() -> { fields.get(1).setText("80" + h(oc[1]).substring(2)); fields.get(1).postActionEvent(); });
            int[] seen = pick(1, 0x80ABCDEF); // choose same alpha
            save(); closeAll();
            check(seen[0] == (0x80000000 | (oc[1] & 0xffffff)), "Pick... opens with the current ARGB " + h(seen[0]));
            check(colours(f)[1] == 0x80ABCDEF, "Pick... chose 80ABCDEF on an 80-alpha colour -> saved secondary " + h(colours(f)[1]));
        }

        // Pick... can make a colour opaque again
        {
            File f = new File(dir, "pickopaque.bin"); Files.write(f.toPath(), orig);
            openEditor(f);
            SwingUtilities.invokeAndWait(() -> fields.get(3).setText("40" + h(oc[3]).substring(2)));
            pick(3, 0xFF123456);
            save(); closeAll();
            check(colours(f)[3] == 0xFF123456, "Pick... chose FF123456 on a 40-alpha colour -> saved emphasis " + h(colours(f)[3]));
        }

        // swatch shows transparency: fully transparent swatch shows the checkerboard, not the colour
        {
            File f = new File(dir, "swatch.bin"); Files.write(f.toPath(), orig);
            openEditor(f);
            SwingUtilities.invokeAndWait(() -> { fields.get(0).setText("00000000"); fields.get(0).postActionEvent(); });
            int transparent = swatchPixel(swatches.get(0));
            SwingUtilities.invokeAndWait(() -> { fields.get(0).setText("FF000000"); fields.get(0).postActionEvent(); });
            int opaque = swatchPixel(swatches.get(0));
            SwingUtilities.invokeAndWait(() -> { fields.get(0).setText("80000000"); fields.get(0).postActionEvent(); });
            int half = swatchPixel(swatches.get(0));
            closeAll();
            check(transparent != 0x000000 && opaque == 0x000000 && half != 0x000000 && half != transparent,
                String.format("swatch pixels: alpha 00 #%06X, alpha 80 #%06X, alpha FF #%06X", transparent, half, opaque));
        }

        // two saves in one editor session
        {
            File f = new File(dir, "twosaves.bin"); Files.write(f.toPath(), orig);
            openEditor(f);
            SwingUtilities.invokeAndWait(() -> fields.get(0).setText("80" + h(oc[0]).substring(2)));
            save();
            SwingUtilities.invokeAndWait(() -> fields.get(0).setText("40" + h(oc[0]).substring(2)));
            save();
            closeAll();
            check(colours(f)[0] == (0x40000000 | (oc[0] & 0xffffff)), "two saves in one editor session -> primary " + h(colours(f)[0]));
        }

        System.out.println(failures == 0 ? "GUI LITTLE PROFILE ALPHA TESTS OK" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
