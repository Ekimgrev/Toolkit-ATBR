import configurations.Config;
import cwlib.enums.CompressionFlags;
import cwlib.resources.RPlan;
import cwlib.resources.RTextResource;
import cwlib.singleton.ResourceSystem;
import cwlib.structs.inventory.InventoryItemDetails;
import cwlib.structs.things.Thing;
import cwlib.types.SerializedResource;
import cwlib.types.data.GUID;
import cwlib.types.data.Revision;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import toolkit.windows.Toolkit;
import toolkit.windows.utilities.TextResourceEditor;

import javax.swing.*;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * GUI test of text-based resources (.gsub, .sph), under xvfb, with synthetic data:
 *   xvfb-run -a java -cp toolkit.jar tests/GuiTextResource.java
 */
public class GuiTextResource
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;

    static void check(boolean ok, String what)
    {
        OUT.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static void onEdt(Runnable r) throws Exception { EventQueue.invokeAndWait(r); }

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

    static Component find(Container root, String name)
    {
        for (Component c : root.getComponents())
        {
            if (name.equals(c.getName())) return c;
            if (c instanceof Container cc) { Component f = find(cc, name); if (f != null) return f; }
        }
        return null;
    }

    static List<FileNode> all(FileNode n, List<FileNode> out)
    {
        out.add(n);
        for (int i = 0; i < n.getChildCount(); i++) all((FileNode) n.getChildAt(i), out);
        return out;
    }

    static FileNode node(Mod db, String path)
    {
        for (FileNode n : all(db.getRoot(), new ArrayList<>()))
            if (n.getEntry() != null && path.equals(n.getEntry().getPath())) return n;
        return null;
    }

    static void select(JTree tree, FileNode node) throws Exception
    {
        onEdt(() ->
        {
            TreePath p = new TreePath(node.getPath());
            tree.expandPath(p.getParentPath());
            tree.scrollPathToVisible(p);
            Rectangle b = tree.getPathBounds(p);
            MouseEvent e = new MouseEvent(tree, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), MouseEvent.BUTTON1_DOWN_MASK,
                b.x + 10, b.y + b.height / 2, 1, false, MouseEvent.BUTTON1);
            for (var l : tree.getMouseListeners()) l.mousePressed(e);
            tree.setSelectionPath(p);
        });
        Thread.sleep(900);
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
        JPopupMenu[] m = { null };
        onEdt(() ->
        {
            try
            {
                var f = Toolkit.class.getDeclaredField("entryContext");
                f.setAccessible(true);
                m[0] = (JPopupMenu) f.get(Toolkit.INSTANCE);
            }
            catch (Exception ex) { throw new RuntimeException(ex); }
        });
        return m[0];
    }

    static TextResourceEditor editor()
    {
        for (Window w : Window.getWindows())
            if (w instanceof TextResourceEditor d && d.isVisible()) return d;
        return null;
    }

    public static void main(String[] args) throws Exception
    {
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> { OUT.println("UNCAUGHT in " + t); e.printStackTrace(OUT); });
        Path work = Files.createTempDirectory("text-gui");
        byte[] gsub = "GSBt\n1234\t5678\n9\t10\n".getBytes(StandardCharsets.ISO_8859_1);
        byte[] sph = "SSPt\nDamping\t0,0,0\nWindStrength\t0\n".getBytes(StandardCharsets.ISO_8859_1);
        byte[] plan = SerializedResource.compress(new RPlan(new Revision(0x021803f9), CompressionFlags.USE_NO_COMPRESSION, new Thing(1), new InventoryItemDetails()).build());

        Mod mod = new Mod();
        mod.add("gamedata/subtitles/subtitles.gsub", gsub, new GUID(8101));
        mod.add("softphys/test.sph", sph, new GUID(8102));
        mod.add("plans/a.plan", plan, new GUID(8103));
        File modFile = work.resolve("test.mod").toFile();
        mod.save(modFile);

        Config.path = work.resolve("config.json");
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;

        Mod[] db = { null };
        onEdt(() -> { db[0] = new Mod(modFile); tk.addTab(db[0]); tk.updateWorkspace(); });
        Thread.sleep(800);
        onEdt(() -> ResourceSystem.setSelectedDatabase(ResourceSystem.getDatabases().indexOf(db[0])));
        Thread.sleep(300);
        JTree tree = db[0].getTree();
        onEdt(() ->
        {
            for (Container c = tree.getParent(); c != null; c = c.getParent())
                if (c instanceof JTabbedPane tabs)
                    for (int i = 0; i < tabs.getTabCount(); i++)
                        if (SwingUtilities.isDescendingFrom(tree, tabs.getComponentAt(i))) tabs.setSelectedIndex(i);
        });
        Thread.sleep(400);

        ByteArrayOutputStream log = new ByteArrayOutputStream();
        PrintStream old = System.out;
        System.setOut(new PrintStream(log, true));
        select(tree, node(db[0], "gamedata/subtitles/subtitles.gsub"));
        System.setOut(old);
        String logged = log.toString();
        check(!logged.contains("text based resources is currently unsupported"), "Selecting subtitles.gsub no longer logs the unsupported message");
        check(logged.contains("GUID_SUBSTITUTION (text)"), "Selecting subtitles.gsub logs it as a text resource");

        Component[] view = { null };
        String[] text = { null };
        onEdt(() ->
        {
            view[0] = tk.overviewPane.getLeftComponent();
            JTextArea area = view[0] == null ? null : (JTextArea) find((Container) view[0], "textResourceOverviewText");
            text[0] = area == null ? null : area.getText();
        });
        check(view[0] != null && "textResourceOverview".equals(view[0].getName()), "Overview shows the text view for .gsub");
        check("1234\t5678\n9\t10\n".equals(text[0]), "Overview shows the .gsub text: " + String.valueOf(text[0]).replace("\n", "\\n").replace("\t", "\\t"));

        JPopupMenu pm = rightClick(tree, node(db[0], "gamedata/subtitles/subtitles.gsub"));
        JMenuItem[] item = { null };
        boolean[] inEdit = { false }, top = { false };
        onEdt(() ->
        {
            item[0] = findItem(pm.getComponents(), "Edit Text...");
            for (Component c : pm.getComponents())
            {
                if (c instanceof JMenu m && "Edit".equals(m.getText()) && findItem(m.getMenuComponents(), "Edit Text...") != null) inEdit[0] = true;
                if (c instanceof JMenuItem mi && "Edit Text...".equals(mi.getText())) top[0] = true;
            }
        });
        check(item[0] != null, "Right-click .gsub offers Edit Text...");
        check(inEdit[0] && !top[0], "Edit Text... is inside the Edit submenu, not at the top level");
        if (item[0] != null) onEdt(() -> { pm.setVisible(false); item[0].doClick(); });
        Thread.sleep(600);
        TextResourceEditor d = editor();
        check(d != null, "Edit Text... opens the text editor");
        if (d == null) { OUT.println("FAILURES: " + (failures + 1)); System.exit(1); }

        // Save unchanged: exact bytes.
        onEdt(() -> d.save());
        check(Arrays.equals(ResourceSystem.extract(node(db[0], "gamedata/subtitles/subtitles.gsub").getEntry()), gsub), "Saving unchanged text keeps the file exactly");

        boolean[] before = { true };
        onEdt(() -> before[0] = d.getSaveButton().isEnabled());
        check(!before[0], "Save is disabled while the text is unchanged");
        // Edit and save.
        onEdt(() -> { d.getArea().setText("1234\t9999\n9\t10\n"); });
        boolean[] enabled = { false };
        onEdt(() -> enabled[0] = d.getSaveButton().isEnabled());
        check(enabled[0], "Save is enabled after editing");
        boolean[] ok = { false };
        onEdt(() -> ok[0] = d.save());
        byte[] after = ResourceSystem.extract(node(db[0], "gamedata/subtitles/subtitles.gsub").getEntry());
        check(ok[0] && Arrays.equals(after, "GSBt\n1234\t9999\n9\t10\n".getBytes(StandardCharsets.ISO_8859_1)),
            "Edited .gsub is saved with its GSBt header: " + new String(after, StandardCharsets.ISO_8859_1).replace("\n", "\\n").replace("\t", "\\t"));
        onEdt(() -> d.dispose());

        // .sph
        select(tree, node(db[0], "softphys/test.sph"));
        onEdt(() ->
        {
            view[0] = tk.overviewPane.getLeftComponent();
            JTextArea area = view[0] == null ? null : (JTextArea) find((Container) view[0], "textResourceOverviewText");
            text[0] = area == null ? null : area.getText();
        });
        check(text[0] != null && text[0].contains("WindStrength\t0"), "Overview shows the .sph text");
        JButton[] edit = { null };
        onEdt(() -> edit[0] = (JButton) find((Container) view[0], "textResourceOverviewEdit"));
        onEdt(() -> edit[0].doClick());
        Thread.sleep(600);
        TextResourceEditor d2 = editor();
        check(d2 != null && d2.getTitle().contains("test.sph"), "Overview Edit Text... opens the editor for .sph");
        if (d2 != null) onEdt(() -> d2.dispose());

        // Binary plan: no text view, no Edit Text...
        select(tree, node(db[0], "plans/a.plan"));
        boolean[] textShown = { true };
        onEdt(() -> textShown[0] = tk.overviewPane.getLeftComponent() != tk.texture);
        check(!textShown[0], "Selecting a binary plan restores the normal Overview preview");
        JPopupMenu pm2 = rightClick(tree, node(db[0], "plans/a.plan"));
        boolean[] offered = { true };
        onEdt(() -> { offered[0] = findItem(pm2.getComponents(), "Edit Text...") != null; pm2.setVisible(false); });
        check(!offered[0], "Right-click a binary plan doesn't offer Edit Text...");
        check(Arrays.equals(ResourceSystem.extract(node(db[0], "plans/a.plan").getEntry()), plan), "Binary plan bytes unchanged");

        OUT.println(failures == 0 ? "GUI TEXT RESOURCE TEST PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }
}
