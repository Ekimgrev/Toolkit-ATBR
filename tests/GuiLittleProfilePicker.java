import toolkit.windows.utilities.LittleProfileEditor;
import toolkit.windows.utilities.ArgbColorPicker;
import cwlib.types.save.LittleProfile;
import cwlib.types.save.LittleProfile.Colour;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.*;
import java.util.*;

/**
 * Real-widget tests for the little profile ARGB colour picker and the per-row Alpha spinner.
 * Uses Robot mouse/keyboard on the actual controls.
 *
 *   java -cp toolkit.jar tests/GuiLittleProfilePicker.java <sample little profile> [outdir]
 */
public class GuiLittleProfilePicker {
    static Robot robot;
    static int pass = 0, fail = 0;
    static File dir;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (ok) pass++; else fail++; }
    static java.util.List<Component> all(Container c) { java.util.List<Component> o = new ArrayList<>(); for (Component k : c.getComponents()) { o.add(k); if (k instanceof Container cc) o.addAll(all(cc)); } return o; }
    static String h(int v) { return String.format("%08X", v); }
    static int[] colours(File f) { LittleProfile p = new LittleProfile(f); Colour[] cs = p.storedColours(); int[] r = new int[cs.length]; for (int i = 0; i < cs.length; i++) r[i] = p.getColour(cs[i]); return r; }
    static String fmt(int[] c) { StringBuilder s = new StringBuilder(); for (int v : c) s.append(h(v)).append(' '); return s.toString().trim(); }

    static LittleProfileEditor editor;
    static java.util.List<JTextField> fields = new ArrayList<>();
    static java.util.List<JButton> picks = new ArrayList<>();
    static java.util.List<JSpinner> alphas = new ArrayList<>();
    static JButton saveBtn;

    static void openEditor(File f) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            editor = new LittleProfileEditor(null, new LittleProfile(f));
            editor.setLocation(40, 40);
            editor.setVisible(true);
            fields.clear(); picks.clear(); alphas.clear();
            for (Component k : all(editor)) {
                if (k instanceof JTextField t && "JPanel".equals(t.getParent().getClass().getSimpleName())) fields.add(t);
                if (k instanceof JSpinner s) alphas.add(s);
                if (k instanceof JButton b) { if (b.getText().startsWith("Pick")) picks.add(b); if (b.getText().startsWith("Save (")) saveBtn = b; }
            }
        });
        robot.delay(300);
    }
    static void closeAll() throws Exception { SwingUtilities.invokeAndWait(() -> { for (Window w : Window.getWindows()) w.dispose(); }); robot.delay(200); }
    static JDialog findPicker() {
        for (int i = 0; i < 100; i++) {
            robot.delay(100);
            for (Window w : Window.getWindows()) if (w instanceof JDialog d && d.isShowing() && d != editor && find(d, ArgbColorPicker.class) != null) return d;
        }
        throw new RuntimeException("picker dialog not found");
    }
    @SuppressWarnings("unchecked")
    static <T> T find(Container c, Class<T> type) { for (Component k : all(c)) if (type.isInstance(k)) return (T) k; return null; }
    static Component named(Container c, String name) { for (Component k : all(c)) if (name.equals(k.getName())) return k; return null; }
    static JButton button(Container c, String text) { for (Component k : all(c)) if (k instanceof JButton b && text.equals(b.getText())) return b; return null; }
    /** Waits until a window has stopped moving (dialog centering) and is focused. */
    static void settle(Window w) throws Exception {
        Point last = null; int stable = 0;
        for (int i = 0; i < 60 && stable < 4; i++) {
            robot.delay(50);
            final Point[] p = new Point[1]; final boolean[] act = new boolean[1];
            SwingUtilities.invokeAndWait(() -> { p[0] = w.isShowing() ? w.getLocationOnScreen() : null; act[0] = w.isActive() || w.isFocused(); });
            if (p[0] != null && p[0].equals(last) && act[0]) stable++; else stable = 0;
            last = p[0];
        }
        robot.delay(100);
    }
    static void click(Component c) throws Exception { click(c, c.getWidth() / 2, c.getHeight() / 2); }
    static void click(Component c, int x, int y) throws Exception { settle(SwingUtilities.getWindowAncestor(c)); Point p = c.getLocationOnScreen(); robot.mouseMove(p.x + x, p.y + y); robot.delay(80); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.delay(60); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); robot.delay(250); }
    static void drag(Component c, int x1, int y1, int x2, int y2) throws Exception { settle(SwingUtilities.getWindowAncestor(c));
        Point p = c.getLocationOnScreen();
        robot.mouseMove(p.x + x1, p.y + y1); robot.delay(80);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.delay(80);
        for (int i = 1; i <= 10; i++) { robot.mouseMove(p.x + x1 + (x2 - x1) * i / 10, p.y + y1 + (y2 - y1) * i / 10); robot.delay(30); }
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); robot.delay(250);
    }
    static void typeInto(JTextField f, String text) throws Exception {
        click(f);
        SwingUtilities.invokeAndWait(() -> { f.requestFocusInWindow(); f.selectAll(); });
        robot.delay(100);
        type(text);
    }
    static void type(String text) { for (char ch : text.toCharArray()) { int kc = KeyEvent.getExtendedKeyCodeForChar(ch); if (ch == '#') { robot.keyPress(KeyEvent.VK_SHIFT); } robot.keyPress(kc); robot.keyRelease(kc); if (ch == '#') robot.keyRelease(KeyEvent.VK_SHIFT); robot.delay(30); } robot.delay(200); }
    static void key(int kc) { robot.keyPress(kc); robot.keyRelease(kc); robot.delay(200); }
    static void shot(Window w, String name) throws Exception { SwingUtilities.invokeAndWait(() -> { try { BufferedImage img = new BufferedImage(w.getWidth(), w.getHeight(), BufferedImage.TYPE_INT_RGB); w.paint(img.getGraphics()); javax.imageio.ImageIO.write(img, "png", new File(dir, name + ".png")); } catch (Exception e) { e.printStackTrace(); } }); }
    static String fieldText(int row) throws Exception { final String[] s = new String[1]; SwingUtilities.invokeAndWait(() -> s[0] = fields.get(row).getText()); return s[0]; }
    static int pickerArgb(JDialog d) throws Exception { final int[] r = new int[1]; SwingUtilities.invokeAndWait(() -> r[0] = find(d, ArgbColorPicker.class).getArgb()); return r[0]; }
    static JTextField spinText(Component spinner) { return ((JSpinner.DefaultEditor) ((JSpinner) spinner).getEditor()).getTextField(); }

    interface Steps { void run(JDialog d) throws Exception; }
    /** Opens Pick... on a row, runs steps in the picker, ends with the named button (or null to leave it to the steps). */
    static String pickWith(int row, Steps steps, String endButton) throws Exception {
        final Throwable[] err = new Throwable[1];
        Thread t = new Thread(() -> {
            try {
                JDialog d = findPicker();
                settle(d);
                steps.run(d);
                if (endButton != null) { settle(d); SwingUtilities.invokeAndWait(button(d, endButton)::doClick); }
            } catch (Throwable e) { err[0] = e; }
        });
        t.start();
        SwingUtilities.invokeLater(() -> picks.get(row).doClick());
        t.join();
        robot.delay(300);
        for (Window w : Window.getWindows()) if (w instanceof JDialog d && d.isShowing() && d != editor && find(d, ArgbColorPicker.class) != null) throw new RuntimeException("picker dialog still open");
        if (err[0] != null) throw new RuntimeException(err[0]);
        return fieldText(row);
    }
    static File fresh(String name, byte[] orig) throws Exception { File f = new File(dir, name + ".bin"); Files.write(f.toPath(), orig); return f; }
    static void saveClick() throws Exception { settle(editor); SwingUtilities.invokeAndWait(saveBtn::doClick); robot.delay(600); }
    static int alphaBarY(JComponent bar, double alphaFraction) { Insets in = bar.getInsets(); int h = bar.getHeight() - in.top - in.bottom - 1; return in.top + (int) Math.round((1 - alphaFraction) * h); }

    public static void main(String[] a) throws Exception {
        if (a.length < 1) { System.out.println("SKIP no sample little profile given"); return; }
        toolkit.Launcher.installLookAndFeel();
        robot = new Robot();
        robot.setAutoDelay(20);
        byte[] orig = Files.readAllBytes(Path.of(a[0]));
        dir = new File(a.length > 1 ? a[1] : Files.createTempDirectory("gui-little-picker").toString()).getAbsoluteFile();
        dir.mkdirs();
        int[] oc = colours(new File(a[0]));
        System.out.println("original " + fmt(oc));

        // 1: click alpha bar at ~50%, OK, Save
        {
            File f = fresh("a1", orig); openEditor(f);
            String fld = pickWith(0, d -> { JComponent bar = (JComponent) named(d, "alphaBar"); click(bar, bar.getWidth() / 2, alphaBarY(bar, 0.5)); System.out.println("   picker=" + h(pickerArgb(d))); shot(d, "picker"); }, "OK");
            shot(editor, "editor");
            saveClick(); closeAll();
            int got = colours(f)[0];
            check(Math.abs((got >>> 24) - 128) <= 4 && (got & 0xffffff) == (oc[0] & 0xffffff), "Picker: click alpha bar ~50%, OK -> field " + fld + ", saved " + h(got));
            check(new LittleProfile(f).getColour(Colour.PRIMARY) == got, "Picker: reloaded file keeps " + h(got));
        }
        // 2: drag alpha bar to the bottom (0)
        {
            File f = fresh("a2", orig); openEditor(f);
            String fld = pickWith(2, d -> { JComponent bar = (JComponent) named(d, "alphaBar"); drag(bar, bar.getWidth() / 2, alphaBarY(bar, 1.0) + 2, bar.getWidth() / 2, bar.getHeight() - 1); }, "OK");
            saveClick(); closeAll();
            int got = colours(f)[2];
            check((got >>> 24) == 0 && (got & 0xffffff) == (oc[2] & 0xffffff), "Picker: drag alpha bar to bottom, OK -> field " + fld + ", saved " + h(got));
        }
        // 3: type 64 in A spinner, OK
        {
            File f = fresh("a3", orig); openEditor(f);
            String fld = pickWith(0, d -> { typeInto(spinText(named(d, "spinA")), "64"); key(KeyEvent.VK_ENTER); }, "OK");
            saveClick(); closeAll();
            check(colours(f)[0] == (0x40000000 | (oc[0] & 0xffffff)), "Picker: A spinner 64 + Enter, OK -> field " + fld + ", saved " + h(colours(f)[0]));
        }
        // 4: type 96 in A spinner, click OK directly (no Enter)
        {
            File f = fresh("a4", orig); openEditor(f);
            String fld = pickWith(0, d -> { typeInto(spinText(named(d, "spinA")), "96"); }, "OK");
            saveClick(); closeAll();
            check(colours(f)[0] == (0x60000000 | (oc[0] & 0xffffff)), "Picker: A spinner 96, click OK directly -> field " + fld + ", saved " + h(colours(f)[0]));
        }
        // 5: hex 80123456
        {
            File f = fresh("a5", orig); openEditor(f);
            String fld = pickWith(0, d -> { typeInto((JTextField) named(d, "hex"), "80123456"); key(KeyEvent.VK_ENTER); }, "OK");
            saveClick(); closeAll();
            check(colours(f)[0] == 0x80123456, "Picker: hex 80123456, OK -> field " + fld + ", saved " + h(colours(f)[0]));
        }
        // 6: hex typed, click OK directly
        {
            File f = fresh("a6", orig); openEditor(f);
            String fld = pickWith(1, d -> { typeInto((JTextField) named(d, "hex"), "20ABCDEF"); }, "OK");
            saveClick(); closeAll();
            check(colours(f)[1] == 0x20ABCDEF, "Picker: hex 20ABCDEF, click OK directly -> field " + fld + ", saved " + h(colours(f)[1]));
        }
        // 7: alpha bar then change R spinner keeps alpha
        {
            File f = fresh("a7", orig); openEditor(f);
            String fld = pickWith(0, d -> { JComponent bar = (JComponent) named(d, "alphaBar"); click(bar, bar.getWidth() / 2, alphaBarY(bar, 0.5)); typeInto(spinText(named(d, "spinR")), "20"); key(KeyEvent.VK_ENTER); }, "OK");
            saveClick(); closeAll();
            int got = colours(f)[0];
            check(Math.abs((got >>> 24) - 128) <= 4 && ((got >> 16) & 0xff) == 20, "Picker: alpha ~50% then R=20 -> field " + fld + ", saved " + h(got));
        }
        // 8: alpha bar then click SV box keeps alpha and changes colour
        {
            File f = fresh("a8", orig); openEditor(f);
            String fld = pickWith(0, d -> { JComponent bar = (JComponent) named(d, "alphaBar"); click(bar, bar.getWidth() / 2, alphaBarY(bar, 0.5)); Component sv = named(d, "svBox"); click(sv, sv.getWidth() / 3, sv.getHeight() / 3); }, "OK");
            saveClick(); closeAll();
            int got = colours(f)[0];
            check(Math.abs((got >>> 24) - 128) <= 4 && (got & 0xffffff) != (oc[0] & 0xffffff), "Picker: alpha ~50% then SV click -> field " + fld + ", saved " + h(got));
        }
        // 9: alpha bar then hue bar keeps alpha
        {
            File f = fresh("a9", orig); openEditor(f);
            String fld = pickWith(0, d -> { JComponent bar = (JComponent) named(d, "alphaBar"); click(bar, bar.getWidth() / 2, alphaBarY(bar, 0.25)); Component hb = named(d, "hueBar"); click(hb, hb.getWidth() / 2, hb.getHeight() * 2 / 3); }, "OK");
            saveClick(); closeAll();
            int got = colours(f)[0];
            check(Math.abs((got >>> 24) - 64) <= 4 && (got & 0xffffff) != (oc[0] & 0xffffff), "Picker: alpha ~25% then hue click -> field " + fld + ", saved " + h(got));
        }
        // 10: SV box changes colour, keeps opaque alpha
        {
            File f = fresh("a10", orig); openEditor(f);
            String fld = pickWith(0, d -> { Component sv = named(d, "svBox"); click(sv, sv.getWidth() * 3 / 4, sv.getHeight() / 4); }, "OK");
            saveClick(); closeAll();
            int got = colours(f)[0];
            check((got >>> 24) == 0xff && (got & 0xffffff) != (oc[0] & 0xffffff), "Picker: SV click keeps opaque -> field " + fld + ", saved " + h(got));
        }
        // 11: Cancel discards alpha change
        {
            File f = fresh("a11", orig); openEditor(f);
            String fld = pickWith(0, d -> { JComponent bar = (JComponent) named(d, "alphaBar"); click(bar, bar.getWidth() / 2, alphaBarY(bar, 0.5)); }, "Cancel");
            saveClick(); closeAll();
            check(colours(f)[0] == oc[0] && fld.equalsIgnoreCase(h(oc[0])), "Picker: alpha change then Cancel -> field " + fld + ", saved " + h(colours(f)[0]));
        }
        // 12: Escape cancels
        {
            File f = fresh("a12", orig); openEditor(f);
            String fld = pickWith(0, d -> { typeInto(spinText(named(d, "spinA")), "10"); key(KeyEvent.VK_ESCAPE); robot.delay(300); if (d.isShowing()) SwingUtilities.invokeAndWait(d::dispose); }, null);
            saveClick(); closeAll();
            check(colours(f)[0] == oc[0], "Picker: A=10 then Escape -> field " + fld + ", saved " + h(colours(f)[0]));
        }
        // 13: open on 80-alpha colour, OK unchanged
        {
            File f = fresh("a13", orig); openEditor(f);
            SwingUtilities.invokeAndWait(() -> { fields.get(1).setText("80" + h(oc[1]).substring(2)); fields.get(1).postActionEvent(); });
            String fld = pickWith(1, d -> { System.out.println("   opened picker=" + h(pickerArgb(d))); }, "OK");
            saveClick(); closeAll();
            check(colours(f)[1] == (0x80000000 | (oc[1] & 0xffffff)), "Picker: open on 80-alpha colour, OK unchanged -> field " + fld + ", saved " + h(colours(f)[1]));
        }
        // 14: alpha bar down, then drag back to top = opaque
        {
            File f = fresh("a14", orig); openEditor(f);
            String fld = pickWith(0, d -> { JComponent bar = (JComponent) named(d, "alphaBar"); click(bar, bar.getWidth() / 2, alphaBarY(bar, 0.5)); drag(bar, bar.getWidth() / 2, alphaBarY(bar, 0.5), bar.getWidth() / 2, 0); }, "OK");
            saveClick(); closeAll();
            check(colours(f)[0] == oc[0], "Picker: alpha down then back to top -> field " + fld + ", saved " + h(colours(f)[0]));
        }
        // 15: hex then alpha bar: alpha bar wins
        {
            File f = fresh("a15", orig); openEditor(f);
            String fld = pickWith(0, d -> { typeInto((JTextField) named(d, "hex"), "FF112233"); key(KeyEvent.VK_ENTER); JComponent bar = (JComponent) named(d, "alphaBar"); click(bar, bar.getWidth() / 2, alphaBarY(bar, 0.5)); }, "OK");
            saveClick(); closeAll();
            int got = colours(f)[0];
            check(Math.abs((got >>> 24) - 128) <= 4 && (got & 0xffffff) == 0x112233, "Picker: hex FF112233 then alpha ~50% -> field " + fld + ", saved " + h(got));
        }
        // 16: editor row Alpha spinner
        {
            File f = fresh("e1", orig); openEditor(f);
            JTextField st = spinText(alphas.get(0));
            typeInto(st, "128");
            click(fields.get(3));
            saveClick(); closeAll();
            check(colours(f)[0] == (0x80000000 | (oc[0] & 0xffffff)), "Editor: type 128 in primary Alpha spinner, Save -> " + fmt(colours(f)));
            openEditor(f);
            String fld = fieldText(0);
            final int[] sp = new int[1];
            SwingUtilities.invokeAndWait(() -> sp[0] = ((Number) alphas.get(0).getValue()).intValue());
            check(fld.equalsIgnoreCase("80" + h(oc[0]).substring(2)) && sp[0] == 128, "Editor: reopened shows " + fld + ", spinner " + sp[0]);
            closeAll();
        }
        // 17: editor spinner typed then Save directly
        {
            File f = fresh("e2", orig); openEditor(f);
            typeInto(spinText(alphas.get(2)), "0");
            saveClick(); closeAll();
            check(colours(f)[2] == (oc[2] & 0xffffff), "Editor: type 0 in tertiary Alpha spinner, click Save directly -> " + fmt(colours(f)));
        }
        // 18: editor spinner arrows
        {
            File f = fresh("e3", orig); openEditor(f);
            JSpinner sp = alphas.get(0);
            click(sp); // focus
            for (int i = 0; i < 5; i++) key(KeyEvent.VK_DOWN);
            saveClick(); closeAll();
            check(colours(f)[0] == (0xFA000000 | (oc[0] & 0xffffff)), "Editor: Alpha spinner down arrow x5, Save -> " + fmt(colours(f)));
        }
        // 19: editor spinner value then Pick... OK unchanged keeps it
        {
            File f = fresh("e4", orig); openEditor(f);
            typeInto(spinText(alphas.get(0)), "90"); key(KeyEvent.VK_ENTER);
            String fld = pickWith(0, d -> {}, "OK");
            saveClick(); closeAll();
            check(colours(f)[0] == (0x5A000000 | (oc[0] & 0xffffff)), "Editor: Alpha 90 then Pick OK unchanged -> field " + fld + ", saved " + h(colours(f)[0]));
        }
        // 20: picker alpha then editor spinner shows it
        {
            File f = fresh("e5", orig); openEditor(f);
            pickWith(0, d -> { typeInto(spinText(named(d, "spinA")), "77"); }, "OK");
            final int[] sp = new int[1];
            SwingUtilities.invokeAndWait(() -> sp[0] = ((Number) alphas.get(0).getValue()).intValue());
            saveClick(); closeAll();
            check(sp[0] == 77 && colours(f)[0] == (0x4D000000 | (oc[0] & 0xffffff)), "Editor: picker A=77 shows spinner " + sp[0] + ", saved " + h(colours(f)[0]));
        }
        System.out.println("TOTAL pass=" + pass + " fail=" + fail);
        if (fail > 0) { System.out.println("GUI LITTLE PROFILE PICKER TESTS FAILED"); System.exit(1); }
        System.out.println("GUI LITTLE PROFILE PICKER TESTS OK");
        System.exit(0);
    }
}
