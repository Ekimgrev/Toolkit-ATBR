import configurations.Config;
import cwlib.singleton.ResourceSystem;
import cwlib.types.archives.FileArchive;
import cwlib.types.data.GUID;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import toolkit.windows.Toolkit;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.List;
import java.util.function.Predicate;

/**
 * GUI test of right-click a folder > Export Plans as Mod (Hash)... (ALM-11), under xvfb, with the
 * Chile shirt stand-in game data (tests/MakeChileShirtFixture.java) laid out like the game:
 * gamedata/lbp3/dlc/chileshirt/palettes/ holds the 5 shirt plans, a texture and a subfolder with one
 * more plan; gamedata/lbp3/many/ holds 11 plans.
 *   java -cp toolkit.jar tests/GuiFolderPlanExport.java <fixture-dir> <out-dir> [screenshot-dir]
 */
public class GuiFolderPlanExport
{
    static int failures = 0;
    static final java.io.PrintStream OUT = System.out;
    static final String PALETTES = "gamedata/lbp3/dlc/chileshirt/palettes/";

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

    static void test(String[] args) throws Exception
    {
        File fixtures = new File(args[0]).getAbsoluteFile(), out = new File(args[1]).getAbsoluteFile();
        File shots = args.length > 2 ? new File(args[2]).getAbsoluteFile() : null;
        out.mkdirs();
        if (shots != null) shots.mkdirs();

        // The stand-in map, re-pathed like the game's folders.
        FileDB source = new FileDB(new File(fixtures, "blurayguids.map"));
        FileDB layout = new FileDB(0x01480100);
        boolean texMoved = false;
        FileDBRow firstShirt = null;
        for (FileDBRow row : source)
        {
            String path = row.getPath();
            if (path.matches("gamedata/lbp3/costumes/torso/item_\\d+\\.plan"))
            {
                boolean shirt = !row.getName().equals("item_1.plan"); // item_1 is the decoy costume (MakeChileShirtFixture)
                path = shirt ? PALETTES + row.getName() : PALETTES + "extra/" + row.getName();
                if (shirt && firstShirt == null) firstShirt = row;
            }
            else if (!texMoved && path.endsWith(".tex")) { path = PALETTES + "shirt_texture.tex"; texMoved = true; }
            copy(layout.newFileDBRow(path, row.getGUID()), row);
        }
        for (int i = 0; i < 11; i++) copy(layout.newFileDBRow("gamedata/lbp3/many/plan_" + i + ".plan", new GUID(990000 + i)), firstShirt);
        File mapFile = new File(out, "layout.map");
        layout.save(mapFile);

        Config.path = Files.createTempDirectory("folder-export").resolve("config.json");
        Config.initialize();
        Config.instance.useLegacyFileDialogue = true;
        Config.instance.showWelcome = false;
        ResourceSystem.GUI_MODE = true;
        EventQueue.invokeAndWait(() -> new Toolkit().run(new String[0]).setVisible(true));
        Toolkit tk = Toolkit.INSTANCE;
        FileDB[] db = { null };
        onEdt(() ->
        {
            ResourceSystem.getArchives().add(new FileArchive(new File(fixtures, "data.farc")));
            db[0] = new FileDB(mapFile);
            tk.addTab(db[0]);
            tk.updateWorkspace();
        });
        JTree tree = db[0].getTree();

        // Right-click gamedata/lbp3/dlc/chileshirt/palettes.
        JPopupMenu menu = rightClick(tk, tree, folder(db[0], PALETTES));
        List<String> items = new ArrayList<>();
        for (Component c : menu.getComponents()) if (c instanceof JMenuItem m) items.add(m.getText());
        OUT.println("  folder menu: " + items);
        check(items.contains("Export Plans as Mod (Hash)..."), "A folder's right-click menu has Export Plans as Mod (Hash)...");
        check(items.contains("New Folder"), "...next to the existing New Folder");
        if (shots != null) shot(tk, new File(shots, "folder-export-plans-menu.png"));
        boolean toolsKept = false;
        for (int i = 0; i < tk.getJMenuBar().getMenuCount(); i++)
            if (tk.getJMenuBar().getMenu(i) != null && "Tools".equals(tk.getJMenuBar().getMenu(i).getText()))
                for (Component c : tk.getJMenuBar().getMenu(i).getMenuComponents())
                    toolsKept |= c instanceof JMenuItem m && "Quick Hash Folder...".equals(m.getText());
        check(toolsKept, "Tools > Quick Hash Folder... is still there");

        // With subfolders: the 5 shirts + the extra plan; the texture is skipped.
        File withSub = new File(out, "palettes-all.mod");
        withSub.delete();
        click(menu, "Export Plans as Mod (Hash)...");
        JDialog ask = waitDialog(d -> "Export Plans as Mod (Hash)".equals(d.getTitle()));
        clickButton(ask, "Yes");
        chooseFile(withSub);
        JDialog done = waitDialog(d -> "Export Plans as Mod (Hash)".equals(d.getTitle()));
        String text = message(done);
        OUT.println("  " + text.replace("\n", " | "));
        clickButton(done, "OK");
        check(planCount(withSub) == 6 && text.contains("6 plan(s)") && text.contains("Skipped 1 non-plan"),
            "Subfolders included: 6 plans in one mod, the texture skipped");
        check(allHash(withSub), "Every plan's references are by hash (like Export > Mod > Hash)");

        // Without subfolders: only the 5 shirts.
        File noSub = new File(out, "palettes.mod");
        noSub.delete();
        menu = rightClick(tk, tree, folder(db[0], PALETTES));
        click(menu, "Export Plans as Mod (Hash)...");
        clickButton(waitDialog(d -> "Export Plans as Mod (Hash)".equals(d.getTitle())), "No");
        chooseFile(noSub);
        clickButton(waitDialog(d -> "Export Plans as Mod (Hash)".equals(d.getTitle())), "OK");
        check(planCount(noSub) == 5, "Subfolders left out: the 5 shirts");

        // More than 10 plans: warns first; No exports nothing.
        menu = rightClick(tk, tree, folder(db[0], "gamedata/lbp3/many/"));
        click(menu, "Export Plans as Mod (Hash)...");
        JDialog warn = waitDialog(d -> d.getTitle().startsWith("More than 10"));
        check(message(warn).contains("11 plans"), "More than 10 plans: asks first (" + message(warn) + ")");
        if (shots != null) shot(warn, new File(shots, "folder-export-plans-warning.png"));
        clickButton(warn, "No");
        Thread.sleep(500);
        boolean chooser = false;
        for (Window w : Window.getWindows()) chooser |= w.isShowing() && w instanceof JDialog d && !find(d, JFileChooser.class).isEmpty();
        check(!chooser, "No: nothing exported");

        OUT.println(failures == 0 ? "GUI FOLDER PLAN EXPORT PASSED" : "FAILURES: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static void copy(FileDBRow to, FileDBRow from)
    {
        to.setSHA1(from.getSHA1());
        to.setSize(from.getSize());
    }

    static FileNode folder(FileDB db, String path) throws Exception
    {
        FileNode node = (FileNode) db.getTree().getModel().getRoot();
        for (String part : path.split("/"))
        {
            FileNode next = null;
            for (int i = 0; i < node.getChildCount(); i++)
                if (((FileNode) node.getChildAt(i)).getName().equals(part)) next = (FileNode) node.getChildAt(i);
            if (next == null) throw new IllegalStateException("No folder " + part + " in " + path);
            node = next;
        }
        return node;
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
        onEdt(() -> { item[0] = findItem(menu.getComponents(), text); });
        onEdt(() -> menu.setVisible(false));
        EventQueue.invokeLater(item[0]::doClick);
    }

    static String message(JDialog dialog)
    {
        List<JOptionPane> panes = find(dialog, JOptionPane.class);
        return panes.isEmpty() ? "" : String.valueOf(panes.get(0).getMessage());
    }

    static int planCount(File file)
    {
        if (!file.isFile()) return -1;
        int plans = 0;
        for (FileDBRow row : new Mod(file)) if (row.getPath().endsWith(".plan")) plans++;
        return plans;
    }

    static boolean allHash(File file) throws Exception
    {
        Mod mod = new Mod(file);
        for (FileDBRow row : mod)
        {
            if (!row.getPath().endsWith(".plan")) continue;
            var deps = new cwlib.types.SerializedResource(mod.extract(row.getSHA1())).getDependencies();
            if (deps != null) for (var dep : deps) if (dep != null && dep.isGUID() && mod.get(dep.getGUID()) != null) return false;
        }
        return mod.getEntryCount() > 6;
    }

    static void shot(Window window, File file) throws Exception
    {
        Thread.sleep(500);
        Rectangle[] r = { null };
        onEdt(() -> r[0] = window.getBounds());
        ImageIO.write(new Robot().createScreenCapture(r[0]), "png", file);
        OUT.println("  screenshot " + file);
    }

    static void chooseFile(File file) throws Exception
    {
        JDialog dialog = waitDialog(d -> !find(d, JFileChooser.class).isEmpty());
        onEdt(() ->
        {
            JFileChooser chooser = find(dialog, JFileChooser.class).get(0);
            chooser.setSelectedFile(file);
            chooser.approveSelection();
        });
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
