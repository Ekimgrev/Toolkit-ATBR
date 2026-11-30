import configurations.Config;
import cwlib.singleton.ResourceSystem;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import toolkit.functions.GuidSearch;
import toolkit.windows.Toolkit;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.List;
import java.util.function.Predicate;

/**
 * GUI test of Edit > Find by GUID (Ctrl+G), under xvfb:
 *   java -cp toolkit.jar GuiGuidSearch.java <mod> [second.mod] [screenshot-dir]
 */
public class GuiGuidSearch
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args)
    {
        try { test(args); }
        catch (Throwable t) { t.printStackTrace(OUT); OUT.println("GUI TEST ERROR"); System.exit(2); }
    }

    static long sevenBitTarget;

    static void test(String[] args) throws Exception
    {
        File first = new File(args[0]).getAbsoluteFile();
        File second = args.length > 1 && args[1].endsWith(".mod") ? new File(args[1]).getAbsoluteFile() : null;
        File shots = args.length > 1 && !args[args.length - 1].endsWith(".mod") ? new File(args[args.length - 1]) : null;

        // Parsing.
        check(GuidSearch.parse("1022588") == 1022588, "decimal 1022588");
        check(GuidSearch.parse("g1022588") == 1022588, "g1022588");
        check(GuidSearch.parse(" G1022588 ") == 1022588, "G1022588 with spaces");
        check(GuidSearch.parse("0xF9A7C") == 0xF9A7C, "0xF9A7C");
        check(GuidSearch.parse("f9a7c") == 0xF9A7C, "bare hex with a letter (f9a7c)");
        check(GuidSearch.parse("7bit: fc b4 3e") == ((0x7c) | (0x34 << 7) | (0x3eL << 14)), "7bit: fc b4 3e");
        check(GuidSearch.parse("81 80 60") == (1 | (0x60L << 14)), "7-bit bytes 81 80 60");
        check(GuidSearch.parse("hello") < 0 && GuidSearch.parse("0") < 0 && GuidSearch.parse("fc fc") < 0,
            "rejects text, 0 and bad 7-bit bytes");

        Config.path = Files.createTempDirectory("guid-search").resolve("config.json");
        Config.initialize();
        ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;

        check(GuidSearch.find("g1572865") != null && GuidSearch.find("g1572865").contains("load a FileDB"),
            "With nothing loaded it says to load a FileDB or mod");

        List<Mod> mods = new ArrayList<>();
        onEdt(() ->
        {
            for (File f : second == null ? new File[] { first } : new File[] { first, second })
            {
                Mod mod = toolkit.functions.ModCallbacks.loadMod(f);
                tk.addTab(mod);
                mods.add(mod);
            }
            tk.updateWorkspace();
        });
        Mod a = mods.get(0);
        FileEntry target = null;
        for (var row : a) { target = row; if (row.getPath().endsWith(".plan")) break; }
        long guid = ((cwlib.types.databases.FileDBRow) target).getGUID().getValue();
        OUT.println("  target g" + guid + " " + target.getPath() + " in " + first.getName());

        JMenuItem item = null;
        JMenu edit = null;
        for (int i = 0; i < tk.getJMenuBar().getMenuCount(); i++)
            if ("Edit".equals(tk.getJMenuBar().getMenu(i).getText())) edit = tk.getJMenuBar().getMenu(i);
        for (Component c : edit.getMenuComponents())
            if (c instanceof JMenuItem m && "Find by GUID...".equals(m.getText())) item = m;
        check(item != null, "Edit > Find by GUID... exists");
        check(item != null && KeyStroke.getKeyStroke("ctrl G").equals(item.getAccelerator()), "Its shortcut is Ctrl+G");

        // Filter the tree so the entry is hidden, and select the other tab, then find it by hex.
        final FileEntry entry = target;
        onEdt(() ->
        {
            tk.fileDataTabs.setSelectedIndex(0);
            tk.search.setText("no-such-path");
            for (var l : tk.search.getActionListeners()) l.actionPerformed(new java.awt.event.ActionEvent(tk.search, 0, ""));
            tk.fileDataTabs.setSelectedIndex(tk.fileDataTabs.getTabCount() - 1);
        });
        check(!entry.getNode().isVisible(), "A search filter hides the entry");
        final JMenuItem find = item;
        EventQueue.invokeLater(find::doClick);
        JDialog ask = waitDialog(d -> d.getTitle().equals(GuidSearch.TITLE));
        onEdt(() -> find(ask, JTextField.class).get(0).setText("0x" + Long.toHexString(guid).toUpperCase()));
        if (shots != null) shot(ask, new File(shots, "find-by-guid.png"));
        clickButton(ask, "OK");
        Thread.sleep(800);
        TreePath[] path = { null };
        onEdt(() -> path[0] = a.getTree().getSelectionPath());
        check(ResourceSystem.getSelectedDatabase() == a, "It switches to the tab that has the entry");
        check(path[0] != null && ((FileNode) path[0].getLastPathComponent()).getEntry() == entry,
            "It selects the entry (0x hex input)");
        check(entry.getNode().isVisible(), "It clears the search filter that hid the entry");
        boolean[] shown = { false };
        onEdt(() -> { Rectangle r = a.getTree().getPathBounds(path[0]); shown[0] = r != null && a.getTree().getVisibleRect().intersects(r); });
        check(shown[0], "The entry is scrolled into view");
        onEdt(() -> { OUT.println("  selected " + ResourceSystem.getSelected()); check(ResourceSystem.getSelected() != null && ResourceSystem.getSelected().getEntry() == entry,
            "The inspector has the entry selected"); });

        // Decimal and g-prefixed through the same code path.
        check(GuidSearch.find(String.valueOf(guid)) == null && GuidSearch.find("g" + guid) == null, "Decimal and g forms find it");

        // Not found.
        EventQueue.invokeLater(find::doClick);
        JDialog ask2 = waitDialog(d -> d.getTitle().equals(GuidSearch.TITLE));
        onEdt(() -> find(ask2, JTextField.class).get(0).setText("g999999999"));
        clickButton(ask2, "OK");
        JDialog missing = waitDialog(d -> d.getTitle().equals(GuidSearch.TITLE));
        String text = String.valueOf(find(missing, JOptionPane.class).get(0).getMessage());
        OUT.println("  " + text);
        check(text.startsWith("No entry with GUID g999999999"), "Says clearly when nothing is found");
        if (shots != null) shot(missing, new File(shots, "find-by-guid-not-found.png"));
        clickButton(missing, "OK");
        check(GuidSearch.find("banana").contains("isn't a GUID"), "Says when the text isn't a GUID");

        OUT.println(failures == 0 ? "GUI GUID SEARCH PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static void shot(Window window, File file) throws Exception
    {
        Thread.sleep(500);
        Rectangle[] r = { null };
        onEdt(() -> r[0] = window.getBounds());
        ImageIO.write(new Robot().createScreenCapture(r[0]), "png", file);
        OUT.println("  screenshot " + file);
    }

    static void clickButton(JDialog dialog, String text) throws Exception
    {
        onEdt(() ->
        {
            for (JButton button : find(dialog, JButton.class))
                if (text.equals(button.getText())) { button.doClick(); return; }
            throw new IllegalStateException("No button " + text + " in " + dialog.getTitle() + ": " +
                                            find(dialog, JButton.class).stream().map(AbstractButton::getText).toList());
        });
    }

    static final Set<JDialog> handled = Collections.newSetFromMap(new IdentityHashMap<>());

    static JDialog waitDialog(Predicate<JDialog> match) throws Exception
    {
        long end = System.currentTimeMillis() + 60000;
        while (System.currentTimeMillis() < end)
        {
            for (Window w : Window.getWindows())
                if (w instanceof JDialog d && d.isShowing() && !handled.contains(d) && match.test(d))
                {
                    Thread.sleep(300);
                    handled.add(d);
                    return d;
                }
            Thread.sleep(100);
        }
        StringBuilder open = new StringBuilder();
        for (Window w : Window.getWindows()) if (w.isShowing() && w instanceof Dialog d) open.append(d.getTitle()).append("; ");
        throw new IllegalStateException("Timed out waiting for a dialog; open: " + open);
    }

    static void waitFor(java.util.function.BooleanSupplier condition, String what) throws Exception
    {
        long end = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < end)
        {
            boolean[] ok = { false };
            onEdt(() -> ok[0] = condition.getAsBoolean());
            if (ok[0]) return;
            Thread.sleep(200);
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
}
